package com.example.bteq.profile;

import org.junit.Test;
import java.util.Collections;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class ProfileSerializerTest {

    @Test
    public void testRoundTrip() {
        DeviceProfile p = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "My Speaker");
        p.setGain(0, 8.5f);
        p.setPreampDb(-3f);

        String json = ProfileSerializer.toJson(p);
        DeviceProfile p2 = ProfileSerializer.fromJson(json);

        assertEquals(p.getId(), p2.getId());
        assertEquals(p.getDisplayName(), p2.getDisplayName());
        assertEquals(p.getBandMode(), p2.getBandMode());
        assertArrayEquals(p.getGainsDb(), p2.getGainsDb(), 0.001f);
        assertEquals(p.getPreampDb(), p2.getPreampDb(), 0.001f);
        assertEquals(p.isEnabled(), p2.isEnabled());
    }

    @Test
    public void testArrayRoundTrip() {
        DeviceProfile p1 = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "Speaker 1");
        DeviceProfile p2 = DeviceProfile.createDefault("11:22:33:44:55:66", "Speaker 2");
        p2.setBandMode(BandMode.TEN);
        p2.applyPreset(EqPreset.BASS_BOOST);

        List<DeviceProfile> list = Arrays.asList(p1, p2);
        String json = ProfileSerializer.toJsonArray(list);
        List<DeviceProfile> list2 = ProfileSerializer.fromJsonArray(json);

        assertEquals(2, list2.size());
        assertEquals("Speaker 1", list2.get(0).getDisplayName());
        assertEquals(BandMode.TEN, list2.get(1).getBandMode());
        assertEquals(10f, list2.get(1).getGainsDb()[0], 0.001f);
    }

    @Test
    public void testJsonContainsExpectedFields() {
        DeviceProfile p = DeviceProfile.createDefault("AA:BB:CC:DD:EE:FF", "Test");
        String json = ProfileSerializer.toJson(p);
        assertTrue(json.contains("AA:BB:CC:DD:EE:FF"));
        assertTrue(json.contains("Test"));
        assertTrue(json.contains("SIX"));
        assertTrue(json.contains("gainsDb"));
        assertTrue(json.contains("preampDb"));
        assertTrue(json.contains("enabled"));
        assertTrue(json.contains("updatedAt"));
    }

    @Test
    public void testTenBandRoundTrip() {
        DeviceProfile p = DeviceProfile.createTestProfile(BandMode.TEN);
        p.applyPreset(EqPreset.TREBLE);
        p.setPreampDb(5.5f);

        String json = ProfileSerializer.toJson(p);
        DeviceProfile p2 = ProfileSerializer.fromJson(json);

        assertEquals(BandMode.TEN, p2.getBandMode());
        assertEquals(10, p2.getGainsDb().length);
        assertEquals(5.5f, p2.getPreampDb(), 0.001f);
        assertArrayEquals(p.getGainsDb(), p2.getGainsDb(), 0.001f);
    }

    @Test
    public void testEmptyArrayRoundTrip() {
        List<DeviceProfile> empty = Collections.emptyList();
        String json = ProfileSerializer.toJsonArray(empty);
        List<DeviceProfile> result = ProfileSerializer.fromJsonArray(json);
        assertNotNull(result);
        assertEquals(0, result.size());
    }

    @Test
    public void testFromJsonClampsOutOfRangeAndNormalizesLength() {
        String rawJson = "{\"id\":\"AA:BB:CC:DD:EE:FF\",\"bandMode\":\"SIX\",\"gainsDb\":[25.0,-30.0],\"preampDb\":99.0,\"enabled\":true}";
        DeviceProfile p = ProfileSerializer.fromJson(rawJson);

        assertNotNull(p);
        assertEquals(6, p.getGainsDb().length);
        assertEquals(12f, p.getGainsDb()[0], 0.001f);
        assertEquals(-12f, p.getGainsDb()[1], 0.001f);
        assertEquals(0f, p.getGainsDb()[2], 0.001f);
        assertEquals(12f, p.getPreampDb(), 0.001f);
    }

    @Test
    public void testParseImportJsonSupportsSingleAndArrayAndFiltersMissingId() {
        DeviceProfile single = DeviceProfile.createDefault("aa:bb:cc:dd:ee:01", "Single");
        List<DeviceProfile> fromSingle = ProfileSerializer.parseImportJson(ProfileSerializer.toJson(single));
        assertEquals(1, fromSingle.size());
        assertEquals("AA:BB:CC:DD:EE:01", fromSingle.get(0).getId());

        String mixed = "[{\"id\":\"11:22:33:44:55:66\",\"displayName\":\"OK\"},{\"displayName\":\"NoMac\"}]";
        List<DeviceProfile> filtered = ProfileSerializer.parseImportJson(mixed);
        assertEquals(1, filtered.size());
        assertEquals("11:22:33:44:55:66", filtered.get(0).getId());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testParseImportJsonRejectsMalformed() {
        ProfileSerializer.parseImportJson("{not valid json");
    }
}
