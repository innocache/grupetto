package com.spop.poverlay.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FitFileEncoderTest {

    @Test
    fun testFitFileHeaderAndCrcValidation() {
        val startTime = 1700000000000L // Example unix timestamp
        val endTime = startTime + 300000L // 5 minutes later

        val summary = WorkoutSummary(
            startTimeMs = startTime,
            endTimeMs = endTime,
            totalDurationSec = 300L,
            movingDurationSec = 300L,
            totalWorkJoules = 60000L, // 60 kJ
            totalDistanceMeters = 2500f, // 2.5 km
            avgPowerWatts = 200,
            maxPowerWatts = 350,
            avgCadenceRpm = 85,
            maxCadenceRpm = 110,
            avgHeartRateBpm = 145,
            maxHeartRateBpm = 170
        )

        val samples = (0 until 300).map { sec ->
            WorkoutRecordSample(
                timestampMs = startTime + sec * 1000L,
                powerWatts = 200 + (sec % 20),
                cadenceRpm = 85 + (sec % 5),
                speedKmh = 30.0f,
                heartRateBpm = 145,
                resistancePercent = 45,
                cumulativeDistanceMeters = (sec * 8.33f)
            )
        }

        val encoder = FitFileEncoder()
        val fitBytes = encoder.encodeWorkout(summary, samples)

        // Verify minimum valid FIT file size (14 byte header + payload + 2 byte CRC)
        assertTrue("FIT file size must be greater than 16 bytes", fitBytes.size > 16)

        val buf = ByteBuffer.wrap(fitBytes).order(ByteOrder.LITTLE_ENDIAN)

        // Verify 14-byte Header
        val headerSize = buf.get().toInt()
        assertEquals("Header size must be 14", 14, headerSize)

        val protocolVer = buf.get().toInt() and 0xFF
        assertEquals("Protocol version must be 0x20 (2.0)", 0x20, protocolVer)

        val profileVer = buf.getShort().toInt() and 0xFFFF
        assertEquals("Profile version must be 2130", 2130, profileVer)

        val dataSize = buf.getInt()
        assertEquals("Data size in header must match total payload bytes", fitBytes.size - 16, dataSize)

        val dataType = ByteArray(4)
        buf.get(dataType)
        assertEquals("Data type must be .FIT", ".FIT", String(dataType, Charsets.US_ASCII))

        val headerCrc = buf.getShort().toInt() and 0xFFFF

        // Validate Header CRC
        var computedHeaderCrc = 0
        for (i in 0 until 12) {
            computedHeaderCrc = FitFileEncoder.computeCrc(computedHeaderCrc, fitBytes[i])
        }
        assertEquals("Header CRC must match", computedHeaderCrc, headerCrc)

        // Validate Full File Data CRC
        val fileCrc = ByteBuffer.wrap(fitBytes, fitBytes.size - 2, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
        var computedDataCrc = 0
        for (i in 0 until fitBytes.size - 2) {
            computedDataCrc = FitFileEncoder.computeCrc(computedDataCrc, fitBytes[i])
        }
        assertEquals("Data CRC must match", computedDataCrc, fileCrc)
    }

    @Test
    fun testUnixMsToFitEpochConversion() {
        val unixMs = 1700000000000L
        val fitEpochSec = FitFileEncoder.unixMsToFitEpoch(unixMs)
        assertEquals(1068934400L, fitEpochSec)
    }
}
