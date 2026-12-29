#!/usr/bin/env bash
# Fetches Termux-built QEMU / qemu-img / swtpm / EDK2-UEFI binaries and packs them
# into the APK so Project PC can boot Windows 11 without Termux.
#
# Layout produced:
#   app/src/main/jniLibs/arm64-v8a/libqemu-system-aarch64.so   (exec'd from nativeLibraryDir)
#   app/src/main/jniLibs/arm64-v8a/libqemu-img.so
#   app/src/main/jniLibs/arm64-v8a/libswtpm.so
#   app/src/main/assets/qemu-libs/<lib*.so>                    (LD_LIBRARY_PATH at runtime)
#   app/src/main/assets/firmware/<*.fd>                        (UEFI firmware)
#
# Android 10+ enforces W^X: only files in nativeLibraryDir (jniLibs) may be exec'd.
# Termux binaries are ELF executables linked against Bionic; we rewrite PT_INTERP
# to /system/bin/linker64 and expose their shared libraries via LD_LIBRARY_PATH.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JNI_DIR="$ROOT_DIR/app/src/main/jniLibs/arm64-v8a"
ASSETS_DIR="$ROOT_DIR/app/src/main/assets"
STAGING="$(mktemp -d)"
trap 'rm -rf "$STAGING"' EXIT

mkdir -p "$JNI_DIR" "$ASSETS_DIR/qemu-libs" "$ASSETS_DIR/firmware"

python3 - "$STAGING" "$JNI_DIR" "$ASSETS_DIR" <<'PYEOF'
import os, re, shutil, subprocess, sys, urllib.request

staging, jni_dir, assets_dir = sys.argv[1], sys.argv[2], sys.argv[3]
BASE = "https://packages.termux.dev/apt/termux-main"
INDEX = f"{BASE}/dists/stable/main/binary-aarch64/Packages"
ROOTS = ["qemu-system-aarch64-headless", "qemu-img", "swtpm", "edk2-aarch64"]

print("[qemu] downloading Termux package index...")
req = urllib.request.Request(INDEX, headers={"User-Agent": "project-pc-fetch"})
index_text = urllib.request.urlopen(req, timeout=120).read().decode("utf-8", "replace")

packages = {}
for block in index_text.split("\n\n"):
    pkg = fname = depends = ""
    for line in block.splitlines():
        if line.startswith("Package: "): pkg = line[9:]
        elif line.startswith("Filename: "): fname = line[10:]
        elif line.startswith("Depends: "): depends = line[9:]
    if pkg:
        packages[pkg] = (fname, depends)

# BFS dependency resolution (first alternative, version stripped)
selected = {}
queue = list(ROOTS)
while queue:
    name = queue.pop(0)
    if name in selected:
        continue
    entry = packages.get(name)
    if entry is None:
        print(f"[qemu] (skip missing package: {name})")
        continue
    selected[name] = entry
    for clause in entry[1].split(","):
        alt = re.split(r"\|", clause)[0].strip()
        alt = re.sub(r"\(.*?\)", "", alt).strip()
        if alt and alt not in selected:
            queue.append(alt)

print(f"[qemu] selected {len(selected)} packages: {', '.join(selected)}")

debs = os.path.join(staging, "debs")
os.makedirs(debs, exist_ok=True)

def fetch(url, dest):
    print(f"[qemu] GET {url}")
    req = urllib.request.Request(url, headers={"User-Agent": "project-pc-fetch"})
    with urllib.request.urlopen(req, timeout=300) as r, open(dest, "wb") as f:
        shutil.copyfileobj(r, f)

def extract_deb(deb_path, out_dir):
    members = subprocess.run(["ar", "t", deb_path], capture_output=True, text=True, check=True).stdout.split()
    data_tar = next((m for m in members if m.startswith("data.tar")), None)
    if not data_tar:
        raise SystemExit(f"no data.tar in {deb_path}")
    raw = subprocess.run(["ar", "p", deb_path, data_tar], capture_output=True, check=True).stdout
    tar_path = os.path.join(staging, "data.tar.bin")
    with open(tar_path, "wb") as f:
        f.write(raw)
    os.makedirs(out_dir, exist_ok=True)
    # tarfile handles xz/gz natively; zstd needs the system tar
    if data_tar.endswith((".zst", ".zstd")):
        subprocess.run(["tar", "--zstd", "-xf", tar_path, "-C", out_dir], check=True)
    else:
        import tarfile
        with tarfile.open(tar_path) as tf:
            tf.extractall(out_dir)

