package com.projectpc.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.projectpc.app.model.AppScreen
import com.projectpc.app.model.PcPurpose
import com.projectpc.app.ui.screens.CompleteScreen
import com.projectpc.app.ui.screens.DesktopScreen
import com.projectpc.app.ui.screens.InstallScreen
import com.projectpc.app.ui.screens.PurposeScreen
import com.projectpc.app.ui.screens.WelcomeScreen
import com.projectpc.app.ui.state.SetupViewModel
import com.projectpc.app.ui.theme.ProjectPcTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: SetupViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* User chose allow or deny; download service runs either way */ }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ProjectPcTheme {
                val screen by viewModel.currentScreen.collectAsState()
                val compatibility by viewModel.compatibility.collectAsState()
                val selectedPurpose by viewModel.selectedPurpose.collectAsState()
                val selectedArch by viewModel.selectedArch.collectAsState()
                val isoUrl by viewModel.isoUrl.collectAsState()
                val expectedSha256 by viewModel.expectedSha256.collectAsState()
                val localIsoName by viewModel.selectedLocalIsoName.collectAsState()
                val installState by viewModel.installState.collectAsState()
                val vmRuntimeState by viewModel.vmRuntimeState.collectAsState()
                val vmLogs by viewModel.vmLogs.collectAsState()

                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                ) {
                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "screenTransition"
                    ) { current ->
                        when (current) {
                            AppScreen.WELCOME -> WelcomeScreen(
                                compatibility = compatibility,
                                onStartClick = {
                                    viewModel.refreshCompatibility()
                                    viewModel.navigateTo(AppScreen.PURPOSE)
                                }
                            )

                            AppScreen.PURPOSE -> PurposeScreen(
                                selectedPurpose = selectedPurpose,
                                selectedArch = selectedArch,
                                compatibility = compatibility,
                                isoUrl = isoUrl,
                                expectedSha256 = expectedSha256,
                                selectedLocalIsoName = localIsoName,
                                onSelectPurpose = viewModel::selectPurpose,
                                onSelectArch = viewModel::selectArchitecture,
                                onIsoUrlChange = viewModel::updateIsoUrl,
                                onSha256Change = viewModel::updateExpectedSha256,
                                onLocalIsoPicked = viewModel::importLocalIso,
                                onContinue = {
                                    requestNotificationPermissionIfNeeded()
                                    viewModel.startInstallation()
                                }
                            )

                            AppScreen.INSTALL -> InstallScreen(
                                state = installState,
                                onRetry = {
                                    requestNotificationPermissionIfNeeded()
                                    viewModel.startInstallation()
                                },
                                onBack = viewModel::cancelInstall
                            )

                            AppScreen.COMPLETE -> CompleteScreen(
                                purpose = selectedPurpose,
                                onEnterDesktop = viewModel::enterDesktop
                            )

                            AppScreen.DESKTOP -> DesktopScreen(
                                vncClient = viewModel.vncClient,
                                vmRuntimeState = vmRuntimeState,
                                vmLogs = vmLogs,
                                isGamingProfile = selectedPurpose == PcPurpose.GAMING,
                                onReconnect = viewModel::reconnectVnc,
                                onReboot = viewModel::rebootVm,
                                onShutdown = viewModel::shutdownVm,
                                onBack = { viewModel.navigateTo(AppScreen.COMPLETE) }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (viewModel.currentScreen.value == AppScreen.DESKTOP) {
            val unicode = event.unicodeChar
            val keysym = when (event.keyCode) {
                KeyEvent.KEYCODE_ENTER -> 0xFF0D
                KeyEvent.KEYCODE_DEL -> 0xFF08
                KeyEvent.KEYCODE_TAB -> 0xFF09
                KeyEvent.KEYCODE_ESCAPE -> 0xFF1B
                KeyEvent.KEYCODE_DPAD_LEFT -> 0xFF51
                KeyEvent.KEYCODE_DPAD_UP -> 0xFF52
                KeyEvent.KEYCODE_DPAD_RIGHT -> 0xFF53
                KeyEvent.KEYCODE_DPAD_DOWN -> 0xFF54
                else -> if (unicode != 0) unicode else 0
            }
            if (keysym != 0 && (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)) {
                lifecycleScope.launch {
                    viewModel.vncClient.sendKeyEvent(keysym, event.action == KeyEvent.ACTION_DOWN)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
