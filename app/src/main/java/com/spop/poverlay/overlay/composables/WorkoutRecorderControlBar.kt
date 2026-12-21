package com.spop.poverlay.overlay.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spop.poverlay.workout.WorkoutState

@Composable
fun WorkoutRecorderControlBar(
    state: WorkoutState,
    movingDurationSec: Long,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(Color(0xFF2C2C2E), shape = RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Status indicator dot
        val dotColor = when (state) {
            WorkoutState.Recording -> Color.Red
            WorkoutState.Paused -> Color(0xFFFFCC00) // Amber
            else -> Color.Gray
        }

        Spacer(
            modifier = Modifier
                .size(10.dp)
                .background(dotColor, shape = CircleShape)
        )

        Spacer(modifier = Modifier.width(8.dp))

        // Live moving time display
        val mins = movingDurationSec / 60
        val secs = movingDurationSec % 60
        Text(
            text = String.format(java.util.Locale.US, "%d:%02d", mins, secs),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.width(12.dp))

        when (state) {
            WorkoutState.Idle, WorkoutState.Stopped -> {
                Button(
                    onClick = onStart,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFF34C759)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(width = 64.dp, height = 28.dp)
                ) {
                    Text("REC", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            WorkoutState.Recording -> {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFFFF3B30)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(width = 64.dp, height = 28.dp)
                ) {
                    Text("STOP", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            WorkoutState.Paused -> {
                Button(
                    onClick = onResume,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFF34C759)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(width = 60.dp, height = 28.dp)
                ) {
                    Text("RESUME", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFFFF3B30)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(width = 54.dp, height = 28.dp)
                ) {
                    Text("STOP", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
