package com.example.bteq.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java thread-safe JSON store for user-saved custom EQ presets.
 * Persists custom presets to a JSON file without any Android framework dependency.
 */
public class CustomPresetStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<CustomPreset>>() { }.getType();

    private final File storageFile;
    private final Map<String, CustomPreset> presets = new LinkedHashMap<>();

    public CustomPresetStore(File storageFile) {
        if (storageFile == null) {
            throw new IllegalArgumentException("storageFile must not be null");
        }
        this.storageFile = storageFile;
        reloadFromDisk();
    }

    /** Reloads all saved custom presets from disk. */
    public synchronized void reloadFromDisk() {
        presets.clear();
        if (!storageFile.exists()) {
            return;
        }
        try {
            String json = ProfileFileIo.readUtf8(storageFile);
            if (json == null || json.trim().isEmpty()) {
                return;
            }
            List<CustomPreset> loaded = GSON.fromJson(json, LIST_TYPE);
            if (loaded == null) {
                return;
            }
            for (CustomPreset preset : loaded) {
                if (preset != null) {
                    preset.normalize();
                    presets.put(preset.getId(), preset);
                }
            }
        } catch (Exception ignored) {
            // Corrupt JSON falls back cleanly to an empty preset list rather than crashing startup.
        }
    }

    /** Returns deep copies of all saved custom presets sorted case-insensitively by name. */
    public synchronized List<CustomPreset> getAllPresets() {
        List<CustomPreset> result = new ArrayList<>(presets.size());
        for (CustomPreset preset : presets.values()) {
            result.add(preset.copy());
        }
        result.sort(Comparator
                .comparing((CustomPreset p) -> p.getName().toLowerCase(Locale.ROOT))
                .thenComparingLong(CustomPreset::getUpdatedAt));
        return result;
    }

    /** Looks up a preset by ID, returning a deep copy or null. */
    public synchronized CustomPreset getPreset(String id) {
        if (id == null) {
            return null;
        }
        CustomPreset found = presets.get(id.trim());
        return found != null ? found.copy() : null;
    }

    /** Looks up a preset by name (trimmed, case-insensitive), returning a deep copy or null. */
    public synchronized CustomPreset findByName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        String needle = name.trim();
        for (CustomPreset preset : presets.values()) {
            if (preset.getName().equalsIgnoreCase(needle)) {
                return preset.copy();
            }
        }
        return null;
    }

    /** Returns the first saved preset matching the device profile's mode, preamp, and gains, or null. */
    public synchronized CustomPreset findMatchingPreset(DeviceProfile profile) {
        if (profile == null) {
            return null;
        }
        for (CustomPreset preset : getAllPresets()) {
            if (preset.matches(profile)) {
                return preset;
            }
        }
        return null;
    }

    /** Inserts or updates a custom preset and writes the list to disk. */
    public synchronized CustomPreset savePreset(CustomPreset preset) {
        if (preset == null) {
            throw new IllegalArgumentException("preset must not be null");
        }
        CustomPreset copy = preset.copy();
        copy.touch();
        presets.put(copy.getId(), copy);
        persistToDisk();
        return copy.copy();
    }

    /** Saves a new custom preset or updates an existing one with the same name. */
    public synchronized CustomPreset saveFromProfile(String name, DeviceProfile profile) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Preset name must not be empty");
        }
        CustomPreset existing = findByName(name);
        if (existing != null && profile != null) {
            existing.setName(name.trim());
            existing.setBandMode(profile.getBandMode());
            existing.setAllGains(profile.getGainsDb());
            existing.setPreampDb(profile.getPreampDb());
            return savePreset(existing);
        }
        return savePreset(CustomPreset.fromProfile(name, profile));
    }

    /** Renames an existing preset if found and persists to disk. */
    public synchronized boolean renamePreset(String id, String newName) {
        if (id == null || newName == null || newName.trim().isEmpty()) {
            return false;
        }
        CustomPreset target = presets.get(id.trim());
        if (target == null) {
            return false;
        }
        target.setName(newName.trim());
        persistToDisk();
        return true;
    }

    /** Deletes a preset by ID and returns true if one was removed. */
    public synchronized boolean deletePreset(String id) {
        if (id == null) {
            return false;
        }
        CustomPreset removed = presets.remove(id.trim());
        if (removed != null) {
            persistToDisk();
            return true;
        }
        return false;
    }

    private void persistToDisk() {
        List<CustomPreset> ordered = getAllPresets();
        String json = GSON.toJson(ordered);
        try {
            ProfileFileIo.writeUtf8Atomic(storageFile, json);
        } catch (IOException e) {
            throw new RuntimeException("Failed to persist custom EQ presets", e);
        }
    }
}
