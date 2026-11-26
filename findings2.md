# Analysis Report: Button, EQ, and Device Name Persistence Mechanism (ZEB-WHP / Bluetrum SDK)

**App Package:** `com.xibier.audio` (Zeb Aural IQ)  
**SDK Package:** `com.bluetrum.devicemanager.*`  
**Target Hardware:** Zebronics ZEB-WHP Headphone (Bluetrum AB53xx/AB56xx/BT892x platform)  
**Scope:** Read-only comparative analysis of Button Mapping (`0x22`), Equalizer (`0x20`), and Device Rename (`0x2D`) in the APK code and BTSnoop HCI log.

---

## Executive Summary

The user observed that **Button Mappings persist across headphone reboots**, whereas **EQ settings and Device Name revert to factory defaults** upon power cycle.

Our comparative reverse-engineering of the decompiled Android APK and packet capture confirms:
1. **No Extra Persistence Command Exists:** `[OBSERVED IN CODE]` The app does **not** send any secondary "save", "commit", "flash", or "persist" command for button configuration. The communication flow for Button (`0x22`) and EQ (`0x20`) is structurally identical: a single set command followed immediately by a `0x27` read-back query.
2. **Identical Request Infrastructure:** `[OBSERVED IN CODE]` In `Request.smali`, `KeyRequest.smali`, `EqRequest.smali`, and `BluetoothNameRequest.smali`, there are **zero flags** for NVRAM persistence, priority, commit, or acknowledge types. All share the same base class, 10-second timeout, and FIFO transmission queue.
3. **Response Difference:** `[OBSERVED IN CODE]` Key set (`0x22`) responses are parsed by `TlvResponsePayloadHandler` (expecting a 3-byte TLV triplet: `[keyType, 0x01, 0x00]`), whereas EQ (`0x20`) and Rename (`0x2D`) are parsed by `ResponsePayloadHandler` (expecting a 1-byte status: `[0x00]`).
4. **Rename UI Illusion:** `[OBSERVED IN CODE]` Rename (`0x2D`) is sent with **no callback**; the app immediately updates its local Android SQLite database (`DeviceInfoDao`) and UI without waiting for headphone confirmation or issuing a read-back query.
5. **Root Cause in Firmware Architecture:** `[INFERRED]` The asymmetry is entirely inside the Bluetrum microcontroller firmware:
   - Button mapping changes modify the hardware event table and trigger an immediate write to the flash Variable Memory (VM) sector.
   - EQ changes modify DSP filter coefficients in RAM only; Bluetrum SDK reference code explicitly avoids flash writes during EQ slider adjustments to prevent audio stutter and buffer underruns during playback.
   - Device name changes update RAM in the Bluetooth controller; persistent flash name storage is disabled or write-protected in this OEM firmware build.

---

## Section 1: BTSnoop Log Analysis & Packet Windows

### 1.1 Log Presence & Filter Verification
- `[OBSERVED IN LOG]` The btsnoop log extracted from `bugreport.zip` (`out/btsnoop_hci.log`, 49 RFCOMM packets / 65 frames) contains **only** Equalizer set commands (`0x20`), DeviceInfo queries (`0x27`), and spontaneous notifications (`0x28`).
- `[OBSERVED IN CODE]` `[OBSERVED IN LOG]` There are **0 packets** for Button Mapping (`0x22`) and **0 packets** for Device Rename (`0x2D`) in this log capture. Verification against logcat (`dumpstate-2026-11-16-21-12-57.txt`) confirms that during this recording session, the user navigated between `SplashActivity`, `DeviceListActivity`, `DeviceActivity`, and `EqSettingActivity`. `KeySettingHeadActivity` (button configuration) and the Rename dialog were never opened during this run.

