# MemoEq & MemEQ DEV — Per-Device Bluetooth Equalizer Suite

This repository contains **MemoEq** (the user-facing **Apple Liquid Glass** Android equalizer in `MemEQ/`), **MemEQ DEV** (the original 3-tab developer & diagnostics app in `BTEQ/`), and Bluetooth SPP / `btsnoop` protocol research utilities.

---

## App Comparison: Past (`BTEQ` / `MemEQ DEV`) vs. Current (`MemoEq`)

| Feature | Past App — **BTEQ / MemEQ DEV** (`BTEQ/`) | Current App — **MemoEq** (`MemEQ/`) |
| :--- | :--- | :--- |
| **Application ID** | `com.example.bteq` | `com.example.memeq` *(installs side-by-side)* |
| **Languages** | Java | **Java + Kotlin** (`AudioOutputDeviceMonitor`, custom views) |
| **Navigation** | 3 bottom tabs (`Equalizer`, `Devices`, `Diagnostics`) | **Single unified page** (no bottom bar; device dropdown inline) |
| **Visual Theme** | Standard Material DayNight cards | **Dark-only Apple Liquid Glass** on deep midnight/pitch-black AMOLED (`#000000`) with drifting ambient light & uneven directional rim refraction (`LiquidGlassDrawable`) |
| **Frequency Response** | Not shown (text engine readout only) | **Live cubic Bezier curve** (`FrequencyResponseView`) with gridlines, dashed `0 dB` line, and gradient fill |
| **EQ Sliders** | Standard horizontal `SeekBar`s (`0.1 dB` steps) | **iOS Control Center vertical glass capsules** (`VerticalFaderView`) with continuous touch drag & **260ms** preset glide animations |
| **EQ Power Toggle** | Standard `SwitchCompat` | Custom **Liquid Glass `EqPowerSwitchView`** with `ON`/`OFF` labels, power icon (`⏻`), and 280ms slide animation |
| **Presets UI** | Spinner dropdown + buttons | **2-column Liquid Glass preset card grid** with active rim highlight, checkmark, and themed **Save Custom EQ** popup |
| **Audio Route Detection** | Bluetooth proxy + `AudioDeviceCallback` in service | Dedicated **`AudioOutputDeviceMonitor.kt`** (`AudioManager.GET_DEVICES_OUTPUTS` + `AudioDeviceCallback` bound to `onStart`/`onStop`, covering A2DP, BLE Headset/Speaker, Wired, USB, Speaker) |
| **Diagnostics & Telemetry** | Full Diagnostics tab, Session 0 probe, 24h event log, Active Engine Parameters card | **Removed from UI** for a clean user-facing experience |
| **Gradle / Toolchain** | Gradle 9.7.1, AGP 8.13.2 | **Gradle 9.5.0**, AGP 8.13.2, Kotlin 2.1.20, Java 17/25 compatible |

---

## Contents

- **[MemEQ/](MemEQ/README.md)** — **MemoEq** (`com.example.memeq`): User-facing single-page Dark Liquid Glass equalizer (`minSdk 28`, `targetSdk 35`)
- **[BTEQ/](BTEQ/README.md)** — **MemEQ DEV** (`com.example.bteq`): Original developer/diagnostics build with full Session 0 probe and event logs
- **`findings.md`**, **`findings2.md`**, **`report.html`**, **`ZEB-WHP_Bluetooth_Protocol_Analysis.pdf`** — Bluetooth protocol and EQ persistence analysis notes
- **`btsnooz.py`**, **`parse_snoop.py`** — Utilities for extracting and decoding Bluetrum RFCOMM/SPP frames from Android `btsnoop` logs

---

## Quick Build & Test

```bash
# User-facing MemoEq app
cd MemEQ
./gradlew assembleDebug

# Developer MemEQ DEV app + unit tests
cd ../BTEQ
./gradlew test assembleDebug
```
