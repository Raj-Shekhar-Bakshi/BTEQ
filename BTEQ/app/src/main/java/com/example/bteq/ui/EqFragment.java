package com.example.bteq.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.example.bteq.R;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.engine.EqBackend;
import com.example.bteq.engine.EqSessionManager;
import com.example.bteq.profile.BandMode;
import com.example.bteq.profile.CustomPreset;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.profile.EqPreset;
import com.example.bteq.service.BteqRuntime;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Equalizer tab for editing the active or selected device profile,
 * A/B comparing against Flat, switching 6/10 bands, saving/applying multiple custom EQ presets,
 * and viewing EQ engine parameters.
 */
public class EqFragment extends Fragment implements BteqRuntime.Listener {

    private BteqRuntime runtime;
    private DeviceProfile editingProfile;

    private View eqEmptyCard;
    private View eqEditorContainer;
    private TextView eqEmptyTitle;
    private TextView eqEmptySubtitle;
    private MaterialButton btnQuickCreateProfile;
    private MaterialButton btnGoToDevices;

    private TextView eqDeviceName;
    private TextView eqDeviceMeta;
    private SwitchCompat eqProfileEnableSwitch;
    private MaterialButton btnAbCompare;
    private Spinner bandModeSpinner;
    private Spinner presetSpinner;
    private MaterialButton btnSaveCustomPreset;
    private MaterialButton btnManageCustomPresets;
    private SeekBar preampSeekBar;
    private TextView preampValueText;
    private MaterialButton btnResetFlat;
    private LinearLayout slidersContainer;
    private TextView eqEngineParamsText;

    private final List<CustomPreset> savedCustomPresets = new ArrayList<>();
    private final List<String> presetLabels = new ArrayList<>();
    private ArrayAdapter<String> presetAdapter;
    private String activeCustomPresetName = null;

    private boolean updatingUI = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_eq, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        runtime = ((MainActivity) requireActivity()).getRuntime();

        eqEmptyCard = view.findViewById(R.id.eqEmptyCard);
        eqEditorContainer = view.findViewById(R.id.eqEditorContainer);
        eqEmptyTitle = view.findViewById(R.id.eqEmptyTitle);
        eqEmptySubtitle = view.findViewById(R.id.eqEmptySubtitle);
        btnQuickCreateProfile = view.findViewById(R.id.btnQuickCreateProfile);
        btnGoToDevices = view.findViewById(R.id.btnGoToDevices);

        eqDeviceName = view.findViewById(R.id.eqDeviceName);
        eqDeviceMeta = view.findViewById(R.id.eqDeviceMeta);
        eqProfileEnableSwitch = view.findViewById(R.id.eqProfileEnableSwitch);
        btnAbCompare = view.findViewById(R.id.btnAbCompare);
        bandModeSpinner = view.findViewById(R.id.bandModeSpinner);
        presetSpinner = view.findViewById(R.id.presetSpinner);
        btnSaveCustomPreset = view.findViewById(R.id.btnSaveCustomPreset);
        btnManageCustomPresets = view.findViewById(R.id.btnManageCustomPresets);
        preampSeekBar = view.findViewById(R.id.preampSeekBar);
        preampValueText = view.findViewById(R.id.preampValueText);
        btnResetFlat = view.findViewById(R.id.btnResetFlat);
        slidersContainer = view.findViewById(R.id.slidersContainer);
        eqEngineParamsText = view.findViewById(R.id.eqEngineParamsText);

