package io.github.rhythmcache.sblyrics;

/**
 * Shared preference keys, default values, and IPC constants used by both the Xposed hook
 * and the settings application.
 */
public final class SettingsKeys {

    public static final String AUTHORITY = "io.github.rhythmcache.sblyrics.settings";
    public static final String SETTINGS_URI = "content://" + AUTHORITY + "/settings";
    public static final String CUSTOM_FONT_URI = "content://" + AUTHORITY + "/custom_font";

    public static final String METHOD_GET = "get";
    public static final String METHOD_CLEAR_CACHE = "clear_cache_request";
    public static final String METHOD_PING = "ping";

    // Keys
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_COLOR_MODE = "color_mode";
    public static final String KEY_CUSTOM_COLOR = "custom_color";
    public static final String KEY_TEXT_ALPHA = "text_alpha";
    public static final String KEY_TEXT_SIZE_SP = "text_size_sp";
    public static final String KEY_FONT_FAMILY = "font_family";
    public static final String KEY_FONT_BOLD = "font_bold";
    public static final String KEY_FONT_ITALIC = "font_italic";
    public static final String KEY_GRAVITY = "gravity";
    public static final String KEY_WIDTH_MODE = "width_mode";
    public static final String KEY_WIDTH_PERCENT = "width_percent";
    public static final String KEY_PADDING_START_DP = "padding_start_dp";
    public static final String KEY_PADDING_END_DP = "padding_end_dp";
    public static final String KEY_HIDE_CLOCK = "hide_clock";
    public static final String KEY_HIDE_NOTIF_ICONS = "hide_notif_icons";
    public static final String KEY_SHOW_MUSIC_ICON = "show_music_icon";
    public static final String KEY_MARQUEE = "marquee";
    public static final String KEY_LINE_ANIMATION = "line_animation";
    public static final String KEY_EMPTY_LINE_CHAR = "empty_line_char";
    public static final String KEY_FALLBACK = "fallback";
    public static final String KEY_SYNC_OFFSET_MS = "sync_offset_ms";
    public static final String KEY_LYRICS_ENABLED = "lyrics_enabled";
    public static final String KEY_PREFER_SYNCED = "prefer_synced";
    public static final String KEY_NETWORK_TIMEOUT_S = "network_timeout_s";
    public static final String KEY_APP_FILTER_MODE = "app_filter_mode";
    public static final String KEY_APP_FILTER_PACKAGES = "app_filter_packages";
    public static final String KEY_CLEAR_CACHE_COUNTER = "clear_cache_counter";
    public static final String KEY_CUSTOM_FONT_NAME = "custom_font_name";
    public static final String KEY_CUSTOM_FONT_VERSION = "custom_font_version";
    public static final String KEY_HIDE_LAUNCHER_ICON = "hide_launcher_icon";

    // Enum-like option values
    public static final String COLOR_MODE_FOLLOW = "follow";
    public static final String COLOR_MODE_CUSTOM = "custom";

    public static final String GRAVITY_START = "start";
    public static final String GRAVITY_CENTER = "center";

    public static final String WIDTH_MODE_AUTO = "auto";
    public static final String WIDTH_MODE_PERCENT = "percent";

    public static final String MARQUEE_ALWAYS = "always";
    public static final String MARQUEE_STATIC = "static";

    public static final String ANIM_NONE = "none";
    public static final String ANIM_FADE = "fade";
    public static final String ANIM_SLIDE = "slide";

    public static final String FALLBACK_ARTIST_TITLE = "artist_title";
    public static final String FALLBACK_HIDE = "hide";
    public static final String FALLBACK_NOTHING = "nothing";

    public static final String FILTER_MODE_BLOCKLIST = "blocklist";
    public static final String FILTER_MODE_ALLOWLIST = "allowlist";

    // Defaults
    public static final boolean DEFAULT_ENABLED = true;
    public static final String DEFAULT_COLOR_MODE = COLOR_MODE_FOLLOW;
    public static final int DEFAULT_CUSTOM_COLOR = 0xFFFFFFFF;
    public static final int DEFAULT_TEXT_ALPHA = 100;
    public static final int DEFAULT_TEXT_SIZE_SP = 0; // 0 = match clock
    public static final String DEFAULT_FONT_FAMILY = "default";
    public static final boolean DEFAULT_FONT_BOLD = false;
    public static final boolean DEFAULT_FONT_ITALIC = false;
    public static final String DEFAULT_GRAVITY = GRAVITY_START;
    public static final String DEFAULT_WIDTH_MODE = WIDTH_MODE_AUTO;
    public static final int DEFAULT_WIDTH_PERCENT = 45;
    public static final int DEFAULT_PADDING_START_DP = 0;
    public static final int DEFAULT_PADDING_END_DP = 0;
    public static final boolean DEFAULT_HIDE_CLOCK = true;
    public static final boolean DEFAULT_HIDE_NOTIF_ICONS = false;
    public static final boolean DEFAULT_SHOW_MUSIC_ICON = true;
    public static final String DEFAULT_MARQUEE = MARQUEE_ALWAYS;
    public static final String DEFAULT_LINE_ANIMATION = ANIM_NONE;
    public static final String DEFAULT_EMPTY_LINE_CHAR = "\u266A";
    public static final String DEFAULT_FALLBACK = FALLBACK_ARTIST_TITLE;
    public static final int DEFAULT_SYNC_OFFSET_MS = 0;
    public static final boolean DEFAULT_LYRICS_ENABLED = true;
    public static final boolean DEFAULT_PREFER_SYNCED = true;
    public static final int DEFAULT_NETWORK_TIMEOUT_S = 8;
    public static final String DEFAULT_APP_FILTER_MODE = FILTER_MODE_BLOCKLIST;

    private SettingsKeys() {
    }
}
