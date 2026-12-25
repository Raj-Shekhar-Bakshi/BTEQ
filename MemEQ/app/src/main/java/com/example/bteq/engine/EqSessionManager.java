package com.example.bteq.engine;

import com.example.bteq.diag.EventLogStore;
import com.example.bteq.profile.BandMode;
import com.example.bteq.profile.DeviceProfile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Coordinates DynamicsProcessing EQ attachment across external audio sessions
 * (via OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION) and probes/attaches global session 0.
 *
 * BTEQ never generates internal audio; effects are attached strictly to
 * external playback sessions and/or session 0.
 */
public class EqSessionManager {

    public static class TrackedSession {
        public final int sessionId;
        public String packageName;
        public int contentType;
        public final long openedAtMs;
        public EqBackend backend;
        public BandMode attachedBandMode;
        public String lastError;

        TrackedSession(int sessionId, String packageName, int contentType) {
            this.sessionId = sessionId;
            this.packageName = packageName;
            this.contentType = contentType;
            this.openedAtMs = System.currentTimeMillis();
        }
    }

    public static class SessionZeroStatus {
        public boolean probed = false;
        public boolean dpAccepted = false;
        public String dpDetails = "Not tested yet";
        public boolean attachedNow = false;
        public boolean hasControl = false;
        public boolean hwEnabled = false;
        public String activeError = null;
    }

    public static class SessionSnapshot {
        public final int sessionId;
        public final String packageName;
        public final int contentType;
        public final int bandCount;
        public final boolean attached;
        public final boolean hasControl;
        public final boolean hwEnabled;
        public final String error;

        public SessionSnapshot(int sessionId, String packageName, int contentType,
                               int bandCount, boolean attached,
                               boolean hasControl, boolean hwEnabled, String error) {
            this.sessionId = sessionId;
            this.packageName = packageName;
            this.contentType = contentType;
            this.bandCount = bandCount;
            this.attached = attached;
            this.hasControl = hasControl;
            this.hwEnabled = hwEnabled;
            this.error = error;
        }
    }

    private final EventLogStore logStore = EventLogStore.getInstance();
    private final Map<Integer, TrackedSession> sessions = new LinkedHashMap<>();

    private DeviceProfile activeProfile;
    private boolean abCompareFlatA = false;
    private boolean useGlobalSessionZero = true;

    private EqBackend sessionZeroBackend;
    private BandMode sessionZeroBandMode;
    private final SessionZeroStatus sessionZeroStatus = new SessionZeroStatus();

    public synchronized void setUseGlobalSessionZero(boolean use) {
        if (this.useGlobalSessionZero != use) {
            this.useGlobalSessionZero = use;
            logStore.log("SESSION", "Global session 0 setting -> " + (use ? "ON" : "OFF"));
            if (!use) {
                releaseSessionZeroBackend();
            } else if (activeProfile != null) {
                ensureSessionZeroAttached();
                pushProfileGainsToBackend(sessionZeroBackend);
            }
        }
    }

    public synchronized boolean isUseGlobalSessionZero() {
        return useGlobalSessionZero;
    }

    public synchronized void setAbCompareFlatA(boolean flatA) {
        if (this.abCompareFlatA != flatA) {
            this.abCompareFlatA = flatA;
            logStore.log("ENGINE", "A/B Compare -> " + (flatA ? "A (Flat Reference)" : "B (Active Profile)"));
            pushProfileGainsToAllBackends();
        }
    }

    public synchronized boolean isAbCompareFlatA() {
        return abCompareFlatA;
    }

