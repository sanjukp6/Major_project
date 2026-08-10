package com.majorpresage.stressassessment

import android.graphics.Color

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
