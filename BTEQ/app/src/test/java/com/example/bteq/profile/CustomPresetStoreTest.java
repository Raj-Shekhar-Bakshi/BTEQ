package com.example.bteq.profile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CustomPresetStoreTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void createAndNormalize_clampsOutOfRangeValuesAndSizesArray() {
        CustomPreset preset = CustomPreset.create(
                "  Extreme V  ",
                BandMode.SIX,
                new float[]{20f, -15f, 3.5f},
                18f
        );

        assertEquals("Extreme V", preset.getName());
        assertEquals(BandMode.SIX, preset.getBandMode());
        assertEquals(12f, preset.getPreampDb(), 0.001f);
        assertArrayEquals(new float[]{12f, -12f, 3.5f, 0f, 0f, 0f}, preset.getGainsDb(), 0.001f);
    }

    @Test
    public void fromProfile_applyTo_and_matches_roundTrip() {
        DeviceProfile source = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "Headphones A");
        source.setBandMode(BandMode.SIX);
        source.setPreampDb(-2.0f);
        source.setAllGains(new float[]{4.5f, 2.0f, -1.0f, 0.5f, 3.0f, 5.0f});

        CustomPreset saved = CustomPreset.fromProfile("Warm Studio", source);
        assertTrue(saved.matches(source));

        DeviceProfile target = DeviceProfile.createDefault("11:22:33:44:55:66", "Headphones B");
        target.setBandMode(BandMode.TEN);
        saved.applyTo(target);

        assertEquals(BandMode.SIX, target.getBandMode());
        assertEquals(-2.0f, target.getPreampDb(), 0.001f);
        assertArrayEquals(new float[]{4.5f, 2.0f, -1.0f, 0.5f, 3.0f, 5.0f}, target.getGainsDb(), 0.001f);
        assertTrue(saved.matches(target));

        target.setGain(0, 4.3f);
        assertFalse(saved.matches(target));
    }

    @Test
    public void saveMultipleCustomPresets_persistsAndReloadsFromDisk() throws Exception {
        File file = tempFolder.newFile("custom_presets.json");
        CustomPresetStore store = new CustomPresetStore(file);

        store.savePreset(CustomPreset.create("Late Night", BandMode.SIX,
                new float[]{2f, 1f, 0f, -1f, -2f, -3f}, -1.5f));
        store.savePreset(CustomPreset.create("Punchy Bass", BandMode.TEN,
                new float[]{6f, 5f, 3f, 1f, 0f, 0f, 1f, 2f, 2f, 1f}, -3.0f));
        store.savePreset(CustomPreset.create("Acoustic", BandMode.TEN,
                new float[]{-1f, 0f, 1f, 2f, 3f, 2f, 2f, 3f, 2f, 1f}, 0.5f));

        CustomPresetStore reloaded = new CustomPresetStore(file);
        List<CustomPreset> all = reloaded.getAllPresets();
        assertEquals(3, all.size());
        // Sorted case-insensitively by name
        assertEquals("Acoustic", all.get(0).getName());
        assertEquals("Late Night", all.get(1).getName());
        assertEquals("Punchy Bass", all.get(2).getName());
        assertEquals(BandMode.SIX, all.get(1).getBandMode());
        assertEquals(-3.0f, all.get(2).getPreampDb(), 0.001f);
    }

    @Test
    public void saveFromProfile_duplicateNameOverwritesInPlace() throws Exception {
        File file = tempFolder.newFile("custom_presets.json");
        CustomPresetStore store = new CustomPresetStore(file);

        DeviceProfile p1 = DeviceProfile.createDefault("AA:11:22:33:44:55", "Buds");
        p1.setBandMode(BandMode.SIX);
        p1.setGain(0, 4.0f);
        CustomPreset first = store.saveFromProfile("Rock", p1);

        DeviceProfile p2 = DeviceProfile.createDefault("AA:11:22:33:44:55", "Buds");
        p2.setBandMode(BandMode.TEN);
        p2.setPreampDb(-2.5f);
        p2.setGain(9, 6.0f);
        CustomPreset overwritten = store.saveFromProfile("rock", p2);

        assertEquals(1, store.getAllPresets().size());
        assertEquals(first.getId(), overwritten.getId());
        assertEquals(BandMode.TEN, overwritten.getBandMode());
        assertEquals(-2.5f, overwritten.getPreampDb(), 0.001f);
        assertEquals(6.0f, overwritten.getGainsDb()[9], 0.001f);
    }

    @Test
    public void findMatchingPreset_renameAndDeletePersist() throws Exception {
        File file = tempFolder.newFile("custom_presets.json");
        CustomPresetStore store = new CustomPresetStore(file);

        CustomPreset pA = store.savePreset(CustomPreset.create("Preset A", BandMode.SIX,
                new float[]{1f, 2f, 3f, 2f, 1f, 0f}, 0f));
        CustomPreset pB = store.savePreset(CustomPreset.create("Preset B", BandMode.SIX,
                new float[]{-2f, -1f, 0f, 1f, 2f, 3f}, -1f));

        DeviceProfile probe = DeviceProfile.createDefault("BB:BB:BB:BB:BB:BB", "Headset");
        probe.setBandMode(BandMode.SIX);
        pB.applyTo(probe);

        CustomPreset match = store.findMatchingPreset(probe);
        assertNotNull(match);
        assertEquals(pB.getId(), match.getId());

        probe.setGain(0, -1.8f);
        assertNull(store.findMatchingPreset(probe));

        assertTrue(store.renamePreset(pA.getId(), "Renamed A"));
        assertTrue(store.deletePreset(pB.getId()));

        CustomPresetStore reloaded = new CustomPresetStore(file);
        assertEquals(1, reloaded.getAllPresets().size());
        assertEquals("Renamed A", reloaded.getAllPresets().get(0).getName());
        assertNull(reloaded.getPreset(pB.getId()));
    }

    @Test
    public void createZebDukeAppFlat_hasExactBandsUpTo1kAndFlatAbove() throws Exception {
        CustomPreset preset = CustomPreset.createZebDukeAppFlat();
        assertEquals("Zeb duke app flat", preset.getName());
        assertEquals(BandMode.TEN, preset.getBandMode());
        assertEquals(0.0f, preset.getPreampDb(), 0.001f);
        assertArrayEquals(
                new float[]{-4.0f, -4.0f, 1.0f, -1.0f, -10.0f, -12.0f, 0.0f, 0.0f, 0.0f, 0.0f},
                preset.getGainsDb(),
                0.001f
        );

        File file = tempFolder.newFile("seeded.json");
        CustomPresetStore store = new CustomPresetStore(file);
        store.savePreset(preset);

        DeviceProfile device = DeviceProfile.createDefault("CC:DD:EE:FF:00:11", "ZEB-DUKE PRO");
        preset.applyTo(device);
        assertEquals(BandMode.TEN, device.getBandMode());
        assertTrue(preset.matches(device));

        // Verify it remains editable once saved as a custom preset
        device.setGain(5, -6.0f);
        store.saveFromProfile("Zeb duke app flat", device);
        CustomPreset edited = new CustomPresetStore(file).findByName("Zeb duke app flat");
        assertNotNull(edited);
        assertEquals(-6.0f, edited.getGainsDb()[5], 0.001f);
    }
}
