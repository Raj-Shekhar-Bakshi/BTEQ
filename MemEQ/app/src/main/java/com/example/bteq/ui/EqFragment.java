package com.example.bteq.ui;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.bteq.R;
import com.example.bteq.bluetooth.BluetoothDeviceHelper;
import com.example.bteq.bluetooth.BtAudioDevice;
import com.example.bteq.profile.BandMode;
import com.example.bteq.profile.CustomPreset;
import com.example.bteq.profile.DeviceProfile;
import com.example.bteq.profile.EqPreset;
import com.example.bteq.service.BteqRuntime;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Main Equalizer page inspired by the Hertz Equalizer aesthetic:
 * - Hero title with ON/OFF pill switch
 * - Live Frequency Response cubic spline curve
 * - Vertical faders (6 or 10 bands) + compact Preamp + A/B + Reset
 * - 2-column preset card grid (+ Save preset, Saved manager)
 * - Bottom Output device selector card with overflow actions menu
 */
public class EqFragment extends Fragment implements BteqRuntime.Listener {

    private BteqRuntime runtime;
    private DeviceProfile editingProfile;

    private View eqEmptyCard;
    private View eqEditorContainer;
    private TextView eqEmptyTitle;
    private TextView eqEmptySubtitle;
    private MaterialButton btnQuickCreateProfile;

    private EqPowerSwitchView eqProfileEnableSwitch;
    private FrequencyResponseView frequencyResponseView;
    private Spinner bandModeSpinner;
    private MaterialButton btnAbCompare;
    private MaterialButton btnResetFlat;
    private LinearLayout slidersContainer;
    private SeekBar preampSeekBar;
    private TextView preampValueText;

    private TextView btnManageCustomPresets;
    private TextView btnSaveCustomPreset;
    private LinearLayout presetsGridContainer;

    private TextView eqDeviceMeta;
    private Spinner deviceSpinner;
    private ImageButton btnDeviceMenu;

    private final List<BtAudioDevice> knownDevices = new ArrayList<>();
    private final List<String> deviceLabels = new ArrayList<>();
    private ArrayAdapter<String> deviceAdapter;
    private String selectedSpinnerMac = null;

    private final List<CustomPreset> savedCustomPresets = new ArrayList<>();
    private final List<VerticalFaderView> activeFaders = new ArrayList<>();
    private final List<LiquidGlassDrawable> glassDrawables = new ArrayList<>();
    private String activeCustomPresetName = null;
    private float currentThemeFraction = 1f;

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

        eqProfileEnableSwitch = view.findViewById(R.id.eqProfileEnableSwitch);
        frequencyResponseView = view.findViewById(R.id.frequencyResponseView);
        bandModeSpinner = view.findViewById(R.id.bandModeSpinner);
        btnAbCompare = view.findViewById(R.id.btnAbCompare);
        btnResetFlat = view.findViewById(R.id.btnResetFlat);
        slidersContainer = view.findViewById(R.id.slidersContainer);
        preampSeekBar = view.findViewById(R.id.preampSeekBar);
        preampValueText = view.findViewById(R.id.preampValueText);

        btnManageCustomPresets = view.findViewById(R.id.btnManageCustomPresets);
        btnSaveCustomPreset = view.findViewById(R.id.btnSaveCustomPreset);
        presetsGridContainer = view.findViewById(R.id.presetsGridContainer);

        eqDeviceMeta = view.findViewById(R.id.eqDeviceMeta);
        deviceSpinner = view.findViewById(R.id.deviceSpinner);
        btnDeviceMenu = view.findViewById(R.id.btnDeviceMenu);

        currentThemeFraction = 1f;
        attachLiquidGlassToCards(view);

        setupControls();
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

    private void setupControls() {
        deviceAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, deviceLabels);
        deviceAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        deviceSpinner.setAdapter(deviceAdapter);
        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (updatingUI || pos < 0 || pos >= knownDevices.size()) return;
                BtAudioDevice chosen = knownDevices.get(pos);
                selectedSpinnerMac = chosen.mac;
                if (runtime.getProfileStore().hasProfile(chosen.mac)) {
                    ((MainActivity) requireActivity()).setSelectedDeviceMac(chosen.mac);
                }
                loadAndBindState();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        btnDeviceMenu.setOnClickListener(this::showDeviceOptionsMenu);

