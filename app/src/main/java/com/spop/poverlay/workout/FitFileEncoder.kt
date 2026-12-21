package com.spop.poverlay.workout

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Data sample collected during a workout at 1 Hz frequency.
 */
data class WorkoutRecordSample(
    val timestampMs: Long,
    val powerWatts: Int,
    val cadenceRpm: Int,
    val speedKmh: Float,
    val heartRateBpm: Int,
    val resistancePercent: Int = 0,
    val cumulativeDistanceMeters: Float = 0f
)

/**
 * Summary metrics of a completed workout.
 */
data class WorkoutSummary(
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
    val maxHeartRateBpm: Int
)

/**
 * Lightweight, zero-dependency Kotlin encoder for generating standard
 * Garmin Flexible and Interoperable Data Transfer (.FIT) binary activity files.
 *
 * Conforms to the FIT Protocol 2.0 specification.
 */
class FitFileEncoder {

    companion object {
        const val FIT_EPOCH_MS = 631065600000L // 1989-12-31 00:00:00 UTC in unix ms

        fun unixMsToFitEpoch(unixMs: Long): Long {
            return (unixMs - FIT_EPOCH_MS) / 1000L
        }

        // FIT CRC-16 lookup table
        private val CRC_TABLE = intArrayOf(
            0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
            0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400
        )

        fun computeCrc(crcInput: Int, byteValue: Byte): Int {
            var crc = crcInput
            val b = byteValue.toInt() and 0xFF
            var tmp = CRC_TABLE[crc and 0x0F]
            crc = (crc shr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[b and 0x0F]

            tmp = CRC_TABLE[crc and 0x0F]
            crc = (crc shr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[(b shr 4) and 0x0F]

            return crc and 0xFFFF
        }
    }

    /**
     * Encodes a workout summary and its 1 Hz samples into a FIT binary byte array.
     */
    fun encodeWorkout(
        summary: WorkoutSummary,
        samples: List<WorkoutRecordSample>
    ): ByteArray {
        val payloadStream = ByteArrayOutputStream()

        // Local Message Definitions
        // Local Msg 0: File ID (Global ID 0)
        writeFileIdDefinition(payloadStream)
        writeFileIdData(payloadStream, summary.startTimeMs)

        // Local Msg 1: Device Info (Global ID 23)
        writeDeviceInfoDefinition(payloadStream)
        writeDeviceInfoData(payloadStream, summary.startTimeMs)

        // Local Msg 2: Record (Global ID 20)
        writeRecordDefinition(payloadStream)
        for (sample in samples) {
            writeRecordData(payloadStream, sample)
        }

        // Local Msg 3: Lap (Global ID 19)
        writeLapDefinition(payloadStream)
        writeLapData(payloadStream, summary)

        // Local Msg 4: Session (Global ID 18)
        writeSessionDefinition(payloadStream)
        writeSessionData(payloadStream, summary)

        // Local Msg 5: Activity (Global ID 34)
        writeActivityDefinition(payloadStream)
        writeActivityData(payloadStream, summary)

        val dataBytes = payloadStream.toByteArray()

        // Build 14-byte Header
        val headerBuffer = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
        headerBuffer.put(14.toByte()) // Header Size
        headerBuffer.put(0x20.toByte()) // Protocol Version 2.0
        headerBuffer.putShort(2130.toShort()) // Profile Version 21.30
        headerBuffer.putInt(dataBytes.size) // Data Size
        headerBuffer.put(".FIT".toByteArray(Charsets.US_ASCII)) // Data Type

        // Calculate Header CRC (bytes 0..11)
        val headerBytes = headerBuffer.array()
        var headerCrc = 0
        for (i in 0 until 12) {
            headerCrc = computeCrc(headerCrc, headerBytes[i])
        }
        headerBuffer.putShort(12, headerCrc.toShort())

        // Calculate Data CRC
        var dataCrc = 0
        for (b in headerBytes) {
            dataCrc = computeCrc(dataCrc, b)
        }
        for (b in dataBytes) {
            dataCrc = computeCrc(dataCrc, b)
        }

        val resultBuffer = ByteBuffer.allocate(14 + dataBytes.size + 2).order(ByteOrder.LITTLE_ENDIAN)
        resultBuffer.put(headerBytes)
        resultBuffer.put(dataBytes)
        resultBuffer.putShort(dataCrc.toShort())

        return resultBuffer.array()
    }

    // --- FIT Definitions & Message Writing Helpers ---

    private fun writeFileIdDefinition(out: ByteArrayOutputStream) {
        // Record Header: Definition, Local Msg 0
        val buf = ByteBuffer.allocate(1 + 5 + 4 * 3).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x40.toByte()) // Definition Header (Local 0)
        buf.put(0.toByte()) // Reserved
        buf.put(0.toByte()) // Little Endian
        buf.putShort(0.toShort()) // Global Msg Num 0 (File ID)
        buf.put(4.toByte()) // 4 fields

        // Fields: Field Num, Size, Base Type
        buf.put(0.toByte()); buf.put(1.toByte()); buf.put(0.toByte()) // type (enum, 1B)
        buf.put(1.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // manufacturer (uint16, 2B)
        buf.put(2.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // product (uint16, 2B)
        buf.put(4.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // time_created (uint32, 4B)

        out.write(buf.array())
    }

    private fun writeFileIdData(out: ByteArrayOutputStream, startTimeMs: Long) {
        val buf = ByteBuffer.allocate(1 + 1 + 2 + 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x00.toByte()) // Data Header (Local 0)
        buf.put(4.toByte()) // File Type: Activity (4)
        buf.putShort(255.toShort()) // Manufacturer: Development (255)
        buf.putShort(1.toShort()) // Product ID: 1
        buf.putInt(unixMsToFitEpoch(startTimeMs).toInt()) // Time Created
        out.write(buf.array())
    }

    private fun writeDeviceInfoDefinition(out: ByteArrayOutputStream) {
        val buf = ByteBuffer.allocate(1 + 5 + 3 * 3).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x41.toByte()) // Definition Header (Local 1)
        buf.put(0.toByte())
        buf.put(0.toByte()) // Little Endian
        buf.putShort(23.toShort()) // Global Msg Num 23 (Device Info)
        buf.put(3.toByte()) // 3 fields

        buf.put(253.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // timestamp (uint32)
        buf.put(0.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // device_index (uint8)
        buf.put(2.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // manufacturer (uint16)

        out.write(buf.array())
    }

    private fun writeDeviceInfoData(out: ByteArrayOutputStream, timestampMs: Long) {
        val buf = ByteBuffer.allocate(1 + 4 + 1 + 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x01.toByte()) // Data Header (Local 1)
        buf.putInt(unixMsToFitEpoch(timestampMs).toInt())
        buf.put(0.toByte()) // Device Index 0
        buf.putShort(255.toShort()) // Development
        out.write(buf.array())
    }

    private fun writeRecordDefinition(out: ByteArrayOutputStream) {
        val buf = ByteBuffer.allocate(1 + 5 + 6 * 3).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x42.toByte()) // Definition Header (Local 2)
        buf.put(0.toByte())
        buf.put(0.toByte()) // Little Endian
        buf.putShort(20.toShort()) // Global Msg Num 20 (Record)
        buf.put(6.toByte()) // 6 fields

        buf.put(253.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // timestamp (uint32)
        buf.put(7.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // power (uint16, W)
        buf.put(4.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // cadence (uint8, RPM)
        buf.put(6.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // speed (uint16, mm/s)
        buf.put(3.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // heart_rate (uint8, BPM)
        buf.put(5.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // distance (uint32, cm)

        out.write(buf.array())
    }

    private fun writeRecordData(out: ByteArrayOutputStream, sample: WorkoutRecordSample) {
        val buf = ByteBuffer.allocate(1 + 4 + 2 + 1 + 2 + 1 + 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x02.toByte()) // Data Header (Local 2)
        buf.putInt(unixMsToFitEpoch(sample.timestampMs).toInt())
        buf.putShort(sample.powerWatts.coerceAtLeast(0).toShort())
        buf.put(sample.cadenceRpm.coerceAtLeast(0).toByte())

        // Speed in mm/s (speedKmh * 1000 / 3.6)
        val speedMms = (sample.speedKmh * 1000f / 3.6f).toInt().coerceAtLeast(0)
        buf.putShort(speedMms.toShort())

        buf.put(sample.heartRateBpm.coerceAtLeast(0).toByte())

        // Distance in cm (distanceMeters * 100)
        val distanceCm = (sample.cumulativeDistanceMeters * 100f).toInt().coerceAtLeast(0)
        buf.putInt(distanceCm)

        out.write(buf.array())
    }

    private fun writeLapDefinition(out: ByteArrayOutputStream) {
        val buf = ByteBuffer.allocate(1 + 5 + 11 * 3).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x43.toByte()) // Definition Header (Local 3)
        buf.put(0.toByte())
        buf.put(0.toByte()) // Little Endian
        buf.putShort(19.toShort()) // Global Msg Num 19 (Lap)
        buf.put(11.toByte()) // 11 fields

        buf.put(253.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // timestamp (uint32)
        buf.put(2.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // start_time (uint32)
        buf.put(7.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_elapsed_time (uint32, ms)
        buf.put(8.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_timer_time (uint32, ms)
        buf.put(9.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_distance (uint32, cm)
        buf.put(11.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_work (uint32, Joules)
        buf.put(19.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // avg_power (uint16, W)
        buf.put(20.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // max_power (uint16, W)
        buf.put(15.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // avg_cadence (uint8, RPM)
        buf.put(16.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // max_cadence (uint8, RPM)
        buf.put(17.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // avg_heart_rate (uint8, BPM)

        out.write(buf.array())
    }

    private fun writeLapData(out: ByteArrayOutputStream, summary: WorkoutSummary) {
        val buf = ByteBuffer.allocate(1 + 4 + 4 + 4 + 4 + 4 + 4 + 2 + 2 + 1 + 1 + 1).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x03.toByte()) // Data Header (Local 3)

        val endEpoch = unixMsToFitEpoch(summary.endTimeMs).toInt()
        val startEpoch = unixMsToFitEpoch(summary.startTimeMs).toInt()

        buf.putInt(endEpoch)
        buf.putInt(startEpoch)
        buf.putInt((summary.totalDurationSec * 1000).toInt())
        buf.putInt((summary.movingDurationSec * 1000).toInt())
        buf.putInt((summary.totalDistanceMeters * 100f).toInt())
        buf.putInt(summary.totalWorkJoules.toInt())

        buf.putShort(summary.avgPowerWatts.toShort())
        buf.putShort(summary.maxPowerWatts.toShort())
        buf.put(summary.avgCadenceRpm.toByte())
        buf.put(summary.maxCadenceRpm.toByte())
        buf.put(summary.avgHeartRateBpm.toByte())

        out.write(buf.array())
    }

    private fun writeSessionDefinition(out: ByteArrayOutputStream) {
        val buf = ByteBuffer.allocate(1 + 5 + 13 * 3).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x44.toByte()) // Definition Header (Local 4)
        buf.put(0.toByte())
        buf.put(0.toByte()) // Little Endian
        buf.putShort(18.toShort()) // Global Msg Num 18 (Session)
        buf.put(13.toByte()) // 13 fields

        buf.put(253.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // timestamp (uint32)
        buf.put(2.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // start_time (uint32)
        buf.put(7.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_elapsed_time (uint32, ms)
        buf.put(8.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_timer_time (uint32, ms)
        buf.put(9.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_distance (uint32, cm)
        buf.put(11.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_work (uint32, Joules)
        buf.put(20.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // avg_power (uint16, W)
        buf.put(21.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // max_power (uint16, W)
        buf.put(16.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // avg_cadence (uint8, RPM)
        buf.put(17.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // max_cadence (uint8, RPM)
        buf.put(18.toByte()); buf.put(1.toByte()); buf.put(2.toByte()) // avg_heart_rate (uint8, BPM)
        buf.put(5.toByte()); buf.put(1.toByte()); buf.put(0.toByte()) // sport (enum: 2 = cycling)
        buf.put(6.toByte()); buf.put(1.toByte()); buf.put(0.toByte()) // sub_sport (enum: 6 = spin/indoor)

        out.write(buf.array())
    }

    private fun writeSessionData(out: ByteArrayOutputStream, summary: WorkoutSummary) {
        val buf = ByteBuffer.allocate(1 + 4 + 4 + 4 + 4 + 4 + 4 + 2 + 2 + 1 + 1 + 1 + 1 + 1).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x04.toByte()) // Data Header (Local 4)

        val endEpoch = unixMsToFitEpoch(summary.endTimeMs).toInt()
        val startEpoch = unixMsToFitEpoch(summary.startTimeMs).toInt()

        buf.putInt(endEpoch)
        buf.putInt(startEpoch)
        buf.putInt((summary.totalDurationSec * 1000).toInt())
        buf.putInt((summary.movingDurationSec * 1000).toInt())
        buf.putInt((summary.totalDistanceMeters * 100f).toInt())
        buf.putInt(summary.totalWorkJoules.toInt())

        buf.putShort(summary.avgPowerWatts.toShort())
        buf.putShort(summary.maxPowerWatts.toShort())
        buf.put(summary.avgCadenceRpm.toByte())
        buf.put(summary.maxCadenceRpm.toByte())
        buf.put(summary.avgHeartRateBpm.toByte())
        buf.put(2.toByte()) // Sport: Cycling (2)
        buf.put(6.toByte()) // SubSport: Spin / Indoor Cycling (6)

        out.write(buf.array())
    }

    private fun writeActivityDefinition(out: ByteArrayOutputStream) {
        val buf = ByteBuffer.allocate(1 + 5 + 4 * 3).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x45.toByte()) // Definition Header (Local 5)
        buf.put(0.toByte())
        buf.put(0.toByte()) // Little Endian
        buf.putShort(34.toShort()) // Global Msg Num 34 (Activity)
        buf.put(4.toByte()) // 4 fields

        buf.put(253.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // timestamp (uint32)
        buf.put(0.toByte()); buf.put(4.toByte()); buf.put(134.toByte()) // total_timer_time (uint32, ms)
        buf.put(1.toByte()); buf.put(2.toByte()); buf.put(132.toByte()) // num_laps (uint16)
        buf.put(2.toByte()); buf.put(1.toByte()); buf.put(0.toByte()) // type (enum: 0 = manual)

        out.write(buf.array())
    }

    private fun writeActivityData(out: ByteArrayOutputStream, summary: WorkoutSummary) {
        val buf = ByteBuffer.allocate(1 + 4 + 4 + 2 + 1).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x05.toByte()) // Data Header (Local 5)
        buf.putInt(unixMsToFitEpoch(summary.endTimeMs).toInt())
        buf.putInt((summary.movingDurationSec * 1000).toInt())
        buf.putShort(1.toShort()) // 1 Lap
        buf.put(0.toByte()) // Type: Manual (0)

        out.write(buf.array())
    }
}
