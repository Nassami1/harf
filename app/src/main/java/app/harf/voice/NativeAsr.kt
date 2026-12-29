package app.harf.voice

/** Thin JNI bridge to tinyasr (github.com/dkaraush/tinyasr, GPL-3.0). All calls must run on [AsrEngine]'s thread. */
object NativeAsr {
    init { System.loadLibrary("harf") }

    @JvmStatic external fun pinBigCores(): Int
    @JvmStatic external fun load(asrPath: String, vadPath: String, parPath: String?, threads: Int): Long
    @JvmStatic external fun free(models: Long)
    @JvmStatic external fun sessionNew(models: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    @JvmStatic external fun push(session: Long, pcm: FloatArray, n: Int): String?
    @JvmStatic external fun finish(session: Long): String?
    @JvmStatic external fun setContext(session: Long, title: String?)
    @JvmStatic external fun sessionFree(session: Long)
}
