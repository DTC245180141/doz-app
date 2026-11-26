#Requires -Version 5.1
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$RepoRoot   = Split-Path -Parent $PSScriptRoot
$AndroidDir = Join-Path $RepoRoot "SoulLinkAndroid"
$GradleFile = Join-Path $AndroidDir "app\build.gradle.kts"
$TargetApk  = Join-Path $RepoRoot "SoulLink-Share.apk"
$ReleaseApk = Join-Path $AndroidDir "app\build\outputs\apk\release\app-release.apk"

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  SOUL-LINK: TU DONG DONG GOI RELEASE APK " -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan

if (-not (Test-Path $GradleFile)) {
    throw "Khong tim thay file: $GradleFile"
}

# 1. Tu dong nang cap phien ban (Auto-bump Version)
$content = [System.IO.File]::ReadAllText($GradleFile, [System.Text.Encoding]::UTF8)

$vcMatch = [regex]::Match($content, '(?m)^(\s*versionCode\s*=\s*)(\d+)(\s*)$')
$vnMatch = [regex]::Match($content, '(?m)^(\s*versionName\s*=\s*")(\d+)\.(\d+)\.(\d+)(".*)$')

if (-not $vcMatch.Success) {
    throw "Khong tim thay versionCode hop le trong $GradleFile"
}
if (-not $vnMatch.Success) {
    throw "Khong tim thay versionName (dang x.y.z) hop le trong $GradleFile"
}

$oldVersionCode = [int]$vcMatch.Groups[2].Value
$newVersionCode = $oldVersionCode + 1

$major = $vnMatch.Groups[2].Value
$minor = $vnMatch.Groups[3].Value
$oldPatch = [int]$vnMatch.Groups[4].Value
$newPatch = $oldPatch + 1
$oldVersionName = "$major.$minor.$oldPatch"
$newVersionName = "$major.$minor.$newPatch"

$updatedContent = [regex]::Replace(
    $content,
    '(?m)^(\s*versionCode\s*=\s*)(\d+)(\s*)$',
    "`${1}$newVersionCode`${3}",
    1
)
$updatedContent = [regex]::Replace(
    $updatedContent,
    '(?m)^(\s*versionName\s*=\s*")(\d+)\.(\d+)\.(\d+)(".*)$',
    "`${1}$newVersionName`${5}",
    1
)

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($GradleFile, $updatedContent, $utf8NoBom)

Write-Host "[1/3] Da nang phien ban:" -ForegroundColor Green
Write-Host "      versionCode: $oldVersionCode -> $newVersionCode"
Write-Host "      versionName: $oldVersionName -> $newVersionName"

# Cap nhat LATEST_APP_VERSION_CODE trong file .env cua backend (neu co)
$envCandidates = @(
    (Join-Path $RepoRoot ".env"),
    (Join-Path $RepoRoot "backend-rust\.env")
)
foreach ($envFile in $envCandidates) {
    if (Test-Path $envFile) {
        $envContent = [System.IO.File]::ReadAllText($envFile, $utf8NoBom)
        if ([regex]::IsMatch($envContent, '(?m)^LATEST_APP_VERSION_CODE=.*$')) {
            $updatedEnv = [regex]::Replace(
                $envContent,
                '(?m)^LATEST_APP_VERSION_CODE=.*$',
                "LATEST_APP_VERSION_CODE=$newVersionCode",
                1
            )
        } else {
            $separator = if ($envContent.Length -gt 0 -and -not $envContent.EndsWith("`n")) { "`n" } else { "" }
            $updatedEnv = "${envContent}${separator}LATEST_APP_VERSION_CODE=$newVersionCode`n"
        }
        [System.IO.File]::WriteAllText($envFile, $updatedEnv, $utf8NoBom)
        Write-Host "      .env updated : LATEST_APP_VERSION_CODE=$newVersionCode ($envFile)" -ForegroundColor Green
    }
}

# 2. Don cache native libs cua Gradle truoc khi build de tranh loi lech o stripReleaseDebugSymbols
$nativeLibsIntermediates = @(
    (Join-Path $AndroidDir "app\build\intermediates\merged_native_libs"),
    (Join-Path $AndroidDir "app\build\intermediates\stripped_native_libs")
)
foreach ($cacheDir in $nativeLibsIntermediates) {
    if (Test-Path $cacheDir) {
        Remove-Item -Path $cacheDir -Recurse -Force
        Write-Host "      Da xoa cache native libs: $cacheDir" -ForegroundColor DarkGray
    }
}

# 3. Dong goi Rust Core (Release arm64-v8a + UniFFI) & Android Release APK (khong dung cache cu)
Write-Host ""
Write-Host "[2/3] Dang bien dich Rust Core (Release arm64-v8a), UniFFI & Android Release APK..." -ForegroundColor Yellow
Push-Location $AndroidDir
try {
    & .\gradlew.bat clean buildRustDebug buildRustRelease generateUniffiKotlinBindings assembleRelease --no-build-cache
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle assembleRelease that bai (Exit code: $LASTEXITCODE)"
    }
} finally {
    Pop-Location
}

if (-not (Test-Path $ReleaseApk)) {
    throw "Khong tim thay file APK dau ra tai: $ReleaseApk"
}

# Kiem tra native libs & chu ky APK truoc khi xuat
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($ReleaseApk)
try {
    $entryNames = @($zip.Entries | ForEach-Object { $_.FullName })
    foreach ($reqLib in @("lib/arm64-v8a/libsoullink_core.so", "lib/arm64-v8a/libjnidispatch.so")) {
        if ($entryNames -notcontains $reqLib) {
            throw "Release APK thieu thu vien native bat buoc '$reqLib': $ReleaseApk"
        }
    }
} finally {
    $zip.Dispose()
}

# 3. Xuat file & Hien thi thong tin
Copy-Item -Path $ReleaseApk -Destination $TargetApk -Force
$apkInfo = Get-Item $TargetApk
$apkSizeMb = [math]::Round($apkInfo.Length / 1MB, 2)

Write-Host ""
Write-Host "[3/3] DONG GOI THANH CONG!" -ForegroundColor Green
Write-Host "      - versionCode : $newVersionCode"
Write-Host "      - versionName : $newVersionName"
Write-Host "      - Dung luong  : $apkSizeMb MB"
Write-Host "      - File dau ra : $TargetApk"
Write-Host "==========================================" -ForegroundColor Cyan
