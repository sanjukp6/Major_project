package com.majorpresage.stressassessment

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One saved prediction from a live capture session. Stored locally only (Room/SQLite on
 * the device) -- no backend, no network, consistent with the app's fully on-device design
 * (see PLAN.md's Phase 3 section for why: this is a capstone demo, not a multi-patient
 * clinical system, and a server would contradict the "camera-only, private" pitch the
 * whole project is built around).
 *
 * One row per prediction (StressPipelineController fires roughly every 30s during a live
 * session), not one row per session -- keeps the schema simple and gives a real trend
 * within a session, not just a single end-of-session summary.
 */
@Entity(tableName = "assessment_results")
data class AssessmentResult(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val stressLevel: String,       // StressClassifier.StressLevel.name, e.g. "RELAXED"
    val confidence: Float,         // 0f..1f
    val relaxedProb: Float,
    val moderateProb: Float,
    val highProb: Float,
)
