package com.majorpresage.stressassessment

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Shown right after a capture session ends (see CaptureActivity.toggleProcessing's stop
 * branch), not navigated into from Home -- it has no back arrow, only its own explicit
 * "Back to Home" exit. Implements the design from claude.ai/design project "CalmSense
 * onboarding flow" (d8b44a88-22f6-47f7-a853-049171ec5d16, file
 * "CalmSense Recommendation.dc.html"), imported and read via the DesignSync MCP tool, not
 * guessed. Ported by hand -- support.js is dc-runtime preview infrastructure only, and the
 * design's "demo level switcher" is explicitly a prototype-only affordance (its own header
 * comment says so) for previewing all three levels without real data, so it was not ported;
 * the real level+confidence come from the just-completed prediction via Intent extras.
 *
 * The breathing exercise's 4s-in / 4s-hold / 6s-out / 4-cycle timing, and the heart-glyph
 * icon, are transcribed from the design as closely as a hand-drawn Canvas glyph allows --
 * the icon in particular is a simplified approximation (see HeartGlyphView), not an exact
 * SVG port, since its literal arc radii don't actually fit its endpoints (a small
 * inconsistency in the source SVG itself, not worth solving for a 26dp decorative icon).
 *
 * If the opt-in AI Summary Reports feature is enabled (see AiReportSettings.kt), the
 * recommendation card's body text is quietly upgraded in place: it shows the static
 * per-level copy immediately (so the screen is never empty/loading-blocked), then swaps in
 * a one-off Gemini-personalized tip -- based on this specific reading and recent history --
 * once it arrives, with a small "PERSONALIZED FOR YOU" label. On any failure it silently
 * keeps the static copy; this screen never shows an error, unlike Trends' "Generate"
 * button, since this happens automatically rather than from a deliberate user tap.
 *
 * Also opt-in-gated: a "Guided Meditation" option that asks Gemini to write a short
 * (~60-90s) spoken-word meditation script tailored to the reading, then reads it aloud with
 * Android's built-in TextToSpeech engine (no bundled audio assets, no new dependency). The
 * script is also shown on-screen as captions -- both for accessibility and so the feature
 * still demonstrably works if a given device's TTS voice pack is missing/broken. Unlike the
 * personalized-tip upgrade above, this IS a deliberate user-triggered action (a button tap),
 * so failures here surface a real error + retry, matching Trends' "Generate" pattern.
 */
class RecommendationActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LEVEL = "extra_level"
        const val EXTRA_CONFIDENCE = "extra_confidence"
        private const val TOTAL_CYCLES = 4
    }

    private lateinit var meta: LevelMeta
    private lateinit var levelKey: String
    private var confidencePct: Int = 0
    private lateinit var container: FrameLayout

    private var aiTipText: String? = null
    private lateinit var bodyText: TextView
    private lateinit var personalizedBadge: TextView

    private var meditationScript: String? = null
    private var meditationLoading = false
    private var meditationError: String? = null
    private lateinit var tts: TextToSpeech
    private var ttsReady = false

    private var mode = "reco"
    private var phase = 0
    private var cycle = 1
    private var breathingJob: Job? = null

    private lateinit var ring1: FrameLayout
    private lateinit var ring2: View
    private lateinit var wordText: TextView
    private lateinit var subSecondsText: TextView
    private lateinit var cycleCounterText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        levelKey = intent.getStringExtra(EXTRA_LEVEL) ?: "MODERATE"
        confidencePct = (intent.getFloatExtra(EXTRA_CONFIDENCE, 0f) * 100).roundToInt()
        meta = levelMeta(levelKey)
        buildUi()
        maybeGeneratePersonalizedTip(levelKey)
    }

    override fun onDestroy() {
        super.onDestroy()
        orbAnimator?.cancel()
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
    }

    private fun maybeGeneratePersonalizedTip(level: String) {
        val apiKey = AiReportSettings.getApiKey(this)
        if (!AiReportSettings.isEnabled(this) || apiKey.isNullOrBlank()) return
        lifecycleScope.launch {
            // getRecent() is DESC by timestamp, and the reading that landed us on this
            // screen was just saved as the newest row in CaptureActivity -- drop(1) to
            // exclude it from its own "recent history" context.
            val recent = runCatching {
                AppDatabase.get(this@RecommendationActivity).assessmentDao().getRecent(9).drop(1)
            }.getOrDefault(emptyList())
            val prompt = AiReportSettings.buildRecommendationPrompt(level, confidencePct, recent)
            val result = withContext(Dispatchers.IO) { GeminiReportClient.generateReport(apiKey, prompt) }
            result.onSuccess { text ->
                aiTipText = text
                if (mode == "reco" && ::bodyText.isInitialized) {
                    bodyText.animate().alpha(0f).setDuration(150).withEndAction {
                        bodyText.text = text
                        personalizedBadge.visibility = View.VISIBLE
                        bodyText.animate().alpha(1f).setDuration(220).start()
                    }.start()
                }
            }
            // Silent on failure -- the static per-level copy already showing is a perfectly
            // good fallback, and this is an automatic background upgrade, not a user-
            // triggered action, so an error message here would be more alarming than useful.
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_MID, Theme.BACKGROUND_BOTTOM),
            )
        }

        val glow = LevelGlowView(this, meta.color)
        root.addView(glow, FrameLayout.LayoutParams(dp(360), dp(360), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
            topMargin = -dp(40)
        })

        container = FrameLayout(this)
        root.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            container.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        renderBody()
    }

    private fun renderBody() {
        container.removeAllViews()
        val screen = when (mode) {
            "breathe" -> buildBreatheScreen()
            "meditate" -> buildMeditateScreen()
            else -> buildRecoScreen()
        }
        container.addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (mode == "breathe") updatePhaseUi()
    }

    // ---- recommendation view ----

    @SuppressLint("ClickableViewAccessibility")
    private fun buildRecoScreen(): View {
        val screen = FrameLayout(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(meta.color, 36))
                setStroke(dp(1), Theme.colorWithAlpha(meta.color, 87))
                cornerRadius = dp(99).toFloat()
            }
        }
        pill.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(meta.color) }
        }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(9) })
        pill.addView(TextView(this).apply {
            text = "${meta.displayName} · $confidencePct% confidence"
            setTextColor(meta.color)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val pillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(pill)
        }
        column.addView(pillRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(70) })

        column.addView(TextView(this).apply {
            text = meta.context
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 153))
            textSize = 15.5f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12); leftMargin = dp(26); rightMargin = dp(26) })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Theme.colorWithAlpha(meta.color, 36), Theme.colorWithAlpha(Color.WHITE, 5)),
            ).apply {
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 26))
            }
        }
        val iconCircle = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(meta.color, 31))
                setStroke(dp(1), Theme.colorWithAlpha(meta.color, 71))
            }
        }
        iconCircle.addView(HeartGlyphView(this, meta.color), FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        card.addView(iconCircle, LinearLayout.LayoutParams(dp(56), dp(56)).apply { bottomMargin = dp(18) })

        card.addView(TextView(this).apply {
            text = meta.headline
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 25f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        personalizedBadge = TextView(this).apply {
            text = "PERSONALIZED FOR YOU"
            setTextColor(meta.color)
            textSize = 10.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.09f
            visibility = if (aiTipText != null) View.VISIBLE else View.GONE
        }
        card.addView(personalizedBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        bodyText = TextView(this).apply {
            text = aiTipText ?: meta.body
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 158))
            textSize = 15.5f
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        card.addView(bodyText)

        if (meta.ctaLabel != null) {
            val ctaButton = Button(this).apply {
                text = meta.ctaLabel
                setAllCaps(false)
                textSize = 16.5f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(0xFF0C1018.toInt())
                backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
                elevation = dp(6).toFloat()
                setOnClickListener { startBreathing() }
                setOnTouchListener { view, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                    }
                    false
                }
            }
            card.addView(ctaButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(24) })
            card.addView(TextView(this).apply {
                text = "≈ 1–2 minutes, guided"
                setTextColor(meta.color)
                textSize = 13f
                gravity = Gravity.CENTER
                alpha = 0.85f
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        }

        // Opt-in only (see AiReportSettings.kt) -- not shown at all unless AI Summaries is
        // enabled with a saved key, matching Trends' "no upsell nagging" rule.
        val showMeditationOption = AiReportSettings.isEnabled(this) && !AiReportSettings.getApiKey(this).isNullOrBlank()
        if (showMeditationOption) {
            if (meta.ctaLabel != null) {
                card.addView(TextView(this).apply {
                    text = "Or try a guided meditation"
                    setTextColor(meta.color)
                    textSize = 14f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(4))
                    setOnClickListener { startGuidedMeditation() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
            } else {
                card.addView(Button(this).apply {
                    text = "Try a Guided Meditation"
                    setAllCaps(false)
                    textSize = 16.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(0xFF0C1018.toInt())
                    backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
                    elevation = dp(6).toFloat()
                    setOnClickListener { startGuidedMeditation() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(24) })
            }
        }

        column.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(30); leftMargin = dp(26); rightMargin = dp(26) })

        column.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val hasPrimaryCta = meta.ctaLabel != null || showMeditationOption
        val isPrimary = !hasPrimaryCta
        val homeButton = Button(this).apply {
            text = "Back to Home"
            setAllCaps(false)
            textSize = 16.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            if (isPrimary) {
                setTextColor(0xFF0C1018.toInt())
                backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
                elevation = dp(6).toFloat()
            } else {
                setTextColor(Theme.colorWithAlpha(Color.WHITE, 217))
                background = GradientDrawable().apply {
                    setColor(Theme.colorWithAlpha(Color.WHITE, 10))
                    setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 41))
                    cornerRadius = dp(99).toFloat()
                }
            }
            setOnClickListener { finish() }
        }
        column.addView(homeButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56),
        ).apply { bottomMargin = dp(30); leftMargin = dp(26); rightMargin = dp(26) })

        screen.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return screen
    }

    // ---- breathing exercise view ----

    private fun buildBreatheScreen(): View {
        val screen = FrameLayout(this)

        cycleCounterText = TextView(this).apply {
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        }
        screen.addView(cycleCounterText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP,
        ).apply { topMargin = dp(120) })

        val circleWrap = FrameLayout(this)
        ring2 = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Theme.colorWithAlpha(meta.color, 33))
            }
        }
        circleWrap.addView(ring2, FrameLayout.LayoutParams(dp(280), dp(280), Gravity.CENTER))

        ring1 = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(meta.color, 46))
                setStroke(dp(1), Theme.colorWithAlpha(meta.color, 87))
            }
            elevation = dp(4).toFloat()
        }
        wordText = TextView(this).apply {
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 22f
            letterSpacing = 0.02f
        }
        ring1.addView(wordText, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        circleWrap.addView(ring1, FrameLayout.LayoutParams(dp(220), dp(220), Gravity.CENTER))

        screen.addView(circleWrap, FrameLayout.LayoutParams(dp(280), dp(280), Gravity.CENTER))

        subSecondsText = TextView(this).apply {
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 115))
            textSize = 14f
        }
        screen.addView(subSecondsText, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
        ).apply { bottomMargin = dp(150) })

        val skipButton = TextView(this).apply {
            text = "Skip"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 138))
            textSize = 16f
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { stopBreathing() }
        }
        screen.addView(skipButton, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
        ).apply { bottomMargin = dp(56) })

        return screen
    }

    private fun updatePhaseUi() {
        val words = arrayOf("Breathe in", "Hold", "Breathe out")
        val durSecs = intArrayOf(4, 4, 6)
        val animDurationMs = when (phase) { 0 -> 4000L; 2 -> 6000L; else -> 400L }
        val targetScale = if (phase == 2) 0.62f else 1f
        ring1.animate().scaleX(targetScale).scaleY(targetScale).setDuration(animDurationMs).start()
        ring2.animate().scaleX(targetScale).scaleY(targetScale).setDuration(animDurationMs).start()
        wordText.text = words[phase]
        subSecondsText.text = "${durSecs[phase]}s"
        cycleCounterText.text = "Cycle $cycle of $TOTAL_CYCLES"
    }

    private fun startBreathing() {
        breathingJob?.cancel()
        mode = "breathe"
        phase = 0
        cycle = 1
        renderBody()
        runBreathingLoop()
    }

    private fun stopBreathing() {
        breathingJob?.cancel()
        mode = "reco"
        renderBody()
    }

    /** Advances phase/cycle on the same 4s-in/4s-hold/6s-out timing the design specifies,
     * ending back on the recommendation view after TOTAL_CYCLES full cycles. Runs inside
     * lifecycleScope so it's automatically cancelled on stop/back/destroy. */
    private fun runBreathingLoop() {
        breathingJob = lifecycleScope.launch {
            val durs = longArrayOf(4000L, 4000L, 6000L)
            while (true) {
                delay(durs[phase])
                phase++
                if (phase > 2) {
                    phase = 0
                    cycle++
                }
                if (cycle > TOTAL_CYCLES) {
                    mode = "reco"
                    renderBody()
                    break
                }
                updatePhaseUi()
            }
        }
    }

    // ---- guided meditation view (opt-in, see AiReportSettings.kt) ----
    // Implements "CalmSense Meditation.dc.html" (same claude.ai/design project as the other
    // screens), read via the DesignSync tool: a two-layer glowing "orb" (blurred halo +
    // bordered core with the same heart glyph used elsewhere) that pulses while writing,
    // breathes slowly while playing, and dims for the error state; captions fade in
    // per-paragraph with a soft edge-fade on the scroll region. The design's "demo level
    // switcher" and inline error-trigger button are prototype-only controls (their own
    // comment says so) for previewing states without a real reading -- not ported, since
    // this screen already gets its real level from the Intent extras like the rest of
    // RecommendationActivity.

    private class OrbViews(val wrap: FrameLayout, val halo: View, val core: View)
    private var orbAnimator: ValueAnimator? = null

    private fun buildOrb(): OrbViews {
        val wrap = FrameLayout(this)
        val halo = OrbHaloView(this, meta.color)
        wrap.addView(halo, FrameLayout.LayoutParams(dp(200), dp(200), Gravity.CENTER))
        val core = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(meta.color, 31))
                setStroke(dp(1), Theme.colorWithAlpha(meta.color, 102))
            }
        }
        core.addView(HeartGlyphView(this, meta.color), FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        wrap.addView(core, FrameLayout.LayoutParams(dp(120), dp(120), Gravity.CENTER))
        return OrbViews(wrap, halo, core)
    }

    /** mode: "pulse" (writing, 2.6s), "breath" (playing, 4.5s, wider swing), "dim" (error,
     * static, half opacity) -- matches the design's softpulse/slowbreath keyframes. */
    private fun animateOrb(orb: OrbViews, mode: String) {
        orbAnimator?.cancel()
        if (mode == "dim") {
            orb.halo.scaleX = 1f; orb.halo.scaleY = 1f; orb.halo.alpha = 0.5f
            orb.core.scaleX = 1f; orb.core.scaleY = 1f; orb.core.alpha = 0.5f
            return
        }
        val (durationMs, minScale, maxScale) = if (mode == "breath") Triple(4500L, 0.82f, 1.08f) else Triple(2600L, 0.94f, 1.06f)
        orbAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                val wave = (kotlin.math.sin(t * 2 * Math.PI).toFloat() + 1f) / 2f
                val s = minScale + (maxScale - minScale) * wave
                orb.halo.scaleX = s; orb.halo.scaleY = s
                orb.core.scaleX = s; orb.core.scaleY = s
                if (mode == "pulse") {
                    val a = 0.7f + 0.3f * wave
                    orb.halo.alpha = a; orb.core.alpha = a
                } else {
                    orb.halo.alpha = 1f; orb.core.alpha = 1f
                }
            }
            start()
        }
    }

    private fun stopLink(): TextView = TextView(this).apply {
        text = "Stop"
        setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
        textSize = 16f
        letterSpacing = 0.02f
        setPadding(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { stopMeditation() }
    }

    private fun buildMeditateScreen(): View {
        val screen = FrameLayout(this)
        val view = when {
            meditationLoading -> buildMeditateWritingView()
            meditationError != null -> buildMeditateErrorView()
            else -> buildMeditatePlayingView()
        }
        screen.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return screen
    }

    private fun buildMeditateWritingView(): View {
        val root = FrameLayout(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }

        val orb = buildOrb()
        column.addView(orb.wrap, LinearLayout.LayoutParams(dp(200), dp(200)))
        animateOrb(orb, "pulse")

        column.addView(TextView(this).apply {
            text = "Writing your meditation…"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 153))
            textSize = 16.5f
            letterSpacing = 0.02f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(30) })

        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildMeditateErrorView(): View {
        val root = FrameLayout(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }

        val orb = buildOrb()
        column.addView(orb.wrap, LinearLayout.LayoutParams(dp(200), dp(200)))
        animateOrb(orb, "dim")

        column.addView(TextView(this).apply {
            text = meditationError
            setTextColor(meta.color)
            textSize = 16.5f
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            alpha = 0.9f
        }, LinearLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(30) })

        column.addView(Button(this).apply {
            text = "Try again"
            setAllCaps(false)
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF0C1018.toInt())
            backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
            elevation = dp(6).toFloat()
            setOnClickListener { startGuidedMeditation() }
        }, LinearLayout.LayoutParams(dp(200), dp(52)).apply { topMargin = dp(26) })

        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(stopLink(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
        ).apply { bottomMargin = dp(20) })
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildMeditatePlayingView(): View {
        val root = FrameLayout(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // Bottom padding reserves room for the "Stop" link, which is pinned to the
            // FrameLayout's bottom separately so it never scrolls with the captions.
            setPadding(0, 0, 0, dp(64))
        }

        val orb = buildOrb()
        column.addView(orb.wrap, LinearLayout.LayoutParams(dp(200), dp(200)).apply { topMargin = dp(56) })
        animateOrb(orb, "breath")

        column.addView(TextView(this).apply {
            text = "PLAYING…"
            setTextColor(meta.color)
            textSize = 13.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.09f
            alpha = 0.85f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(22) })

        val captionScroll = ScrollView(this).apply {
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(26))
            isVerticalScrollBarEnabled = false
        }
        val captionColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val paragraphs = (meditationScript ?: "")
            .split(Regex("\\n{2,}|\\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        paragraphs.forEachIndexed { index, paragraph ->
            captionColumn.addView(TextView(this).apply {
                text = paragraph
                setTextColor(Theme.colorWithAlpha(Color.WHITE, 209))
                textSize = 18f
                gravity = Gravity.CENTER
                setLineSpacing(dp(6).toFloat(), 1f)
                alpha = 0f
                animate().alpha(1f).setStartDelay(index * 120L).setDuration(500).start()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(18) })
        }
        captionScroll.addView(captionColumn, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(captionScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
        ).apply { topMargin = dp(20); leftMargin = dp(30); rightMargin = dp(30) })

        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(stopLink(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
        ).apply { bottomMargin = dp(20) })
        return root
    }

    private fun startGuidedMeditation() {
        val apiKey = AiReportSettings.getApiKey(this)
        if (apiKey.isNullOrBlank()) return // the button that calls this is already gated on a key existing
        mode = "meditate"
        meditationScript = null
        meditationError = null
        meditationLoading = true
        renderBody()
        lifecycleScope.launch {
            val prompt = AiReportSettings.buildGuidedMeditationPrompt(levelKey)
            val result = withContext(Dispatchers.IO) { GeminiReportClient.generateReport(apiKey, prompt) }
            meditationLoading = false
            result.onSuccess { script ->
                meditationScript = script
                if (mode == "meditate") {
                    renderBody()
                    speakMeditation(script)
                }
            }.onFailure {
                meditationError = "Couldn't start the guided meditation: ${it.message ?: "unknown error"}"
                if (mode == "meditate") renderBody()
            }
        }
    }

    private fun ensureTts(onReady: () -> Unit) {
        if (::tts.isInitialized && ttsReady) {
            onReady()
            return
        }
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts.setLanguage(Locale.getDefault())
                onReady()
            } else {
                meditationError = "Text-to-speech isn't available on this device."
                if (mode == "meditate") renderBody()
            }
        }
    }

    private fun speakMeditation(script: String) {
        ensureTts {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (mode == "meditate") {
                            orbAnimator?.cancel()
                            mode = "reco"
                            renderBody()
                        }
                    }
                }
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        if (mode == "meditate") {
                            orbAnimator?.cancel()
                            mode = "reco"
                            renderBody()
                        }
                    }
                }
            })
            tts.speak(script, TextToSpeech.QUEUE_FLUSH, null, "calmsense_meditation")
        }
    }

    private fun stopMeditation() {
        if (::tts.isInitialized) tts.stop()
        orbAnimator?.cancel()
        mode = "reco"
        renderBody()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

private data class LevelMeta(
    val displayName: String,
    val color: Int,
    val context: String,
    val headline: String,
    val body: String,
    val ctaLabel: String?,
)

private fun levelMeta(level: String): LevelMeta = when (level) {
    "RELAXED" -> LevelMeta(
        displayName = "Relaxed",
        color = Theme.MINT,
        context = "Nice work — here's a way to stay there",
        headline = "You're in a good place",
        body = "Your signals look calm and steady. No need to do anything right now — maybe just notice what's working, and come back tomorrow to keep the streak going.",
        ctaLabel = null,
    )
    "MODERATE" -> LevelMeta(
        displayName = "Moderate",
        color = Theme.AMBER,
        context = "Here's something that might help",
        headline = "A short breathing break can help",
        body = "You're carrying a little tension. A minute of slow, guided breathing can bring your heart rate and focus back down. No pressure — it's here whenever you're ready.",
        ctaLabel = "Start Breathing Exercise",
    )
    else -> LevelMeta(
        displayName = "High",
        color = Theme.CORAL,
        context = "Let's take this one slowly",
        headline = "Let's slow things down together",
        body = "Your readings suggest you're pretty stressed right now. That's okay. Let's do a few slow breaths together — it only takes a couple of minutes, and it really does help.",
        ctaLabel = "Start Breathing Exercise",
    )
}

/** Level-colored breathing ambient glow (7s cycle), same treatment as the Welcome and
 * Onboarding hero glows -- this screen is meant to feel emotionally responsive, unlike the
 * low-key utility glow on Settings/Trends. */
private class LevelGlowView(context: Context, private val glowColor: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(Theme.colorWithAlpha(glowColor, 66), Theme.colorWithAlpha(glowColor, 0)),
            floatArrayOf(0f, 0.68f),
            Shader.TileMode.CLAMP,
        )
        animator?.cancel()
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

/** Blurred glow behind the meditation orb's core circle -- matches the design's `halo`
 * layer (radial gradient + blur), scaled/faded externally by RecommendationActivity's
 * animateOrb() rather than animating itself, since halo and core must move in lockstep. */
private class OrbHaloView(context: Context, private val glowColor: Int) : View(context) {
    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // required for the BlurMaskFilter below

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(dpf(3f), BlurMaskFilter.Blur.NORMAL)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(Theme.colorWithAlpha(glowColor, 66), Theme.colorWithAlpha(glowColor, 0)),
            floatArrayOf(0f, 0.7f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawCircle(width / 2f, height / 2f, width / 2f, paint)
    }

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density
}

/** Simplified heart-outline glyph (not an exact SVG port -- see the class doc above for
 * why), drawn as six cubic segments in a 24x24 coordinate space. */
private class HeartGlyphView(context: Context, tint: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = tint
    }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val s = w / 24f
        paint.strokeWidth = 1.6f * s
        path.reset()
        path.moveTo(12f * s, 21f * s)
        path.cubicTo(7f * s, 17f * s, 2.5f * s, 13.5f * s, 2.5f * s, 8.5f * s)
        path.cubicTo(2.5f * s, 5.5f * s, 5f * s, 3.5f * s, 8f * s, 3.5f * s)
        path.cubicTo(10f * s, 3.5f * s, 11.3f * s, 4.6f * s, 12f * s, 6f * s)
        path.cubicTo(12.7f * s, 4.6f * s, 14f * s, 3.5f * s, 16f * s, 3.5f * s)
        path.cubicTo(19f * s, 3.5f * s, 21.5f * s, 5.5f * s, 21.5f * s, 8.5f * s)
        path.cubicTo(21.5f * s, 13.5f * s, 17f * s, 17f * s, 12f * s, 21f * s)
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }
}
