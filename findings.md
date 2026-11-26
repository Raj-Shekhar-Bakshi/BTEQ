# Reverse Engineering & Protocol Analysis Report: Zeb Aural IQ & Bluetrum SPP Protocol

**Target Application:** `com.xibier.audio` (Zeb Aural IQ v1.0.23)  
**Target Hardware:** Zebronics Headphone (Model ZEB-WHP / Product ID 2, identifying as "ZEB-DUKE PRO")  
**Chipset Family:** Bluetrum Technology (AB53xx / AB56xx / BT892x series)  
**SDK Package:** `com.bluetrum.devicemanager.*`  
**Log Analyzed:** `out/btsnoop_hci.log` (RFCOMM / SPP capture)  

---

## STEP 0 — Parser Sync Fix & Raw Byte Analysis

### Root Cause of Parser Desync
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/e.smali`, `smali_out/com/bluetrum/devicemanager/DeviceCommManager.smali`  
In `parse_snoop.py`, the initial frame validation logic contained:
```python
if typ not in TYPES or n > 15:
    del buf[0] # resync
```
While the default Bluetrum frame payload slice limit before MTU negotiation is 15 bytes (`this.a = 15` in `e.smali`), the very first transaction negotiates the RFCOMM MTU to 255 bytes via query `INFO_MAX_PACKET_SIZE` (`0xFF`). Once negotiated, the app sends frames with payload lengths up to 250 bytes.

At timestamp `t = 1.456s`, the app transmits `DeviceInfoRequest.defaultInfoRequest()`, requesting 28 distinct device parameters (56 bytes payload). Because `n = 56` (`0x38`), the old parser rejected the frame, dropped bytes one by one, and fell into a false frame alignment:
- The byte sequence was `02 27 01 00 38 01 00 02 00 03 ...`
- Dropping the first 3 bytes (`02 27 01`) left `00 38 01 00 02 00 03 ...`
- The parser falsely interpreted this as: `seq = 0x00`, `cmd = 0x38`, `typ = 0x01` (REQ), `frag = 0x00`, `len = 0x02`, `payload = 00 03`.

### Parser Resolution
`[OBSERVED IN CODE]` `parse_snoop.py`  
1. Added `--raw` CLI option to stream raw RFCOMM payloads with timestamps, directions, and DLCI without frame parsing.
2. Updated `parse_frames` payload length limit from `n > 15` to `n > 250`. With this fix, 100% of frames (all 65 frames across 49 RFCOMM packets) decode cleanly without losing sync.

### Raw RFCOMM Payloads (`1.456s` to First EQ Packet `8.529s`)
`[OBSERVED IN LOG]` `out/btsnoop_hci.log` via `python parse_snoop.py out/btsnoop_hci.log --raw`:

```text
1.456s APP->HP dlci= 2 len= 61 02 27 01 00 38 01 00 02 00 03 00 04 00 05 00 06 00 07 00 08 00 09 00 0a 00 0b 00 0c 00 0d 00 0e 00 0f 00 10 00 11 00 12 00 13 00 14 00 15 00 16 00 17 00 18 00 19 00 fe 00 1c 00 1d 00
1.530s HP->APP dlci= 2 len=210 03 27 02 00 cd 01 03 28 28 00 02 04 01 00 00 00 03 0c 5a 45 42 2d 44 55 4b 45 20 50 52 4f 04 0c 0a 00 00 00 00 00 00 00 00 00 00 00 05 1e 01 01 07 02 01 07 03 01 08 04 01 08 05 01 02 06 01 02 07 01 00 08 01 00 09 01 05 0a 01 06 06 01 0c 08 01 00 0c 01 00 0d 01 00 0e 01 00 0f 01 01 10 04 cd d1 94 c0 11 01 fc 12 01 fc 13 01 04 14 01 03 15 59 0a 00 00 00 00 00 00 00 00 00 00 00 01 03 01 00 fe fc fc fe 00 01 02 02 fe 00 02 04 fe fe 00 00 04 04 03 00 00 00 04 04 04 00 02 03 04 04 00 08 08 04 00 00 00 00 02 02 05 fe 00 00 02 02 00 00 00 04 04 20 ff ff 02 ff f6 f4 0c 0c 0c 0c 21 03 04 03 ff f6 f4 0c 0c 0c 0c 16 01 00 fe 02 08 00
1.531s APP->HP dlci= 2 len=  7 03 27 01 00 02 04 00
1.585s HP->APP dlci= 2 len= 19 04 27 02 00 0e 04 0c 0a 00 00 00 00 00 00 00 00 00 00 00
1.587s APP->HP dlci= 2 len=  7 04 27 01 00 02 01 00
1.626s HP->APP dlci= 2 len= 10 05 27 02 00 05 01 03 28 28 00
2.984s APP->HP dlci= 2 len=  7 05 27 01 00 02 04 00
3.018s HP->APP dlci= 2 len= 19 06 27 02 00 0e 04 0c 0a 00 00 00 00 00 00 00 00 00 00 00
8.529s APP->HP dlci= 2 len= 17 06 20 01 00 0c 0a 23 00 00 00 00 00 00 00 00 00 00
```

### Re-decoded Frames
`[OBSERVED IN LOG]` `out/btsnoop_hci.log` via `python parse_snoop.py out/btsnoop_hci.log`:

```text
1.456s APP->HP REQ   0x27 b0=0x02 frag=0x00 len=56  payload: [28 x 2-byte query keys: 01 00 02 00 ... 1d 00]
1.530s HP->APP RESP  0x27 b0=0x03 frag=0x00 len=205 payload: [TLV blocks for all requested device info parameters]
1.531s APP->HP REQ   0x27 b0=0x03 frag=0x00 len= 2  payload: 04 00 (Query INFO_EQ_SETTING)
1.585s HP->APP RESP  0x27 b0=0x04 frag=0x00 len=14  payload: 04 0c 0a 00 00 00 00 00 00 00 00 00 00 00 (EQ: 10 bands, mode 0x00, 0 dB)
1.587s APP->HP REQ   0x27 b0=0x04 frag=0x00 len= 2  payload: 01 00 (Query INFO_DEVICE_POWER)
1.626s HP->APP RESP  0x27 b0=0x05 frag=0x00 len= 5  payload: 01 03 28 28 00 (Battery: L=40%, R=40%, normal)
2.984s APP->HP REQ   0x27 b0=0x05 frag=0x00 len= 2  payload: 04 00 (Query INFO_EQ_SETTING)
3.018s HP->APP RESP  0x27 b0=0x06 frag=0x00 len=14  payload: 04 0c 0a 00 00 00 00 00 00 00 00 00 00 00 (EQ: 10 bands, mode 0x00, 0 dB)
8.529s APP->HP REQ   EQ   b0=0x06 frag=0x00 len=12  payload: 0a 23 00 00 00 00 00 00 00 00 00 00
       EQ bands=10 mode=0x23 gains(dB): 31=+0, 63=+0, 125=+0, 250=+0, 500=+0, 1k=+0, 2k=+0, 4k=+0, 8k=+0, 16k=+0
