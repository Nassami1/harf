package app.harf.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The floating orb that appears beside any text field, plus the live-transcript pill and the
 * drag-to-dismiss target. Uses TYPE_ACCESSIBILITY_OVERLAY, so no "draw over apps" permission is needed.
 */
class BubbleOverlay(private val ctx: Context, private val callbacks: Callbacks) {

    interface Callbacks {
        fun onTap()
        fun onHoldStart()
        fun onHoldEnd()
        fun onDismissed()
    }

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val dm get() = ctx.resources.displayMetrics
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm)

    val orb = OrbView(ctx)
    private val preview = TextView(ctx)
    private val dismiss = FrameLayout(ctx)

    private var orbParams = baseParams()
    private val previewParams = baseParams().apply {
        width = (dm.widthPixels - dp(40f)).toInt()
        height = WindowManager.LayoutParams.WRAP_CONTENT
        flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
    }
    private val dismissParams = baseParams().apply {
        width = dp(64f).toInt(); height = dp(64f).toInt()
        flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        y = dp(48f).toInt()
    }

    private var orbShown = false
    private var previewShown = false
    private var dismissShown = false
    private var expanded = false

    private fun baseParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    init {
        val font = ResourcesCompat.getFont(ctx, R.font.vazirmatn_medium) ?: Typeface.DEFAULT
        preview.apply {
            typeface = font
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.START
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER
            setPadding(dp(18f).toInt(), dp(12f).toInt(), dp(18f).toInt(), dp(12f).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#E61A0B3D"), Color.parseColor("#E62A0F5C"))
            ).apply {
                cornerRadius = dp(22f)
                setStroke(dp(1.2f).toInt(), Color.parseColor("#887C4DFF"))
            }
            elevation = dp(6f)
            alpha = 0f
        }
        dismiss.apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC1A0B3D"))
                setStroke(dp(2f).toInt(), Color.parseColor("#FFFF4FD8"))
            }
            addView(TextView(ctx).apply {
                text = "✕"; setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
        }
        orb.setOnTouchListener(TouchHandler())
        applySize(false)
    }

    private fun orbRadiusPx() = dp(Prefs.bubbleSizeDp.toFloat()) / 2f

    /** Small window when idle, larger window while listening so the aurora has room to bloom. */
    private fun applySize(big: Boolean) {
        val r = orbRadiusPx()
        val oldSize = orbParams.width
        val size = (r * if (big) 3.4f else 1.7f).toInt()
        orb.orbRadius = r
        if (orbParams.x == 0 && orbParams.y == 0 && oldSize <= 0) {
            val sx = Prefs.bubbleX; val sy = Prefs.bubbleY
            orbParams.x = if (sx >= 0) sx else dm.widthPixels - size
            orbParams.y = if (sy >= 0) sy else (dm.heightPixels * 0.42f).toInt()
        } else if (oldSize > 0) {
            orbParams.x -= (size - oldSize) / 2
            orbParams.y -= (size - oldSize) / 2
        }
        orbParams.width = size
        orbParams.height = size
        expanded = big
        if (orbShown) wm.updateViewLayout(orb, orbParams)
    }

    fun refreshSize() = applySize(expanded)

    fun show() {
        if (orbShown) return
        try {
            wm.addView(orb, orbParams); orbShown = true
            orb.scaleX = 0.3f; orb.scaleY = 0.3f; orb.alpha = 0f
            orb.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
                .setInterpolator(OvershootInterpolator(1.6f)).start()
        } catch (_: Throwable) {
        }
    }

    fun hide() {
        if (!orbShown) return
        hidePreview()
        orb.animate().scaleX(0.3f).scaleY(0.3f).alpha(0f).setDuration(160).withEndAction {
            if (orbShown) { try { wm.removeView(orb) } catch (_: Throwable) {}; orbShown = false }
        }.start()
    }

    val isShown get() = orbShown

    fun setListening(on: Boolean) {
        applySize(on)
        orb.mode = if (on) OrbView.Mode.LISTENING else orb.mode
    }

    fun setProcessing() {
        orb.mode = OrbView.Mode.PROCESSING
    }

    fun setDone(ok: Boolean) {
        applySize(false)
        orb.mode = if (ok) OrbView.Mode.DONE else OrbView.Mode.IDLE
        hidePreview()
    }

    fun showPreview(text: String) {
        if (text.isBlank()) return
        preview.text = text
        val orbCenterY = orbParams.y + orbParams.height / 2
        previewParams.y = if (orbCenterY > dm.heightPixels * 0.3f)
            (orbCenterY - orbRadiusPx() * 1.8f - dp(90f)).toInt().coerceAtLeast(dp(24f).toInt())
        else (orbCenterY + orbRadiusPx() * 1.8f).toInt()
        try {
            if (!previewShown) {
                wm.addView(preview, previewParams); previewShown = true
                preview.translationY = dp(12f)
                preview.animate().alpha(1f).translationY(0f).setDuration(200).start()
            } else wm.updateViewLayout(preview, previewParams)
        } catch (_: Throwable) {
        }
    }

    fun hidePreview() {
        if (!previewShown) return
        preview.animate().alpha(0f).setDuration(180).withEndAction {
            if (previewShown) { try { wm.removeView(preview) } catch (_: Throwable) {}; previewShown = false }
        }.start()
    }

    fun destroy() {
        listOf(orb to orbShown, preview to previewShown, dismiss to dismissShown).forEach { (v, s) ->
            if (s) try { wm.removeView(v) } catch (_: Throwable) {}
        }
        orbShown = false; previewShown = false; dismissShown = false
    }

    private fun showDismissTarget(on: Boolean) {
        try {
            if (on && !dismissShown) {
                wm.addView(dismiss, dismissParams); dismissShown = true
                dismiss.alpha = 0f; dismiss.animate().alpha(1f).setDuration(150).start()
            } else if (!on && dismissShown) {
                wm.removeView(dismiss); dismissShown = false
            }
        } catch (_: Throwable) {
        }
    }

    private fun overDismiss(): Boolean {
        val cx = orbParams.x + orbParams.width / 2f
        val cy = orbParams.y + orbParams.height / 2f
        val tx = dm.widthPixels / 2f
        val ty = dm.heightPixels - dp(48f) - dp(32f)
        return hypot(cx - tx, cy - ty) < dp(80f)
    }

    private fun haptic(type: Int = HapticFeedbackConstants.KEYBOARD_TAP) {
        if (Prefs.haptics) orb.performHapticFeedback(type)
    }

    private inner class TouchHandler : View.OnTouchListener {
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 1.5f
        private var downX = 0f; private var downY = 0f
        private var startX = 0; private var startY = 0
        private var dragging = false
        private var holding = false
        private val holdRunnable = Runnable {
            if (!dragging && Prefs.holdToTalk) {
                holding = true
                haptic(HapticFeedbackConstants.LONG_PRESS)
                callbacks.onHoldStart()
            }
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = orbParams.x; startY = orbParams.y
                    dragging = false; holding = false
                    orb.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    if (orb.mode == OrbView.Mode.IDLE || orb.mode == OrbView.Mode.DONE) main.postDelayed(holdRunnable, 380)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && !holding && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        main.removeCallbacks(holdRunnable)
                        showDismissTarget(true)
                    }
                    if (dragging) {
                        orbParams.x = (startX + dx).toInt()
                        orbParams.y = (startY + dy).toInt()
                        try { wm.updateViewLayout(orb, orbParams) } catch (_: Throwable) {}
                        dismiss.scaleX = if (overDismiss()) 1.25f else 1f
                        dismiss.scaleY = dismiss.scaleX
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(holdRunnable)
                    orb.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    when {
                        dragging -> {
                            val gone = overDismiss()
                            showDismissTarget(false)
                            if (gone) { haptic(HapticFeedbackConstants.LONG_PRESS); callbacks.onDismissed() } else snapToEdge()
                        }
                        holding -> callbacks.onHoldEnd()
                        e.actionMasked == MotionEvent.ACTION_UP -> { haptic(); callbacks.onTap() }
                    }
                    dragging = false; holding = false
                }
            }
            return true
        }
    }

    private fun snapToEdge() {
        val w = orbParams.width
        val margin = w / 2 - orbRadiusPx().toInt()
        val center = orbParams.x + w / 2
        val endX = if (center < dm.widthPixels / 2) -margin + dp(6f).toInt()
        else dm.widthPixels - w + margin - dp(6f).toInt()
        val startX = orbParams.x
        orbParams.y = orbParams.y.coerceIn(dp(40f).toInt(), dm.heightPixels - w - dp(40f).toInt())
        ValueAnimator.ofInt(startX, endX).apply {
            duration = 280
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener {
                orbParams.x = it.animatedValue as Int
                if (orbShown) try { wm.updateViewLayout(orb, orbParams) } catch (_: Throwable) {}
            }
            start()
        }
        Prefs.bubbleX = endX; Prefs.bubbleY = orbParams.y
    }
}
