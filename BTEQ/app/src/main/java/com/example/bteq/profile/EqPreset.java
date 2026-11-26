package com.example.bteq.profile;

/**
 * Built-in EQ presets. Pure Java — no Android imports.
 */
public enum EqPreset {

    FLAT("Flat"),
    BASS_BOOST("Bass Boost"),
    VOCAL("Vocal"),
    TREBLE("Treble"),
    CUSTOM("Custom");

    private final String displayName;

    EqPreset(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() { return displayName; }

    // ---- Six-band gains ----
    private static final float[] FLAT_6      = {0, 0, 0, 0, 0, 0};
    private static final float[] BASS_6      = {10, 7, 2, 0, 0, 0};
    private static final float[] VOCAL_6     = {-2, 0, 5, 6, 3, 0};
    private static final float[] TREBLE_6    = {0, 0, 0, 2, 7, 10};

    // ---- Ten-band gains ----
    private static final float[] FLAT_10     = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    private static final float[] BASS_10     = {10, 9, 7, 4, 1, 0, 0, 0, 0, 0};
    private static final float[] VOCAL_10    = {-2, -1, 0, 2, 5, 6, 4, 2, 0, -1};
    private static final float[] TREBLE_10   = {0, 0, 0, 0, 0, 1, 3, 6, 9, 10};

    /**
     * Returns preset gain values for the given band mode.
     * Returns null for CUSTOM (caller keeps existing gains).
     */
    public float[] getGains(BandMode mode) {
        if (this == CUSTOM) return null;
        switch (mode) {
            case SIX:
                switch (this) {
                    case FLAT:       return FLAT_6.clone();
                    case BASS_BOOST: return BASS_6.clone();
                    case VOCAL:      return VOCAL_6.clone();
                    case TREBLE:     return TREBLE_6.clone();
                }
                break;
            case TEN:
                switch (this) {
                    case FLAT:       return FLAT_10.clone();
                    case BASS_BOOST: return BASS_10.clone();
                    case VOCAL:      return VOCAL_10.clone();
                    case TREBLE:     return TREBLE_10.clone();
                }
                break;
        }
        return null;
    }

    /** Preset preamp for the named preset. 0 for all built-ins. */
    public float getPreamp() {
        return 0f;
    }

    /**
     * Returns the matching built-in preset for the profile's band gains & preamp,
     * or {@link #CUSTOM} if no built-in preset matches.
     */
    public static EqPreset detectMatchingPreset(DeviceProfile profile) {
        if (profile == null) return FLAT;
        float[] actual = profile.getGainsDb();
        BandMode mode = profile.getBandMode();
        for (EqPreset preset : values()) {
            if (preset == CUSTOM) continue;
            if (Math.abs(profile.getPreampDb() - preset.getPreamp()) > 0.05f) continue;
            float[] expected = preset.getGains(mode);
            if (expected != null && expected.length == actual.length) {
                boolean match = true;
                for (int i = 0; i < expected.length; i++) {
                    if (Math.abs(expected[i] - actual[i]) > 0.05f) {
                        match = false;
                        break;
                    }
                }
                if (match) return preset;
            }
        }
        return CUSTOM;
    }
}
