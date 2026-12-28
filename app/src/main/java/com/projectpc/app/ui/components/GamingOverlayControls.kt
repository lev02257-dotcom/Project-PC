package com.projectpc.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.projectpc.app.vm.VncClient
import kotlinx.coroutines.launch

@Composable
fun GamingOverlayControls(
    vncClient: VncClient,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        // Left: WASD directional pad
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GameKeyButton(label = "W", keysym = 'w'.code, vncClient = vncClient)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameKeyButton(label = "A", keysym = 'a'.code, vncClient = vncClient)
                GameKeyButton(label = "S", keysym = 's'.code, vncClient = vncClient)
                GameKeyButton(label = "D", keysym = 'd'.code, vncClient = vncClient)
            }
        }

        // Top-left utility row: ESC, SHIFT
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GamePillButton(label = "ESC", keysym = 0xFF1B, vncClient = vncClient)
            GamePillButton(label = "SHIFT", keysym = 0xFFE1, vncClient = vncClient)
            GamePillButton(label = "CTRL", keysym = 0xFFE3, vncClient = vncClient)
        }

        // Right: Action buttons & mouse clicks
        Column(
            modifier = Modifier.align(Alignment.BottomEnd),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameActionButton(
                    label = "LMB",
                    onPress = { scope.launch { vncClient.sendPointerEvent(640, 360, 1) } },
                    onRelease = { scope.launch { vncClient.sendPointerEvent(640, 360, 0) } }
                )
                GameActionButton(
                    label = "RMB",
                    onPress = { scope.launch { vncClient.sendPointerEvent(640, 360, 4) } },
                    onRelease = { scope.launch { vncClient.sendPointerEvent(640, 360, 0) } }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameKeyButton(label = "E", keysym = 'e'.code, vncClient = vncClient, size = 50.dp)
                GameKeyButton(label = "↵", keysym = 0xFF0D, vncClient = vncClient, size = 50.dp)
            }
            GamePillButton(label = "SPACE", keysym = 0x20, vncClient = vncClient, widthDp = 120.dp)
        }
    }
}

@Composable
private fun GameKeyButton(
    label: String,
    keysym: Int,
    vncClient: VncClient,
    size: Dp = 54.dp
) {
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (pressed) Color(0xCC0078D4) else Color(0x661C1C1C))
            .border(1.5.dp, Color(0x99FFFFFF), CircleShape)
            .pointerInput(keysym) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        scope.launch { vncClient.sendKeyEvent(keysym, true) }
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            scope.launch { vncClient.sendKeyEvent(keysym, false) }
                        }
                    }
                )
            }
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun GamePillButton(
    label: String,
    keysym: Int,
    vncClient: VncClient,
    widthDp: Dp = 68.dp
) {
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = widthDp, height = 38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(if (pressed) Color(0xCC0078D4) else Color(0x661C1C1C))
            .border(1.dp, Color(0x88FFFFFF), RoundedCornerShape(19.dp))
            .pointerInput(keysym) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        scope.launch { vncClient.sendKeyEvent(keysym, true) }
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            scope.launch { vncClient.sendKeyEvent(keysym, false) }
                        }
                    }
                )
            }
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun GameActionButton(
    label: String,
    onPress: () -> Unit,
    onRelease: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 62.dp, height = 38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) Color(0xCC60CDFF) else Color(0x770078D4))
            .border(1.dp, Color(0xAAFFFFFF), RoundedCornerShape(12.dp))
            .pointerInput(label) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onPress()
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onRelease()
                        }
                    }
                )
            }
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
