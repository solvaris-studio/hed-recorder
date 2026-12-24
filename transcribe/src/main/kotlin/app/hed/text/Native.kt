package app.hed.text

/** Only for [EngineService], which has a process of its own. */
internal object Native {
    init {
        System.loadLibrary("hedtext")
    }

    @JvmStatic external fun load(model: String, vad: String, threads: Int, libraries: String): String
    @JvmStatic external fun plan(pcm: String, from: Int): IntArray
    /** The words as UTF-8 lines, their times, and how sure each one is. */
    @JvmStatic external fun words(pcm: String, from: Int, to: Int, hint: String): Array<Any>?
    @JvmStatic external fun stop(on: Boolean)
}
