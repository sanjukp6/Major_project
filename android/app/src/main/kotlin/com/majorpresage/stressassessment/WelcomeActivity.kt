package com.majorpresage.stressassessment

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/**
 * App intro/welcome screen -- new launcher, shown before HomeActivity. Implements the
 * design from claude.ai/design project "CalmSense app welcome screen"
 * (dd7bacec-1604-488a-ab43-da8757486fb2, file "CalmSense Welcome.dc.html"), imported and
 * read via the DesignSync MCP tool, not guessed. Ported by hand from its CSS/SVG to
 * Android's View system (no design-tool runtime code carried over -- android-frame.jsx and
 * support.js in that project are pure design-canvas preview infrastructure, not part of
 * the actual screen).
 *
 * Always shown on cold start (not gated to first-launch-only) -- "Get Started" navigates
 * to HomeActivity and finishes this Activity, so the back button from Home exits the app
 * rather than returning here.
 */
class WelcomeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_MID, Theme.BACKGROUND_BOTTOM),
            )
        }

        // Ambient breathing glow, behind everything else.
        val glow = AmbientGlowView(this)
        root.addView(glow, FrameLayout.LayoutParams(dp(340), dp(340), Gravity.CENTER))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(16), dp(28), dp(30))
        }

        // --- Brand chip: "* ON-DEVICE HEALTH" ---
        val brandChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 10))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 26))
                cornerRadius = dp(100).toFloat()
            }
            alpha = 0f
        }
        brandChip.addView(View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.TEAL)
            }
        }, LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(9) })
        brandChip.addView(TextView(this).apply {
            text = "ON-DEVICE HEALTH"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 184))
            textSize = 12.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.1f
        })
        val brandChipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(brandChip)
        }
        content.addView(brandChipRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(18) })

        // --- Centerpiece: animated pulse waveform ---
        val pulseWave = PulseWaveView(this)
        content.addView(pulseWave, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
        ))

        // --- Headline block ---
        val headline = TextView(this).apply {
            text = "CalmSense"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 40f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            alpha = 0f
            translationY = dp(14).toFloat()
        }
        content.addView(headline, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        val tagline = TextView(this).apply {
            text = "Camera-based stress detection —\nfully private, fully on your device"
            setTextColor(Theme.TEXT_MUTED)
            textSize = 15f
            gravity = Gravity.CENTER
            alpha = 0f
            translationY = dp(14).toFloat()
        }
        content.addView(tagline, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(14) })

        // --- Privacy reassurance pill ---
        val privacyPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(9), dp(16), dp(9))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Theme.MINT, 15))
                setStroke(dp(1), Theme.colorWithAlpha(Theme.MINT, 56))
                cornerRadius = dp(100).toFloat()
            }
            alpha = 0f
        }
        privacyPill.addView(ShieldCheckView(this), LinearLayout.LayoutParams(dp(15), dp(17)).apply { marginEnd = dp(9) })
        privacyPill.addView(TextView(this).apply {
            text = "No data ever leaves your phone"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 168))
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val privacyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(privacyPill)
        }
        content.addView(privacyRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(22) })

        // --- CTA button ---
        val getStartedButton = Button(this).apply {
            text = "Get Started"
            setAllCaps(false)
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF0A0D16.toInt()) // exact button text color from the design
            backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            elevation = dp(6).toFloat()
            alpha = 0f
            setOnClickListener {
                startActivity(Intent(this@WelcomeActivity, HomeActivity::class.java))
                finish()
            }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN ->
                        view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                }
                false // let the click listener still fire normally
            }
        }
        content.addView(getStartedButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(58),
        ).apply { topMargin = dp(26) })

        root.addView(content, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(dp(28) + bars.left, dp(16) + bars.top, dp(28) + bars.right, dp(30) + bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        // Staggered fade+slide-up entry animations, matching the design's cs-fade keyframes.
        fadeIn(brandChip, delayMs = 0)
        fadeIn(headline, delayMs = 100)
        fadeIn(tagline, delayMs = 100)
        fadeIn(privacyPill, delayMs = 200)
        fadeIn(getStartedButton, delayMs = 300)
    }

    private fun fadeIn(view: View, delayMs: Long) {
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(500)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

/** Animated pulse/ECG-style waveform, gradient-stroked (teal -> violet -> mint), with a
 * glowing dash chasing along the path (approximates the design's stroke-dashoffset CSS
 * trace animation) plus a slow vertical float. Path coordinates transcribed directly from
 * the design's SVG (viewBox 400x200) and rescaled to the view's actual size. */
private class PulseWaveView(context: Context) : View(context) {
    private companion object {
        // Original SVG path, viewBox 0 0 400 200 -- flat baseline with one pulse bump
        // roughly in the middle third.
        val PATH_POINTS_400x200 = listOf(
            0f to 100f, 128f to 100f, 142f to 100f, 152f to 66f, 163f to 138f, 174f to 40f,
            185f to 122f, 196f to 100f, 214f to 100f, 226f to 100f, 236f to 84f, 246f to 116f,
            256f to 100f, 400f to 100f,
        )
    }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // required for BlurMaskFilter glow below

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpf(2.4f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Theme.colorWithAlpha(Color.WHITE, 26)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpf(3f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        maskFilter = BlurMaskFilter(dpf(4.5f), BlurMaskFilter.Blur.NORMAL)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpf(3f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val path = Path()
    private val pathMeasure = PathMeasure()
    private var pathLength = 0f
    private var traceAnimator: ValueAnimator? = null
    private var floatAnimator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return

        path.reset()
        val sx = w / 400f
        val sy = h / 200f
        PATH_POINTS_400x200.forEachIndexed { i, (x, y) ->
            if (i == 0) path.moveTo(x * sx, y * sy) else path.lineTo(x * sx, y * sy)
        }
        pathMeasure.setPath(path, false)
        pathLength = pathMeasure.length

        val gradient = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(Theme.TEAL, Theme.VIOLET, Theme.MINT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        glowPaint.shader = gradient
        linePaint.shader = gradient

        startAnimations()
    }

    private fun startAnimations() {
        traceAnimator?.cancel()
        floatAnimator?.cancel()
        if (pathLength <= 0f) return

        // Dash "150 470" chasing around the path, matching the design's 3.4s trace loop.
        val dashLen = pathLength * (150f / 620f)
        val gapLen = pathLength - dashLen
        traceAnimator = ValueAnimator.ofFloat(0f, -(dashLen + gapLen)).apply {
            duration = 3400
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val phase = it.animatedValue as Float
                val effect = android.graphics.DashPathEffect(floatArrayOf(dashLen, gapLen), phase)
                glowPaint.pathEffect = effect
                linePaint.pathEffect = effect
                invalidate()
            }
            start()
        }

        floatAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 7000
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            addUpdateListener {
                val t = it.animatedValue as Float
                // sine-like ease over 0..1..0 across the cycle, matching cs-float's ease-in-out
                translationY = -dpf(6f) * kotlin.math.sin(t * 2 * Math.PI).toFloat()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        traceAnimator?.cancel()
        floatAnimator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, dimPaint)
        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, linePaint)
    }

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density
}

/** Slow-breathing radial glow behind the screen content (teal/violet blend, matching the
 * design's cs-breathe keyframes: scale 1<->1.12, opacity .55<->.8, over 6s). */
private class AmbientGlowView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(
                Theme.colorWithAlpha(Theme.TEAL, 41),   // ~.16 alpha
                Theme.colorWithAlpha(Theme.VIOLET, 26), // ~.10 alpha
                Theme.colorWithAlpha(Theme.TEAL, 0),
            ),
            floatArrayOf(0f, 0.42f, 0.7f),
            Shader.TileMode.CLAMP,
        )
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                val wave = (kotlin.math.sin(t * 2 * Math.PI).toFloat() + 1f) / 2f // 0..1
                val s = 1f + 0.12f * wave
                scaleX = s
                scaleY = s
                alpha = 0.55f + 0.25f * wave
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
}

/** Shield-with-checkmark icon, path transcribed from the design's inline SVG (viewBox
 * 0 0 15 17), scaled to the view's bounds. */
private class ShieldCheckView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Theme.MINT
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shieldPath = Path()
    private val checkPath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val sx = w / 15f
        val sy = h / 17f
        paint.strokeWidth = 1.4f * ((sx + sy) / 2f)

        shieldPath.reset()
        shieldPath.moveTo(7.5f * sx, 1f * sy)
        shieldPath.lineTo(13.5f * sx, 3.4f * sy)
        shieldPath.lineTo(13.5f * sx, 8f * sy)
        shieldPath.cubicTo(13.5f * sx, 12f * sy, 10.9f * sx, 14.7f * sy, 7.5f * sx, 16f * sy)
        shieldPath.cubicTo(4.1f * sx, 14.7f * sy, 1.5f * sx, 12f * sy, 1.5f * sx, 8f * sy)
        shieldPath.lineTo(1.5f * sx, 3.4f * sy)
        shieldPath.close()

        checkPath.reset()
        checkPath.moveTo(5.2f * sx, 8.3f * sy)
        checkPath.lineTo(6.9f * sx, 10f * sy)
        checkPath.lineTo(9.8f * sx, 6.4f * sy)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(shieldPath, paint)
        canvas.drawPath(checkPath, paint)
    }
}
