package com.example.bteq.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.example.bteq.R;
import com.example.bteq.bluetooth.BluetoothDeviceHelper;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.profile.EqPreset;
import com.example.bteq.service.BteqRuntime;
import com.google.android.material.button.MaterialButton;

import java.util.List;
import java.util.Locale;

/**
 * Step 2 — Bluetooth Audio Devices & Per-Device Profiles management tab.
 */
public class DevicesFragment extends Fragment implements BteqRuntime.Listener {

    private BteqRuntime runtime;
    private LinearLayout devicesListContainer;
    private TextView devicesSummaryText;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_devices, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        runtime = ((MainActivity) requireActivity()).getRuntime();

        devicesListContainer = view.findViewById(R.id.devicesListContainer);
        devicesSummaryText = view.findViewById(R.id.devicesSummaryText);

        view.findViewById(R.id.btnRefreshDevices).setOnClickListener(v -> {
            runtime.syncConnectedBluetoothDevice("ManualRefresh");
            refreshDevices();
        });
        view.findViewById(R.id.btnExportJson).setOnClickListener(v ->
                ((MainActivity) requireActivity()).launchExportJson());
        view.findViewById(R.id.btnImportJson).setOnClickListener(v ->
                ((MainActivity) requireActivity()).launchImportJson());
    }

    @Override
    public void onResume() {
        super.onResume();
        runtime.addListener(this);
        refreshDevices();
    }

    @Override
    public void onPause() {
        runtime.removeListener(this);
        super.onPause();
    }

    public void refreshDevices() {
        if (!isAdded() || getContext() == null) return;
        devicesListContainer.removeAllViews();

        List<BtAudioDevice> devices = runtime.listAllKnownAudioDevices();
        int savedCount = runtime.getProfileStore().getAllProfiles().size();
        boolean hasPerm = BluetoothDeviceHelper.hasBluetoothPermission(requireContext());

        devicesSummaryText.setText(String.format(Locale.US,
                "Bluetooth Audio Devices: %d found (%d saved profile%s)%s",
                devices.size(), savedCount, savedCount == 1 ? "" : "s",
                hasPerm ? "" : " — Grant Bluetooth Connect for full paired list"));

        if (devices.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(hasPerm
                    ? "No paired or connected Bluetooth audio devices detected. Pair headphones/speakers in Android Bluetooth settings."
                    : "Bluetooth Connect permission is not granted yet. Tap Grant at the top banner.");
            empty.setPadding(0, 24, 0, 24);
            devicesListContainer.addView(empty);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (BtAudioDevice dev : devices) {
            View card = inflater.inflate(R.layout.item_device, devicesListContainer, false);
            bindDeviceCard(card, dev);
            devicesListContainer.addView(card);
        }
    }

    private void bindDeviceCard(View card, BtAudioDevice dev) {
        TextView nameText = card.findViewById(R.id.itemDeviceName);
        TextView macText = card.findViewById(R.id.itemDeviceMac);
        TextView summaryText = card.findViewById(R.id.itemProfileSummary);
        SwitchCompat enableSwitch = card.findViewById(R.id.itemProfileSwitch);
        MaterialButton btnPrimary = card.findViewById(R.id.itemBtnPrimary);
        MaterialButton btnRename = card.findViewById(R.id.itemBtnRename);
        MaterialButton btnDelete = card.findViewById(R.id.itemBtnDelete);

        DeviceProfile profile = runtime.getProfileStore().getProfile(dev.mac);

        String displayTitle = (profile != null && profile.getDisplayName() != null)
                ? profile.getDisplayName() : dev.name;
        if (dev.connected) {
            displayTitle = displayTitle + "  [CONNECTED]";
        }
        nameText.setText(displayTitle);
        macText.setText(dev.mac + " • " + dev.transport);

        if (profile != null) {
            EqPreset preset = EqPreset.detectMatchingPreset(profile);
            summaryText.setText(String.format(Locale.US,
                    "%d Bands • %s • Preamp %+.1f dB • %s",
                    profile.getBandMode().getBandCount(),
                    preset.getDisplayName(),
                    profile.getPreampDb(),
                    profile.isEnabled() ? "Enabled" : "Disabled"));

            enableSwitch.setVisibility(View.VISIBLE);
            enableSwitch.setOnCheckedChangeListener(null);
            enableSwitch.setChecked(profile.isEnabled());
            enableSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
                profile.setEnabled(isChecked);
                runtime.saveAndApplyProfile(profile);
                refreshDevices();
            });

            btnPrimary.setText("Edit EQ");
            btnPrimary.setOnClickListener(v ->
                    ((MainActivity) requireActivity()).openEditorForDevice(profile.getId()));

            btnRename.setVisibility(View.VISIBLE);
            btnRename.setOnClickListener(v -> showRenameDialog(profile));

            btnDelete.setVisibility(View.VISIBLE);
            btnDelete.setOnClickListener(v -> showDeleteDialog(profile));
        } else {
            summaryText.setText("No saved profile yet");
            enableSwitch.setVisibility(View.GONE);
            btnPrimary.setText("Create Flat Profile");
            btnPrimary.setOnClickListener(v -> {
                DeviceProfile created = runtime.createDefaultProfileForDevice(dev.mac, dev.name);
                if (created != null) {
                    Toast.makeText(requireContext(), "Created profile for " + created.getDisplayName(), Toast.LENGTH_SHORT).show();
                    ((MainActivity) requireActivity()).openEditorForDevice(created.getId());
                }
            });
            btnRename.setVisibility(View.GONE);
            btnDelete.setVisibility(View.GONE);
        }
    }

    private void showRenameDialog(DeviceProfile profile) {
        final EditText input = new EditText(requireContext());
        input.setText(profile.getDisplayName());
        input.setSelection(input.getText().length());
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(requireContext())
                .setTitle("Rename Device Profile")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String next = input.getText().toString().trim();
                    if (!next.isEmpty()) {
                        profile.setDisplayName(next);
                        runtime.saveAndApplyProfile(profile);
                        refreshDevices();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showDeleteDialog(DeviceProfile profile) {
        new AlertDialog.Builder(requireContext())
                .setTitle("Delete EQ Profile?")
                .setMessage("Remove saved EQ profile for \"" + profile.getDisplayName() + "\" (" + profile.getId() + ")?")
                .setPositiveButton("Delete", (d, w) -> {
                    runtime.deleteProfile(profile.getId());
                    refreshDevices();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void onRuntimeStateChanged() {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(this::refreshDevices);
    }

    @Override
    public void onUnknownDeviceConnected(BtAudioDevice device) {
        onRuntimeStateChanged();
    }
}