package io.github.rhythmcache.sblyrics;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Searchable list of launchable apps for configuring the per-package media filter.
 */
public final class AppFilterActivity extends AppCompatActivity {

    private static final class AppEntry {
        final String label;
        final String packageName;
        final Drawable icon;

        AppEntry(String label, String packageName, Drawable icon) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> filteredApps = new ArrayList<>();
    private final Set<String> selectedPackages = new HashSet<>();

    private SharedPreferences prefs;
    private AppAdapter adapter;
    private ProgressBar progress;
    private ListView listView;
    private String query = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_filter);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        selectedPackages.addAll(prefs.getStringSet(
                SettingsKeys.KEY_APP_FILTER_PACKAGES, Collections.<String>emptySet()));

        progress = findViewById(R.id.progress);
        listView = findViewById(R.id.app_list);
        adapter = new AppAdapter();
        listView.setAdapter(adapter);

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppEntry entry = filteredApps.get(position);
                if (selectedPackages.contains(entry.packageName)) {
                    selectedPackages.remove(entry.packageName);
                } else {
                    selectedPackages.add(entry.packageName);
                }
                prefs.edit()
                        .putStringSet(SettingsKeys.KEY_APP_FILTER_PACKAGES,
                                new HashSet<>(selectedPackages))
                        .apply();
                getContentResolver().notifyChange(Uri.parse(SettingsKeys.SETTINGS_URI), null);
                adapter.notifyDataSetChanged();
            }
        });

        TextInputEditText search = findViewById(R.id.search_apps);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });

        loadApps();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void loadApps() {
        final Set<String> selectedSnapshot = new HashSet<>(selectedPackages);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                PackageManager pm = getPackageManager();
                Intent mainIntent = new Intent(Intent.ACTION_MAIN);
                mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);

                Map<String, AppEntry> byPkg = new HashMap<>();
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (byPkg.containsKey(pkg)) continue;
                    CharSequence labelCs = ri.loadLabel(pm);
                    String label = labelCs != null ? labelCs.toString() : pkg;
                    Drawable icon = ri.loadIcon(pm);
                    byPkg.put(pkg, new AppEntry(label, pkg, icon));
                }

                final List<AppEntry> sorted = new ArrayList<>(byPkg.values());
                Collections.sort(sorted, new Comparator<AppEntry>() {
                    @Override
                    public int compare(AppEntry a, AppEntry b) {
                        boolean aSel = selectedSnapshot.contains(a.packageName);
                        boolean bSel = selectedSnapshot.contains(b.packageName);
                        if (aSel != bSel) return aSel ? -1 : 1;
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        allApps.clear();
                        allApps.addAll(sorted);
                        applyFilter();
                        progress.setVisibility(View.GONE);
                        listView.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void applyFilter() {
        filteredApps.clear();
        for (AppEntry entry : allApps) {
            if (query.isEmpty()
                    || entry.label.toLowerCase(Locale.ROOT).contains(query)
                    || entry.packageName.toLowerCase(Locale.ROOT).contains(query)) {
                filteredApps.add(entry);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private final class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return filteredApps.size();
        }

        @Override
        public AppEntry getItem(int position) {
            return filteredApps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(AppFilterActivity.this)
                        .inflate(R.layout.item_app_filter, parent, false);
            }
            AppEntry entry = getItem(position);
            ImageView icon = row.findViewById(R.id.app_icon);
            TextView name = row.findViewById(R.id.app_name);
            TextView pkg = row.findViewById(R.id.app_pkg);
            MaterialCheckBox check = row.findViewById(R.id.app_check);

            icon.setImageDrawable(entry.icon);
            name.setText(entry.label);
            pkg.setText(entry.packageName);
            check.setChecked(selectedPackages.contains(entry.packageName));
            return row;
        }
    }
}
