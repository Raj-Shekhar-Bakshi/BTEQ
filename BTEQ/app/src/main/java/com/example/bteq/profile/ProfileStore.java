package com.example.bteq.profile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent JSON-backed store for per-device EQ profiles.
 * Pure Java — no Android imports.
 */
public class ProfileStore {

    public static class ImportResult {
        public final int addedCount;
        public final int updatedCount;
        public final int totalCount;

        public ImportResult(int addedCount, int updatedCount, int totalCount) {
            this.addedCount = addedCount;
            this.updatedCount = updatedCount;
            this.totalCount = totalCount;
        }
    }

    private final File storageFile;
    private final Map<String, DeviceProfile> profilesByMac = new LinkedHashMap<>();

    public ProfileStore(File storageFile) {
        this.storageFile = storageFile;
        reloadFromDisk();
    }

    /** Reloads profiles from the backing JSON file into memory. */
    public synchronized void reloadFromDisk() {
        profilesByMac.clear();
        if (storageFile == null || !storageFile.exists()) {
            return;
        }
        try {
            String json = ProfileFileIo.readUtf8(storageFile);
            if (json == null || json.trim().isEmpty()) {
                return;
            }
            List<DeviceProfile> loaded = ProfileSerializer.parseImportJson(json);
            for (DeviceProfile p : loaded) {
                profilesByMac.put(DeviceProfile.normalizeMac(p.getId()), p.copy());
            }
        } catch (Exception ignored) {
            // Corrupt file should not crash startup; caller starts clean and next save overwrites.
        }
    }

    /** Returns defensive copies of all saved profiles sorted by display name. */
    public synchronized List<DeviceProfile> getAllProfiles() {
        List<DeviceProfile> list = new ArrayList<>();
        for (DeviceProfile p : profilesByMac.values()) {
            list.add(p.copy());
        }
        Collections.sort(list, Comparator.comparing(
                p -> p.getDisplayName() != null ? p.getDisplayName().toLowerCase(java.util.Locale.US) : ""));
        return list;
    }

    /** Looks up a profile by Bluetooth MAC address (case-insensitive), or returns null. */
    public synchronized DeviceProfile getProfile(String macAddress) {
        String key = DeviceProfile.normalizeMac(macAddress);
        if (key.isEmpty()) return null;
        DeviceProfile found = profilesByMac.get(key);
        return found != null ? found.copy() : null;
    }

    /** Returns true if a profile exists for the given MAC address. */
    public synchronized boolean hasProfile(String macAddress) {
        String key = DeviceProfile.normalizeMac(macAddress);
        return !key.isEmpty() && profilesByMac.containsKey(key);
    }

    /** Creates or updates a device profile and persists all profiles to JSON. */
    public synchronized void saveProfile(DeviceProfile profile) {
        if (profile == null) return;
        DeviceProfile copy = profile.copy();
        copy.normalize();
        String key = DeviceProfile.normalizeMac(copy.getId());
        if (key.isEmpty()) return;
        profilesByMac.put(key, copy);
        persistToDisk();
    }

    /** Deletes a profile by MAC address and persists the change. */
    public synchronized boolean deleteProfile(String macAddress) {
        String key = DeviceProfile.normalizeMac(macAddress);
        if (key.isEmpty()) return false;
        DeviceProfile removed = profilesByMac.remove(key);
        if (removed != null) {
            persistToDisk();
            return true;
        }
        return false;
    }

    /** Exports all stored profiles as a single pretty-printed JSON array string. */
    public synchronized String exportAllJson() {
        return ProfileSerializer.toJsonArray(getAllProfiles());
    }

    /**
     * Imports profiles from a JSON string (array or single profile object).
     * When replaceExisting is true, existing profiles are cleared before importing.
     */
    public synchronized ImportResult importJson(String json, boolean replaceExisting) {
        List<DeviceProfile> incoming = ProfileSerializer.parseImportJson(json);
        if (replaceExisting) {
            profilesByMac.clear();
        }
        int added = 0;
        int updated = 0;
        for (DeviceProfile p : incoming) {
            String key = DeviceProfile.normalizeMac(p.getId());
            if (key.isEmpty()) continue;
            if (profilesByMac.containsKey(key)) {
                updated++;
            } else {
                added++;
            }
            profilesByMac.put(key, p.copy());
        }
        persistToDisk();
        return new ImportResult(added, updated, incoming.size());
    }

    private void persistToDisk() {
        if (storageFile == null) return;
        String json = ProfileSerializer.toJsonArray(new ArrayList<>(profilesByMac.values()));
        try {
            ProfileFileIo.writeUtf8Atomic(storageFile, json);
        } catch (IOException ignored) {
            // Best-effort disk flush; caller preserves in-memory profile state.
        }
    }
}