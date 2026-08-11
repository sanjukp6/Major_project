package com.majorpresage.stressassessment

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Launcher-adjacent dashboard screen (reached from WelcomeActivity's "Get Started"). Shows
 * locally-stored assessment history (Room/SQLite, see AppDatabase.kt) -- no backend,
 * on-device only. Implements the design from claude.ai/design project "CalmSense app
 * welcome screen" (dd7bacec-1604-488a-ab43-da8757486fb2, file "CalmSense Dashboard.dc.html"),
 * read directly via the DesignSync MCP tool, not guessed. android-frame.jsx/support.js in
 * that project are design-canvas preview infrastructure only, not ported (confirmed when
 * implementing WelcomeActivity from the same project).
 */
class HomeActivity : ComponentActivity() {
    private lateinit var latestCard: LinearLayout
    private lateinit var historyHeaderRow: LinearLayout
    private lateinit var historyContainer: LinearLayout
    private val dayTimeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val weekdayFormat = SimpleDateFormat("EEE", Locale.getDefault())
    private val monthDayFormat = SimpleDateFormat("MMM d", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        loadHistory()  // refresh every time we return here, e.g. after a capture session
    }

    private fun loadHistory() {
        lifecycleScope.launch {
            val results = AppDatabase.get(this@HomeActivity).assessmentDao().getAll()
            renderLatest(results.firstOrNull())          // getAll() orders newest-first
            renderHistory(results.drop(1))                // everything after the latest
        }
    }

    // ---- Latest Reading card ----

    private fun renderLatest(latest: AssessmentResult?) {
        latestCard.removeAllViews()
        if (latest == null) {
            latestCard.addView(TextView(this).apply {
                text = "No assessments yet -- tap \"New Assessment\" above to get your first reading."
                setTextColor(Theme.TEXT_MUTED)
                textSize = 13f
            })
            return
        }
        val accent = Theme.colorForLevel(latest.stressLevel)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val levelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        levelRow.addView(dotView(accent), LinearLayout.LayoutParams(dp(11), dp(11)).apply { marginEnd = dp(9) })
        levelRow.addView(TextView(this).apply {
            text = readableLevel(latest.stressLevel)
            setTextColor(accent)
            textSize = 30f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        leftCol.addView(levelRow)

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        metaRow.addView(TextView(this).apply {
            text = "${(latest.confidence * 100).roundToInt()}%"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 230))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textSize = 13.5f
        })
        metaRow.addView(TextView(this).apply {
            text = " confidence  •  " + DateUtils.getRelativeTimeSpanString(
                latest.timestampMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
            )
            setTextColor(Theme.TEXT_MUTED)
            textSize = 13.5f
        })
        leftCol.addView(metaRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(10) })

        row.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val ring = ConfidenceRingView(this).apply {
            progress = latest.confidence
            ringColor = accent
        }
        row.addView(ring, LinearLayout.LayoutParams(dp(70), dp(70)))

        latestCard.addView(row)
    }

    // ---- History list ----

    private fun renderHistory(results: List<AssessmentResult>) {
        // Nothing to show yet if there's 0-1 total assessments (the single one, if any,
        // is already shown in the Latest Reading card above) -- hide the section entirely
        // rather than leaving a "History" header floating over an empty list.
        historyHeaderRow.visibility = if (results.isEmpty()) View.GONE else View.VISIBLE
        historyContainer.removeAllViews()
        for (result in results) {
            historyContainer.addView(historyRow(result))
        }
    }

    private fun historyRow(result: AssessmentResult): LinearLayout {
        val accent = Theme.colorForLevel(result.stressLevel)
        val (dayLabel, timeLabel) = historyDateParts(result.timestampMs)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 9))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 20))
                cornerRadius = dp(18).toFloat()
            }
            setPadding(dp(17), dp(15), dp(17), dp(15))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(11) }

            // icon badge
            addView(FrameLayout(this@HomeActivity).apply {
                background = GradientDrawable().apply {
                    setColor(Theme.colorWithAlpha(accent, 31))
                    cornerRadius = dp(12).toFloat()
                }
                addView(dotView(accent), FrameLayout.LayoutParams(dp(9), dp(9), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(13) })

            // level + confidence
            val textCol = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(this@HomeActivity).apply {
                text = readableLevel(result.stressLevel)
                setTextColor(accent)
                textSize = 16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            textCol.addView(TextView(this@HomeActivity).apply {
                text = "${(result.confidence * 100).roundToInt()}% confidence"
                setTextColor(Theme.TEXT_MUTED)
                textSize = 12.5f
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) })
            addView(textCol)

            // date, right-aligned two-line
            addView(TextView(this@HomeActivity).apply {
                text = "$dayLabel\n$timeLabel"
                setTextColor(Theme.colorWithAlpha(Color.WHITE, 115))
                textSize = 12.5f
                gravity = Gravity.END
                setLineSpacing(0f, 1.1f)
            })
        }
    }

    private fun historyDateParts(timestampMs: Long): Pair<String, String> {
        val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
        val today = Calendar.getInstance()
        val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val dayLabel = when {
            isSameDay(target, today) -> "Today"
            isSameDay(target, yesterday) -> "Yesterday"
            System.currentTimeMillis() - timestampMs < 7L * 24 * 60 * 60 * 1000 -> weekdayFormat.format(Date(timestampMs))
            else -> monthDayFormat.format(Date(timestampMs))
        }
        return dayLabel to dayTimeFormat.format(Date(timestampMs))
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun readableLevel(raw: String): String = when (raw) {
        "RELAXED" -> "Relaxed"
        "MODERATE" -> "Moderate"
        "HIGH" -> "High"
        else -> raw
    }

    /** Actual size is set by the caller's LayoutParams -- this just builds the round shape. */
    private fun dotView(color: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    // ---- Layout ----

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_MID, Theme.BACKGROUND_BOTTOM),
            )
        }

        val glow = AmbientGlowSmall(this)
        root.addView(glow, FrameLayout.LayoutParams(dp(320), dp(260), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(-40)
        })

        val scrollContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(30))
        }

        // header
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        brandRow.addView(dotView(Theme.TEAL), LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(11) })
        val brandTextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandTextCol.addView(TextView(this).apply {
            text = "CalmSense"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 21f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        brandTextCol.addView(TextView(this).apply {
            text = "Camera-based stress assessment"
            setTextColor(Theme.TEXT_MUTED)
            textSize = 12.5f
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(3) })
        brandRow.addView(brandTextCol)
        headerRow.addView(brandRow)

        headerRow.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 10))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 26))
                cornerRadius = dp(14).toFloat()
            }
            addView(ImageView(this@HomeActivity).apply {
                setImageResource(R.drawable.ic_trends)
            }, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@HomeActivity, TrendsActivity::class.java))
            }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(100).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })

        headerRow.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 10))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 26))
                cornerRadius = dp(14).toFloat()
            }
            addView(ImageView(this@HomeActivity).apply {
                setImageResource(R.drawable.ic_settings)
            }, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@HomeActivity, SettingsActivity::class.java))
            }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(100).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))

        scrollContent.addView(headerRow)

        // primary action
        val newAssessmentButton = Button(this).apply {
            text = "New Assessment"
            setAllCaps(false)
            textSize = 16.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF0A0D16.toInt())
            backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            elevation = dp(6).toFloat()
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_camera, 0, 0, 0)
            compoundDrawablePadding = dp(10)
            setOnClickListener {
                startActivity(Intent(this@HomeActivity, CaptureActivity::class.java))
            }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                }
                false
            }
        }
        scrollContent.addView(newAssessmentButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56),
        ).apply { topMargin = dp(22) })

        // latest reading
        scrollContent.addView(sectionLabel("LATEST READING"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(26); bottomMargin = dp(11) })

        latestCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.colorWithAlpha(Theme.MINT, 18), Theme.colorWithAlpha(Color.WHITE, 8)),
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 23))
            }
            setPadding(dp(22), dp(22), dp(22), dp(22))
        }
        scrollContent.addView(latestCard)

        // history
        historyHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        historyHeaderRow.addView(sectionLabel("HISTORY"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        historyHeaderRow.addView(TextView(this).apply {
            text = "See all"
            setTextColor(Theme.colorWithAlpha(Theme.TEAL, 217))
            textSize = 12.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            // No dedicated "all history" screen exists yet -- History already lists every
            // stored result (not paginated), so this is currently a no-op kept for visual
            // parity with the design rather than wired to real navigation.
            setOnClickListener { }
        })
        scrollContent.addView(historyHeaderRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(28); bottomMargin = dp(12) })

        historyContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scrollContent.addView(historyContainer)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(scrollContent)
        }
        root.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            scrollContent.setPadding(dp(22) + bars.left, dp(20) + bars.top, dp(22) + bars.right, dp(30) + bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Theme.colorWithAlpha(Color.WHITE, 102))
        textSize = 12f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        letterSpacing = 0.14f
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

