package app.hed.hear

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxTensorLike
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Turns sound into words while it is being said, 1.28 seconds at a time. The words are a first draft: the large model does better afterwards. */
class Live(models: File, threads: Int) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        // Waiting threads would keep the processor busy between one piece and the next.
        addConfigEntry("session.intra_op.allow_spinning", "0")
    }
    private val encoder = env.createSession(File(models, "encoder.int8.onnx").path, options)
    private val decoder = env.createSession(File(models, "decoder.int8.onnx").path, options)
    private val joiner = env.createSession(File(models, "joiner.int8.onnx").path, options)
    private val tokens = File(models, "tokens.txt").readLines().filter { it.isNotEmpty() }.associate { it.substringAfterLast(' ').toInt() to it.substringBeforeLast(' ') }

    private val features = Features()
    private val waiting = ArrayDeque<FloatArray>()
    private var states: Map<String, OnnxTensor> = begin()
    private val context = longArrayOf(-1, 0)
    private var before: FloatArray = decode()
    private var silent = 0

    /** Paragraphs that are over, and the one that is being said. */
    val done = ArrayList<String>()
    private val open = StringBuilder()
    val now get() = open.toString().trim()

    /** Returns true when there are new words, or a paragraph ended. */
    fun add(x: FloatArray, n: Int): Boolean {
        features.add(x, n) { waiting += it }
        var news = false
        while (waiting.size >= FRAMES) {
            if (step()) news = true
            repeat(CHUNK) { waiting.removeFirst() }
        }
        return news
    }

    /** What was said until now is over, because a part after it was skipped. */
    fun cut() {
        finish()
        waiting.clear()
        states.values.forEach { it.close() }
        states = begin()
    }

    private fun finish(): Boolean {
        silent = 0
        val text = now
        if (text.isEmpty()) return false
        done += text
        open.clear()
        context[0] = -1
        context[1] = 0
        before = decode()
        return true
    }

    private fun begin(): Map<String, OnnxTensor> = encoder.inputInfo.filterKeys { it != "x" }.mapValues { (_, i) ->
        val shape = (i.info as TensorInfo).shape.map { if (it < 0) 1L else it }.toLongArray()
        val size = shape.fold(1L, Long::times).toInt()
        if (shape.size == 1) OnnxTensor.createTensor(env, LongBuffer.allocate(size), shape) else OnnxTensor.createTensor(env, FloatBuffer.allocate(size), shape)
    }

    private fun step(): Boolean {
        val x = FloatBuffer.allocate(FRAMES * Features.BANDS)
        for (i in 0 until FRAMES) x.put(waiting[i])
        x.rewind()
        var news = false
        OnnxTensor.createTensor(env, x, longArrayOf(1, FRAMES.toLong(), Features.BANDS.toLong())).use { input ->
            val out = encoder.run(states + ("x" to input as OnnxTensorLike))
            val old = states
            // The answer owns its parts, so the new states are kept and only the words are closed.
            states = old.keys.associateWith { out.get("new_$it").get() as OnnxTensor }
            old.values.forEach { it.close() }
            (out.get("encoder_out").get() as OnnxTensor).use { said ->
                val shape = said.info.shape
                val all = said.floatBuffer
                val frame = FloatArray(shape[2].toInt())
                repeat(shape[1].toInt()) {
                    all.get(frame)
                    val token = join(frame)
                    if (token > 2) {
                        open.append(tokens[token].orEmpty().replace('▁', ' '))
                        context[0] = context[1]
                        context[1] = token.toLong()
                        before = decode()
                        silent = 0
                        news = true
                    } else if (++silent >= PAUSE && finish()) news = true
                }
            }
        }
        return news
    }

    private fun join(frame: FloatArray): Int {
        val shape = longArrayOf(1, frame.size.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(frame), shape).use { e ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(before), shape).use { d ->
                joiner.run(mapOf("encoder_out" to e, "decoder_out" to d)).use { out ->
                    val logits = (out[0] as OnnxTensor).floatBuffer
                    var best = 0
                    for (i in 1 until logits.remaining()) if (logits[i] > logits[best]) best = i
                    return best
                }
            }
        }
    }

    private fun decode(): FloatArray = OnnxTensor.createTensor(env, LongBuffer.wrap(context.copyOf()), longArrayOf(1, 2)).use { y ->
        decoder.run(mapOf("y" to y)).use { out -> (out[0] as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also(b::get) } }
    }

    override fun close() {
        states.values.forEach { it.close() }
        listOf(encoder, decoder, joiner).forEach { it.close() }
        options.close()
    }

    companion object {
        private const val FRAMES = 141
        private const val CHUNK = 128
        /** An answer of the model covers 40 ms, and a second and a half without a word is the end of a paragraph. */
        private const val PAUSE = 38
    }
}
