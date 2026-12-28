package com.projectpc.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.projectpc.app.model.InstallProgressState
import com.projectpc.app.model.InstallStage
import com.projectpc.app.ui.theme.StatusError
import com.projectpc.app.ui.theme.StatusSuccess
import com.projectpc.app.ui.theme.WindowsBlue

@Composable
fun InstallScreen(
    state: InstallProgressState,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = state.overallProgress.coerceIn(0f, 1f),
        label = "installProgress"
    )

    val orderedStages = listOf(
        InstallStage.DOWNLOADING_ISO,
        InstallStage.PREPARING_VM,
        InstallStage.CONFIGURING_WINDOWS,
        InstallStage.FINALIZING
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Installing Windows 11...",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Overall progress bar & real percentage
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.statusDetail.ifBlank { state.stage.label },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${(animatedProgress * 100).toInt()}%",
                style = MaterialTheme.typography.titleMedium,
                color = WindowsBlue
            )
        }

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(8.dp)),
            color = WindowsBlue,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )

        if (state.totalBytes > 0L) {
            val mbDone = state.bytesDownloaded / (1024 * 1024)
            val mbTotal = state.totalBytes / (1024 * 1024)
            val speedMb = state.speedBytesPerSec / (1024f * 1024f)
            val etaText = state.etaSeconds?.let { secs ->
                if (secs >= 60) "${secs / 60}m ${secs % 60}s left" else "${secs}s left"
            } ?: "Calculating ETA..."
            Text(
                text = "$mbDone / $mbTotal MB · ${"%.1f".format(speedMb)} MB/s · $etaText",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Stages card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                orderedStages.forEachIndexed { index, stage ->
                    val currentIndex = orderedStages.indexOf(state.stage)
                    val isDone = state.stage == InstallStage.COMPLETE || (currentIndex != -1 && index < currentIndex)
                    val isActive = state.stage == stage

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when {
                            isDone -> Icon(Icons.Default.CheckCircle, null, tint = StatusSuccess, modifier = Modifier.size(22.dp))
                            isActive -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp, color = WindowsBlue)
                            else -> Icon(Icons.Default.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(22.dp))
                        }
                        Text(
                            text = stage.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isActive || isDone) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Error card with actionable fix suggestion
        if (state.stage == InstallStage.ERROR && state.errorMessage != null) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = StatusError.copy(alpha = 0.08f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = StatusError)
                        Text("Action required", style = MaterialTheme.typography.titleMedium, color = StatusError)
                    }
                    Text(state.errorMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    state.errorFixSuggestion?.let { fix ->
                        Text("How to fix: $fix", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(containerColor = WindowsBlue, contentColor = Color.White)
                        ) {
                            Text("Retry")
                        }
                        OutlinedButton(onClick = onBack) {
                            Text("Back")
                        }
                    }
                }
            }
        }

        // Live diagnostic logs
        if (state.logs.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Diagnostic log", style = MaterialTheme.typography.titleMedium)
                    state.logs.takeLast(12).forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
