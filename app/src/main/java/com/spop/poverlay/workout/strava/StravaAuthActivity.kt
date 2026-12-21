package com.spop.poverlay.workout.strava

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Trampoline activity for handling Strava OAuth redirect intent (`grupetto://strava-callback`).
 */
class StravaAuthActivity : Activity() {

    companion object {
        const val EXTRA_AUTH_CODE = "extra_strava_auth_code"
        const val ACTION_STRAVA_AUTH_COMPLETE = "com.spop.poverlay.STRAVA_AUTH_COMPLETE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uri = intent?.data
        if (uri != null && uri.scheme == "grupetto" && uri.host == "strava-callback") {
            val code = uri.getQueryParameter("code")
            val error = uri.getQueryParameter("error")

            if (!code.isNullOrEmpty()) {
                val broadcastIntent = Intent(ACTION_STRAVA_AUTH_COMPLETE).apply {
                    putExtra(EXTRA_AUTH_CODE, code)
                }
                sendBroadcast(broadcastIntent)
                Toast.makeText(this, "Strava authorization successful!", Toast.LENGTH_SHORT).show()
            } else if (!error.isNullOrEmpty()) {
                Toast.makeText(this, "Strava authorization denied: $error", Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}