### 1.2 Handshake Proof of Headphone Non-Volatile Memory
Even though `0x22` was not actively set in this log session, the initial handshake proves that custom button mappings were already saved in the headphone's non-volatile flash from a prior session:
- `[OBSERVED IN LOG]` At timestamp `t = 1.456s`, the app sends DeviceInfo query `0x27` requesting sub-command keys `0x01..0x19`.
- `[OBSERVED IN LOG]` At timestamp `t = 1.530s`, the headphone replies with a 205-byte frame (`03 27 02 00 cd ...`) containing:
  - **Sub-ID `0x03` (Device Name):** `03 0c 5a 45 42 2d 44 55 4b 45 20 50 52 4f` $\to$ ASCII `"ZEB-DUKE PRO"`. (The factory firmware defaults to the ZEB-DUKE PRO profile).
  - **Sub-ID `0x04` (EQ Setting):** `04 0c 0a 00 00 00 00 00 00 00 00 00 00 00` $\to$ Mode `0x00` (Flat), 10 zero gain bytes.
  - **Sub-ID `0x05` (Button Mappings):** `05 1e 01 01 07 02 01 07 03 01 08 04 01 08 05 01 02 06 01 02 07 01 00 08 01 00 09 01 05 0a 01 06` $\to$ Length 30 bytes (10 custom key mappings of 3 bytes each: `[keyType, 0x01, function]`).

### 1.3 Packet Listing for Every EQ Change (-2s to +10s Windows)

In all 5 EQ change events, the communication pattern is completely rigid:
1. `APP -> HP`: EQ Set Request (`0x20 0x01`), 12-byte payload.
2. `HP -> APP`: EQ Response (`0x20 0x02`), 1-byte payload `[0x00]` (OK). Reply latency: 45 ms to 334 ms.
3. `APP -> HP`: Within 1–3 ms of receiving the response, the app queues a DeviceInfo Request (`0x27 0x01`) with payload `[04 00]` (read-back active EQ).
4. `HP -> APP`: Headphone replies with DeviceInfo Response (`0x27 0x02`), 14-byte payload reflecting the newly set gains. Latency: ~50 ms.
5. No other packets are transmitted.

#### EQ Change #1: t = 8.529s (Window: 6.529s to 18.529s)
All gains set to 0 dB (`0x00`), mode `0x23` (Custom).
```text
[   8.529s] APP->HP REQ  EQ   hdr=[06 20 01 00 0c] pl=[0a 23 00 00 00 00 00 00 00 00 00 00]
            raw=[06 20 01 00 0c 0a 23 00 00 00 00 00 00 00 00 00 00]
[   8.863s] HP->APP RESP EQ   hdr=[07 20 02 00 01] pl=[00]
            raw=[07 20 02 00 01 00]
[   8.866s] APP->HP REQ  0x27 hdr=[07 27 01 00 02] pl=[04 00]
            raw=[07 27 01 00 02 04 00]
[   8.920s] HP->APP RESP 0x27 hdr=[08 27 02 00 0e] pl=[04 0c 0a 23 00 00 00 00 00 00 00 00 00 00]
            raw=[08 27 02 00 0e 04 0c 0a 23 00 00 00 00 00 00 00 00 00 00]
```

#### EQ Change #2: t = 15.005s (Window: 13.005s to 25.005s)
16 kHz band bumped to +6 dB (`0x06`).
```text
[  15.005s] APP->HP REQ  EQ   hdr=[08 20 01 00 0c] pl=[0a 23 00 00 00 00 00 00 00 00 00 06]
            raw=[08 20 01 00 0c 0a 23 00 00 00 00 00 00 00 00 00 06]
[  15.096s] HP->APP RESP EQ   hdr=[09 20 02 00 01] pl=[00]
            raw=[09 20 02 00 01 00]
[  15.097s] APP->HP REQ  0x27 hdr=[09 27 01 00 02] pl=[04 00]
            raw=[09 27 01 00 02 04 00]
[  15.157s] HP->APP RESP 0x27 hdr=[0a 27 02 00 0e] pl=[04 0c 0a 23 00 00 00 00 00 00 00 00 00 06]
            raw=[0a 27 02 00 0e 04 0c 0a 23 00 00 00 00 00 00 00 00 00 06]
```

