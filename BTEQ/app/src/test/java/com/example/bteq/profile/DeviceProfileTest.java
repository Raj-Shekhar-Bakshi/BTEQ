package com.example.bteq.profile;

import org.junit.Test;
import static org.junit.Assert.*;

public class DeviceProfileTest {

    @Test
    public void testCreateDefault() {
        DeviceProfile p = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "Test Device");
        assertEquals("AA:BB:CC:DD:EE:FF", p.getId());
        assertEquals("Test Device", p.getDisplayName());
        assertEquals(BandMode.SIX, p.getBandMode());
        assertEquals(6, p.getGainsDb().length);
        assertEquals(0f, p.getPreampDb(), 0.001f);
        assertTrue(p.isEnabled());
    }

    @Test
    public void testGainClamping() {
        assertEquals(12f, DeviceProfile.clamp(15f), 0.001f);
        assertEquals(-12f, DeviceProfile.clamp(-20f), 0.001f);
        assertEquals(5f, DeviceProfile.clamp(5f), 0.001f);
        assertEquals(-12f, DeviceProfile.clamp(-12f), 0.001f);
        assertEquals(12f, DeviceProfile.clamp(12f), 0.001f);
        assertEquals(0f, DeviceProfile.clamp(0f), 0.001f);
    }

    @Test
    public void testSetGainClampsValues() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 20f);  // should clamp to 12
        assertEquals(12f, p.getGainsDb()[0], 0.001f);

        p.setGain(0, -20f); // should clamp to -12
        assertEquals(-12f, p.getGainsDb()[0], 0.001f);
    }

    @Test
    public void testSetPreampClamping() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setPreampDb(15f);
        assertEquals(12f, p.getPreampDb(), 0.001f);
        p.setPreampDb(-15f);
        assertEquals(-12f, p.getPreampDb(), 0.001f);
    }

    @Test
    public void testSwitchBandModeResetsGains() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 10f);
        p.setBandMode(BandMode.TEN);
        assertEquals(BandMode.TEN, p.getBandMode());
        assertEquals(10, p.getGainsDb().length);
        // Should be reset to flat
        for (float g : p.getGainsDb()) {
            assertEquals(0f, g, 0.001f);
        }
    }

    @Test
    public void testSameBandModeNoReset() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 10f);
        p.setBandMode(BandMode.SIX); // same mode — no-op
        assertEquals(10f, p.getGainsDb()[0], 0.001f);
    }

    @Test
    public void testApplyPreset() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.applyPreset(EqPreset.BASS_BOOST);
        float[] gains = p.getGainsDb();
        assertEquals(10f, gains[0], 0.001f); // 60 Hz boosted
        assertEquals(0f, gains[5], 0.001f);  // 10kHz flat
    }

    @Test
    public void testApplyCustomPresetDoesNothing() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 5f);
        p.applyPreset(EqPreset.CUSTOM);
        assertEquals(5f, p.getGainsDb()[0], 0.001f); // unchanged
    }

    @Test
    public void testSetAllGainsWrongLengthIgnored() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 5f);
        p.setAllGains(new float[]{1, 2, 3}); // wrong length
        assertEquals(5f, p.getGainsDb()[0], 0.001f);
    }

    @Test
    public void testSetAllGainsCorrectLength() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setAllGains(new float[]{1, 2, 3, 4, 5, 6});
        assertEquals(1f, p.getGainsDb()[0], 0.001f);
        assertEquals(6f, p.getGainsDb()[5], 0.001f);
    }

    @Test
    public void testSetAllGainsNullIgnored() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 5f);
        p.setAllGains(null);
        assertEquals(5f, p.getGainsDb()[0], 0.001f);
    }

    @Test
    public void testSetGainOutOfBoundsIgnored() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(-1, 5f); // should be ignored
        p.setGain(100, 5f); // should be ignored
        // No crash = pass
    }

    @Test
    public void testGetGainsReturnsClone() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        p.setGain(0, 5f);
        float[] g1 = p.getGainsDb();
        float[] g2 = p.getGainsDb();
        assertNotSame(g1, g2);
        g1[0] = 99f;
        assertEquals(5f, p.getGainsDb()[0], 0.001f);
    }

    @Test
    public void testEnabledToggle() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        assertTrue(p.isEnabled());
        p.setEnabled(false);
        assertFalse(p.isEnabled());
        p.setEnabled(true);
        assertTrue(p.isEnabled());
    }

    @Test
    public void testUpdatedAtChanges() throws InterruptedException {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.SIX);
        long t1 = p.getUpdatedAt();
        Thread.sleep(15);
        p.setGain(0, 5f);
        assertTrue(p.getUpdatedAt() >= t1);
    }
}
