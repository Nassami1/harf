package app.harf.voice

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/** App settings, observable from Compose through [version]. */
object Prefs {
    private lateinit var sp: SharedPreferences
    val version = MutableStateFlow(0)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("harf", Context.MODE_PRIVATE)
    }

    private fun b(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun setB(key: String, v: Boolean) { sp.edit().putBoolean(key, v).apply(); version.value++ }

    var bubbleEnabled: Boolean get() = b("bubble", true); set(v) = setB("bubble", v)
    var onlyWhenTyping: Boolean get() = b("only_typing", true); set(v) = setB("only_typing", v)
    var haptics: Boolean get() = b("haptics", true); set(v) = setB("haptics", v)
    var autoSpace: Boolean get() = b("auto_space", true); set(v) = setB("auto_space", v)
    var paragraphs: Boolean get() = b("paragraphs", true); set(v) = setB("paragraphs", v)
    var accurate: Boolean get() = b("accurate", true); set(v) = setB("accurate", v)
    var livePreview: Boolean get() = b("preview", true); set(v) = setB("preview", v)
    var holdToTalk: Boolean get() = b("hold", true); set(v) = setB("hold", v)
    var contextBias: Boolean get() = b("context", true); set(v) = setB("context", v)

    var bubbleSizeDp: Int
        get() = sp.getInt("size", 58)
        set(v) { sp.edit().putInt("size", v).apply(); version.value++ }

    var bubbleX: Int get() = sp.getInt("bx", -1); set(v) = sp.edit().putInt("bx", v).apply()
    var bubbleY: Int get() = sp.getInt("by", -1); set(v) = sp.edit().putInt("by", v).apply()

    var modelVersion: Int get() = sp.getInt("model_ver", 0); set(v) = sp.edit().putInt("model_ver", v).apply()
}
