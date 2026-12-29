package app.harf.voice

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The living "aurora orb". Idle: it breathes softly. Listening: three liquid blobs in violet, magenta and
 * cyan swell and ripple with your voice while a halo pulses. Processing: a comet arc circles the orb.
 */
class OrbView(context: Context) : View(context) {

    enum class Mode { IDLE, LISTENING, PROCESSING, DONE }

    var mode: Mode = Mode.IDLE
        set(v) {
            if (field != v) { field = v; modeSince = SystemClock.uptimeMillis(); postInvalidateOnAnimation() }
        }

    /** Radius of the solid orb, in px. The rest of the view is room for the glow. */
    var orbRadius: Float = 0f

    private var targetLevel = 0f
    private var level = 0f
    private var peak = 0f
    private var modeSince = SystemClock.uptimeMillis()
    private val start = SystemClock.uptimeMillis()

    private val violet = Color.parseColor("#7C4DFF")
    private val magenta = Color.parseColor("#FF4FD8")
    private val cyan = Color.parseColor("#22E6FF")
    private val deep = Color.parseColor("#1A0B3D")

    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val iconFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#66000000") }
    private val path = Path()
    private val rect = RectF()
    private val matrixRot = Matrix()

    fun setLevel(l: Float) {
        targetLevel = l
        if (l > peak) peak = l
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = if (orbRadius > 0) orbRadius else min(width, height) * 0.3f
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        val sinceMode = (SystemClock.uptimeMillis() - modeSince) / 1000f

        // smooth the voice level: fast attack, slow release
        level += (targetLevel - level) * (if (targetLevel > level) 0.45f else 0.12f)
        peak *= 0.97f
        val room = min(width, height) / 2f - r // space around the orb for effects

        when (mode) {
            Mode.LISTENING -> drawListening(canvas, cx, cy, r, room, t, sinceMode)
            Mode.PROCESSING -> drawProcessing(canvas, cx, cy, r, room, t)
            Mode.DONE -> drawDone(canvas, cx, cy, r, room, sinceMode)
            Mode.IDLE -> drawIdle(canvas, cx, cy, r, room, t)
        }
        if (mode == Mode.IDLE) postInvalidateDelayed(40) else postInvalidateOnAnimation()
    }

    private fun drawShadow(c: Canvas, cx: Float, cy: Float, r: Float) {
        if (android.os.Build.VERSION.SDK_INT < 28) return
        if (r * 0.25f > 0) shadowPaint.maskFilter = BlurMaskFilter(r * 0.35f, BlurMaskFilter.Blur.NORMAL)
        c.drawCircle(cx, cy + r * 0.12f, r * 1.0f, shadowPaint)
    }

