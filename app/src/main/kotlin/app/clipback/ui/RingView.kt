package app.clipback.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import app.clipback.R
import app.clipback.Settings
import app.clipback.Status
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The buffer itself, drawn: one spoke for each second held in memory, the newest at the top, older
 * ones moving clockwise until they drop off. Spoke length is how loud that second was.
 */
class RingView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val shown = FloatArray(Settings.BUFFER_SECONDS)
    private var flashAt = 0L
    private val animate = ValueAnimator.areAnimatorsEnabled()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun flash() { flashAt = SystemClock.uptimeMillis(); invalidate() }

    override fun onDraw(c: Canvas) {
        val n = shown.size
        val cx = width / 2f
        val cy = height / 2f
        val outer = min(cx, cy) - dp(4)
        val inner = outer * 0.70f
        paint.strokeWidth = outer * 0.062f
        val on = Status.mode == Status.Mode.LISTENING
        val held = Status.heldSeconds
        val flash = 1f - ((SystemClock.uptimeMillis() - flashAt) / 1600f).coerceIn(0f, 1f)
        var moving = flash > 0f && flashAt > 0
        synchronized(Status.levels) {
            for (i in 0 until n) {
                val target = if (on && i < held) 0.12f + 0.88f * Status.levels[n - 1 - i] else 0f
                val gap = target - shown[i]
                shown[i] = if (animate && kotlin.math.abs(gap) > 0.01f) { moving = true; shown[i] + gap * 0.18f } else target
            }
        }
        for (i in 0 until n) {
            val a = -PI / 2 + i * 2 * PI / n
            val live = on && i < held
            paint.color = context.getColor(if (!live) R.color.line else if (flash > 0f && flashAt > 0) R.color.clip else R.color.accent)
            if (live && flash <= 0f) paint.alpha = (255 * (1f - 0.62f * i / n)).toInt()
            val r = inner + paint.strokeWidth / 2 + (outer - inner - paint.strokeWidth) * shown[i]
            val r0 = inner + paint.strokeWidth / 2
            c.drawLine(
                cx + (r0 * cos(a)).toFloat(), cy + (r0 * sin(a)).toFloat(),
                cx + (maxOf(r, r0 + 0.5f) * cos(a)).toFloat(), cy + (maxOf(r, r0 + 0.5f) * sin(a)).toFloat(), paint,
            )
        }
        if (moving) postInvalidateOnAnimation()
    }
}

/** Live loudness meter for the voice setup screens. */
class LevelView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val bars = FloatArray(27)
    var active = false
        set(v) { field = v; if (!v) bars.fill(0f); invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun push(level: Float) {
        System.arraycopy(bars, 1, bars, 0, bars.size - 1)
        bars[bars.size - 1] = level
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val step = width.toFloat() / bars.size
        paint.strokeWidth = step * 0.5f
        paint.color = context.getColor(if (active) R.color.accent else R.color.line)
        for (i in bars.indices) {
            val h = maxOf(1f, (height - paint.strokeWidth) * kotlin.math.sqrt(bars[i]))
            val x = step * (i + 0.5f)
            c.drawLine(x, (height - h) / 2, x, (height + h) / 2, paint)
        }
    }
}
