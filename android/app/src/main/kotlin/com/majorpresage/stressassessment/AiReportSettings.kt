package com.majorpresage.stressassessment

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only settings for the opt-in "AI Summary Reports" feature (off by default -- see
 * SettingsActivity's "AI Summary Reports" section for the toggle/key-entry UI, and
 * TrendsActivity for where a report actually gets generated and shown).
 *
 * IMPORTANT privacy note: when enabled, [buildReportPrompt] sends only the numeric
 * aggregates already visible on the Trends screen (stress level, confidence, timestamps)
 * to Google's Gemini API -- never raw video, images, or face landmarks, which this app
 * never persists to begin with (see AssessmentResult.kt). This is the one deliberate
 * exception to the "nothing ever leaves your phone" claim made on Welcome/Onboarding/
 * Settings, and it only applies if the user explicitly enables it here; every other screen
 * still behaves exactly as advertised.
 *
 * The API key itself is stored in plain (unencrypted) SharedPreferences. That's an
 * acceptable tradeoff for a personal key the user pastes in for their own on-device use --
 * it never leaves the device except as a query param on requests the user explicitly
 * triggers -- but it is NOT the right approach if this app were ever shipped with a
 * pre-embedded/shared key. Documented here rather than silently assumed.
 */
object AiReportSettings {
    private const val PREFS_NAME = "ai_report_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_API_KEY = "api_key"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getApiKey(context: Context): String? =
        prefs(context).getString(KEY_API_KEY, null)?.takeIf { it.isNotBlank() }

    fun setApiKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_API_KEY, key.trim()).apply()
    }

    fun clearApiKey(context: Context) {
        prefs(context).edit().remove(KEY_API_KEY).apply()
    }

    /** Builds the exact text sent to Gemini -- numeric aggregates only, matching what's
     * already shown on the Trends screen for the same period/results. Nothing here is
     * derived from raw video, images, or landmarks. */
    fun buildReportPrompt(rangeLabel: String, results: List<AssessmentResult>): String {
        val dayFormat = SimpleDateFormat("EEE MMM d", Locale.getDefault())
        val lines = results.sortedBy { it.timestampMs }.joinToString("\n") { r ->
            val pct = (r.confidence * 100).toInt()
            "${dayFormat.format(Date(r.timestampMs))}: ${r.stressLevel} ($pct% confidence)"
        }
        val counts = results.groupingBy { it.stressLevel }.eachCount()
        val total = results.size.coerceAtLeast(1)
        val breakdown = listOf("RELAXED", "MODERATE", "HIGH").joinToString(", ") { level ->
            "$level ${(counts[level] ?: 0) * 100 / total}%"
        }

        return """
            You are summarizing a user's own stress-assessment history from a private,
            on-device wellness app called CalmSense. The data below is camera-based
            stress-level readings (Relaxed/Moderate/High) taken over the $rangeLabel.

            Readings ($rangeLabel, ${results.size} total):
            $lines

            Level breakdown: $breakdown

            Write a short (3-4 sentence), warm, plain-language summary of any patterns you
            notice. Do not give medical advice, diagnoses, or alarming language -- this is a
            wellness reflection, not a clinical assessment. Speak directly to the user as
            "you".
        """.trimIndent()
    }

    /** Builds the prompt for a one-off, personalized tip shown right after a single
     * reading (RecommendationActivity), as opposed to [buildReportPrompt]'s multi-day
     * trend summary. `recentResults` (most-recent-first, e.g. from
     * AssessmentDao.getRecent()) is optional context only -- an empty list is handled
     * gracefully, not treated as an error. */
    fun buildRecommendationPrompt(level: String, confidencePct: Int, recentResults: List<AssessmentResult>): String {
        val levelName = when (level) {
            "RELAXED" -> "Relaxed"
            "MODERATE" -> "Moderate"
            else -> "High"
        }
        val recentLine = if (recentResults.size > 1) {
            val counts = recentResults.groupingBy { it.stressLevel }.eachCount()
            "Recent readings before this one: " + listOf("RELAXED", "MODERATE", "HIGH").joinToString(", ") { lvl ->
                "$lvl x${counts[lvl] ?: 0}"
            }
        } else {
            "This is one of the user's first readings -- no recent history yet."
        }

        return """
            You are writing a short, warm, one-off wellness tip inside a private, on-device
            stress-assessment app called CalmSense, shown immediately after a single reading.

            This reading: $levelName stress level, $confidencePct% confidence.
            $recentLine

            Write 2-3 short sentences of warm, personal, plain-language encouragement or
            advice tailored to this specific reading and recent pattern (if any). Do not give
            medical advice, diagnoses, or alarming language -- this is a wellness reflection,
            not a clinical assessment. Speak directly to the user as "you". Do not repeat the
            exact stress level name or confidence percentage back to them -- they can already
            see those elsewhere on the screen.
        """.trimIndent()
    }

    /** Builds the prompt for RecommendationActivity's opt-in guided meditation: a short
     * spoken-word script meant to be read aloud verbatim by Android's TextToSpeech engine
     * and shown on-screen as captions. The strict "plain prose only" instructions matter
     * here specifically because the output gets spoken literally -- unlike the other two
     * prompts, any markdown or bracketed stage direction Gemini added would be read aloud
     * as literal words ("asterisk", "pause", etc.), not rendered or silently skipped. */
    fun buildGuidedMeditationPrompt(level: String): String {
        val levelName = when (level) {
            "RELAXED" -> "relaxed"
            "MODERATE" -> "moderately stressed"
            else -> "highly stressed"
        }
        return """
            Write a short guided meditation script, meant to be read aloud by a
            text-to-speech engine and shown as on-screen captions in a private, on-device
            wellness app called CalmSense. It's for someone who just measured as $levelName.

            Requirements:
            - 130-200 words total, roughly 60-90 seconds when spoken aloud at a calm pace.
            - Plain prose sentences only -- no markdown, no asterisks, no headings, no
              bracketed stage directions like "(pause)" or "(breathe)". Every word you write
              will be spoken aloud literally, so only include words meant to be heard.
            - Start with a simple settling-in line, move through 2-3 short guided moments
              (e.g. noticing breath, relaxing the body, a calming thought), and end with a
              gentle closing line.
            - Warm, calm, second-person ("you") tone. No medical advice, diagnoses, or
              alarming language -- this is a wellness reflection, not a clinical exercise.
        """.trimIndent()
    }
}
