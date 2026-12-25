package com.example.bteq.diag;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java thread-safe event log buffer with 1-day (24h) auto-deletion
 * and optional JSON file persistence.
 */
public class EventLogBuffer {

    public static final long RETENTION_MS = 24L * 60L * 60L * 1000L;
    public static final int MAX_ENTRIES = 250;

    private static final Gson GSON = new GsonBuilder().create();
    private static final Type LIST_TYPE = new TypeToken<List<EventLogStore.Entry>>() {}.getType();

    private final List<EventLogStore.Entry> entries = new ArrayList<>();
    private File storageFile;

    public EventLogBuffer() {}

    public EventLogBuffer(File storageFile, long nowMs) {
        initStorage(storageFile, nowMs);
    }

    /** Attaches disk storage, loads prior entries, and prunes any older than 1 day. */
    public synchronized void initStorage(File file, long nowMs) {
        this.storageFile = file;
        List<EventLogStore.Entry> merged = new ArrayList<>();
        if (file != null && file.exists()) {
            try {
                String json = readFileUtf8(file);
                if (!json.trim().isEmpty()) {
                    List<EventLogStore.Entry> loaded = GSON.fromJson(json, LIST_TYPE);
                    if (loaded != null) {
                        for (EventLogStore.Entry e : loaded) {
                            if (e != null && e.category != null && e.message != null) {
                                merged.add(e);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        // Preserve any early pre-init entries created in memory this session
        merged.addAll(entries);
        entries.clear();
        entries.addAll(merged);

        pruneAndTrim(nowMs);
        persistToDisk();
    }

    /** Appends an entry and auto-deletes any logs older than 1 day. */
    public synchronized void add(long nowMs, String category, String message) {
        entries.add(new EventLogStore.Entry(nowMs, category, message));
        pruneAndTrim(nowMs);
        persistToDisk();
    }

    /** Prunes expired (> 1 day) entries and returns current entries. */
    public synchronized List<EventLogStore.Entry> getEntries(long nowMs) {
        if (pruneAndTrim(nowMs)) {
            persistToDisk();
        }
        return new ArrayList<>(entries);
    }

    public synchronized void clear() {
        entries.clear();
        persistToDisk();
    }

    public String formatAll(long nowMs) {
        List<EventLogStore.Entry> snapshot = getEntries(nowMs);
        if (snapshot.isEmpty()) {
            return "(no events logged in last 24 hours)";
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
        StringBuilder sb = new StringBuilder();
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            EventLogStore.Entry e = snapshot.get(i);
            sb.append(fmt.format(new Date(e.timestampMs)))
                    .append(" [").append(e.category).append("] ")
                    .append(e.message)
                    .append('\n');
        }
        return sb.toString();
    }

    private boolean pruneAndTrim(long nowMs) {
        boolean changed = false;
        long cutoff = nowMs - RETENTION_MS;
        Iterator<EventLogStore.Entry> it = entries.iterator();
        while (it.hasNext()) {
            EventLogStore.Entry e = it.next();
            if (e.timestampMs < cutoff) {
                it.remove();
                changed = true;
            }
        }
        while (entries.size() > MAX_ENTRIES) {
            entries.remove(0);
            changed = true;
        }
        return changed;
    }

    private void persistToDisk() {
        if (storageFile == null) return;
        File parent = storageFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String json = GSON.toJson(entries);
        File tmp = new File(storageFile.getAbsolutePath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        } catch (IOException e) {
            return;
        }
        if (storageFile.exists()) {
            storageFile.delete();
        }
        tmp.renameTo(storageFile);
    }

    private static String readFileUtf8(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}