package app.harf.voice

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat

/**
 * Optional voice keyboard: a full-width aurora orb. Works in every app that accepts a keyboard,
 * even where the floating orb cannot reach.
 */
class HarfIme : InputMethodService(), Dictation.Listener {

    private lateinit var orb: OrbView
    private lateinit var status: TextView
    private lateinit var dictation: Dictation
    private val main = Handler(Looper.getMainLooper())
    private var font: Typeface? = null

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    override fun onCreateInputView(): View {
        AsrEngine.ensureLoaded(this)
        dictation = Dictation(this, this)
        font = ResourcesCompat.getFont(this, R.font.vazirmatn_medium)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#FF120A2A"), Color.parseColor("#FF1E0D45"))
            )
            setPadding(0, dp(8f).toInt(), 0, dp(10f).toInt())
        }
        status = TextView(this).apply {
            typeface = font
            setTextColor(Color.parseColor("#E6FFFFFF"))
            textSize = 15f
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.START
            textDirection = View.TEXT_DIRECTION_RTL
            setPadding(dp(16f).toInt(), dp(4f).toInt(), dp(16f).toInt(), 0)
            text = "برای نوشتن، روی گوی لمس کنید"
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(48f).toInt()))

        orb = OrbView(this).apply {
            orbRadius = dp(38f)
            setOnClickListener {
                if (Prefs.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (dictation.isActive) dictation.stop() else if (mode != OrbView.Mode.PROCESSING) {
                    val hint = currentInputEditorInfo?.hintText?.toString()
                    if (dictation.start(hint)) mode = OrbView.Mode.LISTENING
                }
            }
        }
        root.addView(orb, LinearLayout.LayoutParams(-1, dp(170f).toInt()))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(10f).toInt(), 0, dp(10f).toInt(), 0)
        }
        row.addView(key("🌐") { switchKeyboard() }, keyLp(1f))
        row.addView(key("،") { commit("،") }, keyLp(1f))
        row.addView(key("فاصله") { commit(" ") }, keyLp(3f))
        row.addView(key("؟") { commit("؟") }, keyLp(1f))
        row.addView(repeatKey("⌫") { backspace() }, keyLp(1f))
        row.addView(key("⏎") { enter() }, keyLp(1.2f))
        root.addView(row, LinearLayout.LayoutParams(-1, dp(50f).toInt()))
        return root
    }

    private fun keyLp(w: Float) = LinearLayout.LayoutParams(0, -1, w).apply {
        setMargins(dp(3f).toInt(), dp(3f).toInt(), dp(3f).toInt(), dp(3f).toInt())
    }

    private fun key(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        typeface = font
        textSize = if (label.length > 2) 14f else 19f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = dp(12f)
            setColor(Color.parseColor("#22FFFFFF"))
            setStroke(dp(1f).toInt(), Color.parseColor("#337C4DFF"))
        }
        setOnClickListener {
            if (Prefs.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            action()
        }
    }

    private fun repeatKey(label: String, action: () -> Unit): View {
        val v = key(label, action)
        val repeater = object : Runnable {
            override fun run() { action(); main.postDelayed(this, 60) }
        }
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (Prefs.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    action(); main.postDelayed(repeater, 420)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> main.removeCallbacks(repeater)
            }
            true
        }
        return v
    }

    private fun commit(s: String) { currentInputConnection?.commitText(s, 1) }

    private fun backspace() {
        val ic = currentInputConnection ?: return
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) ic.commitText("", 1) else ic.deleteSurroundingText(1, 0)
    }

    private fun enter() {
        val ic = currentInputConnection ?: return
        val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED &&
            (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0) {
            ic.performEditorAction(action)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun switchKeyboard() {
        if (dictation.isActive) dictation.cancel()
        val ok = if (Build.VERSION.SDK_INT >= 28) switchToPreviousInputMethod() else false
        if (!ok) getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (::dictation.isInitialized && dictation.isActive) dictation.cancel()
        if (::orb.isInitialized) orb.mode = OrbView.Mode.IDLE
        super.onFinishInputView(finishingInput)
    }

    // ---- dictation ----
    override fun onStarted() { status.text = "در حال شنیدن… حرف بزنید" }
    override fun onLevel(level: Float) = orb.setLevel(level)
    override fun onPartial(text: String) { if (text.isNotBlank()) status.text = text }
    override fun onProcessing() { orb.mode = OrbView.Mode.PROCESSING; status.text = "در حال نوشتن…" }

    override fun onFinal(text: String) {
        orb.mode = if (text.isNotBlank()) OrbView.Mode.DONE else OrbView.Mode.IDLE
        status.text = "برای نوشتن، روی گوی لمس کنید"
        if (text.isBlank()) return
        val ic = currentInputConnection ?: return
        var t = text
        if (Prefs.autoSpace) {
            val before = ic.getTextBeforeCursor(1, 0)
            if (!before.isNullOrEmpty() && !before.last().isWhitespace()) t = " $t"
        }
        ic.commitText(t, 1)
    }

    override fun onError(message: String) {
        orb.mode = OrbView.Mode.IDLE
        status.text = message
    }
}
