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
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings screen, reached from Home's settings icon. Implements the design from
 * claude.ai/design project "CalmSense onboarding flow"
 * (d8b44a88-22f6-47f7-a853-049171ec5d16, file "CalmSense Settings.dc.html"), imported and
 * read via the DesignSync MCP tool, not guessed. Ported by hand -- support.js in that
 * project is dc-runtime preview infrastructure only, not part of the actual screen.
 *
 * Unlike the design's mock toasts, the actions here are real: "Clear assessment history"
 * deletes every row from Room via AssessmentDao.clearAll(), and "How CalmSense works"
 * genuinely relaunches OnboardingActivity. "Recalibrate baseline" has no persisted state to
 * clear -- CalibrationSession is entirely in-memory and already redone fresh at the start
 * of every capture session (see CalibrationSession.kt) -- so its row is informational
 * rather than wired to a real reset, and says so.
 *
 * The row/icon glyphs here (trash, refresh, info, chevrons) are simplified hand-drawn
 * approximations, not exact SVG transcriptions like the hero icons on Welcome/Onboarding --
 * at 18-24dp in a settings list, recognizability matters more than pixel fidelity.
 *
 * "AI Summary Reports" is the one deliberate, opt-in exception to this app's "nothing ever
 * leaves your phone" claim -- off by default, see AiReportSettings.kt's doc comment for the
 * full privacy framing and exactly what does/doesn't get sent.
 */
class SettingsActivity : ComponentActivity() {
    private lateinit var dialogOverlay: FrameLayout
    private lateinit var toastView: TextView
    private val toastHandler = Handler(Looper.getMainLooper())

    private lateinit var apiKeyDialogOverlay: FrameLayout
    private lateinit var apiKeyInput: EditText
    private lateinit var apiKeyClearButton: TextView
    private lateinit var apiKeySubtitleView: TextView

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

        val glow = LowKeyGlowView(this)
        root.addView(glow, FrameLayout.LayoutParams(dp(300), dp(260), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
            topMargin = dp(20)
        })

        val content = FrameLayout(this)

