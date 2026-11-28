package com.example.bteq.profile;

import org.junit.Test;
import static org.junit.Assert.*;

public class EqPresetTest {

    @Test
    public void testFlatAllZerosSix() {
        float[] gains = EqPreset.FLAT.getGains(BandMode.SIX);
        assertNotNull(gains);
        assertEquals(6, gains.length);
        for (float g : gains) assertEquals(0f, g, 0.001f);
    }

    @Test
    public void testFlatAllZerosTen() {
        float[] gains = EqPreset.FLAT.getGains(BandMode.TEN);
        assertNotNull(gains);
        assertEquals(10, gains.length);
        for (float g : gains) assertEquals(0f, g, 0.001f);
    }

    @Test
    public void testCustomReturnsNull() {
        assertNull(EqPreset.CUSTOM.getGains(BandMode.SIX));
        assertNull(EqPreset.CUSTOM.getGains(BandMode.TEN));
    }

    @Test
    public void testBassBoostHasHighLowBands() {
        float[] six = EqPreset.BASS_BOOST.getGains(BandMode.SIX);
        assertNotNull(six);
        assertTrue(six[0] > six[5]); // low freq boosted more than high

        float[] ten = EqPreset.BASS_BOOST.getGains(BandMode.TEN);
        assertNotNull(ten);
        assertTrue(ten[0] > ten[9]);
    }

    @Test
    public void testTrebleHasHighHighBands() {
        float[] six = EqPreset.TREBLE.getGains(BandMode.SIX);
        assertNotNull(six);
        assertTrue(six[5] > six[0]); // high freq boosted more than low

        float[] ten = EqPreset.TREBLE.getGains(BandMode.TEN);
        assertNotNull(ten);
        assertTrue(ten[9] > ten[0]);
    }

    @Test
    public void testVocalMidBoosted() {
        float[] six = EqPreset.VOCAL.getGains(BandMode.SIX);
        assertNotNull(six);
        // Mids (500, 1500 Hz) should be higher than extremes
        assertTrue(six[2] > six[0]); // 500 Hz > 60 Hz
        assertTrue(six[3] > six[0]); // 1500 Hz > 60 Hz
    }

    @Test
    public void testPresetGainsWithinRange() {
        for (EqPreset p : EqPreset.values()) {
            if (p == EqPreset.CUSTOM) continue;
            for (BandMode m : BandMode.values()) {
                float[] gains = p.getGains(m);
                assertNotNull(p.getDisplayName() + " should have gains for " + m, gains);
                assertEquals(m.getBandCount(), gains.length);
                for (float g : gains) {
                    assertTrue(p.getDisplayName() + " gain " + g + " out of range",
                            g >= DeviceProfile.MIN_GAIN && g <= DeviceProfile.MAX_GAIN);
                }
            }
        }
    }

    @Test
    public void testGetGainsReturnsClone() {
        float[] g1 = EqPreset.BASS_BOOST.getGains(BandMode.SIX);
        float[] g2 = EqPreset.BASS_BOOST.getGains(BandMode.SIX);
        assertNotSame(g1, g2);
        g1[0] = -999f;
        assertNotEquals(-999f, EqPreset.BASS_BOOST.getGains(BandMode.SIX)[0], 0.001f);
    }

    @Test
    public void testPreampIsZero() {
        for (EqPreset p : EqPreset.values()) {
            assertEquals(0f, p.getPreamp(), 0.001f);
        }
    }

    @Test
    public void testDisplayNames() {
        assertEquals("Flat", EqPreset.FLAT.getDisplayName());
        assertEquals("Bass Boost", EqPreset.BASS_BOOST.getDisplayName());
        assertEquals("Vocal", EqPreset.VOCAL.getDisplayName());
        assertEquals("Treble", EqPreset.TREBLE.getDisplayName());
        assertEquals("Zeb duke app flat", EqPreset.ZEB_DUKE_APP_FLAT.getDisplayName());
        assertEquals("Custom", EqPreset.CUSTOM.getDisplayName());
    }

    @Test
    public void testZebDukeAppFlatIsFixedWithExact1kCurveAndFlatAbove() {
        assertEquals(BandMode.TEN, EqPreset.ZEB_DUKE_APP_FLAT.getPreferredBandMode());
        assertTrue(EqPreset.isBuiltInName("zeb duke app flat"));
        assertArrayEquals(
                new float[]{-4f, -4f, 1f, -1f, -10f, -12f, 0f, 0f, 0f, 0f},
                EqPreset.ZEB_DUKE_APP_FLAT.getGains(BandMode.TEN),
                0.001f
        );

        DeviceProfile p = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "Test");
        p.setBandMode(BandMode.TEN);
        p.applyPreset(EqPreset.ZEB_DUKE_APP_FLAT);
        assertEquals(EqPreset.ZEB_DUKE_APP_FLAT, EqPreset.detectMatchingPreset(p));
    }

    @Test
    public void testDetectMatchingPreset() {
        DeviceProfile p = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "Test");
        assertEquals(EqPreset.FLAT, EqPreset.detectMatchingPreset(p));

        p.applyPreset(EqPreset.BASS_BOOST);
        assertEquals(EqPreset.BASS_BOOST, EqPreset.detectMatchingPreset(p));

        p.setBandMode(BandMode.TEN);
        p.applyPreset(EqPreset.VOCAL);
        assertEquals(EqPreset.VOCAL, EqPreset.detectMatchingPreset(p));

        p.setGain(2, 11.5f);
        assertEquals(EqPreset.CUSTOM, EqPreset.detectMatchingPreset(p));

        p.applyPreset(EqPreset.FLAT);
        p.setPreampDb(3f);
        assertEquals(EqPreset.CUSTOM, EqPreset.detectMatchingPreset(p));
    }
}