/** Circular confidence indicator: background track + a progress arc + centered percentage
 * text. Colors/proportions match the Dashboard design's 70x70 SVG ring (6px stroke). */
private class ConfidenceRingView(context: android.content.Context) : View(context) {
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    var ringColor: Int = Color.WHITE
        set(value) { field = value; invalidate() }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Theme.colorWithAlpha(Color.WHITE, 26)
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val bounds = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val strokeW = w * 6f / 70f
        trackPaint.strokeWidth = strokeW
        progressPaint.strokeWidth = strokeW
        textPaint.textSize = w * 16f / 70f
        val inset = strokeW / 2f
        bounds.set(inset, inset, w - inset, h - inset)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        progressPaint.color = ringColor
        canvas.drawArc(bounds, 0f, 360f, false, trackPaint)
        canvas.drawArc(bounds, -90f, 360f * progress, false, progressPaint)
        val pct = (progress * 100).roundToInt()
        val textY = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("$pct", width / 2f, textY, textPaint)
    }
}

/** Static (non-animated, for simplicity on this screen) ambient glow behind the header --
 * a lighter-weight cousin of WelcomeActivity's AmbientGlowView, matching the Dashboard
 * design's subtler top-of-screen glow. */
private class AmbientGlowSmall(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        paint.shader = RadialGradient(
            w / 2f, h / 2f, w / 2f,
            intArrayOf(
                Theme.colorWithAlpha(Theme.TEAL, 31),
                Theme.colorWithAlpha(Theme.VIOLET, 18),
                Theme.colorWithAlpha(Theme.TEAL, 0),
            ),
            floatArrayOf(0f, 0.45f, 0.72f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawCircle(width / 2f, height / 2f, width / 2f, paint)
    }
}
