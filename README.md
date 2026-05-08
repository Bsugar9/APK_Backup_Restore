# APK Vault

A native Android application for backing up installed apps as APK files, with batch selection, purchase-key metadata preservation, split-APK support, `.pyc`/`.dex` extraction, and automatic crash logging.

---

## Features

| Feature | Details |
|---|---|
| **App List** | All user-installed apps listed with icon, name, package, version, and install date |
| **Search** | Real-time search by app name or package name |
| **System Apps** | Toggle to include/exclude system apps |
| **Batch Selection** | Tap rows or checkboxes to select; Select All / Clear All buttons |
| **Output Folder** | SAF folder picker — persists across sessions, works on any Android storage |
| **APK Backup** | Copies base APK; split APKs are bundled into a `.apks` ZIP with an internal `metadata.txt` |
| **Metadata Sidecar** | A `.txt` file saved alongside every backup containing app name, package, version code/name, install date — preserves purchase/key information |
| **Split APK Badge** | Items with split APKs show an orange `SPLIT (N APKs)` badge |
| **Decompile Screen** | Per-app screen that extracts all `.pyc` and `.dex` files from the APK into a folder of your choosing |
| **Crash Logging** | Global `UncaughtExceptionHandler` writes a detailed report to `Downloads/ApkVault_Logs/ApkVault_crash_<timestamp>.log` |
| **Keyboard Safety** | All activities use `adjustResize` — the soft keyboard never obscures buttons or inputs |
| **Settings Screen** | View crash log directory, open log folder, clear logs, view app version |

---

## Requirements

- **Android Studio** Hedgehog (2023.1) or newer  
- **Android SDK** 34  
- **Min SDK** 26 (Android 8.0 Oreo)  
- **Kotlin** 1.9.x  
- A physical Android device or emulator running Android 8+

---

## Building

1. Clone / unzip the project
2. Open `ApkVault/` in Android Studio
3. Let Gradle sync complete
4. Connect your device (USB debugging enabled) or start an emulator
5. Run → **Run 'app'** (Shift+F10)

### Permissions Required at Runtime

| Permission | Purpose |
|---|---|
| `QUERY_ALL_PACKAGES` | List every installed app |
| `READ_EXTERNAL_STORAGE` (≤ API 32) | Access APK files |
| `MANAGE_EXTERNAL_STORAGE` | Write to any folder on API 30+ |
| SAF URI grant | Scoped folder access for backup/extract output |

On first run, Android will prompt for storage permission. Grant it. For `MANAGE_EXTERNAL_STORAGE` on Android 11+, the app uses the SAF folder picker (no blanket permission needed).

---

## Project Structure

```
ApkVault/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/apkvault/app/
│   │   ├── ApkVaultApplication.kt       ← installs CrashHandler
│   │   ├── model/
│   │   │   ├── AppInfo.kt               ← data class for one installed app
│   │   │   └── BackupResult.kt          ← sealed class: Success / Failure / Progress
│   │   ├── utils/
│   │   │   ├── AppRepository.kt         ← loadInstalledApps, backupApks, extractPycFiles
│   │   │   └── CrashHandler.kt          ← UncaughtExceptionHandler → Downloads/ApkVault_Logs/
│   │   ├── viewmodel/
│   │   │   ├── MainViewModel.kt
│   │   │   └── DecompileViewModel.kt
│   │   └── ui/
│   │       ├── MainActivity.kt          ← app list, search, batch backup
│   │       ├── AppListAdapter.kt        ← RecyclerView adapter
│   │       ├── DecompileActivity.kt     ← per-app .pyc/.dex extractor
│   │       └── SettingsActivity.kt      ← crash log management, about
│   └── res/
│       ├── layout/
│       │   ├── activity_main.xml
│       │   ├── activity_decompile.xml
│       │   ├── activity_settings.xml
│       │   └── item_app.xml
│       ├── menu/menu_main.xml
│       ├── values/{strings,colors,themes}.xml
│       ├── drawable/badge_split.xml
│       └── xml/file_paths.xml
```

---

## How Backup Works

### Single APK apps
The base APK file is copied directly:
```
OutputFolder/
  AppName_1.2.3_20240101_120000.apk
  AppName_1.2.3_20240101_120000.txt   ← metadata sidecar
```

### Split APK apps (e.g. from Play Store)
All APK slices are bundled into a ZIP:
```
OutputFolder/
  AppName_1.2.3_20240101_120000_split.apks    ← ZIP containing base.apk + split_0.apk …
  AppName_1.2.3_20240101_120000.txt           ← metadata sidecar
```

### Metadata Sidecar (`*.txt`)
```
=== APK Vault Backup Metadata ===
App Name     : My App
Package      : com.example.myapp
Version Name : 1.2.3
Version Code : 123
Install Date : 2023-06-15 09:30:00
Backup Date  : 2024-01-01 12:00:00
Is System    : false
Split APKs   : 3

NOTE: Keep this file with the APK to preserve version/purchase information.
=== End of Metadata ===
```

---

## Decompile / Extract Screen

Tap the wrench icon (⚙) on any app row to open the Decompile screen.

1. Choose an output folder
2. Tap **Extract .pyc / .dex Files**

The tool scans every APK slice (base + splits) and extracts:
- `*.pyc` files (Python bytecode — present in Kivy/BeeWare apps)
- `main.pyc` specifically
- `classes.dex`, `classes2.dex`, … (Android bytecode)

> **Note:** Extracted files are raw bytecode, not human-readable source. Use `decompyle3` for `.pyc` → Python, or `jadx` / `apktool` for `.dex` → Java/smali.

---

## Crash Logging

Every unhandled exception is caught automatically. A log file is written to:

```
/sdcard/Download/ApkVault_Logs/ApkVault_crash_2024-01-01_12-00-00.log
```

The log contains:
- Timestamp, thread name
- Device manufacturer, model, Android version, ABI
- App version name and code
- Full stack trace with complete cause chain

To view or clear logs: **Settings → Crash Logs**.

---

## Keyboard Handling

All three activities declare `android:windowSoftInputMode="adjustResize"` in the manifest. The root layouts use `NestedScrollView`, so the entire UI scrolls up when the keyboard appears — no button is ever hidden.

---

## Notes & Limitations

- **Root not required** — the app only accesses files that Android exposes to it. System APK extraction may be blocked on some devices without root.
- **Not a full decompiler** — the app extracts raw bytecode files; external tools are needed for source recovery.
- **Re-installing backed-up APKs** — APK files can be installed via `adb install` or a file manager. Split `.apks` bundles require `bundletool` or `adb install-multiple`.
- **Google Play apps** — Play may enforce integrity checks; re-installed APKs might require signing in again.