    private fun drawCore(c: Canvas, cx: Float, cy: Float, r: Float, t: Float, energy: Float) {
        // rotating aurora sweep inside the orb
        val sweep = SweepGradient(cx, cy, intArrayOf(violet, magenta, cyan, violet), null)
        matrixRot.setRotate(t * 60f * (1f + energy), cx, cy)
        sweep.setLocalMatrix(matrixRot)
        corePaint.shader = sweep
        c.drawCircle(cx, cy, r, corePaint)
        // glassy depth: dark center falloff + top highlight
        corePaint.shader = RadialGradient(cx, cy + r * 0.25f, r * 1.05f,
            intArrayOf(Color.argb(150, 20, 8, 50), Color.argb(40, 20, 8, 50), Color.TRANSPARENT),
            floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, corePaint)
        corePaint.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.45f, r * 0.75f,
            intArrayOf(Color.argb(120, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, corePaint)
        rimPaint.strokeWidth = r * 0.06f
        rimPaint.color = Color.argb(90, 255, 255, 255)
        c.drawCircle(cx, cy, r - rimPaint.strokeWidth / 2f, rimPaint)
    }

    private fun drawMic(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Int = 255) {
        val s = r * 0.5f
        iconPaint.alpha = alpha; iconFill.alpha = alpha
        iconPaint.strokeWidth = s * 0.16f
        rect.set(cx - s * 0.28f, cy - s * 0.78f, cx + s * 0.28f, cy + s * 0.22f)
        c.drawRoundRect(rect, s * 0.28f, s * 0.28f, iconFill)
        rect.set(cx - s * 0.52f, cy - s * 0.45f, cx + s * 0.52f, cy + s * 0.48f)
        c.drawArc(rect, 20f, 140f, false, iconPaint)
        c.drawLine(cx, cy + s * 0.48f, cx, cy + s * 0.78f, iconPaint)
        c.drawLine(cx - s * 0.26f, cy + s * 0.8f, cx + s * 0.26f, cy + s * 0.8f, iconPaint)
    }

    private fun drawWave(c: Canvas, cx: Float, cy: Float, r: Float, t: Float) {
        // live equalizer bars inside the orb while listening
        val bars = 5
        val gap = r * 0.2f
        iconPaint.alpha = 255
        iconPaint.strokeWidth = r * 0.12f
        for (i in 0 until bars) {
            val x = cx + (i - 2) * gap
            val shape = floatArrayOf(0.45f, 0.75f, 1f, 0.75f, 0.45f)[i]
            val wob = 0.55f + 0.45f * sin(t * 9f + i * 1.3f)
            val h = r * (0.12f + shape * (0.18f + level * 0.55f) * wob)
            c.drawLine(x, cy - h, x, cy + h, iconPaint)
        }
    }

    private fun blob(c: Canvas, cx: Float, cy: Float, base: Float, amp: Float, t: Float, seed: Float, color: Int, alpha: Int) {
        path.reset()
        val n = 72
        for (i in 0..n) {
            val a = (i / n.toFloat()) * 2f * PI.toFloat()
            val d = 1f + amp * (0.55f * sin(3 * a + t * 2.1f + seed) +
                    0.3f * sin(5 * a - t * 2.9f + seed * 2) +
                    0.15f * sin(7 * a + t * 4.3f + seed * 3))
            val x = cx + cos(a) * base * d
            val y = cy + sin(a) * base * d
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        blobPaint.shader = RadialGradient(cx, cy, base * (1f + amp) * 1.1f,
            intArrayOf(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb((alpha * 0.35f).toInt(), Color.red(color), Color.green(color), Color.blue(color))),
            null, Shader.TileMode.CLAMP)
        c.drawPath(path, blobPaint)
    }

    private fun drawListening(c: Canvas, cx: Float, cy: Float, r: Float, room: Float, t: Float, since: Float) {
        val intro = min(1f, since / 0.35f)
        val e = level
        // outer halo pulsing with voice
        val haloR = r + room * (0.55f + 0.45f * e) * intro
        glowPaint.shader = RadialGradient(cx, cy, max(haloR, 1f),
            intArrayOf(Color.argb((110 + 100 * e).toInt(), 124, 77, 255), Color.argb(60, 255, 79, 216), Color.TRANSPARENT),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, haloR, glowPaint)
        // expanding ripples
        for (k in 0..2) {
            val p = ((t * 0.9f + k / 3f) % 1f)
            rimPaint.strokeWidth = r * 0.05f
            rimPaint.color = Color.argb(((1f - p) * (90 + 120 * e)).toInt(), 255, 255, 255)
            c.drawCircle(cx, cy, r + room * p * intro, rimPaint)
        }
        // liquid blobs
        val grow = room * 0.55f * intro
        blob(c, cx, cy, r + grow * (0.35f + 0.65f * e), 0.05f + 0.22f * e, t, 0f, cyan, 150)
        blob(c, cx, cy, r + grow * (0.25f + 0.5f * e), 0.05f + 0.2f * e, t * 1.2f, 2.1f, magenta, 170)
        blob(c, cx, cy, r + grow * (0.15f + 0.35f * e), 0.04f + 0.16f * e, t * 0.8f, 4.2f, violet, 210)
        val scale = 1f + 0.08f * e
        drawCore(c, cx, cy, r * scale, t, e)
        drawWave(c, cx, cy, r * scale, t)
    }

    private fun drawIdle(c: Canvas, cx: Float, cy: Float, r: Float, room: Float, t: Float) {
        val breath = 0.5f + 0.5f * sin(t * 1.8f)
        glowPaint.shader = RadialGradient(cx, cy, r + room * (0.6f + 0.3f * breath),
            intArrayOf(Color.argb(110, 124, 77, 255), Color.argb(40, 34, 230, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r + room * (0.6f + 0.3f * breath), glowPaint)
        drawShadow(c, cx, cy, r)
        drawCore(c, cx, cy, r * (1f + 0.025f * breath), t * 0.4f, 0f)
        drawMic(c, cx, cy, r)
    }

    private fun drawProcessing(c: Canvas, cx: Float, cy: Float, r: Float, room: Float, t: Float) {
        glowPaint.shader = RadialGradient(cx, cy, r + room * 0.7f,
            intArrayOf(Color.argb(120, 34, 230, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r + room * 0.7f, glowPaint)
        drawCore(c, cx, cy, r, t * 2f, 0.6f)
        val ar = r + room * 0.3f
        rect.set(cx - ar, cy - ar, cx + ar, cy + ar)
        arcPaint.strokeWidth = r * 0.12f
        val sweep = SweepGradient(cx, cy, intArrayOf(Color.TRANSPARENT, cyan, Color.WHITE), floatArrayOf(0f, 0.7f, 1f))
        matrixRot.setRotate(t * 360f, cx, cy)
        sweep.setLocalMatrix(matrixRot)
        arcPaint.shader = sweep
        c.drawArc(rect, t * 360f - 250f, 250f, false, arcPaint)
        // three dots "thinking"
        for (i in 0..2) {
            val a = (0.4f + 0.6f * ((sin(t * 7f - i * 0.9f) + 1f) / 2f))
            iconFill.alpha = (255 * a).toInt()
            c.drawCircle(cx + (i - 1) * r * 0.32f, cy, r * 0.09f, iconFill)
        }
        iconFill.alpha = 255
    }

    private fun drawDone(c: Canvas, cx: Float, cy: Float, r: Float, room: Float, since: Float) {
        val p = min(1f, since / 0.5f)
        glowPaint.shader = RadialGradient(cx, cy, r + room * p,
            intArrayOf(Color.argb((180 * (1 - p)).toInt(), 34, 230, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r + room * p, glowPaint)
        drawCore(c, cx, cy, r * (1f + 0.1f * sin(p * PI.toFloat())), since, 0f)
        // check mark
        iconPaint.alpha = 255
        iconPaint.strokeWidth = r * 0.14f
        path.reset()
        path.moveTo(cx - r * 0.32f, cy + r * 0.02f)
        path.lineTo(cx - r * 0.08f, cy + r * 0.26f)
        path.lineTo(cx + r * 0.36f, cy - r * 0.22f)
        c.drawPath(path, iconPaint)
        if (since > 0.7f) mode = Mode.IDLE
    }
}
