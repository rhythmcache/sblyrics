package io.github.rhythmcache.sblyrics;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;

import de.robv.android.xposed.XposedBridge;

/**
 * Coordinates lyrics fetching, caching, and timestamp-scheduled line synchronization.
 */
final class LyricsEngine {

    private static final String LOG = "SBLyrics: ";
    private static final long SAFETY_TICK_MS = 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(
            new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "sblyrics-lyrics-worker");
                    t.setDaemon(true);
                    return t;
                }
            });

    private static final LyricsCache CACHE = new LyricsCache();
    private static final LyricsProvider PROVIDER = new LrclibProvider();
    private static final AtomicLong GENERATION = new AtomicLong(0L);

    private static TrackInfo currentTrack;
    private static LyricsResult currentResult;
    private static int lastClearCacheCounter = -1;
    private static boolean lastEnabled = SettingsKeys.DEFAULT_ENABLED;

    private static final Runnable SYNC_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            try {
                scheduleSyncTick();
            } catch (Throwable t) {
                log("sync tick failed: " + t);
                XposedBridge.log(t);
            }
        }
    };

    private LyricsEngine() {
    }

    static void onTrackStarted(final TrackInfo track) {
        if (track == null) return;
        final long gen = GENERATION.incrementAndGet();
        MAIN.removeCallbacks(SYNC_RUNNABLE);
        currentTrack = track;
        currentResult = null;

        // Show fallback immediately while fetch is in flight.
        showFallback(track, LyricsState.getSettings());

        final LyricsSettings s = LyricsState.getSettings();
        if (!s.enabled || !s.lyricsEnabled) {
            return;
        }

        final Context ctx = resolveContext();
        final String cacheKey = LyricsCache.keyFor(track);
        final int timeoutMs = s.networkTimeoutS * 1000;

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (gen != GENERATION.get()) return;

                    LyricsResult res = CACHE.get(ctx, cacheKey);
                    boolean fromCache = (res != null);
                    if (res == null) {
                        res = PROVIDER.fetch(track, timeoutMs);
                        if (gen != GENERATION.get()) return;
                        if (res != null && res.status != LyricsResult.Status.ERROR) {
                            CACHE.put(ctx, cacheKey, res);
                        }
                    }

                    final LyricsResult finalRes = res;
                    final boolean cached = fromCache;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gen != GENERATION.get()) return;
                            if (currentTrack == null || !currentTrack.sameTrack(track)) return;
                            currentResult = finalRes;
                            log("lyrics ready (" + (cached ? "cache" : "net") + "): status="
                                    + (finalRes == null ? "null" : finalRes.status)
                                    + ", lines=" + (finalRes == null ? 0 : finalRes.lines.size()));
                            scheduleSyncTick();
                        }
                    });
                } catch (Throwable t) {
                    log("lyrics fetch task failed: " + t);
                    XposedBridge.log(t);
                }
            }
        });
    }

    static void onPlaybackUpdated(TrackInfo track) {
        if (track == null) return;
        currentTrack = track;
        scheduleSyncTick();
    }

    static void onCleared() {
        GENERATION.incrementAndGet();
        MAIN.removeCallbacks(SYNC_RUNNABLE);
        currentTrack = null;
        currentResult = null;
    }

    static void onSettingsChanged(LyricsSettings s) {
        if (s == null) return;
        if (s.clearCacheCounter != lastClearCacheCounter) {
            boolean shouldClear = (lastClearCacheCounter != -1);
            lastClearCacheCounter = s.clearCacheCounter;
            if (shouldClear) {
                final Context ctx = resolveContext();
                EXECUTOR.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            CACHE.clear(ctx);
                        } catch (Throwable t) {
                            log("clear cache failed: " + t);
                        }
                    }
                });
            }
        }

        boolean enabledFlippedOn = (!lastEnabled && s.enabled);
        lastEnabled = s.enabled;
        if (enabledFlippedOn) {
            MediaTracker.resetLastRawTrack();
            MediaHooks.checkActiveSessions(resolveContext());
        }

        if (currentTrack != null) {
            if (currentResult == null && s.enabled && s.lyricsEnabled) {
                onTrackStarted(currentTrack);
            } else {
                scheduleSyncTick();
            }
        }
    }

    private static void scheduleSyncTick() {
        MAIN.removeCallbacks(SYNC_RUNNABLE);

        TrackInfo track = currentTrack;
        LyricsSettings s = LyricsState.getSettings();
        if (track == null || !track.isPlaying() || !s.enabled) {
            return;
        }

        LyricsResult res = currentResult;
        if (res == null || !res.hasSynced() || !s.lyricsEnabled || !s.preferSynced) {
            showFallback(track, s);
            return;
        }

        List<LrcLine> lines = res.lines;
        long pos = track.interpolatedPositionMs() + s.syncOffsetMs;

        int activeIdx = findLineIndex(lines, pos);
        if (activeIdx >= 0) {
            String text = lines.get(activeIdx).text;
            if (text.isEmpty()) {
                text = s.emptyLineChar;
            }
            float speed = track.playbackSpeed > 0.01f ? track.playbackSpeed : 1.0f;
            long remainingMs = 0L;
            if (activeIdx + 1 < lines.size()) {
                remainingMs = Math.max(0L, Math.round((lines.get(activeIdx + 1).timeMs - pos) / speed));
            } else if (track.durationMs > pos) {
                remainingMs = Math.max(0L, Math.round((track.durationMs - pos) / speed));
            }
            LyricsState.setActive(true, text, remainingMs);
        } else {
            showFallback(track, s);
        }

        int nextIdx = activeIdx + 1;
        if (nextIdx < lines.size()) {
            long deltaMs = Math.max(0L, lines.get(nextIdx).timeMs - pos);
            float speed = track.playbackSpeed > 0.01f ? track.playbackSpeed : 1.0f;
            long delayMs = Math.max(16L, Math.round(deltaMs / speed));
            delayMs = Math.min(delayMs, SAFETY_TICK_MS);
            MAIN.postDelayed(SYNC_RUNNABLE, delayMs);
        }
    }

    private static int findLineIndex(List<LrcLine> lines, long posMs) {
        int lo = 0;
        int hi = lines.size() - 1;
        int ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= posMs) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    private static void showFallback(TrackInfo track, LyricsSettings s) {
        String fb = MediaTracker.formatFallback(track, s);
        if (fb != null && !fb.isEmpty()) {
            LyricsState.setActive(true, fb);
        } else {
            LyricsState.setActive(false, "");
        }
    }

    private static Context resolveContext() {
        View bar = LyricsState.getBar();
        if (bar != null && bar.getContext() != null) {
            return bar.getContext().getApplicationContext();
        }
        return AndroidAppHelper.currentApplication();
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
