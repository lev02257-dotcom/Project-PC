package com.projectpc.app.vm

import android.content.Context
import com.projectpc.app.model.TargetArchitecture
import com.projectpc.app.model.VmConfig
import com.projectpc.app.model.VmRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.Socket

class QemuVmManager(private val context: Context) {

    private val _state = MutableStateFlow(VmRuntimeState.STOPPED)
    val state: StateFlow<VmRuntimeState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private var qemuProcess: Process? = null
    private var swtpmProcess: Process? = null

    /**
     * Extracts the bundled Termux-built QEMU shared libraries and UEFI firmware from
     * APK assets into app-private storage. Termux is not required: the QEMU binaries
     * shipped in jniLibs (nativeLibraryDir = exec_type) are executed directly and the
     * libraries are exposed through LD_LIBRARY_PATH.
     */
    fun prepareBundledAssets(): Boolean {
        val libsDir = File(context.filesDir, "qemu-libs").also { it.mkdirs() }
        val firmwareDir = File(context.filesDir, "firmware").also { it.mkdirs() }
        var libCount = 0
        var fwCount = 0
        try {
            context.assets.list("qemu-libs")?.forEach { name ->
                if (name.endsWith(".so") || ".so." in name) {
                    context.assets.open("qemu-libs/$name").use { input ->
                        FileOutputStream(File(libsDir, name)).use { output -> input.copyTo(output) }
                    }
                    libCount++
                }
            }
            context.assets.list("firmware")?.forEach { name ->
                if (name.endsWith(".fd")) {
                    context.assets.open("firmware/$name").use { input ->
                        FileOutputStream(File(firmwareDir, name)).use { output -> input.copyTo(output) }
                    }
                    fwCount++
                }
            }
        } catch (e: Exception) {
            appendLog("Asset extraction failed: ${e.message}")
            return false
        }
        if (libCount > 0) appendLog("Extracted $libCount QEMU shared libraries")
        if (fwCount > 0) appendLog("Extracted $fwCount UEFI firmware files")
        return true
    }

    /** LD_LIBRARY_PATH pointing at the extracted bundled libraries (for qemu/swtpm). */
    private fun bundledLibsDir(): File = File(context.filesDir, "qemu-libs")

    fun getVmRootDir(): File {
        val base = context.getExternalFilesDir("vms") ?: File(context.filesDir, "vms")
        return File(base, "win11-main").also { it.mkdirs() }
    }

    fun getDiskFile(): File = File(getVmRootDir(), "win11.qcow2")

    fun getIsoFile(): File = File(getVmRootDir(), "windows11.iso")

    fun getTpmDir(): File = File(getVmRootDir(), "tpm").also { it.mkdirs() }

    fun getTpmSocketFile(): File = File(getTpmDir(), "swtpm-sock")

    fun findQemuBinary(arch: TargetArchitecture): File? {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val name = arch.qemuBinary
        val candidates = listOf(
            "$nativeLibDir/lib$name.so",
            "${context.filesDir}/bin/$name",
            "/data/data/com.termux/files/usr/bin/$name"
        )
        return candidates.map(::File).firstOrNull { it.exists() && it.canExecute() }
    }

    fun findQemuImgBinary(): File? {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val candidates = listOf(
            "$nativeLibDir/libqemu-img.so",
            "${context.filesDir}/bin/qemu-img",
            "/data/data/com.termux/files/usr/bin/qemu-img"
        )
        return candidates.map(::File).firstOrNull { it.exists() && it.canExecute() }
    }

    fun findSwtpmBinary(): File? {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val candidates = listOf(
            "$nativeLibDir/libswtpm.so",
            "${context.filesDir}/bin/swtpm",
            "/data/data/com.termux/files/usr/bin/swtpm"
        )
        return candidates.map(::File).firstOrNull { it.exists() && it.canExecute() }
    }

