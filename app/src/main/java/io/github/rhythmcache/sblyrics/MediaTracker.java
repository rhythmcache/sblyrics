package io.github.rhythmcache.sblyrics;

import android.os.Handler;
import android.os.Looper;

import de.robv.android.xposed.XposedBridge;

/**
 * Coordinates media state updates, debouncing track skips, app filtering, and fallback display.
 */
final class MediaTracker {

    private static final String LOG = "SBLyrics: ";
    private static final long METADATA_DEBOUNCE_MS = 300L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static TrackInfo lastRawTrack;
    private static TrackInfo activeTrack;
    private static Runnable pendingCommit;
    private static volatile boolean mediaDriving;

    private MediaTracker() {
    }

    static boolean isMediaDriving() {
        return mediaDriving;
    }

    static void resetLastRawTrack() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                lastRawTrack = null;
            }
        });
    }

    static void onSessionCleared() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    clearInternal("session cleared");
                } catch (Throwable t) {
                    log("onSessionCleared failed: " + t);
                }
            }
        });
    }

    static void onTrackUpdate(final TrackInfo info) {
        if (info == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    handleUpdateOnMain(info);
                } catch (Throwable t) {
                    log("onTrackUpdate failed: " + t);
                    XposedBridge.log(t);
                }
            }
        });
    }

    private static void handleUpdateOnMain(TrackInfo info) {
        if (info.sameState(lastRawTrack)) {
            return;
        }
        lastRawTrack = info;

        LyricsSettings s = LyricsState.getSettings();
        if (!s.enabled || !info.isPlaying() || !isPackageAllowed(info.packageName, s)) {
            clearInternal(!info.isPlaying() ? "not playing (state=" + info.state + ")"
                    : (!s.enabled ? "module disabled" : "filtered pkg=" + info.packageName));
            return;
        }

        if (info.title.isEmpty() && info.artist.isEmpty()) {
            clearInternal("empty metadata");
            return;
        }

        mediaDriving = true;

        boolean trackChanged = activeTrack == null || !info.sameTrack(activeTrack);
        if (trackChanged) {
            cancelPendingCommit();
            final TrackInfo target = info;
            pendingCommit = new Runnable() {
                @Override
                public void run() {
                    pendingCommit = null;
                    commitTrack(target, true);
                }
            };
            MAIN.postDelayed(pendingCommit, METADATA_DEBOUNCE_MS);
        } else {
            // Same track, playback state/position/speed changed (e.g. seek/resume).
            if (pendingCommit == null) {
                commitTrack(info, false);
            }
        }
    }

    private static void commitTrack(TrackInfo info, boolean isNewTrack) {
        LyricsSettings s = LyricsState.getSettings();
        if (!s.enabled || !info.isPlaying() || !isPackageAllowed(info.packageName, s)) {
            clearInternal("cancelled before commit");
            return;
        }
        activeTrack = info;
        mediaDriving = true;

        if (isNewTrack) {
            LyricsEngine.onTrackStarted(info);
            log("media active: " + info);
        } else {
            LyricsEngine.onPlaybackUpdated(info);
        }
    }

    private static void clearInternal(String reason) {
        cancelPendingCommit();
        if (mediaDriving || activeTrack != null) {
            log("media inactive (" + reason + ")");
        }
        mediaDriving = false;
        activeTrack = null;
        LyricsEngine.onCleared();
        LyricsState.setActive(false, "");
    }

    private static void cancelPendingCommit() {
        if (pendingCommit != null) {
            MAIN.removeCallbacks(pendingCommit);
            pendingCommit = null;
        }
    }

    static String formatFallback(TrackInfo info, LyricsSettings s) {
        if (SettingsKeys.FALLBACK_HIDE.equals(s.fallback)
                || SettingsKeys.FALLBACK_NOTHING.equals(s.fallback)) {
            return "";
        }
        return info.formatArtistTitle();
    }

    static boolean isPackageAllowed(String packageName, LyricsSettings s) {
        if (packageName == null || packageName.isEmpty()) return true;
        boolean inSet = s.appFilterPackages.contains(packageName);
        if (SettingsKeys.FILTER_MODE_ALLOWLIST.equals(s.appFilterMode)) {
            return inSet;
        }
        return !inSet;
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
