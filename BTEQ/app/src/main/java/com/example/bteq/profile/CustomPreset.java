package com.example.bteq.profile;

import java.util.Arrays;
import java.util.UUID;

/**
 * Pure-Java model for a user-saved custom EQ preset containing band mode, per-band gains,
 * and preamp gain. Independent of specific Bluetooth device profiles so users can create,
 * save, rename, delete, and apply multiple custom EQ curves across devices.
 */
public class CustomPreset {
    private String id;
    private String name;
    private BandMode bandMode;
    private float[] gainsDb;
    private float preampDb;
    private long updatedAt;

    public CustomPreset() {
        this.id = UUID.randomUUID().toString();
        this.name = "Custom Preset";
        this.bandMode = BandMode.TEN;
        this.gainsDb = new float[this.bandMode.getBandCount()];
        this.preampDb = 0f;
        this.updatedAt = System.currentTimeMillis();
    }

    public CustomPreset(String id, String name, BandMode bandMode, float[] gainsDb, float preampDb) {
        this.id = id;
        this.name = name;
        this.bandMode = bandMode != null ? bandMode : BandMode.TEN;
        this.gainsDb = gainsDb != null ? gainsDb.clone() : new float[this.bandMode.getBandCount()];
        this.preampDb = preampDb;
        this.updatedAt = System.currentTimeMillis();
        normalize();
    }

    /** Creates a new custom preset with a generated ID from raw EQ settings. */
    public static CustomPreset create(String name, BandMode bandMode, float[] gainsDb, float preampDb) {
        return new CustomPreset(UUID.randomUUID().toString(), name, bandMode, gainsDb, preampDb);
    }

    /**
     * Built-in starter custom preset modeled from the "flat" curve up to 1 kHz
     * relative to Original (31:-4, 62:-4, 125:+1, 250:-1, 500:-10, 1k:-12 dB) and flat (0 dB) from 2k to 16k.
     */
    public static CustomPreset createZebDukeAppFlat() {
        return create(
                "Zeb duke app flat",
                BandMode.TEN,
                new float[]{-4.0f, -4.0f, 1.0f, -1.0f, -10.0f, -12.0f, 0.0f, 0.0f, 0.0f, 0.0f},
                0.0f
        );
    }

    /** Captures the current EQ curve of a device profile as a new named custom preset. */
    public static CustomPreset fromProfile(String name, DeviceProfile profile) {
        if (profile == null) {
            return create(name, BandMode.TEN, null, 0f);
        }
        return create(name, profile.getBandMode(), profile.getGainsDb(), profile.getPreampDb());
    }

    /** Ensures all fields are valid, non-null, properly sized, and clamped to [-12, +12] dB. */
    public void normalize() {
        if (id == null || id.trim().isEmpty()) {
            id = UUID.randomUUID().toString();
        } else {
            id = id.trim();
        }
        if (name == null || name.trim().isEmpty()) {
            name = "Custom Preset";
        } else {
            name = name.trim();
        }
        if (bandMode == null) {
            bandMode = BandMode.TEN;
        }
        int expected = bandMode.getBandCount();
        float[] clean = new float[expected];
        if (gainsDb != null) {
            int copyCount = Math.min(expected, gainsDb.length);
            for (int i = 0; i < copyCount; i++) {
                clean[i] = DeviceProfile.clamp(gainsDb[i]);
            }
        }
        gainsDb = clean;
        preampDb = DeviceProfile.clamp(preampDb);
        if (updatedAt <= 0L) {
            updatedAt = System.currentTimeMillis();
        }
    }

    /** Copies the preset's band mode, gains, and preamp into the target device profile. */
    public void applyTo(DeviceProfile profile) {
        if (profile == null) {
            return;
        }
        normalize();
        profile.setBandMode(bandMode);
        profile.setAllGains(gainsDb);
        profile.setPreampDb(preampDb);
    }

    /** Returns true if the target profile currently matches this preset's mode, preamp, and bands. */
    public boolean matches(DeviceProfile profile) {
        if (profile == null) {
            return false;
        }
        normalize();
        if (profile.getBandMode() != bandMode) {
            return false;
        }
        if (Math.abs(preampDb - profile.getPreampDb()) > 0.051f) {
            return false;
        }
        float[] profileGains = profile.getGainsDb();
        if (profileGains.length != gainsDb.length) {
            return false;
        }
        for (int i = 0; i < gainsDb.length; i++) {
            if (Math.abs(gainsDb[i] - profileGains[i]) > 0.051f) {
                return false;
            }
        }
        return true;
    }

    /** Returns a deep copy of this custom preset. */
    public CustomPreset copy() {
        normalize();
        CustomPreset clone = new CustomPreset(id, name, bandMode, gainsDb, preampDb);
        clone.updatedAt = updatedAt;
        return clone;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
        normalize();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        normalize();
        touch();
    }

    public BandMode getBandMode() {
        return bandMode;
    }

    public void setBandMode(BandMode bandMode) {
        BandMode next = bandMode != null ? bandMode : BandMode.TEN;
        if (this.bandMode != next) {
            this.bandMode = next;
            this.gainsDb = new float[next.getBandCount()];
            touch();
        }
    }

    public float[] getGainsDb() {
        normalize();
        return gainsDb.clone();
    }

    public void setAllGains(float[] gains) {
        normalize();
        if (gains != null) {
            int count = Math.min(gainsDb.length, gains.length);
            for (int i = 0; i < count; i++) {
                gainsDb[i] = DeviceProfile.clamp(gains[i]);
            }
        }
        touch();
    }

    public float getPreampDb() {
        return preampDb;
    }

    public void setPreampDb(float preampDb) {
        this.preampDb = DeviceProfile.clamp(preampDb);
        touch();
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void touch() {
        this.updatedAt = System.currentTimeMillis();
    }

    @Override
    public String toString() {
        return "CustomPreset{id='" + id + "', name='" + name + "', bandMode=" + bandMode
                + ", preampDb=" + preampDb + ", gainsDb=" + Arrays.toString(gainsDb) + "}";
    }
}
