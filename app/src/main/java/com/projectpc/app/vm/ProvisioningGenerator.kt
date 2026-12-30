package com.projectpc.app.vm

import com.projectpc.app.model.PcPurpose
import java.io.File

class ProvisioningGenerator {

    fun generateProvisioningScript(purpose: PcPurpose, outputDir: File): File? {
        outputDir.mkdirs()
        return when (purpose) {
            PcPurpose.WORK -> {
                val file = File(outputDir, "provision-work.ps1")
                file.writeText(
                    """
                    # Project PC - Work & Development Provisioning Script
                    # Runs inside Windows 11 guest VM via winget (never modifies Android host)
                    Write-Host "Configuring Windows 11 for Work & Development..."

                    ${'$'}packages = @(
                        "Microsoft.VisualStudioCode",
                        "SST.opencode",
                        "Git.Git",
                        "OpenJS.NodeJS.LTS"
                    )

                    foreach (${'$'}pkg in ${'$'}packages) {
                        Write-Host "Installing ${'$'}pkg..."
                        winget install --id ${'$'}pkg -e --accept-source-agreements --accept-package-agreements --silent
                    }

                    Write-Host "Work environment setup complete."
                    """.trimIndent()
                )
                file
            }

            PcPurpose.GAMING -> {
                val file = File(outputDir, "provision-gaming.ps1")
                file.writeText(
                    """
                    # Project PC - Gaming Provisioning Script
                    # Runs inside Windows 11 guest VM only (safe, never installs Windows drivers on Android)
                    Write-Host "Configuring Windows 11 gaming components..."

                    ${'$'}packages = @(
                        "Microsoft.DirectX",
                        "Microsoft.VCRedist.2015+.x64",
                        "Microsoft.VCRedist.2015+.arm64"
                    )

                    foreach (${'$'}pkg in ${'$'}packages) {
                        Write-Host "Installing ${'$'}pkg..."
                        winget install --id ${'$'}pkg -e --accept-source-agreements --accept-package-agreements --silent
                    }

                    # Power plan: High performance inside Windows guest
                    powercfg /setactive SCHEME_MIN
                    Write-Host "Gaming component setup complete."
                    """.trimIndent()
                )
                file
            }

            PcPurpose.BASIC -> null
        }
    }
}
