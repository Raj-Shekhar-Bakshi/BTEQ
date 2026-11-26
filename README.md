# BTEQ — Per-Device Bluetooth Equalizer & Protocol Research

This repository contains **BTEQ**, an Android equalizer app that saves and auto-applies per-device Bluetooth audio profiles using Android's `DynamicsProcessing` Pre-EQ engine, alongside Bluetooth SPP / btsnoop protocol research tools and findings.

## Contents

- **[BTEQ/](BTEQ/README.md)** — Android Java application (`minSdk 28`, `targetSdk 35`) with:
  - Per-device EQ profiles keyed by Bluetooth MAC address (6-band / 10-band, `-12` to `+12 dB`, preamp, A/B Flat compare, JSON export/import)
  - Fixed built-in presets (`Flat`, `Bass Boost`, `Vocal`, `Treble`, `Zeb duke app flat`) plus reusable user-saved Custom EQ presets (`CustomPresetStore`)
  - Connected-device foreground service (`EqForegroundService`), external session binding, global session `0` fallback, and 24h auto-pruned diagnostics logs
- **`findings.md`**, **`findings2.md`**, **`report.html`**, **`ZEB-WHP_Bluetooth_Protocol_Analysis.pdf`** — Protocol and EQ persistence analysis notes
- **`btsnooz.py`**, **`parse_snoop.py`** — Utilities for extracting and decoding Bluetrum RFCOMM/SPP frames from Android `btsnoop` logs

## Running Unit Tests

```bash
cd BTEQ
./gradlew test
```
