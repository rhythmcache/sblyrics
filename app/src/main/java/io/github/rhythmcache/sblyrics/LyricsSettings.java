package io.github.rhythmcache.sblyrics;

import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Immutable settings snapshot used by the SystemUI hook side.
 */
public final class LyricsSettings {

    public static final LyricsSettings DEFAULT = new LyricsSettings(
            SettingsKeys.DEFAULT_ENABLED,
            SettingsKeys.DEFAULT_COLOR_MODE,
            SettingsKeys.DEFAULT_CUSTOM_COLOR,
            SettingsKeys.DEFAULT_TEXT_ALPHA,
            SettingsKeys.DEFAULT_TEXT_SIZE_SP,
            SettingsKeys.DEFAULT_FONT_FAMILY,
            SettingsKeys.DEFAULT_FONT_BOLD,
            SettingsKeys.DEFAULT_FONT_ITALIC,
            SettingsKeys.DEFAULT_GRAVITY,
            SettingsKeys.DEFAULT_WIDTH_MODE,
            SettingsKeys.DEFAULT_WIDTH_PERCENT,
            SettingsKeys.DEFAULT_PADDING_START_DP,
            SettingsKeys.DEFAULT_PADDING_END_DP,
            SettingsKeys.DEFAULT_HIDE_CLOCK,
            SettingsKeys.DEFAULT_HIDE_NOTIF_ICONS,
            SettingsKeys.DEFAULT_SHOW_MUSIC_ICON,
            SettingsKeys.DEFAULT_MARQUEE,
            SettingsKeys.DEFAULT_LINE_ANIMATION,
            SettingsKeys.DEFAULT_EMPTY_LINE_CHAR,
            SettingsKeys.DEFAULT_FALLBACK,
            SettingsKeys.DEFAULT_SYNC_OFFSET_MS,
            SettingsKeys.DEFAULT_LYRICS_ENABLED,
            SettingsKeys.DEFAULT_PREFER_SYNCED,
            SettingsKeys.DEFAULT_NETWORK_TIMEOUT_S,
            SettingsKeys.DEFAULT_APP_FILTER_MODE,
            Collections.<String>emptySet(),
            0,
            "",
            0L
    );

    public final boolean enabled;
    public final String colorMode;
    public final int customColor;
    public final int textAlpha;
    public final int textSizeSp;
    public final String fontFamily;
    public final boolean fontBold;
    public final boolean fontItalic;
    public final String gravity;
    public final String widthMode;
    public final int widthPercent;
    public final int paddingStartDp;
    public final int paddingEndDp;
    public final boolean hideClock;
    public final boolean hideNotifIcons;
    public final boolean showMusicIcon;
    public final String marquee;
    public final String lineAnimation;
    public final String emptyLineChar;
    public final String fallback;
    public final int syncOffsetMs;
    public final boolean lyricsEnabled;
    public final boolean preferSynced;
    public final int networkTimeoutS;
    public final String appFilterMode;
    public final Set<String> appFilterPackages;
    public final int clearCacheCounter;
    public final String customFontName;
    public final long customFontVersion;

    public LyricsSettings(
            boolean enabled,
            String colorMode,
            int customColor,
            int textAlpha,
            int textSizeSp,
            String fontFamily,
            boolean fontBold,
            boolean fontItalic,
            String gravity,
            String widthMode,
            int widthPercent,
            int paddingStartDp,
            int paddingEndDp,
            boolean hideClock,
            boolean hideNotifIcons,
            boolean showMusicIcon,
            String marquee,
            String lineAnimation,
            String emptyLineChar,
            String fallback,
            int syncOffsetMs,
            boolean lyricsEnabled,
            boolean preferSynced,
            int networkTimeoutS,
            String appFilterMode,
            Set<String> appFilterPackages,
            int clearCacheCounter,
            String customFontName,
            long customFontVersion) {
        this.enabled = enabled;
        this.colorMode = nonNull(colorMode, SettingsKeys.DEFAULT_COLOR_MODE);
        this.customColor = customColor;
        this.textAlpha = clamp(textAlpha, 0, 100);
        this.textSizeSp = textSizeSp <= 0 ? 0 : clamp(textSizeSp, 8, 20);
        this.fontFamily = nonNull(fontFamily, SettingsKeys.DEFAULT_FONT_FAMILY);
        this.fontBold = fontBold;
        this.fontItalic = fontItalic;
        this.gravity = nonNull(gravity, SettingsKeys.DEFAULT_GRAVITY);
        this.widthMode = nonNull(widthMode, SettingsKeys.DEFAULT_WIDTH_MODE);
        this.widthPercent = clamp(widthPercent, 20, 70);
        this.paddingStartDp = clamp(paddingStartDp, 0, 24);
        this.paddingEndDp = clamp(paddingEndDp, 0, 24);
        this.hideClock = hideClock;
        this.hideNotifIcons = hideNotifIcons;
        this.showMusicIcon = showMusicIcon;
        this.marquee = nonNull(marquee, SettingsKeys.DEFAULT_MARQUEE);
        this.lineAnimation = nonNull(lineAnimation, SettingsKeys.DEFAULT_LINE_ANIMATION);
        this.emptyLineChar = emptyLineChar == null ? SettingsKeys.DEFAULT_EMPTY_LINE_CHAR : emptyLineChar;
        this.fallback = nonNull(fallback, SettingsKeys.DEFAULT_FALLBACK);
        this.syncOffsetMs = clamp(syncOffsetMs, -2000, 2000);
        this.lyricsEnabled = lyricsEnabled;
        this.preferSynced = preferSynced;
        this.networkTimeoutS = clamp(networkTimeoutS, 3, 15);
        this.appFilterMode = nonNull(appFilterMode, SettingsKeys.DEFAULT_APP_FILTER_MODE);
        this.appFilterPackages = appFilterPackages == null
                ? Collections.<String>emptySet()
                : Collections.unmodifiableSet(new HashSet<>(appFilterPackages));
        this.clearCacheCounter = clearCacheCounter;
        this.customFontName = customFontName == null ? "" : customFontName;
        this.customFontVersion = customFontVersion;
    }

