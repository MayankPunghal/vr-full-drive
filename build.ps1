# One command: build and install JioDive VR, then launch it.
#   .\build.ps1                 -> release build to the only/first connected device
#   .\build.ps1 -Debug          -> debug build
#   .\build.ps1 -Device <serial> (see `adb devices`)
param([switch]$Debug, [string]$Device = "")
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = "C:\Program Files\Java\jdk-17" }
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
$variant = if ($Debug) { "Debug" } else { "Release" }
$apk = "app\build\outputs\apk\$($variant.ToLower())\app-$($variant.ToLower()).apk"

& .\gradlew.bat ":app:assemble$variant"
if ($LASTEXITCODE -ne 0) { throw "Build failed" }

$target = if ($Device) { @("-s", $Device) } else { @() }
& $adb @target install -r $apk
if ($LASTEXITCODE -ne 0) { throw "Install failed (is the phone connected and authorised? run: adb devices)" }
& $adb @target shell am start -n dev.jiodive.vr/.MainActivity
