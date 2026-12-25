# MemoEq — Dark Liquid Glass Per-Device Bluetooth Equalizer

**MemoEq** (`com.example.memeq`) is the streamlined, user-facing edition of the per-device Bluetooth equalizer, built with a **Dark Apple Liquid Glass** interface on top of Android's `DynamicsProcessing` Pre-EQ engine.

---

## What Changed from the Past App (`BTEQ` / `MemEQ DEV`)

1. **Single-Page Experience (Diagnostics & Tabs Removed):**
   - Removed the `Diagnostics` tab, `Active Engine Parameters` card, `Audio Output (Live)` card, and bottom navigation bar.
   - Merged the **Devices** tab directly into the main screen as a compact **OUTPUT** card with a device selector dropdown and overflow menu (`⋮` for Refresh, Rename, Delete, Export JSON, Import JSON).
2. **Apple Liquid Glass UI & Custom Kotlin Views:**
   - **Ambient Backdrop (`LiquidGlassBackdropView.kt`):** Deep midnight-to-pitch-black AMOLED canvas (`#04132E` → `#020817` → `#000000`) with subtle drifting sapphire/cyan blooms.
   - **Directional Rim Refraction (`LiquidGlassDrawable.kt`):** Milky translucent glass cards with uneven directional rim light (brightest upper-left, fading along sides, secondary lower-right glint) and inner optical edge highlights.
   - **Live Frequency Response (`FrequencyResponseView.kt`):** Smooth cubic Bezier curve with gradient fill, dashed `0 dB` centerline, and real-time node updates.
   - **Vertical Glass Capsule Faders (`VerticalFaderView.kt`):** iOS Control Center-style liquid-filled glass capsules with continuous drag (no `0.5 dB` stepping) and **260ms** smooth glide animations on preset/reset changes.
   - **Liquid Glass Power Switch (`EqPowerSwitchView.kt`):** Custom `ON` / `OFF` pill toggle with power symbol (`⏻`) and **280ms** slide animation.
   - **2-Column Preset Grid & Themed Popups:** Tap-to-apply glass preset cards (`Flat`, `Bass Boost`, `Vocal`, `Treble`, `Zeb duke app flat`, plus user-saved custom presets) and high-opacity frosted popups (`dialog_save_preset.xml`, `showThemedDialog(...)`).
3. **Real-Time Audio Output Detection in Kotlin (`AudioOutputDeviceMonitor.kt`):**
   - Uses `AudioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)` and `AudioDeviceCallback` registered in `MainActivity.onStart()` / unregistered in `onStop()` (no `BLUETOOTH_SCAN` permission needed).
   - Identifies `TYPE_BLUETOOTH_A2DP`, `TYPE_BLE_HEADSET`, `TYPE_BLE_SPEAKER`, `TYPE_WIRED_HEADPHONES`, `TYPE_WIRED_HEADSET`, `TYPE_USB_HEADSET`, and `TYPE_BUILTIN_SPEAKER` with null-safe `productName` handling.

---

## Core Audio & Profile Features (Preserved)

- **Per-Device Profiles (`com.example.bteq.profile`):** Keyed by Bluetooth MAC address; supports **6-band** (`60–10k Hz`) and **10-band** (`31–16k Hz`) modes, `-12` to `+12 dB` band gains, preamp (`-12` to `+12 dB`), A/B Flat compare, custom reusable presets (`CustomPresetStore`), and JSON backup/restore.
- **EQ Engine (`com.example.bteq.engine`):** Android `DynamicsProcessing` Pre-EQ (`FreqRes`, multi-channel, MBC/Post-EQ/Limiter disabled) attached to external playback sessions and global session `0`.
- **Background Auto-EQ (`EqForegroundService`):** Automatically applies the connected headset's saved profile and releases effects on disconnect.

---

## Build, Install & Launch

### Prerequisites
- Android SDK (`compileSdk 35`, `minSdk 28`, `targetSdk 35`)
- Gradle `9.5.0` (configured in `gradle/wrapper/gradle-wrapper.properties`) & JDK 17+

### Build Debug APK
```bash
cd MemEQ
./gradlew assembleDebug
```

### Install & Launch on Device
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.example.memeq/com.example.bteq.ui.MainActivity
```
