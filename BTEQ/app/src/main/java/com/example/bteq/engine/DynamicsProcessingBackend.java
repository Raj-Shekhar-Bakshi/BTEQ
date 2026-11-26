package com.example.bteq.engine;

import android.media.audiofx.DynamicsProcessing;
import android.util.Log;

import java.util.Locale;

/**
 * EQ backend using DynamicsProcessing pre-EQ (API 28+).
 *
 * DynamicsProcessing.EqBand expects monotonically increasing upper cutoff
 * frequencies, so each requested center frequency f[i] is given an upper cutoff
 * at the geometric midpoint sqrt(f[i] * f[i+1]), with the top band extending
 * to 20000 Hz. Updates are pushed to all channels.
 */
public class DynamicsProcessingBackend implements EqBackend {

    private static final String TAG = "DynProcBackend";
    private static final float TOP_BAND_CUTOFF_HZ = 20000f;
    private static final int EFFECT_PRIORITY = 100;

    private DynamicsProcessing dp;
    private final float[] centerFrequencies;
    private final float[] cutoffFrequencies;
    private final float[] currentGains;
    private float preamp = 0f;
    private boolean enabled = false;
    private final int audioSessionId;
    private final int channelCount;
    private StatusListener statusListener;

    public DynamicsProcessingBackend(int audioSessionId, float[] centerFrequencies) {
        this.audioSessionId = audioSessionId;
        this.centerFrequencies = centerFrequencies.clone();
        this.cutoffFrequencies = computeCutoffFrequencies(centerFrequencies);
        this.currentGains = new float[centerFrequencies.length];

        int bandCount = centerFrequencies.length;

        DynamicsProcessing.Config.Builder builder = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                /* channelCount */ 2,
                /* preEqInUse */ true,
                /* preEqBandCount */ bandCount,
                /* mbcInUse */ false,
                /* mbcBandCount */ 0,
                /* postEqInUse */ false,
                /* postEqBandCount */ 0,
                /* limiterInUse */ false
        );

        DynamicsProcessing.Eq preEq = new DynamicsProcessing.Eq(true, true, bandCount);
        for (int i = 0; i < bandCount; i++) {
            preEq.setBand(i, new DynamicsProcessing.EqBand(true, cutoffFrequencies[i], 0f));
        }
        builder.setPreEqAllChannelsTo(preEq);
        builder.setInputGainAllChannelsTo(0f);

