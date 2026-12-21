package com.spop.poverlay.workout.intervals

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

data class IntervalsIcuUploadResponse(
    val id: String?,
    val name: String?,
    val type: String?,
    val error: String?
)

/**
 * Client for uploading .FIT workout files directly to Intervals.icu (100% Free platform).
 */
class IntervalsIcuApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://intervals.icu/api/v1"
) {

    /**
     * Uploads a .FIT workout file to Intervals.icu using an API key or Basic Auth token.
     */
    fun uploadFitFile(
        apiKey: String,
        fitFile: File,
        athleteId: String = "0"
    ): Result<IntervalsIcuUploadResponse> = runCatching {
        require(fitFile.exists()) { "FIT file does not exist: ${fitFile.absolutePath}" }

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                fitFile.name,
                fitFile.asRequestBody("application/octet-stream".toMediaType())
            )
            .build()

        val credential = Credentials.basic("API_KEY", apiKey.trim())

        val request = Request.Builder()
            .url("$baseUrl/athlete/$athleteId/activities")
            .header("Authorization", credential)
            .post(requestBody)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                error("Intervals.icu upload failed [${response.code}]: $body")
            }
            IntervalsIcuUploadResponse(
                id = body,
                name = fitFile.nameWithoutExtension,
                type = "Ride",
                error = null
            )
        }
    }
}
