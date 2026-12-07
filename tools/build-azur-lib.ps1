# Rebuild the Unity helper library (fps setter + resolution boost).
#
# Output goes to app/src/main/jniLibs/<abi>/libazur120.so and is packaged by Gradle.
# Run only after editing azur120.c.
#
# The library deliberately contains NO inline-hook engine: an A64HookFunction
# trampoline attached to libunity.so crashed UnityMain on 2026-12-05.
param(
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [string]$MinApi = "26"
)

if ([string]::IsNullOrWhiteSpace($Ndk)) {
    throw "Set ANDROID_NDK_HOME or pass -Ndk with the Android NDK path."
}

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$src = Join-Path $root "app\src\main\cpp\azur120.c"
$bin = Join-Path $Ndk "toolchains\llvm\prebuilt\windows-x86_64\bin"

if (-not (Test-Path $bin)) { throw "NDK clang not found: $bin" }
if (-not (Test-Path $src)) { throw "Source not found: $src" }

$targets = @(
    @{ Abi = "arm64-v8a"; Clang = "aarch64-linux-android$MinApi-clang.cmd" },
    @{ Abi = "armeabi-v7a"; Clang = "armv7a-linux-androideabi$MinApi-clang.cmd" }
)

foreach ($target in $targets) {
    $outDir = Join-Path $root "app\src\main\jniLibs\$($target.Abi)"
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
    $out = Join-Path $outDir "libazur120.so"
    $obj = Join-Path $env:TEMP "azur120-$($target.Abi).o"

    & (Join-Path $bin $target.Clang) -c -fPIC -O2 -fvisibility=hidden -o $obj $src
    if ($LASTEXITCODE -ne 0) { throw "Compile failed: $($target.Abi) azur120.c" }

    & (Join-Path $bin $target.Clang) -shared -fPIC -O2 `
        "-Wl,-z,max-page-size=16384" "-Wl,--build-id=sha1" `
        -o $out $obj -llog -ldl -lm
    if ($LASTEXITCODE -ne 0) { throw "Link failed: $($target.Abi)" }

    Write-Host ("[OK] {0} -> {1} ({2} bytes)" -f $target.Abi, $out, (Get-Item $out).Length)
}
