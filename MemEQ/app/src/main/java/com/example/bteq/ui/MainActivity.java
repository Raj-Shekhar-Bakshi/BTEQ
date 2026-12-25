package com.example.bteq.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.media.audiofx.AudioEffect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.example.bteq.R;
import com.example.bteq.audio.AudioOutputDeviceMonitor;
import com.example.bteq.bluetooth.BluetoothDeviceHelper;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.profile.ProfileSerializer;
import com.example.bteq.profile.ProfileStore;
import com.example.bteq.service.BteqRuntime;
import com.example.bteq.service.EqForegroundService;
import com.google.android.material.button.MaterialButton;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Main host activity for MemEQ (single-page Equalizer with merged device selector).
 */
public class MainActivity extends AppCompatActivity implements BteqRuntime.Listener {

    private BteqRuntime runtime;
    private AudioOutputDeviceMonitor audioOutputMonitor;
    private AudioOutputDeviceMonitor.Snapshot latestAudioOutputSnapshot;
    private TextView headerStatusBadge;
    private LiquidGlassBackdropView liquidGlassBackdrop;
    private LinearLayout permissionBanner;
    private TextView permissionBannerText;
    private MaterialButton permissionBannerAction;

    private String selectedDeviceMac;
    private String lastShownUnknownMac;
    private AlertDialog activeUnknownDialog;