        // --- Header: back button + title ---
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
        backButton.addView(GlyphIconView(this, Color.WHITE, 2f, ::backChevronGlyph), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        header.addView(backButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(TextView(this).apply {
            text = "Settings"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(2) })
        content.addView(header, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(24); leftMargin = dp(12) })

        // --- Scrollable body ---
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(40))
        }

        body.addView(sectionLabel("Your Data"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(10); leftMargin = dp(6) })
        body.addView(
            card(listOf(
                row(Theme.CORAL, ::trashGlyph, "Clear assessment history", "Removes all saved readings from this device", showDivider = true) {
                    showConfirmDialog()
                },
                row(Theme.TEAL, ::refreshGlyph, "Recalibrate baseline", "Redo the resting-state calibration used for your next reading") {
                    showToast("Calibration already runs fresh at the start of every reading")
                },
            )),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        body.addView(sectionLabel("Privacy"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(22); bottomMargin = dp(10); leftMargin = dp(6) })
        body.addView(privacyCard(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        body.addView(sectionLabel("AI Summary Reports"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(22); bottomMargin = dp(10); leftMargin = dp(6) })
        body.addView(
            card(listOf(aiToggleRow(), apiKeyRow())),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        body.addView(sectionLabel("About"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(22); bottomMargin = dp(10); leftMargin = dp(6) })
        body.addView(
            card(listOf(
                row(Theme.VIOLET, ::infoGlyph, "How CalmSense works", "Replay the intro walkthrough", showDivider = true) {
                    // Deliberately doesn't finish() this screen -- back from the replayed
                    // Onboarding -> new Home lands one step above Settings in the stack,
                    // a minor back-stack quirk not worth extra complexity to avoid here.
                    startActivity(Intent(this, OnboardingActivity::class.java))
                },
                row(null, null, "App version", trailingText = "1.0.0", tappable = false),
            )),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val scroll = ScrollView(this).apply {
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ).apply { topMargin = dp(80); leftMargin = dp(20); rightMargin = dp(20) })

        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        buildConfirmDialog(root)
        buildApiKeyDialog(root)

        toastView = TextView(this).apply {
            visibility = View.GONE
            setTextColor(0xFFE8EDF5.toInt())
            textSize = 13.5f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(20), dp(11), dp(20), dp(11))
            background = GradientDrawable().apply {
                setColor(0xF0141A26.toInt())
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 31))
                cornerRadius = dp(99).toFloat()
            }
            elevation = dp(10).toFloat()
        }
        root.addView(toastView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply { bottomMargin = dp(34) })

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    // ---- section building blocks ----

    private fun sectionLabel(label: String): TextView = TextView(this).apply {
        text = label.uppercase()
        setTextColor(Theme.colorWithAlpha(Color.WHITE, 97))
        textSize = 11.5f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        letterSpacing = 0.1f
    }

    private fun card(children: List<View>): LinearLayout {
        val cardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 17))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 23))
                cornerRadius = dp(22).toFloat()
            }
        }
        children.forEach { cardView.addView(it) }
        return cardView
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun row(
        tint: Int?,
        glyph: ((Path, Float) -> Unit)?,
        label: String,
        subtitle: String? = null,
        trailingText: String? = null,
        tappable: Boolean = true,
        showDivider: Boolean = false,
        onClick: (() -> Unit)? = null,
    ): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val rowView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            if (tappable) {
                isClickable = true
                setOnClickListener { onClick?.invoke() }
                setOnTouchListener { view, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> view.animate().alpha(0.6f).setDuration(80).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().alpha(1f).setDuration(140).start()
                    }
                    false
                }
            }
        }

        if (tint != null && glyph != null) {
            val circle = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Theme.colorWithAlpha(tint, 20))
                    setStroke(dp(1), Theme.colorWithAlpha(tint, 71))
                }
            }
            circle.addView(GlyphIconView(this, tint, 1.6f, glyph), FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
            rowView.addView(circle, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        }

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = label
            setTextColor(0xFFEEF2F8.toInt())
            textSize = 16f
        })
        if (subtitle != null) {
            textCol.addView(TextView(this).apply {
                text = subtitle
                setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
                textSize = 13f
                setLineSpacing(dp(1).toFloat(), 1f)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        }
        rowView.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        if (trailingText != null) {
            rowView.addView(TextView(this).apply {
                text = trailingText
                setTextColor(Theme.colorWithAlpha(Color.WHITE, 140))
                textSize = 15f
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        if (tappable) {
            rowView.addView(
                GlyphIconView(this, Theme.colorWithAlpha(Color.WHITE, 71), 2f, ::chevronRightGlyph),
                LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(8) },
            )
        }

        container.addView(rowView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (showDivider) {
            container.addView(
                View(this).apply { setBackgroundColor(Theme.colorWithAlpha(Color.WHITE, 18)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { marginStart = dp(16); marginEnd = dp(16) },
            )
        }
        return container
    }

    private fun privacyCard(): LinearLayout {
        val rowLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }
        val circle = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(Theme.MINT, 20))
                setStroke(dp(1), Theme.colorWithAlpha(Theme.MINT, 77))
            }
        }
        circle.addView(GlyphIconView(this, Theme.MINT, 1.6f, ::shieldCheckGlyph), FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
        rowLayout.addView(circle, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = "Everything stays on this device"
            setTextColor(0xFFEEF2F8.toInt())
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        col.addView(TextView(this).apply {
            text = "No video or images are ever uploaded. All processing happens on your phone — no cloud, no account. (If you turn on AI Summaries below, your stress-level trends — never video or images — are sent to Google Gemini only when you tap \"Generate.\")"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 140))
            textSize = 13.5f
            setLineSpacing(dp(2).toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        rowLayout.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        return card(listOf(rowLayout))
    }

    // ---- AI Summary Reports (opt-in) ----

    @SuppressLint("ClickableViewAccessibility")
    private fun aiToggleRow(): LinearLayout {
        val rowLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = "Enable AI Summaries"
            setTextColor(0xFFEEF2F8.toInt())
            textSize = 16f
        })
        textCol.addView(TextView(this).apply {
            text = "Sends stress-level trends (never video or images) to Google Gemini to generate a plain-language summary. Off by default."
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
            textSize = 13f
            setLineSpacing(dp(1).toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        rowLayout.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })

        val toggle = Switch(this).apply {
            isChecked = AiReportSettings.isEnabled(this@SettingsActivity)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
                intArrayOf(Theme.MINT, Theme.colorWithAlpha(Color.WHITE, 199)),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
                intArrayOf(Theme.colorWithAlpha(Theme.MINT, 133), Theme.colorWithAlpha(Color.WHITE, 46)),
            )
            setOnCheckedChangeListener { _, checked -> AiReportSettings.setEnabled(this@SettingsActivity, checked) }
        }
        rowLayout.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return rowLayout
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun apiKeyRow(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rowView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            isClickable = true
            setOnClickListener { showApiKeyDialog() }
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> view.animate().alpha(0.6f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().alpha(1f).setDuration(140).start()
                }
                false
            }
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = "Gemini API key"
            setTextColor(0xFFEEF2F8.toInt())
            textSize = 16f
        })
        apiKeySubtitleView = TextView(this).apply {
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 128))
            textSize = 13f
        }
        textCol.addView(apiKeySubtitleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        rowView.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        rowView.addView(
            GlyphIconView(this, Theme.colorWithAlpha(Color.WHITE, 71), 2f, ::chevronRightGlyph),
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(8) },
        )
        container.addView(rowView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        updateApiKeySubtitle()
        return container
    }

    private fun updateApiKeySubtitle() {
        apiKeySubtitleView.text = if (AiReportSettings.getApiKey(this) != null) "Saved — tap to update" else "Not set — tap to add"
    }

    private fun buildApiKeyDialog(root: FrameLayout) {
        apiKeyDialogOverlay = FrameLayout(this).apply { visibility = View.GONE }
        val backdrop = View(this).apply {
            setBackgroundColor(Theme.colorWithAlpha(Color.BLACK, 168))
            isClickable = true
            setOnClickListener { hideApiKeyDialog() }
        }
        apiKeyDialogOverlay.addView(backdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val dialogCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(20))
            background = GradientDrawable().apply {
                setColor(0xFF161C29.toInt())
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 31))
                cornerRadius = dp(26).toFloat()
            }
        }
        dialogCard.addView(TextView(this).apply {
            text = "Gemini API key"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        dialogCard.addView(TextView(this).apply {
            text = "Stored on this device only. Only sent to Google's Gemini API when you tap \"Generate AI Summary\" on Trends — never anywhere else."
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 153))
            textSize = 13.5f
            setLineSpacing(dp(2).toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })

        apiKeyInput = EditText(this).apply {
            hint = "Paste your API key"
            setHintTextColor(Theme.colorWithAlpha(Color.WHITE, 71))
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 14f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Color.WHITE, 10))
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 31))
                cornerRadius = dp(14).toFloat()
            }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
        }
        dialogCard.addView(apiKeyInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(18) })

        val saveButton = Button(this).apply {
            text = "Save"
            setAllCaps(false)
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF0C1018.toInt())
            backgroundTintList = ColorStateList.valueOf(0xFFF6F8FB.toInt())
            setOnClickListener {
                val value = apiKeyInput.text.toString().trim()
                if (value.isNotEmpty()) {
                    AiReportSettings.setApiKey(this@SettingsActivity, value)
                    updateApiKeySubtitle()
                    hideApiKeyDialog()
                    showToast("API key saved")
                }
            }
        }
        dialogCard.addView(saveButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))

        apiKeyClearButton = TextView(this).apply {
            text = "Clear saved key"
            setTextColor(Theme.CORAL)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(4))
            setOnClickListener {
                AiReportSettings.clearApiKey(this@SettingsActivity)
                updateApiKeySubtitle()
                hideApiKeyDialog()
                showToast("API key cleared")
            }
        }
        dialogCard.addView(apiKeyClearButton)

        dialogCard.addView(TextView(this).apply {
            text = "Cancel"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 153))
            textSize = 14.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener { hideApiKeyDialog() }
        })

        apiKeyDialogOverlay.addView(dialogCard, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
        ).apply { leftMargin = dp(20); rightMargin = dp(20); bottomMargin = dp(20) })

        root.addView(apiKeyDialogOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showApiKeyDialog() {
        apiKeyInput.setText("")
        apiKeyClearButton.visibility = if (AiReportSettings.getApiKey(this) != null) View.VISIBLE else View.GONE
        apiKeyDialogOverlay.visibility = View.VISIBLE
        apiKeyDialogOverlay.alpha = 0f
        apiKeyDialogOverlay.animate().alpha(1f).setDuration(200).start()
    }

    private fun hideApiKeyDialog() {
        apiKeyDialogOverlay.animate().alpha(0f).setDuration(150).withEndAction { apiKeyDialogOverlay.visibility = View.GONE }.start()
    }

    // ---- confirm dialog ----

    private fun buildConfirmDialog(root: FrameLayout) {
        dialogOverlay = FrameLayout(this).apply { visibility = View.GONE }
        val backdrop = View(this).apply {
            setBackgroundColor(Theme.colorWithAlpha(Color.BLACK, 168))
            isClickable = true
            setOnClickListener { hideConfirmDialog() }
        }
        dialogOverlay.addView(backdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val dialogCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(26), dp(22), dp(20))
            background = GradientDrawable().apply {
                setColor(0xFF161C29.toInt())
                setStroke(dp(1), Theme.colorWithAlpha(Color.WHITE, 31))
                cornerRadius = dp(26).toFloat()
            }
        }
        val iconCircle = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Theme.colorWithAlpha(Theme.CORAL, 36))
                setStroke(dp(1), Theme.colorWithAlpha(Theme.CORAL, 77))
            }
        }
        iconCircle.addView(GlyphIconView(this, Theme.CORAL, 1.6f, ::trashGlyph), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        dialogCard.addView(iconCircle, LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(16) })

        dialogCard.addView(TextView(this).apply {
            text = "Clear assessment history?"
            setTextColor(Theme.TEXT_PRIMARY)
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        dialogCard.addView(TextView(this).apply {
            text = "This permanently removes all saved readings from this device. This can't be undone."
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 153))
            textSize = 14.5f
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(22) })

        val clearButton = Button(this).apply {
            text = "Clear history"
            setAllCaps(false)
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF2A0D0A.toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFFF8A80.toInt(), 0xFFF2685C.toInt()),
            ).apply { cornerRadius = dp(99).toFloat() }
            setOnClickListener { confirmClearHistory() }
        }
        dialogCard.addView(clearButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        val cancelButton = TextView(this).apply {
            text = "Cancel"
            setTextColor(Theme.colorWithAlpha(Color.WHITE, 153))
            textSize = 15.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(4))
            setOnClickListener { hideConfirmDialog() }
        }
        dialogCard.addView(cancelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialogOverlay.addView(dialogCard, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM,
        ).apply { leftMargin = dp(20); rightMargin = dp(20); bottomMargin = dp(20) })

        root.addView(dialogOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showConfirmDialog() {
        dialogOverlay.visibility = View.VISIBLE
        dialogOverlay.alpha = 0f
        dialogOverlay.animate().alpha(1f).setDuration(200).start()
    }

    private fun hideConfirmDialog() {
        dialogOverlay.animate().alpha(0f).setDuration(150).withEndAction { dialogOverlay.visibility = View.GONE }.start()
    }

    private fun confirmClearHistory() {
        hideConfirmDialog()
        lifecycleScope.launch {
            AppDatabase.get(this@SettingsActivity).assessmentDao().clearAll()
            showToast("Assessment history cleared")
        }
    }

    private fun showToast(message: String) {
        toastView.text = message
        toastView.visibility = View.VISIBLE
        toastView.alpha = 0f
        toastView.animate().alpha(1f).setDuration(180).start()
        toastHandler.removeCallbacksAndMessages(null)
        toastHandler.postDelayed({
            toastView.animate().alpha(0f).setDuration(200).withEndAction { toastView.visibility = View.GONE }.start()
        }, 2200)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}

/** Low-key ambient glow behind the header, matching the design's muted `cs-drift` keyframes
 * (11s, blue-tinted, barely-there compared to Welcome/Onboarding's hero glows). */
// LowKeyGlowView moved to Theme.kt -- was an exact duplicate of TrendsActivity's copy,
// which Kotlin rejects once both files exist in the same package (see Theme.kt's doc
// comment on the class for why).

/** Generic stroked-glyph icon view: `build` draws into a 24x24 coordinate space scaled to
 * the view's actual size, so the same class serves every small icon in this screen instead
 * of one bespoke View subclass per glyph. */
private class GlyphIconView(
    context: Context,
    tint: Int,
    private val strokeWidthAt24: Float,
    private val build: (Path, Float) -> Unit,
) : View(context) {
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
        paint.strokeWidth = strokeWidthAt24 * s
        path.reset()
        build(path, s)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }
}

