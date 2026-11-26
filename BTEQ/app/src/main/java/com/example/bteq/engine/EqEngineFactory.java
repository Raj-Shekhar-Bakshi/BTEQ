package com.example.bteq.engine;

import android.util.Log;

import com.example.bteq.profile.BandMode;

/**
 * Creates the DynamicsProcessing EQ backend for a given audio session.
 */
public class EqEngineFactory {

    private static final String TAG = "EqEngineFactory";

    /**
     * Create a DynamicsProcessing EQ backend for the given audio session and band mode.
     */
    public static EqBackend create(int audioSessionId, BandMode bandMode) {
        float[] freqs = bandMode.getCenterFrequencies();
        DynamicsProcessingBackend dp = new DynamicsProcessingBackend(audioSessionId, freqs);
        Log.i(TAG, "Using DynamicsProcessing backend for session=" + audioSessionId);
        return dp;
    }
}