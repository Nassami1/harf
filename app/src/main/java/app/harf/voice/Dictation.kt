package app.harf.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * One dictation: microphone → tinyasr live session (partial text as you speak) → full-context
 * final pass when you stop. Callbacks arrive on the main thread.
 */
class Dictation(private val ctx: Context, private val listener: Listener) {

    interface Listener {
        fun onStarted() {}
        fun onLevel(level: Float) {}
        fun onPartial(text: String) {}
        fun onProcessing() {}
        fun onFinal(text: String)
        fun onError(message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val engine = AsrEngine.handler
    @Volatile private var recording = false
    @Volatile private var cancelled = false
    private var recorderThread: Thread? = null
    private var session = 0L

    // owned by the engine thread
    private val committed = ArrayList<String>()
    private var partial = ArrayList<String>()

    val isActive get() = recording

    fun start(contextTitle: String? = null): Boolean {
        if (recording) return false
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            listener.onError("دسترسی میکروفون داده نشده است")
            return false
        }
        if (AsrEngine.state.value != AsrEngine.State.READY) {
            AsrEngine.ensureLoaded(ctx)
            listener.onError("مدل فارسی هنوز در حال آماده شدن است…")
            return false
        }
        recording = true
        cancelled = false
        val beam = if (Prefs.accurate) 4 else 1
        engine.post {
            committed.clear(); partial.clear()
            session = NativeAsr.sessionNew(AsrEngine.models, AsrEngine.LANG, beam, false)
            if (session != 0L && contextTitle != null && Prefs.contextBias) NativeAsr.setContext(session, contextTitle)
            if (session == 0L) {
                recording = false
                main.post { listener.onError("شروع تشخیص گفتار ناموفق بود") }
            }
        }
        recorderThread = Thread({ recordLoop() }, "harf-mic").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        listener.onStarted()
        return true
    }

    /** Stop listening and produce the final, full-context text. */
    fun stop() {
        if (!recording) return
        recording = false
        recorderThread?.join(400)
        listener.onProcessing()
        engine.post {
            if (session == 0L) return@post
            val events = NativeAsr.finish(session)
            handleEvents(events)
            NativeAsr.sessionFree(session)
            session = 0L
            val text = cleanFinal(joinWords(committed + partial))
            if (!cancelled) main.post { listener.onFinal(text) }
        }
    }

    fun cancel() {
        cancelled = true
        stop()
    }

    @SuppressLint("MissingPermission")
    private fun recordLoop() {
        val rate = 16000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT,
                maxOf(minBuf, rate * 4 / 5 * 4)
            )
        } catch (t: Throwable) {
            null
        }
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            recording = false
            main.post { listener.onError("میکروفون در دسترس نیست") }
            rec?.release()
            return
        }
        val chunk = 640 // 40 ms
        try {
            rec.startRecording()
            while (recording) {
                val buf = FloatArray(chunk)
                val n = rec.read(buf, 0, chunk, AudioRecord.READ_BLOCKING)
                if (n <= 0) continue
                var sum = 0.0
                for (i in 0 until n) sum += buf[i] * buf[i]
                val rms = sqrt(sum / n).toFloat()
                val level = (rms * 9f).coerceIn(0f, 1f)
                main.post { listener.onLevel(level) }
                engine.post {
                    if (session == 0L) return@post
                    handleEvents(NativeAsr.push(session, buf, n))
                    if (Prefs.livePreview && !cancelled) {
                        val t = joinWords(committed + partial)
                        main.post { listener.onPartial(t) }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e("HarfDictation", "record failed", t)
        } finally {
            try { rec.stop() } catch (_: Throwable) {}
            rec.release()
            main.post { listener.onLevel(0f) }
        }
    }

    private fun words(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).optString("text"))
        return out
    }

    private fun handleEvents(json: String?) {
        if (json.isNullOrEmpty() || json == "[]") return
        val arr = try { JSONArray(json) } catch (_: Throwable) { return }
        for (i in 0 until arr.length()) {
            val e: JSONObject = arr.getJSONObject(i)
            when (e.optString("type")) {
                "commit" -> committed.addAll(words(e.optJSONArray("words")))
                "replace" -> { committed.clear(); committed.addAll(words(e.optJSONArray("words"))) }
                "partial" -> partial = ArrayList(words(e.optJSONArray("open")) + words(e.optJSONArray("tail")))
            }
        }
    }

    private fun joinWords(list: List<String>): String {
        val sb = StringBuilder()
        for (w in list) {
            if (w.isEmpty()) continue
            if (w.isBlank() && w.contains('\n')) {
                if (Prefs.paragraphs) {
                    while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1)
                    sb.append(w)
                } else if (sb.isNotEmpty() && !sb.last().isWhitespace()) sb.append(' ')
                continue
            }
            if (sb.isNotEmpty() && !sb.last().isWhitespace()) sb.append(' ')
            sb.append(w)
        }
        return sb.toString()
    }

    private fun cleanFinal(s: String): String {
        var t = s.trim()
        if (t.endsWith("...")) t = t.dropLast(3).trimEnd()
        if (t.endsWith("…")) t = t.dropLast(1).trimEnd()
        return t
    }
}
