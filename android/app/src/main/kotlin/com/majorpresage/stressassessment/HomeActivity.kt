package com.majorpresage.stressassessment

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * New launcher screen (was MainActivity before the UI restructure -- the live capture flow
 * moved to CaptureActivity, reached from here via "New Assessment"). Shows locally-stored
 * assessment history (Room/SQLite, see AppDatabase.kt) -- no backend, on-device only.
 */
class HomeActivity : ComponentActivity() {
    private lateinit var historyContainer: LinearLayout
    private lateinit var emptyStateLabel: TextView
    private val dateFormat = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())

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
            renderHistory(results)
        }
    }

    private fun renderHistory(results: List<AssessmentResult>) {
        historyContainer.removeAllViews()
        emptyStateLabel.visibility = if (results.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        for (result in results) {
            historyContainer.addView(historyRow(result))
        }
    }

    private fun historyRow(result: AssessmentResult): LinearLayout {
        val accent = Theme.colorForLevel(result.stressLevel)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Theme.CARD_OVERLAY)
                setStroke(dp(1), Theme.colorWithAlpha(accent, 60))
                cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }

            addView(TextView(this@HomeActivity).apply {
                text = result.stressLevel
                setTextColor(accent)
                textSize = 16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@HomeActivity).apply {
                text = "${(result.confidence * 100).roundToInt()}%"
                setTextColor(Theme.TEXT_MUTED)
                textSize = 13f
                setPadding(dp(8), 0, dp(8), 0)
            })
            addView(TextView(this@HomeActivity).apply {
                text = dateFormat.format(Date(result.timestampMs))
                setTextColor(Theme.TEXT_MUTED)
                textSize = 12f
            })
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_BOTTOM),
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        content.addView(TextView(this).apply {
            text = "CalmSense"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 26f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(4) })

        content.addView(TextView(this).apply {
            text = "Camera-based stress assessment, on-device -- no data leaves your phone"
            setTextColor(Theme.TEXT_MUTED)
            textSize = 13f
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(16) })

        val newAssessmentButton = Button(this).apply {
            text = "New Assessment"
            setAllCaps(false)
            textSize = 16f
            setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            setOnClickListener {
                startActivity(Intent(this@HomeActivity, CaptureActivity::class.java))
            }
        }
        content.addView(newAssessmentButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52),
        ).apply { bottomMargin = dp(20) })

        content.addView(TextView(this).apply {
            text = "History"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(8) })

        emptyStateLabel = TextView(this).apply {
            text = "No assessments yet -- tap \"New Assessment\" to start."
            setTextColor(Theme.TEXT_MUTED)
            textSize = 13f
        }
        content.addView(emptyStateLabel)

        historyContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(historyContainer) }
        content.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
        ))

        root.addView(content, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(dp(16) + bars.left, dp(16) + bars.top, dp(16) + bars.right, dp(16) + bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
