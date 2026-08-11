package com.majorpresage.stressassessment

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/**
 * 3-step onboarding flow shown between Welcome and Home. Implements the design from
 * claude.ai/design project "CalmSense onboarding flow"
 * (d8b44a88-22f6-47f7-a853-049171ec5d16, file "CalmSense Onboarding.dc.html"), imported and
 * read via the DesignSync MCP tool, not guessed. Ported by hand to Android's View system --
 * support.js in that project is pure design-canvas preview infrastructure (the dc-runtime
 * React renderer), not part of the actual screen, so nothing from it was carried over.
 *
 * Step 0: how the camera-based reading works. Step 1: on-device privacy reassurance.
 * Step 2: the actual camera permission request. "Skip" (steps 0-1 only) jumps to step 2 --
 * it skips the explanation screens, not the permission ask itself, matching the design.
 */
class OnboardingActivity : ComponentActivity() {
    private var step = 0

    private lateinit var dot0: View
    private lateinit var dot1: View
    private lateinit var dot2: View
    private lateinit var skipButton: TextView
    private lateinit var screenContainer: FrameLayout
    private lateinit var glow: GlowRingBackdrop

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> goToHome() } // proceed either way -- CaptureActivity re-requests if needed

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_MID, Theme.BACKGROUND_BOTTOM),
            )
        }

        glow = GlowRingBackdrop(this)
        root.addView(glow, FrameLayout.LayoutParams(dp(340), dp(340), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
            topMargin = -dp(60)
        })
        val driftGlow = DriftGlowView(this)
        root.addView(driftGlow, FrameLayout.LayoutParams(dp(220), dp(220), Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = -dp(40); rightMargin = -dp(40)
        })

        val content = FrameLayout(this)

        // --- Header: step dots + skip ---
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dot0 = dotView()
        dot1 = dotView()
        dot2 = dotView()
        listOf(dot0, dot1, dot2).forEachIndexed { i, d ->
            dotsRow.addView(d, LinearLayout.LayoutParams(dp(7), dp(7)).apply { if (i > 0) marginStart = dp(8) })
        }
        header.addView(dotsRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        skipButton = TextView(this).apply {
            text = "Skip"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 107))
            textSize = 14f
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setOnClickListener { showStep(2, animate = true) }
        }
        header.addView(skipButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(header, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(24); leftMargin = dp(26); rightMargin = dp(26) })

        // --- Step content container ---
        screenContainer = FrameLayout(this)
        content.addView(screenContainer, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ).apply { topMargin = dp(84) })

        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        showStep(0, animate = false)
    }

    private fun dotView(): View = View(this).apply {
        background = GradientDrawable().apply { cornerRadius = dp(99).toFloat() }
    }

    private fun showStep(newStep: Int, animate: Boolean) {
        step = newStep.coerceIn(0, 2)
        updateDots()
        skipButton.visibility = if (step == 2) View.INVISIBLE else View.VISIBLE
        glow.setGlowColor(stepColor(step))

        val screen = buildScreen(step)
        screenContainer.removeAllViews()
        if (!animate) {
            screenContainer.addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            return
        }
        screen.alpha = 0f
        screen.translationY = dp(14).toFloat()
        screenContainer.addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        screen.animate().alpha(1f).translationY(0f).setDuration(400).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun updateDots() {
        listOf(dot0, dot1, dot2).forEachIndexed { i, d ->
            val active = i == step
            (d.background as GradientDrawable).setColor(if (active) stepColor(i) else Theme.colorWithAlpha(Color.WHITE, 46))
            d.layoutParams = (d.layoutParams as LinearLayout.LayoutParams).apply { width = if (active) dp(22) else dp(7) }
            d.requestLayout()
        }
    }

    private fun stepColor(s: Int): Int = when (s) {
        0 -> Theme.TEAL
        1 -> Theme.VIOLET
        else -> Theme.MINT
    }

    private fun stepCopy(s: Int): Pair<String, String> = when (s) {
        0 -> "No wires. No wearables. Just your camera." to
            "CalmSense reads your pulse, heart-rate variability, and blink patterns straight from your face — in real time. Nothing is recorded, and nothing is sent anywhere."
        1 -> "Everything stays on your phone" to
            "All processing happens on-device. No video or images ever leave your phone — no cloud, no account, no sign-up required. Your face never becomes a file."
        else -> "One quick permission" to
            "CalmSense needs your camera to detect your pulse and facial signals during an assessment. It's only ever active while you're actively taking a reading."
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildScreen(s: Int): FrameLayout {
        val screen = FrameLayout(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val iconBox = FrameLayout(this)
        val iconView: View = when (s) {
            0 -> FaceScanIconView(this)
            1 -> ShieldIconView(this)
            else -> CameraScanIconView(this)
        }
        iconBox.addView(GlowRingView(this, stepColor(s)), FrameLayout.LayoutParams(dp(176), dp(176), Gravity.CENTER))
        iconBox.addView(iconView, FrameLayout.LayoutParams(
            if (s == 0) dp(132) else dp(104), if (s == 0) dp(132) else dp(96), Gravity.CENTER,
        ))
        val iconRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        iconRow.addView(iconBox, LinearLayout.LayoutParams(dp(176), dp(176)))
        column.addView(iconRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(16) })

        val (headline, body) = stepCopy(s)
        column.addView(glassCard(headline, body), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(30); leftMargin = dp(26); rightMargin = dp(26) })

        // Flexible spacer -- pushes the bottom action area down regardless of body text length.
        column.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        if (s < 2) {
            val row = FrameLayout(this)
            row.addView(circularButton { showStep(step + 1, animate = true) }, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.END))
            column.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64),
            ).apply { topMargin = dp(20); bottomMargin = dp(30); rightMargin = dp(22) })
        } else {
            val ctaColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val allowButton = Button(this).apply {
                text = "Allow Camera Access"
                setAllCaps(false)
                textSize = 16.5f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(0xFF0C1018.toInt())
                backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
                elevation = dp(6).toFloat()
                setOnClickListener { requestCameraPermission() }
                setOnTouchListener { view, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                    }
                    false
                }
            }
            ctaColumn.addView(allowButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))
            val notNow = TextView(this).apply {
                text = "Not now"
                setTextColor(Theme.colorWithAlpha(Color.WHITE, 107))
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { goToHome() }
            }
            ctaColumn.addView(notNow, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14); gravity = Gravity.CENTER_HORIZONTAL })

            column.addView(ctaColumn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(30); leftMargin = dp(26); rightMargin = dp(26) })
        }

        screen.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return screen
    }

    private fun glassCard(headline: String, body: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(26), dp(24), dp(24))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 10))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 26))
                cornerRadius = dp(26).toFloat()
            }
        }
        card.addView(TextView(this).apply {
            text = headline
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        card.addView(TextView(this).apply {
            text = body
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 158))
            textSize = 15.5f
            setLineSpacing(dp(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        return card
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun circularButton(onClick: () -> Unit): View {
        val button = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(Color.WHITE, 20))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 41))
            }
            elevation = dp(8).toFloat()
            isClickable = true
            setOnClickListener { onClick() }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(100).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
        }
        button.addView(ArrowRightIconView(this), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        return button
    }

    private fun requestCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            goToHome()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun goToHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