private fun trashGlyph(path: Path, s: Float) {
    path.moveTo(4f * s, 7f * s)
    path.lineTo(20f * s, 7f * s)
    path.moveTo(9f * s, 7f * s)
    path.lineTo(9f * s, 4f * s)
    path.lineTo(15f * s, 4f * s)
    path.lineTo(15f * s, 7f * s)
    path.moveTo(6f * s, 7f * s)
    path.lineTo(7f * s, 20f * s)
    path.lineTo(17f * s, 20f * s)
    path.lineTo(18f * s, 7f * s)
    path.moveTo(10f * s, 10.5f * s)
    path.lineTo(10f * s, 17f * s)
    path.moveTo(14f * s, 10.5f * s)
    path.lineTo(14f * s, 17f * s)
}

/** Two circular-arc arrows, matching the real SVG's `a9 9 0 0 1 ...` arcs (center (12,12),
 * r=9, ~131.8-degree sweeps) rather than an approximated shape. */
private fun refreshGlyph(path: Path, s: Float) {
    val oval = RectF(3f * s, 3f * s, 21f * s, 21f * s)
    path.arcTo(oval, 180f, 131.8f, true)
    path.lineTo(21f * s, 8f * s)
    path.moveTo(21f * s, 3f * s)
    path.lineTo(21f * s, 8f * s)
    path.lineTo(16f * s, 8f * s)
    path.arcTo(oval, 0f, 131.8f, true)
    path.lineTo(3f * s, 16f * s)
    path.moveTo(3f * s, 21f * s)
    path.lineTo(3f * s, 16f * s)
    path.lineTo(8f * s, 16f * s)
}

