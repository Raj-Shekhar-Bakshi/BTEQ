package com.example.bteq.profile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.*;

public class ProfileStoreTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testSaveLoadAndReloadFromDisk() throws Exception {
        File storage = new File(tempFolder.getRoot(), "profiles.json");
        ProfileStore store = new ProfileStore(storage);

        DeviceProfile p = DeviceProfile.createDefault("aa:bb:cc:dd:ee:ff", "ZEB-DUKE PRO");
        p.setBandMode(BandMode.TEN);
        p.applyPreset(EqPreset.BASS_BOOST);
        p.setPreampDb(-2.5f);
        store.saveProfile(p);

        assertTrue(store.hasProfile("AA:BB:CC:DD:EE:FF"));
        assertTrue(store.hasProfile("aa:bb:cc:dd:ee:ff"));

        ProfileStore reloaded = new ProfileStore(storage);
        DeviceProfile loaded = reloaded.getProfile("AA:BB:CC:DD:EE:FF");
        assertNotNull(loaded);
        assertEquals("AA:BB:CC:DD:EE:FF", loaded.getId());
        assertEquals("ZEB-DUKE PRO", loaded.getDisplayName());
        assertEquals(BandMode.TEN, loaded.getBandMode());
        assertEquals(-2.5f, loaded.getPreampDb(), 0.001f);
        assertEquals(10f, loaded.getGainsDb()[0], 0.001f);
    }

    @Test
    public void testDeleteProfile() throws Exception {
        File storage = new File(tempFolder.getRoot(), "profiles.json");
        ProfileStore store = new ProfileStore(storage);
        store.saveProfile(DeviceProfile.createDefault("11:22:33:44:55:66", "Dev1"));
        assertEquals(1, store.getAllProfiles().size());

        assertTrue(store.deleteProfile("11:22:33:44:55:66"));
        assertFalse(store.hasProfile("11:22:33:44:55:66"));
        assertEquals(0, new ProfileStore(storage).getAllProfiles().size());
    }

    @Test
    public void testExportAndImportMergeVsReplace() throws Exception {
        File f1 = new File(tempFolder.getRoot(), "p1.json");
        ProfileStore store1 = new ProfileStore(f1);
        DeviceProfile a = DeviceProfile.createDefault("AA:11:22:33:44:55", "Alpha");
        a.setGain(0, 7f);
        DeviceProfile b = DeviceProfile.createDefault("BB:11:22:33:44:55", "Beta");
        store1.saveProfile(a);
        store1.saveProfile(b);

        String exported = store1.exportAllJson();

        File f2 = new File(tempFolder.getRoot(), "p2.json");
        ProfileStore store2 = new ProfileStore(f2);
        DeviceProfile existing = DeviceProfile.createDefault("CC:11:22:33:44:55", "Gamma");
        store2.saveProfile(existing);

        // Merge: should add Alpha & Beta, keep Gamma
        ProfileStore.ImportResult mergeRes = store2.importJson(exported, false);
        assertEquals(2, mergeRes.addedCount);
        assertEquals(0, mergeRes.updatedCount);
        assertEquals(3, store2.getAllProfiles().size());
        assertTrue(store2.hasProfile("CC:11:22:33:44:55"));

        // Re-import over existing with merge: should count updates
        ProfileStore.ImportResult updateRes = store2.importJson(exported, false);
        assertEquals(0, updateRes.addedCount);
        assertEquals(2, updateRes.updatedCount);

        // Replace: removes Gamma
        ProfileStore.ImportResult replaceRes = store2.importJson(exported, true);
        assertEquals(2, replaceRes.addedCount);
        List<DeviceProfile> afterReplace = store2.getAllProfiles();
        assertEquals(2, afterReplace.size());
        assertFalse(store2.hasProfile("CC:11:22:33:44:55"));
    }
}