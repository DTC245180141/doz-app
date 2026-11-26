<#
.SYNOPSIS
    Builds SoulLinkAndroid (Debug or Release) signed with the shared keystore (`signingConfigs.shared`)
    and exports the verified signed APK to `C:\androi\SoulLink-Share.apk`.

.PARAMETER BuildType
    `release` (default for OTA/Wi-Fi share) or `debug`.

.PARAMETER CleanArtifacts
    Runs clean-dev-artifacts.ps1 with `-KeepShareApk` after exporting `SoulLink-Share.apk`.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $false)]
    [ValidateSet("release", "debug")]
    [string]$BuildType = "release",

    [Parameter(Mandatory = $false)]
    [switch]$CleanArtifacts
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$AndroidDir = Join-Path $RepoRoot "SoulLinkAndroid"
$Gradlew = Join-Path $AndroidDir "gradlew.bat"
$KeystoreProps = Join-Path $AndroidDir "keystore.properties"
$ShareApkPath = Join-Path $RepoRoot "SoulLink-Share.apk"

if (-not (Test-Path $KeystoreProps)) {
    throw "Missing '$KeystoreProps'. Shared keystore configuration is required."
}

$GradleTask = if ($BuildType -eq "release") { "assembleRelease" } else { "assembleDebug" }
$ExpectedApkName = if ($BuildType -eq "release") { "app-release.apk" } else { "app-debug.apk" }
$OutputDir = Join-Path $AndroidDir "app\build\outputs\apk\$BuildType"
$CandidateApk = Join-Path $OutputDir $ExpectedApkName

Write-Host "Building SoulLinkAndroid ($BuildType) [shared-types + soullink-core arm64-v8a -> UniFFI -> Kotlin]..." -ForegroundColor Cyan
$gradleArgs = if ($BuildType -eq "release") {
    @("-p", $AndroidDir, "clean", "buildRustDebug", "buildRustRelease", "generateUniffiKotlinBindings", "assembleRelease", "--no-build-cache")
} else {
    @("-p", $AndroidDir, "clean", "buildRustDebug", "generateUniffiKotlinBindings", "assembleDebug", "--no-build-cache")
}
& $Gradlew @gradleArgs
if ($LASTEXITCODE -ne 0) {
    throw "Gradle build ($GradleTask) failed with exit code $LASTEXITCODE."
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($CandidateApk)
try {
    $entryNames = @($zip.Entries | ForEach-Object { $_.FullName })
    foreach ($reqLib in @("lib/arm64-v8a/libsoullink_core.so", "lib/arm64-v8a/libjnidispatch.so")) {
        if ($entryNames -notcontains $reqLib) {
            throw "APK is missing required native library '$reqLib': $CandidateApk"
        }
    }
} finally {
    $zip.Dispose()
}

if (Test-Path $OutputDir) {
    Get-ChildItem -Path $OutputDir -Filter "*-unsigned.apk" -ErrorAction SilentlyContinue | ForEach-Object {
        Write-Warning "Removing unsigned APK artifact: $($_.FullName)"
        Remove-Item -Path $_.FullName -Force -ErrorAction SilentlyContinue
    }
}

if (-not (Test-Path $CandidateApk)) {
    throw "Expected signed APK not found at '$CandidateApk'. Ensure signingConfigs.shared is configured."
}

# Locate apksigner to verify signature before exporting SoulLink-Share.apk
$SdkDir = $env:ANDROID_HOME
if (-not $SdkDir) { $SdkDir = $env:ANDROID_SDK_ROOT }
if (-not $SdkDir) {
    $LocalProps = Join-Path $AndroidDir "local.properties"
    if (Test-Path $LocalProps) {
        $sdkLine = Get-Content $LocalProps | Where-Object { $_ -match "^sdk\.dir=" } | Select-Object -First 1
        if ($sdkLine) {
            $SdkDir = ($sdkLine -replace "^sdk\.dir=", "") -replace "\\\\", "\" -replace "\\:", ":"
        }
    }
}

$ApkSigner = $null
if ($SdkDir -and (Test-Path (Join-Path $SdkDir "build-tools"))) {
    $ApkSigner = Get-ChildItem -Path (Join-Path $SdkDir "build-tools") -Recurse -Filter "apksigner.bat" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}

if ($ApkSigner) {
    Write-Host "Verifying APK signature via $ApkSigner..." -ForegroundColor Yellow
    & $ApkSigner verify --print-certs $CandidateApk
    if ($LASTEXITCODE -ne 0) {
        throw "apksigner verification failed for '$CandidateApk'."
    }
}

Copy-Item -Path $CandidateApk -Destination $ShareApkPath -Force
Write-Host "Exported signed APK -> $ShareApkPath" -ForegroundColor Green

if ($CleanArtifacts) {
    $CleanScript = Join-Path $RepoRoot ".agent\skills\clean-dev-artifacts\scripts\clean-dev-artifacts.ps1"
    if (Test-Path $CleanScript) {
        & powershell -ExecutionPolicy Bypass -File $CleanScript -KeepShareApk
    }
}