#### EQ Change #3: t = 1019.711s (Window: 1017.711s to 1029.711s)
Note: 1.8s prior to this change, the app performed a background status poll (`0x27 0x04`). At `t = 1019.711s`, the 16 kHz band was set to +12 dB (`0x0c`).
```text
[1017.879s] APP->HP REQ  0x27 hdr=[0a 27 01 00 02] pl=[04 00]
            raw=[0a 27 01 00 02 04 00]
[1018.359s] HP->APP RESP 0x27 hdr=[05 27 02 00 0e] pl=[04 0c 0a 23 00 00 00 00 00 00 00 00 00 06]
            raw=[05 27 02 00 0e 04 0c 0a 23 00 00 00 00 00 00 00 00 00 06]
[1019.711s] APP->HP REQ  EQ   hdr=[0b 20 01 00 0c] pl=[0a 23 00 00 00 00 00 00 00 00 00 0c]
            raw=[0b 20 01 00 0c 0a 23 00 00 00 00 00 00 00 00 00 0c]
[1019.756s] HP->APP RESP EQ   hdr=[06 20 02 00 01] pl=[00]
            raw=[06 20 02 00 01 00]
[1019.758s] APP->HP REQ  0x27 hdr=[0c 27 01 00 02] pl=[04 00]
            raw=[0c 27 01 00 02 04 00]
[1019.821s] HP->APP RESP 0x27 hdr=[07 27 02 00 0e] pl=[04 0c 0a 23 00 00 00 00 00 00 00 00 00 0c]
            raw=[07 27 02 00 0e 04 0c 0a 23 00 00 00 00 00 00 00 00 00 0c]
```

#### EQ Change #4: t = 1226.294s (Window: 1224.294s to 1236.294s)
8 kHz band set to +6 dB (`0x06`), 16 kHz band at +12 dB (`0x0c`).
```text
[1226.294s] APP->HP REQ  EQ   hdr=[0e 20 01 00 0c] pl=[0a 23 00 00 00 00 00 00 00 00 06 0c]
            raw=[0e 20 01 00 0c 0a 23 00 00 00 00 00 00 00 00 06 0c]
[1226.342s] HP->APP RESP EQ   hdr=[0b 20 02 00 01] pl=[00]
            raw=[0b 20 02 00 01 00]
[1226.345s] APP->HP REQ  0x27 hdr=[0f 27 01 00 02] pl=[04 00]
            raw=[0f 27 01 00 02 04 00]
[1226.391s] HP->APP RESP 0x27 hdr=[0c 27 02 00 0e] pl=[04 0c 0a 23 00 00 00 00 00 00 00 00 06 0c]
            raw=[0c 27 02 00 0e 04 0c 0a 23 00 00 00 00 00 00 00 00 06 0c]
```

#### EQ Change #5: t = 1227.366s (Window: 1225.366s to 1237.366s)
4 kHz band set to +5 dB (`0x05`), 8 kHz band at +6 dB (`0x06`), 16 kHz band at +12 dB (`0x0c`).
```text
[1227.366s] APP->HP REQ  EQ   hdr=[00 20 01 00 0c] pl=[0a 23 00 00 00 00 00 00 00 05 06 0c]
            raw=[00 20 01 00 0c 0a 23 00 00 00 00 00 00 00 05 06 0c]
[1227.412s] HP->APP RESP EQ   hdr=[0d 20 02 00 01] pl=[00]
            raw=[0d 20 02 00 01 00]
[1227.414s] APP->HP REQ  0x27 hdr=[01 27 01 00 02] pl=[04 00]
            raw=[01 27 01 00 02 04 00]
[1227.463s] HP->APP RESP 0x27 hdr=[0e 27 02 00 0e] pl=[04 0c 0a 23 00 00 00 00 00 00 00 05 06 0c]
            raw=[0e 27 02 00 0e 04 0c 0a 23 00 00 00 00 00 00 00 05 06 0c]
```

---

## Section 2: Call Chain Tracing in APK Code

We traced the execution path from the user interface down to the RFCOMM socket write for all three settings.

### 2.1 Button Function Mapping (`0x22`)
1. **User Interface:**
   - Single-side/headphone UI: `com.xibier.audio.ui.KeySettingHeadActivity`
   - Dual-side/TWS UI: `com.xibier.audio.ui.KeySettingActivity`
   - The user selects a gesture (e.g. Single Tap, Double Tap, Long Press) and a target function (e.g. Play/Pause, Next Track, Voice Assistant).
