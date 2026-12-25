package com.example.bteq.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.media.audiofx.AudioEffect;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.example.bteq.R;
import com.example.bteq.bluetooth.BluetoothDeviceHelper;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.diag.EventLogStore;
import com.example.bteq.engine.EqBackend;
import com.example.bteq.engine.EqSessionManager;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.service.BteqRuntime;
import com.example.bteq.service.EqForegroundService;

import java.util.List;
import java.util.Locale;

/**
 * Step 4 — Diagnostics tab showing active backend, external audio session IDs & packages,
 * global session 0 test result, connected BT device & profile, permissions, and recent event log.
 */
public class DiagnosticsFragment extends Fragment implements BteqRuntime.Listener, EventLogStore.Listener {

    private BteqRuntime runtime;

    private SwitchCompat diagServiceEnableSwitch;
    private TextView diagPermissionsText;
    private TextView diagDeviceAndSession0Text;
    private SwitchCompat diagSessionZeroSwitch;
    private TextView diagSessionsText;
    private TextView diagEventLogText;

    private boolean updatingUi = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_diagnostics, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        runtime = ((MainActivity) requireActivity()).getRuntime();

        diagServiceEnableSwitch = view.findViewById(R.id.diagServiceEnableSwitch);
        diagPermissionsText = view.findViewById(R.id.diagPermissionsText);
        diagDeviceAndSession0Text = view.findViewById(R.id.diagDeviceAndSession0Text);
        diagSessionZeroSwitch = view.findViewById(R.id.diagSessionZeroSwitch);
        diagSessionsText = view.findViewById(R.id.diagSessionsText);
        diagEventLogText = view.findViewById(R.id.diagEventLogText);

        diagServiceEnableSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            runtime.getAppPreferences().setServiceEnabled(checked);
            if (checked) {
                EqForegroundService.startIfPermitted(requireContext());
            } else {
                requireContext().stopService(EqForegroundService.createStartIntent(requireContext()));
            }
            refreshAll();
        });

        view.findViewById(R.id.btnRequestPermissions).setOnClickListener(v ->
                ((MainActivity) requireActivity()).requestBluetoothAndNotificationPermissions());

        view.findViewById(R.id.btnBatteryExemption).setOnClickListener(v ->
                ((MainActivity) requireActivity()).requestBatteryOptimizationExemption());

        diagSessionZeroSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            runtime.setUseGlobalSessionZero(checked);
            refreshAll();
        });

        view.findViewById(R.id.btnProbeSession0).setOnClickListener(v -> {
            EqSessionManager.SessionZeroStatus status = runtime.getSessionManager().probeSessionZero();
            Toast.makeText(requireContext(),
                    "Session 0 DynamicsProcessing: " + (status.dpAccepted ? "Accepted" : "Rejected"),
                    Toast.LENGTH_LONG).show();
            refreshAll();
        });

        view.findViewById(R.id.btnReattachEffects).setOnClickListener(v -> {
            runtime.syncConnectedBluetoothDevice("ManualReattach");
            runtime.getSessionManager().reattachAllActiveEffects();
            refreshAll();
        });

        view.findViewById(R.id.btnCopyLog).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("MemEQ DEV Diagnostics Log",
                        runtime.getLogStore().formatAll()));
                Toast.makeText(requireContext(), "Event log copied.", Toast.LENGTH_SHORT).show();
            }
        });

        view.findViewById(R.id.btnClearLog).setOnClickListener(v -> {
            runtime.getLogStore().clear();
            refreshLogOnly();
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        runtime.addListener(this);
        runtime.getLogStore().addListener(this);
        refreshAll();
    }

    @Override
    public void onPause() {
        runtime.removeListener(this);
        runtime.getLogStore().removeListener(this);
        super.onPause();
    }

    private void refreshAll() {
        if (!isAdded() || getContext() == null) return;

        updatingUi = true;
        diagServiceEnableSwitch.setChecked(runtime.getAppPreferences().isServiceEnabled());
        diagSessionZeroSwitch.setChecked(runtime.getSessionManager().isUseGlobalSessionZero());
        updatingUi = false;

        boolean btGranted = BluetoothDeviceHelper.hasBluetoothPermission(requireContext());
        boolean notifGranted = BluetoothDeviceHelper.hasNotificationPermission(requireContext());
        boolean battUnrestricted = BluetoothDeviceHelper.isIgnoringBatteryOptimizations(requireContext());

        diagPermissionsText.setText(String.format(Locale.US,
                "Foreground Service (connectedDevice): %s\n"
                        + "BLUETOOTH_CONNECT: %s\n"
                        + "POST_NOTIFICATIONS: %s\n"
                        + "Battery Optimization Unrestricted: %s",
                runtime.isServiceRunning() ? "Running" : "Stopped",
                btGranted ? "GRANTED" : "MISSING",
                notifGranted ? "GRANTED" : "MISSING",
                battUnrestricted ? "YES" : "NO (recommended)"));

        BtAudioDevice active = runtime.getActiveDevice();
        DeviceProfile profile = runtime.getSessionManager().getActiveProfile();
        EqSessionManager.SessionZeroStatus s0 = runtime.getSessionManager().getSessionZeroStatus();

        StringBuilder devSb = new StringBuilder();
        if (active != null) {
            devSb.append("Connected Device: ").append(active.name)
                    .append(" (").append(active.mac).append(", ").append(active.transport).append(")\n");
        } else {
            devSb.append("Connected Device: None\n");
        }
        if (profile != null) {
            devSb.append("Active Profile: ").append(profile.getDisplayName())
                    .append(" [").append(profile.getBandMode().getBandCount()).append(" bands, ")
                    .append(profile.isEnabled() ? "Enabled" : "Disabled")
                    .append(runtime.getSessionManager().isAbCompareFlatA() ? ", A/B=Flat(A)" : "")
                    .append("]\n");
        } else {
            devSb.append("Active Profile: None (effects released)\n");
        }
        devSb.append("\nGlobal Session 0 Probe:\n");
        devSb.append("  DynamicsProcessing(0): ").append(s0.dpDetails).append("\n");
        devSb.append("  Session 0 Active Now:  ").append(s0.attachedNow
                ? ("DynamicsProcessing [Ctrl=" + s0.hasControl + ", HW Enabled=" + s0.hwEnabled + "]")
                : "No");
        if (s0.activeError != null) {
            devSb.append(" (Error: ").append(s0.activeError).append(")");
        }
        diagDeviceAndSession0Text.setText(devSb.toString());

        EqSessionManager sm = runtime.getSessionManager();
        List<EqSessionManager.SessionSnapshot> snapshots = sm.getTrackedSessionSnapshots();
        EqBackend primary = sm.getPrimaryActiveBackend();

        StringBuilder sessSb = new StringBuilder();
        sessSb.append("External Audio Sessions (").append(snapshots.size()).append("):\n");
        if (snapshots.isEmpty()) {
            sessSb.append("  (None received yet — players send ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION when playback starts)\n");
        } else {
            for (EqSessionManager.SessionSnapshot s : snapshots) {
                sessSb.append("  • Session ").append(s.sessionId)
                        .append(" | pkg=").append(s.packageName)
                        .append(" | type=").append(contentTypeName(s.contentType)).append("\n");
                if (s.attached) {
                    sessSb.append("    Backend=DynamicsProcessing")
                            .append(" | Bands=").append(s.bandCount)
                            .append(" | Ctrl=").append(s.hasControl)
                            .append(" | HW Enabled=").append(s.hwEnabled)
                            .append("\n");
                } else {
                    sessSb.append("    Not attached");
                    if (s.error != null) sessSb.append(" (Error: ").append(s.error).append(")");
                    sessSb.append("\n");
                }
            }
        }
        if (primary != null) {
            sessSb.append("\nPrimary Active Backend Readback:\n").append(primary.getStatusInfo());
        }
        diagSessionsText.setText(sessSb.toString());

        refreshLogOnly();
    }

    private void refreshLogOnly() {
        if (!isAdded()) return;
        diagEventLogText.setText(runtime.getLogStore().formatAll());
    }

    private static String contentTypeName(int ct) {
        switch (ct) {
            case AudioEffect.CONTENT_TYPE_MUSIC: return "MUSIC";
            case AudioEffect.CONTENT_TYPE_MOVIE: return "MOVIE";
            case AudioEffect.CONTENT_TYPE_GAME: return "GAME";
            case AudioEffect.CONTENT_TYPE_VOICE: return "VOICE";
            default: return String.valueOf(ct);
        }
    }

    @Override
    public void onRuntimeStateChanged() {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(this::refreshAll);
    }

    @Override
    public void onUnknownDeviceConnected(BtAudioDevice device) {
        onRuntimeStateChanged();
    }

    @Override
    public void onLogUpdated() {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(this::refreshLogOnly);
    }
}