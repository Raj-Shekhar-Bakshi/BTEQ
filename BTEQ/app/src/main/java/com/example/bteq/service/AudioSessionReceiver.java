package com.example.bteq.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Manifest-registered receiver for AudioEffect session open/close broadcasts
 * sent by external music players (e.g. SimpMusic, Media3, Spotify, etc.).
 */
public class AudioSessionReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        BteqRuntime runtime = BteqRuntime.getInstance(context);
        runtime.handleAudioSessionBroadcast(intent);
        // Ensure service stays alive when permitted & enabled if a player session opens
        if (runtime.getAppPreferences().isServiceEnabled() && !runtime.isServiceRunning()) {
            EqForegroundService.startIfPermitted(context);
        }
    }
}