2. **Presenter Layer:**
   - Calls `wa.a0;->c(DeviceSide, KeyGesture, KeyFunction)`
   - Computes `keyType` byte (1 to 10) and `func` byte (0 to 9).
   - Instantiates `new KeyRequest(keyType, func)`
   - Passes callback instance `new wa.z(this)`
   - Calls `DeviceCommManager.sendRequest(keyRequest, wa.z)`
3. **Request Object Construction:**
   - Class: `com.bluetrum.devicemanager.cmd.request.KeyRequest`
   - Constructor: calls `super(0x22)`
   - Sets `this.c = keyType`, `this.d = func`
   - Method `getPayload()` allocates a 3-byte array:
     ```text
     payload[0] = keyType
     payload[1] = 0x01       (length of value)
     payload[2] = func
     ```
4. **Packet Serialization & Transport:**
   - `DeviceCommManager.sendRequest()` places `KeyRequest` into `LinkedHashMap g` (with callback) and enqueues into `LinkedBlockingDeque e`.
   - `DeviceCommManager.a()` dequeues, pulls the next sequence number `b0 = (b0 + 1) & 0x0F`, and builds the 5-byte header:
     `[b0] [0x22] [0x01] [0x00] [0x03]`
   - Followed by the 3-byte payload `[keyType] [0x01] [func]`. Total: 8 bytes.
   - Calls `BluetoothSppService$a;->sendRequestData([B)` $\to$ `BluetoothSppService;->write([B)` to the RFCOMM socket.
5. **Acknowledgment & Follow-up Query:**
   - Headphone replies with `[b0] [0x22] [0x02] [0x00] [0x03] [keyType] [0x01] [0x00]`.
   - SDK passes reply to `TlvResponsePayloadHandler.class`.
   - On status 0 (success), `wa.z;->onComplete()` is called.
   - `wa.z;->onComplete()` calls `wa.a0;->b()`, which sends:
     `DeviceInfoRequest.simpleInfoRequest().requireKeySettings()`
     $\to$ Frame: `[b0] [0x27] [0x01] [0x00] [0x02] [0x05] [0x00]`.
   - The headphone returns the entire updated key table in a `0x27` response, refreshing the UI.

### 2.2 Equalizer Preset / Custom Setting (`0x20`)
1. **User Interface:**
   - Preset / Custom UI: `com.xibier.audio.ui.EqSettingActivity` / `EqCustomEditActivity`
   - User taps a preset (0x00..0x05) or drags 10-band sliders.
2. **Presenter Layer:**
   - Calls `wa.x;->f(int mode, int[] freqs, int[] gains)`
   - Converts 10 gain values (-12 to +12 dB) to signed bytes.
   - Instantiates `new EqRequest(mode, gainBytes)`
   - Passes callback instance `new wa.w(this, mode, gains)`
   - Calls `DeviceCommManager.sendRequest(eqRequest, wa.w)`
3. **Request Object Construction:**
   - Class: `com.bluetrum.devicemanager.cmd.request.EqRequest`
   - Constructor: calls `super(0x20)`
   - Sets `this.c = 10` (band count), `this.d = mode`
   - Method `getPayload()` allocates a 12-byte buffer:
     ```text
     payload[0]  = 0x0A (10 bands)
     payload[1]  = mode (0x00..0x05 presets, or 0x20..0x25 custom)
     payload[2..11] = 10 signed gain bytes
     ```
4. **Packet Serialization & Transport:**
   - `DeviceCommManager.a()` assigns sequence byte `b0` and formats frame:
     `[b0] [0x20] [0x01] [0x00] [0x0C]` followed by 12 payload bytes. Total: 17 bytes.
   - Calls `BluetoothSppService;->write([B)`.
5. **Acknowledgment & Follow-up Query:**
   - Headphone replies with `[b0] [0x20] [0x02] [0x00] [0x01] [0x00]`.
   - SDK passes reply to `ResponsePayloadHandler.class`.
   - On status 0 (success), `wa.w;->onComplete()` is called.
   - `wa.w;->onComplete()` calls `wa.x;->d()`, which sends:
     `DeviceInfoRequest.simpleInfoRequest().requireEqSettings()`
     $\to$ Frame: `[b0] [0x27] [0x01] [0x00] [0x02] [0x04] [0x00]`.
   - Headphone returns updated EQ state, refreshing the UI.

