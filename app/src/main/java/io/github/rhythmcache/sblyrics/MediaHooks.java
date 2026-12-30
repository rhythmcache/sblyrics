package io.github.rhythmcache.sblyrics;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Hooks SystemUI's media pipeline to observe the active track and playback state.
 *
 * <p>Primary (H4): {@code NotificationMediaManager$1} ({@link MediaController.Callback}).</p>
 * <p>Fallback (H5): {@code LegacyMediaDataFilterImpl#onMediaDataLoaded(String, String, MediaData)}.</p>
 */
public final class MediaHooks {

    private static final String LOG = "SBLyrics: ";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean SESSION_LISTENER_REGISTERED = new AtomicBoolean(false);
    private static final Map<MediaSession.Token, MediaController> OBSERVED_CONTROLLERS =
            new LinkedHashMap<>();
    private static final Map<MediaSession.Token, MediaController.Callback> REGISTERED_CALLBACKS =
            new HashMap<>();
    private static MediaSession.Token lastPlayingToken;

    private static final String NMM_CLASS = "com.android.systemui.media.NotificationMediaManager";
    private static final String LEGACY_FILTER_CLASS =
            "com.android.systemui.media.controls.domain.pipeline.LegacyMediaDataFilterImpl";
    private static final String MEDIA_DATA_CLASS =
            "com.android.systemui.media.controls.shared.model.MediaData";

    private MediaHooks() {
    }

    public static void install(ClassLoader cl) {
        if (installPrimaryH4(cl)) {
            return;
        }
        log("media: H4 unavailable, installing H5 fallback (" + LEGACY_FILTER_CLASS + ")");
        installFallbackH5(cl);
    }

    public static void checkActiveSessions(final Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        registerActiveSessionsListener(appCtx);
        queryActiveSessionsOnce(appCtx);
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!MediaTracker.isMediaDriving()) {
                    queryActiveSessionsOnce(appCtx);
                }
            }
        }, 1500L);
    }

    private static void registerActiveSessionsListener(Context appCtx) {
        if (!SESSION_LISTENER_REGISTERED.compareAndSet(false, true)) return;
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    appCtx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return;
            msm.addOnActiveSessionsChangedListener(
                    new MediaSessionManager.OnActiveSessionsChangedListener() {
                        @Override
                        public void onActiveSessionsChanged(List<MediaController> controllers) {
                            try {
                                handleActiveControllers(controllers);
                            } catch (Throwable t) {
                                log("onActiveSessionsChanged failed: " + t);
                            }
                        }
                    }, null, MAIN);
            log("registered MediaSessionManager.OnActiveSessionsChangedListener");
        } catch (Throwable t) {
            SESSION_LISTENER_REGISTERED.set(false);
            log("addOnActiveSessionsChangedListener failed: " + t);
        }
    }

    private static void queryActiveSessionsOnce(Context appCtx) {
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    appCtx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return;
            handleActiveControllers(msm.getActiveSessions(null));
        } catch (Throwable t) {
            log("checkActiveSessions failed: " + t);
        }
    }

    private static void handleActiveControllers(List<MediaController> controllers) {
        Map<MediaSession.Token, MediaController> next = new LinkedHashMap<>();
        if (controllers != null) {
            for (MediaController c : controllers) {
                if (c == null) continue;
                MediaSession.Token token = c.getSessionToken();
                if (token != null && !next.containsKey(token)) {
                    next.put(token, c);
                }
            }
        }

        // Unregister callbacks for sessions that disappeared.
        Iterator<Map.Entry<MediaSession.Token, MediaController.Callback>> it =
                REGISTERED_CALLBACKS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<MediaSession.Token, MediaController.Callback> entry = it.next();
            if (!next.containsKey(entry.getKey())) {
                MediaController old = OBSERVED_CONTROLLERS.get(entry.getKey());
                if (old != null) {
                    try {
                        old.unregisterCallback(entry.getValue());
                    } catch (Throwable ignored) {
                    }
                }
                it.remove();
            }
        }

        OBSERVED_CONTROLLERS.clear();
        OBSERVED_CONTROLLERS.putAll(next);

        // Register callbacks on all newly seen active controllers.
        for (Map.Entry<MediaSession.Token, MediaController> entry : OBSERVED_CONTROLLERS.entrySet()) {
            final MediaSession.Token token = entry.getKey();
            final MediaController controller = entry.getValue();
            if (!REGISTERED_CALLBACKS.containsKey(token)) {
                MediaController.Callback cb = new MediaController.Callback() {
                    @Override
                    public void onMetadataChanged(MediaMetadata metadata) {
                        try {
                            onControllerEvent(controller);
                        } catch (Throwable t) {
                            log("direct onMetadataChanged failed: " + t);
                        }
                    }

                    @Override
                    public void onPlaybackStateChanged(PlaybackState state) {
                        try {
                            onControllerEvent(controller);
                        } catch (Throwable t) {
                            log("direct onPlaybackStateChanged failed: " + t);
                        }
                    }

                    @Override
                    public void onSessionDestroyed() {
                        try {
                            OBSERVED_CONTROLLERS.remove(token);
                            REGISTERED_CALLBACKS.remove(token);
                            if (token.equals(lastPlayingToken)) {
                                lastPlayingToken = null;
                            }
                            pickBestAndDispatch(null);
                        } catch (Throwable t) {
                            log("direct onSessionDestroyed failed: " + t);
                        }
                    }
                };
                try {
                    controller.registerCallback(cb, MAIN);
                    REGISTERED_CALLBACKS.put(token, cb);
                } catch (Throwable t) {
                    log("registerCallback failed: " + t);
                }
            }
        }

        pickBestAndDispatch(null);
    }

    private static void onControllerEvent(MediaController source) {
        if (source != null && isControllerPlaying(source)) {
            pickBestAndDispatch(source);
        } else {
            pickBestAndDispatch(null);
        }
    }

    private static void pickBestAndDispatch(MediaController preferred) {
        LyricsSettings s = LyricsState.getSettings();
        MediaController chosen = null;

        if (preferred != null
                && isControllerPlaying(preferred)
                && MediaTracker.isPackageAllowed(preferred.getPackageName(), s)) {
            chosen = preferred;
            lastPlayingToken = preferred.getSessionToken();
        } else if (lastPlayingToken != null) {
            MediaController prev = OBSERVED_CONTROLLERS.get(lastPlayingToken);
            if (prev != null
                    && isControllerPlaying(prev)
                    && MediaTracker.isPackageAllowed(prev.getPackageName(), s)) {
                chosen = prev;
            }
        }

        if (chosen == null) {
            for (MediaController c : OBSERVED_CONTROLLERS.values()) {
                if (c != null
                        && isControllerPlaying(c)
                        && MediaTracker.isPackageAllowed(c.getPackageName(), s)) {
                    chosen = c;
                    lastPlayingToken = c.getSessionToken();
                    break;
                }
            }
        }

        if (chosen != null) {
            TrackInfo info = TrackInfo.fromMedia(
                    chosen.getPackageName(), chosen.getMetadata(), chosen.getPlaybackState());
            MediaTracker.onTrackUpdate(info);
        } else {
            lastPlayingToken = null;
            MediaTracker.onSessionCleared();
        }
    }

    private static boolean isControllerPlaying(MediaController c) {
        if (c == null) return false;
        PlaybackState pb = c.getPlaybackState();
        return pb != null && pb.getState() == PlaybackState.STATE_PLAYING;
    }

    // ------------------------------------------------------------------ H4: NotificationMediaManager$1

    private static boolean installPrimaryH4(ClassLoader cl) {
        Class<?> callbackClass = findCallbackClass(cl);
        if (callbackClass == null) {
            return false;
        }

        try {
            XC_MethodHook eventHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        readFromNmmCallback(param.thisObject);
                    } catch (Throwable t) {
                        log("H4 callback failed: " + t);
                        XposedBridge.log(t);
                    }
                }
            };

            XposedHelpers.findAndHookMethod(callbackClass, "onMetadataChanged",
                    MediaMetadata.class, eventHook);
            XposedHelpers.findAndHookMethod(callbackClass, "onPlaybackStateChanged",
                    PlaybackState.class, eventHook);
            try {
                XposedHelpers.findAndHookMethod(callbackClass, "onSessionDestroyed",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    MediaTracker.onSessionCleared();
                                } catch (Throwable t) {
                                    log("H4 onSessionDestroyed failed: " + t);
                                }
                            }
                        });
            } catch (Throwable ignored) {
                // Optional override
            }

            log("hooked H4: " + callbackClass.getName()
                    + " (onMetadataChanged, onPlaybackStateChanged)");
            hookNmmDispatch(cl);
            return true;
        } catch (Throwable t) {
            log("H4 hook failed on " + callbackClass.getName() + ": " + t);
            dumpMethods(callbackClass);
            return false;
        }
    }

    private static Class<?> findCallbackClass(ClassLoader cl) {
        try {
            Class<?> c1 = XposedHelpers.findClass(NMM_CLASS + "$1", cl);
            if (MediaController.Callback.class.isAssignableFrom(c1)) {
                return c1;
            }
            log("H4: " + c1.getName() + " is not a MediaController.Callback (super="
                    + c1.getSuperclass() + "); scanning $1..$10");
        } catch (Throwable t) {
            log("H4: " + NMM_CLASS + "$1 not found (" + t + "); scanning $1..$10");
        }

        for (int i = 1; i <= 10; i++) {
            try {
                Class<?> candidate = XposedHelpers.findClass(NMM_CLASS + "$" + i, cl);
                if (MediaController.Callback.class.isAssignableFrom(candidate)) {
                    log("H4: found MediaController.Callback at " + candidate.getName());
                    return candidate;
                }
            } catch (Throwable ignored) {
                // continue scan
            }
        }

        try {
            Class<?> nmm = XposedHelpers.findClass(NMM_CLASS, cl);
            dumpMethods(nmm);
        } catch (Throwable t) {
            log("H4: " + NMM_CLASS + " not found: " + t);
        }
        return null;
    }

    private static void hookNmmDispatch(ClassLoader cl) {
        try {
            Class<?> nmmClass = XposedHelpers.findClass(NMM_CLASS, cl);
            XposedHelpers.findAndHookMethod(nmmClass, "dispatchUpdateMediaMetaData",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                final Object nmm = param.thisObject;
                                readFromNmm(nmm);
                                // findAndUpdateMediaNotifications() sets mMediaController on a
                                // background executor right before/after dispatchUpdateMediaMetaData.
                                MAIN.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        try {
                                            readFromNmm(nmm);
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                }, 150L);
                            } catch (Throwable t) {
                                log("NMM dispatchUpdateMediaMetaData failed: " + t);
                            }
                        }
                    });
            log("hooked H4-aux: " + NMM_CLASS + "#dispatchUpdateMediaMetaData");
        } catch (Throwable t) {
            log("H4-aux dispatchUpdateMediaMetaData hook skipped: " + t);
        }
    }

    private static void readFromNmmCallback(Object callback) {
        if (callback == null) return;
        Object outer = XposedHelpers.getObjectField(callback, "this$0");
        readFromNmm(outer);
    }

    private static void readFromNmm(Object nmm) {
        if (nmm == null) return;
        Object controllerObj = XposedHelpers.getObjectField(nmm, "mMediaController");
        if (controllerObj instanceof MediaController) {
            MediaController c = (MediaController) controllerObj;
            if (isControllerPlaying(c)) {
                pickBestAndDispatch(c);
                return;
            }
        }
        pickBestAndDispatch(null);
    }

    // ------------------------------------------------------------------ H5: LegacyMediaDataFilterImpl

    private static void installFallbackH5(ClassLoader cl) {
        try {
            Class<?> filterClass = XposedHelpers.findClass(LEGACY_FILTER_CLASS, cl);
            Class<?> mediaDataClass = XposedHelpers.findClass(MEDIA_DATA_CLASS, cl);
            XposedHelpers.findAndHookMethod(
                    filterClass,
                    "onMediaDataLoaded",
                    String.class,
                    String.class,
                    mediaDataClass,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                handleMediaData(param.args[2]);
                            } catch (Throwable t) {
                                log("H5 onMediaDataLoaded failed: " + t);
                                XposedBridge.log(t);
                            }
                        }
                    });
            log("hooked H5: " + LEGACY_FILTER_CLASS + "#onMediaDataLoaded");
        } catch (Throwable t) {
            log("H5 fallback hook FAILED: " + t);
            try {
                dumpMethods(XposedHelpers.findClass(LEGACY_FILTER_CLASS, cl));
            } catch (Throwable ignored) {
            }
        }
    }

    private static void handleMediaData(Object data) {
        if (data == null) return;
        String pkg = readString(data, "packageName", "getPackageName");
        Object tokenObj = readObject(data, "token", "getToken");
        if (tokenObj instanceof MediaSession.Token) {
            Context ctx = resolveContext();
            if (ctx != null) {
                MediaController controller = new MediaController(ctx, (MediaSession.Token) tokenObj);
                TrackInfo info = TrackInfo.fromMedia(
                        pkg != null && !pkg.isEmpty() ? pkg : controller.getPackageName(),
                        controller.getMetadata(),
                        controller.getPlaybackState());
                MediaTracker.onTrackUpdate(info);
                return;
            }
        }

        String song = readString(data, "song", "getSong");
        String artist = readString(data, "artist", "getArtist");
        Boolean isPlaying = readBoolean(data, "isPlaying", "isPlaying");
        int state = Boolean.TRUE.equals(isPlaying)
                ? PlaybackState.STATE_PLAYING
                : PlaybackState.STATE_PAUSED;
        MediaTracker.onTrackUpdate(new TrackInfo(song, artist, "", 0L, pkg, state, 0L, 0L, 1.0f));
    }

    private static Context resolveContext() {
        View bar = LyricsState.getBar();
        if (bar != null && bar.getContext() != null) {
            return bar.getContext().getApplicationContext();
        }
        return AndroidAppHelper.currentApplication();
    }

    private static Object readObject(Object target, String field, String getter) {
        try {
            return XposedHelpers.getObjectField(target, field);
        } catch (Throwable ignored) {
        }
        try {
            return XposedHelpers.callMethod(target, getter);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String readString(Object target, String field, String getter) {
        Object o = readObject(target, field, getter);
        return o == null ? "" : o.toString();
    }

    private static Boolean readBoolean(Object target, String field, String getter) {
        Object o = readObject(target, field, getter);
        return o instanceof Boolean ? (Boolean) o : null;
    }

    private static void dumpMethods(Class<?> clazz) {
        try {
            Method[] methods = clazz.getDeclaredMethods();
            log("declared methods on " + clazz.getName() + ": " + methods.length);
            for (Method m : methods) {
                log("  " + m.getName() + "(" + m.getParameterCount() + " params)");
            }
        } catch (Throwable t) {
            log("dumpMethods failed: " + t);
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