```

---

## Q1 — Save / Persist Command & Lifecycle Analysis

### Exhaustive Codebase & Smali Search
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/*`, `smali_out/com/xibier/audio/*`  
A complete search across all decompiled smali classes in `com.bluetrum.devicemanager` and `com.xibier.audio` was executed for terms: `save`, `store`, `flash`, `persist`, `commit`, `apply`, `sync`, `config`, `default`, and `reset`.

Findings:
1. **No Save/Persist Request Class:**
   All outgoing requests extend `com.bluetrum.devicemanager.cmd.Request`. There are exactly 26 Request subclasses. None of them represent a save, flash, or commit command.
2. **String Pool "Save" Occurrences:**
   Strings such as `"Eq save successful"`, `"is_custom_save"`, and `"custom_list"` reside exclusively in:
   - `smali_out/com/xibier/audio/ui/EqCustomEditActivity.smali`
   - `smali_out/com/xibier/audio/ui/EqSettingActivity.smali`
   Tracing their call sites reveals they only serialize user-created custom EQ profiles to Android local storage via `com.yscoco.lib.util.SpUtil` (`SharedPreferences`) and the local Room SQLite database (`AppDatabase` / `EqInfoDao`). No command packet is ever sent to the headphone during these operations.
3. **UI Screen Exit & Disconnect Actions:**
   - In `EqSettingActivity`, `EqCustomEditActivity`, `KeySettingActivity`, and `MoreSettingActivity`: The `onPause()` and `onDestroy()` lifecycle methods invoke standard view teardown and unregister event listeners. Neither activity sends any frame upon exit.
   - In `BluetoothSppService;->stop()` and `BluetoothSppService;->a()` (disconnect): The app closes the `BluetoothSocket` immediately via `socket.close()`. It transmits zero disconnect or sync frames.
   - When an EQ update packet (`0x20`) is sent by `wa/x;->f()`, the callback `wa/w;->onComplete()` triggers `wa/x;->d()`, which sends `0x27` with sub-ID `0x04` to read back the active EQ from RAM. No secondary save packet is ever triggered.

### Complete Catalog of Commands Transmitted by App
`[OBSERVED IN CODE]` `com.bluetrum.devicemanager.cmd.Command`, `com.bluetrum.devicemanager.cmd.request.*`