        try {
            dp = new DynamicsProcessing(EFFECT_PRIORITY, audioSessionId, builder.build());
            dp.setPreEqAllChannelsTo(preEq);
            dp.setInputGainAllChannelsTo(0f);
            this.channelCount = dp.getChannelCount();

            dp.setControlStatusListener((effect, controlGranted) -> {
                if (statusListener != null) {
                    statusListener.onControlChanged(audioSessionId, controlGranted);
                }
            });
            dp.setEnableStatusListener((effect, isEnabled) -> {
                if (statusListener != null) {
                    statusListener.onEnableChanged(audioSessionId, isEnabled);
                }
            });

            Log.i(TAG, "DynamicsProcessing created (priority=" + EFFECT_PRIORITY
                    + ") for session " + audioSessionId
                    + " with " + bandCount + " pre-EQ bands across " + channelCount + " channels");
        } catch (Exception e) {
            Log.e(TAG, "Failed to create DynamicsProcessing for session " + audioSessionId, e);
            if (dp != null) {
                try { dp.release(); } catch (Exception ignored) {}
                dp = null;
            }
            throw new RuntimeException("DynamicsProcessing unavailable: " + e.getMessage(), e);
        }
    }

    /**
     * Converts desired band center frequencies to upper cutoff frequencies
     * using geometric midpoints between adjacent centers.
     */
    static float[] computeCutoffFrequencies(float[] centers) {
        float[] cutoffs = new float[centers.length];
        for (int i = 0; i < centers.length - 1; i++) {
            cutoffs[i] = (float) Math.sqrt(centers[i] * centers[i + 1]);
        }
        if (centers.length > 0) {
            cutoffs[centers.length - 1] = Math.max(TOP_BAND_CUTOFF_HZ, centers[centers.length - 1]);
        }
        return cutoffs;
    }

    @Override public Type getType() { return Type.DYNAMICS_PROCESSING; }

    @Override public int getAudioSessionId() { return audioSessionId; }

    @Override public int getBandCount() { return centerFrequencies.length; }

    @Override
    public void setBandGain(int band, float gainDb) {
        if (dp == null || band < 0 || band >= centerFrequencies.length) return;
        currentGains[band] = gainDb;
        try {
            DynamicsProcessing.EqBand eqBand =
                    new DynamicsProcessing.EqBand(true, cutoffFrequencies[band], gainDb);
            dp.setPreEqBandAllChannelsTo(band, eqBand);
        } catch (Exception e) {
            Log.e(TAG, "setBandGain failed for band " + band + " session " + audioSessionId, e);
        }
    }

    @Override
    public void setAllBandGains(float[] gainsDb) {
        if (gainsDb == null) return;
        for (int i = 0; i < Math.min(gainsDb.length, centerFrequencies.length); i++) {
            setBandGain(i, gainsDb[i]);
        }
    }

    @Override
    public void setPreamp(float gainDb) {
        if (dp == null) return;
        preamp = gainDb;
        try {
            dp.setInputGainAllChannelsTo(gainDb);
        } catch (Exception e) {
            Log.e(TAG, "setPreamp failed for session " + audioSessionId, e);
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        if (dp == null) return;
        this.enabled = enabled;
        try {
            dp.setEnabled(enabled);
        } catch (Exception e) {
            Log.e(TAG, "setEnabled failed for session " + audioSessionId, e);
        }
    }

    @Override public boolean isEnabled() { return enabled; }

    @Override
    public boolean hasControl() {
        if (dp == null) return false;
        try {
            return dp.hasControl();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public boolean isEffectActive() {
        if (dp == null) return false;
        try {
            return dp.getEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void setStatusListener(StatusListener listener) {
        this.statusListener = listener;
    }

    @Override
    public void release() {
        this.statusListener = null;
        if (dp != null) {
            try { dp.setControlStatusListener(null); } catch (Exception ignored) {}
            try { dp.setEnableStatusListener(null); } catch (Exception ignored) {}
            try { dp.setEnabled(false); } catch (Exception ignored) {}
            try { dp.release(); } catch (Exception ignored) {}
            dp = null;
        }
    }

    @Override
    public String getEngineParametersInfo() {
        return String.format(Locale.US,
                "Engine: DynamicsProcessing (Pre-EQ, VARIANT_FAVOR_FREQUENCY_RESOLUTION)\n"
                        + "Parameters: priority=%d, channels=%d, inputGain(preamp)=%+.1f dB, "
                        + "preEq=%d bands (enabled), mbc=off, postEq=off, limiter=off\n"
                        + "Range: -12.0 to +12.0 dB | Session: %d (Ctrl=%s, HW Enabled=%s)",
                EFFECT_PRIORITY, channelCount, preamp,
                centerFrequencies.length, audioSessionId,
                hasControl(), isEffectActive());
    }

    @Override
    public String getStatusInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("Backend: DynamicsProcessing (Pre-EQ, FreqRes)\n");
        sb.append("Session: ").append(audioSessionId)
                .append(" | Priority: ").append(EFFECT_PRIORITY)
                .append(" | Channels: ").append(channelCount);
        if (dp != null) {
            try {
                sb.append(" | Ctrl: ").append(dp.hasControl())
                        .append(" | HW Active: ").append(dp.getEnabled());
            } catch (Exception ignored) {}
        }
        sb.append("\n");

        float hwPreamp = preamp;
        if (dp != null) {
            try {
                hwPreamp = dp.getInputGainByChannelIndex(0);
            } catch (Exception ignored) {}
        }
        sb.append("Stages: Pre-EQ=").append(centerFrequencies.length)
                .append(" bands, MBC=off, Post-EQ=off, Limiter=off\n");
        sb.append(String.format(Locale.US, "Preamp (inputGain): %+.1f dB (hw %+.1f)\n", preamp, hwPreamp));

        for (int i = 0; i < centerFrequencies.length; i++) {
            float readGain = currentGains[i];
            if (dp != null) {
                try {
                    readGain = dp.getPreEqBandByChannelIndex(0, i).getGain();
                } catch (Exception ignored) {}
            }
            sb.append(String.format(Locale.US,
                    "  B%d (%5.0f Hz, <=%5.0f): %+.1f dB (hw %+.1f)\n",
                    i, centerFrequencies[i], cutoffFrequencies[i], currentGains[i], readGain));
        }
        return sb.toString();
    }
}