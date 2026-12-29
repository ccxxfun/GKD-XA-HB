param(
    [string]$ToolsRoot = (Join-Path (Split-Path $PSScriptRoot -Parent) ".local-build-tools"),
    [string]$SdkManagerUrl = "https://dl.google.com/android/repository/commandlinetools-win-17093898_latest.zip"
)

$ErrorActionPreference = "Stop"
$jdkZip = Join-Path $env:TEMP "OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip"
$jdkExtract = Join-Path $ToolsRoot "jdk-extract"
$sdkZip = Join-Path $env:TEMP "commandlinetools-win-latest.zip"
$sdkRoot = Join-Path $ToolsRoot "android-sdk"

New-Item -ItemType Directory -Force -Path $ToolsRoot | Out-Null
New-Item -ItemType Directory -Force -Path $jdkExtract | Out-Null

if (-not (Get-ChildItem $jdkExtract -Filter java.exe -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1)) {
    $jdkUrl = "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip"
    Invoke-WebRequest -Uri $jdkUrl -OutFile $jdkZip
    $expected = "bbebea1469996b276683c9299c227b294f85c847039c82633218186a4ad4fbf2"
    $actual = (Get-FileHash -LiteralPath $jdkZip -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) { throw "JDK SHA-256 mismatch: $actual" }
    Expand-Archive -LiteralPath $jdkZip -DestinationPath $jdkExtract -Force
}
$javaPath = Get-ChildItem $jdkExtract -Filter java.exe -Recurse | Select-Object -First 1 -ExpandProperty FullName
$env:JAVA_HOME = Split-Path (Split-Path $javaPath -Parent) -Parent
$env:Path = (Split-Path $javaPath -Parent) + ";" + $env:Path

if (-not (Test-Path (Join-Path $sdkRoot "cmdline-tools\latest\bin\sdkmanager.bat"))) {
    Invoke-WebRequest -Uri $SdkManagerUrl -OutFile $sdkZip
    $expectedSdkSha1 = "967ec3b35648fec8bb5720e2745b04073767a1ce"
    $actualSdkSha1 = (Get-FileHash -LiteralPath $sdkZip -Algorithm SHA1).Hash.ToLowerInvariant()
    if ($actualSdkSha1 -ne $expectedSdkSha1) { throw "Android command-line tools SHA-1 mismatch: $actualSdkSha1" }
    $temp = Join-Path $ToolsRoot "cmdline-tools-extract"
    Expand-Archive -LiteralPath $sdkZip -DestinationPath $temp -Force
    $latest = Join-Path $sdkRoot "cmdline-tools\latest"
    New-Item -ItemType Directory -Force -Path (Split-Path $latest -Parent) | Out-Null
    Copy-Item -LiteralPath (Join-Path $temp "cmdline-tools") -Destination $latest -Recurse -Force
}
$env:ANDROID_HOME = $sdkRoot
$env:ANDROID_SDK_ROOT = $sdkRoot
$env:Path = (Join-Path $sdkRoot "cmdline-tools\latest\bin") + ";" + $env:Path

"$env:JAVA_HOME\bin\java.exe" -version
& (Join-Path $sdkRoot "cmdline-tools\latest\bin\sdkmanager.bat") --sdk_root=$sdkRoot "platforms;android-37.0" "build-tools;37.0.0" "platform-tools"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
1..12 | ForEach-Object { "y" } | & (Join-Path $sdkRoot "cmdline-tools\latest\bin\sdkmanager.bat") --sdk_root=$sdkRoot --licenses
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
"JAVA_HOME=$env:JAVA_HOME"
"ANDROID_SDK_ROOT=$env:ANDROID_SDK_ROOT"
