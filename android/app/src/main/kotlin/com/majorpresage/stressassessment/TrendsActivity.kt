package com.majorpresage.stressassessment

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Trends screen, reached from Home's new trends icon. Implements the design from
 * claude.ai/design project "CalmSense onboarding flow"
 * (d8b44a88-22f6-47f7-a853-049171ec5d16, file "CalmSense Trends.dc.html"), imported and
 * read via the DesignSync MCP tool, not guessed. Ported by hand -- support.js in that
 * project is dc-runtime preview infrastructure only, not part of the actual screen.
 *
 * Unlike the design's hard-coded mock week/month arrays, every number here comes from the
 * real Room history (AssessmentDao.getAll(), loaded once and cached in `allResults`,
 * re-aggregated locally whenever the Week/Month segmented control changes -- no repeat DB
 * hits). Days/weeks with zero readings are simply omitted from the chart rather than
 * fabricated as a flat line, and the whole chart+breakdown section is replaced with an
 * honest empty state when the selected period has no readings at all.
 *
 * Also hosts the opt-in "AI Summary" card (only shown once enabled in Settings -- see
 * AiReportSettings.kt), which sends this same period's numeric aggregates to Google Gemini
 * to generate a short plain-language summary.
 */
class TrendsActivity : ComponentActivity() {
    private lateinit var bodyContainer: LinearLayout
    private lateinit var weekButton: TextView
    private lateinit var monthButton: TextView
    private var range: String = "Week"
    private var allResults: List<AssessmentResult> = emptyList()

    private var aiReportText: String? = null
    private var aiReportLoading = false
    private var aiReportError: String? = null

