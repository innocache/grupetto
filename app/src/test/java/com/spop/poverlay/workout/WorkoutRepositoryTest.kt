package com.spop.poverlay.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkoutRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testSaveAndRetrieveWorkout() {
        val testDir = tempFolder.newFolder("workouts_test")
        val repository = WorkoutRepository(testDir)

        assertEquals(0, repository.getAllWorkouts().size)

        val startTime = System.currentTimeMillis()
        val summary = WorkoutSummary(
            startTimeMs = startTime,
            endTimeMs = startTime + 60000L,
            totalDurationSec = 60L,
            movingDurationSec = 60L,
            totalWorkJoules = 12000L,
            totalDistanceMeters = 500f,
            avgPowerWatts = 200,
            maxPowerWatts = 250,
            avgCadenceRpm = 90,
            maxCadenceRpm = 100,
            avgHeartRateBpm = 140,
            maxHeartRateBpm = 155
        )

        val sample = WorkoutRecordSample(
            timestampMs = startTime,
            powerWatts = 200,
            cadenceRpm = 90,
            speedKmh = 30f,
            heartRateBpm = 140
        )

        val savedEntity = repository.saveWorkout(summary, listOf(sample))
        assertNotNull(savedEntity.id)
        assertEquals("UNSYNCED", savedEntity.stravaStatus)
        assertTrue(File(savedEntity.fitFilePath).exists())

        val retrievedWorkouts = repository.getAllWorkouts()
        assertEquals(1, retrievedWorkouts.size)
        assertEquals(savedEntity.id, retrievedWorkouts[0].id)
        assertEquals(200, retrievedWorkouts[0].avgPowerWatts)

        // Update Strava Status
        repository.updateStravaStatus(savedEntity.id, "12345678", "SYNCED")
        val updatedWorkouts = repository.getAllWorkouts()
        assertEquals("12345678", updatedWorkouts[0].stravaUploadId)
        assertEquals("SYNCED", updatedWorkouts[0].stravaStatus)
    }
}
