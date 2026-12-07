param(
    [string] $Ndk = $env:ANDROID_NDK_HOME
)

$ErrorActionPreference = "Stop"
if (-not $Ndk) {
    $Ndk = Join-Path $env:LOCALAPPDATA "Android/Sdk/ndk/27.3.13750724"
}

$root = Split-Path -Parent $PSScriptRoot
$bin = Join-Path $Ndk "toolchains/llvm/prebuilt/windows-x86_64/bin"
$cc = Join-Path $bin "aarch64-linux-android29-clang.cmd"
$cxx = Join-Path $bin "aarch64-linux-android29-clang++.cmd"

$cppDir = Join-Path $root "app/src/main/cpp"
$source = Join-Path $cppDir "endfieldgfx.c"
$inlineHook = Join-Path $cppDir "And64InlineHook.cpp"
$output = Join-Path $root "app/src/main/jniLibs/arm64-v8a/libendfieldgfx.so"

$objDir = Join-Path $root "app/build/native-obj"
New-Item -ItemType Directory -Force -Path $objDir | Out-Null
$objMain = Join-Path $objDir "endfieldgfx.o"
$objHook = Join-Path $objDir "And64InlineHook.o"

& $cc -c -O2 -Wall -Wextra -Werror -fvisibility=hidden -fPIC $source -o $objMain
if ($LASTEXITCODE -ne 0) { throw "C compile failed: $LASTEXITCODE" }

& $cxx -c -O2 -std=c++17 -fPIC -fvisibility=hidden $inlineHook -o $objHook
if ($LASTEXITCODE -ne 0) { throw "C++ compile failed: $LASTEXITCODE" }

& $cxx -shared "-Wl,-z,max-page-size=16384" $objMain $objHook -o $output `
    -ldl -llog -landroid -static-libstdc++
if ($LASTEXITCODE -ne 0) { throw "Link failed: $LASTEXITCODE" }
