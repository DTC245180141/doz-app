---
name: clean-dev-artifacts
description: >-
  Safely cleans Rust and Android build artifacts (target/, build/, .gradle/, .cxx/)
  and temporary dev files (*.log, *.tmp, *.part, *.bak, non-release *.apk) in C:\androi
  while preserving skill references, node_modules, and release APKs, and enforcing
  the project's mandatory file-scanning exclusions. Use this skill whenever the user
  asks to clean, purge, or free disk space from build caches, Rust targets, Gradle
  artifacts, logs, temp files, or old APKs.
---

# Clean Dev Artifacts (`C:\androi`)

Safely deletes generated programming artifacts and temporary files in `C:\androi` without touching library sources (`node_modules/`), agent skill references (`.gemini/`), or release builds (`\release\`).

## Mandatory File-Scanning Rule

- **NEVER** read, search (`rg`/`grep`), or index contents inside `target/`, `build/`, `.gradle/`, `.cxx/`, `uploads/`, or `.log`/`.apk` files.
- Only inspect source/config files in `src/`, `app/src/`, `Cargo.toml`, `build.gradle.kts`, and `.env.example` (respecting Section 5.A.4 secret isolation in `.agent/AGENTS.md`).

## Steps

1. **Optional Dry Run (Preview):**
   Run the bundled PowerShell script with `-DryRun` if you want to inspect targets before deleting:

   ```powershell
   powershell -ExecutionPolicy Bypass -File "C:\androi\.agent\skills\clean-dev-artifacts\scripts\clean-dev-artifacts.ps1" -DryRun
   ```

2. **Execute Cleanup:**
   Run [clean-dev-artifacts.ps1](./scripts/clean-dev-artifacts.ps1):
   ```powershell
   powershell -ExecutionPolicy Bypass -File "C:\androi\.agent\skills\clean-dev-artifacts\scripts\clean-dev-artifacts.ps1"
   ```
   What it removes:
   - Rust `target/` directories (excluding `node_modules/` and `.gemini/`).
   - Android/Gradle `build/`, `.gradle/`, and `.cxx/` directories (excluding `node_modules/` and `.gemini/` so skill docs and npm packages stay intact).
   - `*.log`, `*.tmp`, `*.part`, `*.bak`, and `*.apk` files (excluding `\release\`, `node_modules\`, and `.gemini\`).

3. **Handle Locked Files (If Reported):**
   - If `C:\androi\target` has remaining locked files (for example `backend-rust.exe` or `target\debug\build\*\out\*.dll` locked by `rust-analyzer-proc-macro-srv`), report the locking PIDs/process names to the user instead of force-killing IDE/server processes without permission.
   - Note: If you are cleaning right after an Android build that must preserve `C:\androi\SoulLink-Share.apk` per `AGENTS.md` Section 3 / `.agent/AGENTS.md` Section 7.C, pass `-KeepShareApk` to keep `C:\androi\SoulLink-Share.apk`.

4. **Validation:**
   Confirm the script prints `Free before`, `Free after`, `Freed`, and zero unexpected leftover directories or temp files.