    /**
     * Activates a device profile (or null to deactivate on disconnect) and applies
     * it to all tracked external audio sessions and global session 0 (if enabled).
     */
    public synchronized void setActiveProfile(DeviceProfile profile) {
        if (profile == null) {
            boolean hadProfile = this.activeProfile != null;
            this.activeProfile = null;
            this.abCompareFlatA = false;
            releaseAllBackendsKeepSessionRegistry();
            if (hadProfile) {
                logStore.log("ENGINE", "Released EQ effects (no connected device)");
            }
            return;
        }

        DeviceProfile copy = profile.copy();
        copy.normalize();
        boolean bandModeChanged = (this.activeProfile == null)
                || (this.activeProfile.getBandMode() != copy.getBandMode());
        this.activeProfile = copy;

        if (bandModeChanged) {
            reattachAllActiveEffects();
        } else {
            attachPendingAndPushAll();
        }
    }

    public synchronized DeviceProfile getActiveProfile() {
        return activeProfile != null ? activeProfile.copy() : null;
    }

    /**
     * Registers an external audio session from ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.
     * Idempotent for repeat broadcasts of the same sessionId.
     */
    public synchronized void onExternalSessionOpened(int sessionId, String packageName, int contentType) {
        if (sessionId <= 0) {
            logStore.log("SESSION", "Ignored open broadcast with non-positive sessionId="
                    + sessionId + " from " + safePkg(packageName));
            return;
        }
        String pkg = safePkg(packageName);
        if ("com.example.bteq".equals(pkg)) {
            return;
        }

        TrackedSession ts = sessions.get(sessionId);
        if (ts == null) {
            ts = new TrackedSession(sessionId, pkg, contentType);
            sessions.put(sessionId, ts);
            logStore.log("SESSION", "Opened external session " + sessionId
                    + " from " + pkg + " (contentType=" + contentType + ")");
        } else {
            ts.packageName = pkg;
            ts.contentType = contentType;
        }

        if (activeProfile != null) {
            ensureSessionAttached(ts);
            if (ts.backend != null) {
                pushProfileGainsToBackend(ts.backend);
            }
        }
    }

    /**
     * Releases and removes an external audio session from ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION.
     */
    public synchronized void onExternalSessionClosed(int sessionId, String packageName) {
        TrackedSession ts = sessions.remove(sessionId);
        if (ts != null) {
            if (ts.backend != null) {
                ts.backend.release();
                ts.backend = null;
            }
            logStore.log("SESSION", "Closed external session " + sessionId
                    + " (" + safePkg(packageName != null ? packageName : ts.packageName) + ")");
        } else if (sessionId > 0) {
            logStore.log("SESSION", "Close broadcast for untracked session " + sessionId
                    + " (" + safePkg(packageName) + ")");
        }
    }

    /**
     * Probes whether this phone accepts global session 0 with DynamicsProcessing.
     */
    public synchronized SessionZeroStatus probeSessionZero() {
        BandMode probeMode = activeProfile != null ? activeProfile.getBandMode() : BandMode.SIX;
        if (sessionZeroBackend != null) {
            releaseSessionZeroBackend();
        }

        try {
            DynamicsProcessingBackend dp = new DynamicsProcessingBackend(0, probeMode.getCenterFrequencies());
            boolean ctrl = dp.hasControl();
            dp.setEnabled(true);
            boolean active = dp.isEffectActive();
            dp.release();
            sessionZeroStatus.dpAccepted = true;
            sessionZeroStatus.dpDetails = String.format(Locale.US,
                    "Accepted (Ctrl=%s, HW Enabled=%s)", ctrl, active);
        } catch (Exception e) {
            sessionZeroStatus.dpAccepted = false;
            sessionZeroStatus.dpDetails = "Rejected: " + e.getMessage();
        }

        sessionZeroStatus.probed = true;
        logStore.log("SESSION", "Session 0 probe -> DynamicsProcessing: " + sessionZeroStatus.dpDetails);

        if (activeProfile != null && useGlobalSessionZero) {
            ensureSessionZeroAttached();
            if (sessionZeroBackend != null) {
                pushProfileGainsToBackend(sessionZeroBackend);
            }
        } else {
            syncSessionZeroStatusSnapshot();
        }
        return getSessionZeroStatus();
    }

