@echo off
title Build Nhanh UI (Debug - Bo qua Rust & UniFFI)
cd /d "%~dp0\SoulLinkAndroid"

echo [1/2] Dang build va cai dat Debug APK len may (bo qua Rust + UniFFI)...
call gradlew.bat installDebug -x buildRustDebug -x buildRustRelease -x generateUniffiKotlinBindings

if %ERRORLEVEL% NEQ 0 (
    echo [LOI] Build that bai! Kiem tra lai code Kotlin hoac thu build Full neu vua clean/sua rust-core.
    pause
    exit /b %ERRORLEVEL%
)

echo [2/2] Dang mo lai app tren dien thoai...
adb shell monkey -p com.soullink.android -c android.intent.category.LAUNCHER 1 >nul 2>&1

echo === XONG! CHI MAT VAI GIAY ===
pause