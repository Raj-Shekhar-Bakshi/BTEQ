package com.example.bteq.storage;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.bteq.profile.DeviceProfile;

import java.util.HashSet;
import java.util.Set;

/**
 * SharedPreferences wrapper for app-wide settings and one-time prompt tracking.
 */
public class AppPreferences {

    private static final String PREFS_NAME = "bteq_prefs";
    private static final String KEY_USE_SESSION_ZERO = "use_session_zero";
    private static final String KEY_SERVICE_ENABLED = "service_enabled";
    private static final String KEY_PROMPTED_UNKNOWN_MACS = "prompted_unknown_macs";
    private static final String KEY_LAST_SELECTED_MAC = "last_selected_mac";
    private static final String KEY_MIGRATED_FIXED_ZEB = "migrated_fixed_zeb_duke_flat";

    private final SharedPreferences prefs;

    public AppPreferences(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isUseGlobalSessionZero() {
        return prefs.getBoolean(KEY_USE_SESSION_ZERO, true);
    }

    public void setUseGlobalSessionZero(boolean enabled) {
        prefs.edit().putBoolean(KEY_USE_SESSION_ZERO, enabled).apply();
    }

    public boolean isServiceEnabled() {
        return prefs.getBoolean(KEY_SERVICE_ENABLED, true);
    }

    public void setServiceEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply();
    }

    public boolean hasPromptedUnknownMac(String mac) {
        String norm = DeviceProfile.normalizeMac(mac);
        if (norm.isEmpty()) return true;
        Set<String> set = prefs.getStringSet(KEY_PROMPTED_UNKNOWN_MACS, null);
        return set != null && set.contains(norm);
    }

    public void markUnknownMacPrompted(String mac) {
        String norm = DeviceProfile.normalizeMac(mac);
        if (norm.isEmpty()) return;
        Set<String> existing = prefs.getStringSet(KEY_PROMPTED_UNKNOWN_MACS, null);
        Set<String> updated = existing != null ? new HashSet<>(existing) : new HashSet<>();
        updated.add(norm);
        prefs.edit().putStringSet(KEY_PROMPTED_UNKNOWN_MACS, updated).apply();
    }

    public void clearPromptedUnknownMacs() {
        prefs.edit().remove(KEY_PROMPTED_UNKNOWN_MACS).apply();
    }

    public String getLastSelectedMac() {
        return prefs.getString(KEY_LAST_SELECTED_MAC, null);
    }

    public void setLastSelectedMac(String mac) {
        if (mac == null) {
            prefs.edit().remove(KEY_LAST_SELECTED_MAC).apply();
        } else {
            prefs.edit().putString(KEY_LAST_SELECTED_MAC, DeviceProfile.normalizeMac(mac)).apply();
        }
    }

    public boolean hasMigratedFixedZebPreset() {
        return prefs.getBoolean(KEY_MIGRATED_FIXED_ZEB, false);
    }

    public void markMigratedFixedZebPreset() {
        prefs.edit().putBoolean(KEY_MIGRATED_FIXED_ZEB, true).apply();
    }
}