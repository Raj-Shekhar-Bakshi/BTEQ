package com.example.bteq.service;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Starts the auto-apply foreground service on boot, app update,
 * or Bluetooth connection events when permitted by the OS & user preferences.
 */
public class BootAndBluetoothReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        BteqRuntime runtime = BteqRuntime.getInstance(context);
        if (!runtime.getAppPreferences().isServiceEnabled()) {
            return;
        }

        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            runtime.getLogStore().log("SERVICE", "Received " + action + " -> starting service");
            EqForegroundService.startIfPermitted(context);
        } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            runtime.getLogStore().log("BT", "Static receiver ACL_CONNECTED");
            EqForegroundService.startIfPermitted(context);
        } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                runtime.getLogStore().log("BT", "Static receiver A2DP CONNECTED");
                EqForegroundService.startIfPermitted(context);
            }
        }
    }
}