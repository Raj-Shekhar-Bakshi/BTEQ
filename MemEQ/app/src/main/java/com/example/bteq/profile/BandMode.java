package com.example.bteq.profile;

import java.util.Locale;

/**
 * Defines the two available EQ band configurations.
 * Pure Java — no Android imports.
 */
public enum BandMode {

    SIX(new float[]{60f, 170f, 500f, 1500f, 4000f, 10000f}),
    TEN(new float[]{31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f});

    private final float[] centerFrequencies;

    BandMode(float[] centerFrequencies) {
        this.centerFrequencies = centerFrequencies;
    }

    /** Centre frequencies in Hz. */
    public float[] getCenterFrequencies() {
        return centerFrequencies.clone();
    }

    /** Number of bands. */
    public int getBandCount() {
        return centerFrequencies.length;
    }

    /** Human-readable label for band i (e.g. "1 kHz"). */
    public String bandLabel(int i) {
        float hz = centerFrequencies[i];
        if (hz >= 1000f) {
            float k = hz / 1000f;
            return (k == (int) k)
                    ? ((int) k) + " kHz"
                    : String.format(Locale.US, "%.1f kHz", k);
        }
        return ((int) hz) + " Hz";
    }
}