| Command ID | Command Constant | Request Class | Description / Payload Format |
| :---: | :--- | :--- | :--- |
| `0x20` | `COMMAND_EQ` | `EqRequest` | Sets EQ band gains: `[bands (1B)][mode (1B)][gains (10B)]`. |
| `0x21` | `COMMAND_MUSIC_CONTROL` | `MusicControlRequest` | Play/pause, track skip, volume control: `[action (1B)]`. |
| `0x22` | `COMMAND_KEY` | `KeyRequest` | Button/touch function mapping: `[key_type (1B)][0x01][function (1B)]`. |
| `0x23` | `COMMAND_AUTO_SHUTDOWN` | `AutoShutdownRequest` | Sets auto-power-off timer: `[minutes (1B)]`. (Unused in ZEB-WHP UI). |
| `0x24` | `COMMAND_FACTORY_RESET` | `FactoryResetRequest` | Triggers hardware factory reset. Payload: empty (`0` bytes). |
| `0x25` | `COMMAND_WORK_MODE` | `WorkModeRequest` | Switches audio work mode (Normal vs Game / Low Latency): `[mode (1B)]`. |
| `0x26` | `COMMAND_IN_EAR_DETECT` | `InEarDetectRequest` | Enables/disables in-ear optical sensor: `[enable (1B)]`. |
| `0x27` | `COMMAND_DEVICE_INFO` | `DeviceInfoRequest` | Queries device state/parameters: Array of `[sub_id (1B)][0x00]`. |
| `0x28` | `COMMAND_NOTIFY` | *(Inbound only)* | Inbound unsolicited device status notifications (TLV format). |
| `0x29` | `COMMAND_LANGUAGE` | `LanguageRequest` | Selects voice prompt language: `[lang_id (1B)]`. |
| `0x2A` | `COMMAND_FIND_DEVICE` | `FindDeviceRequest` | Beeps left/right earbud: `[side (1B)][action (1B)]`. |
| `0x2B` | `COMMAND_AUTO_ANSWER` | `AutoAnswerRequest` | Enables/disables auto-answering calls: `[enable (1B)]`. |
| `0x2C` | `COMMAND_ANC_MODE` | `AncModeRequest` | Sets Active Noise Cancellation mode (Off/ANC/Ambient): `[mode (1B)]`. |
| `0x2D` | `COMMAND_BLUETOOTH_NAME` | `BluetoothNameRequest`| Updates Bluetooth device broadcast name: UTF-8 name bytes. |
| `0x2E` | `COMMAND_LED_MODE` | `LedModeRequest` | Controls LED light patterns/switch: `[mode (1B)]`. |
| `0x2F` | `COMMAND_CLEAR_PAIR_RECORD` | `ClearPairRecordRequest` | Clears Bluetooth host pairing tables: empty (`0` bytes). |
| `0x30` | `COMMAND_ANC_GAIN` | `AncGainRequest` | Sets ANC gain attenuation level: `[level (1B)]`. |
| `0x31` | `COMMAND_TRANSPARENCY_GAIN` | `TransparencyGainRequest` | Sets Ambient Transparency gain level: `[level (1B)]`. |
| `0x32` | `COMMAND_SOUND_EFFECT_3D` | `SoundEffect3dRequest` | Toggles spatial / 3D audio processing: `[enable (1B)]`. |
| `0x33` | `COMMAND_ONE_DRAG_TWO` | `OneDragTwoRequest` | Toggles multipoint dual-connection: `[enable (1B)]`. |
| `0x34` | `COMMAND_WARNING_TONE` | `WarningToneRequest` | Sets volume level of warning/prompt tones: `[level (1B)]`. |
| `0x35` | `COMMAND_DISABLE_TOUCH` | `DisableTouchRequest` | Locks/disables touch panel inputs: `[disable (1B)]`. |
| `0x37` | `COMMAND_CUSTOM` | `CustomRequest` | Generic vendor passthrough. (Defined in SDK, unused in app). |
| `0x51` | `COMMAND_MAX_VOLUME_SWITCH` | `MaxVolumeSwitchRequest` | Enables/disables hearing health max volume limit: `[enable (1B)]`. |
| `0x52` | `COMMAND_MAX_VOLUME_LIMIT` | `MaxVolumeLimitRequest` | Sets decibel threshold for max volume: `[level (1B)]`. |

### Persistence Verdict
`[INFERRED]`  
In standard Bluetrum SDK architectures, persistent settings (EQ calibration, customized button mappings, device name) are intended to be committed to Flash/NVRAM on the microcontroller directly by the firmware upon receiving the respective set command (`0x20`, `0x22`, `0x2D`), or flushed during a controlled power-down sequence. Because no separate commit command exists in the Bluetrum protocol, the fact that ZEB-WHP resets settings on power-off indicates that the headphone firmware either omits the NVRAM flash write routine for these commands or that its internal flash configuration sector is read-only / unmapped for user parameters in this specific firmware build.

---

## Q2 — Commands 0x27 (DeviceInfo), 0x28 (Notify), and 0x38 (Length Field)

