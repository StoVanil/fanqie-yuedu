param(
    [string[]]$Abis = @("arm64-v8a", "x86_64"),
    [switch]$Debug,
    [switch]$SkipBindgen
)

$ErrorActionPreference = "Stop"

$projRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$rustDir = Join-Path $projRoot "rust"
$jniLibsDir = Join-Path $projRoot "app\src\main\jniLibs"
$outKotlinDir = Join-Path $projRoot "app\src\main\java"
$ndkBin = "C:\Users\luamu\.gemini\antigravity\scratch\.android-toolchain\android-sdk\ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin"

if (-not (Test-Path $ndkBin)) {
    throw "Android NDK 28.2.13676358 bin directory not found at: $ndkBin"
}

$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:PATH"

$abiMap = @{
    "arm64-v8a" = @{
        Target = "aarch64-linux-android"
        Clang = "aarch64-linux-android26-clang"
        Triple = "aarch64-linux-android26"
        EnvKey = "AARCH64_LINUX_ANDROID"
        CcKey = "aarch64_linux_android"
    }
    "x86_64" = @{
        Target = "x86_64-linux-android"
        Clang = "x86_64-linux-android26-clang"
        Triple = "x86_64-linux-android26"
        EnvKey = "X86_64_LINUX_ANDROID"
        CcKey = "x86_64_linux_android"
    }
    "armeabi-v7a" = @{
        Target = "armv7-linux-androideabi"
        Clang = "armv7a-linux-androideabi26-clang"
        Triple = "armv7a-linux-androideabi26"
        EnvKey = "ARMV7_LINUX_ANDROIDEABI"
        CcKey = "armv7_linux_androideabi"
    }
}

$profile = if ($Debug) { "debug" } else { "release" }
$profileFlag = if ($Debug) { @() } else { @("--release") }
$arExe = Join-Path $ndkBin "llvm-ar.exe"
$clangExe = Join-Path $ndkBin "clang.exe"

Push-Location $rustDir
try {
    foreach ($abi in $Abis) {
        if (-not $abiMap.ContainsKey($abi)) {
            throw "Unsupported ABI: $abi"
        }
        $cfg = $abiMap[$abi]
        $target = $cfg.Target
        $linkerCmd = Join-Path $ndkBin ($cfg.Clang + ".cmd")
        if (-not (Test-Path $linkerCmd)) {
            throw "NDK linker wrapper not found: $linkerCmd"
        }

        Write-Host "=== Building reader-core for $abi ($target, $profile) ===" -ForegroundColor Cyan

        Set-Item -Path "Env:CARGO_TARGET_$($cfg.EnvKey)_LINKER" -Value $linkerCmd
        Set-Item -Path "Env:CC_$($cfg.CcKey)" -Value $clangExe
        Set-Item -Path "Env:CFLAGS_$($cfg.CcKey)" -Value "--target=$($cfg.Triple)"
        Set-Item -Path "Env:AR_$($cfg.CcKey)" -Value $arExe
        Set-Item -Path "Env:RANLIB_$($cfg.CcKey)" -Value (Join-Path $ndkBin "llvm-ranlib.exe")
        $env:RUSTFLAGS = "-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384"

        if ($Debug) {
            cargo build -p reader-core --target $target
        } else {
            cargo build -p reader-core --target $target --release
        }
        if ($LASTEXITCODE -ne 0) {
            throw "cargo build failed for $target"
        }

        $soSrc = Join-Path $rustDir "target\$target\$profile\libreader_core.so"
        $soDstDir = Join-Path $jniLibsDir $abi
        New-Item -ItemType Directory -Force -Path $soDstDir | Out-Null
        $soDst = Join-Path $soDstDir "libreader_core.so"
        Copy-Item -Path $soSrc -Destination $soDst -Force
        Write-Host "Copied $soDst ($((Get-Item $soDst).Length) bytes)" -ForegroundColor Green
    }

    if (-not $SkipBindgen) {
        $bindgenLib = Join-Path $jniLibsDir ($Abis[0] + "\libreader_core.so")
        Write-Host "=== Generating UniFFI Kotlin bindings from $bindgenLib ===" -ForegroundColor Cyan
        # Clear Android RUSTFLAGS before building host uniffi-bindgen
        Remove-Item Env:RUSTFLAGS -ErrorAction SilentlyContinue
        cargo run -p uniffi-bindgen -- generate --library $bindgenLib --language kotlin --out-dir $outKotlinDir
        if ($LASTEXITCODE -ne 0) {
            throw "uniffi-bindgen failed"
        }
        Write-Host "UniFFI Kotlin bindings generated into $outKotlinDir" -ForegroundColor Green
    }
} finally {
    Pop-Location
}