        ArrayAdapter<String> bmAdapter = new ArrayAdapter<>(requireContext(),
                R.layout.item_band_spinner,
                new String[]{"6 BANDS / ±12 dB", "10 BANDS / ±12 dB"});
        bmAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        bandModeSpinner.setAdapter(bmAdapter);
        bandModeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (updatingUI || editingProfile == null) return;
                BandMode next = pos == 0 ? BandMode.SIX : BandMode.TEN;
                if (next != editingProfile.getBandMode()) {
                    editingProfile.setBandMode(next);
                    exitAbBypassIfNeeded();
                    persistAndRefreshAll();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        eqProfileEnableSwitch.setOnCheckedChangeListener(isChecked -> {
            if (updatingUI || editingProfile == null) return;
            editingProfile.setEnabled(isChecked);
            runtime.saveAndApplyProfile(editingProfile);
            refreshFrequencyCurve();
        });

        btnAbCompare.setOnClickListener(v -> {
            boolean nextFlatA = !runtime.getSessionManager().isAbCompareFlatA();
            runtime.getSessionManager().setAbCompareFlatA(nextFlatA);
            updateAbButtonVisual();
            refreshFrequencyCurve();
        });

        btnResetFlat.setOnClickListener(v -> {
            if (editingProfile == null) return;
            activeCustomPresetName = null;
            editingProfile.applyPreset(EqPreset.FLAT);
            exitAbBypassIfNeeded();
            persistAndRefreshAll();
        });

        btnSaveCustomPreset.setOnClickListener(v -> showSaveCustomPresetDialog());
        btnManageCustomPresets.setOnClickListener(v -> showManageCustomPresetsDialog());

        preampSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || editingProfile == null) return;
                float db = (progress - 120) / 10f;
                preampValueText.setText(String.format(Locale.US, "%+.1f dB", db));
                editingProfile.setPreampDb(db);
                exitAbBypassIfNeeded();
                runtime.saveAndApplyProfile(editingProfile);
                refreshPresetGridIfMatchChanged();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
    }

    private void showDeviceOptionsMenu(View anchor) {
        if (getContext() == null) return;
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        Menu menu = popup.getMenu();
        menu.add(0, 1, 0, "Refresh devices");
        if (editingProfile != null) {
            menu.add(0, 2, 1, "Rename profile");
            menu.add(0, 3, 2, "Delete profile");
        }
        menu.add(0, 4, 3, "Export profiles (JSON)");
        menu.add(0, 5, 4, "Import profiles (JSON)");
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    runtime.syncConnectedBluetoothDevice("ManualRefresh");
                    refreshDeviceSelectionAndState();
                    return true;
                case 2:
                    if (editingProfile != null) showRenameDeviceDialog(editingProfile);
                    return true;
                case 3:
                    if (editingProfile != null) showDeleteDeviceDialog(editingProfile);
                    return true;
                case 4:
                    ((MainActivity) requireActivity()).launchExportJson();
                    return true;
                case 5:
                    ((MainActivity) requireActivity()).launchImportJson();
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    public void refreshDeviceSelectionAndState() {
        if (!isAdded()) return;
        loadAndBindState();
    }

    private void refreshDeviceDropdown(MainActivity act) {
        knownDevices.clear();
        knownDevices.addAll(runtime.listAllKnownAudioDevices());

        List<String> updatedLabels = new ArrayList<>();
        for (BtAudioDevice dev : knownDevices) {
            DeviceProfile p = runtime.getProfileStore().getProfile(dev.mac);
            String label = (p != null && p.getDisplayName() != null) ? p.getDisplayName() : dev.name;
            if (p == null) {
                label += " (No Profile)";
            }
            updatedLabels.add(label);
        }

        if (updatedLabels.isEmpty()) {
            updatedLabels.add("No Bluetooth devices found");
        }

        if (!updatedLabels.equals(deviceLabels)) {
            deviceLabels.clear();
            deviceLabels.addAll(updatedLabels);
            updatingUI = true;
            deviceAdapter.notifyDataSetChanged();
            updatingUI = false;
        }

        deviceSpinner.setEnabled(!knownDevices.isEmpty());

        if (knownDevices.isEmpty()) {
            selectedSpinnerMac = null;
            return;
        }

        int targetIdx = -1;
        String candidateMac = selectedSpinnerMac;
        if (candidateMac == null || findDeviceIndex(candidateMac) < 0) {
            candidateMac = act.getSelectedDeviceMac();
        }
        if (candidateMac != null) {
            targetIdx = findDeviceIndex(candidateMac);
        }
        if (targetIdx < 0) {
            BtAudioDevice active = runtime.getActiveDevice();
            if (active != null) {
                targetIdx = findDeviceIndex(active.mac);
            }
        }
        if (targetIdx < 0) {
            targetIdx = 0;
        }

        selectedSpinnerMac = knownDevices.get(targetIdx).mac;
        if (deviceSpinner.getSelectedItemPosition() != targetIdx) {
            updatingUI = true;
            deviceSpinner.setSelection(targetIdx);
            updatingUI = false;
        }
    }

    private int findDeviceIndex(String mac) {
        String norm = DeviceProfile.normalizeMac(mac);
        for (int i = 0; i < knownDevices.size(); i++) {
            if (norm.equals(DeviceProfile.normalizeMac(knownDevices.get(i).mac))) {
                return i;
            }
        }
        return -1;
    }

    private BtAudioDevice findKnownDevice(String mac) {
        int idx = findDeviceIndex(mac);
        return idx >= 0 ? knownDevices.get(idx) : null;
    }

    private void loadAndBindState() {
        MainActivity act = (MainActivity) getActivity();
        if (act == null || !isAdded()) return;

        refreshDeviceDropdown(act);
        BtAudioDevice active = runtime.getActiveDevice();
        BtAudioDevice selectedDevice = selectedSpinnerMac != null ? findKnownDevice(selectedSpinnerMac) : null;
        DeviceProfile stored = selectedSpinnerMac != null ? runtime.getProfileStore().getProfile(selectedSpinnerMac) : null;

        if (stored == null) {
            editingProfile = null;
            eqEditorContainer.setVisibility(View.GONE);
            eqEmptyCard.setVisibility(View.VISIBLE);
            updatingUI = true;
            eqProfileEnableSwitch.setChecked(false, false);
            eqProfileEnableSwitch.setEnabled(false);
            updatingUI = false;

            if (selectedDevice != null) {
                eqDeviceMeta.setText(selectedDevice.connected
                        ? "OUTPUT • CONNECTED (" + selectedDevice.transport.toUpperCase(Locale.US) + ")"
                        : "OUTPUT • NO PROFILE");
                eqEmptyTitle.setText((selectedDevice.connected ? "Connected: " : "Selected: ") + selectedDevice.name);
                eqEmptySubtitle.setText("MAC: " + selectedDevice.mac
                        + "\nNo EQ profile saved for this Bluetooth device yet.");
                btnQuickCreateProfile.setVisibility(View.VISIBLE);
                btnQuickCreateProfile.setOnClickListener(v -> {
                    DeviceProfile created = runtime.createDefaultProfileForDevice(selectedDevice.mac, selectedDevice.name);
                    if (created != null) {
                        selectedSpinnerMac = created.getId();
                        act.setSelectedDeviceMac(created.getId());
                        loadAndBindState();
                    }
                });
            } else {
                eqDeviceMeta.setText("OUTPUT • NONE");
                boolean hasPerm = BluetoothDeviceHelper.hasBluetoothPermission(requireContext());
                eqEmptyTitle.setText("No Bluetooth Device Profile Yet");
                eqEmptySubtitle.setText(hasPerm
                        ? "Pair Bluetooth headphones in Android settings, then tap ⋮ → Refresh devices."
                        : "Grant Bluetooth Connect permission at the top banner to list paired devices.");
                btnQuickCreateProfile.setVisibility(View.GONE);
            }
            return;
        }

        editingProfile = stored;
        act.setSelectedDeviceMac(stored.getId());
        eqEmptyCard.setVisibility(View.GONE);
        eqEditorContainer.setVisibility(View.VISIBLE);

        boolean isLive = active != null && active.mac.equals(editingProfile.getId());
        eqDeviceMeta.setText(isLive
                ? "OUTPUT • CONNECTED (" + active.transport.toUpperCase(Locale.US) + ")"
                : "OUTPUT • OFFLINE PROFILE");

        updatingUI = true;
        eqProfileEnableSwitch.setEnabled(true);
        eqProfileEnableSwitch.setChecked(editingProfile.isEnabled(), false);
        float preamp = editingProfile.getPreampDb();
        preampSeekBar.setProgress(Math.max(0, Math.min(240, Math.round((preamp + 12f) * 10f))));
        preampValueText.setText(String.format(Locale.US, "%+.1f dB", preamp));
        updatingUI = false;

        updateBandModeSubtitle();
        updateAbButtonVisual();
        rebuildVerticalFaders();
        refreshFrequencyCurve();
        rebuildPresetGrid();
    }

    private void persistAndRefreshAll() {
        runtime.saveAndApplyProfile(editingProfile);
        updatingUI = true;
        float preamp = editingProfile.getPreampDb();
        preampSeekBar.setProgress(Math.max(0, Math.min(240, Math.round((preamp + 12f) * 10f))));
        preampValueText.setText(String.format(Locale.US, "%+.1f dB", preamp));
        updatingUI = false;
        updateBandModeSubtitle();

        BandMode mode = editingProfile.getBandMode();
        float[] gains = editingProfile.getGainsDb();
        if (activeFaders.size() == mode.getBandCount()) {
            // Smoothly glide existing faders and curve when switching presets / resetting
            for (int i = 0; i < activeFaders.size(); i++) {
                activeFaders.get(i).animateToGainDb(gains[i], 260L);
            }
            animateFrequencyCurve();
        } else {
            rebuildVerticalFaders();
            refreshFrequencyCurve();
        }
        rebuildPresetGrid();
    }

    private void animateFrequencyCurve() {
        if (editingProfile == null || frequencyResponseView == null) return;
        BandMode mode = editingProfile.getBandMode();
        int count = mode.getBandCount();
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            labels[i] = shortBandLabel(mode, i);
        }
        boolean active = editingProfile.isEnabled() && !runtime.getSessionManager().isAbCompareFlatA();
        frequencyResponseView.animateToCurveData(editingProfile.getGainsDb(), labels, active, 260L);
    }

    private void updateBandModeSubtitle() {
        if (editingProfile == null || bandModeSpinner == null) return;
        int targetPos = editingProfile.getBandMode() == BandMode.SIX ? 0 : 1;
        if (bandModeSpinner.getSelectedItemPosition() != targetPos) {
            updatingUI = true;
            bandModeSpinner.setSelection(targetPos);
            updatingUI = false;
        }
    }

    private void updateAbButtonVisual() {
        if (getContext() == null) return;
        boolean isFlatA = runtime.getSessionManager().isAbCompareFlatA();
        if (isFlatA) {
            btnAbCompare.setText("A/B: Flat");
            btnAbCompare.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.eq_card_active)));
            btnAbCompare.setTextColor(ContextCompat.getColor(requireContext(), R.color.eq_accent));
        } else {
            btnAbCompare.setText("A/B");
            btnAbCompare.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.eq_pill_bg)));
            btnAbCompare.setTextColor(ContextCompat.getColor(requireContext(), R.color.eq_text_primary));
        }
    }

    private void exitAbBypassIfNeeded() {
        if (runtime.getSessionManager().isAbCompareFlatA()) {
            runtime.getSessionManager().setAbCompareFlatA(false);
            updateAbButtonVisual();
        }
    }

    private String shortBandLabel(BandMode mode, int index) {
        String raw = mode.bandLabel(index).replace(" ", "");
        if (index == 0) {
            return raw.replace("Hz", " Hz").replace("kHz", "k");
        }
        return raw.replace("Hz", "").replace("kHz", "k");
    }

    private void refreshFrequencyCurve() {
        if (editingProfile == null || frequencyResponseView == null) return;
        BandMode mode = editingProfile.getBandMode();
        int count = mode.getBandCount();
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            labels[i] = shortBandLabel(mode, i);
        }
        boolean active = editingProfile.isEnabled() && !runtime.getSessionManager().isAbCompareFlatA();
        frequencyResponseView.setCurveData(editingProfile.getGainsDb(), labels, active);
    }

    private void rebuildVerticalFaders() {
        if (editingProfile == null || getContext() == null) return;
        slidersContainer.removeAllViews();
        activeFaders.clear();

        BandMode mode = editingProfile.getBandMode();
        int count = mode.getBandCount();
        boolean compact = count > 6;
        float[] gains = editingProfile.getGainsDb();

        for (int i = 0; i < count; i++) {
            final int bandIndex = i;
            VerticalFaderView fader = new VerticalFaderView(requireContext());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            fader.setLayoutParams(params);
            fader.configure(shortBandLabel(mode, i), gains[i], compact, db -> {
                if (editingProfile == null) return;
                editingProfile.setGain(bandIndex, db);
                exitAbBypassIfNeeded();
                runtime.saveAndApplyProfile(editingProfile);
                refreshFrequencyCurve();
                refreshPresetGridIfMatchChanged();
            });
            activeFaders.add(fader);
            slidersContainer.addView(fader);
        }
    }

    private String lastMatchedPresetKey = null;

    private String currentMatchedPresetKey() {
        if (editingProfile == null) return "none";
        EqPreset builtIn = EqPreset.detectMatchingPreset(editingProfile);
        if (builtIn != EqPreset.CUSTOM) return "b:" + builtIn.name();
        for (CustomPreset custom : savedCustomPresets) {
            if (custom.matches(editingProfile)) return "c:" + custom.getId();
        }
        return "custom";
    }

    private void refreshPresetGridIfMatchChanged() {
        String key = currentMatchedPresetKey();
        if (!key.equals(lastMatchedPresetKey)) {
            lastMatchedPresetKey = key;
            rebuildPresetGrid();
        }
    }

    private void rebuildPresetGrid() {
        if (getContext() == null || presetsGridContainer == null) return;

        savedCustomPresets.clear();
        savedCustomPresets.addAll(runtime.getCustomPresetStore().getAllPresets());
        btnManageCustomPresets.setText("Saved (" + savedCustomPresets.size() + ")");
        lastMatchedPresetKey = currentMatchedPresetKey();

        presetsGridContainer.removeAllViews();

        EqPreset matchedBuiltIn = editingProfile != null
                ? EqPreset.detectMatchingPreset(editingProfile) : EqPreset.CUSTOM;

        List<PresetGridItem> items = new ArrayList<>();
        for (EqPreset p : EqPreset.values()) {
            if (p == EqPreset.CUSTOM) continue;
            boolean isActive = matchedBuiltIn == p;
            items.add(new PresetGridItem(p.getDisplayName(), isActive, () -> {
                if (editingProfile == null) return;
                activeCustomPresetName = null;
                if (p.getPreferredBandMode() != null) {
                    editingProfile.setBandMode(p.getPreferredBandMode());
                }
                editingProfile.applyPreset(p);
                exitAbBypassIfNeeded();
                persistAndRefreshAll();
            }));
        }

        for (CustomPreset custom : savedCustomPresets) {
            boolean isActive = editingProfile != null
                    && matchedBuiltIn == EqPreset.CUSTOM
                    && custom.matches(editingProfile);
            items.add(new PresetGridItem("★ " + custom.getName(), isActive, () -> {
                if (editingProfile == null) return;
                activeCustomPresetName = custom.getName();
                custom.applyTo(editingProfile);
                exitAbBypassIfNeeded();
                persistAndRefreshAll();
            }));
        }

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        int accent = ThemePalette.lerp(ThemePalette.L_ACCENT, ThemePalette.D_ACCENT, currentThemeFraction);
        int primaryText = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, currentThemeFraction);
        int secondaryText = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, currentThemeFraction);

        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(8);
            row.setLayoutParams(rowLp);

            for (int col = 0; col < 2; col++) {
                int idx = i + col;
                if (idx >= items.size()) {
                    View spacer = new View(requireContext());
                    LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, 1, 1f);
                    spLp.setMarginStart(dp(4));
                    spacer.setLayoutParams(spLp);
                    row.addView(spacer);
                    continue;
                }
                PresetGridItem item = items.get(idx);
                MaterialCardView card = (MaterialCardView) inflater.inflate(
                        R.layout.item_preset_card, row, false);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
                if (col == 0) {
                    lp.setMarginEnd(dp(4));
                } else {
                    lp.setMarginStart(dp(4));
                }
                card.setLayoutParams(lp);

                TextView title = card.findViewById(R.id.presetCardTitle);
                ImageView icon = card.findViewById(R.id.presetCardIcon);
                ImageView check = card.findViewById(R.id.presetCardCheck);

                LiquidGlassDrawable glass = new LiquidGlassDrawable(dp(16f), item.active);
                glass.setThemeFraction(currentThemeFraction);
                card.setCardBackgroundColor(android.graphics.Color.TRANSPARENT);
                card.setStrokeWidth(0);
                card.setBackground(glass);

                title.setText(item.title);
                if (item.active) {
                    title.setTextColor(accent);
                    icon.setColorFilter(accent);
                    check.setVisibility(View.VISIBLE);
                } else {
                    title.setTextColor(primaryText);
                    icon.setColorFilter(secondaryText);
                    check.setVisibility(View.GONE);
                }

                card.setOnClickListener(v -> item.onClick.run());
                row.addView(card);
            }
            presetsGridContainer.addView(row);
        }
    }

    private static class PresetGridItem {
        final String title;
        final boolean active;
        final Runnable onClick;

        PresetGridItem(String title, boolean active, Runnable onClick) {
            this.title = title;
            this.active = active;
            this.onClick = onClick;
        }
    }

    private android.graphics.drawable.GradientDrawable createPopupSurfaceDrawable(float t) {
        int bg = ThemePalette.lerp(0xF6FFFFFF, 0xEE07112B, t);
        int stroke = ThemePalette.lerp(0xFFE0ECFA, 0x80FFFFFF, t);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(bg);
        d.setStroke(dp(1.2f), stroke);
        d.setCornerRadius(dp(20f));
        return d;
    }

    private AlertDialog showThemedDialog(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(createPopupSurfaceDrawable(currentThemeFraction));
        }
        int primary = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, currentThemeFraction);
        int secondary = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, currentThemeFraction);
        int accent = ThemePalette.lerp(ThemePalette.L_ACCENT, ThemePalette.D_ACCENT, currentThemeFraction);

        TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
        if (title != null) title.setTextColor(primary);
        TextView msg = dialog.findViewById(android.R.id.message);
        if (msg != null) msg.setTextColor(secondary);

        android.widget.ListView listView = dialog.getListView();
        if (listView != null && listView.getAdapter() instanceof android.widget.ArrayAdapter) {
            listView.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override public void onChildViewAdded(View parent, View child) {
                    if (child instanceof TextView) {
                        ((TextView) child).setTextColor(primary);
                    }
                }
                @Override public void onChildViewRemoved(View parent, View child) {}
            });
        }

        for (int btnId : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            android.widget.Button btn = dialog.getButton(btnId);
            if (btn != null) btn.setTextColor(accent);
        }
        return dialog;
    }

    private void showRenameDeviceDialog(DeviceProfile profile) {
        if (getContext() == null) return;
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setText(profile.getDisplayName());
        input.setSelection(input.getText().length());

        FrameLayout wrapper = new FrameLayout(requireContext());
        int pad = dp(18);
        wrapper.setPadding(pad, dp(8), pad, 0);
        wrapper.addView(input);

        int primary = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, currentThemeFraction);
        int secondary = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, currentThemeFraction);
        input.setTextColor(primary);
        input.setHintTextColor(secondary);

        showThemedDialog(new AlertDialog.Builder(requireContext())
                .setTitle("Rename Device Profile")
                .setView(wrapper)
                .setPositiveButton("Save", (d, w) -> {
                    String next = input.getText().toString().trim();
                    if (!next.isEmpty()) {
                        profile.setDisplayName(next);
                        runtime.saveAndApplyProfile(profile);
                        loadAndBindState();
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    private void showDeleteDeviceDialog(DeviceProfile profile) {
        if (getContext() == null) return;
        showThemedDialog(new AlertDialog.Builder(requireContext())
                .setTitle("Delete EQ Profile?")
                .setMessage("Remove saved EQ profile for \"" + profile.getDisplayName() + "\" (" + profile.getId() + ")?")
                .setPositiveButton("Delete", (d, w) -> {
                    runtime.deleteProfile(profile.getId());
                    selectedSpinnerMac = null;
                    loadAndBindState();
                })
                .setNegativeButton("Cancel", null));
    }

    private void showSaveCustomPresetDialog() {
        if (editingProfile == null || getContext() == null) return;

        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_save_preset, null, false);
        TextView eyebrow = dialogView.findViewById(R.id.savePresetEyebrowText);
        ImageView eyebrowIcon = dialogView.findViewById(R.id.savePresetEyebrowIcon);
        TextView titleView = dialogView.findViewById(R.id.savePresetTitle);
        TextView subtitleView = dialogView.findViewById(R.id.savePresetSubtitle);
        TextView summaryBadge = dialogView.findViewById(R.id.savePresetSummaryBadge);
        EditText input = dialogView.findViewById(R.id.savePresetNameInput);
        MaterialButton btnCancel = dialogView.findViewById(R.id.btnCancelSavePreset);
        MaterialButton btnSave = dialogView.findViewById(R.id.btnConfirmSavePreset);

        // Apply active theme fraction colors so the prompt is crisp in both Light and Dark modes
        int dialogBg = ThemePalette.lerp(0xF6FFFFFF, 0xEE07112B, currentThemeFraction);
        int dialogStroke = ThemePalette.lerp(0xFFE0ECFA, 0x80FFFFFF, currentThemeFraction);
        int primary = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, currentThemeFraction);
        int secondary = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, currentThemeFraction);
        int accent = ThemePalette.lerp(ThemePalette.L_ACCENT, ThemePalette.D_ACCENT, currentThemeFraction);
        int accentOn = ThemePalette.lerp(ThemePalette.L_ACCENT_ON, ThemePalette.D_ACCENT_ON, currentThemeFraction);
        int pillBg = ThemePalette.lerp(0x160B1A33, 0x26FFFFFF, currentThemeFraction);

        android.graphics.drawable.GradientDrawable bgDrawable = new android.graphics.drawable.GradientDrawable();
        bgDrawable.setColor(dialogBg);
        bgDrawable.setStroke(dp(1.2f), dialogStroke);
        bgDrawable.setCornerRadius(dp(24f));
        dialogView.setBackground(bgDrawable);

        android.graphics.drawable.GradientDrawable inputBg = new android.graphics.drawable.GradientDrawable();
        inputBg.setColor(pillBg);
        inputBg.setStroke(dp(1f), dialogStroke);
        inputBg.setCornerRadius(dp(14f));
        input.setBackground(inputBg);

        eyebrow.setTextColor(accent);
        eyebrowIcon.setColorFilter(accent);
        titleView.setTextColor(primary);
        subtitleView.setTextColor(secondary);
        summaryBadge.setTextColor(accent);
        summaryBadge.setBackgroundTintList(ColorStateList.valueOf(pillBg));
        input.setTextColor(primary);
        input.setHintTextColor(secondary);
        btnCancel.setBackgroundTintList(ColorStateList.valueOf(pillBg));
        btnCancel.setTextColor(primary);
        btnSave.setBackgroundTintList(ColorStateList.valueOf(accent));
        btnSave.setTextColor(accentOn);

        summaryBadge.setText(String.format(Locale.US,
                "%d BANDS  •  %+.1f dB PREAMP",
                editingProfile.getBandMode().getBandCount(),
                editingProfile.getPreampDb()));

        CustomPreset currentlyMatching = runtime.getCustomPresetStore().findMatchingPreset(editingProfile);
        if (currentlyMatching != null) {
            input.setText(currentlyMatching.getName());
            input.setSelection(input.getText().length());
        } else if (activeCustomPresetName != null) {
            input.setText(activeCustomPresetName);
            input.setSelection(input.getText().length());
        }

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(dialogView)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnSave.setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(requireContext(), "Please enter a preset name", Toast.LENGTH_SHORT).show();
                return;
            }
            if (EqPreset.isBuiltInName(name)) {
                Toast.makeText(requireContext(), "\"" + name + "\" is a fixed built-in preset name", Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            CustomPreset duplicate = runtime.getCustomPresetStore().findByName(name);
            if (duplicate != null) {
                showThemedDialog(new AlertDialog.Builder(requireContext())
                        .setTitle("Replace Existing Preset?")
                        .setMessage("A saved custom EQ named \"" + duplicate.getName() + "\" already exists. Replace it?")
                        .setPositiveButton("Replace", (d2, w2) -> commitSaveCustomPreset(name))
                        .setNegativeButton("Cancel", null));
            } else {
                commitSaveCustomPreset(name);
            }
        });

        dialog.show();
    }

    private void commitSaveCustomPreset(String name) {
        if (editingProfile == null || getContext() == null) return;
        CustomPreset saved = runtime.saveCustomPresetFromProfile(name, editingProfile);
        activeCustomPresetName = saved.getName();
        rebuildPresetGrid();
        Toast.makeText(requireContext(), "Saved custom EQ \"" + saved.getName() + "\"", Toast.LENGTH_SHORT).show();
    }

    private void showManageCustomPresetsDialog() {
        if (getContext() == null) return;
        List<CustomPreset> list = runtime.getCustomPresetStore().getAllPresets();
        if (list.isEmpty()) {
            showThemedDialog(new AlertDialog.Builder(requireContext())
                    .setTitle("Saved Custom EQ Presets")
                    .setMessage("No custom EQ presets saved yet.\n\nAdjust the sliders or preamp, then tap \"+ Save preset\" to create reusable presets.")
                    .setPositiveButton("OK", null));
            return;
        }

        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) {
            CustomPreset p = list.get(i);
            items[i] = String.format(Locale.US, "%s  (%d bands, Preamp %+.1f dB)",
                    p.getName(), p.getBandMode().getBandCount(), p.getPreampDb());
        }

        showThemedDialog(new AlertDialog.Builder(requireContext())
                .setTitle("Saved Custom EQ Presets (" + list.size() + ")")
                .setItems(items, (dialog, which) -> showCustomPresetActionsDialog(list.get(which)))
                .setNegativeButton("Close", null));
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

        showThemedDialog(new AlertDialog.Builder(requireContext())
                .setTitle(preset.getName())
                .setItems(actions, (d, which) -> {
                    if (which == 0 && editingProfile != null) {
                        activeCustomPresetName = preset.getName();
                        preset.applyTo(editingProfile);
                        exitAbBypassIfNeeded();
                        persistAndRefreshAll();
                        Toast.makeText(requireContext(), "Applied \"" + preset.getName() + "\"", Toast.LENGTH_SHORT).show();
                    } else if (which == 1 && editingProfile != null) {
                        activeCustomPresetName = preset.getName();
                        runtime.updateCustomPresetFromProfile(preset.getId(), editingProfile);
                        rebuildPresetGrid();
                        Toast.makeText(requireContext(), "Updated \"" + preset.getName() + "\"", Toast.LENGTH_SHORT).show();
                    } else if (which == 2) {
                        showRenameCustomPresetDialog(preset);
                    } else if (which == 3) {
                        showThemedDialog(new AlertDialog.Builder(requireContext())
                                .setTitle("Delete Custom Preset?")
                                .setMessage("Delete \"" + preset.getName() + "\"?")
                                .setPositiveButton("Delete", (d2, w2) -> {
                                    if (preset.getName().equalsIgnoreCase(activeCustomPresetName)) {
                                        activeCustomPresetName = null;
                                    }
                                    runtime.deleteCustomPreset(preset.getId());
                                    rebuildPresetGrid();
                                    Toast.makeText(requireContext(), "Deleted \"" + preset.getName() + "\"", Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton("Cancel", null));
                    }
                })
                .setNegativeButton("Back", null));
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

        int primary = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, currentThemeFraction);
        input.setTextColor(primary);

        showThemedDialog(new AlertDialog.Builder(requireContext())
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
                    rebuildPresetGrid();
                })
                .setNegativeButton("Cancel", null));
    }

    private void attachLiquidGlassToCards(View view) {
        glassDrawables.clear();
        attachLiquidGlassRecursive(view);
    }

    private void attachLiquidGlassRecursive(View view) {
        if (view == presetsGridContainer) return;
        if (view instanceof MaterialCardView) {
            MaterialCardView cv = (MaterialCardView) view;
            float radius = cv.getRadius() > 0f ? cv.getRadius() : dp(20f);
            LiquidGlassDrawable glass = new LiquidGlassDrawable(radius, false);
            glass.setThemeFraction(currentThemeFraction);
            cv.setCardBackgroundColor(android.graphics.Color.TRANSPARENT);
            cv.setStrokeWidth(0);
            cv.setBackground(glass);
            glassDrawables.add(glass);
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                attachLiquidGlassRecursive(vg.getChildAt(i));
            }
        }
    }

    public void applyThemeFraction(float t) {
        currentThemeFraction = t;
        View root = getView();
        if (root == null || !isAdded()) return;

        for (LiquidGlassDrawable glass : glassDrawables) {
            glass.setThemeFraction(t);
        }

        int bg = ThemePalette.lerp(ThemePalette.L_BG, ThemePalette.D_BG, t);
        int card = ThemePalette.lerp(ThemePalette.L_CARD, ThemePalette.D_CARD, t);
        int stroke = ThemePalette.lerp(ThemePalette.L_CARD_STROKE, ThemePalette.D_CARD_STROKE, t);
        int cardActive = ThemePalette.lerp(ThemePalette.L_CARD_ACTIVE, ThemePalette.D_CARD_ACTIVE, t);
        int pillBg = ThemePalette.lerp(ThemePalette.L_PILL_BG, ThemePalette.D_PILL_BG, t);
        int accent = ThemePalette.lerp(ThemePalette.L_ACCENT, ThemePalette.D_ACCENT, t);
        int accentOn = ThemePalette.lerp(ThemePalette.L_ACCENT_ON, ThemePalette.D_ACCENT_ON, t);
        int primary = ThemePalette.lerp(ThemePalette.L_TEXT_PRIMARY, ThemePalette.D_TEXT_PRIMARY, t);
        int secondary = ThemePalette.lerp(ThemePalette.L_TEXT_SECONDARY, ThemePalette.D_TEXT_SECONDARY, t);
        int trackBg = ThemePalette.lerp(ThemePalette.L_TRACK_BG, ThemePalette.D_TRACK_BG, t);

        root.setBackgroundColor(android.graphics.Color.TRANSPARENT);

        if (frequencyResponseView != null) {
            frequencyResponseView.applyThemeFraction(t);
        }
        for (VerticalFaderView fader : activeFaders) {
            fader.applyThemeFraction(t);
        }

        // Smoothly recolor cards & text inside the fragment tree
        recolorCardsAndText(root, card, stroke, primary, secondary);

        if (eqProfileEnableSwitch != null) {
            eqProfileEnableSwitch.applyThemeFraction(t);
        }
        if (btnSaveCustomPreset != null) {
            btnSaveCustomPreset.setTextColor(accent);
        }
        if (btnManageCustomPresets != null) {
            btnManageCustomPresets.setTextColor(secondary);
        }
        if (preampValueText != null) {
            preampValueText.setTextColor(accent);
        }
        if (preampSeekBar != null) {
            preampSeekBar.setProgressTintList(ColorStateList.valueOf(accent));
            preampSeekBar.setThumbTintList(ColorStateList.valueOf(accent));
            preampSeekBar.setProgressBackgroundTintList(ColorStateList.valueOf(trackBg));
        }
        if (btnResetFlat != null) {
            btnResetFlat.setBackgroundTintList(ColorStateList.valueOf(pillBg));
            btnResetFlat.setTextColor(primary);
            btnResetFlat.setIconTint(ColorStateList.valueOf(primary));
        }
        if (btnAbCompare != null) {
            boolean isFlatA = runtime.getSessionManager().isAbCompareFlatA();
            btnAbCompare.setBackgroundTintList(ColorStateList.valueOf(isFlatA ? cardActive : pillBg));
            btnAbCompare.setTextColor(isFlatA ? accent : primary);
        }
        if (bandModeSpinner != null) {
            bandModeSpinner.setBackgroundTintList(ColorStateList.valueOf(pillBg));
            bandModeSpinner.setPopupBackgroundDrawable(createPopupSurfaceDrawable(t));
            View sel = bandModeSpinner.getSelectedView();
            if (sel instanceof TextView) {
                ((TextView) sel).setTextColor(primary);
            }
        }
        if (deviceSpinner != null) {
            deviceSpinner.setBackgroundTintList(ColorStateList.valueOf(secondary));
            deviceSpinner.setPopupBackgroundDrawable(createPopupSurfaceDrawable(t));
            View sel = deviceSpinner.getSelectedView();
            if (sel instanceof TextView) {
                ((TextView) sel).setTextColor(primary);
            }
        }
        if (presetsGridContainer != null) {
            for (int r = 0; r < presetsGridContainer.getChildCount(); r++) {
                View row = presetsGridContainer.getChildAt(r);
                if (row instanceof ViewGroup) {
                    ViewGroup rg = (ViewGroup) row;
                    for (int c = 0; c < rg.getChildCount(); c++) {
                        View child = rg.getChildAt(c);
                        if (child instanceof MaterialCardView) {
                            MaterialCardView pCard = (MaterialCardView) child;
                            ImageView check = pCard.findViewById(R.id.presetCardCheck);
                            ImageView icon = pCard.findViewById(R.id.presetCardIcon);
                            TextView title = pCard.findViewById(R.id.presetCardTitle);
                            boolean isActive = check != null && check.getVisibility() == View.VISIBLE;
                            if (pCard.getBackground() instanceof LiquidGlassDrawable) {
                                LiquidGlassDrawable g = (LiquidGlassDrawable) pCard.getBackground();
                                g.setActive(isActive);
                                g.setThemeFraction(t);
                            }
                            if (title != null) title.setTextColor(isActive ? accent : primary);
                            if (icon != null) icon.setColorFilter(isActive ? accent : secondary);
                            if (check != null) check.setColorFilter(accent);
                        }
                    }
                }
            }
        }
    }

    private void recolorCardsAndText(View view, int card, int stroke, int primary, int secondary) {
        if (view == presetsGridContainer || view instanceof FrequencyResponseView || view instanceof VerticalFaderView) {
            return;
        }
        if (view instanceof TextView && !(view instanceof MaterialButton)) {
            TextView tv = (TextView) view;
            if (tv.getId() != R.id.preampValueText
                    && tv.getId() != R.id.btnSaveCustomPreset && tv.getId() != R.id.btnManageCustomPresets) {
                if (tv.getTextSize() >= spPx(14f)) {
                    tv.setTextColor(primary);
                } else {
                    tv.setTextColor(secondary);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                recolorCardsAndText(vg.getChildAt(i), card, stroke, primary, secondary);
            }
        }
    }

    private float spPx(float sp) {
        return sp * getResources().getDisplayMetrics().scaledDensity;
    }

    private int dp(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    private int dp(float dp) {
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
                DeviceProfile latest = runtime.getProfileStore().getProfile(currentId);
                if (latest == null) {
                    loadAndBindState();
                    return;
                }
                refreshDeviceDropdown((MainActivity) requireActivity());
                BtAudioDevice active = runtime.getActiveDevice();
                boolean isLive = active != null && active.mac.equals(currentId);
                eqDeviceMeta.setText(isLive
                        ? "OUTPUT • CONNECTED (" + active.transport.toUpperCase(Locale.US) + ")"
                        : "OUTPUT • OFFLINE PROFILE");
                refreshFrequencyCurve();
                rebuildPresetGrid();
            }
        });
    }

    @Override
    public void onUnknownDeviceConnected(BtAudioDevice device) {
        onRuntimeStateChanged();
    }
}
