package com.example.bteq.profile;

/**
 * One EQ profile per Bluetooth audio device.
 * Pure Java — no Android imports.
 */
public class DeviceProfile {

    public static final float MIN_GAIN = -12f;
    public static final float MAX_GAIN = 12f;

    private String id;           // MAC address
    private String displayName;
    private BandMode bandMode;
    private float[] gainsDb;
    private float preampDb;
    private boolean enabled;
    private long updatedAt;      // epoch millis

    /** Create a Flat profile for a new device. */
    public static DeviceProfile createDefault(String macAddress, String name) {
        DeviceProfile p = new DeviceProfile();
        p.id = macAddress;
        p.displayName = name;
        p.bandMode = BandMode.SIX;
        p.gainsDb = EqPreset.FLAT.getGains(BandMode.SIX);
        p.preampDb = 0f;
        p.enabled = true;
        p.updatedAt = System.currentTimeMillis();
        return p;
    }

    /** Create a defensive copy of this profile. */
    public DeviceProfile copy() {
        DeviceProfile p = new DeviceProfile();
        p.id = this.id;
        p.displayName = this.displayName;
        p.bandMode = this.bandMode;
        p.gainsDb = this.gainsDb != null ? this.gainsDb.clone() : new float[bandMode.getBandCount()];
        p.preampDb = this.preampDb;
        p.enabled = this.enabled;
        p.updatedAt = this.updatedAt;
        return p;
    }

    /** Create an in-memory reference profile (no real device). */
    public static DeviceProfile createTestProfile(BandMode mode) {
        DeviceProfile p = new DeviceProfile();
        p.id = "00:00:00:00:00:00";
        p.displayName = "Reference";
        p.bandMode = mode;
        p.gainsDb = EqPreset.FLAT.getGains(mode);
        p.preampDb = 0f;
        p.enabled = true;
        p.updatedAt = System.currentTimeMillis();
        return p;
    }

    // ---- Getters ----
    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public BandMode getBandMode() { return bandMode; }
    public float[] getGainsDb() { return gainsDb.clone(); }
    public float getPreampDb() { return preampDb; }
    public boolean isEnabled() { return enabled; }
    public long getUpdatedAt() { return updatedAt; }

    // ---- Setters with validation ----
    public void setDisplayName(String name) { this.displayName = name; touch(); }

    public void setBandMode(BandMode mode) {
        if (mode != null && mode != this.bandMode) {
            this.bandMode = mode;
            this.gainsDb = EqPreset.FLAT.getGains(mode);
            this.preampDb = 0f;
            touch();
        }
    }

    public void setGain(int band, float db) {
        if (band < 0 || band >= gainsDb.length) return;
        gainsDb[band] = clamp(db);
        touch();
    }

    public void setAllGains(float[] gains) {
        if (gains == null || gains.length != bandMode.getBandCount()) return;
        for (int i = 0; i < gains.length; i++) {
            gainsDb[i] = clamp(gains[i]);
        }
        touch();
    }

    public void setPreampDb(float db) {
        this.preampDb = clamp(db);
        touch();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        touch();
    }

    public void applyPreset(EqPreset preset) {
        if (preset == null) return;
        float[] g = preset.getGains(bandMode);
        if (g != null) {
            this.gainsDb = g;
            this.preampDb = preset.getPreamp();
            touch();
        }
    }

    /**
     * Ensures fields deserialized from JSON are valid and clamped to [-12, +12] dB.
     */
    public void normalize() {
        if (id != null) {
            id = normalizeMac(id);
        }
        if (bandMode == null) {
            bandMode = BandMode.SIX;
        }
        int expected = bandMode.getBandCount();
        float[] clean = new float[expected];
        if (gainsDb != null) {
            for (int i = 0; i < Math.min(expected, gainsDb.length); i++) {
                clean[i] = clamp(gainsDb[i]);
            }
        }
        gainsDb = clean;
        preampDb = clamp(preampDb);
        if (displayName == null || displayName.trim().isEmpty()) {
            displayName = (id != null && !id.isEmpty()) ? id : "Unknown Device";
        }
    }

    /** Normalizes a Bluetooth MAC address to trimmed uppercase format. */
    public static String normalizeMac(String mac) {
        return mac == null ? "" : mac.trim().toUpperCase(java.util.Locale.US);
    }

    // ---- Internal ----
    private void touch() { updatedAt = System.currentTimeMillis(); }

    public static float clamp(float db) {
        if (Float.isNaN(db)) return 0f;
        return Math.max(MIN_GAIN, Math.min(MAX_GAIN, db));
    }
}
