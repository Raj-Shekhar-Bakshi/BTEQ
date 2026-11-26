package com.example.bteq.diag;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;

import static org.junit.Assert.*;

public class EventLogBufferTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testAutoDeletesLogsOlderThanOneDayOnAddAndRead() {
        long t0 = 1_700_000_000_000L;
        EventLogBuffer buf = new EventLogBuffer();

        buf.add(t0, "BT", "Old event");
        buf.add(t0 + EventLogBuffer.RETENTION_MS - 1_000L, "ENGINE", "Nearly expired but valid");

        // At t0 + RETENTION_MS - 1s, both entries are within 24 hours
        assertEquals(2, buf.getEntries(t0 + EventLogBuffer.RETENTION_MS - 1_000L).size());

        // 2 seconds later, t0 is strictly older than 24h and gets pruned automatically
        List<EventLogStore.Entry> afterExpiry = buf.getEntries(t0 + EventLogBuffer.RETENTION_MS + 1_000L);
        assertEquals(1, afterExpiry.size());
        assertEquals("Nearly expired but valid", afterExpiry.get(0).message);
    }

    @Test
    public void testReloadFromDiskPrunesExpiredEntries() throws Exception {
        long t0 = 1_700_000_000_000L;
        File logFile = new File(tempFolder.getRoot(), "events.json");

        EventLogBuffer writer = new EventLogBuffer(logFile, t0);
        writer.add(t0, "BT", "Yesterday connect");
        writer.add(t0 + EventLogBuffer.RETENTION_MS - 500L, "SESSION", "Recent session");

        // Reload more than 1 day after the first entry, still within 1 day of the second entry
        EventLogBuffer reloaded = new EventLogBuffer(logFile, t0 + EventLogBuffer.RETENTION_MS + 500L);
        List<EventLogStore.Entry> kept = reloaded.getEntries(t0 + EventLogBuffer.RETENTION_MS + 500L);
        assertEquals(1, kept.size());
        assertEquals("Recent session", kept.get(0).message);
    }

    @Test
    public void testClearRemovesEntriesFromMemoryAndDisk() throws Exception {
        long t0 = 1_700_000_000_000L;
        File logFile = new File(tempFolder.getRoot(), "events.json");

        EventLogBuffer buf = new EventLogBuffer(logFile, t0);
        buf.add(t0, "SERVICE", "Started");
        assertEquals(1, buf.getEntries(t0).size());

        buf.clear();
        assertEquals(0, buf.getEntries(t0).size());
        assertEquals(0, new EventLogBuffer(logFile, t0).getEntries(t0).size());
    }
}