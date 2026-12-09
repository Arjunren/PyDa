param([Parameter(Mandatory)][string]$Ndk)
$ErrorActionPreference = "Stop"
$project = Split-Path $PSScriptRoot
$cc = Join-Path $Ndk "toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe"
foreach ($target in @(@("aarch64-linux-android26","arm64-v8a"),@("x86_64-linux-android26","x86_64"))) {
    $dir = Join-Path $project ("app/src/main/jniLibs/" + $target[1])
    New-Item -ItemType Directory -Force $dir | Out-Null
    & $cc ("--target=" + $target[0]) "-Wl,-z,max-page-size=16384" -Os -fPIE -pie -s (Join-Path $PSScriptRoot runtime_main.c) -ldl -o (Join-Path $dir libpystudio_main.so)
    if ($LASTEXITCODE) { throw "Failed to compile the $($target[1]) launcher" }
}
