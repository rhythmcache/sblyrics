package io.github.rhythmcache.sblyrics;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.lang.ref.WeakReference;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Process-wide (SystemUI) state shared by the hooks.
 *
 * <p>All mutating calls are posted to the main thread; hook callbacks only read the volatile
 * fields, so no lock is needed.</p>
 */
final class LyricsState {

    private static final String LOG = "SBLyrics: ";
    private static final float FALLBACK_TEXT_SIZE_SP = 13f;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadLocal<Boolean> INTERNAL_CLOCK_VIS_CHANGE = new ThreadLocal<>();

    private static WeakReference<View> lyricsContainer = new WeakReference<>(null);
    private static WeakReference<ImageView> iconView = new WeakReference<>(null);
    private static WeakReference<TextView> lyricsView = new WeakReference<>(null);
    private static WeakReference<View> clockView = new WeakReference<>(null);
    private static WeakReference<View> notifIconArea = new WeakReference<>(null);
    private static WeakReference<View> barView = new WeakReference<>(null);
    private static WeakReference<Runnable> widthRefreshCallback = new WeakReference<>(null);

    private static volatile LyricsSettings settings = LyricsSettings.DEFAULT;
    private static volatile boolean active;
    private static volatile String currentText = "";
    private static volatile long currentLineDurationMs = 0L;
    private static volatile boolean initialized;
    private static ObjectAnimator scrollAnimator;
    private static Runnable pendingScrollStart;

    /** Last visibility SystemUI asked for on the clock, captured before we override it. */
    private static volatile int lastClockVisibility = View.VISIBLE;
    /** Last animate flag SystemUI passed along with that visibility. */
    private static volatile boolean lastClockAnimate;

    private static int lastNotifVisibility = -1;

    private LyricsState() {
    }

    static void register(View container, ImageView icon, TextView lyrics,
                         View clock, View notifArea, Runnable widthRefresh) {
        lyricsContainer = new WeakReference<>(container);
        iconView = new WeakReference<>(icon);
        lyricsView = new WeakReference<>(lyrics);
        clockView = new WeakReference<>(clock);
        notifIconArea = new WeakReference<>(notifArea);
        widthRefreshCallback = new WeakReference<>(widthRefresh);
        lastNotifVisibility = -1;
        log("state registered: lyrics=" + (lyrics != null)
                + ", clock=" + (clock != null)
                + ", notifIcons=" + (notifArea != null)
                + ", hideNotifIcons=" + settings.hideNotifIcons);
        applyAppearance();
    }

    static void registerBar(View bar) {
        barView = new WeakReference<>(bar);
    }

    static View getBar() {
        return barView.get();
    }

    static TextView getLyrics() {
        return lyricsView.get();
    }

    static View getClock() {
        return clockView.get();
    }

    static LyricsSettings getSettings() {
        return settings;
    }

    static boolean isActive() {
        return active;
    }

    static boolean isEffectiveActive() {
        return active && settings.enabled;
    }

    static boolean hasInitialized() {
        return initialized;
    }

    static void setLastClockState(int visibility, boolean animate) {
        lastClockVisibility = visibility;
        lastClockAnimate = animate;
    }

    static boolean isInternalClockVisChange() {
        return Boolean.TRUE.equals(INTERNAL_CLOCK_VIS_CHANGE.get());
    }

    static void forceClockGone(View clock) {
        setClockVisibilityInternal(clock, View.GONE);
    }

    private static void setClockVisibilityInternal(View clock, int visibility) {
        if (clock == null) return;
        INTERNAL_CLOCK_VIS_CHANGE.set(Boolean.TRUE);
        try {
            clock.setVisibility(visibility);
        } finally {
            INTERNAL_CLOCK_VIS_CHANGE.remove();
        }
    }

