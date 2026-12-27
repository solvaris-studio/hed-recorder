package app.hed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class EngineTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val timeout: Timeout = Timeout.seconds(90)

    private val spec = AudioSpec(8_000, 1)
    private val wav = Profile("test", spec, Container.WAV, 0, Input.MIC)

    private fun target(profile: Profile = wav) = RecordingDir(tmp.newFolder()).also {
        it.meta.writeAtomically(RecordingDir.Meta(profile, 1, "UTC", null).toJson().toString())
    }

    private class Ended : Recorder.Listener {
        val latch = CountDownLatch(1)
        lateinit var end: Recorder.End
        override fun onChange() {}
        override fun onEnd(end: Recorder.End) {
            this.end = end
            latch.countDown()
        }
    }

    /** Stops by itself after an exact number of frames, so tests do not depend on timing. */
    private inner class Limited(val position: LongArray, val limit: Long, val stop: () -> Unit) : PcmSource {
        private val p = PatternSource(spec, { 0 }, position, paced = false)
        override fun read(buffer: ByteArray): Int {
            if (position[0] >= limit) {
                stop()
                Thread.sleep(5)
                return 0
            }
            return p.read(buffer)
        }
        override fun close() = p.close()
    }

    private fun record(
        t: RecordingDir, seconds: Int, free: () -> Long = { Long.MAX_VALUE / 4 }, open: ((File) -> SegmentWriter.Out)? = null,
        wrap: (PcmSource) -> PcmSource = { it },
    ): Pair<Recorder, Ended> {
        val ended = Ended()
        val position = longArrayOf(0)
        lateinit var r: Recorder
        r = Recorder(t, wav, { wrap(Limited(position, seconds.toLong() * spec.rate) { r.stop() }) }, ended, free, open)
        r.start()
        assertTrue(ended.latch.await(80, TimeUnit.SECONDS))
        return r to ended
    }

    private fun finish(t: RecordingDir, step: (String) -> Unit = {}) = Finalizer({ WavEncoder }, step).run(t, recovered = true)

    /** Every sample from the first one on, in order, nothing missing. Returns the number of frames. */
    private fun assertPattern(f: File): Long {
        val b = f.readBytes()
        val n = (b.size - Wav.HEADER) / 2
        for (i in 0 until n) {
            val s = (b[Wav.HEADER + 2 * i].toInt() and 0xFF) or ((b[Wav.HEADER + 2 * i + 1].toInt() and 0xFF) shl 8)
            if (s != PatternSource.sample(i.toLong())) throw AssertionError("sample $i of $n")
        }
        return n.toLong()
    }

    @Test fun `an encoder that fails leaves no half file and the sound stays`() {
        for (error in listOf(IllegalStateException(), IllegalArgumentException())) {
            val t = target()
            record(t, 1)
            val failing = object : Encoder {
                override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) {
                    out.writeBytes(ByteArray(8))
                    throw error
                }
                override fun verify(file: File, frames: Long, profile: Profile) = frames
            }
            assertTrue(Finalizer({ failing }).run(t, recovered = false) is Finalizer.Result.Failed)
            assertFalse(File(t.dir, "audio.part").exists())
            assertTrue(t.segments().isNotEmpty())
        }
    }

    @Test fun `long recording crosses segments and comes back exactly`() {
        val t = target()
        val (r, e) = record(t, 95)
        assertEquals(Recorder.End.STOPPED, e.end)
        assertEquals(95L * spec.rate, r.writtenFrames)
        assertEquals(4, t.segments().size)
        val d = finish(t) as Finalizer.Result.Done
        assertEquals(95L * spec.rate, assertPattern(d.file))
        assertTrue(t.segments().isEmpty())
        assertEquals(95L * 20, t.peaks.length())
    }

    @Test fun `a source that breaks is opened again and nothing it gave is lost`() {
        val t = target()
        var reads = 0
        val (_, e) = record(t, 10, wrap = { s ->
            object : PcmSource by s {
                override fun read(buffer: ByteArray): Int {
                    if (++reads % 97 == 0) throw IOException("gone")
                    return s.read(buffer)
                }
            }
        })
        assertEquals(Recorder.End.STOPPED, e.end)
        assertEquals(10L * spec.rate, assertPattern((finish(t) as Finalizer.Result.Done).file))
        val events = Journal.read(t.journal).map { it.type }
        assertTrue("lost" in events && "found" in events)
    }

    @Test fun `the microphone is not there at first`() {
        val t = target()
        val ended = Ended()
        var tries = 0
        val position = longArrayOf(0)
        lateinit var r: Recorder
        r = Recorder(t, wav, {
            if (++tries < 3) throw IllegalStateException("busy")
            Limited(position, 8_000) { r.stop() }
        }, ended, { Long.MAX_VALUE / 4 })
        r.start()
        assertTrue(ended.latch.await(20, TimeUnit.SECONDS))
        assertEquals(8_000L, assertPattern((finish(t) as Finalizer.Result.Done).file))
    }

    @Test fun `disk filling up stops in time and keeps everything written`() {
        val t = target()
        var left = Recorder.RESERVE + 2_000_000L
        val (r, e) = record(t, 600, free = { left -= 20_000; left })
        assertEquals(Recorder.End.DISK_FULL, e.end)
        assertTrue(r.writtenFrames > 0)
        assertEquals(r.writtenFrames, assertPattern((finish(t) as Finalizer.Result.Done).file))
    }

    @Test fun `a write error in the middle keeps what came before it`() {
        val t = target()
        var written = 0
        val (_, e) = record(t, 60, open = { f ->
            val real = SegmentWriter.FileOut(f)
            object : SegmentWriter.Out by real {
                override fun write(b: ByteArray, n: Int) {
                    written += n
                    if (written > 200_000) {
                        real.write(b, 101) // half a chunk, and half a sample
                        throw IOException("ENOSPC")
                    }
                    real.write(b, n)
                }
            }
        })
        assertEquals(Recorder.End.WRITE_FAILED, e.end)
        assertTrue(assertPattern((finish(t) as Finalizer.Result.Done).file) >= 99_000)
    }

    @Test fun `a disk that stalls loses nothing`() {
        val t = target()
        var writes = 0
        val (r, _) = record(t, 30, open = { f ->
            val real = SegmentWriter.FileOut(f)
            object : SegmentWriter.Out by real {
                override fun write(b: ByteArray, n: Int) {
                    if (++writes == 300) Thread.sleep(3_000)
                    real.write(b, n)
                }
            }
        })
        assertEquals(30L * spec.rate, r.writtenFrames)
        assertPattern((finish(t) as Finalizer.Result.Done).file)
    }

    @Test fun `pause, resume and markers`() {
        val t = target()
        val ended = Ended()
        val position = longArrayOf(0)
        val r = Recorder(t, wav, { PatternSource(spec, { System.nanoTime() / 1_000_000 }, position) }, ended, { Long.MAX_VALUE / 4 })
        r.start()
        Thread.sleep(600)
        r.pause()
        Thread.sleep(300)
        val atPause = r.frames
        Thread.sleep(400)
        assertEquals(atPause, r.frames)
        r.resume()
        Thread.sleep(500)
        val mark = r.mark(backMs = 30_000)
        assertEquals(0L, mark)
        r.stop()
        assertTrue(ended.latch.await(5, TimeUnit.SECONDS))
        assertEquals(r.writtenFrames, assertPattern((finish(t) as Finalizer.Result.Done).file))
        assertEquals(listOf("begin", "pause", "resume", "mark", "stop"), Journal.read(t.journal).map { it.type })
    }

    @Test fun `quiet is counted anew once nothing silences the microphone`() {
        val t = target()
        val ended = Ended()
        lateinit var r: Recorder
        lateinit var events: SourceEvents
        var given = 0L
        r = Recorder(t, wav, { e ->
            events = e
            object : PcmSource {
                override fun read(buffer: ByteArray): Int {
                    if (given == 2L * spec.rate) events.onSilenced(true)
                    if (given == 20L * spec.rate) events.onSilenced(false)
                    if (given >= 21L * spec.rate) {
                        r.stop()
                        Thread.sleep(5)
                        return 0
                    }
                    buffer.fill(0)
                    given += buffer.size / 2
                    return buffer.size
                }
                override fun close() {}
            }
        }, ended, { Long.MAX_VALUE / 4 })
        r.start()
        assertTrue(ended.latch.await(20, TimeUnit.SECONDS))
        assertEquals(1L * spec.rate, r.quietFrames) // the second since then, and not the call before it
    }

    @Test fun `stop while paused ends`() {
        val t = target()
        val ended = Ended()
        val r = Recorder(t, wav, { PatternSource(spec, { System.nanoTime() / 1_000_000 }, longArrayOf(0)) }, ended, { Long.MAX_VALUE / 4 })
        r.start()
        Thread.sleep(200)
        r.pause()
        Thread.sleep(200)
        r.stop()
        assertTrue("still paused, and on its way to the end", r.paused && r.stopping)
        assertTrue(ended.latch.await(5, TimeUnit.SECONDS))
    }

    @Test fun `a crash at any step of saving is repaired by running again`() {
        for (at in listOf("encoded", "renamed", "described")) {
            val t = target()
            record(t, 5)
            try {
                finish(t) { if (it == at) throw InterruptedException(at) }
                throw AssertionError("did not stop at $at")
            } catch (_: InterruptedException) {
            }
            assertTrue("raw audio is still there after $at", t.segments().isNotEmpty())
            val d = finish(t) as Finalizer.Result.Done
            assertEquals(5L * spec.rate, assertPattern(d.file))
            assertTrue(t.segments().isEmpty())
        }
    }

    @Test fun `a finished file that fails the check does not cost the raw audio`() {
        val t = target()
        record(t, 5)
        val broken = object : Encoder by WavEncoder {
            override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) {
                WavEncoder.encode(pcm, frames, profile, out)
                RandomAccessFile(out, "rw").use { it.setLength(out.length() / 2) }
            }
        }
        assertTrue(Finalizer({ broken }).run(t, true) is Finalizer.Result.Failed)
        assertFalse(t.isFinished)
        assertEquals(5L * spec.rate, assertPattern((finish(t) as Finalizer.Result.Done).file))
    }

    @Test fun `killed before the first sample`() {
        assertEquals(Finalizer.Result.Empty, finish(target()))
        assertEquals(Finalizer.Result.Empty, finish(RecordingDir(tmp.newFolder())))
    }

    @Test fun `a mark that cannot be written waits for the next time`() {
        val t = RecordingDir(tmp.newFolder())
        // A folder that is not empty, where the mark is written first, stands for a disk that refuses.
        val inTheWay = File(t.dir, "empty.tmp").apply { mkdirs(); File(this, "a").createNewFile() }
        assertEquals(Finalizer.Result.Empty, finish(t))
        assertFalse(t.isEmpty)
        inTheWay.deleteRecursively()
        assertEquals(Finalizer.Result.Empty, finish(t))
        assertTrue(t.isEmpty)
    }

    @Test fun `an encoder that breaks in any way fails, and costs no raw audio`() {
        val t = target()
        record(t, 5)
        val broken = object : Encoder by WavEncoder {
            override fun encode(pcm: Pcm, frames: Long, profile: Profile, out: File) {
                out.writeBytes(ByteArray(100))
                throw NullPointerException()
            }
        }
        assertEquals(Finalizer.Result.Failed("NullPointerException"), Finalizer({ broken }).run(t, true))
        assertTrue(t.segments().isNotEmpty())
        assertFalse(File(t.dir, "audio.part").exists())
        assertEquals(5L * spec.rate, assertPattern((finish(t) as Finalizer.Result.Done).file))
    }

    @Test fun `a damaged description of a finished recording costs no raw audio`() {
        val t = target()
        t.segment(0).writeBytes(byteArrayOf(1, 2, 3, 4))
        t.done.writeText("{")
        assertTrue(finish(t) is Finalizer.Result.Failed)
        assertEquals(4L, t.segment(0).length())
    }

    @Test fun `half a journal line is skipped`() {
        val f = tmp.newFile()
        Journal(f).use { it.add("mark", 5) }
        f.appendText("""{"e":"mar""")
        assertEquals(1, Journal.read(f).size)
    }

    @Test fun `more than 4 GB gets a header that can say so`() {
        val big = 5_000_000_000L
        val f = tmp.newFile()
        f.writeBytes(Wav.header(spec, big))
        assertEquals("RF64", String(f.readBytes(), 0, 4))
        assertEquals(big, Wav.dataBytes(f))
        f.writeBytes(Wav.header(spec, 1_000))
        assertEquals("RIFF", String(f.readBytes(), 0, 4))
        assertEquals(1_000L, Wav.dataBytes(f))
    }

    /** 12 hours of 48 kHz audio as fast as the computer allows, without storing it. */
    @Test fun `twelve hours, every frame counted, memory flat`() {
        val full = Profile("test", AudioSpec(48_000, 1), Container.WAV, 0, Input.MIC)
        val total = 12L * 3600 * 48_000
        var bytes = 0L
        val ended = Ended()
        var sent = 0L
        lateinit var r: Recorder
        r = Recorder(target(full), full, {
            object : PcmSource {
                override fun read(buffer: ByteArray): Int {
                    if (sent >= total) {
                        r.stop()
                        return 0
                    }
                    sent += buffer.size / 2
                    return buffer.size
                }
                override fun close() {}
            }
        }, ended, { Long.MAX_VALUE / 4 }, {
            object : SegmentWriter.Out {
                override fun write(b: ByteArray, n: Int) { bytes += n }
                override fun sync() {}
                override fun close() {}
            }
        })
        fun used() = Runtime.getRuntime().run { gc(); totalMemory() - freeMemory() }
        val before = used()
        r.start()
        assertTrue(ended.latch.await(80, TimeUnit.SECONDS))
        assertEquals(total, r.writtenFrames)
        assertEquals(total * 2, bytes)
        assertTrue("grew by ${used() - before}", used() - before < 8_000_000)
    }
}

class RewindTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val timeout: Timeout = Timeout.seconds(60)
    private val spec = AudioSpec(8_000, 1)
    private val wav = Profile("test", spec, Container.WAV, 0, Input.MIC)

    /** Waits for the writer now and then, so that real time does not matter, and dies after [until] frames. */
    private inner class Quick(val position: LongArray, val until: Long, val gate: () -> Boolean) : PcmSource {
        private val p = PatternSource(spec, { 0 }, position, paced = false)
        override fun read(buffer: ByteArray): Int {
            while (!gate()) Thread.sleep(1)
            return if (position[0] >= until) { Thread.sleep(5); 0 } else p.read(buffer)
        }
        override fun close() = p.close()
    }

    private fun record(rewind: Rewind, after: (SourceEvents) -> PcmSource, during: (Recorder) -> Unit): IntArray {
        val t = RecordingDir(tmp.newFolder()).also { it.meta.writeAtomically(RecordingDir.Meta(wav, 1, "UTC", null).toJson().toString()) }
        val latch = CountDownLatch(1)
        val taken = CountDownLatch(1)
        val r = Recorder(t, wav, { e -> if (taken.count > 0) rewind.take(e).also { taken.countDown() } else after(e) }, object : Recorder.Listener {
            override fun onChange() {}
            override fun onEnd(end: Recorder.End) = latch.countDown()
        }, { Long.MAX_VALUE / 4 }, reachesBack = true)
        r.start()
        // Whatever is heard before the handover still pushes out the oldest sound, as it should.
        assertTrue(taken.await(10, TimeUnit.SECONDS))
        during(r)
        r.stop()
        assertTrue(latch.await(30, TimeUnit.SECONDS))
        val b = (Finalizer({ WavEncoder }).run(t, false) as Finalizer.Result.Done).file.readBytes()
        return IntArray((b.size - Wav.HEADER) / 2) { (b[Wav.HEADER + 2 * it].toInt() and 0xFF) or ((b[Wav.HEADER + 2 * it + 1].toInt() and 0xFF) shl 8) }
    }

    private fun assertContinues(got: IntArray, first: Long) = got.forEachIndexed { i, v -> if (v != PatternSource.sample(first + i)) throw AssertionError("sample $i") }

    @Test fun `keeps only the last stretch, and goes on from it without a gap`() {
        val position = longArrayOf(0)
        val open = java.util.concurrent.atomic.AtomicLong(100L * spec.rate)
        val rewind = Rewind(spec, 30, { Quick(position, Long.MAX_VALUE, { position[0] < open.get() }) }, {})
        rewind.start()
        while (position[0] < open.get()) Thread.sleep(2)
        Thread.sleep(50)
        assertEquals(30L * spec.rate, rewind.frames)
        val got = record(rewind, { error("the open microphone goes on") }) {
            open.addAndGet(7L * spec.rate)
            while (position[0] < open.get()) Thread.sleep(2)
            Thread.sleep(50)
        }
        assertEquals(37 * spec.rate, got.size)
        assertContinues(got, 70L * spec.rate)
    }

    @Test fun `nothing that was heard is let go while a recording is made ready`() {
        val position = longArrayOf(0)
        val open = java.util.concurrent.atomic.AtomicLong(40L * spec.rate)
        val rewind = Rewind(spec, 30, { Quick(position, Long.MAX_VALUE, { position[0] < open.get() }) }, {})
        fun hear(seconds: Int) {
            open.addAndGet(seconds.toLong() * spec.rate)
            while (position[0] < open.get()) Thread.sleep(2)
            Thread.sleep(50)
        }
        rewind.start()
        hear(0)
        assertEquals(30L * spec.rate, rewind.hold(true))
        hear(2)
        assertEquals(32L * spec.rate, rewind.frames)
        rewind.hold(false) // it did not start, and listening goes on as before
        hear(1)
        assertEquals(30L * spec.rate, rewind.frames)
        rewind.close()
        open.set(Long.MAX_VALUE)
    }

    @Test fun `stopping at once still saves everything that was kept`() {
        val position = longArrayOf(0)
        val rewind = Rewind(spec, 300, { Quick(position, Long.MAX_VALUE, { position[0] < 300L * spec.rate }) }, {})
        rewind.start()
        while (rewind.frames < 300L * spec.rate) Thread.sleep(2)
        assertContinues(record(rewind, { error("") }) { }.also { assertTrue(it.size >= 299 * spec.rate) }, 0)
    }

    @Test fun `a microphone lost right after the start is opened again`() {
        val position = longArrayOf(0)
        val rewind = Rewind(spec, 30, { Quick(position, 5L * spec.rate, { true }) }, {})
        rewind.start()
        while (rewind.frames < 5L * spec.rate) Thread.sleep(2)
        val got = record(rewind, { Quick(position, 9L * spec.rate, { true }) }) { while (position[0] < 9L * spec.rate) Thread.sleep(2); Thread.sleep(50) }
        assertContinues(got, 0)
        assertEquals(9 * spec.rate, got.size)
    }
}