private fun infoGlyph(path: Path, s: Float) {
    path.addCircle(12f * s, 12f * s, 9f * s, Path.Direction.CW)
    path.moveTo(12f * s, 16f * s)
    path.lineTo(12f * s, 11f * s)
    path.moveTo(12f * s, 7.95f * s) // a near-zero-length round-capped segment renders as a dot,
    path.lineTo(12f * s, 8.05f * s) // same trick the source SVG's "h.01" uses
}

private fun shieldCheckGlyph(path: Path, s: Float) {
    path.moveTo(12f * s, 3f * s)
    path.lineTo(19f * s, 6f * s)
    path.lineTo(19f * s, 11f * s)
    path.cubicTo(19f * s, 15.5f * s, 16f * s, 18.6f * s, 12f * s, 20f * s)
    path.cubicTo(8f * s, 18.6f * s, 5f * s, 15.5f * s, 5f * s, 11f * s)
    path.lineTo(5f * s, 6f * s)
    path.close()
    path.moveTo(9f * s, 12f * s)
    path.lineTo(11f * s, 14f * s)
    path.lineTo(15f * s, 10f * s)
}

private fun backChevronGlyph(path: Path, s: Float) {
    path.moveTo(15f * s, 18f * s)
    path.lineTo(9f * s, 12f * s)
    path.lineTo(15f * s, 6f * s)
}

private fun chevronRightGlyph(path: Path, s: Float) {
    path.moveTo(9f * s, 18f * s)
    path.lineTo(15f * s, 12f * s)
    path.lineTo(9f * s, 6f * s)
}
