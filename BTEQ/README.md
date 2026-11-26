# BTEQ — Per-Device Bluetooth Audio Equalizer

BTEQ stores a separate equalizer profile per Bluetooth audio device (identified by MAC address) and applies it automatically when that device connects, targeting normal audio playback from external music/media apps.

## Features Implemented

- **Pure-Java Profile Package (`com.example.bteq.profile`)** — zero Android imports:
  - `BandMode.SIX`: `60, 170, 500, 1500, 4000, 10000 Hz`
  - `BandMode.TEN`: `31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000 Hz`
  - Gain range `-12` to `+12 dB` per band + preamp (`-12` to `+12 dB`)
  - Built-in presets (`Flat`, `Bass Boost`, `Vocal`, `Treble`) plus unlimited user-saved named Custom EQ presets (`CustomPreset`, `CustomPresetStore`)
  - `DeviceProfile`, `ProfileSerializer`, and JSON file persistence (`ProfileStore`, `CustomPresetStore`)
- **EQ Engine (`com.example.bteq.engine`)**:
  - `DynamicsProcessing` Pre-EQ stage (`VARIANT_FAVOR_FREQUENCY_RESOLUTION` / FreqRes, 6 or 10 bands, `inputGain` preamp, all channels, MBC/Post-EQ/Limiter disabled)
  - `EqSessionManager`: attaches EQ to external audio sessions and probes global session `0`
- **Bluetooth Device & Profile Management (`Devices` tab)**:
  - Lists connected and paired Bluetooth audio devices by MAC and friendly name
  - Per-device profile editor, per-device enable switch, A/B compare (Profile vs Flat reference), rename/delete
  - Export/import all profiles as a single JSON file via Android Storage Access Framework
- **Auto-Apply Foreground Service (`com.example.bteq.service`)**:
  - `connectedDevice` foreground service listening for `ACTION_ACL_CONNECTED/DISCONNECTED`, `BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED`, and `AudioManager.AudioDeviceCallback`
  - Automatically loads/applies saved device profiles on connect and releases effects on disconnect
  - Prompts once to create a Flat profile when an unknown Bluetooth audio device connects
  - Boot restart receiver (`BOOT_COMPLETED`) and battery optimization exemption helper
- **External App Session Support & Diagnostics (`Diagnostics` tab)**:
  - Listens for `AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION` / `CLOSE_AUDIO_EFFECT_CONTROL_SESSION` (plus `DISPLAY_AUDIO_EFFECT_CONTROL_PANEL` activity support)
  - Probes global session `0` and reports acceptance, active backend, attached session IDs/packages, connected device/profile, permissions, and live event log

## Build, Test & Run

### Prerequisites
- Android SDK (`compileSdk 35`, `minSdk 28`, `targetSdk 35`)
- JDK 17
- Physical Android device with Bluetooth audio headphones/speaker recommended

### Run JVM Unit Tests
```bash
cd BTEQ
./gradlew test
```

### Build Debug APK
```bash
cd BTEQ
./gradlew assembleDebug
```

### Install & Launch on Device
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.example.bteq/.ui.MainActivity
```

## Rules Compliance
- Never sends commands to Bluetooth headphones (all EQ runs in Android audio effects on the phone)
- No root, no network permissions, no accounts