    private final ActivityResultLauncher<String[]> permissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (runtime.getAppPreferences().isServiceEnabled()) {
                    EqForegroundService.startIfPermitted(this);
                }
                runtime.syncConnectedBluetoothDevice("PermissionsResult");
                refreshChrome();
            });

    private final ActivityResultLauncher<String> exportJsonLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri != null) {
                    writeProfilesToUri(uri);
                }
            });

    private final ActivityResultLauncher<String[]> importJsonLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    importProfilesFromUri(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        runtime = BteqRuntime.getInstance(this);
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        audioOutputMonitor = new AudioOutputDeviceMonitor(this, snapshot -> {
            latestAudioOutputSnapshot = snapshot;
            runtime.syncConnectedBluetoothDevice("AudioOutputCallback");
        });

        LinearLayout mainRoot = findViewById(R.id.mainRoot);
        headerStatusBadge = findViewById(R.id.headerStatusBadge);
        liquidGlassBackdrop = findViewById(R.id.liquidGlassBackdrop);
        permissionBanner = findViewById(R.id.permissionBanner);
        permissionBannerText = findViewById(R.id.permissionBannerText);
        permissionBannerAction = findViewById(R.id.permissionBannerAction);

        if (liquidGlassBackdrop != null) {
            liquidGlassBackdrop.applyThemeFraction(1f);
        }

        ViewCompat.setOnApplyWindowInsetsListener(mainRoot, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        headerStatusBadge.setOnClickListener(v -> {
            runtime.syncConnectedBluetoothDevice("BadgeTapRefresh");
            refreshCurrentEditor();
        });

        handleIncomingPanelIntent(getIntent());

        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.fragmentContainer, new EqFragment())
                    .commit();
        }

        requestMissingRuntimePermissionsOnFirstLaunch();
        if (runtime.getAppPreferences().isServiceEnabled()) {
            EqForegroundService.startIfPermitted(this);
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingPanelIntent(intent);
    }

    private void handleIncomingPanelIntent(Intent intent) {
        if (intent == null) return;
        int sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
        if (sessionId > 0) {
            String pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
            int contentType = intent.getIntExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC);
            runtime.getSessionManager().onExternalSessionOpened(sessionId, pkg, contentType);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (audioOutputMonitor != null) {
            audioOutputMonitor.start();
        }
    }

    @Override
    protected void onStop() {
        if (audioOutputMonitor != null) {
            audioOutputMonitor.stop();
        }
        super.onStop();
    }

    public AudioOutputDeviceMonitor.Snapshot getLatestAudioOutputSnapshot() {
        return latestAudioOutputSnapshot;
    }

    @Override
    protected void onResume() {
        super.onResume();
        runtime.addListener(this);
        if (runtime.getAppPreferences().isServiceEnabled() && !runtime.isServiceRunning()) {
            EqForegroundService.startIfPermitted(this);
        }
        runtime.syncConnectedBluetoothDevice("ActivityResume");
        refreshChrome();
        maybePromptPendingUnknownDevice(runtime.getPendingUnknownDevice());
    }

    @Override
    protected void onPause() {
        runtime.removeListener(this);
        super.onPause();
    }

    public BteqRuntime getRuntime() {
        return runtime;
    }

    /**
     * Resolves which profile MAC the Equalizer editor should display:
     * explicit selection -> active connected BT device -> last selected -> first saved profile.
     */
    public String getSelectedDeviceMac() {
        ProfileStore store = runtime.getProfileStore();
        if (selectedDeviceMac != null && store.hasProfile(selectedDeviceMac)) {
            return selectedDeviceMac;
        }
        BtAudioDevice active = runtime.getActiveDevice();
        if (active != null && store.hasProfile(active.mac)) {
            selectedDeviceMac = active.mac;
            return selectedDeviceMac;
        }
        String last = runtime.getAppPreferences().getLastSelectedMac();
        if (last != null && store.hasProfile(last)) {
            selectedDeviceMac = last;
            return selectedDeviceMac;
        }
        List<DeviceProfile> all = store.getAllProfiles();
        if (!all.isEmpty()) {
            selectedDeviceMac = all.get(0).getId();
            return selectedDeviceMac;
        }
        return null;
    }

    public void setSelectedDeviceMac(String mac) {
        this.selectedDeviceMac = DeviceProfile.normalizeMac(mac);
        runtime.getAppPreferences().setLastSelectedMac(this.selectedDeviceMac);
    }

    public void openEditorForDevice(String mac) {
        setSelectedDeviceMac(mac);
        refreshCurrentEditor();
    }

    private void refreshCurrentEditor() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragmentContainer);
        if (current instanceof EqFragment) {
            ((EqFragment) current).refreshDeviceSelectionAndState();
        }
    }

    public void requestBluetoothAndNotificationPermissions() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !BluetoothDeviceHelper.hasBluetoothPermission(this)) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33 && !BluetoothDeviceHelper.hasNotificationPermission(this)) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            permissionsLauncher.launch(needed.toArray(new String[0]));
        } else {
            Toast.makeText(this, "All runtime permissions are already granted.", Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressLint("BatteryLife")
    public void requestBatteryOptimizationExemption() {
        if (BluetoothDeviceHelper.isIgnoringBatteryOptimizations(this)) {
            Toast.makeText(this, "Battery optimization is already unrestricted.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                Toast.makeText(this, "Open system Settings -> Battery to set MemoEq to Unrestricted.", Toast.LENGTH_LONG).show();
            }
        }
    }

    public void launchExportJson() {
        exportJsonLauncher.launch("memoeq-profiles.json");
    }

    public void launchImportJson() {
        importJsonLauncher.launch(new String[]{"application/json", "text/plain", "*/*"});
    }

    private void requestMissingRuntimePermissionsOnFirstLaunch() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !BluetoothDeviceHelper.hasBluetoothPermission(this)) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33 && !BluetoothDeviceHelper.hasNotificationPermission(this)) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            permissionsLauncher.launch(needed.toArray(new String[0]));
        }
    }

    @Override
    public void onRuntimeStateChanged() {
        runOnUiThread(this::refreshChrome);
    }

    @Override
    public void onUnknownDeviceConnected(BtAudioDevice device) {
        runOnUiThread(() -> maybePromptPendingUnknownDevice(device));
    }

    private void refreshChrome() {
        BtAudioDevice active = runtime.getActiveDevice();
        if (active != null) {
            headerStatusBadge.setText(active.name + " (" + active.transport + ")");
        } else {
            headerStatusBadge.setText("No BT Audio Connected");
        }

        if (!BluetoothDeviceHelper.hasBluetoothPermission(this)) {
            permissionBanner.setVisibility(View.VISIBLE);
            permissionBannerText.setText("Bluetooth Connect permission required to detect devices & auto-apply EQ.");
            permissionBannerAction.setText("Grant");
            permissionBannerAction.setOnClickListener(v -> requestBluetoothAndNotificationPermissions());
        } else if (!BluetoothDeviceHelper.hasNotificationPermission(this)) {
            permissionBanner.setVisibility(View.VISIBLE);
            permissionBannerText.setText("Notification permission needed for Auto-EQ service & new-device prompts.");
            permissionBannerAction.setText("Allow");
            permissionBannerAction.setOnClickListener(v -> requestBluetoothAndNotificationPermissions());
        } else if (!BluetoothDeviceHelper.isIgnoringBatteryOptimizations(this)) {
            permissionBanner.setVisibility(View.VISIBLE);
            permissionBannerText.setText("Disable battery optimization so background Auto-EQ isn't killed.");
            permissionBannerAction.setText("Allow");
            permissionBannerAction.setOnClickListener(v -> requestBatteryOptimizationExemption());
        } else {
            permissionBanner.setVisibility(View.GONE);
        }
    }

    private void maybePromptPendingUnknownDevice(BtAudioDevice device) {
        if (device == null || isFinishing() || isDestroyed()) return;
        if (device.mac.equals(lastShownUnknownMac)) return;
        if (activeUnknownDialog != null && activeUnknownDialog.isShowing()) return;
        lastShownUnknownMac = device.mac;

        activeUnknownDialog = new AlertDialog.Builder(this)
                .setTitle("New Bluetooth Audio Device")
                .setMessage("Device \"" + device.name + "\" (" + device.mac
                        + ") connected without an EQ profile.\n\nCreate a Flat EQ profile for it?")
                .setPositiveButton("Create Flat Profile", (d, w) -> {
                    DeviceProfile created = runtime.createDefaultProfileForDevice(device.mac, device.name);
                    if (created != null) {
                        openEditorForDevice(created.getId());
                        Toast.makeText(this, "Created Flat profile for " + created.getDisplayName(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Not Now", (d, w) -> runtime.dismissPendingUnknownDevice(device.mac))
                .setOnDismissListener(d -> activeUnknownDialog = null)
                .show();
    }

    private void writeProfilesToUri(Uri uri) {
        try {
            String json = runtime.getProfileStore().exportAllJson();
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IllegalStateException("Cannot open output stream");
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }
            int count = runtime.getProfileStore().getAllProfiles().size();
            runtime.getLogStore().log("PROFILE", "Exported " + count + " profiles to JSON");
            Toast.makeText(this, "Exported " + count + " profile(s).", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            runtime.getLogStore().logError("PROFILE", "Export failed", e);
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void importProfilesFromUri(Uri uri) {
        try {
            String json;
            try (InputStream is = getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                if (is == null) throw new IllegalStateException("Cannot open input stream");
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                json = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
            List<DeviceProfile> preview = ProfileSerializer.parseImportJson(json);
            if (preview.isEmpty()) {
                Toast.makeText(this, "No valid device profiles found in JSON file.", Toast.LENGTH_LONG).show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Import Profiles")
                    .setMessage("Found " + preview.size() + " valid profile(s) in JSON.\n\n"
                            + "Merge with existing profiles, or replace all saved profiles?")
                    .setPositiveButton("Merge", (d, w) -> performImport(json, false))
                    .setNeutralButton("Replace All", (d, w) -> performImport(json, true))
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Exception e) {
            runtime.getLogStore().logError("PROFILE", "Import failed", e);
            Toast.makeText(this, "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void performImport(String json, boolean replaceExisting) {
        try {
            ProfileStore.ImportResult res = runtime.importProfilesJson(json, replaceExisting);
            Toast.makeText(this,
                    "Imported " + res.totalCount + " profile(s) ("
                            + res.addedCount + " added, " + res.updatedCount + " updated).",
                    Toast.LENGTH_LONG).show();
            refreshCurrentEditor();
        } catch (Exception e) {
            Toast.makeText(this, "Import error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}