    private val weekdayFormat = SimpleDateFormat("EEE", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        lifecycleScope.launch {
            allResults = AppDatabase.get(this@TrendsActivity).assessmentDao().getAll()
            renderBody()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_MID, Theme.BACKGROUND_BOTTOM),
            )
        }

        val glow = LowKeyGlowView(this)
        root.addView(glow, FrameLayout.LayoutParams(dp(300), dp(260), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
            topMargin = dp(20)
        })

        val content = FrameLayout(this)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backButton = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { finish() }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.animate().alpha(0.5f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().alpha(1f).setDuration(140).start()
                }
                false
            }
        }
        backButton.addView(BackChevronView(this), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        header.addView(backButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(TextView(this).apply {
            text = "Trends"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(2) })
        content.addView(header, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(24); leftMargin = dp(12) })

        bodyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(0), dp(4), dp(40))
        }
        val scroll = ScrollView(this).apply {
            addView(bodyContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ).apply { topMargin = dp(80); leftMargin = dp(20); rightMargin = dp(20) })

        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    // ---- body rebuild (called on load + every range change) ----

    private fun renderBody() {
        bodyContainer.removeAllViews()

        bodyContainer.addView(segmentedControlRow(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(16) })

        val trends = computeTrends(range, allResults)

        val summaryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val avgValueView = if (trends.avgLevel != null) {
            val (name, color) = levelDisplay(trends.avgLevel)
            TextView(this).apply { text = name; setTextColor(color); textSize = 17f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
        } else {
            TextView(this).apply { text = "--"; setTextColor(Theme.TEXT_MUTED); textSize = 17f }
        }
        summaryRow.addView(statCard("Average", avgValueView), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        summaryRow.addView(
            statCard("Readings", TextView(this).apply {
                text = trends.readingCount.toString()
                setTextColor(0xFFF4F6FA.toInt())
                textSize = 20f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) },
        )
        val trendColor = when (trends.trendDir) { "down" -> Theme.MINT; "up" -> Theme.CORAL; else -> Theme.AMBER }
        val trendArrow = when (trends.trendDir) { "down" -> "↓"; "up" -> "↑"; else -> "→" }
        summaryRow.addView(
            statCard("Trend", TextView(this).apply {
                text = "$trendArrow ${trends.trendWord}"
                setTextColor(trendColor)
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        bodyContainer.addView(summaryRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(16) })

        if (trends.readingCount == 0) {
            bodyContainer.addView(emptyStateCard())
            return
        }

        val chartCard = cardContainer()
        chartCard.addView(TextView(this).apply {
            text = if (range == "Week") "This week" else "This month"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        chartCard.addView(
            TrendChartView(this).apply { setData(trends.labels, trends.values) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(178)),
        )
        bodyContainer.addView(chartCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(16) })

        val breakdownCard = cardContainer()
        breakdownCard.addView(TextView(this).apply {
            text = "Level breakdown"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })
        breakdownCard.addView(breakdownBar(trends.breakdownPct), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)))
        breakdownCard.addView(breakdownLegend(trends.breakdownPct), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(16) })
        bodyContainer.addView(breakdownCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(16) })

        // Opt-in only -- see AiReportSettings.kt's doc comment for the privacy framing.
        // Not shown at all unless the user has already turned this on in Settings; this
        // screen never nags a user who hasn't opted in.
        if (AiReportSettings.isEnabled(this)) {
            bodyContainer.addView(buildAiSummarySection(trends))
        }
    }

    // ---- building blocks ----

    private fun cardContainer(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = GradientDrawable().apply {
            setColor(Theme.colorWithAlpha(Color.WHITE, 17))
            setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 23))
            cornerRadius = dp(22).toFloat()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun segmentedControlRow(): LinearLayout {
        val outer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 15))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 20))
                cornerRadius = dp(99).toFloat()
            }
        }
        weekButton = segmentButton("Week")
        monthButton = segmentButton("Month")
        pill.addView(weekButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pill.addView(monthButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(3) })
        outer.addView(pill)

        listOf(weekButton to "Week", monthButton to "Month").forEach { (button, key) ->
            val active = range == key
            button.background = if (active) {
                GradientDrawable().apply { setColor(0xFFF6F8FB.toInt()); cornerRadius = dp(99).toFloat() }
            } else null
            button.setTextColor(if (active) 0xFF0C1018.toInt() else Theme.colorWithAlpha(Color.WHITE, 128))
        }
        return outer
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun segmentButton(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 13.5f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(18), dp(7), dp(18), dp(7))
        isClickable = true
        setOnClickListener {
            if (range != label) {
                range = label
                aiReportText = null
                aiReportError = null
                renderBody()
            }
        }
    }

    private fun statCard(label: String, valueView: View): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(14), dp(10), dp(14))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 15))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 20))
                cornerRadius = dp(18).toFloat()
            }
        }
        card.addView(valueView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(TextView(this).apply {
            text = label.uppercase()
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 115))
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        return card
    }

    private fun breakdownBar(pct: Map<String, Int>): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(Theme.colorWithAlpha(Color.WHITE, 10))
            }
        }
        val segments = listOf("RELAXED" to Theme.MINT, "MODERATE" to Theme.AMBER, "HIGH" to Theme.CORAL)
        segments.forEachIndexed { index, (key, color) ->
            bar.addView(
                View(this).apply { setBackgroundColor(Theme.colorWithAlpha(color, 217)) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (pct[key] ?: 0).toFloat()).apply {
                    if (index < segments.lastIndex) marginEnd = dp(2)
                },
            )
        }
        return bar
    }

    private fun breakdownLegend(pct: Map<String, Int>): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(Triple("RELAXED", "Relaxed", Theme.MINT), Triple("MODERATE", "Moderate", Theme.AMBER), Triple("HIGH", "High", Theme.CORAL))
            .forEach { (key, label, color) ->
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val dotRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                dotRow.addView(View(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
                }, LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(7) })
                dotRow.addView(TextView(this).apply {
                    text = label
                    setTextColor(Theme.colorWithAlpha(Color.WHITE, 184))
                    textSize = 13f
                })
                col.addView(dotRow)
                col.addView(TextView(this).apply {
                    text = "${pct[key] ?: 0}%"
                    setTextColor(0xFFEEF2F8.toInt())
                    textSize = 18f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) })
                row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        return row
    }

    private fun emptyStateCard(): LinearLayout {
        val card = cardContainer().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(40), dp(24), dp(40))
        }
        val icon = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(Color.WHITE, 15))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 31))
            }
        }
        val dotsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(Theme.MINT, Theme.AMBER, Theme.CORAL).forEachIndexed { index, color ->
            dotsRow.addView(View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Theme.colorWithAlpha(color, 179)) }
            }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { if (index < 2) marginEnd = dp(4) })
        }
        icon.addView(dotsRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        card.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(14) })
        card.addView(TextView(this).apply {
            text = "Not enough readings yet — check back after a few more assessments"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 140))
            textSize = 14f
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        return card
    }

    // ---- AI Summary (opt-in, see AiReportSettings.kt) ----

    @SuppressLint("ClickableViewAccessibility")
    private fun buildAiSummarySection(trends: TrendsData): LinearLayout {
        val card = cardContainer()
        card.addView(TextView(this).apply {
            text = "AI Summary"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

        val apiKey = AiReportSettings.getApiKey(this)
        when {
            apiKey.isNullOrBlank() -> {
                card.addView(TextView(this).apply {
                    text = "Add your Gemini API key in Settings to generate a plain-language summary of these trends."
                    setTextColor(Theme.colorWithAlpha(Color.WHITE, 138))
                    textSize = 13.5f
                    setLineSpacing(dp(2).toFloat(), 1f)
                })
                card.addView(TextView(this).apply {
                    text = "Open Settings"
                    setTextColor(Theme.VIOLET)
                    textSize = 13.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setOnClickListener { startActivity(Intent(this@TrendsActivity, SettingsActivity::class.java)) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
            }
            aiReportLoading -> {
                card.addView(TextView(this).apply {
                    text = "Generating summary…"
                    setTextColor(Theme.colorWithAlpha(Color.WHITE, 138))
                    textSize = 13.5f
                })
            }
            aiReportText != null -> {
                card.addView(TextView(this).apply {
                    text = aiReportText
                    setTextColor(Theme.colorWithAlpha(Color.WHITE, 199))
                    textSize = 14.5f
                    setLineSpacing(dp(3).toFloat(), 1f)
                })
                card.addView(TextView(this).apply {
                    text = "Regenerate"
                    setTextColor(Theme.VIOLET)
                    textSize = 13.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setOnClickListener { runAiSummary(trends, apiKey) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
            }
            else -> {
                if (aiReportError != null) {
                    card.addView(TextView(this).apply {
                        text = aiReportError
                        setTextColor(Theme.CORAL)
                        textSize = 13f
                        setLineSpacing(dp(2).toFloat(), 1f)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
                }
                card.addView(Button(this).apply {
                    text = "Generate AI Summary"
                    setAllCaps(false)
                    textSize = 15.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(0xFF0C1018.toInt())
                    backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
                    setOnClickListener { runAiSummary(trends, apiKey) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
            }
        }
        return card
    }

    private fun runAiSummary(trends: TrendsData, apiKey: String) {
        aiReportLoading = true
        aiReportError = null
        renderBody()
        lifecycleScope.launch {
            val rangeLabel = if (range == "Week") "past 7 days" else "past 4 weeks"
            val prompt = AiReportSettings.buildReportPrompt(rangeLabel, trends.periodResults)
            val result = withContext(Dispatchers.IO) { GeminiReportClient.generateReport(apiKey, prompt) }
            aiReportLoading = false
            result.onSuccess { aiReportText = it }
                .onFailure { aiReportError = "Couldn't generate a summary: ${it.message ?: "unknown error"}" }
            renderBody()
        }
    }

    // ---- data aggregation (real Room data, not the design's mock arrays) ----

    private fun levelValue(name: String): Int = when (name) {
        "RELAXED" -> 0
        "MODERATE" -> 1
        else -> 2 // HIGH
    }

    private fun levelDisplay(v: Int): Pair<String, Int> = when (v) {
        0 -> "Relaxed" to Theme.MINT
        1 -> "Moderate" to Theme.AMBER
        else -> "High" to Theme.CORAL
    }

    private fun startOfDay(ms: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun computeTrends(range: String, all: List<AssessmentResult>): TrendsData {
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60 * 60 * 1000
        val periodMs = if (range == "Week") 7 * dayMs else 28 * dayMs
        val periodStart = now - periodMs
        val prevStart = periodStart - periodMs
        val current = all.filter { it.timestampMs >= periodStart }
        val previous = all.filter { it.timestampMs in prevStart until periodStart }

        val labels = mutableListOf<String>()
        val values = mutableListOf<Int>()
        if (range == "Week") {
            for (dayOffset in 6 downTo 0) {
                val dayStart = startOfDay(now) - dayOffset * dayMs
                val dayEnd = dayStart + dayMs
                val dayResults = all.filter { it.timestampMs in dayStart until dayEnd }
                if (dayResults.isNotEmpty()) {
                    labels.add(weekdayFormat.format(Date(dayStart)))
                    values.add(dayResults.map { levelValue(it.stressLevel) }.average().roundToInt())
                }
            }
        } else {
            for (weekOffset in 3 downTo 0) {
                val weekEnd = now - weekOffset * 7 * dayMs
                val weekStart = weekEnd - 7 * dayMs
                val weekResults = all.filter { it.timestampMs in weekStart until weekEnd }
                if (weekResults.isNotEmpty()) {
                    labels.add("W${4 - weekOffset}")
                    values.add(weekResults.map { levelValue(it.stressLevel) }.average().roundToInt())
                }
            }
        }

        val avgLevel = if (current.isEmpty()) {
            null
        } else {
            current.groupingBy { it.stressLevel }.eachCount().maxByOrNull { it.value }?.key?.let { levelValue(it) }
        }

        val currentMean = if (current.isEmpty()) null else current.map { levelValue(it.stressLevel) }.average()
        val previousMean = if (previous.isEmpty()) null else previous.map { levelValue(it.stressLevel) }.average()
        val (trendWord, trendDir) = when {
            currentMean == null -> "No data" to "flat"
            previousMean == null -> "New" to "flat"
            currentMean < previousMean - 0.15 -> "Improving" to "down"
            currentMean > previousMean + 0.15 -> "Rising" to "up"
            else -> "Steady" to "flat"
        }

        val breakdownPct = if (current.isEmpty()) {
            emptyMap()
        } else {
            val total = current.size
            mapOf(
                "RELAXED" to (current.count { it.stressLevel == "RELAXED" } * 100 / total),
                "MODERATE" to (current.count { it.stressLevel == "MODERATE" } * 100 / total),
                "HIGH" to (current.count { it.stressLevel == "HIGH" } * 100 / total),
            )
        }

        return TrendsData(labels, values, current.size, avgLevel, trendWord, trendDir, breakdownPct, current)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

private data class TrendsData(
    val labels: List<String>,
    val values: List<Int>,
    val readingCount: Int,
    val avgLevel: Int?,
    val trendWord: String,
    val trendDir: String,
    val breakdownPct: Map<String, Int>,
    /** The raw per-reading results for this period -- used only to build the AI Summary
     * prompt (AiReportSettings.buildReportPrompt), which needs per-day level/confidence,
     * not just the chart's daily/weekly-averaged values. */
    val periodResults: List<AssessmentResult>,
)

/** Low-key ambient glow, identical treatment to Settings' -- both are utility screens, not
 * hero moments, so the same muted `cs-drift` keyframes apply (11s, blue-tinted). */
// LowKeyGlowView moved to Theme.kt -- was an exact duplicate of SettingsActivity's copy,
// which Kotlin rejects once both files exist in the same package (see Theme.kt's doc
// comment on the class for why).

/** Feather "chevron-left" glyph (viewBox 0 0 24 24), for the header back button. */
private class BackChevronView(context: Context) : View(context) {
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
        path.moveTo(15f * s, 18f * s)
        path.lineTo(9f * s, 12f * s)
        path.lineTo(15f * s, 6f * s)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }
}

/** The stress-level-over-time line chart: gridlines for the three level bands (High top,
 * Relaxed bottom, matching the design's inverted mapping), a colored line per segment
 * (colored by its left endpoint's level, same rule the design's SVG uses), dots at each
 * data point, and day/week labels along the bottom. */
private class TrendChartView(context: Context) : View(context) {
    private var labels: List<String> = emptyList()
    private var values: List<Int> = emptyList()

    fun setData(labels: List<String>, values: List<Int>) {
        this.labels = labels
        this.values = values
        invalidate()
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = dpf(1f)
        color = Theme.colorWithAlpha(Color.WHITE, 18)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpf(2.6f)
        strokeCap = Paint.Cap.ROUND
    }
    private val dotGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF0C1018.toInt()
        strokeWidth = dpf(1.2f)
    }
    private val bandLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dpf(10.5f)
        textAlign = Paint.Align.RIGHT
    }
    private val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dpf(10f)
        textAlign = Paint.Align.CENTER
        color = Theme.colorWithAlpha(Color.WHITE, 102)
    }

    private val bandColors = intArrayOf(Theme.MINT, Theme.AMBER, Theme.CORAL)
    private val bandLabels = arrayOf("Relaxed", "Moderate", "High")

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val n = values.size
        if (n == 0) return

        val padL = dpf(38f)
        val padR = dpf(8f)
        val padT = dpf(10f)
        val padB = dpf(20f)
        val plotW = width - padL - padR
        val plotH = height - padT - padB

        fun x(i: Int): Float = padL + if (n == 1) plotW / 2f else plotW * i / (n - 1)
        fun yv(v: Int): Float = padT + plotH * (1f - v / 2f)

        for (v in 0..2) {
            val gy = yv(v)
            canvas.drawLine(padL, gy, width - padR, gy, gridPaint)
            bandLabelPaint.color = Theme.colorWithAlpha(bandColors[v], 191)
            canvas.drawText(bandLabels[v], padL - dpf(8f), gy + dpf(3.5f), bandLabelPaint)
        }

        for (i in 0 until n - 1) {
            linePaint.color = Theme.colorWithAlpha(bandColors[values[i]], 230)
            canvas.drawLine(x(i), yv(values[i]), x(i + 1), yv(values[i + 1]), linePaint)
        }

        for (i in 0 until n) {
            val c = bandColors[values[i]]
            dotGlowPaint.color = Theme.colorWithAlpha(c, 46)
            canvas.drawCircle(x(i), yv(values[i]), dpf(6f), dotGlowPaint)
            dotPaint.color = c
            canvas.drawCircle(x(i), yv(values[i]), dpf(3.4f), dotPaint)
            canvas.drawCircle(x(i), yv(values[i]), dpf(3.4f), dotStrokePaint)
        }

        labels.forEachIndexed { i, label ->
            if (i < n) canvas.drawText(label, x(i), height - dpf(4f), xLabelPaint)
        }
    }

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density
}
