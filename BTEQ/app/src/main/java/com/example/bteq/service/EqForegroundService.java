package com.example.bteq.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.example.bteq.R;
import com.example.bteq.bluetooth.BluetoothDeviceHelper;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.diag.EventLogStore;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.ui.MainActivity;

/**
 * Foreground service (type connectedDevice) that monitors Bluetooth connections,
 * applies per-device EQ profiles within 2 seconds, releases effects on disconnect,
 * and handles external OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION broadcasts.
 */
public class EqForegroundService extends Service implements BteqRuntime.Listener {

    public static final String ACTION_START_OR_SYNC = "com.example.bteq.action.START_OR_SYNC";
    public static final String ACTION_CREATE_UNKNOWN_PROFILE = "com.example.bteq.action.CREATE_UNKNOWN_PROFILE";
    public static final String ACTION_DISMISS_UNKNOWN_PROFILE = "com.example.bteq.action.DISMISS_UNKNOWN_PROFILE";
    public static final String EXTRA_MAC = "extra_mac";
    public static final String EXTRA_NAME = "extra_name";

    private static final String CHANNEL_SERVICE = "bteq_service_channel";
    private static final String CHANNEL_PROMPT = "bteq_new_device_channel";
    private static final int SERVICE_NOTIF_ID = 1001;
    private static final int UNKNOWN_NOTIF_ID = 1002;
    private static final long ROUTE_SYNC_DEBOUNCE_MS = 150L;

    private BteqRuntime runtime;
    private AudioManager audioManager;
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothA2dp a2dpProxy;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String pendingTriggerReason = "init";
    private final Runnable debouncedSyncRunnable = () -> {
        if (runtime != null) {
            runtime.syncConnectedBluetoothDevice(pendingTriggerReason);
            updateServiceNotification();
        }
    };