/** Slow-breathing ambient glow behind the whole screen, its color following the current
 * step (teal/violet/mint), matching the design's shared top glow + `cs-breathe` keyframes
 * (7s, scale 1<->1.12, opacity .55<->.85). */
private class GlowRingBackdrop(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowColor = Theme.TEAL
    private var animator: ValueAnimator? = null

    fun setGlowColor(color: Int) {
        glowColor = color
        if (width > 0) {
            buildShader()
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        buildShader()
        if (animator == null) startAnimation()
    }

    private fun buildShader() {
        paint.shader = RadialGradient(
            width / 2f, height / 2f, width / 2f,
            intArrayOf(Theme.colorWithAlpha(glowColor, 92), Theme.colorWithAlpha(glowColor, 0)),
            floatArrayOf(0f, 0.68f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun startAnimation() {
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 7000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                val wave = (kotlin.math.sin(t * 2 * Math.PI).toFloat() + 1f) / 2f
                val s = 1f + 0.12f * wave
                scaleX = s
                scaleY = s
                alpha = 0.55f + 0.3f * wave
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

/** Small secondary decorative glow (bottom-right), static blue tint with a slow vertical
 * drift, matching the design's `cs-drift` keyframes (9s). */
private class DriftGlowView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(Theme.colorWithAlpha(Theme.BLUE, 36), Theme.colorWithAlpha(Theme.BLUE, 0)),
            floatArrayOf(0f, 0.7f),
            Shader.TileMode.CLAMP,
        )
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 9000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                translationY = -dpf(14f) * kotlin.math.sin(t * 2 * Math.PI).toFloat()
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

/** Small breathing glow behind each step's icon, colored per-step, matching the design's
 * local `glowRing` helper (6s breathe cycle, blurred). */
private class GlowRingView(context: Context, private val glowColor: Int) : View(context) {
    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // required for the BlurMaskFilter below

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(dpf(6f), BlurMaskFilter.Blur.NORMAL)
    }
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(Theme.colorWithAlpha(glowColor, 92), Theme.colorWithAlpha(glowColor, 0)),
            floatArrayOf(0f, 0.7f),
            Shader.TileMode.CLAMP,
        )
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6000
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                val wave = (kotlin.math.sin(t * 2 * Math.PI).toFloat() + 1f) / 2f
                alpha = 0.5f + 0.35f * wave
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

/** Step 0 icon: a scan-frame box (corner brackets, matching the design's viewfinder motif)
 * around a simple face outline, with an animated horizontal scanline. Path coordinates
 * transcribed from the design's inline SVG (viewBox 0 0 72 82 for the face, box scaled from
 * its 132x132 container). */
private class FaceScanIconView(context: Context) : View(context) {
    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // required for the scanline's BlurMaskFilter

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Theme.TEAL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Theme.TEAL }
    private val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Theme.TEAL
        maskFilter = BlurMaskFilter(dpf(3f), BlurMaskFilter.Blur.NORMAL)
    }

    private val boxRect = RectF()
    private val facePath = Path()
    private val smilePath = Path()
    private var eyeLx = 0f
    private var eyeRx = 0f
    private var eyeY = 0f
    private var eyeR = 0f
    private var scanX0 = 0f
    private var scanX1 = 0f
    private var scanTop = 0f
    private var scanBottom = 0f
    private var scanY = 0f
    private var scanAlpha = 0f
    private var scanAnimator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val s = w / 132f
        boxRect.set(0f, 0f, w.toFloat(), h.toFloat())
        boxPaint.color = Theme.colorWithAlpha(Theme.TEAL, 13)
        borderPaint.color = Theme.colorWithAlpha(Theme.TEAL, 102)
        borderPaint.strokeWidth = dpf(1f)
        bracketPaint.color = Theme.TEAL
        bracketPaint.strokeWidth = 2f * s

        val fx = (132f - 72f) / 2f * s
        val fy = (132f - 82f) / 2f * s
        facePath.reset()
        facePath.moveTo(fx + 36f * s, fy + 6f * s)
        facePath.cubicTo(fx + 18f * s, fy + 6f * s, fx + 12f * s, fy + 22f * s, fx + 12f * s, fy + 38f * s)
        facePath.cubicTo(fx + 12f * s, fy + 58f * s, fx + 24f * s, fy + 76f * s, fx + 36f * s, fy + 76f * s)
        facePath.cubicTo(fx + 48f * s, fy + 76f * s, fx + 60f * s, fy + 58f * s, fx + 60f * s, fy + 38f * s)
        facePath.cubicTo(fx + 60f * s, fy + 22f * s, fx + 54f * s, fy + 6f * s, fx + 36f * s, fy + 6f * s)
        facePath.close()
        facePaint.strokeWidth = 1.6f * s

        eyeLx = fx + 26f * s
        eyeRx = fx + 46f * s
        eyeY = fy + 36f * s
        eyeR = 2.4f * s

        smilePath.reset()
        smilePath.moveTo(fx + 28f * s, fy + 56f * s)
        smilePath.cubicTo(fx + 31f * s, fy + 60f * s, fx + 41f * s, fy + 60f * s, fx + 44f * s, fy + 56f * s)

        scanX0 = 10f * s
        scanX1 = w - 10f * s
        scanTop = 8f * s
        scanBottom = h - 8f * s
        scanPaint.strokeWidth = 2f * s

        startScan()
    }

    private fun startScan() {
        scanAnimator?.cancel()
        scanAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3200
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val p = it.animatedValue as Float
                scanY = scanTop + p * (scanBottom - scanTop)
                scanAlpha = when {
                    p < 0.15f -> p / 0.15f
                    p > 0.85f -> (1f - p) / 0.15f
                    else -> 1f
                }
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        scanAnimator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = 34f * (width / 132f)
        canvas.drawRoundRect(boxRect, radius, radius, boxPaint)
        canvas.drawRoundRect(boxRect, radius, radius, borderPaint)

        val bracket = 16f * (width / 132f)
        val inset = 12f * (width / 132f)
        canvas.drawLine(inset, inset + bracket, inset, inset, bracketPaint)
        canvas.drawLine(inset, inset, inset + bracket, inset, bracketPaint)
        canvas.drawLine(width - inset - bracket, inset, width - inset, inset, bracketPaint)
        canvas.drawLine(width - inset, inset, width - inset, inset + bracket, bracketPaint)
        canvas.drawLine(inset, height - inset - bracket, inset, height - inset, bracketPaint)
        canvas.drawLine(inset, height - inset, inset + bracket, height - inset, bracketPaint)
        canvas.drawLine(width - inset - bracket, height - inset, width - inset, height - inset, bracketPaint)
        canvas.drawLine(width - inset, height - inset, width - inset, height - inset - bracket, bracketPaint)

        canvas.drawPath(facePath, facePaint)
        canvas.drawCircle(eyeLx, eyeY, eyeR, dotPaint)
        canvas.drawCircle(eyeRx, eyeY, eyeR, dotPaint)
        canvas.drawPath(smilePath, facePaint)

        if (scanAlpha > 0f) {
            scanPaint.alpha = (scanAlpha * 255).roundToInt()
            canvas.drawLine(scanX0, scanY, scanX1, scanY, scanPaint)
        }
    }

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density
}

/** Step 1 icon: shield with a checkmark, path transcribed from the design's inline SVG
 * (viewBox 0 0 104 120). */
private class ShieldIconView(context: Context) : View(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Theme.colorWithAlpha(Theme.VIOLET, 20) }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Theme.VIOLET
        strokeJoin = Paint.Join.ROUND
    }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Theme.VIOLET
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shieldPath = Path()
    private val checkPath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val sx = w / 104f
        val sy = h / 120f
        val s = (sx + sy) / 2f
        strokePaint.strokeWidth = 2f * s
        checkPaint.strokeWidth = 3f * s

        shieldPath.reset()
        shieldPath.moveTo(52f * sx, 8f * sy)
        shieldPath.lineTo(92f * sx, 24f * sy)
        shieldPath.lineTo(92f * sx, 56f * sy)
        shieldPath.cubicTo(92f * sx, 86f * sy, 74f * sx, 104f * sy, 52f * sx, 112f * sy)
        shieldPath.cubicTo(30f * sx, 104f * sy, 12f * sx, 86f * sy, 12f * sx, 56f * sy)
        shieldPath.lineTo(12f * sx, 24f * sy)
        shieldPath.close()

        checkPath.reset()
        checkPath.moveTo(36f * sx, 58f * sy)
        checkPath.lineTo(47f * sx, 70f * sy)
        checkPath.lineTo(69f * sx, 44f * sy)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(shieldPath, fillPaint)
        canvas.drawPath(shieldPath, strokePaint)
        canvas.drawPath(checkPath, checkPaint)
    }
}

