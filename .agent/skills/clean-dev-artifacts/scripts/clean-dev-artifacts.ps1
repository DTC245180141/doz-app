param(
    [switch]$DryRun,
    [switch]$KeepShareApk
)

$RootPath = "C:\androi"
$ExcludeDirRegex = "\\node_modules\\|\\\.gemini\\"

$beforeFree = (Get-PSDrive C).Free
Write-Host ("Free before: {0:N2} GB" -f ($beforeFree / 1GB))

# 1. Rust target/ directories
$targetDirs = Get-ChildItem -Path $RootPath -Directory -Filter "target" -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $_.FullName -notmatch $ExcludeDirRegex }

foreach ($dir in $targetDirs) {
    if (Test-Path $dir.FullName) {
        if ($DryRun) {
            Write-Host "[DryRun] Would remove: $($dir.FullName)"
        } else {
            Write-Host "Dang xoa: $($dir.FullName)"
            Remove-Item -Path $dir.FullName -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

# 2. Android build/, .gradle/, .cxx/ directories (protecting .gemini/ and node_modules/)
$androidDirs = Get-ChildItem -Path $RootPath -Directory -Include "build", ".gradle", ".cxx" -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $_.FullName -notmatch $ExcludeDirRegex }

foreach ($dir in $androidDirs) {
    if (Test-Path $dir.FullName) {
        if ($DryRun) {
            Write-Host "[DryRun] Would remove: $($dir.FullName)"
        } else {
            Write-Host "Dang xoa: $($dir.FullName)"
            Remove-Item -Path $dir.FullName -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

# 3. Logs, temp files, backups, unsigned APKs, and non-release APKs
$junkFiles = Get-ChildItem -Path $RootPath -File -Include "*.log", "*.tmp", "*.part", "*.bak", "*.apk" -Recurse -ErrorAction SilentlyContinue |
    Where-Object {
        $_.FullName -notmatch "\\node_modules\\|\\\.gemini\\" -and (
            $_.Name -like "*-unsigned.apk" -or (
                $_.FullName -notmatch "\\release\\" -and
                (-not $KeepShareApk -or $_.FullName -ne "C:\androi\SoulLink-Share.apk")
            )
        )
    }

foreach ($file in $junkFiles) {
    if (Test-Path $file.FullName) {
        if ($DryRun) {
            Write-Host "[DryRun] Would remove file: $($file.FullName)"
        } else {
            Write-Host "Dang xoa file: $($file.FullName)"
            Remove-Item -Path $file.FullName -Force -ErrorAction SilentlyContinue
        }
    }
}

# Verification
$remainingDirs = Get-ChildItem -Path $RootPath -Directory -Include "target", "build", ".gradle", ".cxx" -Recurse -ErrorAction SilentlyContinue |
    Where-Object { $_.FullName -notmatch $ExcludeDirRegex } |
    Select-Object -ExpandProperty FullName

if ($remainingDirs) {
    Write-Host "Remaining (possibly locked by running processes):"
    $remainingDirs | ForEach-Object { Write-Host "  - $_" }
} else {
    Write-Host "Remaining target/build/.gradle/.cxx: None"
}

$afterFree = (Get-PSDrive C).Free
Write-Host ("Free after:  {0:N2} GB" -f ($afterFree / 1GB))
Write-Host ("Freed:       {0:N2} GB" -f (($afterFree - $beforeFree) / 1GB))