    static void updateSettings(final LyricsSettings newSettings) {
        if (newSettings == null) return;
        settings = newSettings;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    applyAppearance();
                    apply(active, currentText, currentLineDurationMs);
                    LyricsEngine.onSettingsChanged(newSettings);
                    Runnable refresh = widthRefreshCallback.get();
                    if (refresh != null) refresh.run();
                } catch (Throwable t) {
                    log("updateSettings failed: " + t);
                    XposedBridge.log(t);
                }
            }
        });
    }

    /**
     * Activate ({@code activate == true}) or deactivate the lyrics. Runs on the main thread.
     */
    static void setActive(final boolean activate, final String text) {
        setActive(activate, text, 0L);
    }

    /**
     * Activate ({@code activate == true}) or deactivate the lyrics, optionally providing
     * {@code lineDurationMs} so overflowing lines scroll to finish within that window.
     */
    static void setActive(final boolean activate, final String text, final long lineDurationMs) {
        initialized = true;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    apply(activate, text, lineDurationMs);
                } catch (Throwable t) {
                    log("setActive failed: " + t);
                    XposedBridge.log(t);
                }
            }
        });
    }

    /** Re-applies the current active/inactive state after a bar re-inflation. */
    static void reapplyCurrent() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    applyAppearance();
                    apply(active, currentText, currentLineDurationMs);
                } catch (Throwable t) {
                    log("reapplyCurrent failed: " + t);
                    XposedBridge.log(t);
                }
            }
        });
    }

    private static void apply(boolean activate, String text, long lineDurationMs) {
        active = activate;
        currentText = text == null ? "" : text;
        currentLineDurationMs = lineDurationMs;

        LyricsSettings s = settings;
        boolean effective = activate && s.enabled;

        TextView lyrics = lyricsView.get();
        View container = lyricsContainer.get();
        View clock = clockView.get();

        if (effective) {
            if (container != null && container.getVisibility() != lastClockVisibility) {
                container.setVisibility(lastClockVisibility);
            }
            if (lyrics != null) {
                CharSequence prev = lyrics.getText();
                boolean textChanged = prev == null || !currentText.equals(prev.toString());
                boolean wasVisible = container != null
                        && container.getVisibility() == View.VISIBLE
                        && prev != null && prev.length() > 0;
                if (textChanged) {
                    cancelScroll(lyrics);
                    applyLineTextWithAnimation(lyrics, currentText, s.lineAnimation, wasVisible);
                    configureLineScroll(lyrics, currentText, s, lineDurationMs);
                }
            }
            if (clock != null) {
                setClockVisibilityInternal(clock, s.hideClock ? View.GONE : lastClockVisibility);
            }
        } else {
            if (lyrics != null) {
                cancelScroll(lyrics);
                lyrics.setText("");
            }
            if (container != null) {
                container.setVisibility(View.GONE);
            }
            if (clock != null) {
                setClockVisibilityInternal(clock, lastClockVisibility);
            }
        }

        applyNotificationIconArea(effective && s.hideNotifIcons);

        log("active=" + effective
                + (effective ? ", textLength=" + currentText.length() : "")
                + ", lastClockVisibility=" + visibilityName(lastClockVisibility)
                + ", lastClockAnimate=" + lastClockAnimate);
    }

    private static void applyNotificationIconArea(boolean hide) {
        View area = notifIconArea.get();
        if (area == null) return;

        if (hide) {
            if (area.getVisibility() != View.GONE) {
                lastNotifVisibility = area.getVisibility();
                area.setVisibility(View.GONE);
                log("notification icon area GONE (was " + visibilityName(lastNotifVisibility) + ")");
            }
        } else if (lastNotifVisibility != -1) {
            area.setVisibility(lastNotifVisibility);
            log("notification icon area restored to " + visibilityName(lastNotifVisibility));
            lastNotifVisibility = -1;
        }
    }

    /** Applies typography, padding, gravity, marquee, and tint from {@link #settings}. */
    static void applyAppearance() {
        TextView lyrics = lyricsView.get();
        if (lyrics == null) return;
        View clock = clockView.get();
        LyricsSettings s = settings;
        Context ctx = lyrics.getContext();

        // Text size: 0 = match clock
        if (s.textSizeSp == 0 && clock instanceof TextView) {
            lyrics.setTextSize(TypedValue.COMPLEX_UNIT_PX, ((TextView) clock).getTextSize());
        } else {
            float sp = s.textSizeSp > 0 ? s.textSizeSp : FALLBACK_TEXT_SIZE_SP;
            lyrics.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        }

        // Font family + bold/italic
        int style = Typeface.NORMAL;
        if (s.fontBold && s.fontItalic) style = Typeface.BOLD_ITALIC;
        else if (s.fontBold) style = Typeface.BOLD;
        else if (s.fontItalic) style = Typeface.ITALIC;

        Typeface tf = null;
        if (!s.customFontName.isEmpty() && ctx != null) {
            Context appCtx = ctx.getApplicationContext();
            File baseDir = (appCtx != null ? appCtx : ctx).getCacheDir();
            File fontFile = baseDir == null ? null
                    : new File(baseDir, SettingsClient.CACHED_FONT_NAME);
            if (fontFile != null && fontFile.isFile()) {
                try {
                    Typeface baseTf = Typeface.createFromFile(fontFile);
                    tf = Typeface.create(baseTf, style);
                } catch (Throwable t) {
                    log("custom font load failed: " + t);
                }
            }
        }
        if (tf == null) {
            if ("default".equals(s.fontFamily)) {
                tf = Typeface.create(Typeface.DEFAULT, style);
            } else {
                tf = Typeface.create(s.fontFamily, style);
            }
        }
        lyrics.setTypeface(tf);

        // Gravity
        lyrics.setGravity(s.isCenterGravity()
                ? Gravity.CENTER
                : (Gravity.START | Gravity.CENTER_VERTICAL));

        // Padding
        int startPx = dp(ctx, s.paddingStartDp);
        int endPx = dp(ctx, s.paddingEndDp);
        lyrics.setPaddingRelative(startPx, 0, endPx, 0);

        // Marquee mode
        if (s.isMarqueeAlways()) {
            if (currentLineDurationMs <= 0L) {
                lyrics.setEllipsize(TextUtils.TruncateAt.MARQUEE);
                lyrics.setMarqueeRepeatLimit(-1);
                lyrics.setHorizontallyScrolling(true);
                lyrics.setSelected(true);
            }
        } else {
            cancelScroll(lyrics);
            lyrics.setEllipsize(TextUtils.TruncateAt.END);
            lyrics.setHorizontallyScrolling(false);
            lyrics.setSelected(false);
        }

        ImageView icon = iconView.get();
        if (icon != null) {
            icon.setVisibility(s.showMusicIcon ? View.VISIBLE : View.GONE);
        }

        syncTextColorFromClock();
    }

    /** Used by the adjustVisibility hook to make the lyrics follow the clock's state. */
    static void applyLyricsVisibility(int visibility) {
        View container = lyricsContainer.get();
        if (container != null) {
            container.setVisibility(visibility);
            return;
        }
        TextView lyrics = lyricsView.get();
        if (lyrics != null) lyrics.setVisibility(visibility);
    }

    /** Copies the clock's current text colour (or custom color) + alpha onto the lyrics view. */
    static void syncTextColorFromClock() {
        TextView lyrics = lyricsView.get();
        if (lyrics == null) return;
        LyricsSettings s = settings;

        int baseColor;
        if (s.isCustomColor()) {
            baseColor = s.customColor;
        } else {
            View clock = clockView.get();
            baseColor = (clock instanceof TextView)
                    ? ((TextView) clock).getCurrentTextColor()
                    : Color.WHITE;
        }

        int baseAlpha = Color.alpha(baseColor);
        int scaledAlpha = Math.round((baseAlpha * s.textAlpha) / 100f);
        int finalColor = Color.argb(
                Math.max(0, Math.min(255, scaledAlpha)),
                Color.red(baseColor),
                Color.green(baseColor),
                Color.blue(baseColor));
        lyrics.setTextColor(finalColor);

        ImageView icon = iconView.get();
        if (icon != null && icon.getDrawable() instanceof MusicNoteDrawable) {
            ((MusicNoteDrawable) icon.getDrawable()).setColor(finalColor);
        }
    }

    private static void cancelScroll(TextView lyrics) {
        if (pendingScrollStart != null) {
            lyrics.removeCallbacks(pendingScrollStart);
            pendingScrollStart = null;
        }
        if (scrollAnimator != null) {
            scrollAnimator.cancel();
            scrollAnimator = null;
        }
        lyrics.setScrollX(0);
    }

    private static void configureLineScroll(
            final TextView lyrics, final String text, LyricsSettings s, final long lineDurationMs) {
        if (!s.isMarqueeAlways()) {
            lyrics.setEllipsize(TextUtils.TruncateAt.END);
            lyrics.setHorizontallyScrolling(false);
            lyrics.setSelected(false);
            return;
        }

        if (lineDurationMs <= 0L) {
            lyrics.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            lyrics.setMarqueeRepeatLimit(-1);
            lyrics.setHorizontallyScrolling(true);
            lyrics.setSelected(true);
            return;
        }

        lyrics.setEllipsize(null);
        lyrics.setHorizontallyScrolling(true);
        lyrics.setSelected(false);

        pendingScrollStart = new Runnable() {
            @Override
            public void run() {
                pendingScrollStart = null;
                if (!isEffectiveActive()) return;
                int avail = lyrics.getWidth() - lyrics.getPaddingStart() - lyrics.getPaddingEnd();
                if (avail <= 0) {
                    avail = lyrics.getMaxWidth() - lyrics.getPaddingStart() - lyrics.getPaddingEnd();
                }
                if (avail <= 0) return;

                float textWidth = lyrics.getPaint().measureText(text);
                int overflow = Math.round(textWidth - avail);
                if (overflow <= 0) {
                    lyrics.setScrollX(0);
                    return;
                }

                long startDelay = Math.min(350L, lineDurationMs / 6L);
                long endBuffer = Math.min(350L, lineDurationMs / 6L);
                long scrollMs = Math.max(400L, lineDurationMs - startDelay - endBuffer);
                // Cap maximum scroll duration (min ~30dp/s) so long instrumental gaps don't crawl.
                float density = lyrics.getResources().getDisplayMetrics().density;
                float minSpeedPxPerMs = Math.max(0.01f, (30f * density) / 1000f);
                long maxScrollMs = Math.max(1000L, Math.round(overflow / minSpeedPxPerMs));
                scrollMs = Math.min(scrollMs, maxScrollMs);

                scrollAnimator = ObjectAnimator.ofInt(lyrics, "scrollX", 0, overflow);
                scrollAnimator.setDuration(scrollMs);
                scrollAnimator.setStartDelay(startDelay);
                scrollAnimator.setInterpolator(new LinearInterpolator());
                scrollAnimator.start();
            }
        };
        lyrics.post(pendingScrollStart);
    }

    private static void applyLineTextWithAnimation(
            TextView lyrics, String text, String animMode, boolean animate) {
        lyrics.animate().cancel();
        lyrics.setAlpha(1f);
        lyrics.setTranslationY(0f);

        if (!animate || SettingsKeys.ANIM_NONE.equals(animMode)) {
            lyrics.setText(text);
            return;
        }

        if (SettingsKeys.ANIM_FADE.equals(animMode)) {
            lyrics.setAlpha(0f);
            lyrics.setText(text);
            lyrics.animate().alpha(1f).setDuration(180L).start();
        } else if (SettingsKeys.ANIM_SLIDE.equals(animMode)) {
            float offset = dp(lyrics.getContext(), 8);
            lyrics.setAlpha(0f);
            lyrics.setTranslationY(offset);
            lyrics.setText(text);
            lyrics.animate().alpha(1f).translationY(0f).setDuration(180L).start();
        } else {
            lyrics.setText(text);
        }
    }

    private static int dp(Context context, int value) {
        if (value <= 0 || context == null) return 0;
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    // --- VisibilityModel reflection (field or getter, whichever the build has) ---

    static int readVisibility(Object model) {
        if (model == null) return View.VISIBLE;
        try {
            return XposedHelpers.getIntField(model, "visibility");
        } catch (Throwable ignored) {
            // fall through to getters
        }
        try {
            Object value = XposedHelpers.callMethod(model, "getVisibility");
            if (value instanceof Integer) return (Integer) value;
        } catch (Throwable ignored) {
            // fall through
        }
        try {
            Object value = XposedHelpers.callMethod(model, "visibility");
            if (value instanceof Integer) return (Integer) value;
        } catch (Throwable ignored) {
            // fall through
        }
        log("readVisibility: no int field/getter on " + model.getClass().getName()
                + ", assuming VISIBLE (fields: " + fieldsOf(model) + ")");
        return View.VISIBLE;
    }

    static boolean readAnimate(Object model) {
        if (model == null) return false;
        try {
            return XposedHelpers.getBooleanField(model, "shouldAnimateChange");
        } catch (Throwable ignored) {
            // fall through to getters
        }
        String[] candidates = {"getShouldAnimateChange", "shouldAnimateChange"};
        for (String name : candidates) {
            try {
                Object value = XposedHelpers.callMethod(model, name);
                if (value instanceof Boolean) return (Boolean) value;
            } catch (Throwable ignored) {
                // try the next one
            }
        }
        log("readAnimate: no boolean field/getter on " + model.getClass().getName()
                + ", assuming false (fields: " + fieldsOf(model) + ")");
        return false;
    }

    private static String fieldsOf(Object model) {
        try {
            java.lang.reflect.Field[] fields = model.getClass().getDeclaredFields();
            StringBuilder sb = new StringBuilder();
            for (java.lang.reflect.Field f : fields) {
                if (sb.length() > 0) sb.append(',');
                sb.append(f.getName()).append(':').append(f.getType().getSimpleName());
            }
            return sb.toString();
        } catch (Throwable t) {
            return "<unavailable: " + t + ">";
        }
    }

    static String visibilityName(int visibility) {
        switch (visibility) {
            case View.VISIBLE:
                return "VISIBLE";
            case View.INVISIBLE:
                return "INVISIBLE";
            case View.GONE:
                return "GONE";
            default:
                return Integer.toString(visibility);
        }
    }

    private static void log(String message) {
        XposedBridge.log(LOG + message);
    }
}
