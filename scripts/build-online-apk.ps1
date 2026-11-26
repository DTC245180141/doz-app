<#
.SYNOPSIS
    Builds an online-ready SoulLinkAndroid (ARM64 `arm64-v8a`) signed APK pre-configured
    to connect to the production Cloudflare Tunnel / public domain (`SOULLINK_API_URL`).

.DESCRIPTION
    Injects SOULLINK_API_URL and optional SOULLINK_HMAC_SECRET at compile time for
    `SoulLinkAndroid/rust-core` (`shared-types` + `soullink-core` Release `arm64-v8a`),
    regenerates UniFFI Kotlin bindings from the fresh Release library, clean-builds
    Kotlin/Compose without Gradle build cache, verifies native libraries & `apksigner`
    signature, and exports the APK to `C:\androi\SoulLink-Online.apk` (or `-OutputPath`).

.PARAMETER ServerUrl
    Public backend URL (defaults to "https://api.duanlqd.tech").

.PARAMETER HmacSecret
    Optional Zero-Trust HMAC secret to inject via SOULLINK_HMAC_SECRET during compilation.

.PARAMETER DebugBuild
    Build a debug APK instead of a signed release APK.

.PARAMETER OutputPath
    Target APK export path (defaults to `C:\androi\SoulLink-Online.apk`).
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $false)]
    [ValidateNotNullOrEmpty()]
    [string]$ServerUrl = "https://api.duanlqd.tech",

    [Parameter(Mandatory = $false)]
    [string]$HmacSecret = "",

    [Parameter(Mandatory = $false)]
    [switch]$DebugBuild,

    [Parameter(Mandatory = $false)]
    [string]$OutputPath = ""
)

$ErrorActionPreference = "Stop"

$NormalizedUrl = $ServerUrl.Trim().TrimEnd("/")
if (-not ($NormalizedUrl -match "^https?://.+")) {
    throw "ServerUrl must start with http:// or https:// (got '$ServerUrl')."
}

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$AndroidDir = Join-Path $RepoRoot "SoulLinkAndroid"
$Gradlew = Join-Path $AndroidDir "gradlew.bat"
$KeystorePropsPath = Join-Path $AndroidDir "keystore.properties"
$TargetApk = if ([string]::IsNullOrWhiteSpace($OutputPath)) { Join-Path $RepoRoot "SoulLink-Online.apk" } else { $OutputPath }
$BuildVariant = if ($DebugBuild) { "debug" } else { "release" }
$RustTask = if ($DebugBuild) { "buildRustDebug" } else { "buildRustRelease" }
$GradleTask = if ($DebugBuild) { "assembleDebug" } else { "assembleRelease" }
$ExpectedApkName = if ($DebugBuild) { "app-debug.apk" } else { "app-release.apk" }
$CandidateApk = Join-Path $AndroidDir "app\build\outputs\apk\$BuildVariant\$ExpectedApkName"

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  Soul-Link Native Android (ARM64) Online APK Builder" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "Server URL : $NormalizedUrl"
Write-Host "ABI Target : arm64-v8a (16KB page-size aligned)"
Write-Host "Build Mode : $BuildVariant (shared keystore)"
Write-Host "Output APK : $TargetApk"
Write-Host ""

if (-not (Get-Command "cargo" -ErrorAction SilentlyContinue)) {
    throw "Required command 'cargo' was not found in PATH."
}
if (-not (Test-Path $Gradlew)) {
    throw "Gradle wrapper not found at '$Gradlew'."
}
if (-not (Test-Path $KeystorePropsPath)) {
    throw "Keystore configuration not found at '$KeystorePropsPath'. Configure keystore.properties before building."
}

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = [Environment]::GetEnvironmentVariable("JAVA_HOME", "User")
}
if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
    Write-Host "JDK        : $env:JAVA_HOME"
} else {
    Write-Warning "JAVA_HOME is not set. Gradle requires JDK 17+."
}

# Inject compile-time environment variables for SoulLinkAndroid/rust-core (core_vault)
$env:SOULLINK_API_URL = $NormalizedUrl
if (-not [string]::IsNullOrWhiteSpace($HmacSecret)) {
    $env:SOULLINK_HMAC_SECRET = $HmacSecret.Trim()
}

Write-Host "[1/3] Compiling shared-types + soullink-core ($BuildVariant arm64-v8a) -> UniFFI -> Kotlin/Compose..." -ForegroundColor Yellow
$gradleArgs = if ($DebugBuild) {
    @("-p", $AndroidDir, "clean", "buildRustDebug", "generateUniffiKotlinBindings", "assembleDebug", "--no-build-cache")
} else {
    @("-p", $AndroidDir, "clean", "buildRustDebug", "buildRustRelease", "generateUniffiKotlinBindings", "assembleRelease", "--no-build-cache")
}
& $Gradlew @gradleArgs
if ($LASTEXITCODE -ne 0) {
    throw "Gradle build ($GradleTask) failed with exit code $LASTEXITCODE."
}

if (-not (Test-Path $CandidateApk)) {
    throw "Expected APK not found at '$CandidateApk'."
}

Write-Host "[2/3] Verifying native libraries & APK signature..." -ForegroundColor Yellow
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
if ($SdkDir -and (Test-Path (Join-Path $SdkDir "build-tools"))) {
    $ApkSigner = Get-ChildItem -Path (Join-Path $SdkDir "build-tools") -Recurse -Filter "apksigner.bat" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
    if ($ApkSigner) {
        & $ApkSigner verify --print-certs $CandidateApk
        if ($LASTEXITCODE -ne 0) {
            throw "apksigner verification failed for '$CandidateApk'."
        }
    }
}

Write-Host "[3/3] Exporting Online APK..." -ForegroundColor Yellow
Copy-Item -Path $CandidateApk -Destination $TargetApk -Force
$sizeMb = [Math]::Round((Get-Item $TargetApk).Length / 1MB, 2)
Write-Host "Exported signed Online APK ($sizeMb MB) -> $TargetApk" -ForegroundColor Green
