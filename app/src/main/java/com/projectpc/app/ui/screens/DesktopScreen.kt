package com.projectpc.app.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.material.icons.filled.SportsEsports
import com.projectpc.app.ui.components.GamingOverlayControls
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.projectpc.app.model.VmRuntimeState
import com.projectpc.app.system.IsoExporter
import com.projectpc.app.vm.TermuxLauncher
import com.projectpc.app.vm.VncClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DesktopScreen(
    vncClient: VncClient,
    vmRuntimeState: VmRuntimeState,
    vmLogs: List<String>,
    isGamingProfile: Boolean = false,
    onReconnect: () -> Unit,
    onReboot: () -> Unit,
    onShutdown: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    val framebuffer by vncClient.framebuffer.collectAsState()
    val connected by vncClient.connected.collectAsState()
    val lastError by vncClient.lastError.collectAsState()

    var fullscreen by remember { mutableStateOf(false) }
    var showPowerMenu by remember { mutableStateOf(false) }
    var showGameControls by remember { mutableStateOf(isGamingProfile) }
    var viewSize by remember { mutableStateOf(IntSize(1, 1)) }
    var cursorX by remember { mutableStateOf(300f) }
    var cursorY by remember { mutableStateOf(200f) }

    DisposableEffect(fullscreen) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (fullscreen) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {}
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val bmp = framebuffer
        if (bmp != null && connected) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Windows 11 Desktop (VNC)",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewSize = it }
                    .pointerInput(bmp.width, bmp.height, viewSize) {
                        detectTapGestures(
                            onTap = { offset ->
                                val x = ((offset.x / viewSize.width) * bmp.width).toInt()
                                val y = ((offset.y / viewSize.height) * bmp.height).toInt()
                                scope.launch {
                                    vncClient.sendPointerEvent(x, y, 1) // left down
                                    vncClient.sendPointerEvent(x, y, 0) // left up
                                }
                            },
                            onLongPress = { offset ->
                                val x = ((offset.x / viewSize.width) * bmp.width).toInt()
                                val y = ((offset.y / viewSize.height) * bmp.height).toInt()
                                scope.launch {
                                    vncClient.sendPointerEvent(x, y, 4) // right down
                                    vncClient.sendPointerEvent(x, y, 0) // right up
                                }
                            }
                        )
                    }
                    .pointerInput(bmp.width, bmp.height, viewSize) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            cursorX = (cursorX + dragAmount.x).coerceIn(0f, viewSize.width.toFloat())
                            cursorY = (cursorY + dragAmount.y).coerceIn(0f, viewSize.height.toFloat())
                            val x = ((cursorX / viewSize.width) * bmp.width).toInt()
                            val y = ((cursorY / viewSize.height) * bmp.height).toInt()
                            scope.launch {
                                vncClient.sendPointerEvent(x, y, 0)
                            }
                        }
                    }
            )
        } else {
            val termuxCmd = "pkg update -y && pkg install -y qemu-system-aarch64-headless qemu-utils && (pkg install -y swtpm || true)"
            val isoFile = File(
                context.getExternalFilesDir("vms")?.absolutePath?.let { "$it/win11-main/windows11.iso" }
                    ?: "${context.filesDir.absolutePath}/vms/win11-main/windows11.iso"
            )
            val isoPath = isoFile.absolutePath
            val bundledEngine = File(
                context.applicationInfo.nativeLibraryDir, "libqemu-system-aarch64.so"
            ).exists()
            var exporting by remember { mutableStateOf(false) }
            var exportProgress by remember { mutableStateOf(0f) }
            val termuxPerm = "com.termux.permission.RUN_COMMAND"
            var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
            val termuxPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    pendingAction?.invoke()
                } else {
                    Toast.makeText(context, "Termux permission denied. Use 'Copy cmd' instead.", Toast.LENGTH_LONG).show()
                }
                pendingAction = null
            }
            fun runWithTermuxPermission(action: () -> Unit) {
                val granted = ContextCompat.checkSelfPermission(context, termuxPerm) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    action()
                } else {
                    pendingAction = action
                    termuxPermLauncher.launch(termuxPerm)
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "QEMU runtime required to boot Windows 11",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = "Saved ISO: $isoPath",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = Color(0xFF9CDCFE)
                )
                if (lastError != null && vmRuntimeState == VmRuntimeState.RUNNING) {
                    Text(
                        text = "VNC: $lastError",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.LightGray
                    )
                }
                if (vmLogs.isNotEmpty()) {
                    Surface(
                        color = Color(0xFF1F1F1F),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            vmLogs.distinct().takeLast(4).forEach { line ->
                                Text(
                                    text = line,
                                    color = Color(0xFFD0D0D0),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                                )
                            }
                            if (!bundledEngine) {
                                Text(
                                    text = "Termux: $termuxCmd",
                                    color = Color(0xFF60CDFF),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                                )
                            }
                        }
                    }
                }
                if (bundledEngine) {
                    Text(
                        text = "QEMU engine is bundled in this APK — no Termux needed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF8CE99A)
                    )
                    Button(onClick = onReconnect) { Text("Start VM") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { runWithTermuxPermission { TermuxLauncher.grantTermuxStorage(context) } }
                        ) { Text("Grant storage") }
                        Button(
                            onClick = { runWithTermuxPermission { TermuxLauncher.installQemuInTermux(context) } }
                        ) { Text("Install QEMU") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !exporting,
                            onClick = {
                                exporting = true
                                exportProgress = 0f
                                scope.launch {
                                    val path = withContext(Dispatchers.IO) {
                                        IsoExporter.export(context, isoFile) { p -> exportProgress = p }
                                    }
                                    exporting = false
                                    if (path == null) {
                                        Toast.makeText(context, "Could not export ISO to shared storage", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "ISO exported: $path", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        ) { Text(if (exporting) "Exporting ${(exportProgress * 100).toInt()}%" else "Export ISO") }
                        Button(
                            onClick = {
                                runWithTermuxPermission {
                                    TermuxLauncher.startWindowsVmInTermux(context = context, isoPath = isoPath)
                                }
                            }
                        ) { Text("Start VM") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("Termux QEMU command", termuxCmd))
                            Toast.makeText(context, "Termux command copied", Toast.LENGTH_SHORT).show()
                        }
                    ) { Text("Copy cmd") }
                    Button(onClick = onReconnect) { Text("Retry VNC") }
                    Button(onClick = onBack) { Text("Back") }
                }
            }
        }

        // Only show sliding mouse cursor & gaming overlay once live VNC desktop is connected
        if (bmp != null && connected) {
            Icon(
                imageVector = Icons.Default.NearMe,
                contentDescription = "Virtual mouse cursor",
                tint = Color.White,
                modifier = Modifier
                    .offset { IntOffset(cursorX.roundToInt(), cursorY.roundToInt()) }
                    .size(22.dp)
            )

            if (showGameControls) {
                GamingOverlayControls(vncClient = vncClient)
            }
        }

        // Compact floating toolbar
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                IconButton(onClick = { showGameControls = !showGameControls }) {
                    Icon(
                        Icons.Default.SportsEsports,
                        contentDescription = "Gaming Controls",
                        tint = if (showGameControls) Color(0xFF60CDFF) else Color.White
                    )
                }
                IconButton(onClick = { keyboardController?.show() }) {
                    Icon(Icons.Default.Keyboard, contentDescription = "Keyboard", tint = Color.White)
                }
                IconButton(onClick = { fullscreen = !fullscreen }) {
                    Icon(
                        if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = "Fullscreen",
                        tint = Color.White
                    )
                }
                IconButton(onClick = onReconnect) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reconnect VNC", tint = Color.White)
                }
                Box {
                    IconButton(onClick = { showPowerMenu = true }) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "Power", tint = Color.White)
                    }
                    DropdownMenu(
                        expanded = showPowerMenu,
                        onDismissRequest = { showPowerMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Restart Windows") },
                            onClick = {
                                showPowerMenu = false
                                onReboot()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Shut down Windows") },
                            onClick = {
                                showPowerMenu = false
                                onShutdown()
                                onBack()
                            }
                        )
                    }
                }
            }
        }
    }
}