    private final AudioDeviceCallback audioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
            for (AudioDeviceInfo d : addedDevices) {
                if (BluetoothDeviceHelper.isBluetoothAudioOutput(d)) {
                    scheduleSync("AudioRouteAdded");
                    return;
                }
            }
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
            for (AudioDeviceInfo d : removedDevices) {
                if (BluetoothDeviceHelper.isBluetoothAudioOutput(d)) {
                    scheduleSync("AudioRouteRemoved");
                    return;
                }
            }
        }
    };

    private final BroadcastReceiver btAndSessionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            switch (action) {
                case BluetoothDevice.ACTION_ACL_CONNECTED: {
                    BluetoothDevice dev = getBluetoothDeviceExtra(intent);
                    runtime.getLogStore().log("BT", "ACL_CONNECTED: " + safeDevLabel(dev));
                    scheduleSync("ACL_CONNECTED");
                    break;
                }
                case BluetoothDevice.ACTION_ACL_DISCONNECTED: {
                    BluetoothDevice dev = getBluetoothDeviceExtra(intent);
                    runtime.getLogStore().log("BT", "ACL_DISCONNECTED: " + safeDevLabel(dev));
                    scheduleSync("ACL_DISCONNECTED");
                    break;
                }
                case BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED: {
                    int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                    BluetoothDevice dev = getBluetoothDeviceExtra(intent);
                    runtime.getLogStore().log("BT", "A2DP state=" + stateName(state) + " " + safeDevLabel(dev));
                    scheduleSync("A2DP_" + stateName(state));
                    break;
                }
                case BluetoothAdapter.ACTION_STATE_CHANGED: {
                    int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        runtime.getLogStore().log("BT", "Bluetooth adapter turned OFF");
                        scheduleSync("BT_OFF");
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        runtime.getLogStore().log("BT", "Bluetooth adapter turned ON");
                        scheduleSync("BT_ON");
                    }
                    break;
                }
                case AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION:
                case AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION: {
                    runtime.handleAudioSessionBroadcast(intent);
                    updateServiceNotification();
                    break;
                }
            }
        }
    };

    private final BluetoothProfile.ServiceListener a2dpListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.A2DP && proxy instanceof BluetoothA2dp) {
                a2dpProxy = (BluetoothA2dp) proxy;
                runtime.setA2dpProxy(a2dpProxy);
                scheduleSync("A2DP_ProxyReady");
            }
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null;
                runtime.setA2dpProxy(null);
            }
        }
    };

    public static Intent createStartIntent(Context context) {
        Intent i = new Intent(context, EqForegroundService.class);
        i.setAction(ACTION_START_OR_SYNC);
        return i;
    }

    /** Safely starts the connectedDevice foreground service when permitted. */
    public static boolean startIfPermitted(Context context) {
        if (!BluetoothDeviceHelper.hasBluetoothPermission(context)) {
            EventLogStore.getInstance().log("SERVICE", "Deferred FGS start until BLUETOOTH_CONNECT is granted");
            return false;
        }
        try {
            ContextCompat.startForegroundService(context, createStartIntent(context));
            return true;
        } catch (Exception e) {
            EventLogStore.getInstance().logError("SERVICE", "Could not start foreground service", e);
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        runtime = BteqRuntime.getInstance(this);
        createNotificationChannels();

        // Check BLUETOOTH_CONNECT before entering connectedDevice foreground mode on API 31+
        if (!BluetoothDeviceHelper.hasBluetoothPermission(this)) {
            runtime.getLogStore().log("SERVICE", "Stopping service: BLUETOOTH_CONNECT not granted");
            stopSelf();
            return;
        }

        enterForeground();

        audioManager = getSystemService(AudioManager.class);
        if (audioManager != null) {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler);
        }

        bluetoothAdapter = BluetoothDeviceHelper.getBluetoothAdapter(this);
        if (bluetoothAdapter != null) {
            try {
                bluetoothAdapter.getProfileProxy(this, a2dpListener, BluetoothProfile.A2DP);
            } catch (Exception e) {
                runtime.getLogStore().logError("BT", "Failed binding A2DP profile proxy", e);
            }
        }

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        filter.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        ContextCompat.registerReceiver(this, btAndSessionReceiver, filter, ContextCompat.RECEIVER_EXPORTED);

        runtime.addListener(this);
        runtime.setServiceRunning(true);
        runtime.getLogStore().log("SERVICE", "EqForegroundService started (connectedDevice)");

        // Probe session 0 once at service start so diagnostics immediately has a verdict
        if (!runtime.getSessionManager().getSessionZeroStatus().probed) {
            runtime.getSessionManager().probeSessionZero();
        }
        scheduleSync("ServiceStart");
    }

    private void enterForeground() {
        Notification notification = buildServiceNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(SERVICE_NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(SERVICE_NOTIF_ID, notification);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!BluetoothDeviceHelper.hasBluetoothPermission(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_CREATE_UNKNOWN_PROFILE.equals(action)) {
                String mac = intent.getStringExtra(EXTRA_MAC);
                String name = intent.getStringExtra(EXTRA_NAME);
                runtime.createDefaultProfileForDevice(mac, name);
                cancelUnknownNotification();
                updateServiceNotification();
            } else if (ACTION_DISMISS_UNKNOWN_PROFILE.equals(action)) {
                String mac = intent.getStringExtra(EXTRA_MAC);
                runtime.dismissPendingUnknownDevice(mac);
                cancelUnknownNotification();
            } else {
                scheduleSync("StartCommandSync");
            }
        } else {
            scheduleSync("StickyRestart");
        }
        return START_STICKY;
    }

    private void scheduleSync(String reason) {
        pendingTriggerReason = reason;
        mainHandler.removeCallbacks(debouncedSyncRunnable);
        mainHandler.postDelayed(debouncedSyncRunnable, ROUTE_SYNC_DEBOUNCE_MS);
    }

    @Override
    public void onRuntimeStateChanged() {
        mainHandler.post(this::updateServiceNotification);
    }

    @Override
    public void onUnknownDeviceConnected(BtAudioDevice device) {
        mainHandler.post(() -> showUnknownDeviceNotification(device));
    }

    private void updateServiceNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && BluetoothDeviceHelper.hasNotificationPermission(this)) {
            nm.notify(SERVICE_NOTIF_ID, buildServiceNotification());
        }
    }

    private Notification buildServiceNotification() {
        BtAudioDevice active = runtime != null ? runtime.getActiveDevice() : null;
        DeviceProfile profile = runtime != null ? runtime.getSessionManager().getActiveProfile() : null;
        int attachedCount = runtime != null
                ? runtime.getSessionManager().getTrackedSessionSnapshots().size()
                : 0;

        String title;
        String text;
        if (active != null && profile != null) {
            title = "MemEQ DEV • " + profile.getDisplayName();
            String state = !profile.isEnabled() ? "Bypassed"
                    : (runtime.getSessionManager().isAbCompareFlatA() ? "A/B: Flat (A)" : "EQ Active");
            text = state + " (" + profile.getBandMode().getBandCount() + " bands, "
                    + attachedCount + " app sessions)";
        } else if (active != null) {
            title = "MemEQ DEV • " + active.name;
            text = "Connected (" + active.mac + ") — no EQ profile saved";
        } else {
            title = "MemEQ DEV Auto-EQ Ready";
            text = "Waiting for Bluetooth audio device...";
        }

        Intent launch = new Intent(this, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_SERVICE)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
    }

    private void showUnknownDeviceNotification(BtAudioDevice device) {
        if (device == null || !BluetoothDeviceHelper.hasNotificationPermission(this)) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 10, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent createIntent = new Intent(this, EqForegroundService.class);
        createIntent.setAction(ACTION_CREATE_UNKNOWN_PROFILE);
        createIntent.putExtra(EXTRA_MAC, device.mac);
        createIntent.putExtra(EXTRA_NAME, device.name);
        PendingIntent createPi = PendingIntent.getService(this, 11, createIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent dismissIntent = new Intent(this, EqForegroundService.class);
        dismissIntent.setAction(ACTION_DISMISS_UNKNOWN_PROFILE);
        dismissIntent.putExtra(EXTRA_MAC, device.mac);
        PendingIntent dismissPi = PendingIntent.getService(this, 12, dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notif = new NotificationCompat.Builder(this, CHANNEL_PROMPT)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("New Bluetooth audio device: " + device.name)
                .setContentText("Create a default Flat EQ profile for " + device.mac + "?")
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .addAction(0, "Create Flat Profile", createPi)
                .addAction(0, "Dismiss", dismissPi)
                .build();
        nm.notify(UNKNOWN_NOTIF_ID, notif);
    }

    private void cancelUnknownNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.cancel(UNKNOWN_NOTIF_ID);
        }
    }

    private void createNotificationChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel serviceChan = new NotificationChannel(
                CHANNEL_SERVICE, "MemEQ DEV Auto-EQ Status", NotificationManager.IMPORTANCE_LOW);
        serviceChan.setShowBadge(false);
        nm.createNotificationChannel(serviceChan);

        NotificationChannel promptChan = new NotificationChannel(
                CHANNEL_PROMPT, "New Bluetooth Device Prompt", NotificationManager.IMPORTANCE_DEFAULT);
        nm.createNotificationChannel(promptChan);
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice getBluetoothDeviceExtra(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    @SuppressWarnings("MissingPermission")
    private String safeDevLabel(BluetoothDevice dev) {
        if (dev == null) return "(null)";
        String addr = dev.getAddress();
        String name = null;
        if (BluetoothDeviceHelper.hasBluetoothPermission(this)) {
            try { name = dev.getName(); } catch (SecurityException ignored) {}
        }
        return (name != null ? name : "Unknown") + " [" + addr + "]";
    }

    private static String stateName(int state) {
        switch (state) {
            case BluetoothProfile.STATE_CONNECTED: return "CONNECTED";
            case BluetoothProfile.STATE_CONNECTING: return "CONNECTING";
            case BluetoothProfile.STATE_DISCONNECTED: return "DISCONNECTED";
            case BluetoothProfile.STATE_DISCONNECTING: return "DISCONNECTING";
            default: return String.valueOf(state);
        }
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacks(debouncedSyncRunnable);
        if (runtime != null) {
            runtime.removeListener(this);
            runtime.setServiceRunning(false);
            runtime.setA2dpProxy(null);
            runtime.getSessionManager().setActiveProfile(null);
            runtime.getLogStore().log("SERVICE", "EqForegroundService stopped");
        }
        try { unregisterReceiver(btAndSessionReceiver); } catch (Exception ignored) {}
        if (audioManager != null) {
            try { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback); } catch (Exception ignored) {}
        }
        if (bluetoothAdapter != null && a2dpProxy != null) {
            try { bluetoothAdapter.closeProfileProxy(BluetoothProfile.A2DP, a2dpProxy); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}