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

    fun startWindowsVmInTermux(
        context: Context,
        isoPath: String,
        diskPath: String,
        tpmDir: String,
        ramMb: Int = 4096,
        cpuCores: Int = 4
    ) {
        val script = buildString {
            append("mkdir -p \"\$(dirname '$diskPath')\" '$tpmDir' && ")
            append("if [ ! -f '$diskPath' ]; then qemu-img create -f qcow2 '$diskPath' 64G; fi && ")
            append("EFI=\$(ls /data/data/com.termux/files/usr/share/qemu/edk2-aarch64-code.fd /data/data/com.termux/files/usr/share/AAVMF/AAVMF_CODE.fd 2>/dev/null | head -n1) && ")
            append("TPM_ARGS='' && ")
            append("if command -v swtpm >/dev/null 2>&1; then rm -f '$tpmDir/swtpm-sock' && swtpm socket --tpmstate dir='$tpmDir' --ctrl type=unixio,path='$tpmDir/swtpm-sock' --tpm2 --daemon && TPM_ARGS=\"-chardev socket,id=chrtpm,path='$tpmDir/swtpm-sock' -tpmdev emulator,id=tpm0,chardev=chrtpm -device tpm-tis-device,tpmdev=tpm0\"; fi && ")
            append("qemu-system-aarch64 ")
            append("-machine virt,gic-version=3 -accel tcg,thread=multi -cpu cortex-a76 ")
            append("-smp $cpuCores -m $ramMb ")
            append("-bios \"\$EFI\" ")
            append("-drive file='$diskPath',format=qcow2,if=virtio ")
            if (isoPath.isNotBlank()) {
                append("-cdrom '$isoPath' -boot d ")
            } else {
                append("-boot c ")
            }
            append("-device qemu-xhci -device usb-kbd -device usb-tablet -device ramfb ")
            append("-netdev user,id=net0 -device virtio-net-pci,netdev=net0 ")
            append("\$TPM_ARGS ")
            append("-vnc 127.0.0.1:0 -qmp tcp:127.0.0.1:4444,server,nowait")
        }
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
