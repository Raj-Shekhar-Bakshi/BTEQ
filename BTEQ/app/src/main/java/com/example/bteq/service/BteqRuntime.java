package com.example.bteq.service;

import android.bluetooth.BluetoothA2dp;
import android.content.Context;
import android.content.Intent;
import android.media.audiofx.AudioEffect;

import com.example.bteq.bluetooth.BluetoothDeviceHelper;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.diag.EventLogStore;
import com.example.bteq.engine.EqSessionManager;
import com.example.bteq.profile.CustomPreset;
import com.example.bteq.profile.CustomPresetStore;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.profile.ProfileStore;
import com.example.bteq.storage.AppPreferences;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single process-wide runtime holding profile store, active BT device state,
 * EQ session manager, and listener notifications for UI & service.
 */
public class BteqRuntime {

    public interface Listener {
        void onRuntimeStateChanged();
        void onUnknownDeviceConnected(BtAudioDevice device);
    }

    private static final String PROFILES_FILENAME = "bteq_profiles.json";
    private static final String CUSTOM_PRESETS_FILENAME = "bteq_custom_presets.json";
    private static final String LOGS_FILENAME = "bteq_events.json";
    private static volatile BteqRuntime instance;

    private final Context appContext;
    private final ProfileStore profileStore;
    private final CustomPresetStore customPresetStore;
    private final AppPreferences appPrefs;
    private final EqSessionManager sessionManager;
    private final EventLogStore logStore;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private volatile BtAudioDevice activeDevice;
    private volatile BtAudioDevice pendingUnknownDevice;
    private volatile boolean serviceRunning = false;
    private volatile BluetoothA2dp a2dpProxy;

    private BteqRuntime(Context context) {
        this.appContext = context.getApplicationContext();
        this.logStore = EventLogStore.getInstance();
        this.logStore.initStorage(new File(appContext.getFilesDir(), LOGS_FILENAME));
        this.profileStore = new ProfileStore(new File(appContext.getFilesDir(), PROFILES_FILENAME));
        this.customPresetStore = new CustomPresetStore(new File(appContext.getFilesDir(), CUSTOM_PRESETS_FILENAME));
        this.appPrefs = new AppPreferences(appContext);
        migrateFixedZebPresetIfNeeded();
        this.sessionManager = new EqSessionManager();
        this.sessionManager.setUseGlobalSessionZero(appPrefs.isUseGlobalSessionZero());
        logStore.log("SERVICE", "Runtime initialized (" + profileStore.getAllProfiles().size()
                + " saved profiles, " + customPresetStore.getAllPresets().size() + " custom presets)");
    }

    private void migrateFixedZebPresetIfNeeded() {
        if (appPrefs.hasMigratedFixedZebPreset()) {
            return;
        }
        CustomPreset oldSeeded = customPresetStore.findByName(com.example.bteq.profile.EqPreset.ZEB_DUKE_APP_FLAT.getDisplayName());
        if (oldSeeded != null && customPresetStore.deletePreset(oldSeeded.getId())) {
            logStore.log("PROFILE", "Moved \"" + oldSeeded.getName() + "\" to fixed built-in presets");
        }
        appPrefs.markMigratedFixedZebPreset();
    }

    public static BteqRuntime getInstance(Context context) {
        if (instance == null) {
            synchronized (BteqRuntime.class) {
                if (instance == null) {
                    instance = new BteqRuntime(context);
                }
            }
        }
        return instance;
    }

    public ProfileStore getProfileStore() { return profileStore; }
    public CustomPresetStore getCustomPresetStore() { return customPresetStore; }
    public AppPreferences getAppPreferences() { return appPrefs; }
    public EqSessionManager getSessionManager() { return sessionManager; }
    public EventLogStore getLogStore() { return logStore; }

    public BtAudioDevice getActiveDevice() { return activeDevice; }
    public BtAudioDevice getPendingUnknownDevice() { return pendingUnknownDevice; }
    public boolean isServiceRunning() { return serviceRunning; }
    public BluetoothA2dp getA2dpProxy() { return a2dpProxy; }

    public void setServiceRunning(boolean running) {
        if (this.serviceRunning != running) {
            this.serviceRunning = running;
            notifyStateChanged();
        }
    }

