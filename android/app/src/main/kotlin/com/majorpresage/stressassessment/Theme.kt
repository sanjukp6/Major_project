package com.majorpresage.stressassessment

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View

/** Shared color palette, pulled out of the original single-Activity MainActivity.kt so
 * HomeActivity and CaptureActivity stay visually consistent without duplicating constants. */
object Theme {
    val TEXT_PRIMARY = Color.WHITE
    val TEXT_MUTED = 0x80FFFFFF.toInt()
    val CARD_OVERLAY = 0xE61A2233.toInt()
    val CORAL = 0xFFFF6B6B.toInt()
    val TEAL = 0xFF4FCCC4.toInt()
    val VIOLET = 0xFFA58CF9.toInt()
    val MINT = 0xFF6EE7B7.toInt()
    val BLUE = 0xFF60A5FA.toInt()
    val AMBER = 0xFFFBBF24.toInt()

    val BACKGROUND_TOP = 0xFF0B1020.toInt()
    val BACKGROUND_MID = 0xFF080B14.toInt()   // three-stop variant used by WelcomeActivity
    val BACKGROUND_BOTTOM = 0xFF05070C.toInt()

    fun colorForLevel(level: String): Int = when (level) {
        "RELAXED" -> MINT
        "MODERATE" -> AMBER
        "HIGH" -> CORAL
        else -> TEXT_MUTED
    }

    fun colorWithAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}

/** Slow-drifting radial glow, muted blue, used behind header content on Settings and Trends
 * (a quieter cousin of WelcomeActivity's AmbientGlowView). Was independently duplicated
 * verbatim into both SettingsActivity.kt and TrendsActivity.kt as a private top-level class
 * -- harmless as long as only one file existed, but Kotlin doesn't allow two top-level
 * declarations with the same simple name in the same package/module regardless of
 * visibility, so the moment both screens landed together it became a real compile error.
 * Pulled out here once, alongside Theme, rather than just renaming around the collision. */
class LowKeyGlowView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(Theme.colorWithAlpha(Theme.BLUE, 26), Theme.colorWithAlpha(Theme.BLUE, 0)),
            floatArrayOf(0f, 0.7f),
            Shader.TileMode.CLAMP,
        )
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 11000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                val wave = (kotlin.math.sin(t * 2 * Math.PI).toFloat() + 1f) / 2f
                translationY = -dpf(10f) * wave
                alpha = 0.5f + 0.2f * wave
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawCircle(width / 2f, height / 2f, width / 2f, paint)
    }

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density
}