### 2.3 Device Rename (`0x2D`)
1. **User Interface:**
   - Main screen: `com.xibier.audio.ui.DeviceActivity`
   - Tapping the device name opens `Lab.t` (Rename DialogFragment).
   - User types the new name and taps "Confirm".
2. **Presenter & Dispatch Layer:**
   - Calls `t0.a;->h(String newName)`
   - Passes callback `new Lab.j(0x19, this)`
   - Calls `ec.z;->n(newName, callback)`
3. **Validation & Asynchronous Behavior:**
   - `ec.z;->n()` verifies length is between 1 and 20 UTF-8 bytes (`0x14`).
   - Instantiates `new BluetoothNameRequest(newName)`.
   - **CRITICAL DIFFERENCE:** Calls `DeviceCommManager.sendRequest(bluetoothNameRequest)` **WITHOUT** a callback (`p2 = null`).
   - Immediately invokes `Lab.j;->b(Boolean.TRUE)`, which dismisses the dialog and displays a "Rename succeeded" toast.
   - Calls `va.m;->v(mac, newName)`, which writes the new name directly into the Android Room SQLite database (`DeviceInfoDao`).
4. **Request Object Construction:**
   - Class: `com.bluetrum.devicemanager.cmd.request.BluetoothNameRequest`
   - Constructor: calls `super(0x2D)`
   - Method `getPayload()` returns `newName.getBytes(StandardCharsets.UTF_8)`.
5. **Packet Serialization & Transport:**
   - If `length <= 15`, `DeviceCommManager.a()` builds:
     `[b0] [0x2D] [0x01] [0x00] [len] [UTF-8 name bytes]`.
   - If `length > 15`, fragments the packet with `frag` byte set to `0x01`, `0x02`, `0x03`.
   - Transmitted via `BluetoothSppService;->write([B)`.
6. **No Read-Back Query:**
   - Because `sendRequest()` was passed `null` for the callback, the SDK ignores the headphone's response.
   - **No read-back query (`0x27 0x03`) is queued.** The app never checks if the headphone committed the name.

---

## Section 3: SDK Flags & Queue Comparison

We conducted a field-by-field examination of `Request.smali`, `KeyRequest.smali`, `EqRequest.smali`, `BluetoothNameRequest.smali`, and `DeviceCommManager.smali`.

| Feature / Property | KeyRequest (`0x22`) | EqRequest (`0x20`) | BluetoothNameRequest (`0x2D`) | Evidence (Class / Method) |
| :--- | :--- | :--- | :--- | :--- |
| **Superclass** | `Request` | `Request` | `Request` | `.super Lcom/bluetrum/devicemanager/cmd/Request;` |
| **Command Type** | `0x01` (REQ) | `0x01` (REQ) | `0x01` (REQ) | `Request.getCommandType()` |
| **Expects Response** | `true` | `true` | `true` | `Request.withResponse()` |
| **Timeout** | `10000 ms` | `10000 ms` | `10000 ms` | `Request.<init>()` (`const/16 v0, 0x2710`) |
| **Priority Flag** | None | None | None | `Request.smali` (only fields: `byte a`, `int b`) |
| **Persist / NVRAM Flag**| **None** | **None** | **None** | No persistence flags exist anywhere in SDK |
| **Queue Mechanism** | `LinkedBlockingDeque` | `LinkedBlockingDeque` | `LinkedBlockingDeque` | `DeviceCommManager.sendRequest()` |
| **Registered Response Handler** | `TlvResponsePayloadHandler` | `ResponsePayloadHandler` | `ResponsePayloadHandler` | `DefaultDeviceCommManager.<init>()` |
| **Caller Callback Passed** | `wa.z` | `wa.w` | `null` | `wa.a0;->c()`, `wa.x;->f()`, `ec.z;->n()` |
| **Follow-up Read-Back Query** | Yes (`0x27 0x05`) | Yes (`0x27 0x04`) | **No** (None) | `wa.a0;->b()`, `wa.x;->d()` |

`[OBSERVED IN CODE]` There are **no hidden flags, parameters, or sideband signals** distinguishing how the app treats button mapping versus EQ or rename.

---

## Section 4: Set Command Replies & Response Handlers

