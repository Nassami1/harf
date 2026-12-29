package app.harf.voice

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Owns the offline Persian model. Every native call happens on one dedicated high-priority thread,
 * pinned to the phone's big CPU cores, as tinyasr recommends.
 */
object AsrEngine {
    enum class State { IDLE, PREPARING, READY, ERROR }

    private const val TAG = "HarfEngine"
    private const val MODEL_VERSION = 1
    const val LANG = "fa"
    private val ASSETS = listOf("fa.tzf", "silero_vad.onnx", "tinypar.tpar")

    val state = MutableStateFlow(State.IDLE)
    val progress = MutableStateFlow(0f)

    private val thread = HandlerThread("harf-asr", Process.THREAD_PRIORITY_URGENT_AUDIO).apply { start() }
    val handler = Handler(thread.looper)

    @Volatile var models: Long = 0L
        private set

    fun ensureLoaded(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(this) {
            if (state.value == State.READY || state.value == State.PREPARING) return
            state.value = State.PREPARING
        }
        handler.post {
            try {
                val dir = File(app.filesDir, "models").apply { mkdirs() }
                extract(app, dir)
                val big = NativeAsr.pinBigCores()
                val threads = big.coerceIn(1, 2)
                val m = NativeAsr.load(
                    File(dir, "fa.tzf").absolutePath,
                    File(dir, "silero_vad.onnx").absolutePath,
                    File(dir, "tinypar.tpar").absolutePath,
                    threads
                )
                if (m == 0L) {
                    Prefs.modelVersion = 0 // force a fresh extract next time
                    state.value = State.ERROR
                } else {
                    models = m
                    progress.value = 1f
                    state.value = State.READY
                }
            } catch (t: Throwable) {
                Log.e(TAG, "model load failed", t)
                state.value = State.ERROR
            }
        }
    }

    private fun extract(ctx: Context, dir: File) {
        val am = ctx.assets
        val complete = Prefs.modelVersion == MODEL_VERSION && ASSETS.all { File(dir, it).length() > 0 }
        if (complete) { progress.value = 1f; return }
        val sizes = ASSETS.map { am.openFd("models/$it").use { fd -> fd.length } }
        val total = sizes.sum().toFloat()
        var done = 0L
        for ((i, name) in ASSETS.withIndex()) {
            val base = done
            val out = File(dir, "$name.tmp")
            val counting = object : FilterInputStream(am.open("models/$name")) {
                var n = 0L
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val r = super.read(b, off, len)
                    if (r > 0) { n += r; progress.value = ((base + n) / total).coerceAtMost(0.99f) }
                    return r
                }
            }
            // The build stores the models uncompressed inside the APK (AGP unpacks the .gz files).
            (counting as InputStream).use { src ->
                out.outputStream().buffered(1 shl 16).use { src.copyTo(it, 1 shl 16) }
            }
            out.renameTo(File(dir, name))
            done += sizes[i]
        }
        Prefs.modelVersion = MODEL_VERSION
    }
}
