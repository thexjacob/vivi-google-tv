param(
    [string]$NdkHome = $env:ANDROID_NDK_HOME
)

$ErrorActionPreference = "Stop"

if (-not $NdkHome) {
    $ndkRoot = Join-Path $env:LOCALAPPDATA "Android\Sdk\ndk"
    if (Test-Path $ndkRoot) {
        $latest = Get-ChildItem $ndkRoot -Directory | Sort-Object Name -Descending | Select-Object -First 1
        if ($latest) { $NdkHome = $latest.FullName }
    }
}

if (-not $NdkHome -or -not (Test-Path $NdkHome)) {
    Write-Error "Android NDK not found. Install NDK via Android Studio SDK Manager or 'sdkmanager ndk;27.2.12479018', then re-run."
}

$env:ANDROID_NDK_HOME = $NdkHome
Write-Host "Using ANDROID_NDK_HOME=$NdkHome"

# Ensure Android Rust targets are installed
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

# Ensure cargo-ndk is installed
if (-not (Get-Command cargo-ndk -ErrorAction SilentlyContinue)) {
    cargo install cargo-ndk
}

$root = Split-Path -Parent $PSScriptRoot
$rustDir = Join-Path $root "rust"
$jniLibs = Join-Path $root "android\app\src\main\jniLibs"
$kotlinOut = Join-Path $root "android\app\src\main\java"

Push-Location $rustDir
try {
    # Build native .so libraries for Google TV (arm64-v8a, armeabi-v7a) & emulator (x86_64)
    cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o $jniLibs build --release -p vivi-core

    # Regenerate UniFFI Kotlin bindings
    $soPath = Join-Path $jniLibs "arm64-v8a\libvivi_core.so"
    cargo run --bin uniffi-bindgen -- generate --library $soPath --language kotlin --out-dir $kotlinOut --config vivi-core\uniffi.toml
} finally {
    Pop-Location
}

Write-Host "Done! Rust libvivi_core.so and Kotlin UniFFI bindings updated."
