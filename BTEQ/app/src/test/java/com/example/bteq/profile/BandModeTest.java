package com.example.bteq.profile;

import org.junit.Test;
import static org.junit.Assert.*;

public class BandModeTest {

    @Test
    public void testSixBandFrequencies() {
        float[] freqs = BandMode.SIX.getCenterFrequencies();
        assertEquals(6, freqs.length);
        assertEquals(60f, freqs[0], 0.001f);
        assertEquals(170f, freqs[1], 0.001f);
        assertEquals(500f, freqs[2], 0.001f);
        assertEquals(1500f, freqs[3], 0.001f);
        assertEquals(4000f, freqs[4], 0.001f);
        assertEquals(10000f, freqs[5], 0.001f);
    }

    @Test
    public void testTenBandFrequencies() {
        float[] freqs = BandMode.TEN.getCenterFrequencies();
        assertEquals(10, freqs.length);
        assertEquals(31f, freqs[0], 0.001f);
        assertEquals(62f, freqs[1], 0.001f);
        assertEquals(125f, freqs[2], 0.001f);
        assertEquals(250f, freqs[3], 0.001f);
        assertEquals(500f, freqs[4], 0.001f);
        assertEquals(1000f, freqs[5], 0.001f);
        assertEquals(2000f, freqs[6], 0.001f);
        assertEquals(4000f, freqs[7], 0.001f);
        assertEquals(8000f, freqs[8], 0.001f);
        assertEquals(16000f, freqs[9], 0.001f);
    }

    @Test
    public void testBandLabelsSix() {
        assertEquals("60 Hz", BandMode.SIX.bandLabel(0));
        assertEquals("170 Hz", BandMode.SIX.bandLabel(1));
        assertEquals("500 Hz", BandMode.SIX.bandLabel(2));
        assertEquals("1.5 kHz", BandMode.SIX.bandLabel(3)); // 1500 Hz -> 1.5 kHz
        assertEquals("4 kHz", BandMode.SIX.bandLabel(4));
        assertEquals("10 kHz", BandMode.SIX.bandLabel(5));
    }

    @Test
    public void testBandLabelsTen() {
        assertEquals("31 Hz", BandMode.TEN.bandLabel(0));
        assertEquals("1 kHz", BandMode.TEN.bandLabel(5));
        assertEquals("16 kHz", BandMode.TEN.bandLabel(9));
    }

    @Test
    public void testBandCount() {
        assertEquals(6, BandMode.SIX.getBandCount());
        assertEquals(10, BandMode.TEN.getBandCount());
    }

    @Test
    public void testGetCenterFrequenciesReturnsClone() {
        float[] f1 = BandMode.SIX.getCenterFrequencies();
        float[] f2 = BandMode.SIX.getCenterFrequencies();
        assertNotSame(f1, f2);
        f1[0] = 999f;
        assertNotEquals(999f, BandMode.SIX.getCenterFrequencies()[0], 0.001f);
    }
}
