package com.projectpc.app.vm

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast

object TermuxLauncher {
    const val TERMUX_PACKAGE = "com.termux"
    private const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
    private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"

    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"

    fun isTermuxInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun installQemuInTermux(context: Context) {
        val script = "pkg update -y && pkg install -y qemu-system-aarch64-headless qemu-utils && (pkg install -y swtpm || true) && echo 'Project PC: QEMU installed! Return to Project PC and tap Start VM.'"
        sendShellCommand(context, script, background = false)
    }

    /**
     * One-time grant of shared-storage access inside Termux.
     * Required so Termux can read `Download/ProjectPC/ProjectPC-windows11.iso`.
     */
    fun grantTermuxStorage(context: Context) {
        sendShellCommand(context, "termux-setup-storage", background = false)
    }

    /**
     * Boots Windows 11 inside Termux using **Termux's own private storage**.
     *
     * Android 11+ forbids Termux from touching `/storage/emulated/0/Android/data/<other package>`,
     * so the qcow2 disk and the TPM state live in Termux's home directory and the ISO is read
     * from shared storage (`Download/ProjectPC/ProjectPC-windows11.iso`), exported by Project PC.
     */
    fun startWindowsVmInTermux(
        context: Context,
        isoPath: String,
        ramMb: Int = 4096,
        cpuCores: Int = 4
    ) {
        val home = "/data/data/com.termux/files/home"
        val vmDir = "$home/win11"
        val disk = "$vmDir/win11.qcow2"
        val tpmDir = "$vmDir/tpm"
        val firmwareDir = "/data/data/com.termux/files/usr/share/qemu"
        val aavmfDir = "/data/data/com.termux/files/usr/share/AAVMF"

        val d = "${'$'}"
        val script = """
            set -e
            mkdir -p '$vmDir' '$tpmDir'
            ISO=""
            for CAND in /sdcard/Download/ProjectPC/ProjectPC-windows11.iso /sdcard/Download/ProjectPC-windows11.iso /sdcard/Download/windows11.iso; do
              if [ -f "${d}CAND" ]; then ISO="${d}CAND"; break; fi
            done
            if [ -z "${d}ISO" ]; then
              echo "Project PC: Windows 11 ISO not found in shared storage."
              echo "In Project PC tap 'Export ISO' first (or run 'termux-setup-storage')."
              exit 1
            fi
            if [ ! -f '$disk' ]; then qemu-img create -f qcow2 '$disk' 64G; fi
            EFI=""
            for CAND in '$firmwareDir/edk2-aarch64-code.fd' '$aavmfDir/AAVMF_CODE.fd'; do
              if [ -f "${d}CAND" ]; then EFI="${d}CAND"; break; fi
            done
            if [ -z "${d}EFI" ]; then echo "Project PC: ARM64 UEFI firmware not found in Termux."; exit 1; fi
            TPM_ARGS=""
            if command -v swtpm >/dev/null 2>&1; then
              rm -f '$tpmDir/swtpm-sock'
              swtpm socket --tpmstate dir='$tpmDir' --ctrl type=unixio,path='$tpmDir/swtpm-sock' --tpm2 --daemon
              TPM_ARGS="-chardev socket,id=chrtpm,path=$tpmDir/swtpm-sock -tpmdev emulator,id=tpm0,chardev=chrtpm -device tpm-tis-device,tpmdev=tpm0"
            fi
            echo "Project PC: booting Windows 11 (VNC on 127.0.0.1:5900)"
            qemu-system-aarch64 -name "Project PC - Windows 11" -machine virt,gic-version=3 -accel tcg,thread=multi -cpu cortex-a76 -smp $cpuCores -m $ramMb -bios "${d}EFI" -drive file='$disk',format=qcow2,if=virtio,cache=writeback -cdrom "${d}ISO" -boot d -device qemu-xhci -device usb-kbd -device usb-tablet -device virtio-gpu-pci -netdev user,id=net0 -device virtio-net-pci,netdev=net0 ${d}TPM_ARGS -vnc 127.0.0.1:0 -qmp tcp:127.0.0.1:4444,server,nowait
        """.trimIndent()
        sendShellCommand(context, script, background = false)
    }

    private fun sendShellCommand(context: Context, command: String, background: Boolean) {
        if (!isTermuxInstalled(context)) {
            Toast.makeText(
                context,
                "Termux is not installed. Install Termux from F-Droid or GitHub first.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val intent = Intent(RUN_COMMAND_ACTION).apply {
            setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
            putExtra(EXTRA_COMMAND_PATH, "/data/data/com.termux/files/usr/bin/bash")
            putExtra(EXTRA_ARGUMENTS, arrayOf("-lc", command))
            putExtra(EXTRA_WORKDIR, "/data/data/com.termux/files/home")
            putExtra(EXTRA_BACKGROUND, background)
        }

        try {
            context.startService(intent)
            Toast.makeText(context, "Sent command to Termux", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(
                context,
                "Enable 'Allow External Apps' in Termux settings (~/.termux/termux.properties): ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