class LockTest {
    @Test fun `a lock is written, read back, and keeps a recording away from what works by itself`() {
        val open = UserMeta("א", tags = listOf("ב"))
        val shut = open.copy(locked = true)
        assertTrue(open.isOpen && !shut.isOpen && !open.copy(deletedAt = 5).isOpen)
        assertEquals(shut, UserMeta.parse(shut.toJson().toString()))
        assertEquals(open, UserMeta.parse(open.toJson().toString()))
        // Hebrew letters count twice, and no letter is cut in the middle
        assertEquals("שלום", fit("שלום עולם", 9))
        assertEquals("א", fit("א🎙", 5))
        assertEquals("note", fit("note", 4))
        // Files from before there were locks
        assertTrue(!open.toJson().has("locked"))
    }
}

class EmbeddedTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun recording(container: Container, audio: ByteArray): RecordingDir {
        val d = RecordingDir(tmp.newFolder())
        val profile = Profile("meeting", AudioSpec(8_000, 1), container, 0, Input.MIC)
        val name = "audio.${container.extension}"
        File(d.dir, name).writeBytes(audio)
        d.peaks.writeBytes(byteArrayOf(1, 2, 3))
        d.done.writeAtomically(
            RecordingDir.Meta(profile, 5, "UTC", null).toJson().put("file", name).put("frames", 100).put("sha256", "x").put("bytes", audio.size)
                .put("recovered", false).put("markers", org.json.JSONArray()).toString(),
        )
        d.user.writeAtomically(UserMeta("ישיבה עם דנה", "עבודה", listOf("א", "ב"), true, 0, 900, listOf(Marker(7, "כאן"), Marker(9, null)), Edits(listOf(Op(Op.Type.CUT, 5, 9), Op(Op.Type.LEVEL, value = 3.5)))).toJson().toString())
        return d
    }

    private fun roundTrip(d: RecordingDir, audio: ByteArray) {
        val copy = tmp.newFile()
        copy.outputStream().use { Embedded.write(d, d.readInfo(), it) }
        java.nio.channels.FileChannel.open(copy.toPath()).use { ch ->
            val f = Embedded.read(ch)!!
            assertTrue(byteArrayOf(1, 2, 3).contentEquals(f.peaks))
            assertEquals(d.readUser().copy(positionMs = 0), UserMeta.parse(f.json.getJSONObject("user").toString()))
            val out = java.io.ByteArrayOutputStream()
            Embedded.restore(ch, f, out)
            assertTrue(audio.contentEquals(out.toByteArray()))
        }
        assertTrue(copy.length() > audio.size)
    }

    @Test fun `wav copy describes itself and gives the audio back unchanged`() {
        val audio = Wav.header(AudioSpec(8_000, 1), 200) + ByteArray(200) { it.toByte() }
        roundTrip(recording(Container.WAV, audio), audio)
    }

    @Test fun `m4a copy describes itself and gives the audio back unchanged`() {
        fun box(type: String, n: Int) = java.nio.ByteBuffer.allocate(8 + n).putInt(8 + n).put(type.toByteArray()).array()
        val audio = box("ftyp", 16) + box("mdat", 1000) + box("moov", 50)
        roundTrip(recording(Container.M4A, audio), audio)
    }

    @Test fun `flac, mp3 and ogg copies give the audio back unchanged`() {
        val head = "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + ByteArray(34) { 7 }
        for (audio in listOf(head + ByteArray(300) { it.toByte() }, head.clone().also { it[4] = 0 } + byteArrayOf(0x84.toByte(), 0, 0, 3, 1, 2, 3) + ByteArray(90) { 9 })) roundTrip(recording(Container.FLAC, audio), audio)
        for (audio in listOf(byteArrayOf(-1, -5) + ByteArray(400) { it.toByte() }, "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, 0, 10) + ByteArray(10) + byteArrayOf(-1, -5) + ByteArray(400))) roundTrip(recording(Container.MP3, audio), audio)
        val ogg = "OggS".toByteArray() + ByteArray(500) { it.toByte() }
        roundTrip(recording(Container.OGG, ogg), ogg)
    }

    @Test fun `only strictly built files from elsewhere are kept as they are`() {
        fun fits(b: ByteArray) = java.nio.channels.FileChannel.open(tmp.newFile().apply { writeBytes(b) }.toPath()).use(Embedded::fits)
        fun box(type: String, n: Int, promised: Int = 8 + n) = java.nio.ByteBuffer.allocate(8 + n).putInt(promised).put(type.toByteArray()).array()
        val wav = Wav.header(AudioSpec(8_000, 1), 200) + ByteArray(200)
        assertTrue(fits(wav))
        assertFalse(fits(wav + ByteArray(5)))
        assertFalse(fits(wav.clone().also { it[4] = 0 }))
        assertTrue(fits(box("ftyp", 16) + box("moov", 5) + box("mdat", 100)))
        assertFalse(fits(box("ftyp", 16) + box("moov", 5) + box("mdat", 100, 0)))
        assertFalse(fits(box("ftyp", 16) + box("mdat", 100, 400)))
    }

    @Test fun `other files are not ours`() {
        for (b in listOf(ByteArray(0), ByteArray(500), "RIFFxxxxWAVEdata".toByteArray(), "ID3".toByteArray() + ByteArray(90), "fLaC".toByteArray() + ByteArray(90), "OggS".toByteArray() + ByteArray(20), "OggS".toByteArray() + ByteArray(90), ByteArray(64) { 0x7F })) {
            val f = tmp.newFile().apply { writeBytes(b) }
            java.nio.channels.FileChannel.open(f.toPath()).use { assertEquals(null, Embedded.read(it)) }
        }
    }
}
