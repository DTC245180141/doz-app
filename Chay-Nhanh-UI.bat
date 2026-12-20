@echo off
setlocal
title Build Nhanh UI (Debug - Bo qua Rust va UniFFI)
cd /d "%~dp0\SoulLinkAndroid"

set "UNIFFI_DIR=%~dp0SoulLinkAndroid\app\build\generated\source\uniffi\main\kotlin\uniffi\soullink_core"
set "RUST_SO=%~dp0SoulLinkAndroid\app\build\rustJniLibs\debug\arm64-v8a\libsoullink_core.so"
set "CAN_SKIP_RUST=0"
if exist "%UNIFFI_DIR%" (
    if exist "%RUST_SO%" set "CAN_SKIP_RUST=1"
)

if "%CAN_SKIP_RUST%"=="1" (
    echo [1/3] Da co san UniFFI binding + .so, dang build nhanh Debug APK ^(bo qua Rust + UniFFI^)...
    call gradlew.bat :app:assembleDebug -x buildRustDebug -x buildRustRelease -x generateUniffiKotlinBindings
) else (
    echo [1/3] Thieu UniFFI binding hoac .so, tu dong chay build Debug kem Rust + UniFFI...
    call gradlew.bat :app:assembleDebug -x buildRustRelease
)

if %ERRORLEVEL% NEQ 0 (
    echo [LOI] Build that bai! Kiem tra lai code Kotlin hoac thu build Full neu vua clean/sua rust-core.
    pause
    exit /b %ERRORLEVEL%
)

set "APK_PATH=%~dp0SoulLinkAndroid\app\build\outputs\apk\debug\app-debug.apk"
if not exist "%APK_PATH%" (
    echo [LOI] Khong tim thay file APK: %APK_PATH%
    pause
    exit /b 1
)

echo [2/3] Dang kiem tra thiet bi ADB va cai dat APK...
adb get-state >nul 2>&1
if %ERRORLEVEL% NEQ 0 (
    echo [CANH BAO] Chua thay thiet bi Android ket noi ADB!
    echo APK da build xong tai: %APK_PATH%
    echo Hay cam lai cap USB / ket noi Wireless ADB roi chay lai file nay.
    pause
    exit /b 1
)

adb install -r "%APK_PATH%"
if %ERRORLEVEL% NEQ 0 (
    echo [LOI] Cai dat APK len thiet bi that bai!
    pause
    exit /b %ERRORLEVEL%
)

echo [3/3] Dang khoi dong lai app tren dien thoai...
adb shell am force-stop com.soullink.android
adb shell monkey -p com.soullink.android -c android.intent.category.LAUNCHER 1 >nul 2>&1

echo === XONG! APP DA DUOC CAI VA MO LAI ===
pause
