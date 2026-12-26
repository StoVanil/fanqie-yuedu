#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJ_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
RUST_DIR="${PROJ_ROOT}/rust"
JNILIBS_DIR="${PROJ_ROOT}/app/src/main/jniLibs"
OUT_KOTLIN_DIR="${PROJ_ROOT}/app/src/main/java"

# Locate Android NDK
NDK_DIR="${ANDROID_NDK_HOME:-}"
if [[ -z "${NDK_DIR}" ]]; then
    if [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/ndk/28.2.13676358" ]]; then
        NDK_DIR="${ANDROID_HOME}/ndk/28.2.13676358"
    elif [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/ndk" ]]; then
        NDK_DIR="$(find "${ANDROID_HOME}/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
    fi
fi

if [[ -z "${NDK_DIR}" || ! -d "${NDK_DIR}" ]]; then
    echo "ERROR: Android NDK directory not found." >&2
    exit 1
fi

NDK_BIN="${NDK_DIR}/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [[ ! -d "${NDK_BIN}" ]]; then
    echo "ERROR: NDK LLVM bin directory not found: ${NDK_BIN}" >&2
    exit 1
fi

echo "Using NDK: ${NDK_DIR}"
export PATH="${NDK_BIN}:${PATH}"

build_abi() {
    local abi="$1"
    local target="$2"
    local clang_prefix="$3"
    local env_upper="$4"
    local env_lower="$5"
    local align_16k="$6"

    echo "=== Building reader-core for ${abi} (${target}) ==="
    export "CARGO_TARGET_${env_upper}_LINKER=${NDK_BIN}/${clang_prefix}-clang"
    export "CC_${env_lower}=${NDK_BIN}/${clang_prefix}-clang"
    export "CXX_${env_lower}=${NDK_BIN}/${clang_prefix}-clang++"
    export "AR_${env_lower}=${NDK_BIN}/llvm-ar"
    export "RANLIB_${env_lower}=${NDK_BIN}/llvm-ranlib"

    if [[ "${align_16k}" == "1" ]]; then
        export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384"
    else
        unset RUSTFLAGS || true
    fi

    cargo build --manifest-path "${RUST_DIR}/Cargo.toml" -p reader-core --target "${target}" --release

    local so_src="${RUST_DIR}/target/${target}/release/libreader_core.so"
    local so_dst_dir="${JNILIBS_DIR}/${abi}"
    mkdir -p "${so_dst_dir}"
    cp -f "${so_src}" "${so_dst_dir}/libreader_core.so"
    ls -lh "${so_dst_dir}/libreader_core.so"
}

check_elf64_16k() {
    local so_path="$1"
    python3 - "$so_path" <<'PY'
import struct
import sys

path = sys.argv[1]
PAGE = 16384
with open(path, "rb") as f:
    data = f.read()

assert data[:4] == b"\x7fELF", f"Not ELF: {path}"
assert data[4] == 2, f"Not ELF64: {path}"
e_phoff = struct.unpack_from("<Q", data, 32)[0]
e_phentsize = struct.unpack_from("<H", data, 54)[0]
e_phnum = struct.unpack_from("<H", data, 56)[0]

loads = 0
for i in range(e_phnum):
    off = e_phoff + i * e_phentsize
    p_type = struct.unpack_from("<I", data, off)[0]
    if p_type == 1:  # PT_LOAD
        loads += 1
        p_offset = struct.unpack_from("<Q", data, off + 8)[0]
        p_vaddr = struct.unpack_from("<Q", data, off + 16)[0]
        p_align = struct.unpack_from("<Q", data, off + 48)[0]
        align_ok = p_align >= PAGE and (p_align % PAGE == 0)
        cong_ok = (p_offset % PAGE) == (p_vaddr % PAGE)
        print(f"  PT_LOAD #{loads}: off=0x{p_offset:x} vaddr=0x{p_vaddr:x} align=0x{p_align:x} ok={align_ok and cong_ok}")
        if not (align_ok and cong_ok):
            sys.exit(f"FAIL: 16 KiB alignment check failed for {path}")

assert loads > 0, f"No PT_LOAD found in {path}"
print(f"PASS: {path} ({loads} PT_LOAD segments aligned to 16 KiB)")
PY
}

build_abi "arm64-v8a" "aarch64-linux-android" "aarch64-linux-android26" "AARCH64_LINUX_ANDROID" "aarch64_linux_android" "1"
build_abi "x86_64" "x86_64-linux-android" "x86_64-linux-android26" "X86_64_LINUX_ANDROID" "x86_64_linux_android" "1"
build_abi "armeabi-v7a" "armv7-linux-androideabi" "armv7a-linux-androideabi26" "ARMV7_LINUX_ANDROIDEABI" "armv7_linux_androideabi" "0"

echo "=== Checking 16 KiB ELF64 alignment ==="
check_elf64_16k "${JNILIBS_DIR}/arm64-v8a/libreader_core.so"
check_elf64_16k "${JNILIBS_DIR}/x86_64/libreader_core.so"

echo "=== Generating UniFFI Kotlin bindings ==="
unset RUSTFLAGS || true
(
    cd "${RUST_DIR}"
    cargo run -p uniffi-bindgen -- \
        generate \
        --library "${JNILIBS_DIR}/arm64-v8a/libreader_core.so" \
        --language kotlin \
        --out-dir "${OUT_KOTLIN_DIR}"
)

ls -la "${OUT_KOTLIN_DIR}/uniffi/reader_core/reader_core.kt"
echo "=== Done building Rust Android core & bindings ==="
