package com.example.bteq.bluetooth;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.ParcelUuid;
import android.os.PowerManager;

import androidx.core.content.ContextCompat;

import com.example.bteq.profile.DeviceProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Discovers paired and connected Bluetooth audio devices and permission/battery states.
 */
public class BluetoothDeviceHelper {

    // Standard Bluetooth audio service UUID short 16-bit prefixes
    private static final String UUID_HEADSET = "00001108";
    private static final String UUID_A2DP_SINK = "0000110b";
    private static final String UUID_A2DP = "0000110d";
    private static final String UUID_HANDSFREE = "0000111e";
    private static final String UUID_HEARING_AID = "0000fdf0";
    private static final String UUID_LE_AUDIO_ASCS = "0000184e";
    private static final String UUID_LE_AUDIO_BASS = "0000184f";
    private static final String UUID_LE_AUDIO_TMAP = "00001855";

    public static boolean hasBluetoothPermission(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public static boolean hasNotificationPermission(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        PowerManager pm = context.getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    public static BluetoothAdapter getBluetoothAdapter(Context context) {
        BluetoothManager bm = context.getSystemService(BluetoothManager.class);
        if (bm != null && bm.getAdapter() != null) {
            return bm.getAdapter();
        }
        return BluetoothAdapter.getDefaultAdapter();
    }

    /**
     * Returns true if AudioDeviceInfo type is a Bluetooth audio output route.
     */
    public static boolean isBluetoothAudioOutput(AudioDeviceInfo info) {
        if (info == null || !info.isSink()) return false;
        int type = info.getType();
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || type == AudioDeviceInfo.TYPE_HEARING_AID) {
            return true;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                return true;
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            if (type == AudioDeviceInfo.TYPE_BLE_BROADCAST) {
                return true;
            }
        }
        return false;
    }

    public static String transportPriorityName(int audioDeviceType) {
        if (audioDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return "A2DP";
        if (audioDeviceType == AudioDeviceInfo.TYPE_HEARING_AID) return "Hearing Aid";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && (audioDeviceType == AudioDeviceInfo.TYPE_BLE_HEADSET
                || audioDeviceType == AudioDeviceInfo.TYPE_BLE_SPEAKER)) {
            return "BLE Audio";
        }
        if (Build.VERSION.SDK_INT >= 33
                && audioDeviceType == AudioDeviceInfo.TYPE_BLE_BROADCAST) {
            return "BLE Broadcast";
        }
        if (audioDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return "SCO";
        return "Bluetooth";
    }

    private static int transportRank(int audioDeviceType) {
        if (audioDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return 4;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && (audioDeviceType == AudioDeviceInfo.TYPE_BLE_HEADSET
                || audioDeviceType == AudioDeviceInfo.TYPE_BLE_SPEAKER)) {
            return 3;
        }
        if (audioDeviceType == AudioDeviceInfo.TYPE_HEARING_AID) return 2;
        if (audioDeviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return 1;
        return 0;
    }

    /**
     * Finds the best currently connected Bluetooth audio output device,
     * preferring A2DP / BLE Audio over SCO. Returns null if none is connected.
     */
    @SuppressLint("MissingPermission")
    public static BtAudioDevice findActiveBluetoothAudioDevice(Context context, BluetoothA2dp a2dpProxy) {
        if (!hasBluetoothPermission(context)) {
            return null;
        }
        AudioManager am = context.getSystemService(AudioManager.class);
        AudioDeviceInfo bestAudio = null;
        int bestRank = -1;
        if (am != null) {
            AudioDeviceInfo[] outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : outputs) {
                if (!isBluetoothAudioOutput(d)) continue;
                int rank = transportRank(d.getType());
                if (rank > bestRank) {
                    bestRank = rank;
                    bestAudio = d;
                }
            }
        }

        // Resolve name and MAC via A2DP proxy first when available, as AudioDeviceInfo.getAddress()
        // can occasionally omit MAC depending on permission/device type.
        if (hasBluetoothPermission(context) && a2dpProxy != null) {
            try {
                List<BluetoothDevice> connectedA2dp = a2dpProxy.getConnectedDevices();
                if (connectedA2dp != null && !connectedA2dp.isEmpty()) {
                    // Match with bestAudio address if present, otherwise first A2DP connected
                    String audioMac = bestAudio != null ? safeAddress(bestAudio) : "";
                    BluetoothDevice chosen = connectedA2dp.get(0);
                    for (BluetoothDevice bd : connectedA2dp) {
                        if (!audioMac.isEmpty() && audioMac.equals(DeviceProfile.normalizeMac(bd.getAddress()))) {
                            chosen = bd;
                            break;
                        }
                    }
                    String mac = DeviceProfile.normalizeMac(chosen.getAddress());
                    String name = chosen.getName();
                    if ((name == null || name.trim().isEmpty()) && bestAudio != null && bestAudio.getProductName() != null) {
                        name = bestAudio.getProductName().toString();
                    }
                    if (!mac.isEmpty()) {
                        return new BtAudioDevice(mac, name, true, "A2DP");
                    }
                }
            } catch (SecurityException | IllegalStateException ignored) {}
        }

        if (bestAudio != null) {
            String mac = safeAddress(bestAudio);
            String product = bestAudio.getProductName() != null ? bestAudio.getProductName().toString() : "";
            // If MAC came back empty from AudioDeviceInfo, match product name against bonded devices
            if (mac.isEmpty() && hasBluetoothPermission(context) && !product.isEmpty()) {
                BluetoothDevice match = findBondedByName(context, product);
                if (match != null) {
                    mac = DeviceProfile.normalizeMac(match.getAddress());
                }
            }
            if (!mac.isEmpty()) {
                return new BtAudioDevice(mac, product.isEmpty() ? mac : product,
                        true, transportPriorityName(bestAudio.getType()));
            }
        }
        return null;
    }

    /**
     * Collects connected + paired Bluetooth audio devices and any additional MACs
     * already present in saved profiles (e.g. imported profiles from another phone).
     */
    @SuppressLint("MissingPermission")
    public static List<BtAudioDevice> listAllKnownAudioDevices(
            Context context,
            BluetoothA2dp a2dpProxy,
            List<DeviceProfile> savedProfiles) {

        Map<String, BtAudioDevice> byMac = new LinkedHashMap<>();

        // 1. Add AudioManager connected BT outputs
        AudioManager am = context.getSystemService(AudioManager.class);
        if (am != null) {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (!isBluetoothAudioOutput(d)) continue;
                String mac = safeAddress(d);
                String name = d.getProductName() != null ? d.getProductName().toString() : "";
                if (mac.isEmpty() && hasBluetoothPermission(context) && !name.isEmpty()) {
                    BluetoothDevice bd = findBondedByName(context, name);
                    if (bd != null) mac = DeviceProfile.normalizeMac(bd.getAddress());
                }
                if (!mac.isEmpty()) {
                    BtAudioDevice existing = byMac.get(mac);
                    if (existing == null || "SCO".equals(existing.transport)) {
                        byMac.put(mac, new BtAudioDevice(mac, name, true, transportPriorityName(d.getType())));
                    }
                }
            }
        }

        // 2. Add connected A2DP devices from proxy
        if (hasBluetoothPermission(context) && a2dpProxy != null) {
            try {
                for (BluetoothDevice bd : a2dpProxy.getConnectedDevices()) {
                    String mac = DeviceProfile.normalizeMac(bd.getAddress());
                    if (mac.isEmpty()) continue;
                    String name = bd.getName();
                    byMac.put(mac, new BtAudioDevice(mac, name, true, "A2DP"));
                }
            } catch (SecurityException | IllegalStateException ignored) {}
        }

        // Build lookup of saved profile MACs so any bonded device with a saved profile is always included
        Map<String, DeviceProfile> savedMap = new LinkedHashMap<>();
        if (savedProfiles != null) {
            for (DeviceProfile p : savedProfiles) {
                if (p != null && p.getId() != null) {
                    savedMap.put(DeviceProfile.normalizeMac(p.getId()), p);
                }
            }
        }

        // 3. Add paired (bonded) audio devices
        if (hasBluetoothPermission(context)) {
            BluetoothAdapter adapter = getBluetoothAdapter(context);
            if (adapter != null) {
                try {
                    Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                    if (bonded != null) {
                        for (BluetoothDevice bd : bonded) {
                            String mac = DeviceProfile.normalizeMac(bd.getAddress());
                            if (mac.isEmpty()) continue;
                            if (byMac.containsKey(mac)) {
                                // Upgrade name if blank
                                BtAudioDevice cur = byMac.get(mac);
                                if ((cur.name == null || cur.name.equals(cur.mac)) && bd.getName() != null) {
                                    byMac.put(mac, new BtAudioDevice(mac, bd.getName(), cur.connected, cur.transport));
                                }
                                continue;
                            }
                            if (savedMap.containsKey(mac) || isAudioCapableBluetoothDevice(bd)) {
                                byMac.put(mac, new BtAudioDevice(mac, bd.getName(), false, "Paired"));
                            }
                        }
                    }
                } catch (SecurityException ignored) {}
            }
        }

        // 4. Add any remaining saved/imported profiles that are not currently paired
        for (DeviceProfile p : savedMap.values()) {
            String mac = DeviceProfile.normalizeMac(p.getId());
            if (!mac.isEmpty() && !byMac.containsKey(mac)) {
                byMac.put(mac, new BtAudioDevice(mac, p.getDisplayName(), false, "Saved Only"));
            }
        }

        List<BtAudioDevice> result = new ArrayList<>(byMac.values());
        Collections.sort(result, (a, b) -> {
            if (a.connected != b.connected) return a.connected ? -1 : 1;
            boolean aSaved = savedMap.containsKey(a.mac);
            boolean bSaved = savedMap.containsKey(b.mac);
            if (aSaved != bSaved) return aSaved ? -1 : 1;
            return a.name.toLowerCase(Locale.US).compareTo(b.name.toLowerCase(Locale.US));
        });
        return result;
    }

    @SuppressLint("MissingPermission")
    public static boolean isAudioCapableBluetoothDevice(BluetoothDevice bd) {
        if (bd == null) return false;
        try {
            BluetoothClass bc = bd.getBluetoothClass();
            if (bc != null && bc.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO) {
                return true;
            }
            ParcelUuid[] uuids = bd.getUuids();
            if (uuids != null) {
                for (ParcelUuid pu : uuids) {
                    String s = pu.toString().toLowerCase(Locale.US);
                    if (s.startsWith(UUID_A2DP_SINK)
                            || s.startsWith(UUID_A2DP)
                            || s.startsWith(UUID_HEADSET)
                            || s.startsWith(UUID_HANDSFREE)
                            || s.startsWith(UUID_HEARING_AID)
                            || s.startsWith(UUID_LE_AUDIO_ASCS)
                            || s.startsWith(UUID_LE_AUDIO_BASS)
                            || s.startsWith(UUID_LE_AUDIO_TMAP)) {
                        return true;
                    }
                }
            }
        } catch (SecurityException ignored) {}
        return false;
    }

    @SuppressLint("MissingPermission")
    private static BluetoothDevice findBondedByName(Context context, String productName) {
        BluetoothAdapter adapter = getBluetoothAdapter(context);
        if (adapter == null || !hasBluetoothPermission(context)) return null;
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice bd : bonded) {
                    if (productName.equals(bd.getName())) {
                        return bd;
                    }
                }
            }
        } catch (SecurityException ignored) {}
        return null;
    }

    private static String safeAddress(AudioDeviceInfo info) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                String addr = DeviceProfile.normalizeMac(info.getAddress());
                if (addr.contains("X") || "02:00:00:00:00:00".equals(addr)) {
                    return "";
                }
                return addr;
            }
        } catch (Exception ignored) {}
        return "";
    }
}