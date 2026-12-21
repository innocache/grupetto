package com.spop.poverlay.overlay.composables

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Card
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.platform.LocalConfiguration
import com.spop.poverlay.workout.WorkoutSummary

@Composable
fun WorkoutSummaryDialog(
    summary: WorkoutSummary,
    intervalsStatus: String? = null,
    onUploadIntervals: () -> Unit,
    onExportFit: () -> Unit,
    onDismiss: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp
    val screenHeight = configuration.screenHeightDp.dp

    var canDismiss by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        delay(400L)
        canDismiss = true
    }

    Box(
        modifier = Modifier
            .requiredSize(screenWidth, screenHeight)
            .background(Color(0xEE121212)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            backgroundColor = Color(0xFF1E1E1E),
            elevation = 8.dp,
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(24.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* prevent dismiss when tapping dialog content */ }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Workout Summary",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryMetricItem(label = "Duration", value = formatSeconds(summary.movingDurationSec))
                    SummaryMetricItem(label = "Work", value = "${summary.totalWorkJoules / 1000} kJ")
                    SummaryMetricItem(label = "Distance", value = String.format("%.1f km", summary.totalDistanceMeters / 1000f))
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryMetricItem(label = "Avg / Max W", value = "${summary.avgPowerWatts} / ${summary.maxPowerWatts}")
                    SummaryMetricItem(label = "Avg / Max RPM", value = "${summary.avgCadenceRpm} / ${summary.maxCadenceRpm}")
                    SummaryMetricItem(label = "Avg / Max HR", value = "${summary.avgHeartRateBpm} / ${summary.maxHeartRateBpm}")
                }

                Spacer(modifier = Modifier.height(24.dp))

                if (intervalsStatus != null) {
                    Text(
                        text = "Intervals.icu: $intervalsStatus",
                        color = if (intervalsStatus == "SYNCED") Color.Green else Color.Yellow,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Button(
                        onClick = onUploadIntervals,
                        colors = ButtonDefaults.buttonColors(backgroundColor = Color(0xFF00ACC1)), // Intervals Cyan
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Upload to Intervals.icu", color = Color.White, fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    OutlinedButton(
                        onClick = onExportFit,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Export .FIT", color = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(backgroundColor = Color.DarkGray),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Close", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = Color.LightGray, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatSeconds(totalSec: Long): String {
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format("%d:%02d", mins, secs)
}
