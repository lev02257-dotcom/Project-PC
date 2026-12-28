package com.projectpc.app.system

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.projectpc.app.model.CompatibilityLevel
import com.projectpc.app.model.DeviceCompatibility
import java.io.File

class HardwareInspector(private val context: Context) {

    fun inspect(): DeviceCompatibility {
        val sdkInt = Build.VERSION.SDK_INT
        val androidVersion = "Android ${Build.VERSION.RELEASE} (API $sdkInt)"
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val isArm64 = Build.SUPPORTED_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) }
        val cpuCores = Runtime.getRuntime().availableProcessors()

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availableRamMb = memInfo.availMem / (1024L * 1024L)

        val storageDir = context.getExternalFilesDir(null) ?: context.filesDir
        val statFs = StatFs(storageDir.absolutePath)
        val freeStorageGb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024L * 1024L * 1024L)

        val kvmFile = File("/dev/kvm")
        val kvmAvailable = kvmFile.exists() && kvmFile.canRead() && kvmFile.canWrite()

        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val qemuBin = findExecutable(
            listOf(
                "$nativeLibDir/libqemu-system-aarch64.so",
                "$nativeLibDir/libqemu-system-x86_64.so",
                "${context.filesDir}/bin/qemu-system-aarch64",
                "/data/data/com.termux/files/usr/bin/qemu-system-aarch64"
            )
        )
        val swtpmBin = findExecutable(
            listOf(
                "$nativeLibDir/libswtpm.so",
                "${context.filesDir}/bin/swtpm",
                "/data/data/com.termux/files/usr/bin/swtpm"
            )
        )
        val uefiFile = findExistingFile(
            listOf(
                "${context.filesDir}/firmware/QEMU_EFI.fd",
                "${context.getExternalFilesDir("firmware")}/QEMU_EFI.fd",
                "/data/data/com.termux/files/usr/share/AAVMF/AAVMF_CODE.fd"
            )
        )

        val warnings = mutableListOf<String>()
        val blockers = mutableListOf<String>()

        if (sdkInt < Build.VERSION_CODES.Q) {
            blockers += "Android 10 (API 29) or newer is required."
        }
        if (!isArm64) {
            warnings += "Device is not ARM64 ($primaryAbi). Windows 11 requires ARM64 or x86_64."
        }
        if (totalRamMb < 4096) {
            blockers += "At least 4 GB device RAM is required (detected ${totalRamMb} MB)."
        } else if (totalRamMb < 6144) {
            warnings += "Windows 11 runs tightly on ${totalRamMb} MB RAM. 8 GB+ is recommended."
        }
        if (freeStorageGb < 20) {
            warnings += "Low free storage (${freeStorageGb} GB). Full Windows 11 install needs ~64 GB free."
        }
        if (!kvmAvailable) {
            warnings += "/dev/kvm is not accessible. Software emulation (TCG) will be used and is significantly slower than hardware virtualization."
        }
        if (qemuBin == null) {
            warnings += "QEMU runtime binary is not yet installed in this app. Install QEMU (see README) to boot the VM."
        }
        if (swtpmBin == null) {
            warnings += "swtpm (TPM 2.0 emulator) was not found. Windows 11 requires TPM 2.0."
        }
        if (uefiFile == null) {
            warnings += "UEFI firmware (QEMU_EFI.fd / AAVMF_CODE.fd) not found yet."
        }

        val level = when {
            blockers.isNotEmpty() -> CompatibilityLevel.INCOMPATIBLE
            warnings.isNotEmpty() -> CompatibilityLevel.LIMITED
            else -> CompatibilityLevel.COMPATIBLE
        }

        return DeviceCompatibility(
            androidVersion = androidVersion,
            sdkInt = sdkInt,
            primaryAbi = primaryAbi,
            isArm64 = isArm64,
            cpuCores = cpuCores,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            freeStorageGb = freeStorageGb,
            kvmAvailable = kvmAvailable,
            kvmDevicePath = kvmFile.absolutePath,
            qemuBinaryPresent = qemuBin != null,
            swtpmPresent = swtpmBin != null,
            uefiFirmwarePresent = uefiFile != null,
            level = level,
            warnings = warnings,
            blockers = blockers
        )
    }

    private fun findExecutable(paths: List<String>): File? =
        paths.map(::File).firstOrNull { it.exists() && it.canExecute() }

    private fun findExistingFile(paths: List<String>): File? =
        paths.map(::File).firstOrNull { it.exists() && it.canRead() }
}