roots_dir = os.path.join(staging, "roots")
os.makedirs(roots_dir, exist_ok=True)
for name, (fname, _) in selected.items():
    deb = os.path.join(debs, os.path.basename(fname))
    if not os.path.exists(deb):
        fetch(f"{BASE}/{fname}", deb)
    extract_deb(deb, os.path.join(roots_dir, name))

PREFIX = "/data/data/com.termux/files/usr"

def find(root, *rel):
    p = os.path.join(root, PREFIX, *rel)
    return p if os.path.exists(p) else None

def patch_interp(path):
    """Rewrite PT_INTERP to /system/bin/linker64 (Termux interp does not exist here)."""
    with open(path, "rb") as f:
        data = bytearray(f.read())
    if data[:4] != b"\x7fELF":
        return
    e_phoff = int.from_bytes(data[0x20:0x28], "little")
    e_phentsize = int.from_bytes(data[0x36:0x38], "little")
    e_phnum = int.from_bytes(data[0x38:0x3a], "little")
    new_interp = b"/system/bin/linker64\x00"
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type = int.from_bytes(data[off:off + 4], "little")
        if p_type != 3:  # PT_INTERP
            continue
        p_offset = int.from_bytes(data[off + 8:off + 16], "little")
        p_filesz = int.from_bytes(data[off + 16:off + 24], "little")
        if p_filesz < len(new_interp):
            raise SystemExit(f"PT_INTERP too small in {path}")
        data[p_offset:p_offset + len(new_interp)] = new_interp
        for j in range(p_offset + len(new_interp), p_offset + p_filesz):
            data[j] = 0
        break
    with open(path, "wb") as f:
        f.write(data)
    print(f"[qemu] patched PT_INTERP: {os.path.basename(path)}")

# 1) Main executables -> jniLibs (Android extracts them to nativeLibraryDir = exec_type)
bin_map = {
    "qemu-system-aarch64": "libqemu-system-aarch64.so",
    "qemu-img": "libqemu-img.so",
    "swtpm": "libswtpm.so",
}
for root_name in selected:
    root = os.path.join(roots_dir, root_name)
    for src_name, dst_name in bin_map.items():
        src = find(root, "bin", src_name)
        if src and not os.path.exists(os.path.join(jni_dir, dst_name)):
            patch_interp(src)
            shutil.copy2(src, os.path.join(jni_dir, dst_name))
            print(f"[qemu] bundled {src_name} -> jniLibs/{dst_name}")

# 2) Shared libraries -> assets/qemu-libs (LD_LIBRARY_PATH at runtime)
lib_index = {}
for root_name in selected:
    root = os.path.join(roots_dir, root_name)
    lib_dir = os.path.join(root, PREFIX, "lib")
    if not os.path.isdir(lib_dir):
        continue
    for dirpath, _, files in os.walk(lib_dir):
        for fn in files:
            if fn.endswith(".so") or ".so." in fn:
                src = os.path.join(dirpath, fn)
                if os.path.islink(src):
                    real = os.path.realpath(src)
                    if os.path.exists(real):
                        src = real
                    else:
                        continue
                lib_index.setdefault(fn, src)  # first wins (version-sorted download order)
for fn, src in sorted(lib_index.items()):
    shutil.copy2(src, os.path.join(assets_dir, "qemu-libs", fn))
print(f"[qemu] bundled {len(lib_index)} shared libraries -> assets/qemu-libs")

# 3) UEFI firmware -> assets/firmware
fw_count = 0
for root_name in selected:
    root = os.path.join(roots_dir, root_name)
    share = os.path.join(root, PREFIX, "share")
    for dirpath, _, files in os.walk(share):
        for fn in files:
            if fn.endswith(".fd"):
                src = os.path.join(dirpath, fn)
                dst = os.path.join(assets_dir, "firmware", fn)
                shutil.copy2(src, dst)
                fw_count += 1
                print(f"[qemu] firmware {fn}")
                # app expects this well-known name
                if fn == "edk2-aarch64-code.fd":
                    shutil.copy2(src, os.path.join(assets_dir, "firmware", "QEMU_EFI.fd"))
print(f"[qemu] firmware files: {fw_count}")
print("[qemu] done.")
PYEOF

echo "[qemu] QEMU binaries are now embedded in the APK sources."