    public boolean isMarqueeAlways() {
        return !SettingsKeys.MARQUEE_STATIC.equals(marquee);
    }

    public boolean isCustomColor() {
        return SettingsKeys.COLOR_MODE_CUSTOM.equals(colorMode);
    }

    public boolean isCenterGravity() {
        return SettingsKeys.GRAVITY_CENTER.equals(gravity);
    }

    public boolean isPercentWidth() {
        return SettingsKeys.WIDTH_MODE_PERCENT.equals(widthMode);
    }

    public static LyricsSettings fromBundle(Bundle b) {
        if (b == null) return DEFAULT;
        ArrayList<String> pkgs = b.getStringArrayList(SettingsKeys.KEY_APP_FILTER_PACKAGES);
        Set<String> pkgSet = pkgs == null ? Collections.<String>emptySet() : new HashSet<>(pkgs);
        return new LyricsSettings(
                b.getBoolean(SettingsKeys.KEY_ENABLED, SettingsKeys.DEFAULT_ENABLED),
                b.getString(SettingsKeys.KEY_COLOR_MODE, SettingsKeys.DEFAULT_COLOR_MODE),
                b.getInt(SettingsKeys.KEY_CUSTOM_COLOR, SettingsKeys.DEFAULT_CUSTOM_COLOR),
                b.getInt(SettingsKeys.KEY_TEXT_ALPHA, SettingsKeys.DEFAULT_TEXT_ALPHA),
                b.getInt(SettingsKeys.KEY_TEXT_SIZE_SP, SettingsKeys.DEFAULT_TEXT_SIZE_SP),
                b.getString(SettingsKeys.KEY_FONT_FAMILY, SettingsKeys.DEFAULT_FONT_FAMILY),
                b.getBoolean(SettingsKeys.KEY_FONT_BOLD, SettingsKeys.DEFAULT_FONT_BOLD),
                b.getBoolean(SettingsKeys.KEY_FONT_ITALIC, SettingsKeys.DEFAULT_FONT_ITALIC),
                b.getString(SettingsKeys.KEY_GRAVITY, SettingsKeys.DEFAULT_GRAVITY),
                b.getString(SettingsKeys.KEY_WIDTH_MODE, SettingsKeys.DEFAULT_WIDTH_MODE),
                b.getInt(SettingsKeys.KEY_WIDTH_PERCENT, SettingsKeys.DEFAULT_WIDTH_PERCENT),
                b.getInt(SettingsKeys.KEY_PADDING_START_DP, SettingsKeys.DEFAULT_PADDING_START_DP),
                b.getInt(SettingsKeys.KEY_PADDING_END_DP, SettingsKeys.DEFAULT_PADDING_END_DP),
                b.getBoolean(SettingsKeys.KEY_HIDE_CLOCK, SettingsKeys.DEFAULT_HIDE_CLOCK),
                b.getBoolean(SettingsKeys.KEY_HIDE_NOTIF_ICONS, SettingsKeys.DEFAULT_HIDE_NOTIF_ICONS),
                b.getBoolean(SettingsKeys.KEY_SHOW_MUSIC_ICON, SettingsKeys.DEFAULT_SHOW_MUSIC_ICON),
                b.getString(SettingsKeys.KEY_MARQUEE, SettingsKeys.DEFAULT_MARQUEE),
                b.getString(SettingsKeys.KEY_LINE_ANIMATION, SettingsKeys.DEFAULT_LINE_ANIMATION),
                b.getString(SettingsKeys.KEY_EMPTY_LINE_CHAR, SettingsKeys.DEFAULT_EMPTY_LINE_CHAR),
                b.getString(SettingsKeys.KEY_FALLBACK, SettingsKeys.DEFAULT_FALLBACK),
                b.getInt(SettingsKeys.KEY_SYNC_OFFSET_MS, SettingsKeys.DEFAULT_SYNC_OFFSET_MS),
                b.getBoolean(SettingsKeys.KEY_LYRICS_ENABLED, SettingsKeys.DEFAULT_LYRICS_ENABLED),
                b.getBoolean(SettingsKeys.KEY_PREFER_SYNCED, SettingsKeys.DEFAULT_PREFER_SYNCED),
                b.getInt(SettingsKeys.KEY_NETWORK_TIMEOUT_S, SettingsKeys.DEFAULT_NETWORK_TIMEOUT_S),
                b.getString(SettingsKeys.KEY_APP_FILTER_MODE, SettingsKeys.DEFAULT_APP_FILTER_MODE),
                pkgSet,
                b.getInt(SettingsKeys.KEY_CLEAR_CACHE_COUNTER, 0),
                b.getString(SettingsKeys.KEY_CUSTOM_FONT_NAME, ""),
                b.getLong(SettingsKeys.KEY_CUSTOM_FONT_VERSION, 0L)
        );
    }

    private static String nonNull(String s, String def) {
        return (s == null || s.isEmpty()) ? def : s;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
