package com.example.bteq.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * JSON serialization for DeviceProfile.
 * Uses Gson — no Android imports.
 */
public class ProfileSerializer {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .create();

    /** Serialize one profile to JSON. */
    public static String toJson(DeviceProfile profile) {
        return GSON.toJson(profile);
    }

    /** Deserialize one profile from JSON and clamp/validate fields. */
    public static DeviceProfile fromJson(String json) {
        DeviceProfile profile = GSON.fromJson(json, DeviceProfile.class);
        if (profile != null) {
            profile.normalize();
        }
        return profile;
    }

    /** Serialize a list of profiles to JSON. */
    public static String toJsonArray(List<DeviceProfile> profiles) {
        return GSON.toJson(profiles);
    }

    /** Deserialize a list of profiles from JSON and clamp/validate each item. */
    public static List<DeviceProfile> fromJsonArray(String json) {
        Type listType = new TypeToken<List<DeviceProfile>>() {}.getType();
        List<DeviceProfile> profiles = GSON.fromJson(json, listType);
        if (profiles == null) {
            return Collections.emptyList();
        }
        List<DeviceProfile> valid = new ArrayList<>();
        for (DeviceProfile p : profiles) {
            if (p != null) {
                p.normalize();
                valid.add(p);
            }
        }
        return valid;
    }

    /**
     * Parses exported JSON content supporting both JSON arrays ("[...]")
     * and single-profile JSON objects ("{...}"). Entries without an id are skipped.
     */
    public static List<DeviceProfile> parseImportJson(String json) {
        if (json == null) {
            throw new IllegalArgumentException("JSON content is empty");
        }
        String trimmed = json.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("JSON content is empty");
        }
        List<DeviceProfile> parsed;
        try {
            if (trimmed.startsWith("{")) {
                DeviceProfile single = fromJson(trimmed);
                parsed = single != null ? Collections.singletonList(single) : Collections.emptyList();
            } else {
                parsed = fromJsonArray(trimmed);
            }
        } catch (JsonSyntaxException e) {
            throw new IllegalArgumentException("Invalid JSON format: " + e.getMessage(), e);
        }
        List<DeviceProfile> result = new ArrayList<>();
        for (DeviceProfile p : parsed) {
            if (p != null && p.getId() != null && !p.getId().trim().isEmpty()) {
                p.normalize();
                result.add(p);
            }
        }
        return result;
    }
}
