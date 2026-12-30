package com.projectpc.app.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.projectpc.app.model.CompatibilityLevel
import com.projectpc.app.model.DeviceCompatibility
import com.projectpc.app.ui.theme.StatusError
import com.projectpc.app.ui.theme.StatusSuccess
import com.projectpc.app.ui.theme.StatusWarning
import com.projectpc.app.ui.theme.WindowsBlue
import com.projectpc.app.ui.theme.WindowsBlueLight

@Composable
fun WelcomeScreen(
    compatibility: DeviceCompatibility,
    onStartClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "logoPulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logoScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    )
                )
            )
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Fluent 4-pane emblem
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .scale(scale),
                    contentAlignment = Alignment.Center
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WindowPane(color = WindowsBlue)
                            WindowPane(color = WindowsBlueLight)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WindowPane(color = WindowsBlueLight)
                            WindowPane(color = WindowsBlue)
                        }
                    }
                }

                Text(
                    text = "Project PC",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = "Hello! Let's start set up your PC!",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                // Honest device status pill
                val (badgeColor, badgeText) = when (compatibility.level) {
                    CompatibilityLevel.COMPATIBLE -> StatusSuccess to "Device compatible · KVM ready"
                    CompatibilityLevel.LIMITED -> StatusWarning to "Compatible with limitations (${compatibility.primaryAbi})"
                    CompatibilityLevel.INCOMPATIBLE -> StatusError to "Hardware requirements not met"
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                Text(
                    text = "${compatibility.androidVersion} · ${compatibility.totalRamMb / 1024} GB RAM · ${compatibility.freeStorageGb} GB free",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Button(
                onClick = onStartClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WindowsBlue,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = "Start",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun WindowPane(color: Color) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(color, RoundedCornerShape(8.dp))
    )
}
