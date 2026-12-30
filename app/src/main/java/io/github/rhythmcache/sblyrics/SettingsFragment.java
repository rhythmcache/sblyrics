package io.github.rhythmcache.sblyrics;

import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;

/**
 * Preference screen for SB Lyrics.
 */
public final class SettingsFragment extends PreferenceFragmentCompat
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final String ACTION_SET = "io.github.rhythmcache.sblyrics.SET";
    private static final String REPO_URL = "https://github.com/rhythmcache/sblyrics";

    private static final java.util.concurrent.ExecutorService FONT_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(
                    new java.util.concurrent.ThreadFactory() {
                        @Override
                        public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "sblyrics-font-import");
                            t.setDaemon(true);
                            return t;
                        }
                    });
    private boolean testLyricActive = false;

    private final ActivityResultLauncher<String[]> fontPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                    new ActivityResultCallback<Uri>() {
                        @Override
                        public void onActivityResult(Uri uri) {
                            if (uri != null) {
                                importFontFromUri(uri);
                            }
                        }
                    });

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.preferences, rootKey);
        bindActions();
        refreshDynamicUi();
    }

    @Override
    public void onResume() {
        super.onResume();
        PreferenceManager.getDefaultSharedPreferences(requireContext())
                .registerOnSharedPreferenceChangeListener(this);
        refreshDynamicUi();
    }

    @Override
    public void onPause() {
        super.onPause();
        PreferenceManager.getDefaultSharedPreferences(requireContext())
                .unregisterOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        Context ctx = getContext();
        if (ctx == null) return;
        if (SettingsKeys.KEY_HIDE_LAUNCHER_ICON.equals(key)) {
            boolean hide = sharedPreferences.getBoolean(SettingsKeys.KEY_HIDE_LAUNCHER_ICON, false);
            setLauncherIconHidden(ctx, hide);
        }
        ctx.getContentResolver().notifyChange(Uri.parse(SettingsKeys.SETTINGS_URI), null);
        refreshDynamicUi();
    }

    private void bindActions() {
        Preference customColor = findPreference(SettingsKeys.KEY_CUSTOM_COLOR);
        if (customColor != null) {
            customColor.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    showColorPickerDialog();
                    return true;
                }
            });
        }

        Preference syncOffset = findPreference(SettingsKeys.KEY_SYNC_OFFSET_MS);
        if (syncOffset != null) {
            syncOffset.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    showSyncOffsetDialog();
                    return true;
                }
            });
        }

        Preference clearCache = findPreference("clear_cache");
        if (clearCache != null) {
            clearCache.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    Context ctx = requireContext();
                    ctx.getContentResolver().call(
                            Uri.parse(SettingsKeys.SETTINGS_URI),
                            SettingsKeys.METHOD_CLEAR_CACHE,
                            null,
                            null);
                    Toast.makeText(ctx, "Lyrics cache clear requested", Toast.LENGTH_SHORT).show();
                    return true;
                }
            });
        }

        final Preference sendTest = findPreference("send_test_lyric");
        if (sendTest != null) {
            sendTest.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    Context ctx = requireContext();
                    Intent intent = new Intent(ACTION_SET);
                    if (!testLyricActive) {
                        intent.putExtra("text",
                                "SB Lyrics test: this is a sample lyric line scrolling in your status bar");
                        ctx.sendBroadcast(intent);
                        testLyricActive = true;
                        sendTest.setTitle("Stop test lyric");
                        sendTest.setSummary("Tap again to clear the test lyric");
                        Toast.makeText(ctx, "Test lyric broadcast sent", Toast.LENGTH_SHORT).show();
                    } else {
                        intent.putExtra("text", "");
                        ctx.sendBroadcast(intent);
                        testLyricActive = false;
                        sendTest.setTitle("Send test lyric");
                        sendTest.setSummary("Triggers the status bar view via debug broadcast");
                        Toast.makeText(ctx, "Test lyric cleared", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
            });
        }

        Preference repo = findPreference("about_repo");
        if (repo != null) {
            repo.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL));
                    startActivity(i);
                    return true;
                }
            });
        }

        Preference importFont = findPreference("import_custom_font");
        if (importFont != null) {
            importFont.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    fontPickerLauncher.launch(new String[]{"*/*"});
                    return true;
                }
            });
        }

        Preference clearFont = findPreference("clear_custom_font");
        if (clearFont != null) {
            clearFont.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    Context ctx = requireContext();
                    File f = new File(ctx.getFilesDir(), SettingsProvider.CUSTOM_FONT_FILENAME);
                    if (f.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                    PreferenceManager.getDefaultSharedPreferences(ctx)
                            .edit()
                            .putString(SettingsKeys.KEY_CUSTOM_FONT_NAME, "")
                            .apply();
                    Toast.makeText(ctx, "Custom font cleared", Toast.LENGTH_SHORT).show();
                    return true;
                }
            });
        }

        Preference appFilter = findPreference("app_filter_apps");
        if (appFilter != null) {
            appFilter.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                @Override
                public boolean onPreferenceClick(Preference preference) {
                    startActivity(new Intent(requireContext(), AppFilterActivity.class));
                    return true;
                }
            });
        }
    }

    private void refreshDynamicUi() {
        Context ctx = getContext();
        if (ctx == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);

        String colorMode = prefs.getString(
                SettingsKeys.KEY_COLOR_MODE, SettingsKeys.DEFAULT_COLOR_MODE);
        Preference customColor = findPreference(SettingsKeys.KEY_CUSTOM_COLOR);
        if (customColor != null) {
            customColor.setEnabled(SettingsKeys.COLOR_MODE_CUSTOM.equals(colorMode));
            int color = prefs.getInt(
                    SettingsKeys.KEY_CUSTOM_COLOR, SettingsKeys.DEFAULT_CUSTOM_COLOR);
            customColor.setSummary(String.format(Locale.ROOT, "#%08X", color));
        }

        String widthMode = prefs.getString(
                SettingsKeys.KEY_WIDTH_MODE, SettingsKeys.DEFAULT_WIDTH_MODE);
        Preference widthPercent = findPreference(SettingsKeys.KEY_WIDTH_PERCENT);
        if (widthPercent != null) {
            widthPercent.setEnabled(SettingsKeys.WIDTH_MODE_PERCENT.equals(widthMode));
        }

        Preference textSize = findPreference(SettingsKeys.KEY_TEXT_SIZE_SP);
        if (textSize != null) {
            int sp = prefs.getInt(SettingsKeys.KEY_TEXT_SIZE_SP, SettingsKeys.DEFAULT_TEXT_SIZE_SP);
            textSize.setSummary(sp == 0 ? "Match clock size" : sp + " sp");
        }

        Preference syncOffset = findPreference(SettingsKeys.KEY_SYNC_OFFSET_MS);
        if (syncOffset != null) {
            int ms = prefs.getInt(
                    SettingsKeys.KEY_SYNC_OFFSET_MS, SettingsKeys.DEFAULT_SYNC_OFFSET_MS);
            syncOffset.setSummary((ms > 0 ? "+" : "") + ms + " ms");
        }

        Preference status = findPreference("about_status");
        if (status != null) {
            SharedPreferences sp = ctx.getSharedPreferences(
                    SettingsProvider.STATUS_PREFS, Context.MODE_PRIVATE);
            long pingTs = sp.getLong(SettingsProvider.KEY_PING_TS, 0L);
            String ver = sp.getString(SettingsProvider.KEY_PING_VERSION, "");
            if (pingTs > 0L) {
                status.setSummary("Yes" + (ver.isEmpty() ? "" : " (v" + ver + ")")
                        + " — last seen " + formatAgo(System.currentTimeMillis() - pingTs));
            } else {
                status.setSummary("No (waiting for SystemUI hook)");
            }
        }

        String fontName = prefs.getString(SettingsKeys.KEY_CUSTOM_FONT_NAME, "");
        Preference importFont = findPreference("import_custom_font");
        if (importFont != null) {
            importFont.setSummary(fontName.isEmpty() ? "None selected" : fontName);
        }
        Preference clearFont = findPreference("clear_custom_font");
        if (clearFont != null) {
            clearFont.setVisible(!fontName.isEmpty());
        }

        Preference appFilter = findPreference("app_filter_apps");
        if (appFilter != null) {
            Set<String> pkgs = prefs.getStringSet(
                    SettingsKeys.KEY_APP_FILTER_PACKAGES, Collections.<String>emptySet());
            appFilter.setSummary(pkgs.size() + " app(s) selected");
        }
    }

    private void importFontFromUri(final Uri uri) {
        final Context appCtx = requireContext().getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        FONT_EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                File dest = new File(appCtx.getFilesDir(), SettingsProvider.CUSTOM_FONT_FILENAME);
                try (InputStream is = appCtx.getContentResolver().openInputStream(uri);
                     FileOutputStream fos = new FileOutputStream(dest)) {
                    if (is == null) return;
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                    final String name = resolveDisplayName(appCtx, uri);
                    final long ver = System.currentTimeMillis();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            PreferenceManager.getDefaultSharedPreferences(appCtx)
                                    .edit()
                                    .putString(SettingsKeys.KEY_CUSTOM_FONT_NAME, name)
                                    .putLong(SettingsKeys.KEY_CUSTOM_FONT_VERSION, ver)
                                    .apply();
                            Toast.makeText(appCtx, "Imported font: " + name,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Throwable t) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(appCtx, "Font import failed: " + t.getMessage(),
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        });
    }

    private static String resolveDisplayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Throwable ignored) {
        }
        return "custom_font.ttf";
    }

    private static void setLauncherIconHidden(Context ctx, boolean hide) {
        ComponentName alias = new ComponentName(
                ctx, "io.github.rhythmcache.sblyrics.LauncherAlias");
        int state = hide
                ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                : PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        ctx.getPackageManager().setComponentEnabledSetting(
                alias, state, PackageManager.DONT_KILL_APP);
    }

    private static String formatAgo(long diffMs) {
        if (diffMs < 60_000L) return Math.max(0L, diffMs / 1000L) + "s ago";
        long min = diffMs / 60_000L;
        if (min < 60L) return min + "m ago";
        long hr = min / 60L;
        return hr + "h ago";
    }

    private void showSyncOffsetDialog() {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        int current = prefs.getInt(
                SettingsKeys.KEY_SYNC_OFFSET_MS, SettingsKeys.DEFAULT_SYNC_OFFSET_MS);

        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_sync_offset, null);
        final TextView valueLabel = view.findViewById(R.id.sync_offset_value);
        final SeekBar seek = view.findViewById(R.id.seek_sync_offset);

        // -2000..+2000 in 50ms steps -> 0..80
        int progress = Math.max(0, Math.min(80, (current + 2000) / 50));
        seek.setProgress(progress);
        valueLabel.setText((current > 0 ? "+" : "") + current + " ms");

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                int ms = (p * 50) - 2000;
                valueLabel.setText((ms > 0 ? "+" : "") + ms + " ms");
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Sync offset")
                .setView(view)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int ms = (seek.getProgress() * 50) - 2000;
                        prefs.edit().putInt(SettingsKeys.KEY_SYNC_OFFSET_MS, ms).apply();
                    }
                })
                .setNeutralButton("Reset", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        prefs.edit().putInt(SettingsKeys.KEY_SYNC_OFFSET_MS, 0).apply();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showColorPickerDialog() {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        int initial = prefs.getInt(
                SettingsKeys.KEY_CUSTOM_COLOR, SettingsKeys.DEFAULT_CUSTOM_COLOR);

        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_color_picker, null);
        final View swatch = view.findViewById(R.id.color_preview_swatch);
        final SeekBar seekHue = view.findViewById(R.id.seek_hue);
        final SeekBar seekSat = view.findViewById(R.id.seek_sat);
        final SeekBar seekVal = view.findViewById(R.id.seek_val);
        final SeekBar seekAlpha = view.findViewById(R.id.seek_alpha);
        final TextInputEditText editHex = view.findViewById(R.id.edit_hex);

        final float[] hsv = new float[3];
        Color.colorToHSV(initial, hsv);
        final int[] alpha = {Color.alpha(initial)};
        final boolean[] updating = {false};

        seekHue.setProgress(Math.round(hsv[0]));
        seekSat.setProgress(Math.round(hsv[1] * 100f));
        seekVal.setProgress(Math.round(hsv[2] * 100f));
        seekAlpha.setProgress(alpha[0]);
        swatch.setBackgroundColor(initial);
        editHex.setText(String.format(Locale.ROOT, "%08X", initial));

        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (updating[0]) return;
                updating[0] = true;
                hsv[0] = seekHue.getProgress();
                hsv[1] = seekSat.getProgress() / 100f;
                hsv[2] = seekVal.getProgress() / 100f;
                alpha[0] = seekAlpha.getProgress();
                int color = Color.HSVToColor(alpha[0], hsv);
                swatch.setBackgroundColor(color);
                editHex.setText(String.format(Locale.ROOT, "%08X", color));
                updating[0] = false;
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        };

        seekHue.setOnSeekBarChangeListener(listener);
        seekSat.setOnSeekBarChangeListener(listener);
        seekVal.setOnSeekBarChangeListener(listener);
        seekAlpha.setOnSeekBarChangeListener(listener);

        editHex.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (updating[0] || s == null || s.length() != 8) return;
                try {
                    int parsed = (int) Long.parseLong(s.toString(), 16);
                    updating[0] = true;
                    Color.colorToHSV(parsed, hsv);
                    alpha[0] = Color.alpha(parsed);
                    seekHue.setProgress(Math.round(hsv[0]));
                    seekSat.setProgress(Math.round(hsv[1] * 100f));
                    seekVal.setProgress(Math.round(hsv[2] * 100f));
                    seekAlpha.setProgress(alpha[0]);
                    swatch.setBackgroundColor(parsed);
                    updating[0] = false;
                } catch (NumberFormatException ignored) {
                }
            }
        });

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Custom text color")
                .setView(view)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int color = Color.HSVToColor(alpha[0], hsv);
                        prefs.edit().putInt(SettingsKeys.KEY_CUSTOM_COLOR, color).apply();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
