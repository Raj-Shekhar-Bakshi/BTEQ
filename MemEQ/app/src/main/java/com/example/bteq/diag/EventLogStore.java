package com.example.bteq.diag;

import android.util.Log;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe event log store for Diagnostics with automatic 1-day (24h) expiry.
 */
public class EventLogStore {

    public interface Listener {
        void onLogUpdated();
    }

    public static class Entry {
        public final long timestampMs;
        public final String category;
        public final String message;

        public Entry(long timestampMs, String category, String message) {
            this.timestampMs = timestampMs;
            this.category = category;
            this.message = message;
        }
    }

    private static final String TAG = "BTEQ";
    private static final EventLogStore INSTANCE = new EventLogStore();

    private final EventLogBuffer buffer = new EventLogBuffer();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private EventLogStore() {}

    public static EventLogStore getInstance() {
        return INSTANCE;
    }

    /** Initializes persistent log file and prunes logs older than 1 day. */
    public void initStorage(File storageFile) {
        buffer.initStorage(storageFile, System.currentTimeMillis());
        notifyListeners();
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public void log(String category, String message) {
        Log.i(TAG, "[" + category + "] " + message);
        appendEntry(category, message);
    }

    public void logError(String category, String message, Throwable t) {
        String full = t != null
                ? message + " (" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")"
                : message;
        Log.e(TAG, "[" + category + "] " + full, t);
        appendEntry(category, full);
    }

    private void appendEntry(String category, String message) {
        buffer.add(System.currentTimeMillis(), category, message);
        notifyListeners();
    }

    public List<Entry> getEntries() {
        return buffer.getEntries(System.currentTimeMillis());
    }

    public void clear() {
        buffer.clear();
        notifyListeners();
    }

    public String formatAll() {
        return buffer.formatAll(System.currentTimeMillis());
    }

    private void notifyListeners() {
        for (Listener l : listeners) {
            try {
                l.onLogUpdated();
            } catch (Exception ignored) {}
        }
    }
}