### Command 0x27 (`COMMAND_DEVICE_INFO`)
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/cmd/Command.smali`, `DeviceInfoRequest.smali`  
Command `0x27` is the central telemetry and state query mechanism.

#### Request Format
App sends: `[b0][0x27][0x01][frag][len][Query Array]`  
Each query item is a 2-byte tuple: `[Key_ID (1B)][0x00 (1B)]`.

#### Response Format
Headphone replies: `[b0][0x27][0x02][frag][len][TLV Stream]`  
Payload is structured as concatenated TLV entries: `[Key_ID (1B)][Length (1B)][Value (Length bytes)]`.

#### Key ID Catalog (`INFO_*`)
- `0x01` (`INFO_DEVICE_POWER`): Battery levels (e.g. `01 03 28 28 00` -> Left 40%, Right 40%, normal).
- `0x02` (`INFO_FIRMWARE_VERSION`): Firmware build version integer / bytes.
- `0x03` (`INFO_BLUETOOTH_NAME`): Current device name string (e.g. `5A 45 42 2D 44 55 4B 45 20 50 52 4F` = "ZEB-DUKE PRO").
- `0x04` (`INFO_EQ_SETTING`): Active EQ state: `[bands=10][mode (1B)][10 signed gain bytes]`.
- `0x05` (`INFO_KEY_SETTINGS`): Button mapping table: concatenated `[key_type][0x01][function]` tuples.
- `0x06` (`INFO_DEVICE_VOLUME`): Current playback volume level.
- `0x07` (`INFO_PLAY_STATE`): Audio playback state (0=paused, 1=playing).
- `0x08` (`INFO_WORK_MODE`): Audio mode (0=normal, 1=game).
- `0x09` (`INFO_IN_EAR_STATUS`): In-ear optical sensor state.
- `0x0A` (`INFO_LANGUAGE_SETTING`): Current voice prompt language index.
- `0x0B` (`INFO_AUTO_ANSWER`): Auto-answer state.
- `0x0C` (`INFO_ANC_MODE`): Active ANC mode.
- `0x0D` (`INFO_IS_TWS`): Hardware topology (1=TWS earbuds, 0=headband headphone).
- `0x0E` (`INFO_TWS_CONNECTED`): TWS earbud interconnect status.
- `0x0F` (`INFO_LED_SWITCH`): LED indicator enabled state.
- `0x10` (`INFO_FW_CHECKSUM`): OTA firmware checksum.
- `0x11` (`INFO_ANC_GAIN`): Current ANC gain.
- `0x12` (`INFO_TRANSPARENCY_GAIN`): Current ambient transparency gain.
- `0x13` (`INFO_ANC_GAIN_NUM`): Number of discrete ANC levels supported.
- `0x14` (`INFO_TRANSPARENCY_GAIN_NUM`): Number of discrete transparency levels supported.
- `0x15` (`INFO_ALL_EQ_SETTINGS`): Dump of all factory preset EQ gain arrays.
- `0x16` (`INFO_MAIN_SIDE`): Master/slave earbud side.
- `0x17` (`INFO_PRODUCT_COLOR`): Hardware color variant index.
- `0x18` (`INFO_SOUND_EFFECT_3D`): Spatial 3D sound enabled state.
- `0x19` (`INFO_ONE_DRAG_TWO`): Multipoint enabled state.
- `0x1C` (`INFO_WARNING_TONE`): Prompt tone volume level.
- `0x1D` (`INFO_DISABLE_TOUCH`): Touch panel lock state.
- `0x24` (`INFO_MUSIC_TIP`): Music prompt mode.
- `0x25` (`INFO_MAX_VOLUME_SWITCH`): Max volume limit toggle state.
- `0x26` (`INFO_MAX_VOLUME_LEVEL`): Max volume limit decibel level.
- `0x31` (`INFO_DEVICE_SN`): Factory serial number string.
- `0x32` (`INFO_LISTEN_TIP`): Audio alert notification mode.
- `0x33` (`INFO_VOLUME_LIMIT`): Volume safety limit parameters.
- `0xFE` (`INFO_DEVICE_CAPABILITIES`): Bitmask/flags of hardware features supported (returns `08 00`).
- `0xFF` (`INFO_MAX_PACKET_SIZE`): SPP packet MTU (returns `01 FF` = 255 bytes).

#### Does 0x27 Have a "Set" Form?
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/DefaultDeviceCommManager.smali`  
No. Command `0x27` is strictly a Query command (`COMMAND_TYPE_REQUEST = 0x01`). Settings are updated via dedicated set commands (`0x20` for EQ, `0x22` for keys, `0x2D` for name, etc.). `DefaultDeviceCommManager` maintains a lookup table `registerRequestToDeviceInfoMap(cmd, infoKey)` that automatically maps set commands to their corresponding `0x27` sub-IDs so it can query read-backs after setting changes.

### Command 0x28 (`COMMAND_NOTIFY`)
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/DeviceCommManager.smali` (`processNotificationData`)  
`[OBSERVED IN LOG]` `out/btsnoop_hci.log`  
Command `0x28` is pushed autonomously by the headphone to notify the app of runtime events.
- Frame structure: `[b0][0x28][0x03][0x00][len][TLV data]`.
- Payload structure: TLV `[Key (1B)][Len (1B)][Value (Len B)]`.
- In the log, multiple packets appear with payload: `23 02 06 00` and `23 02 07 00`.
  - Byte 0 = `0x23` (TLV Key)
  - Byte 1 = `0x02` (Value length = 2 bytes)
  - Bytes 2–3 = `0x06 0x00` vs `0x07 0x00`
  - In Bluetrum playback telemetry, these represent playback state changes pushed by the media sink: `0x06 0x00` indicates audio stream paused/idle, while `0x07 0x00` indicates active A2DP audio streaming (correlating directly with Android system media playback in the logcat).

### Demystifying "Command 0x38"
`[OBSERVED IN LOG]` & `[OBSERVED IN CODE]`  
There is NO command `0x38`. As established in Step 0, `0x38` was the 56-byte payload length field (`0x38` = 56 decimal) of the app's `0x27` DeviceInfo request at `t = 1.456s`:
`02 27 01 00 38 [28 keys x 2 bytes]`  
Because of a bug in the earlier parser, the frame was sliced at byte offset 3, resulting in `00 38 01 00 02 00 03`, which looked like an independent command.

---

## Q3 — Button Mapping (Command 0x22)

### Payload Layout
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/cmd/request/KeyRequest.smali`  
Command `0x22` (`COMMAND_KEY`) configures button and touch gestures.  
Frame: `[b0][0x22][0x01][0x00][0x03][Key_Type][0x01][Function]`  
Payload is exactly 3 bytes:
- Byte 0: `Key_Type` (Event / Gesture code)
- Byte 1: `0x01` (Length indicator = 1)
- Byte 2: `Function` (Assigned action code)

