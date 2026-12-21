package com.spop.poverlay.workout.strava

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StravaApiClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testUploadFitFileSuccess() {
        val jsonResponse = """
            {
                "id": 987654321,
                "external_id": "workout_123.fit",
                "error": null,
                "status": "Your activity is being processed.",
                "activity_id": null
            }
        """.trimIndent()

        var capturedUrl = ""
        var capturedAuthHeader = ""

        val mockInterceptor = Interceptor { chain ->
            val request = chain.request()
            capturedUrl = request.url.toString()
            capturedAuthHeader = request.header("Authorization") ?: ""

            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(201)
                .message("Created")
                .body(jsonResponse.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val testClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build()
        val apiClient = StravaApiClient(client = testClient, baseUrl = "https://www.strava.com/api/v3")

        val dummyFile = tempFolder.newFile("workout_123.fit")
        dummyFile.writeBytes(byteArrayOf(0x0E, 0x20, 0x52, 0x08))

        val result = apiClient.uploadFitFile("test_token_123", dummyFile)
        assertTrue(result.isSuccess)

        val uploadResp = result.getOrNull()!!
        assertEquals(987654321L, uploadResp.id)
        assertEquals("workout_123.fit", uploadResp.externalId)
        assertEquals("Your activity is being processed.", uploadResp.status)

        assertEquals("https://www.strava.com/api/v3/uploads", capturedUrl)
        assertEquals("Bearer test_token_123", capturedAuthHeader)
    }

    @Test
    fun testCheckUploadStatusCompleted() {
        val jsonResponse = """
            {
                "id": 987654321,
                "external_id": "workout_123.fit",
                "error": null,
                "status": "Your activity is ready.",
                "activity_id": 1122334455
            }
        """.trimIndent()

        var capturedUrl = ""

        val mockInterceptor = Interceptor { chain ->
            val request = chain.request()
            capturedUrl = request.url.toString()

            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(jsonResponse.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val testClient = OkHttpClient.Builder().addInterceptor(mockInterceptor).build()
        val apiClient = StravaApiClient(client = testClient, baseUrl = "https://www.strava.com/api/v3")

        val result = apiClient.checkUploadStatus("test_token_123", 987654321L)
        assertTrue(result.isSuccess)

        val uploadResp = result.getOrNull()!!
        assertEquals(987654321L, uploadResp.id)
        assertEquals(1122334455L, uploadResp.activityId)
        assertEquals("Your activity is ready.", uploadResp.status)

        assertEquals("https://www.strava.com/api/v3/uploads/987654321", capturedUrl)
    }
}
