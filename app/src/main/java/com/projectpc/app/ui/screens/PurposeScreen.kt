package com.projectpc.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.projectpc.app.model.DeviceCompatibility
import com.projectpc.app.model.PcPurpose
import com.projectpc.app.model.TargetArchitecture
import com.projectpc.app.system.IsoDownloadManager
import com.projectpc.app.ui.theme.StatusWarning
import com.projectpc.app.ui.theme.WindowsBlue

@Composable
fun PurposeScreen(
    selectedPurpose: PcPurpose,
    selectedArch: TargetArchitecture,
    compatibility: DeviceCompatibility,
    isoUrl: String,
    expectedSha256: String,
    selectedLocalIsoName: String?,
    onSelectPurpose: (PcPurpose) -> Unit,
    onSelectArch: (TargetArchitecture) -> Unit,
    onIsoUrlChange: (String) -> Unit,
    onSha256Change: (String) -> Unit,
    onLocalIsoPicked: (Uri, String) -> Unit,
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = uri.lastPathSegment ?: "windows11.iso"
            onLocalIsoPicked(uri, name)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "What will you do with the PC?",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        PcPurpose.entries.forEach { purpose ->
            val icon = when (purpose) {
                PcPurpose.WORK -> Icons.Default.Code
                PcPurpose.GAMING -> Icons.Default.SportsEsports
                PcPurpose.BASIC -> Icons.Default.Computer
            }
            PurposeCard(
                purpose = purpose,
                icon = icon,
                selected = selectedPurpose == purpose,
                onClick = { onSelectPurpose(purpose) }
            )
        }

        // Architecture selector
        Text(
            text = "Target architecture",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TargetArchitecture.entries.forEach { arch ->
                FilterChip(
                    selected = selectedArch == arch,
                    onClick = { onSelectArch(arch) },
                    label = { Text(arch.label) }
                )
            }
        }

        // Official Microsoft Windows 11 ISO source
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Official Windows 11 ISO",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Download only from Microsoft's official website. Third-party or modified ISOs are blocked.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val page = if (selectedArch == TargetArchitecture.ARM64) {
                                IsoDownloadManager.MICROSOFT_WIN11_ARM64_PAGE
                            } else {
                                IsoDownloadManager.MICROSOFT_WIN11_PAGE
                            }
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Microsoft.com")
                    }

                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Pick ISO")
                    }
                }

                if (selectedLocalIsoName != null) {
                    Text(
                        text = "Selected local ISO: $selectedLocalIsoName",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WindowsBlue
                    )
                }

                OutlinedTextField(
                    value = isoUrl,
                    onValueChange = onIsoUrlChange,
                    label = { Text("Official https://*.microsoft.com ISO URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = expectedSha256,
                    onValueChange = onSha256Change,
                    label = { Text("Expected SHA-256 (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Honest hardware warnings
        if (compatibility.warnings.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = StatusWarning.copy(alpha = 0.08f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Device compatibility notes",
                        style = MaterialTheme.typography.titleMedium,
                        color = StatusWarning
                    )
                    compatibility.warnings.forEach { warning ->
                        Text(
                            text = "• $warning",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = WindowsBlue,
                contentColor = Color.White
            )
        ) {
            Text("Install Windows 11", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun PurposeCard(
    purpose: PcPurpose,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (selected) WindowsBlue else MaterialTheme.colorScheme.outline
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = purpose.title,
                tint = if (selected) WindowsBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = purpose.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = purpose.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (purpose.includedPackages.isNotEmpty()) {
                    Text(
                        text = "Prepares: ${purpose.includedPackages.joinToString(", ")}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WindowsBlue
                    )
                }
            }
        }
    }
}