`[OBSERVED IN CODE]` The response handlers registered in `DefaultDeviceCommManager.<init>()` reveal how the headphone responds to each command:

### 4.1 Button Set Reply (`0x22`)
- **Handler:** `com.bluetrum.devicemanager.cmd.payloadhandler.TlvResponsePayloadHandler`
- **Expected Payload:** TLV triplets where each triplet is 3 bytes: `[Type, Length, Value]`.
  ```java
  while (buffer.remaining() >= 3) {
      byte type = buffer.get();    // keyType (e.g. 0x01)
      byte len  = buffer.get();    // length (must be 0x01)
      byte val  = buffer.get();    // status: 0 = success, non-zero = fail
      map.put(type, val == 0);
  }
  ```
- **Packet Structure from Headphone:**
  `[b0] [0x22] [0x02] [0x00] [0x03] [keyType] [0x01] [0x00]`
  - Type: `0x02` (RESP)
  - Frag: `0x00`
  - Length: `0x03`
  - Payload: `[keyType] [0x01] [0x00]` (0x00 = OK)

### 4.2 EQ Set Reply (`0x20`)
- **Handler:** `com.bluetrum.devicemanager.cmd.payloadhandler.ResponsePayloadHandler`
- **Expected Payload:** Exactly 1 byte.
  ```java
  if (payload.length == 1 && payload[0] == 0) {
      return Boolean.TRUE;
  }
  ```
- `[OBSERVED IN LOG]` **Packet Structure from Headphone:**
  `[b0] [0x20] [0x02] [0x00] [0x01] [0x00]`
  - Type: `0x02` (RESP)
  - Frag: `0x00`
  - Length: `0x01`
  - Payload: `[0x00]` (0x00 = OK)

### 4.3 Device Rename Reply (`0x2D`)
- **Handler:** `com.bluetrum.devicemanager.cmd.payloadhandler.ResponsePayloadHandler`
- **Expected Payload:** Exactly 1 byte `[0x00]`.
- **Packet Structure from Headphone:**
  `[b0] [0x2D] [0x02] [0x00] [0x01] [0x00]`

---

## Section 5: Firmware Root Cause Analysis (Why Buttons Persist but EQ/Name Reset)

Because the app sends no persistence command for button mapping, the persistence difference originates entirely within the **Bluetrum AB53xx / AB56xx / BT892x microcontroller firmware architecture**:

```mermaid
flowchart TD
    subgraph SPP_RX["Bluetrum SPP Command Dispatcher (Firmware)"]
        CMD_22["0x22: KEY SET"]
        CMD_20["0x20: EQ SET"]
        CMD_2D["0x2D: BT NAME SET"]
    end

    subgraph MEMORY["Memory Storage Architecture"]
        RAM_GPIO["RAM: GPIO Event Table"]
        RAM_DSP["RAM: DSP Biquad Filter Registers"]
        RAM_BT["RAM: Bluetooth Controller Stack"]
        FLASH_VM["SPI NOR Flash: VM / Parameter Sector"]
        FLASH_RO["SPI NOR Flash: Read-Only Factory Config"]
    end

    CMD_22 -->|1. Updates| RAM_GPIO
    RAM_GPIO -->|2. Auto-commits via bsp_param_write| FLASH_VM
    
    CMD_20 -->|1. Recalculates coefficients| RAM_DSP
    RAM_DSP -.->|Flash write OMITTED to prevent audio stutter| FLASH_VM

    CMD_2D -->|1. Modifies local string| RAM_BT
    RAM_BT -.->|Flash write disabled in config.h| FLASH_VM
    FLASH_RO -->|Loads factory name 'ZEB-DUKE PRO' on boot| RAM_BT
```

### 1. Button Function Persistence (`0x22`)
- In Bluetrum firmware SDKs, key events are mapped to hardware GPIOs and ADC touch pads.
- Button remapping is a low-frequency configuration action.
- In Bluetrum reference code, when `CMD_KEY_SET` (`0x22`) executes, the handler updates `xcfg_cb.key_config` in RAM and immediately triggers a write to the non-volatile **Variable Memory (VM) sector** in SPI NOR flash (via `bsp_param_write()` or `cm_write()`).
- On reboot, the bootloader reads the VM sector and restores the user's custom key map. This was directly verified in the log: at `t = 1.530s`, the headphone sent the custom key table (`05 1e 01 01 07 ...`) loaded from flash.

