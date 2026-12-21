package com.spop.poverlay.workout

import android.content.Context
import java.io.File
import java.util.UUID

data class WorkoutEntity(
    val id: String = UUID.randomUUID().toString(),
    val startTimeMs: Long,
    val endTimeMs: Long,
    val totalDurationSec: Long,
    val movingDurationSec: Long,
    val totalWorkJoules: Long,
    val totalDistanceMeters: Float,
    val avgPowerWatts: Int,
    val maxPowerWatts: Int,
    val avgCadenceRpm: Int,
    val maxCadenceRpm: Int,
    val avgHeartRateBpm: Int,
    val maxHeartRateBpm: Int,
    val fitFilePath: String,
    var stravaUploadId: String? = null,
    var stravaStatus: String? = "UNSYNCED"
)

/**
 * Manages local persistence for recorded workouts, FIT files, and Strava sync status.
 */
class WorkoutRepository(private val baseDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "workouts"))

    private val indexFile = File(baseDir, "workouts_index.tsv")
    private val fitEncoder = FitFileEncoder()

    init {
        if (!baseDir.exists()) {
            baseDir.mkdirs()
        }
    }

    @Synchronized
    fun saveWorkout(summary: WorkoutSummary, samples: List<WorkoutRecordSample>): WorkoutEntity {
        val id = UUID.randomUUID().toString()
        val fitFile = File(baseDir, "workout_$id.fit")

        // Encode and write FIT binary file
        val fitBytes = fitEncoder.encodeWorkout(summary, samples)
        fitFile.writeBytes(fitBytes)

        val entity = WorkoutEntity(
            id = id,
            startTimeMs = summary.startTimeMs,
            endTimeMs = summary.endTimeMs,
            totalDurationSec = summary.totalDurationSec,
            movingDurationSec = summary.movingDurationSec,
            totalWorkJoules = summary.totalWorkJoules,
            totalDistanceMeters = summary.totalDistanceMeters,
            avgPowerWatts = summary.avgPowerWatts,
            maxPowerWatts = summary.maxPowerWatts,
            avgCadenceRpm = summary.avgCadenceRpm,
            maxCadenceRpm = summary.maxCadenceRpm,
            avgHeartRateBpm = summary.avgHeartRateBpm,
            maxHeartRateBpm = summary.maxHeartRateBpm,
            fitFilePath = fitFile.absolutePath,
            stravaUploadId = null,
            stravaStatus = "UNSYNCED"
        )

        val currentList = getAllWorkouts().toMutableList()
        currentList.add(0, entity) // Newest first
        saveIndex(currentList)

        return entity
    }

    @Synchronized
    fun getAllWorkouts(): List<WorkoutEntity> {
        if (!indexFile.exists()) return emptyList()

        val workouts = mutableListOf<WorkoutEntity>()
        runCatching {
            indexFile.readLines().forEach { line ->
                val parts = line.split("\t")
                if (parts.size >= 16) {
                    workouts.add(
                        WorkoutEntity(
                            id = parts[0],
                            startTimeMs = parts[1].toLong(),
                            endTimeMs = parts[2].toLong(),
                            totalDurationSec = parts[3].toLong(),
                            movingDurationSec = parts[4].toLong(),
                            totalWorkJoules = parts[5].toLong(),
                            totalDistanceMeters = parts[6].toFloat(),
                            avgPowerWatts = parts[7].toInt(),
                            maxPowerWatts = parts[8].toInt(),
                            avgCadenceRpm = parts[9].toInt(),
                            maxCadenceRpm = parts[10].toInt(),
                            avgHeartRateBpm = parts[11].toInt(),
                            maxHeartRateBpm = parts[12].toInt(),
                            fitFilePath = parts[13],
                            stravaUploadId = if (parts[14] == "null" || parts[14].isEmpty()) null else parts[14],
                            stravaStatus = if (parts[15].isEmpty()) "UNSYNCED" else parts[15]
                        )
                    )
                }
            }
        }
        return workouts
    }

    @Synchronized
    fun updateStravaStatus(workoutId: String, uploadId: String?, status: String) {
        val workouts = getAllWorkouts().toMutableList()
        val index = workouts.indexOfFirst { it.id == workoutId }
        if (index != -1) {
            val old = workouts[index]
            workouts[index] = old.copy(stravaUploadId = uploadId, stravaStatus = status)
            saveIndex(workouts)
        }
    }

    private fun saveIndex(workouts: List<WorkoutEntity>) {
        val sb = java.lang.StringBuilder()
        for (w in workouts) {
            sb.append("${w.id}\t")
                .append("${w.startTimeMs}\t")
                .append("${w.endTimeMs}\t")
                .append("${w.totalDurationSec}\t")
                .append("${w.movingDurationSec}\t")
                .append("${w.totalWorkJoules}\t")
                .append("${w.totalDistanceMeters}\t")
                .append("${w.avgPowerWatts}\t")
                .append("${w.maxPowerWatts}\t")
                .append("${w.avgCadenceRpm}\t")
                .append("${w.maxCadenceRpm}\t")
                .append("${w.avgHeartRateBpm}\t")
                .append("${w.maxHeartRateBpm}\t")
                .append("${w.fitFilePath}\t")
                .append("${w.stravaUploadId ?: "null"}\t")
                .append("${w.stravaStatus}\n")
        }
        indexFile.writeText(sb.toString())
    }
}