    /**
     * Re-creates all active effect attachments (e.g., on audio route switch or band mode change).
     */
    public synchronized void reattachAllActiveEffects() {
        releaseAllBackendsKeepSessionRegistry();
        if (activeProfile == null) {
            return;
        }
        if (!sessionZeroStatus.probed) {
            probeSessionZero();
        }
        attachPendingAndPushAll();
    }

    /** Releases every backend including global session 0, clearing session registry too on shutdown. */
    public synchronized void shutdown() {
        activeProfile = null;
        releaseAllBackendsKeepSessionRegistry();
        sessions.clear();
    }

    private void releaseAllBackendsKeepSessionRegistry() {
        releaseSessionZeroBackend();
        for (TrackedSession ts : sessions.values()) {
            if (ts.backend != null) {
                ts.backend.release();
                ts.backend = null;
            }
            ts.attachedBandMode = null;
        }
    }

    private void attachPendingAndPushAll() {
        if (activeProfile == null) return;
        if (!sessionZeroStatus.probed) {
            probeSessionZero();
        }
        if (useGlobalSessionZero) {
            ensureSessionZeroAttached();
        } else {
            releaseSessionZeroBackend();
        }
        for (TrackedSession ts : sessions.values()) {
            ensureSessionAttached(ts);
        }
        pushProfileGainsToAllBackends();
    }

    private void ensureSessionZeroAttached() {
        if (activeProfile == null || !useGlobalSessionZero) return;
        if (sessionZeroStatus.probed && !sessionZeroStatus.dpAccepted) {
            releaseSessionZeroBackend();
            return;
        }
        if (sessionZeroBackend != null && sessionZeroBandMode == activeProfile.getBandMode()) {
            syncSessionZeroStatusSnapshot();
            return;
        }
        releaseSessionZeroBackend();
        try {
            EqBackend backend = EqEngineFactory.create(0, activeProfile.getBandMode());
            attachControlListener(backend, "Session 0");
            sessionZeroBackend = backend;
            sessionZeroBandMode = activeProfile.getBandMode();
            sessionZeroStatus.activeError = null;
            logStore.log("SESSION", "Attached DynamicsProcessing to global session 0"
                    + " (Ctrl=" + backend.hasControl() + ")");
        } catch (Exception e) {
            sessionZeroBackend = null;
            sessionZeroStatus.activeError = e.getMessage();
            logStore.logError("SESSION", "Failed attaching DynamicsProcessing to global session 0", e);
        }
        syncSessionZeroStatusSnapshot();
    }

    private void releaseSessionZeroBackend() {
        if (sessionZeroBackend != null) {
            sessionZeroBackend.release();
        }
        sessionZeroBackend = null;
        sessionZeroBandMode = null;
        syncSessionZeroStatusSnapshot();
    }

    private void ensureSessionAttached(TrackedSession ts) {
        if (activeProfile == null) return;
        if (ts.backend != null && ts.attachedBandMode == activeProfile.getBandMode()) {
            return;
        }
        if (ts.backend != null) {
            ts.backend.release();
            ts.backend = null;
        }
        try {
            EqBackend backend = EqEngineFactory.create(ts.sessionId, activeProfile.getBandMode());
            attachControlListener(backend, ts.packageName);
            ts.backend = backend;
            ts.attachedBandMode = activeProfile.getBandMode();
            ts.lastError = null;
            logStore.log("ENGINE", "Attached DynamicsProcessing to session "
                    + ts.sessionId + " (" + ts.packageName + ")"
                    + " [Ctrl=" + backend.hasControl() + "]");
        } catch (Exception e) {
            ts.backend = null;
            ts.lastError = e.getMessage();
            logStore.logError("ENGINE", "Failed attaching to session " + ts.sessionId
                    + " (" + ts.packageName + ")", e);
        }
    }

