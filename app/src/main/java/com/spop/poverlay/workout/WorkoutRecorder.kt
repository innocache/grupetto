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
import timber.log.Timber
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
 * thread-safe sample buffer management, and crash-resilient disk persistence with auto-recovery.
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

    init {
        restoreFromDiskBuffer()
    }

    @Synchronized
    fun startRecording() {
        if (_workoutState.value == WorkoutState.Recording || _workoutState.value == WorkoutState.Paused) return

        Timber.i("WorkoutRecorder: Starting new recording session")
        recordedSamples.clear()
        _elapsedDurationSec.value = 0L
        _movingDurationSec.value = 0L
        _currentWorkJoules.value = 0L
        _currentDistanceMeters.value = 0f
        zeroCadenceDurationSec = 0
        isAutoPaused = false
        startTimeMs = System.currentTimeMillis()

        setWorkoutState(WorkoutState.Recording, "User started recording")
        startSamplingJob()
    }

    @Synchronized
    fun pauseRecording() {
        if (_workoutState.value == WorkoutState.Recording) {
            isAutoPaused = false
            setWorkoutState(WorkoutState.Paused, "User paused recording")
        }
    }

    @Synchronized
    fun resumeRecording() {
        if (_workoutState.value == WorkoutState.Paused) {
            isAutoPaused = false
            zeroCadenceDurationSec = 0
            setWorkoutState(WorkoutState.Recording, "User resumed recording")
            startSamplingJob()
        }
    }

    @Synchronized
    fun stopRecording(): Pair<WorkoutSummary, List<WorkoutRecordSample>>? {
        val samplesCopy = synchronized(recordedSamples) { recordedSamples.toList() }
        if (_workoutState.value == WorkoutState.Idle && samplesCopy.isEmpty()) return null

        val endTimeMs = System.currentTimeMillis()
        setWorkoutState(WorkoutState.Stopped, "User stopped recording")
        timerJob?.cancel()
        timerJob = null

        val summary = calculateSummary(if (startTimeMs > 0) startTimeMs else endTimeMs - (samplesCopy.size * 1000L), endTimeMs, samplesCopy)

        // Clear temporary buffer file on successful stop
        runCatching { bufferFile?.delete() }

        Timber.i("WorkoutRecorder: Recording stopped. Saved %d samples, duration=%ds, work=%d kJ",
            samplesCopy.size, summary.movingDurationSec, summary.totalWorkJoules / 1000)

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

    private fun setWorkoutState(newState: WorkoutState, reason: String) {
        val oldState = _workoutState.value
        if (oldState == newState) return
        _workoutState.value = newState
        Timber.i("WorkoutRecorder state transition: %s -> %s (reason: %s, cadence=%d, power=%d)",
            oldState, newState, reason, _currentCadence.value, _currentPower.value)
    }

    private fun startSamplingJob() {
        timerJob?.cancel()
        timerJob = scope.launch {
            Timber.i("WorkoutRecorder: Sampling job started")
            while (isActive && _workoutState.value != WorkoutState.Stopped) {
                delay(1000L)
                runCatching {
                    tickOneSecond()
                }.onFailure { e ->
                    Timber.e(e, "WorkoutRecorder: Error during 1Hz sampling tick")
                }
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
                    isAutoPaused = true
                    setWorkoutState(WorkoutState.Paused, "Auto-paused due to 0 RPM cadence for ${autoPauseThresholdSec}s")
                }
            } else {
                zeroCadenceDurationSec = 0
                if (isAutoPaused && _workoutState.value == WorkoutState.Paused) {
                    isAutoPaused = false
                    setWorkoutState(WorkoutState.Recording, "Auto-resumed as cadence detected ($cadence RPM)")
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

            synchronized(recordedSamples) {
                recordedSamples.add(sample)
            }

            // Periodically buffer to disk every 5 samples
            if (recordedSamples.size % 5 == 0) {
                flushBufferToDisk()
            }
        }
    }

    private fun flushBufferToDisk() {
        bufferFile?.let { file ->
            runCatching {
                val samplesCopy = synchronized(recordedSamples) { recordedSamples.toList() }
                file.bufferedWriter().use { writer ->
                    for (sample in samplesCopy) {
                        writer.write("${sample.timestampMs},${sample.powerWatts},${sample.cadenceRpm},${sample.speedKmh},${sample.heartRateBpm},${sample.cumulativeDistanceMeters}\n")
                    }
                }
            }.onFailure { e ->
                Timber.e(e, "WorkoutRecorder: Failed to flush buffer file")
            }
        }
    }

    private fun restoreFromDiskBuffer() {
        val file = bufferFile ?: return
        if (!file.exists() || file.length() == 0L) return

        runCatching {
            val restored = mutableListOf<WorkoutRecordSample>()
            file.forEachLine { line ->
                val parts = line.split(",")
                if (parts.size >= 6) {
                    val sample = WorkoutRecordSample(
                        timestampMs = parts[0].toLongOrNull() ?: 0L,
                        powerWatts = parts[1].toIntOrNull() ?: 0,
                        cadenceRpm = parts[2].toIntOrNull() ?: 0,
                        speedKmh = parts[3].toFloatOrNull() ?: 0f,
                        heartRateBpm = parts[4].toIntOrNull() ?: 0,
                        cumulativeDistanceMeters = parts[5].toFloatOrNull() ?: 0f
                    )
                    restored.add(sample)
                }
            }
            if (restored.isNotEmpty()) {
                synchronized(recordedSamples) {
                    recordedSamples.clear()
                    recordedSamples.addAll(restored)
                }
                startTimeMs = restored.first().timestampMs
                _movingDurationSec.value = restored.size.toLong()
                _elapsedDurationSec.value = (restored.last().timestampMs - startTimeMs) / 1000L
                _currentWorkJoules.value = restored.sumOf { it.powerWatts.toLong() }
                _currentDistanceMeters.value = restored.last().cumulativeDistanceMeters
                setWorkoutState(WorkoutState.Paused, "Recovered ${restored.size} samples from crash buffer file")
                Timber.i("WorkoutRecorder: Recovered %d samples from buffer file after process restart", restored.size)
            }
        }.onFailure { e ->
            Timber.e(e, "WorkoutRecorder: Error recovering buffer file")
        }
    }

    private fun calculateSummary(
        startMs: Long,
        endMs: Long,
        samples: List<WorkoutRecordSample>
    ): WorkoutSummary {
        val totalSec = max(1L, (endMs - startMs) / 1000L)
        val movingSec = _movingDurationSec.value
        val totalWork = _currentWorkJoules.value
        val totalDist = _currentDistanceMeters.value

        val avgPower = if (samples.isNotEmpty()) samples.map { it.powerWatts }.average().toInt() else 0
        val maxPower = if (samples.isNotEmpty()) samples.maxOf { it.powerWatts } else 0

        val avgCadence = if (samples.isNotEmpty()) samples.map { it.cadenceRpm }.average().toInt() else 0
        val maxCadence = if (samples.isNotEmpty()) samples.maxOf { it.cadenceRpm } else 0

        val avgHeartRate = if (samples.isNotEmpty()) samples.map { it.heartRateBpm }.filter { it > 0 }.let { if (it.isNotEmpty()) it.average().toInt() else 0 } else 0
        val maxHeartRate = if (samples.isNotEmpty()) samples.maxOf { it.heartRateBpm } else 0

        return WorkoutSummary(
            startTimeMs = startMs,
            endTimeMs = endMs,
            totalDurationSec = totalSec,
            movingDurationSec = movingSec,
            totalWorkJoules = totalWork,
            totalDistanceMeters = totalDist,
            avgPowerWatts = avgPower,
            maxPowerWatts = maxPower,
            avgCadenceRpm = avgCadence,
            maxCadenceRpm = maxCadence,
            avgHeartRateBpm = avgHeartRate,
            maxHeartRateBpm = maxHeartRate
        )
    }
}