    fun findUefiFirmware(arch: TargetArchitecture): File? {
        val candidates = when (arch) {
            TargetArchitecture.ARM64 -> listOf(
                "${context.filesDir}/firmware/QEMU_EFI.fd",
                "${context.filesDir}/firmware/edk2-aarch64-code.fd",
                "${context.filesDir}/firmware/AAVMF_CODE.fd",
                "${context.getExternalFilesDir("firmware")}/QEMU_EFI.fd",
                "/data/data/com.termux/files/usr/share/AAVMF/AAVMF_CODE.fd",
                "/data/data/com.termux/files/usr/share/qemu/edk2-aarch64-code.fd"
            )
            TargetArchitecture.X86_64 -> listOf(
                "${context.filesDir}/firmware/OVMF_CODE.fd",
                "${context.getExternalFilesDir("firmware")}/OVMF_CODE.fd",
                "/data/data/com.termux/files/usr/share/OVMF/OVMF_CODE.fd"
            )
        }
        return candidates.map(::File).firstOrNull { it.exists() && it.canRead() }
    }

    suspend fun createVirtualDisk(diskSizeGb: Int): Result<File> = withContext(Dispatchers.IO) {
        val diskFile = getDiskFile()
        if (diskFile.exists() && diskFile.length() > 0L) {
            appendLog("Existing virtual disk found: ${diskFile.absolutePath}")
            return@withContext Result.success(diskFile)
        }

        val qemuImg = findQemuImgBinary()
        if (qemuImg == null) {
            return@withContext Result.failure(
                IllegalStateException("qemu-img binary not found. Bundle or install QEMU tools to create qcow2 disks.")
            )
        }

        try {
            val cmd = listOf(qemuImg.absolutePath, "create", "-f", "qcow2", diskFile.absolutePath, "${diskSizeGb}G")
            appendLog("Running: ${cmd.joinToString(" ")}")
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.environment()["LD_LIBRARY_PATH"] = bundledLibsDir().absolutePath
            val proc = pb.start()
            val output = BufferedReader(InputStreamReader(proc.inputStream)).readText()
            val exit = proc.waitFor()
            if (output.isNotBlank()) appendLog(output.trim())
            if (exit != 0) {
                return@withContext Result.failure(IllegalStateException("qemu-img exited with code $exit"))
            }
            Result.success(diskFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun buildQemuCommand(config: VmConfig): List<String> {
        val qemuBin = findQemuBinary(config.architecture)?.absolutePath ?: config.architecture.qemuBinary
        val uefiPath = config.uefiPath.ifBlank { findUefiFirmware(config.architecture)?.absolutePath ?: "QEMU_EFI.fd" }
        val diskPath = config.diskPath.ifBlank { getDiskFile().absolutePath }
        val tpmSocket = config.tpmSocketPath.ifBlank { getTpmSocketFile().absolutePath }

        val args = mutableListOf(qemuBin)
        when (config.architecture) {
            TargetArchitecture.ARM64 -> {
                args += listOf("-machine", "virt,gic-version=3")
                if (config.useKvm) {
                    args += listOf("-accel", "kvm", "-cpu", "host")
                } else {
                    args += listOf("-accel", "tcg,thread=multi", "-cpu", "cortex-a76")
                }
            }
            TargetArchitecture.X86_64 -> {
                args += listOf("-machine", "q35")
                if (config.useKvm) {
                    args += listOf("-accel", "kvm", "-cpu", "host")
                } else {
                    args += listOf("-accel", "tcg,thread=multi", "-cpu", "qemu64,+ssse3,+sse4.1,+sse4.2,+popcnt")
                }
            }
        }

        args += listOf(
            "-smp", "${config.cpuCores}",
            "-m", "${config.ramMb}",
            "-bios", uefiPath,
            "-drive", "file=$diskPath,format=qcow2,if=virtio",
            "-device", "qemu-xhci",
            "-device", "usb-kbd",
            "-device", "usb-tablet",
            "-device", "ramfb",
            "-netdev", "user,id=net0",
            "-device", "virtio-net-pci,netdev=net0",
            "-chardev", "socket,id=chrtpm,path=$tpmSocket",
            "-tpmdev", "emulator,id=tpm0,chardev=chrtpm",
            "-device", if (config.architecture == TargetArchitecture.ARM64) "tpm-tis-device,tpmdev=tpm0" else "tpm-crb,tpmdev=tpm0",
            "-vnc", "${config.vncHost}:${config.vncPort - 5900}",
            "-qmp", "tcp:127.0.0.1:4444,server,nowait"
        )

        if (config.isoPath.isNotBlank() && File(config.isoPath).exists()) {
            args += listOf("-cdrom", config.isoPath, "-boot", "d")
        } else {
            args += listOf("-boot", "c")
        }

        return args
    }

    suspend fun startVm(config: VmConfig): Result<Unit> = withContext(Dispatchers.IO) {
        if (_state.value == VmRuntimeState.RUNNING) return@withContext Result.success(Unit)
        _state.value = VmRuntimeState.STARTING

        prepareBundledAssets()

        val qemuBin = findQemuBinary(config.architecture)
        if (qemuBin == null) {
            val msg = "QEMU binary (${config.architecture.qemuBinary}) is not installed on this device."
            if (_logs.value.lastOrNull() != msg) appendLog(msg)
            _state.value = VmRuntimeState.ERROR
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val swtpmBin = findSwtpmBinary()
        if (swtpmBin != null) {
            try {
                val tpmDir = getTpmDir()
                val sock = getTpmSocketFile()
                if (sock.exists()) sock.delete()
                val swtpmCmd = listOf(
                    swtpmBin.absolutePath, "socket",
                    "--tpmstate", "dir=${tpmDir.absolutePath}",
                    "--ctrl", "type=unixio,path=${sock.absolutePath}",
                    "--tpm2", "--log", "level=1"
                )
                appendLog("Starting swtpm TPM 2.0: ${swtpmCmd.joinToString(" ")}")
                val swtpmPb = ProcessBuilder(swtpmCmd).redirectErrorStream(true)
                swtpmPb.environment()["LD_LIBRARY_PATH"] = bundledLibsDir().absolutePath
                swtpmProcess = swtpmPb.start()
            } catch (e: Exception) {
                appendLog("swtpm failed to start: ${e.message}")
            }
        } else {
            appendLog("Warning: swtpm not found. Windows 11 setup requires TPM 2.0.")
        }

        return@withContext try {
            val cmd = buildQemuCommand(config)
            appendLog("Starting QEMU: ${cmd.joinToString(" ")}")
            val qemuPb = ProcessBuilder(cmd).redirectErrorStream(true)
            qemuPb.environment()["LD_LIBRARY_PATH"] = bundledLibsDir().absolutePath
            val proc = qemuPb.start()
            qemuProcess = proc
            _state.value = VmRuntimeState.RUNNING

            Thread {
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        line?.let { appendLog(it) }
                    }
                }
                val code = proc.waitFor()
                appendLog("QEMU exited with code $code")
                _state.value = VmRuntimeState.STOPPED
            }.start()

            Result.success(Unit)
        } catch (e: Exception) {
            appendLog("Failed to start QEMU: ${e.message}")
            _state.value = VmRuntimeState.ERROR
            Result.failure(e)
        }
    }

    suspend fun sendQmpCommand(executeCommand: String): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            Socket("127.0.0.1", 4444).use { socket ->
                val out = socket.getOutputStream()
                val greeting = socket.getInputStream().bufferedReader().readLine()
                appendLog("QMP connected: $greeting")
                out.write("{\"execute\":\"qmp_capabilities\"}\r\n".toByteArray())
                out.flush()
                out.write("{\"execute\":\"$executeCommand\"}\r\n".toByteArray())
                out.flush()
            }
            true
        } catch (e: Exception) {
            appendLog("QMP command '$executeCommand' failed: ${e.message}")
            false
        }
    }

    suspend fun shutdownGracefully() {
        _state.value = VmRuntimeState.STOPPING
        val sent = sendQmpCommand("system_powerdown")
        if (!sent) forceStop()
    }

    suspend fun reboot() {
        sendQmpCommand("system_reset")
    }

    fun forceStop() {
        qemuProcess?.destroy()
        qemuProcess = null
        swtpmProcess?.destroy()
        swtpmProcess = null
        _state.value = VmRuntimeState.STOPPED
        appendLog("VM stopped.")
    }

    private fun appendLog(line: String) {
        _logs.value = (_logs.value + line).takeLast(120)
    }
}
