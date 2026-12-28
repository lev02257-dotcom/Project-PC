package com.projectpc.app.model

enum class PcPurpose(
    val title: String,
    val description: String,
    val recommendedRamMb: Int,
    val recommendedDiskGb: Int,
    val includedPackages: List<String>
) {
    WORK(
        title = "For work",
        description = "Perfect for productivity, programming and development.",
        recommendedRamMb = 4096,
        recommendedDiskGb = 64,
        includedPackages = listOf(
            "Microsoft.VisualStudioCode",
            "SST.opencode",
            "Git.Git",
            "OpenJS.NodeJS.LTS"
        )
    ),
    GAMING(
        title = "For gaming",
        description = "Optimized for gaming and entertainment.",
        recommendedRamMb = 6144,
        recommendedDiskGb = 80,
        includedPackages = listOf(
            "Microsoft.DirectX",
            "Microsoft.VCRedist.2015+.x64",
            "Microsoft.VCRedist.2015+.arm64"
        )
    ),
    BASIC(
        title = "Basically Windows",
        description = "Just a clean Windows 11 installation.",
        recommendedRamMb = 4096,
        recommendedDiskGb = 64,
        includedPackages = emptyList()
    )
}

enum class TargetArchitecture(val label: String, val qemuBinary: String) {
    ARM64("ARM64 (Recommended)", "qemu-system-aarch64"),
    X86_64("x86_64 (TCG Emulation)", "qemu-system-x86_64")
}

enum class CompatibilityLevel {
    COMPATIBLE,
    LIMITED,
    INCOMPATIBLE
}

data class DeviceCompatibility(
    val androidVersion: String,
    val sdkInt: Int,
    val primaryAbi: String,
    val isArm64: Boolean,
    val cpuCores: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageGb: Long,
    val kvmAvailable: Boolean,
    val kvmDevicePath: String,
    val qemuBinaryPresent: Boolean,
    val swtpmPresent: Boolean,
    val uefiFirmwarePresent: Boolean,
    val level: CompatibilityLevel,
    val warnings: List<String>,
    val blockers: List<String>
)

enum class InstallStage(val label: String) {
    IDLE("Waiting to start"),
    DOWNLOADING_ISO("Downloading Windows 11"),
    PREPARING_VM("Preparing virtual machine"),
    CONFIGURING_WINDOWS("Configuring Windows"),
    FINALIZING("Finalizing installation"),
    COMPLETE("Done"),
    ERROR("Error")
}

data class InstallProgressState(
    val stage: InstallStage = InstallStage.IDLE,
    val stageProgress: Float = 0f,
    val overallProgress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val statusDetail: String = "",
    val sha256Verified: Boolean? = null,
    val computedSha256: String? = null,
    val errorMessage: String? = null,
    val errorFixSuggestion: String? = null,
    val logs: List<String> = emptyList()
)

data class VmConfig(
    val id: String = "win11-main",
    val name: String = "Windows 11 PC",
    val purpose: PcPurpose = PcPurpose.BASIC,
    val architecture: TargetArchitecture = TargetArchitecture.ARM64,
    val ramMb: Int = 4096,
    val cpuCores: Int = 4,
    val diskSizeGb: Int = 64,
    val diskPath: String = "",
    val isoPath: String = "",
    val uefiPath: String = "",
    val tpmSocketPath: String = "",
    val vncHost: String = "127.0.0.1",
    val vncPort: Int = 5900,
    val useKvm: Boolean = false,
    val resolutionWidth: Int = 1280,
    val resolutionHeight: Int = 720,
    val isInstalled: Boolean = false
)

enum class VmRuntimeState {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    ERROR
}

enum class AppScreen {
    WELCOME,
    PURPOSE,
    INSTALL,
    COMPLETE,
    DESKTOP
}
