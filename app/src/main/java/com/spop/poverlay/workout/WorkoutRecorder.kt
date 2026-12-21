package com.spop.poverlay.workout

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max

enum class WorkoutState {
    Idle,
    Recording,
    Paused,
    Stopped
}

/**
 * Manages workout recording lifecycle, 1 Hz telemetry sampling, auto-pause behavior,
 * and crash-resilient disk buffer persistence.
 */
class WorkoutRecorder(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
    private val bufferFile: File? = null
) {
    private val _workoutState = MutableStateFlow(WorkoutState.Idle)
    val workoutState: StateFlow<WorkoutState> = _workoutState.asStateFlow()

    private val _elapsedDurationSec = MutableStateFlow(0L)
    val elapsedDurationSec: StateFlow<Long> = _elapsedDurationSec.asStateFlow()

    private val _movingDurationSec = MutableStateFlow(0L)
    val movingDurationSec: StateFlow<Long> = _movingDurationSec.asStateFlow()

    private val _currentPower = MutableStateFlow(0)
    val currentPower: StateFlow<Int> = _currentPower.asStateFlow()

    private val _currentCadence = MutableStateFlow(0)
    val currentCadence: StateFlow<Int> = _currentCadence.asStateFlow()

    private val _currentSpeed = MutableStateFlow(0f)
    val currentSpeed: StateFlow<Float> = _currentSpeed.asStateFlow()

    private val _currentHeartRate = MutableStateFlow(0)
    val currentHeartRate: StateFlow<Int> = _currentHeartRate.asStateFlow()

    private val _currentWorkJoules = MutableStateFlow(0L)
    val currentWorkJoules: StateFlow<Long> = _currentWorkJoules.asStateFlow()

    private val _currentDistanceMeters = MutableStateFlow(0f)
    val currentDistanceMeters: StateFlow<Float> = _currentDistanceMeters.asStateFlow()

    var autoPauseEnabled: Boolean = true
    var autoPauseThresholdSec: Int = 3

    private var zeroCadenceDurationSec = 0
    private var isAutoPaused = false
    private var startTimeMs: Long = 0L
    private var timerJob: Job? = null

    private val recordedSamples = mutableListOf<WorkoutRecordSample>()

    fun startRecording() {
        if (_workoutState.value == WorkoutState.Recording || _workoutState.value == WorkoutState.Paused) return

        recordedSamples.clear()
        _elapsedDurationSec.value = 0L
        _movingDurationSec.value = 0L
        _currentWorkJoules.value = 0L
        _currentDistanceMeters.value = 0f
        zeroCadenceDurationSec = 0
        isAutoPaused = false
        startTimeMs = System.currentTimeMillis()

        _workoutState.value = WorkoutState.Recording
        startSamplingJob()
    }

    fun pauseRecording() {
        if (_workoutState.value == WorkoutState.Recording) {
            _workoutState.value = WorkoutState.Paused
            isAutoPaused = false
        }
    }

    fun resumeRecording() {
        if (_workoutState.value == WorkoutState.Paused) {
            _workoutState.value = WorkoutState.Recording
            isAutoPaused = false
            zeroCadenceDurationSec = 0
        }
    }

    fun stopRecording(): Pair<WorkoutSummary, List<WorkoutRecordSample>>? {
        if (_workoutState.value == WorkoutState.Idle && recordedSamples.isEmpty()) return null

        val endTimeMs = System.currentTimeMillis()
        _workoutState.value = WorkoutState.Stopped
        timerJob?.cancel()
        timerJob = null

        val samplesCopy = recordedSamples.toList()
        val summary = calculateSummary(startTimeMs, endTimeMs, samplesCopy)

        // Clear temporary buffer file on successful stop
        bufferFile?.delete()

        return Pair(summary, samplesCopy)
    }

    /**
     * Updates current telemetry values from sensors. Called at high frequency or on change.
     */
    fun updateTelemetry(
        powerWatts: Int,
        cadenceRpm: Int,
        speedKmh: Float,
        heartRateBpm: Int,
        resistancePercent: Int = 0
    ) {
        _currentPower.value = powerWatts.coerceAtLeast(0)
        _currentCadence.value = cadenceRpm.coerceAtLeast(0)
        _currentSpeed.value = max(0f, speedKmh)
        _currentHeartRate.value = heartRateBpm.coerceAtLeast(0)
    }

    private fun startSamplingJob() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && _workoutState.value != WorkoutState.Stopped) {
                delay(1000L)
                tickOneSecond()
            }
        }
    }

    internal fun tickOneSecond() {
        if (_workoutState.value == WorkoutState.Stopped || _workoutState.value == WorkoutState.Idle) return

        _elapsedDurationSec.value += 1L

        val cadence = _currentCadence.value
        val power = _currentPower.value
        val speedKmh = _currentSpeed.value
        val hr = _currentHeartRate.value

        // Auto-pause logic
        if (autoPauseEnabled) {
            if (cadence == 0) {
                zeroCadenceDurationSec++
                if (zeroCadenceDurationSec >= autoPauseThresholdSec && _workoutState.value == WorkoutState.Recording) {
                    _workoutState.value = WorkoutState.Paused
                    isAutoPaused = true
                }
            } else {
                zeroCadenceDurationSec = 0
                if (isAutoPaused && _workoutState.value == WorkoutState.Paused) {
                    _workoutState.value = WorkoutState.Recording
                    isAutoPaused = false
                }
            }
        }

        if (_workoutState.value == WorkoutState.Recording) {
            _movingDurationSec.value += 1L

            // Work (Joules) = Power (Watts) * 1 second
            _currentWorkJoules.value += power.toLong()

            // Distance (m) = Speed (m/s) * 1 second
            val speedMps = speedKmh / 3.6f
            _currentDistanceMeters.value += speedMps

            val sample = WorkoutRecordSample(
                timestampMs = System.currentTimeMillis(),
                powerWatts = power,
                cadenceRpm = cadence,
                speedKmh = speedKmh,
                heartRateBpm = hr,
                cumulativeDistanceMeters = _currentDistanceMeters.value
            )
            recordedSamples.add(sample)

            // Periodically buffer to disk every 5 samples
            if (recordedSamples.size % 5 == 0) {
                flushBufferToDisk()
            }
        }
    }

    private fun flushBufferToDisk() {
        bufferFile?.let { file ->
            runCatching {
                file.bufferedWriter().use { writer ->
                    for (sample in recordedSamples) {
                        writer.write("${sample.timestampMs},${sample.powerWatts},${sample.cadenceRpm},${sample.speedKmh},${sample.heartRateBpm},${sample.cumulativeDistanceMeters}\n")
                    }
                }
            }
        }
    }

    private fun calculateSummary(
        startMs: Long,
        endMs: Long,
        samples: List<WorkoutRecordSample>
    ): WorkoutSummary {
        val totalSec = (endMs - startMs) / 1000L
        val movingSec = _movingDurationSec.value
        val totalWork = _currentWorkJoules.value
        val totalDist = _currentDistanceMeters.value

        val avgPower = if (samples.isNotEmpty()) samples.map { it.powerWatts }.average().toInt() else 0
        val maxPower = if (samples.isNotEmpty()) samples.maxOf { it.powerWatts } else 0

        val avgCadence = if (samples.isNotEmpty()) samples.map { it.cadenceRpm }.average().toInt() else 0
        val maxCadence = if (samples.isNotEmpty()) samples.maxOf { it.cadenceRpm } else 0

        val validHrSamples = samples.filter { it.heartRateBpm > 0 }
        val avgHr = if (validHrSamples.isNotEmpty()) validHrSamples.map { it.heartRateBpm }.average().toInt() else 0
        val maxHr = if (validHrSamples.isNotEmpty()) validHrSamples.maxOf { it.heartRateBpm } else 0

        return WorkoutSummary(
            startTimeMs = startMs,
            endTimeMs = endMs,
            totalDurationSec = max(1L, totalSec),
            movingDurationSec = movingSec,
            totalWorkJoules = totalWork,
            totalDistanceMeters = totalDist,
            avgPowerWatts = avgPower,
            maxPowerWatts = maxPower,
            avgCadenceRpm = avgCadence,
            maxCadenceRpm = maxCadence,
            avgHeartRateBpm = avgHr,
            maxHeartRateBpm = maxHr
        )
    }
}
