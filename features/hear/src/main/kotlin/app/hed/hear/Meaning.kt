package app.hed.hear

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.Service
import android.content.Intent
import android.os.Process
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt

/** A text as 384 numbers. Two texts about the same thing have numbers that point the same way, also when they share no word. */
class Meaning(models: File, threads: Int) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        addConfigEntry("session.intra_op.allow_spinning", "0")
    }
    private val model = env.createSession(File(models, "model_int8.onnx").path, options)
    private val pieces = Pieces(File(models, "sentencepiece.bpe.model"))

    fun of(text: String, question: Boolean): ByteArray {
        val ids = pieces.of((if (question) "query: " else "passage: ") + text, 256)
        val shape = longArrayOf(1, ids.size.toLong())
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), shape).use { i ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(ids.size) { 1 }), shape).use { m ->
                OnnxTensor.createTensor(env, LongBuffer.allocate(ids.size), shape).use { t ->
                    model.run(mapOf("input_ids" to i, "attention_mask" to m, "token_type_ids" to t)).use { out ->
                        val all = (out[0] as OnnxTensor).floatBuffer
                        val sum = FloatArray(SIZE)
                        for (p in ids.indices) for (k in 0 until SIZE) sum[k] += all[p * SIZE + k]
                        val length = sqrt(sum.sumOf { it.toDouble() * it }).toFloat()
                        return ByteArray(SIZE) { Math.round(sum[it] / length * SCALE).coerceIn(-127, 127).toByte() }
                    }
                }
            }
        }
    }

    override fun close() {
        model.close()
        options.close()
    }

    companion object {
        const val SIZE = 384
        internal fun common(i: Int) = COMMON[i]
        private const val SCALE = 400f // no single number of these gets near a third

        /** What all texts have in common for this model: first the texts, then the questions. Made of fifty everyday sentences in Hebrew and English. */
        private val COMMON = java.util.Base64.getDecoder().decode(
            "FAL65yMG/wYNChT/H/HqDRzz9vQM9/QWEw7vDxHZ7PoQ7xIP7+0S7f4MAxoPCfEK6PbkFhIYE+/35eYPGgcI/yYWDRP68uwcA/MJBQ3xFuzt8OwL4RgO5RP7FBfx7dro6REV9A/zDerpHAvnEeryDhQR4PL06Q/sE/by6un3EwYG/REOBQkSHewK/e/sGvQMEwse8iLp" +
            "E+IPChjr4eYKEuPg5vTs6gUj+v7xFfAW/g/vEiEX7fbh6ez28woOBAES79zpCvAQFhIC7g0QEwvhD+0PF+viFOICBx3zAxX3CeHpChPp7A/p+Obn6OwJCQ3z/O8N5xry7xD4DBHq4OH5Exwj7Q4S+CchGwvr/+fv8P4Y4PLoESfg9BMPFRQT+fgP9vj49RTlGAwBF+US" +
            "7OgTENcPAwgIDxgZ5vQID/sL9vXu8fLuDgfy8RAIDfb3Dvn16xPr/A0Z8Rbx6BX57xgO0wUeAhPg8AMS4/sGExsW+/cP7h4O6wH14OcU8ekPDw0SD/3v4x8DChcVBQ4BDObzDBH2+e8NA/UWGA/sBRXg6fAU7hYb9PAU6/QKCxUbFfAF5PffExEXHu735eUSH/kBCB0Z" +
            "FAv18ugYBO/+BAvpEuPf7+oI4BgR4BD0DRHp8Nry7RQa6gzxF+rwFg7tF+n1FRwO4fnu6gzrE/Ls5OrxAgoBChcSAgUTHOsQAPXrHvkREwsg/SfxGPQRDh3w7vEPFOLp7PPr6gUa9+TwEu8UAhHxFxYW7/3e7Obu5hIK+AQR99nsFeoUFw7t8w8KEAzvHO4RGO3mDvHu" +
            "BCD1CBH2CezlDBPo+xPo7Onq8+EBCAfr9u8S5wzs8Q33DAvq6d70EBgh7w0R+CEiFwTz/uvr7AMT7/LrDy3r8g4UGSMG+vAU+uz59hLmEwwFD+gP+OIREecRAgQKBxMR6u8QE/ML7vTz7/vtFBHu7gz7DuYCDu7z+RDv+gwW6xL17Brz6xQL1g0fAwLj/QoS5fEGBhUO" +
            "9fkO8x8Q9gj15+UZ8fQYFhQN",
        )
    }
}

/**
 * How near texts are to one question, from -1 to 1. For this model all texts point almost the same way, so what they have in common is taken out first.
 * [some]: texts of this owner, whose common part is their own.
 */
class Compare(question: ByteArray, some: List<ByteArray>) {
    private val common = FloatArray(Meaning.SIZE) { i -> (some.sumOf { it[i].toInt() } + USUAL * Meaning.common(i)) / (some.size + USUAL).toFloat() }
    private val asked = FloatArray(Meaning.SIZE) { question[it].toFloat() - Meaning.common(Meaning.SIZE + it) }.also { a ->
        val length = sqrt(a.sumOf { it.toDouble() * it }).toFloat()
        for (i in a.indices) a[i] /= maxOf(length, 1e-6f)
    }

    fun near(v: ByteArray): Float {
        var sum = 0f
        var length = 0f
        for (i in 0 until Meaning.SIZE) {
            val x = v[i] - common[i]
            sum += x * asked[i]
            length += x * x
        }
        return sum / sqrt(maxOf(length, 1e-6f))
    }

    private companion object {
        const val USUAL = 30
    }
}

/** Has the model in memory only while somebody is connected. */
class MeaningService : Service() {
    private var model: Meaning? = null

    private val binder = object : IMeaning.Stub() {
        override fun of(models: String, texts: Array<String>, question: Boolean): ByteArray? = synchronized(this@MeaningService) {
            runCatching {
                val m = model ?: Meaning(File(models), 2).also { model = it }
                val out = ByteArray(texts.size * Meaning.SIZE)
                texts.forEachIndexed { i, t -> m.of(t, question).copyInto(out, i * Meaning.SIZE) }
                out
            }.getOrNull()
        }
    }

    override fun onBind(intent: Intent?) = binder

    override fun onUnbind(intent: Intent?): Boolean {
        Process.killProcess(Process.myPid())
        return false
    }
}
