package io.github.rhythmcache.sblyrics;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;

/**
 * Read-only exported ContentProvider exposing module settings to the SystemUI hook.
 */
public final class SettingsProvider extends ContentProvider {

    public static final String STATUS_PREFS = "sblyrics_status";
    public static final String KEY_PING_TS = "ping_ts";
    public static final String KEY_PING_VERSION = "ping_version";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null) return new Bundle();

        if (SettingsKeys.METHOD_GET.equals(method)) {
            return buildSettingsBundle(ctx);
        }

        if (SettingsKeys.METHOD_CLEAR_CACHE.equals(method)) {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
            int next = prefs.getInt(SettingsKeys.KEY_CLEAR_CACHE_COUNTER, 0) + 1;
            prefs.edit().putInt(SettingsKeys.KEY_CLEAR_CACHE_COUNTER, next).apply();
            ctx.getContentResolver().notifyChange(Uri.parse(SettingsKeys.SETTINGS_URI), null);
            Bundle res = new Bundle();
            res.putInt(SettingsKeys.KEY_CLEAR_CACHE_COUNTER, next);
            return res;
        }

        if (SettingsKeys.METHOD_PING.equals(method)) {
            String version = extras != null ? extras.getString("version", "") : "";
            SharedPreferences status = ctx.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE);
            status.edit()
                    .putLong(KEY_PING_TS, System.currentTimeMillis())
                    .putString(KEY_PING_VERSION, version)
                    .apply();
            return new Bundle();
        }

        throw new IllegalArgumentException("Unknown method: " + method);
    }

    public static Bundle buildSettingsBundle(Context ctx) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
        Bundle b = new Bundle();
        b.putBoolean(SettingsKeys.KEY_ENABLED,
                prefs.getBoolean(SettingsKeys.KEY_ENABLED, SettingsKeys.DEFAULT_ENABLED));
        b.putString(SettingsKeys.KEY_COLOR_MODE,
                prefs.getString(SettingsKeys.KEY_COLOR_MODE, SettingsKeys.DEFAULT_COLOR_MODE));
        b.putInt(SettingsKeys.KEY_CUSTOM_COLOR,
                prefs.getInt(SettingsKeys.KEY_CUSTOM_COLOR, SettingsKeys.DEFAULT_CUSTOM_COLOR));
        b.putInt(SettingsKeys.KEY_TEXT_ALPHA,
                prefs.getInt(SettingsKeys.KEY_TEXT_ALPHA, SettingsKeys.DEFAULT_TEXT_ALPHA));
        b.putInt(SettingsKeys.KEY_TEXT_SIZE_SP,
                prefs.getInt(SettingsKeys.KEY_TEXT_SIZE_SP, SettingsKeys.DEFAULT_TEXT_SIZE_SP));
        b.putString(SettingsKeys.KEY_FONT_FAMILY,
                prefs.getString(SettingsKeys.KEY_FONT_FAMILY, SettingsKeys.DEFAULT_FONT_FAMILY));
        b.putBoolean(SettingsKeys.KEY_FONT_BOLD,
                prefs.getBoolean(SettingsKeys.KEY_FONT_BOLD, SettingsKeys.DEFAULT_FONT_BOLD));
        b.putBoolean(SettingsKeys.KEY_FONT_ITALIC,
                prefs.getBoolean(SettingsKeys.KEY_FONT_ITALIC, SettingsKeys.DEFAULT_FONT_ITALIC));
        b.putString(SettingsKeys.KEY_GRAVITY,
                prefs.getString(SettingsKeys.KEY_GRAVITY, SettingsKeys.DEFAULT_GRAVITY));
        b.putString(SettingsKeys.KEY_WIDTH_MODE,
                prefs.getString(SettingsKeys.KEY_WIDTH_MODE, SettingsKeys.DEFAULT_WIDTH_MODE));
        b.putInt(SettingsKeys.KEY_WIDTH_PERCENT,
                prefs.getInt(SettingsKeys.KEY_WIDTH_PERCENT, SettingsKeys.DEFAULT_WIDTH_PERCENT));
        b.putInt(SettingsKeys.KEY_PADDING_START_DP,
                prefs.getInt(SettingsKeys.KEY_PADDING_START_DP, SettingsKeys.DEFAULT_PADDING_START_DP));
        b.putInt(SettingsKeys.KEY_PADDING_END_DP,
                prefs.getInt(SettingsKeys.KEY_PADDING_END_DP, SettingsKeys.DEFAULT_PADDING_END_DP));
        b.putBoolean(SettingsKeys.KEY_HIDE_CLOCK,
                prefs.getBoolean(SettingsKeys.KEY_HIDE_CLOCK, SettingsKeys.DEFAULT_HIDE_CLOCK));
        b.putBoolean(SettingsKeys.KEY_HIDE_NOTIF_ICONS,
                prefs.getBoolean(SettingsKeys.KEY_HIDE_NOTIF_ICONS, SettingsKeys.DEFAULT_HIDE_NOTIF_ICONS));
        b.putBoolean(SettingsKeys.KEY_SHOW_MUSIC_ICON,
                prefs.getBoolean(SettingsKeys.KEY_SHOW_MUSIC_ICON, SettingsKeys.DEFAULT_SHOW_MUSIC_ICON));
        b.putString(SettingsKeys.KEY_MARQUEE,
                prefs.getString(SettingsKeys.KEY_MARQUEE, SettingsKeys.DEFAULT_MARQUEE));
        b.putString(SettingsKeys.KEY_LINE_ANIMATION,
                prefs.getString(SettingsKeys.KEY_LINE_ANIMATION, SettingsKeys.DEFAULT_LINE_ANIMATION));
        b.putString(SettingsKeys.KEY_EMPTY_LINE_CHAR,
                prefs.getString(SettingsKeys.KEY_EMPTY_LINE_CHAR, SettingsKeys.DEFAULT_EMPTY_LINE_CHAR));
        b.putString(SettingsKeys.KEY_FALLBACK,
                prefs.getString(SettingsKeys.KEY_FALLBACK, SettingsKeys.DEFAULT_FALLBACK));
        b.putInt(SettingsKeys.KEY_SYNC_OFFSET_MS,
                prefs.getInt(SettingsKeys.KEY_SYNC_OFFSET_MS, SettingsKeys.DEFAULT_SYNC_OFFSET_MS));
        b.putBoolean(SettingsKeys.KEY_LYRICS_ENABLED,
                prefs.getBoolean(SettingsKeys.KEY_LYRICS_ENABLED, SettingsKeys.DEFAULT_LYRICS_ENABLED));
        b.putBoolean(SettingsKeys.KEY_PREFER_SYNCED,
                prefs.getBoolean(SettingsKeys.KEY_PREFER_SYNCED, SettingsKeys.DEFAULT_PREFER_SYNCED));
        b.putInt(SettingsKeys.KEY_NETWORK_TIMEOUT_S,
                prefs.getInt(SettingsKeys.KEY_NETWORK_TIMEOUT_S, SettingsKeys.DEFAULT_NETWORK_TIMEOUT_S));
        b.putString(SettingsKeys.KEY_APP_FILTER_MODE,
                prefs.getString(SettingsKeys.KEY_APP_FILTER_MODE, SettingsKeys.DEFAULT_APP_FILTER_MODE));
        Set<String> pkgs = prefs.getStringSet(
                SettingsKeys.KEY_APP_FILTER_PACKAGES, Collections.<String>emptySet());
        b.putStringArrayList(SettingsKeys.KEY_APP_FILTER_PACKAGES, new ArrayList<>(pkgs));
        b.putInt(SettingsKeys.KEY_CLEAR_CACHE_COUNTER,
                prefs.getInt(SettingsKeys.KEY_CLEAR_CACHE_COUNTER, 0));
        b.putString(SettingsKeys.KEY_CUSTOM_FONT_NAME,
                prefs.getString(SettingsKeys.KEY_CUSTOM_FONT_NAME, ""));
        b.putLong(SettingsKeys.KEY_CUSTOM_FONT_VERSION,
                prefs.getLong(SettingsKeys.KEY_CUSTOM_FONT_VERSION, 0L));
        return b;
    }

    public static final String CUSTOM_FONT_FILENAME = "custom_font.ttf";

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !"r".equals(mode)) {
            throw new SecurityException("SettingsProvider is read-only");
        }
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Unavailable");
        }
        if ("/custom_font".equals(uri.getPath())) {
            File fontFile = new File(ctx.getFilesDir(), CUSTOM_FONT_FILENAME);
            if (!fontFile.isFile()) {
                throw new FileNotFoundException("No custom font imported");
            }
            return ParcelFileDescriptor.open(fontFile, ParcelFileDescriptor.MODE_READ_ONLY);
        }
        throw new FileNotFoundException("Unknown URI: " + uri);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("SettingsProvider is read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("SettingsProvider is read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("SettingsProvider is read-only");
    }
}
