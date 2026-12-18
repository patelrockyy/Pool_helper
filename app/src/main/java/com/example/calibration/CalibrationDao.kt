package com.example.calibration

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CalibrationDao {
    @Query("SELECT * FROM shot_observations ORDER BY createdAtMs DESC")
    fun observeAllShots(): Flow<List<ShotObservationEntity>>

    @Query("SELECT * FROM shot_observations WHERE isValidatedRecord = 1 ORDER BY createdAtMs ASC")
    suspend fun getValidatedShots(): List<ShotObservationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShot(shot: ShotObservationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShots(shots: List<ShotObservationEntity>)

    @Query("DELETE FROM shot_observations WHERE id = :id")
    suspend fun deleteShotById(id: Long)

    @Query("DELETE FROM shot_observations")
    suspend fun clearAllShots()

    @Query("SELECT * FROM validation_runs ORDER BY timestampMs DESC LIMIT 20")
    fun observeValidationRuns(): Flow<List<ValidationRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertValidationRun(run: ValidationRunEntity): Long

    @Query("DELETE FROM validation_runs")
    suspend fun clearValidationRuns()
}