### Event Codes (`Key_Type`)
- `0x01`: Left Single Tap (`KEY_LEFT_SINGLE_TAP`)
- `0x02`: Right Single Tap (`KEY_RIGHT_SINGLE_TAP`)
- `0x03`: Left Double Tap (`KEY_LEFT_DOUBLE_TAP`)
- `0x04`: Right Double Tap (`KEY_RIGHT_DOUBLE_TAP`)
- `0x05`: Left Triple Tap (`KEY_LEFT_TRIPLE_TAP`)
- `0x06`: Right Triple Tap (`KEY_RIGHT_TRIPLE_TAP`)
- `0x07`: Left Long Press (`KEY_LEFT_LONG_PRESS`)
- `0x08`: Right Long Press (`KEY_RIGHT_LONG_PRESS`)
- `0x09`: Next Track Single Tap (`KEY_NEXT_SINGLE_TAP`)
- `0x0A`: Prev Track Single Tap (`KEY_PREVIOUS_SINGLE_TAP`)
- `0x0B`: Next Track Long Press (`KEY_NEXT_LONG_PRESS`)
- `0x0C`: Prev Track Long Press (`KEY_PREVIOUS_LONG_PRESS`)
- `0x00`: Touch Sensitivity Normal (`KEY_TOUCH_SENSITIVE_NORMAL`)
- `0x01`: Touch Sensitivity Low (`KEY_TOUCH_SENSITIVE_LOW`)
- `0x02`: Touch Sensitivity High (`KEY_TOUCH_SENSITIVE_HIGH`)

### Function Codes (`Function`)
- `0x00`: None / Disabled (`KEY_FUNCTION_NONE`)
- `0x01`: Redial / Call Recall (`KEY_FUNCTION_RECALL`)
- `0x02`: Voice Assistant (`KEY_FUNCTION_ASSISTANT`)
- `0x03`: Previous Track (`KEY_FUNCTION_PREVIOUS`)
- `0x04`: Next Track (`KEY_FUNCTION_NEXT`)
- `0x05`: Volume Up (`KEY_FUNCTION_VOLUME_UP`)
- `0x06`: Volume Down (`KEY_FUNCTION_VOLUME_DOWN`)
- `0x07`: Play / Pause (`KEY_FUNCTION_PLAY_PAUSE`)
- `0x08`: Game Mode Toggle (`KEY_FUNCTION_GAME_MODE`)
- `0x09`: ANC Mode Toggle (`KEY_FUNCTION_ANC_MODE`)

### Read-Back Path & Log Presence
`[OBSERVED IN CODE]` `DeviceInfoRequest.requireKeySettings()` / `DefaultDeviceCommManager.smali`  
`[OBSERVED IN LOG]` `out/btsnoop_hci.log`  
- The app reads current key mappings by issuing `0x27` with sub-ID `0x05` (`INFO_KEY_SETTINGS`). The headphone responds with a TLV payload containing concatenated 3-byte tuples: `[key_type][0x01][function]...`.
- In the initial handshake at `t = 1.530s`, the headphone reported its defaults:
  `05 1e 01 01 07 02 01 07 03 01 08 04 01 08 05 01 02 06 01 02 07 01 00 08 01 00 09 01 05 0a 01 06`  
  (30 bytes = 10 mappings, e.g. Single Tap = Play/Pause, Double Tap = Game Mode, Triple Tap = Voice Assistant, Long Press = Disabled).
- **Log presence:** The captured `btsnoop_hci.log` contains **zero** `0x22` packets. No button remapping was performed in this session.

---

## Q4 — Device Rename (Command 0x2D)

### Payload Layout & Constraints
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/cmd/request/BluetoothNameRequest.smali`, `smali_out/va/m.smali`  
Command: `0x2D` (`COMMAND_BLUETOOTH_NAME`)  
Payload: UTF-8 encoded string bytes of the new name.
- Max Length: Checked in `va/m;->v(Ljava/lang/String;Ljava/lang/String;)V` line 18:
  ```smali
  invoke-virtual {p2}, Ljava/lang/String;->length()I
  move-result v0
  const/16 v1, 0x14 # 20 characters
  if-le v0, v1, :cond_16
  ```
  The app strictly enforces a maximum length of **20 characters** in the UI.

### Fragmentation Logic (`frag` Byte)
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/DeviceCommManager.smali` (lines 615–680)  
The fragmentation byte (`Byte 3` of the header) is computed dynamically:
$$\text{frag} = ((\text{total\_frames} - 1) \ll 4) \mid (\text{frame\_index} \ \& \ \text{0x0F})$$
- Upper nibble: `(total_frames - 1)`
- Lower nibble: `frame_index` (0-indexed)

Before MTU negotiation, default slice size is 15 bytes (`e.smali`). If a 20-byte name is sent before MTU negotiation:
- Total frames = $\lceil 20 / 15 \rceil = 2$.
- **Frame 0:** `frag = ((2 - 1) << 4) | 0 = 0x10`, `len = 0x0F` (15 bytes), payload = first 15 UTF-8 bytes.
- **Frame 1:** `frag = ((2 - 1) << 4) | 1 = 0x11`, `len = 0x05` (5 bytes), payload = remaining 5 UTF-8 bytes.
- After MTU negotiation (MTU 255), the entire 20-byte name fits into 1 frame: `frag = 0x00`, `len = 20` (`0x14`).

### Read-Back Path & App Post-Rename Actions
`[OBSERVED IN CODE]` `smali_out/ec/z.smali`, `smali_out/va/m.smali`  
1. Sends `BluetoothNameRequest` (`0x2D`) via SPP.
2. Updates the local Room database (`DeviceInfoEntity` via `DeviceInfoDao`).
3. Updates `DeviceInfo.setDeviceName(name)` in memory and notifies UI observers.
4. Reads back the active name over SPP via `0x27` with sub-ID `0x03` (`INFO_BLUETOOTH_NAME`).
5. Displays a dialog prompt to the user (Resource ID 1185) stating:  
   *"Device renamed successfully. Please reconnect or repair the headphone in Android Bluetooth settings to see the updated name."*

