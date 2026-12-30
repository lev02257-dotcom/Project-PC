# Project PC — Real Windows 11 for Android

**Project PC** is a native Android application (Kotlin + Jetpack Compose + Material 3) designed to install and run **real Microsoft Windows 11** on Android via **QEMU**, **UEFI (AAVMF / OVMF)**, **TPM 2.0 (`swtpm`)**, and a real **RFB/VNC framebuffer client**.

> **No fake Windows.** This app does **not** render an HTML mockup, web page, or simulated desktop. When QEMU is running, the `Enter Desktop` screen connects directly to QEMU's live VNC display (`127.0.0.1:5900`). If the device lacks required binaries or hardware support, the app reports the exact limitation honestly.

---

## Key Features

- **Windows 11 Fluent-inspired UI** — light & dark themes, rounded corners, smooth Compose transitions, Windows Blue palette.
- **Setup Wizard Flow**:
  1. **Welcome** — *"Hello! Let's start set up your PC!"* with real device compatibility check badge and `Start` button.
  2. **Purpose Selection** — *"What will you do with the PC?"*:
     - **For work** — generates `provision-work.ps1` (Visual Studio Code, OpenCode, Git, Node.js LTS via official `winget` inside the guest VM).
     - **For gaming** — generates `provision-gaming.ps1` (DirectX, VC++ redistributables, High Performance power plan inside the guest VM only — never modifies Android).
     - **Basically Windows** — clean Windows 11 installation with no extra packages.
  3. **Installation** — *"Installing Windows 11..."* with real byte-level download progress, speed, ETA, SHA-256 verification, stage checklist, live diagnostic log, and actionable error messages.
  4. **Complete** — *"Done! Windows 11 successfully installed!"* with `Enter Desktop` button.
  5. **Desktop (VNC)** — real RFB 3.8 client displaying QEMU's framebuffer with touch-to-mouse (tap = left click, long press = right click, drag = move), soft keyboard button, Bluetooth/USB hardware keyboard forwarding, fullscreen immersive mode, and QMP ACPI Shutdown / Restart.
- **Official Microsoft ISO Only** — `IsoDownloadManager` strictly enforces `https://*.microsoft.com` URLs or user-selected local official ISOs via Android Storage Access Framework, with HTTP `Range` resume and SHA-256 verification.
- **Persistent Virtual Disk** — `qcow2` disk stored in app-specific persistent storage (`Android/data/com.projectpc.app/files/vms/win11-main/win11.qcow2`).

---

## Technical Architecture & Honest Limitations

Running real Windows 11 on Android requires:
- **Android 10 (API 29) or higher**
- **ARM64 (`arm64-v8a`)** recommended (x86_64 also supported via TCG)
- **RAM**: minimum 4 GB host RAM (8 GB+ recommended)
- **Storage**: ~64 GB free recommended for a full Windows 11 disk image
- **QEMU + `swtpm` + UEFI firmware**:
  - `qemu-system-aarch64` (or `qemu-system-x86_64`)
  - `qemu-img`
  - `swtpm` (TPM 2.0 emulator required by Windows 11)
  - `QEMU_EFI.fd` / `AAVMF_CODE.fd` (for ARM64) or `OVMF_CODE.fd` (for x86_64)
- **Hardware Acceleration (KVM)**: On stock non-rooted Android devices, `/dev/kvm` is normally blocked by kernel/SELinux policy, so QEMU falls back to multi-threaded software emulation (`-accel tcg,thread=multi`), which is significantly slower than native KVM.

---

## How to Build the APK

### Option 1: GitHub Actions (Automatic)
This repository includes `.github/workflows/android-build.yml`. Every push builds the debug APK on `ubuntu-latest` with JDK 17 and Gradle 8.7 and uploads it as the **`ProjectPC-debug-apk`** artifact under the **Actions** tab.

### Option 2: Local Build (Android Studio / CLI)
1. Install **Android Studio** (or JDK 17 + Android SDK 34 + Gradle 8.7).
2. Open the repository folder in Android Studio.
3. Run:
   ```bash
   gradle assembleDebug
   ```
4. Install `app/build/outputs/apk/debug/app-debug.apk` on your Android device.

---

## How to Bundle QEMU / UEFI / swtpm

`scripts/fetch-qemu-binaries.sh` downloads Termux-built ARM64 binaries (QEMU, qemu-img, swtpm, UEFI firmware) and packs them into the APK. It runs automatically in the GitHub Actions workflow, so released APKs boot Windows 11 **without Termux or any external setup**.

Binaries are placed where `HardwareInspector` and `QemuVmManager` find them:
- `app/src/main/jniLibs/arm64-v8a/` — `libqemu-system-aarch64.so`, `libqemu-img.so`, `libswtpm.so` (exec'd directly from `nativeLibraryDir`)
- `app/src/main/assets/qemu-libs/` — shared libraries exposed via `LD_LIBRARY_PATH`
- `app/src/main/assets/firmware/` — `QEMU_EFI.fd` UEFI firmware

To run the script locally:
```bash
./scripts/fetch-qemu-binaries.sh
gradle assembleDebug
```