        setupSpinnersAndListeners();
    }

    @Override
    public void onResume() {
        super.onResume();
        runtime.addListener(this);
        loadAndBindState();
    }

    @Override
    public void onPause() {
        runtime.removeListener(this);
        super.onPause();
    }

    private void setupSpinnersAndListeners() {
        btnGoToDevices.setOnClickListener(v -> ((MainActivity) requireActivity()).switchToDevicesTab());

        ArrayAdapter<String> bmAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item,
                new String[]{"6 Bands (60–10k)", "10 Bands (31–16k)"});
        bmAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        bandModeSpinner.setAdapter(bmAdapter);
        bandModeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (updatingUI || editingProfile == null) return;
                BandMode next = pos == 0 ? BandMode.SIX : BandMode.TEN;
                if (next != editingProfile.getBandMode()) {
                    editingProfile.setBandMode(next);
                    int presPos = presetSpinner.getSelectedItemPosition();
                    EqPreset currentPreset = (presPos >= 0 && presPos < EqPreset.values().length)
                            ? EqPreset.values()[presPos] : EqPreset.CUSTOM;
                    if (currentPreset != EqPreset.CUSTOM) {
                        editingProfile.applyPreset(currentPreset);
                    }
                    exitAbBypassIfNeeded();
                    persistAndRefreshSliders();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        presetAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, presetLabels);
        presetAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        presetSpinner.setAdapter(presetAdapter);
        refreshPresetSpinnerOptions();

        presetSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (updatingUI || editingProfile == null || pos < 0) return;
                if (isSelectionAlreadyMatchingProfile(pos)) return;

                if (pos < EqPreset.values().length) {
                    EqPreset preset = EqPreset.values()[pos];
                    if (preset != EqPreset.CUSTOM) {
                        activeCustomPresetName = null;
                        if (preset.getPreferredBandMode() != null) {
                            editingProfile.setBandMode(preset.getPreferredBandMode());
                        }
                        editingProfile.applyPreset(preset);
                        exitAbBypassIfNeeded();
                        persistAndRefreshSliders();
                    }
                    return;
                }

                int customIdx = pos - EqPreset.values().length;
                if (customIdx < savedCustomPresets.size()) {
                    CustomPreset custom = savedCustomPresets.get(customIdx);
                    activeCustomPresetName = custom.getName();
                    custom.applyTo(editingProfile);
                    exitAbBypassIfNeeded();
                    persistAndRefreshSliders();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        btnSaveCustomPreset.setOnClickListener(v -> showSaveCustomPresetDialog());
        btnManageCustomPresets.setOnClickListener(v -> showManageCustomPresetsDialog());

        eqProfileEnableSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            if (updatingUI || editingProfile == null) return;
            editingProfile.setEnabled(isChecked);
            runtime.saveAndApplyProfile(editingProfile);
            refreshEngineParamsSummary();
        });

        btnAbCompare.setOnClickListener(v -> {
            boolean nextFlatA = !runtime.getSessionManager().isAbCompareFlatA();
            runtime.getSessionManager().setAbCompareFlatA(nextFlatA);
            updateAbButtonVisual();
            refreshEngineParamsSummary();
        });

        btnResetFlat.setOnClickListener(v -> {
            if (editingProfile == null) return;
            activeCustomPresetName = null;
            editingProfile.applyPreset(EqPreset.FLAT);
            exitAbBypassIfNeeded();
            persistAndRefreshSliders();
        });

        preampSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || editingProfile == null) return;
                float db = (progress - 120) / 10f;
                preampValueText.setText(String.format(Locale.US, "%+.1f dB", db));
                editingProfile.setPreampDb(db);
                onCurveAdjustedBySlider();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
    }

    private void onCurveAdjustedBySlider() {
        exitAbBypassIfNeeded();
        runtime.saveAndApplyProfile(editingProfile);
        syncPresetSpinnerSelection();
        refreshEngineParamsSummary();
    }

    private void refreshPresetSpinnerOptions() {
        savedCustomPresets.clear();
        savedCustomPresets.addAll(runtime.getCustomPresetStore().getAllPresets());

        List<String> updatedLabels = new ArrayList<>();
        for (EqPreset builtIn : EqPreset.values()) {
            updatedLabels.add(builtIn.getDisplayName());
        }
        for (CustomPreset custom : savedCustomPresets) {
            updatedLabels.add("★ " + custom.getName() + " (" + custom.getBandMode().getBandCount() + "B)");
        }
        if (!updatedLabels.equals(presetLabels)) {
            presetLabels.clear();
            presetLabels.addAll(updatedLabels);
            if (presetAdapter != null) {
                updatingUI = true;
                presetAdapter.notifyDataSetChanged();
                updatingUI = false;
            }
        }
        if (btnManageCustomPresets != null) {
            btnManageCustomPresets.setText("Manage Saved (" + savedCustomPresets.size() + ")");
        }
    }

    private int resolveMatchingPresetPosition() {
        if (editingProfile == null) {
            return EqPreset.FLAT.ordinal();
        }
        EqPreset builtIn = EqPreset.detectMatchingPreset(editingProfile);
        if (builtIn != EqPreset.CUSTOM) {
            return builtIn.ordinal();
        }
        for (int i = 0; i < savedCustomPresets.size(); i++) {
            if (savedCustomPresets.get(i).matches(editingProfile)) {
                return EqPreset.values().length + i;
            }
        }
        return EqPreset.CUSTOM.ordinal();
    }

    private boolean isSelectionAlreadyMatchingProfile(int pos) {
        if (editingProfile == null || pos < 0) return false;
        if (pos < EqPreset.values().length) {
            EqPreset p = EqPreset.values()[pos];
            if (p == EqPreset.CUSTOM) return false;
            if (p.getPreferredBandMode() != null && editingProfile.getBandMode() != p.getPreferredBandMode()) {
                return false;
            }
            return EqPreset.detectMatchingPreset(editingProfile) == p;
        }
        int customIdx = pos - EqPreset.values().length;
        return customIdx >= 0 && customIdx < savedCustomPresets.size()
                && savedCustomPresets.get(customIdx).matches(editingProfile);
    }

    private void syncPresetSpinnerSelection() {
        int targetPos = resolveMatchingPresetPosition();
        if (presetSpinner.getSelectedItemPosition() != targetPos) {
            updatingUI = true;
            presetSpinner.setSelection(targetPos);
            updatingUI = false;
        }
    }

    private void showSaveCustomPresetDialog() {
        if (editingProfile == null || getContext() == null) return;

        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setHint("e.g. Rock, Night Mode, Vocal Chill");

        CustomPreset currentlyMatching = runtime.getCustomPresetStore().findMatchingPreset(editingProfile);
        if (currentlyMatching != null) {
            input.setText(currentlyMatching.getName());
            input.setSelection(input.getText().length());
        } else if (activeCustomPresetName != null) {
            input.setText(activeCustomPresetName);
            input.setSelection(input.getText().length());
        }

        FrameLayout wrapper = new FrameLayout(requireContext());
        int pad = dp(18);
        wrapper.setPadding(pad, dp(8), pad, 0);
        wrapper.addView(input);

        new AlertDialog.Builder(requireContext())
                .setTitle("Save Custom EQ")
                .setMessage(String.format(Locale.US,
                        "Saves current %d-band curve and %+.1f dB preamp for reuse on any device.",
                        editingProfile.getBandMode().getBandCount(),
                        editingProfile.getPreampDb()))
                .setView(wrapper)
                .setPositiveButton("Save", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(requireContext(), "Please enter a preset name", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (EqPreset.isBuiltInName(name)) {
                        Toast.makeText(requireContext(), "\"" + name + "\" is a fixed built-in preset name", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    CustomPreset duplicate = runtime.getCustomPresetStore().findByName(name);
                    if (duplicate != null) {
                        new AlertDialog.Builder(requireContext())
                                .setTitle("Replace Existing Preset?")
                                .setMessage("A saved custom EQ named \"" + duplicate.getName() + "\" already exists. Replace it?")
                                .setPositiveButton("Replace", (d2, w2) -> commitSaveCustomPreset(name))
                                .setNegativeButton("Cancel", null)
                                .show();
                    } else {
                        commitSaveCustomPreset(name);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void commitSaveCustomPreset(String name) {
        if (editingProfile == null || getContext() == null) return;
        CustomPreset saved = runtime.saveCustomPresetFromProfile(name, editingProfile);
        activeCustomPresetName = saved.getName();
        refreshPresetSpinnerOptions();
        syncPresetSpinnerSelection();
        Toast.makeText(requireContext(), "Saved custom EQ \"" + saved.getName() + "\"", Toast.LENGTH_SHORT).show();
    }

    private void showManageCustomPresetsDialog() {
        if (getContext() == null) return;
        List<CustomPreset> list = runtime.getCustomPresetStore().getAllPresets();
        if (list.isEmpty()) {
            new AlertDialog.Builder(requireContext())
                    .setTitle("Saved Custom EQ Presets")
                    .setMessage("No custom EQ presets saved yet.\n\nAdjust the preamp or frequency sliders, then tap \"Save Custom EQ\" to create reusable presets.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }

        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) {
            CustomPreset p = list.get(i);
            items[i] = String.format(Locale.US, "%s  (%d bands, Preamp %+.1f dB)",
                    p.getName(), p.getBandMode().getBandCount(), p.getPreampDb());
        }

        new AlertDialog.Builder(requireContext())
                .setTitle("Saved Custom EQ Presets (" + list.size() + ")")
                .setItems(items, (dialog, which) -> showCustomPresetActionsDialog(list.get(which)))
                .setNegativeButton("Close", null)
                .show();
    }

    private void showCustomPresetActionsDialog(CustomPreset preset) {
        if (getContext() == null) return;
        String targetName = editingProfile != null ? editingProfile.getDisplayName() : "Current Device";
        CharSequence[] actions = new CharSequence[]{
                "Apply to " + targetName,
                "Overwrite with Current Sliders",
                "Rename",
                "Delete"
        };

        new AlertDialog.Builder(requireContext())
                .setTitle(preset.getName())
                .setItems(actions, (d, which) -> {
                    if (which == 0 && editingProfile != null) {
                        activeCustomPresetName = preset.getName();
                        preset.applyTo(editingProfile);
                        exitAbBypassIfNeeded();
                        persistAndRefreshSliders();
                        Toast.makeText(requireContext(), "Applied \"" + preset.getName() + "\"", Toast.LENGTH_SHORT).show();
                    } else if (which == 1 && editingProfile != null) {
                        activeCustomPresetName = preset.getName();
                        runtime.updateCustomPresetFromProfile(preset.getId(), editingProfile);
                        refreshPresetSpinnerOptions();
                        syncPresetSpinnerSelection();
                        Toast.makeText(requireContext(), "Updated \"" + preset.getName() + "\"", Toast.LENGTH_SHORT).show();
                    } else if (which == 2) {
                        showRenameCustomPresetDialog(preset);
                    } else if (which == 3) {
                        new AlertDialog.Builder(requireContext())
                                .setTitle("Delete Custom Preset?")
                                .setMessage("Delete \"" + preset.getName() + "\"?")
                                .setPositiveButton("Delete", (d2, w2) -> {
                                    if (preset.getName().equalsIgnoreCase(activeCustomPresetName)) {
                                        activeCustomPresetName = null;
                                    }
                                    runtime.deleteCustomPreset(preset.getId());
                                    refreshPresetSpinnerOptions();
                                    syncPresetSpinnerSelection();
                                    Toast.makeText(requireContext(), "Deleted \"" + preset.getName() + "\"", Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .setNegativeButton("Back", null)
                .show();
    }

    private void showRenameCustomPresetDialog(CustomPreset preset) {
        if (getContext() == null) return;
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setText(preset.getName());
        input.setSelection(input.getText().length());

        FrameLayout wrapper = new FrameLayout(requireContext());
        int pad = dp(18);
        wrapper.setPadding(pad, dp(8), pad, 0);
        wrapper.addView(input);

        new AlertDialog.Builder(requireContext())
                .setTitle("Rename Custom EQ")
                .setView(wrapper)
                .setPositiveButton("Save", (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty()) {
                        Toast.makeText(requireContext(), "Name cannot be empty", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (EqPreset.isBuiltInName(newName)) {
                        Toast.makeText(requireContext(), "\"" + newName + "\" is a fixed built-in preset name", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    CustomPreset collision = runtime.getCustomPresetStore().findByName(newName);
                    if (collision != null && !collision.getId().equals(preset.getId())) {
                        Toast.makeText(requireContext(), "Another preset already uses that name", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    runtime.renameCustomPreset(preset.getId(), newName);
                    refreshPresetSpinnerOptions();
                    syncPresetSpinnerSelection();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void loadAndBindState() {
        MainActivity act = (MainActivity) getActivity();
        if (act == null || !isAdded()) return;

        String selectedMac = act.getSelectedDeviceMac();
        BtAudioDevice active = runtime.getActiveDevice();

        if (selectedMac == null) {
            editingProfile = null;
            eqEditorContainer.setVisibility(View.GONE);
            eqEmptyCard.setVisibility(View.VISIBLE);
            if (active != null) {
                eqEmptyTitle.setText("Connected: " + active.name);
                eqEmptySubtitle.setText("MAC: " + active.mac + "\nNo EQ profile saved for this Bluetooth device yet.");
                btnQuickCreateProfile.setVisibility(View.VISIBLE);
                btnQuickCreateProfile.setOnClickListener(v -> {
                    DeviceProfile created = runtime.createDefaultProfileForDevice(active.mac, active.name);
                    if (created != null) {
                        act.setSelectedDeviceMac(created.getId());
                        loadAndBindState();
                    }
                });
            } else {
                eqEmptyTitle.setText("No Bluetooth Device Profile Yet");
                eqEmptySubtitle.setText("Connect your Bluetooth headphones or open the Devices tab to create a profile.");
                btnQuickCreateProfile.setVisibility(View.GONE);
            }
            return;
        }

        DeviceProfile stored = runtime.getProfileStore().getProfile(selectedMac);
        if (stored == null) return;

        editingProfile = stored;
        eqEmptyCard.setVisibility(View.GONE);
        eqEditorContainer.setVisibility(View.VISIBLE);

        refreshPresetSpinnerOptions();

        updatingUI = true;
        eqDeviceName.setText(editingProfile.getDisplayName());
        boolean isLive = active != null && active.mac.equals(editingProfile.getId());
        String statusSuffix = isLive
                ? "Connected (" + active.transport + ") • Live EQ"
                : "Offline Edit (auto-applies when connected)";
        eqDeviceMeta.setText(editingProfile.getId() + " • " + statusSuffix);

        eqProfileEnableSwitch.setChecked(editingProfile.isEnabled());
        bandModeSpinner.setSelection(editingProfile.getBandMode() == BandMode.SIX ? 0 : 1);
        presetSpinner.setSelection(resolveMatchingPresetPosition());

        float preamp = editingProfile.getPreampDb();
        preampSeekBar.setProgress(Math.max(0, Math.min(240, Math.round((preamp + 12f) * 10f))));
        preampValueText.setText(String.format(Locale.US, "%+.1f dB", preamp));
        updatingUI = false;

        updateAbButtonVisual();
        rebuildSliders();
        refreshEngineParamsSummary();
    }

    private void persistAndRefreshSliders() {
        runtime.saveAndApplyProfile(editingProfile);
        updatingUI = true;
        bandModeSpinner.setSelection(editingProfile.getBandMode() == BandMode.SIX ? 0 : 1);
        presetSpinner.setSelection(resolveMatchingPresetPosition());
        float preamp = editingProfile.getPreampDb();
        preampSeekBar.setProgress(Math.max(0, Math.min(240, Math.round((preamp + 12f) * 10f))));
        preampValueText.setText(String.format(Locale.US, "%+.1f dB", preamp));
        updatingUI = false;
        rebuildSliders();
        refreshEngineParamsSummary();
    }

    private void exitAbBypassIfNeeded() {
        if (runtime.getSessionManager().isAbCompareFlatA()) {
            runtime.getSessionManager().setAbCompareFlatA(false);
            updateAbButtonVisual();
        }
    }

    private void updateAbButtonVisual() {
        boolean isFlatA = runtime.getSessionManager().isAbCompareFlatA();
        if (isFlatA) {
            btnAbCompare.setText("A/B: Flat Bypass (A)");
            btnAbCompare.setBackgroundColor(0x28FF9800);
        } else {
            btnAbCompare.setText("A/B: Profile (B)");
            btnAbCompare.setBackgroundColor(0x00000000);
        }
    }

    private void rebuildSliders() {
        if (editingProfile == null || getContext() == null) return;
        slidersContainer.removeAllViews();
        BandMode mode = editingProfile.getBandMode();
        float[] gains = editingProfile.getGainsDb();

        for (int i = 0; i < mode.getBandCount(); i++) {
            final int bandIndex = i;

            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(3), 0, dp(3));

            TextView label = new TextView(getContext());
            label.setText(mode.bandLabel(i));
            label.setMinWidth(dp(68));
            label.setTextSize(13);
            row.addView(label);

            SeekBar seekBar = new SeekBar(getContext());
            seekBar.setMax(240);
            seekBar.setProgress(Math.max(0, Math.min(240, Math.round((gains[i] + 12f) * 10f))));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            seekBar.setLayoutParams(params);
            row.addView(seekBar);

            TextView valueText = new TextView(getContext());
            valueText.setText(String.format(Locale.US, "%+.1f", gains[i]));
            valueText.setMinWidth(dp(46));
            valueText.setTextSize(13);
            valueText.setGravity(Gravity.END);
            row.addView(valueText);

            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser || editingProfile == null) return;
                    float db = (progress - 120) / 10f;
                    valueText.setText(String.format(Locale.US, "%+.1f", db));
                    editingProfile.setGain(bandIndex, db);
                    onCurveAdjustedBySlider();
                }
                @Override public void onStartTrackingTouch(SeekBar sb) {}
                @Override public void onStopTrackingTouch(SeekBar sb) {}
            });

            slidersContainer.addView(row);
        }
    }

    private void refreshEngineParamsSummary() {
        EqSessionManager sm = runtime.getSessionManager();
        EqBackend primary = sm.getPrimaryActiveBackend();
        List<EqSessionManager.SessionSnapshot> extSessions = sm.getTrackedSessionSnapshots();
        EqSessionManager.SessionZeroStatus s0 = sm.getSessionZeroStatus();
        BtAudioDevice active = runtime.getActiveDevice();

        if (active == null) {
            eqEngineParamsText.setText(String.format(Locale.US,
                    "Engine: DynamicsProcessing (Pre-EQ)\nStatus: Idle — effects stay released until a Bluetooth audio device connects.\nTracked external sessions waiting: %d",
                    extSessions.size()));
            return;
        }

        if (primary != null) {
            String abNote = sm.isAbCompareFlatA() ? "\nA/B Mode: A (Flat 0 dB bypass active)" : "";
            eqEngineParamsText.setText(primary.getEngineParametersInfo()
                    + "\nExternal app sessions attached: " + extSessions.size()
                    + " | Global session 0: " + (s0.attachedNow ? "Attached" : "Not attached")
                    + abNote);
        } else {
            eqEngineParamsText.setText(String.format(Locale.US,
                    "Engine: DynamicsProcessing (Pre-EQ)\nConnected: %s (%s)\nNo attached audio sessions yet.\n"
                            + "Start/pause-resume playback in SimpMusic (or check Session 0 status in Diagnostics).\n"
                            + "Session 0 -> %s",
                    active.name, active.mac, s0.dpDetails));
        }
    }

    private int dp(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onRuntimeStateChanged() {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(() -> {
            if (!isAdded()) return;
            String currentId = editingProfile != null ? editingProfile.getId() : null;
            String preferredId = ((MainActivity) requireActivity()).getSelectedDeviceMac();
            if (currentId == null || (preferredId != null && !preferredId.equals(currentId))) {
                loadAndBindState();
            } else {
                // Keep header meta, custom presets count, and engine readout live without resetting user slider drags
                DeviceProfile latest = runtime.getProfileStore().getProfile(currentId);
                if (latest == null) {
                    loadAndBindState();
                    return;
                }
                refreshPresetSpinnerOptions();
                syncPresetSpinnerSelection();
                BtAudioDevice active = runtime.getActiveDevice();
                boolean isLive = active != null && active.mac.equals(currentId);
                eqDeviceMeta.setText(currentId + " • "
                        + (isLive ? "Connected (" + active.transport + ") • Live EQ"
                        : "Offline Edit (auto-applies when connected)"));
                refreshEngineParamsSummary();
            }
        });
    }

    @Override
    public void onUnknownDeviceConnected(BtAudioDevice device) {
        onRuntimeStateChanged();
    }
}
