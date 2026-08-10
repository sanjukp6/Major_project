package com.majorpresage.stressassessment

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AssessmentDao {
    @Insert
    suspend fun insert(result: AssessmentResult)

    @Query("SELECT * FROM assessment_results ORDER BY timestampMs DESC")
    suspend fun getAll(): List<AssessmentResult>

    @Query("SELECT * FROM assessment_results ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<AssessmentResult>

    @Query("DELETE FROM assessment_results")
    suspend fun clearAll()
}
