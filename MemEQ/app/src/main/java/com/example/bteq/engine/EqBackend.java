package com.example.bteq.engine;

/**
 * Common interface for EQ backends.
 */
public interface EqBackend {

    enum Type { DYNAMICS_PROCESSING }

    interface StatusListener {
        void onControlChanged(int sessionId, boolean hasControl);
        void onEnableChanged(int sessionId, boolean enabled);
    }

    /** Which backend this is. */
    Type getType();

    /** Audio session ID this backend is attached to (0 = global output mix). */
    int getAudioSessionId();

    /** Number of bands this backend actually presents to the profile. */
    int getBandCount();

    /** Set the gain for band i in dB (-12..+12). */
    void setBandGain(int band, float gainDb);

    /** Set all band gains at once. */
    void setAllBandGains(float[] gainsDb);

    /** Set the preamp gain in dB (-12..+12). */
    void setPreamp(float gainDb);

    /** Enable or disable the effect. */
    void setEnabled(boolean enabled);

    /** Whether the backend logically wants to be enabled. */
    boolean isEnabled();

    /** Whether AudioFlinger currently grants control of this effect to BTEQ. */
    boolean hasControl();

    /** Whether the underlying OS AudioEffect reports itself enabled. */
    boolean isEffectActive();

    /** Optional listener for control-loss or external enable/disable transitions. */
    void setStatusListener(StatusListener listener);

    /** Release native resources. */
    void release();

    /** Concise summary of the EQ engine parameters in use. */
    String getEngineParametersInfo();

    /** Human-readable status string for diagnostics. */
    String getStatusInfo();
}