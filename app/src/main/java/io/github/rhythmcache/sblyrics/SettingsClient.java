package io.github.rhythmcache.sblyrics;

import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XposedBridge;

/**
 * Hook-side client that pulls settings from {@link SettingsProvider} off the main thread
 * and observes live changes via {@link ContentObserver}.
 */
final class SettingsClient {

    private static final String LOG = "SBLyrics: ";
    private static final String MODULE_VERSION = "1.2";
    private static final long[] RETRY_DELAYS_MS = {2000L, 4000L, 8000L, 16000L};

    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "sblyrics-settings-client");
                    t.setDaemon(true);
                    return t;
                }
            });

    static final String CACHED_FONT_NAME = "sblyrics_custom_font.ttf";
    private static volatile String lastSyncedFontName = "";
    private static volatile long lastSyncedFontVersion = -1L;

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static final AtomicBoolean OBSERVER_REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean HEARTBEAT_STARTED = new AtomicBoolean(false);

    private SettingsClient() {
    }

    static void init(Context context) {
        if (context == null || !INITIALIZED.compareAndSet(false, true)) return;
        final Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                registerObserver(appCtx);
                fetchWithRetry(appCtx, 0);
            }
        });
    }

    private static void registerObserver(final Context appCtx) {
        if (OBSERVER_REGISTERED.get()) return;
        try {
            Uri uri = Uri.parse(SettingsKeys.SETTINGS_URI);
            ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    EXECUTOR.execute(new Runnable() {
                        @Override
                        public void run() {
                            fetchOnce(appCtx);
                        }
                    });
                }
            };
            appCtx.getContentResolver().registerContentObserver(uri, false, observer);
            OBSERVER_REGISTERED.set(true);
            log("SettingsClient: ContentObserver registered");
        } catch (Throwable t) {
            log("SettingsClient: registerContentObserver failed: " + t);
        }
    }

    private static void fetchWithRetry(final Context appCtx, final int attempt) {
        if (fetchOnce(appCtx)) {
            startHeartbeat(appCtx);
            return;
        }
        if (attempt < RETRY_DELAYS_MS.length) {
            long delay = RETRY_DELAYS_MS[attempt];
            log("SettingsClient: provider unreachable, retrying in " + delay + "ms");
            EXECUTOR.schedule(new Runnable() {
                @Override
                public void run() {
                    if (!OBSERVER_REGISTERED.get()) {
                        registerObserver(appCtx);
                    }
                    fetchWithRetry(appCtx, attempt + 1);
                }
            }, delay, TimeUnit.MILLISECONDS);
        } else {
            log("SettingsClient: using built-in defaults (provider unreachable)");
        }
    }

    private static boolean fetchOnce(Context appCtx) {
        try {
            Uri uri = Uri.parse(SettingsKeys.SETTINGS_URI);
            Bundle b = appCtx.getContentResolver().call(
                    uri, SettingsKeys.METHOD_GET, null, null);
            if (b == null) return false;
            LyricsSettings parsed = LyricsSettings.fromBundle(b);
            syncCustomFont(appCtx, parsed.customFontName, parsed.customFontVersion);
            LyricsState.updateSettings(parsed);
            sendPing(appCtx);
            log("SettingsClient: loaded settings (enabled=" + parsed.enabled
                    + ", hideClock=" + parsed.hideClock + ")");
            return true;
        } catch (Throwable t) {
            log("SettingsClient: call(get) failed: " + t);
            return false;
        }
    }

    private static void syncCustomFont(Context appCtx, String fontName, long fontVersion) {
        File dest = new File(appCtx.getCacheDir(), CACHED_FONT_NAME);
        if (fontName == null || fontName.isEmpty()) {
            lastSyncedFontName = "";
            lastSyncedFontVersion = -1L;
            if (dest.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dest.delete();
            }
            return;
        }
        if (fontName.equals(lastSyncedFontName)
                && fontVersion == lastSyncedFontVersion
                && dest.isFile()) {
            return;
        }
        try (InputStream is = appCtx.getContentResolver().openInputStream(
                Uri.parse(SettingsKeys.CUSTOM_FONT_URI));
             FileOutputStream fos = new FileOutputStream(dest)) {
            if (is == null) return;
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            lastSyncedFontName = fontName;
            lastSyncedFontVersion = fontVersion;
            log("SettingsClient: synced custom font (" + fontName + ", v=" + fontVersion + ")");
        } catch (Throwable t) {
            log("SettingsClient: syncCustomFont failed: " + t);
        }
    }

    private static void startHeartbeat(final Context appCtx) {
        if (!HEARTBEAT_STARTED.compareAndSet(false, true)) return;
        EXECUTOR.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                sendPing(appCtx);
            }
        }, 0L, 5L, TimeUnit.MINUTES);
    }

    static void sendPing(final Context appCtx) {
        if (appCtx == null) return;
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Bundle extras = new Bundle();
                    extras.putString("version", MODULE_VERSION);
                    appCtx.getContentResolver().call(
                            Uri.parse(SettingsKeys.SETTINGS_URI),
                            SettingsKeys.METHOD_PING,
                            null,
                            extras);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
