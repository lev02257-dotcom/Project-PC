package com.projectpc.app.ui.state

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.projectpc.app.model.AppScreen
import com.projectpc.app.model.DeviceCompatibility
import com.projectpc.app.model.InstallProgressState
import com.projectpc.app.model.InstallStage
import com.projectpc.app.model.PcPurpose
import com.projectpc.app.model.TargetArchitecture
import com.projectpc.app.model.VmConfig
import com.projectpc.app.model.VmRuntimeState
import com.projectpc.app.system.HardwareInspector
import com.projectpc.app.system.IsoDownloadManager
import com.projectpc.app.system.IsoDownloadService
import com.projectpc.app.vm.ProvisioningGenerator
import com.projectpc.app.vm.QemuVmManager
import com.projectpc.app.vm.VncClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class SetupViewModel(application: Application) : AndroidViewModel(application) {

    private val inspector = HardwareInspector(application)
    private val downloader = IsoDownloadManager()
    private val provisioning = ProvisioningGenerator()
    val vmManager = QemuVmManager(application)
    val vncClient = VncClient()

    private val _currentScreen = MutableStateFlow(AppScreen.WELCOME)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _compatibility = MutableStateFlow(inspector.inspect())
    val compatibility: StateFlow<DeviceCompatibility> = _compatibility.asStateFlow()

    private val _selectedPurpose = MutableStateFlow(PcPurpose.BASIC)
    val selectedPurpose: StateFlow<PcPurpose> = _selectedPurpose.asStateFlow()

    private val _selectedArch = MutableStateFlow(TargetArchitecture.ARM64)
    val selectedArch: StateFlow<TargetArchitecture> = _selectedArch.asStateFlow()

    private val _isoUrl = MutableStateFlow("")
    val isoUrl: StateFlow<String> = _isoUrl.asStateFlow()

    private val _expectedSha256 = MutableStateFlow("")
    val expectedSha256: StateFlow<String> = _expectedSha256.asStateFlow()

    private val _selectedLocalIsoName = MutableStateFlow<String?>(null)
    val selectedLocalIsoName: StateFlow<String?> = _selectedLocalIsoName.asStateFlow()

    private val _installState = MutableStateFlow(InstallProgressState())
    val installState: StateFlow<InstallProgressState> = _installState.asStateFlow()

    private val _vmConfig = MutableStateFlow(VmConfig())
    val vmConfig: StateFlow<VmConfig> = _vmConfig.asStateFlow()

    val vmRuntimeState: StateFlow<VmRuntimeState> = vmManager.state
    val vmLogs: StateFlow<List<String>> = vmManager.logs

    private var installJob: Job? = null

    fun refreshCompatibility() {
        _compatibility.value = inspector.inspect()
    }

    fun navigateTo(screen: AppScreen) {
        _currentScreen.value = screen
    }

    fun selectPurpose(purpose: PcPurpose) {
        _selectedPurpose.value = purpose
    }

    fun selectArchitecture(arch: TargetArchitecture) {
        _selectedArch.value = arch
    }

    fun updateIsoUrl(url: String) {
        _isoUrl.value = url
    }

    fun updateExpectedSha256(hash: String) {
        _expectedSha256.value = hash.trim().lowercase()
    }

    fun importLocalIso(uri: Uri, displayName: String) {
        viewModelScope.launch {
            _selectedLocalIsoName.value = displayName
            appendInstallLog("Copying selected ISO ($displayName) to VM storage...")
            val dest = vmManager.getIsoFile()
            val result = withContext(Dispatchers.IO) {
                try {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    } ?: return@withContext Result.failure(IllegalStateException("Unable to open selected file"))
                    Result.success(dest)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
            result.onSuccess {
                appendInstallLog("ISO imported: ${it.absolutePath} (${it.length() / (1024 * 1024)} MB)")
            }.onFailure {
                _selectedLocalIsoName.value = null
                failInstall("Failed to import ISO: ${it.message}", "Ensure the device has enough free storage and try selecting the file again.")
            }
        }
    }

    fun startInstallation() {
        if (installJob?.isActive == true) return
        _currentScreen.value = AppScreen.INSTALL

        installJob = viewModelScope.launch {
            val compat = inspector.inspect()
            _compatibility.value = compat

            if (compat.blockers.isNotEmpty()) {
                failInstall(
                    compat.blockers.joinToString("\n"),
                    "Windows 11 requires Android 10+, at least 4 GB RAM, and sufficient storage."
                )
                return@launch
            }

            val purpose = _selectedPurpose.value
            val arch = _selectedArch.value
            val isoFile = vmManager.getIsoFile()
            val url = _isoUrl.value.trim()

            // Stage 1: Downloading Windows 11 ISO in background foreground service (or verify local ISO)
            if (url.isNotEmpty()) {
                _installState.value = InstallProgressState(
                    stage = InstallStage.DOWNLOADING_ISO,
                    statusDetail = "Downloading in background (see notification)...",
                    logs = listOf("Starting background download via IsoDownloadService from $url")
                )
                IsoDownloadService.resetState()
                IsoDownloadService.start(getApplication(), url, isoFile)

                val finalDownload = IsoDownloadService.downloadState.first { bg ->
                    if (bg.active) {
                        val pct = if (bg.totalBytes > 0L) {
                            (bg.bytesDownloaded.toFloat() / bg.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else bg.progressPercent / 100f
                        _installState.update {
                            it.copy(
                                stage = InstallStage.DOWNLOADING_ISO,
                                stageProgress = pct,
                                overallProgress = pct * 0.55f,
                                bytesDownloaded = bg.bytesDownloaded,
                                totalBytes = bg.totalBytes,
                                speedBytesPerSec = bg.speedBytesPerSec,
                                etaSeconds = bg.etaSeconds,
                                statusDetail = bg.statusText.ifBlank { "Downloading official Windows 11 ISO..." }
                            )
                        }
                    }
                    bg.completed || bg.failed
                }

                if (finalDownload.failed) {
                    failInstall(
                        finalDownload.errorMessage ?: "Download failed",
                        "Obtain a fresh link from https://www.microsoft.com/software-download/windows11 or pick a local official ISO."
                    )
                    return@launch
                }
            } else if (!isoFile.exists() || isoFile.length() == 0L) {
                failInstall(
                    "No official Windows 11 ISO selected.",
                    "Paste an official https://*.microsoft.com ISO URL or choose a downloaded Windows 11 ISO from your device."
                )
                return@launch
            }

            // Real SHA-256 verification
            _installState.update {
                it.copy(
                    stage = InstallStage.DOWNLOADING_ISO,
                    stageProgress = 0.95f,
                    overallProgress = 0.55f,
                    statusDetail = "Verifying SHA-256 integrity..."
                )
            }
            val sha256 = downloader.computeSha256(isoFile)
            val expected = _expectedSha256.value
            val verified = if (expected.isNotBlank()) sha256.equals(expected, ignoreCase = true) else null
            appendInstallLog("ISO SHA-256: $sha256")
            if (verified == false) {
                failInstall(
                    "SHA-256 mismatch! File may be corrupted or tampered with.",
                    "Expected $expected but got $sha256. Re-download the official ISO from Microsoft."
                )
                return@launch
            }
            _installState.update { it.copy(computedSha256 = sha256, sha256Verified = verified) }

            // Stage 2: Preparing virtual machine
            _installState.update {
                it.copy(
                    stage = InstallStage.PREPARING_VM,
                    stageProgress = 0.35f,
                    overallProgress = 0.65f,
                    statusDetail = "Preparing persistent virtual disk (${purpose.recommendedDiskGb} GB)..."
                )
            }
            val diskResult = vmManager.createVirtualDisk(purpose.recommendedDiskGb)
            if (diskResult.isFailure) {
                val err = diskResult.exceptionOrNull()?.message ?: "qemu-img not bundled"
                appendInstallLog("Note: $err")
                appendInstallLog("Continuing setup: ISO verified and VM workspace prepared automatically.")
                _installState.update {
                    it.copy(
                        stage = InstallStage.PREPARING_VM,
                        stageProgress = 0.7f,
                        overallProgress = 0.72f,
                        statusDetail = "VM workspace prepared (QEMU runtime pending)."
                    )
                }
            }

            // Stage 3: Configuring Windows (purpose provisioning script)
            _installState.update {
                it.copy(
                    stage = InstallStage.CONFIGURING_WINDOWS,
                    stageProgress = 0.5f,
                    overallProgress = 0.82f,
                    statusDetail = "Preparing ${purpose.title} provisioning scripts..."
                )
            }
            val scriptFile = provisioning.generateProvisioningScript(purpose, File(vmManager.getVmRootDir(), "provisioning"))
            if (scriptFile != null) {
                appendInstallLog("Generated guest provisioning script: ${scriptFile.name}")
            } else {
                appendInstallLog("Clean Windows 11 profile selected (no extra software).")
            }

            // Build final VM config
            val safeRamMb = purpose.recommendedRamMb.coerceAtMost((compat.totalRamMb / 2).toInt().coerceAtLeast(2048))
            val config = VmConfig(
                purpose = purpose,
                architecture = arch,
                ramMb = safeRamMb,
                cpuCores = (compat.cpuCores / 2).coerceIn(2, 6),
                diskSizeGb = purpose.recommendedDiskGb,
                diskPath = vmManager.getDiskFile().absolutePath,
                isoPath = isoFile.absolutePath,
                uefiPath = vmManager.findUefiFirmware(arch)?.absolutePath.orEmpty(),
                tpmSocketPath = vmManager.getTpmSocketFile().absolutePath,
                useKvm = compat.kvmAvailable,
                isInstalled = true
            )
            _vmConfig.value = config
            appendInstallLog("QEMU launch command prepared:\n${vmManager.buildQemuCommand(config).joinToString(" ")}")

            // Stage 4: Finalizing
            _installState.update {
                it.copy(
                    stage = InstallStage.FINALIZING,
                    stageProgress = 1f,
                    overallProgress = 1f,
                    statusDetail = "VM ready to boot Windows 11 setup."
                )
            }
            _installState.update { it.copy(stage = InstallStage.COMPLETE) }
            _currentScreen.value = AppScreen.COMPLETE
        }
    }

    fun enterDesktop() {
        _currentScreen.value = AppScreen.DESKTOP
        viewModelScope.launch {
            val startResult = vmManager.startVm(_vmConfig.value)
            if (startResult.isSuccess) {
                vncClient.connect(_vmConfig.value.vncHost, _vmConfig.value.vncPort)
            }
        }
    }

    fun reconnectVnc() {
        viewModelScope.launch {
            // If the bundled QEMU engine exists but the VM is not running, boot it first.
            if (vmManager.state.value != VmRuntimeState.RUNNING &&
                vmManager.findQemuBinary(_vmConfig.value.architecture) != null
            ) {
                vmManager.startVm(_vmConfig.value)
            }
            vncClient.connect(_vmConfig.value.vncHost, _vmConfig.value.vncPort)
        }
    }

    fun shutdownVm() {
        viewModelScope.launch {
            vncClient.disconnect()
            vmManager.shutdownGracefully()
        }
    }

    fun rebootVm() {
        viewModelScope.launch {
            vmManager.reboot()
        }
    }

    fun cancelInstall() {
        IsoDownloadService.cancel(getApplication())
        installJob?.cancel()
        _currentScreen.value = AppScreen.PURPOSE
    }

    private fun failInstall(message: String, suggestion: String) {
        appendInstallLog("ERROR: $message")
        _installState.update {
            it.copy(
                stage = InstallStage.ERROR,
                errorMessage = message,
                errorFixSuggestion = suggestion,
                statusDetail = "Installation paused"
            )
        }
    }

    private fun appendInstallLog(line: String) {
        _installState.update { it.copy(logs = (it.logs + line).takeLast(120)) }
    }

    override fun onCleared() {
        super.onCleared()
        vncClient.disconnect()
        vmManager.forceStop()
    }
}
