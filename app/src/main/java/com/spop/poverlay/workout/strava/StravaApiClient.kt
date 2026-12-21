package com.spop.poverlay.workout.strava

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

data class StravaTokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val athleteId: Long?
)

data class StravaUploadResponse(
    val id: Long,
    val externalId: String?,
    val error: String?,
    val status: String?,
    val activityId: Long?
)

/**
 * Client for interacting with Strava API v3 OAuth2 & Activity Uploads.
 */
class StravaApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://www.strava.com/api/v3"
) {

    /**
     * Exchanges OAuth2 authorization code for access & refresh tokens.
     */
    fun exchangeAuthorizationCode(
        clientId: String,
        clientSecret: String,
        code: String
    ): Result<StravaTokenResponse> = runCatching {
        val formBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("client_id", clientId)
            .addFormDataPart("client_secret", clientSecret)
            .addFormDataPart("code", code)
            .addFormDataPart("grant_type", "authorization_code")
            .build()

        val request = Request.Builder()
            .url("https://www.strava.com/oauth/token")
            .post(formBody)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                error("OAuth token exchange failed [${response.code}]: $body")
            }
            parseTokenResponse(body)
        }
    }

    /**
     * Refreshes an expired OAuth access token.
     */
    fun refreshToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String
    ): Result<StravaTokenResponse> = runCatching {
        val formBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("client_id", clientId)
            .addFormDataPart("client_secret", clientSecret)
            .addFormDataPart("refresh_token", refreshToken)
            .addFormDataPart("grant_type", "refresh_token")
            .build()

        val request = Request.Builder()
            .url("https://www.strava.com/oauth/token")
            .post(formBody)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                error("OAuth token refresh failed [${response.code}]: $body")
            }
            parseTokenResponse(body)
        }
    }

    /**
     * Uploads a FIT binary activity file to Strava.
     */
    fun uploadFitFile(
        accessToken: String,
        fitFile: File,
        name: String = "Grupetto Peloton Ride",
        description: String = "Recorded with Grupetto (PTON Overlay)"
    ): Result<StravaUploadResponse> = runCatching {
        val fileBody = fitFile.asRequestBody("application/fits".toMediaType())
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fitFile.name, fileBody)
            .addFormDataPart("name", name)
            .addFormDataPart("description", description)
            .addFormDataPart("data_type", "fit")
            .build()

        val request = Request.Builder()
            .url("$baseUrl/uploads")
            .header("Authorization", "Bearer $accessToken")
            .post(requestBody)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                error("Strava FIT upload failed [${response.code}]: $body")
            }
            parseUploadResponse(body)
        }
    }

    /**
     * Polls Strava upload processing status.
     */
    fun checkUploadStatus(
        accessToken: String,
        uploadId: Long
    ): Result<StravaUploadResponse> = runCatching {
        val request = Request.Builder()
            .url("$baseUrl/uploads/$uploadId")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                error("Strava status check failed [${response.code}]: $body")
            }
            parseUploadResponse(body)
        }
    }

    internal fun parseTokenResponse(jsonText: String): StravaTokenResponse {
        val accessToken = extractJsonString(jsonText, "access_token") ?: ""
        val refreshToken = extractJsonString(jsonText, "refresh_token") ?: ""
        val expiresAt = extractJsonLong(jsonText, "expires_at") ?: 0L
        val athleteId = extractJsonLong(jsonText, "id")

        return StravaTokenResponse(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAt = expiresAt,
            athleteId = athleteId
        )
    }

    internal fun parseUploadResponse(jsonText: String): StravaUploadResponse {
        val id = extractJsonLong(jsonText, "id") ?: 0L
        val externalId = extractJsonString(jsonText, "external_id")
        val error = extractJsonString(jsonText, "error")
        val status = extractJsonString(jsonText, "status")
        val activityId = extractJsonLong(jsonText, "activity_id")

        return StravaUploadResponse(
            id = id,
            externalId = externalId,
            error = error,
            status = status,
            activityId = activityId
        )
    }

    private fun extractJsonString(json: String, key: String): String? {
        val pattern = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
        val match = pattern.find(json)
        return match?.groupValues?.get(1)
    }

    private fun extractJsonLong(json: String, key: String): Long? {
        val pattern = Regex("\"$key\"\\s*:\\s*(\\d+)")
        val match = pattern.find(json)
        return match?.groupValues?.get(1)?.toLongOrNull()
    }
}