    public void setA2dpProxy(BluetoothA2dp proxy) {
        this.a2dpProxy = proxy;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /**
     * Re-evaluates connected Bluetooth audio devices and loads/applies the matching profile,
     * prompts once for unknown devices, or releases effects on disconnect.
     */
    public synchronized void syncConnectedBluetoothDevice(String triggerReason) {
        BtAudioDevice detected = BluetoothDeviceHelper.findActiveBluetoothAudioDevice(appContext, a2dpProxy);

        if (detected == null) {
            boolean wasConnected = activeDevice != null;
            activeDevice = null;
            pendingUnknownDevice = null;
            sessionManager.setActiveProfile(null);
            if (wasConnected) {
                logStore.log("BT", "Disconnected (" + triggerReason + ") -> effects released");
            }
            notifyStateChanged();
            return;
        }

        boolean sameDevice = activeDevice != null && activeDevice.mac.equals(detected.mac);
        activeDevice = detected;

        DeviceProfile profile = profileStore.getProfile(detected.mac);
        if (profile != null) {
            pendingUnknownDevice = null;
            // Keep friendly name up to date if device originally saved only MAC
            if (detected.name != null && !detected.name.equals(detected.mac)
                    && (profile.getDisplayName() == null || profile.getDisplayName().equals(profile.getId()))) {
                profile.setDisplayName(detected.name);
                profileStore.saveProfile(profile);
            }
            if (!sameDevice) {
                logStore.log("BT", "Connected known device: " + detected.name + " [" + detected.mac
                        + "] via " + detected.transport + " -> loading profile ("
                        + profile.getBandMode().getBandCount() + " bands, enabled=" + profile.isEnabled() + ")");
            } else if ("AudioRouteAdded".equals(triggerReason)) {
                logStore.log("BT", "Audio route updated for " + detected.name + " -> refreshing EQ effects");
            }
            sessionManager.setActiveProfile(profile);
            if ("AudioRouteAdded".equals(triggerReason)) {
                sessionManager.reattachAllActiveEffects();
            }
            notifyStateChanged();
        } else {
            // Unknown device: release previous EQ so wrong device EQ isn't carried over
            sessionManager.setActiveProfile(null);
            if (!sameDevice) {
                logStore.log("BT", "Connected UNKNOWN device: " + detected.name + " [" + detected.mac
                        + "] via " + detected.transport);
            }
            if (!appPrefs.hasPromptedUnknownMac(detected.mac)) {
                pendingUnknownDevice = detected;
                appPrefs.markUnknownMacPrompted(detected.mac);
                logStore.log("PROFILE", "Prompting once to create Flat profile for " + detected.name);
                notifyUnknownDevice(detected);
            } else {
                pendingUnknownDevice = null;
            }
            notifyStateChanged();
        }
    }

    /** Creates a Flat default profile for a newly connected device and applies it immediately. */
    public synchronized DeviceProfile createDefaultProfileForDevice(String mac, String name) {
        String norm = DeviceProfile.normalizeMac(mac);
        if (norm.isEmpty()) return null;
        DeviceProfile profile = profileStore.getProfile(norm);
        if (profile == null) {
            profile = DeviceProfile.createDefault(norm, name != null && !name.isEmpty() ? name : norm);
            profileStore.saveProfile(profile);
            logStore.log("PROFILE", "Created Flat profile for " + profile.getDisplayName() + " [" + norm + "]");
        }
        if (pendingUnknownDevice != null && pendingUnknownDevice.mac.equals(norm)) {
            pendingUnknownDevice = null;
        }
        if (activeDevice != null && activeDevice.mac.equals(norm)) {
            sessionManager.setActiveProfile(profile);
        }
        notifyStateChanged();
        return profile;
    }

    public synchronized void dismissPendingUnknownDevice(String mac) {
        String norm = DeviceProfile.normalizeMac(mac);
        if (!norm.isEmpty()) {
            appPrefs.markUnknownMacPrompted(norm);
        }
        if (pendingUnknownDevice != null && (norm.isEmpty() || pendingUnknownDevice.mac.equals(norm))) {
            pendingUnknownDevice = null;
        }
        notifyStateChanged();
    }

    /** Saves profile changes to disk and pushes live updates to active sessions if it matches connected device. */
    public synchronized void saveAndApplyProfile(DeviceProfile profile) {
        if (profile == null) return;
        profileStore.saveProfile(profile);
        if (activeDevice != null && activeDevice.mac.equals(DeviceProfile.normalizeMac(profile.getId()))) {
            sessionManager.setActiveProfile(profile);
        }
        notifyStateChanged();
    }

    /** Deletes a saved profile by MAC and releases active effects if it was currently connected. */
    public synchronized boolean deleteProfile(String mac) {
        String norm = DeviceProfile.normalizeMac(mac);
        boolean deleted = profileStore.deleteProfile(norm);
        if (deleted) {
            logStore.log("PROFILE", "Deleted profile for " + norm);
            if (activeDevice != null && activeDevice.mac.equals(norm)) {
                sessionManager.setActiveProfile(null);
            }
            notifyStateChanged();
        }
        return deleted;
    }

    /** Saves a new named custom EQ preset (or overwrites an existing preset with the same name). */
    public synchronized CustomPreset saveCustomPresetFromProfile(String name, DeviceProfile profile) {
        CustomPreset saved = customPresetStore.saveFromProfile(name, profile);
        logStore.log("PROFILE", "Saved custom EQ preset \"" + saved.getName()
                + "\" (" + saved.getBandMode().getBandCount() + " bands, preamp "
                + saved.getPreampDb() + " dB)");
        notifyStateChanged();
        return saved;
    }

    /** Overwrites an existing custom EQ preset's curve with the provided profile's bands and preamp. */
    public synchronized CustomPreset updateCustomPresetFromProfile(String presetId, DeviceProfile profile) {
        CustomPreset existing = customPresetStore.getPreset(presetId);
        if (existing == null || profile == null) {
            return null;
        }
        existing.setBandMode(profile.getBandMode());
        existing.setAllGains(profile.getGainsDb());
        existing.setPreampDb(profile.getPreampDb());
        CustomPreset saved = customPresetStore.savePreset(existing);
        logStore.log("PROFILE", "Updated custom EQ preset \"" + saved.getName() + "\"");
        notifyStateChanged();
        return saved;
    }

    /** Renames an existing saved custom EQ preset. */
    public synchronized boolean renameCustomPreset(String presetId, String newName) {
        boolean ok = customPresetStore.renamePreset(presetId, newName);
        if (ok) {
            logStore.log("PROFILE", "Renamed custom EQ preset to \"" + newName.trim() + "\"");
            notifyStateChanged();
        }
        return ok;
    }

    /** Deletes a saved custom EQ preset by ID. */
    public synchronized boolean deleteCustomPreset(String presetId) {
        CustomPreset existing = customPresetStore.getPreset(presetId);
        boolean deleted = customPresetStore.deletePreset(presetId);
        if (deleted) {
            logStore.log("PROFILE", "Deleted custom EQ preset \""
                    + (existing != null ? existing.getName() : presetId) + "\"");
            notifyStateChanged();
        }
        return deleted;
    }

    public synchronized void setUseGlobalSessionZero(boolean enabled) {
        appPrefs.setUseGlobalSessionZero(enabled);
        sessionManager.setUseGlobalSessionZero(enabled);
        notifyStateChanged();
    }

    public synchronized ProfileStore.ImportResult importProfilesJson(String json, boolean replaceExisting) {
        ProfileStore.ImportResult res = profileStore.importJson(json, replaceExisting);
        logStore.log("PROFILE", "Imported JSON: added=" + res.addedCount
                + ", updated=" + res.updatedCount + " (replace=" + replaceExisting + ")");
        if (activeDevice != null) {
            DeviceProfile active = profileStore.getProfile(activeDevice.mac);
            sessionManager.setActiveProfile(active);
        }
        notifyStateChanged();
        return res;
    }

    /** Handles OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION intents cleanly from receiver or Activity. */
    public void handleAudioSessionBroadcast(Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        int sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
        String pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
        int contentType = intent.getIntExtra(AudioEffect.EXTRA_CONTENT_TYPE, -1);

        if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(action)) {
            sessionManager.onExternalSessionOpened(sessionId, pkg, contentType);
            notifyStateChanged();
        } else if (AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION.equals(action)) {
            sessionManager.onExternalSessionClosed(sessionId, pkg);
            notifyStateChanged();
        }
    }

    public List<BtAudioDevice> listAllKnownAudioDevices() {
        return BluetoothDeviceHelper.listAllKnownAudioDevices(
                appContext, a2dpProxy, profileStore.getAllProfiles());
    }

    private void notifyStateChanged() {
        for (Listener l : listeners) {
            try { l.onRuntimeStateChanged(); } catch (Exception ignored) {}
        }
    }

    private void notifyUnknownDevice(BtAudioDevice device) {
        for (Listener l : listeners) {
            try { l.onUnknownDeviceConnected(device); } catch (Exception ignored) {}
        }
    }
}