    private void attachControlListener(EqBackend backend, String sourceLabel) {
        backend.setStatusListener(new EqBackend.StatusListener() {
            @Override
            public void onControlChanged(int sessionId, boolean hasControl) {
                logStore.log("ENGINE", "Session " + sessionId + " (" + sourceLabel
                        + ") control changed -> hasControl=" + hasControl);
            }

            @Override
            public void onEnableChanged(int sessionId, boolean enabled) {
                logStore.log("ENGINE", "Session " + sessionId + " (" + sourceLabel
                        + ") OS enable changed -> enabled=" + enabled);
            }
        });
    }

    private void pushProfileGainsToAllBackends() {
        if (sessionZeroBackend != null) {
            pushProfileGainsToBackend(sessionZeroBackend);
        }
        for (TrackedSession ts : sessions.values()) {
            if (ts.backend != null) {
                pushProfileGainsToBackend(ts.backend);
            }
        }
        syncSessionZeroStatusSnapshot();
    }

    private void pushProfileGainsToBackend(EqBackend backend) {
        if (backend == null || activeProfile == null) return;
        if (abCompareFlatA) {
            float[] flat = new float[activeProfile.getBandMode().getBandCount()];
            backend.setAllBandGains(flat);
            backend.setPreamp(0f);
            backend.setEnabled(activeProfile.isEnabled());
        } else {
            backend.setAllBandGains(activeProfile.getGainsDb());
            backend.setPreamp(activeProfile.getPreampDb());
            backend.setEnabled(activeProfile.isEnabled());
        }
    }

    private void syncSessionZeroStatusSnapshot() {
        if (sessionZeroBackend != null) {
            sessionZeroStatus.attachedNow = true;
            sessionZeroStatus.hasControl = sessionZeroBackend.hasControl();
            sessionZeroStatus.hwEnabled = sessionZeroBackend.isEffectActive();
        } else {
            sessionZeroStatus.attachedNow = false;
            sessionZeroStatus.hasControl = false;
            sessionZeroStatus.hwEnabled = false;
        }
    }

    public synchronized SessionZeroStatus getSessionZeroStatus() {
        syncSessionZeroStatusSnapshot();
        SessionZeroStatus copy = new SessionZeroStatus();
        copy.probed = sessionZeroStatus.probed;
        copy.dpAccepted = sessionZeroStatus.dpAccepted;
        copy.dpDetails = sessionZeroStatus.dpDetails;
        copy.attachedNow = sessionZeroStatus.attachedNow;
        copy.hasControl = sessionZeroStatus.hasControl;
        copy.hwEnabled = sessionZeroStatus.hwEnabled;
        copy.activeError = sessionZeroStatus.activeError;
        return copy;
    }

    public synchronized List<SessionSnapshot> getTrackedSessionSnapshots() {
        List<SessionSnapshot> list = new ArrayList<>();
        for (TrackedSession ts : sessions.values()) {
            if (ts.backend != null) {
                EqBackend b = ts.backend;
                list.add(new SessionSnapshot(
                        ts.sessionId, ts.packageName, ts.contentType,
                        b.getBandCount(), true, b.hasControl(), b.isEffectActive(),
                        ts.lastError));
            } else {
                list.add(new SessionSnapshot(
                        ts.sessionId, ts.packageName, ts.contentType,
                        0, false, false, false, ts.lastError));
            }
        }
        return list;
    }

    /** Returns an active backend (preferring an explicit app session over session 0) for parameter readout. */
    public synchronized EqBackend getPrimaryActiveBackend() {
        for (TrackedSession ts : sessions.values()) {
            if (ts.backend != null) {
                return ts.backend;
            }
        }
        return sessionZeroBackend;
    }

    private static String safePkg(String pkg) {
        return (pkg == null || pkg.trim().isEmpty()) ? "unknown.package" : pkg.trim();
    }
}