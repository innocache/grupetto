package com.spop.poverlay.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkoutRecorderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testWorkoutLifecycleAndSummaryCalculation() {
        val bufferFile = tempFolder.newFile("test_workout_buffer.tmp")
        val recorder = WorkoutRecorder(bufferFile = bufferFile)

        assertEquals(WorkoutState.Idle, recorder.workoutState.value)

        // Start recording
        recorder.startRecording()
        assertEquals(WorkoutState.Recording, recorder.workoutState.value)

        // Simulate 5 seconds of pedaling
        recorder.updateTelemetry(powerWatts = 200, cadenceRpm = 90, speedKmh = 30.0f, heartRateBpm = 140)
        for (i in 0 until 5) {
            recorder.tickOneSecond()
        }

        assertEquals(5L, recorder.elapsedDurationSec.value)
        assertEquals(5L, recorder.movingDurationSec.value)
        assertEquals(1000L, recorder.currentWorkJoules.value)

        // Manual Pause
        recorder.pauseRecording()
        assertEquals(WorkoutState.Paused, recorder.workoutState.value)

        // Simulate 3 seconds paused
        recorder.updateTelemetry(powerWatts = 0, cadenceRpm = 0, speedKmh = 0.0f, heartRateBpm = 135)
        for (i in 0 until 3) {
            recorder.tickOneSecond()
        }

        assertEquals(8L, recorder.elapsedDurationSec.value)
        assertEquals(5L, recorder.movingDurationSec.value) // Moving time paused

        // Manual Resume
        recorder.resumeRecording()
        assertEquals(WorkoutState.Recording, recorder.workoutState.value)

        // Simulate 5 more seconds
        recorder.updateTelemetry(powerWatts = 250, cadenceRpm = 95, speedKmh = 35.0f, heartRateBpm = 150)
        for (i in 0 until 5) {
            recorder.tickOneSecond()
        }

        // Stop Recording
        val result = recorder.stopRecording()
        assertNotNull(result)

        val (summary, samples) = result!!
        assertEquals(WorkoutState.Stopped, recorder.workoutState.value)
        assertEquals(10, samples.size)
        assertEquals(225, summary.avgPowerWatts)
        assertEquals(92, summary.avgCadenceRpm)

        // Buffer file deleted on clean stop
        assertTrue(!bufferFile.exists())
    }

    @Test
    fun testAutoPauseBehavior() {
        val recorder = WorkoutRecorder()
        recorder.autoPauseEnabled = true
        recorder.autoPauseThresholdSec = 3

        recorder.startRecording()
        assertEquals(WorkoutState.Recording, recorder.workoutState.value)

        // Active pedaling for 2 seconds
        recorder.updateTelemetry(powerWatts = 150, cadenceRpm = 80, speedKmh = 25f, heartRateBpm = 130)
        recorder.tickOneSecond()
        recorder.tickOneSecond()

        // Stop pedaling (cadence = 0)
        recorder.updateTelemetry(powerWatts = 0, cadenceRpm = 0, speedKmh = 0f, heartRateBpm = 125)

        // Tick 1 & 2: Still recording (within threshold)
        recorder.tickOneSecond()
        recorder.tickOneSecond()
        assertEquals(WorkoutState.Recording, recorder.workoutState.value)

        // Tick 3: Threshold reached -> Auto-Pause!
        recorder.tickOneSecond()
        assertEquals(WorkoutState.Paused, recorder.workoutState.value)

        // Start pedaling again -> Auto-Resume!
        recorder.updateTelemetry(powerWatts = 180, cadenceRpm = 85, speedKmh = 28f, heartRateBpm = 135)
        recorder.tickOneSecond()
        assertEquals(WorkoutState.Recording, recorder.workoutState.value)
    }

    @Test
    fun testStopWhenIdleReturnsNull() {
        val recorder = WorkoutRecorder()
        assertNull(recorder.stopRecording())
    }
}