---

## Q5 — Equalizer Implementation (Product ID 2: ZEB-WHP)

### UI Band Frequencies & Gain Range
`[OBSERVED IN CODE]` `smali_out/sa/c.smali` (`c:[I`), `smali_out/com/xibier/audio/ui/customview/EqualizerView.smali`  
The UI displays exactly **10 fixed frequency bands**:
`[31 Hz, 62 Hz, 125 Hz, 250 Hz, 500 Hz, 1 kHz, 2 kHz, 4 kHz, 8 kHz, 16 kHz]`
- Array data in `sa/c.smali` (`:array_50`):
  `0x1F` (31), `0x3E` (62), `0x7D` (125), `0xFA` (250), `0x1F4` (500), `0x3E8` (1000), `0x7D0` (2000), `0xFA0` (4000), `0x1F40` (8000), `0x3E80` (16000).
- Gain range: **-12 dB to +12 dB** (slider steps in integer dB).

### Preset Mode & Custom Slot Allocation
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/cmd/request/EqRequest.smali`, `smali_out/wa/x.smali`  
In `EqRequest.smali`:
- **Preset EQ (`PresetEqRequest`):** Mode byte is set directly to `0x00..0x06`:
  - `0x00`: Flat / Default (`sa/c;->d:[F`)
  - `0x01`: Pop (`sa/c;->e:[F`)
  - `0x02`: Rock (`sa/c;->f:[F`)
  - `0x03`: Classic (`sa/c;->h:[F`)
  - `0x04`: Jazz (`sa/c;->g:[F`)
  - `0x05`: Country (`sa/c;->i:[F`)
  - `0x06`: Vocal (`sa/c;->j:[F`)
- **Custom EQ (`CustomEqRequest`):** Mode byte is computed as:
  $$\text{mode} = \text{0x20} + \text{custom\_slot\_index}$$
  In the captured log, the app sends `mode = 0x23`, which corresponds to **Custom Slot 3** (`0x20 + 3`).

### Preset Gain Arrays in Code
`[OBSERVED IN CODE]` `smali_out/sa/c.smali` (`d:[F]` through `j:[F]`):

| Preset Name | Mode Byte | 31 Hz | 62 Hz | 125 Hz | 250 Hz | 500 Hz | 1 kHz | 2 kHz | 4 kHz | 8 kHz | 16 kHz |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Flat** | `0x00` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| **Pop** | `0x01` | +3 | +1 | 0 | -2 | -4 | -4 | -2 | 0 | +1 | +2 |
| **Rock** | `0x02` | -2 | 0 | +2 | +4 | -2 | -2 | 0 | 0 | +4 | +4 |
| **Classic** | `0x03` | 0 | 0 | 0 | +4 | +4 | +4 | 0 | +2 | +3 | +4 |
| **Jazz** | `0x04` | 0 | +5 | +5 | +1 | 0 | 0 | 0 | 0 | +2 | +2 |
| **Country** | `0x05` | -2 | 0 | 0 | +2 | +2 | 0 | 0 | 0 | +4 | +4 |
| **Vocal** | `0x06` | +4 | +3 | +2 | -1 | 0 | +1 | +2 | +1 | 0 | -2 |

### Capability Checks & Band Hiding
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/DefaultDeviceCommManager.smali`, `smali_out/wa/x.smali`  
- The app requests `INFO_DEVICE_CAPABILITIES` (`0xFE`) in `DeviceInfoRequest.defaultInfoRequest()`, and the headphone replies with `08 00`. The SDK registers this into LiveData `DefaultDeviceCommManager.N`.
- **However, neither the UI nor the EQ controller (`wa/x`) ever reads `DefaultDeviceCommManager.N`.**
- The app never checks the number of EQ bands supported by the hardware. It unconditionally hardcodes 10 bands and transmits all 10 gain bytes in `EqRequest`.
- `[INFERRED]` The fact that bands $\ge \text{2 kHz}$ have no audible effect even though the headphone accepts the packet (`reply 00 = OK`) demonstrates a hardware/firmware limitation: the Bluetrum DSP firmware on this headphone only has biquad filter coefficients implemented for the lower bands (e.g. 5-band EQ), silently ignoring the upper gain values.

---

## Q6 — Timing Analysis from HCI Snoop Log

`[OBSERVED IN LOG]` `out/btsnoop_hci.log`

| Timestamp | Delta / Event | Description |
| :---: | :---: | :--- |
| `0.000s` | $t_0$ | RFCOMM socket connected. App sends first command: `00 27 01 00 02 ff 00` (MTU Query). |
| `0.091s` | **+91 ms** | Headphone sends first reply: `00 27 02 00 03 ff 01 ff` (MTU Response = 255 bytes). |
| `0.102s` | +11 ms | App queries battery level (`01 27 01 00 02 01 00`). |
| `0.141s` | +39 ms | Headphone replies battery level (`01 27 02 00 05 01 03 28 28 00`). |
| `0.316s` | **+175 ms** | **Headphone sends unsolicited packet on its own:** `02 28 03 00 04 23 02 06 00` (`COMMAND_NOTIFY`, playback idle). |
| `1.456s` | +1.140s | App sends bulk `defaultInfoRequest()` (56 bytes, 28 query keys). |
| `1.530s` | +74 ms | Headphone returns complete TLV state dump (205 bytes). |
| `8.529s` | +7.073s | First EQ command sent by user interaction (`0a 23 00 00 00 ...`). |

### Summary of Timing Observations
1. **Time from RFCOMM connection to headphone's first reply:** Exactly **91 milliseconds**.
2. **App delay before first command:** **0 ms**. The app transmits `00 27 01 00 02 ff 00` immediately upon socket establishment without waiting.
3. **Headphone unsolicited packets:** At `t = 0.316s` (316 ms after connection), the headphone autonomously pushes notification `0x28` (`23 02 06 00`) reporting playback stream status.

---

## Q7 — Bluetooth Connection & Manifest Architecture

### RFCOMM Socket Setup
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/bluetooth/BluetoothSppService.smali`, `smali_out/a/b.smali`  
`[OBSERVED IN LOG]` `out/btsnoop_hci.log`  
1. **Socket Type:** Insecure RFCOMM SPP socket.  
   Called in `a/b.smali;->run()`:
   ```smali
   invoke-virtual {p2, p3}, Landroid/bluetooth/BluetoothDevice;->createInsecureRfcommSocketToServiceRecord(Ljava/util/UUID;)Landroid/bluetooth/BluetoothSocket;
   ```
   UUID used: Standard Serial Port Profile (SPP) `00001101-0000-1000-8000-00805F9B34FB`.
2. **Channel vs SDP Lookup:** Because `createInsecureRfcommSocketToServiceRecord` is called with the SPP UUID, Android automatically initiates an SDP (Service Discovery Protocol) transaction to discover the RFCOMM Server Channel.
3. **RFCOMM DLCI in Log:** All RFCOMM UIH data packets use **`DLCI = 2`** (which corresponds to RFCOMM Server Channel 1, calculated as $\text{DLCI} = \text{Channel} \times 2$).
4. **Socket Persistence:** The app maintains an active `ConnectedThread` (`La/c;`) that holds the socket continuously open in a blocking read loop (`socket.getInputStream().read()`). The socket is never closed between requests.

### Connection Detection Flow
`[OBSERVED IN CODE]` `smali_out/com/xibier/audio/App.smali`  
The app registers a dynamic `BroadcastReceiver` in `App.onCreate()` listening for:
- `android.bluetooth.adapter.action.STATE_CHANGED`
- `android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED`
- `android.bluetooth.device.action.ACL_CONNECTED`
- `android.bluetooth.device.action.ACL_DISCONNECTED`
- `android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED`
- `android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED`
- `android.bluetooth.device.action.FOUND`

When Android establishes an A2DP or ACL link with the bonded headphone, the receiver matches the device name / MAC against known profiles in `AppDatabase` and triggers `BluetoothSppService;->connect(device, SPP_UUID)`.

### AndroidManifest Declarations
`[OBSERVED IN CODE]` `apk_extract/AndroidManifest.xml` (AXML String Pool)  
- **Permissions Declared:**
  - `android.permission.BLUETOOTH`
  - `android.permission.BLUETOOTH_ADMIN`
  - `android.permission.BLUETOOTH_CONNECT`
  - `android.permission.BLUETOOTH_SCAN`
  - `android.permission.ACCESS_FINE_LOCATION`
  - `android.permission.ACCESS_COARSE_LOCATION`
  - `android.permission.FOREGROUND_SERVICE`
  - `android.permission.WAKE_LOCK`
  - `android.permission.INTERNET`
  - `android.permission.READ_EXTERNAL_STORAGE`
  - `android.permission.WRITE_EXTERNAL_STORAGE`
- **Services Declared:**
  - `com.lzx.starrysky.service.MusicService` (Audio engine for white noise player)
  - `com.luck.picture.lib.service.ForegroundService` (Image picker)
  - `androidx.work.impl.foreground.SystemForegroundService`
  - `androidx.work.impl.background.systemalarm.SystemAlarmService`
  - `androidx.work.impl.background.systemjob.SystemJobService`
  - `androidx.room.MultiInstanceInvalidationService`
  - `com.blankj.utilcode.util.MessengerUtils$ServerService`
  - `com.google.android.exoplayer2.scheduler.PlatformScheduler$PlatformSchedulerService`
  *(Note: The Bluetrum SPP communication layer runs inside standard application threads, not as a standalone foreground service).*
- **Static BroadcastReceivers Declared:**
  - Statically declared receivers are limited to system housekeeping (`androidx.work`, `ProfileInstallReceiver`). Bluetooth events are handled entirely via dynamically registered receivers.

---

## Q8 — Frame Sequence Counter Byte (`b0`)

### Computation on Transmit
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/DeviceCommManager.smali` (lines 564–604, 689–734)  
In `DeviceCommManager;->a(Lcom/bluetrum/devicemanager/cmd/Request;)V`:
1. `this.b` is maintained as a rolling sequence counter, initialized to `0`.
2. When building a packet, Byte 0 of the frame header is set to `this.b`:
   ```smali
   iget-byte v11, v1, Lcom/bluetrum/devicemanager/d;->b:B
   invoke-virtual {v10, v11}, Ljava/nio/ByteBuffer;->put(B)Ljava/nio/ByteBuffer;
   ```
3. Immediately after the frame is queued, the counter is incremented modulo 16:
   ```smali
   add-int/lit8 v7, v7, 0x1
   and-int/lit8 v7, v7, 0xf
   int-to-byte v7, v7
   iput-byte v7, v1, Lcom/bluetrum/devicemanager/d;->b:B
   ```
   **Transmit logic:** Low nibble rolling counter from `0x0` to `0xF` (0..15), incremented by 1 per frame sent.

### Validation on Receive
`[OBSERVED IN CODE]` `smali_out/com/bluetrum/devicemanager/f.smali` (lines 191–312)  
In `f;->b([B)`:
1. Upon receiving a frame, Byte 0 is read:
   ```smali
   and-int/lit8 v7, v2, 0xf # received_seq = b0 & 0x0F
   ```
2. The expected sequence byte `this.d` is compared against `received_seq`:
   ```smali
   if-eq v7, v2, :cond_49
   ```
   If they do not match, it logs a warning:
   `Log.w("f", "Frame seq mismatch: Expected " + this.d + " but got " + received_seq)`
   and dispatches an error message (`what = 2`, `arg1 = 0`) to its internal Handler.
3. **Crucial Finding:** The receiver **does not drop the packet** on mismatch! Execution flows directly to `:cond_49`, where it synchronizes its counter to the received sequence:
   ```smali
   add-int/lit8 v7, v7, 0x1
   and-int/lit8 v2, v7, 0xf
   iput-byte v2, v0, Lcom/bluetrum/devicemanager/f;->d:B
   ```
   The receiver increments the received sequence by 1 modulo 16 to set the next expected value.

### Log Evidence
`[OBSERVED IN LOG]` `out/btsnoop_hci.log`  
Examining the log confirms both sides maintain independent rolling counters (`0x00` through `0x0F`):
- `t = 8.529s`: APP sends `b0 = 0x06`
- `t = 8.863s`: HP replies with `b0 = 0x07`
- `t = 8.866s`: APP sends `b0 = 0x07`
- `t = 8.920s`: HP replies with `b0 = 0x08`
- `t = 15.005s`: APP sends `b0 = 0x08`
- `t = 15.096s`: HP replies with `b0 = 0x09`
- `t = 279.860s`: HP notifications wrap around `0x0F -> 0x00 -> 0x01` cleanly.

---

## Byte Layout Reference Table

| Protocol Layer | Offset | Length | Field Name | Description |
| :--- | :---: | :---: | :--- | :--- |
| **Frame Header** | `0` | 1 | `b0` (Sequence) | Rolling counter `0x00..0x0F` (low nibble). |
| | `1` | 1 | `Command ID` | e.g. `0x20` (EQ), `0x22` (Key), `0x27` (Info), `0x2D` (Name). |
| | `2` | 1 | `Type` | `0x01` = Request, `0x02` = Response, `0x03` = Notification. |
| | `3` | 1 | `Fragmentation` | `((total_frames - 1) << 4) \| (frame_idx & 0x0F)`. |
| | `4` | 1 | `Payload Length` | Payload size $N$ (up to `0xFA` / 250 bytes after MTU negotiation). |
| **EQ Set Payload (`0x20`)** | `5` | 1 | `Bands` | Number of EQ bands = `0x0A` (10 bands). |
| | `6` | 1 | `Mode / Slot` | `0x00..0x06` (Preset), or `0x20 + index` (Custom slot). |
| | `7..16` | 10 | `Gains` | Signed int8 dB gains (`-12` to `+12`) for the 10 frequency bands. |
| **Key Map Payload (`0x22`)** | `5` | 1 | `Key Type` | Gesture code (`0x01` = L Tap, `0x03` = L Dbl Tap, `0x07` = L Long, etc.). |
| | `6` | 1 | `Length` | Fixed value `0x01`. |
| | `7` | 1 | `Function` | Action code (`0x01` = Redial, `0x02` = Voice Assist, `0x07` = Play/Pause, etc.). |
| **Rename Payload (`0x2D`)** | `5..` | $N$ | `Name Bytes` | UTF-8 encoded string (up to 20 characters). |
| **DeviceInfo Req (`0x27`)** | `5..` | $2K$ | `Query Array` | Concatenated 2-byte tuples: `[Sub_ID (1B)][0x00 (1B)]`. |
| **DeviceInfo Resp (`0x27`)**| `5..` | $M$ | `TLV Stream` | Concatenated TLVs: `[Sub_ID (1B)][Len (1B)][Value (Len B)]`. |

---

## UNKNOWN / Needs Testing on Hardware

1. **Firmware Flash Write Routine Existence:**  
   `[INFERRED]` Does the ZEB-WHP Bluetrum firmware contain any unmapped internal command that triggers an NVRAM write, or is NVRAM writing entirely absent from this build?  
   *Test needed:* Send raw candidate persistence commands (e.g., custom vendor command `0x37 0x01 0x00`, or a simulated power-down handshake) over RFCOMM and observe whether settings survive a power cycle.
2. **True DSP EQ Band Boundary:**  
   `[OBSERVED IN LOG]` & `[INFERRED]` The UI sends 10 bands, but user testing confirmed that bands $\ge \text{2 kHz}$ have no audible effect.  
   *Test needed:* Sweep single-band $+12\text{ dB}$ boosts from band 0 (31 Hz) to band 9 (16 kHz) while measuring acoustic or electrical frequency response to identify the exact cutoff band of the hardware DSP.
3. **Raw `0x22` Button Remapping Acceptance:**  
   `[OBSERVED IN CODE]` The command structure for `0x22` is fully mapped, but was not executed in the captured log.  
   *Test needed:* Transmit a raw `0x22` frame (e.g. mapping Double Tap to Next Track: `00 22 01 00 03 03 01 04`) to verify whether this headphone model accepts and executes key remapping during the active session.