/** Step 2 icon: a camera glyph with a highlighted lens, path transcribed from the design's
 * inline SVG (viewBox 0 0 112 100). The body is one continuous rounded-rect-with-viewfinder
 * path built from the exact same corner arcs the SVG uses, not an approximation. */
private class CameraScanIconView(context: Context) : View(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Theme.colorWithAlpha(Theme.MINT, 15) }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Theme.MINT
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Theme.MINT }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Theme.MINT; alpha = 230 }
    private val bodyPath = Path()
    private var cx = 0f
    private var cy = 0f
    private var lensR = 0f
    private var dotR = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val s = ((w / 112f) + (h / 100f)) / 2f
        strokePaint.strokeWidth = 2f * s
        lensPaint.strokeWidth = 2f * s
        val r = 6f * s

        bodyPath.reset()
        bodyPath.moveTo(12f * s, 30f * s)
        bodyPath.lineTo(32f * s, 30f * s)
        bodyPath.lineTo(40f * s, 18f * s)
        bodyPath.lineTo(72f * s, 18f * s)
        bodyPath.lineTo(80f * s, 30f * s)
        bodyPath.lineTo(100f * s, 30f * s)
        bodyPath.arcTo(RectF(100f * s - r, 36f * s - r, 100f * s + r, 36f * s + r), -90f, 90f)
        bodyPath.lineTo(106f * s, 78f * s)
        bodyPath.arcTo(RectF(100f * s - r, 78f * s - r, 100f * s + r, 78f * s + r), 0f, 90f)
        bodyPath.lineTo(12f * s, 84f * s)
        bodyPath.arcTo(RectF(12f * s - r, 78f * s - r, 12f * s + r, 78f * s + r), 90f, 90f)
        bodyPath.lineTo(6f * s, 36f * s)
        bodyPath.arcTo(RectF(12f * s - r, 36f * s - r, 12f * s + r, 36f * s + r), 180f, 90f)
        bodyPath.close()

        cx = 56f * s
        cy = 56f * s
        lensR = 18f * s
        dotR = 8f * s
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(bodyPath, fillPaint)
        canvas.drawPath(bodyPath, strokePaint)
        canvas.drawCircle(cx, cy, lensR, lensPaint)
        canvas.drawCircle(cx, cy, dotR, dotPaint)
    }
}

/** Feather Icons "arrow-right" glyph (viewBox 0 0 24 24), drawn directly since it's only
 * used once, inside the circular next-step button. */
private class ArrowRightIconView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val s = w / 24f
        paint.strokeWidth = 2f * s
        path.reset()
        path.moveTo(5f * s, 12f * s)
        path.lineTo(19f * s, 12f * s)
        path.moveTo(13f * s, 6f * s)
        path.lineTo(19f * s, 12f * s)
        path.lineTo(13f * s, 18f * s)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }
}