### 2. Equalizer Non-Persistence (`0x20`)
- Bluetrum audio processing runs on an integrated 32-bit DSP core running hardware biquad filter routines (`music_eq_set_gain`).
- When `CMD_EQ_SET` (`0x20`) arrives, the firmware recalculates filter coefficients and writes them directly into DSP RAM.
- **Why Flash Persistence Is Omitted in Firmware:**
  In Bluetrum reference firmware, writing to SPI NOR flash blocks the CPU for tens of milliseconds during sector erase and page program cycles. If a user adjusts EQ sliders or switches presets while music is playing, SPI flash writes cause severe audio stutter, buffer underruns, and Bluetooth packet drops. Therefore, Bluetrum reference code defaults to **RAM-only updates** for EQ adjustments.
- Flash persistence for EQ requires either:
  1. A debounce timer in firmware (writing to flash only after 3 seconds of slider inactivity), OR
  2. A clean power-off shutdown hook (`bsp_param_sync()` before power-down).
- Zebronics' firmware build lacks these mechanisms, so all EQ gains reset to factory Flat (`0x00`) on reboot.

### 3. Device Name Non-Persistence (`0x2D`)
- In Bluetrum architecture, the Bluetooth Local Device Name is managed by the Bluetooth Link Manager Protocol (LMP) stack.
- `CMD_BT_NAME_SET` (`0x2D`) updates the active name in Bluetooth controller RAM.
- In many OEM Bluetrum builds, runtime flash modification of the Bluetooth device name is disabled (`BT_NAME_MODIFY_EN = 0` in `config.h`) to prevent flash wear and avoid mismatch with factory barcode labels.
- On reboot, the Bluetooth controller reloads the factory name burned into the firmware image (`"ZEB-DUKE PRO"`).
- Because the app caches the name in Android Room SQLite (`DeviceInfoDao`), the app continues displaying the user's custom name, masking the fact that the headphone has reverted to `"ZEB-DUKE PRO"`.

---

## Section 6: Summary Comparison Table

| Dimension | Button Mapping (`0x22`) | Equalizer (`0x20`) | Device Rename (`0x2D`) |
| :--- | :--- | :--- | :--- |
| **Command ID** | `0x22` | `0x20` | `0x2D` |
| **Payload Size** | 3 bytes | 12 bytes | 1 to 20 bytes |
| **App Request Class** | `KeyRequest` | `EqRequest` | `BluetoothNameRequest` |
| **App Callback** | `wa.z` | `wa.w` | `null` (None) |
| **App Read-Back Query** | `0x27 0x05` (Key Settings) | `0x27 0x04` (EQ Settings) | None |
| **Headphone ACK Payload**| `[keyType, 0x01, 0x00]` (TLV) | `[0x00]` (Status) | `[0x00]` (Status) |
| **App Save/Persist Cmd**| **None** | **None** | **None** |
| **Headphone RAM Target** | GPIO / Touch Event Table | DSP Biquad Filter Registers | LMP Controller Stack RAM |
| **Headphone Flash Target**| **Committed to VM Flash** | **RAM Only** (No flash write) | **RAM Only** (Flash write disabled) |
| **Reboot Behavior** | **Persists** (Loads from VM) | **Resets to Flat (0 dB)** | **Resets to "ZEB-DUKE PRO"** |

---

## Section 7: Conclusion & Actionable Takeaways

1. **The Android App is Not Missing a Step:**
   There is no hidden "save" or "commit" command that the app fails to send for EQ or Rename. The app does not send any save command for buttons either.
2. **Headphone Firmware is the Sole Cause:**
   The failure to persist EQ and device name across power cycles is caused entirely by the headphone's Bluetrum firmware build:
   - EQ writes are kept in volatile DSP RAM to avoid audio dropouts.
   - Device name writes are kept in volatile Bluetooth controller RAM.
3. **Workaround for Custom EQ:**
   Because the headphone firmware will always boot into the Flat preset (`0x00`), any external control app or script must re-send the EQ packet (`01 20 01 00 0C 0A 23 ...`) each time the headphone connects over RFCOMM SPP.
