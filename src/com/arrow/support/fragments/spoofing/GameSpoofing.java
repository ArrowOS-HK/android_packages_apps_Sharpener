/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-game Build property spoofing configuration. */
public class GameSpoofing extends SettingsPreferenceFragment {
    private static final String TAG = "GameSpoofing";
    private static final String GAMEPROPS_CONFIG_KEY = "spoof_gameprops_config";

    private static final String[][] PRESET_PROFILES = {
            {"ROG Phone 8 Pro", "MODEL", "ASUS_AI2401_A", "MANUFACTURER", "asus"},
            {"Galaxy S24 Ultra", "MODEL", "SM-S928B", "MANUFACTURER", "samsung"},
            {"Xiaomi 13 Pro", "MODEL", "2210132C", "MANUFACTURER", "Xiaomi"},
            {"OnePlus 9 Pro", "MODEL", "LE2101", "MANUFACTURER", "OnePlus"},
            {"Black Shark 4", "MODEL", "2SM-X706B", "MANUFACTURER", "blackshark"},
            {"Lenovo Y700", "MODEL", "Lenovo TB-9707F", "MANUFACTURER", "Lenovo"},
    };

    private static final class GameConfig {
        final String packageName;
        String appName;
        LinkedHashMap<String, String> props;

        GameConfig(String packageName, String appName, Map<String, String> props) {
            this.packageName = packageName;
            this.appName = appName;
            this.props = new LinkedHashMap<>();
            if (props != null) this.props.putAll(props);
        }
    }

    private boolean mEnabled;
    private final List<GameConfig> mGameConfigs = new ArrayList<>();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.game_spoofing);

        SwitchPreference enabledPref = findPreference("gs_enabled");
        if (enabledPref != null) {
            enabledPref.setOnPreferenceChangeListener((preference, newValue) -> {
                mEnabled = (Boolean) newValue;
                saveConfig();
                return true;
            });
        }

        Preference addPref = findPreference("gs_add_game");
        if (addPref != null) {
            addPref.setOnPreferenceClickListener(preference -> {
                showAddGameDialog();
                return true;
            });
        }

        Preference reloadPref = findPreference("gs_reload");
        if (reloadPref != null) {
            reloadPref.setOnPreferenceClickListener(preference -> {
                loadConfig();
                return true;
            });
        }

        loadConfig();
    }

    private void loadConfig() {
        Context context = getContext();
        if (context == null) return;
        SpoofUtils.runAsync(() -> {
            boolean enabled = false;
            List<GameConfig> games = new ArrayList<>();
            String content = Settings.Secure.getString(context.getContentResolver(),
                    GAMEPROPS_CONFIG_KEY);
            if (content != null && !content.isEmpty()) {
                try {
                    JSONObject json = new JSONObject(content);
                    enabled = json.optBoolean("enabled", false);
                    JSONObject gamesObj = json.optJSONObject("games");
                    if (gamesObj != null) {
                        Iterator<String> keys = gamesObj.keys();
                        while (keys.hasNext()) {
                            String pkg = keys.next();
                            JSONObject propsObj = gamesObj.optJSONObject(pkg);
                            LinkedHashMap<String, String> props = new LinkedHashMap<>();
                            if (propsObj != null) {
                                Iterator<String> pkeys = propsObj.keys();
                                while (pkeys.hasNext()) {
                                    String k = pkeys.next();
                                    props.put(k, propsObj.optString(k, ""));
                                }
                            }
                            games.add(new GameConfig(pkg, SpoofUtils.getAppLabel(
                                    context.getPackageManager(), pkg), props));
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Failed to load config", e);
                    enabled = false;
                    games = new ArrayList<>();
                }
            }
            final boolean resultEnabled = enabled;
            final List<GameConfig> resultGames = games;
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) return;
                mEnabled = resultEnabled;
                mGameConfigs.clear();
                mGameConfigs.addAll(resultGames);
                SwitchPreference enabledPref = findPreference("gs_enabled");
                if (enabledPref != null) enabledPref.setChecked(mEnabled);
                populateGameList();
            });
        });
    }

    private void populateGameList() {
        PreferenceCategory category = findPreference("gs_games_category");
        if (category == null || getContext() == null) return;
        category.removeAll();
        if (mGameConfigs.isEmpty()) {
            Preference empty = new Preference(getContext());
            empty.setTitle(R.string.gs_no_apps);
            empty.setSummary(R.string.gs_no_apps_summary);
            empty.setSelectable(false);
            category.addPreference(empty);
            return;
        }
        for (GameConfig game : mGameConfigs) {
            StringBuilder propsText = new StringBuilder();
            for (Map.Entry<String, String> entry : game.props.entrySet()) {
                if (propsText.length() > 0) propsText.append(", ");
                propsText.append(entry.getKey()).append('=').append(entry.getValue());
            }
            Preference pref = new Preference(getContext());
            pref.setTitle(game.appName);
            pref.setSummary(game.packageName + "\n" + propsText);
            pref.setOnPreferenceClickListener(preference -> {
                showGameOptionsDialog(game);
                return true;
            });
            category.addPreference(pref);
        }
    }

    private void showGameOptionsDialog(GameConfig game) {
        Context context = getContext();
        if (context == null) return;
        String[] options = {
                getString(R.string.gs_edit_props),
                getString(R.string.gs_change_profile),
                getString(R.string.gs_remove),
        };
        new AlertDialog.Builder(context)
                .setTitle(game.appName)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        showEditPropsDialog(game);
                    } else if (which == 1) {
                        showProfileSelector(game);
                    } else {
                        showDeleteGameDialog(game);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAddGameDialog() {
        Context context = getContext();
        if (context == null) return;
        final AlertDialog progress = new AlertDialog.Builder(context)
                .setMessage(R.string.gs_loading_apps)
                .setCancelable(false)
                .show();
        SpoofUtils.runAsync(() -> {
            PackageManager pm = context.getPackageManager();
            List<ApplicationInfo> installed = pm.getInstalledApplications(
                    PackageManager.GET_META_DATA);
            List<ApplicationInfo> apps = new ArrayList<>();
            for (ApplicationInfo ai : installed) {
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                    apps.add(ai);
                }
            }
            Collections.sort(apps, new Comparator<ApplicationInfo>() {
                @Override
                public int compare(ApplicationInfo a, ApplicationInfo b) {
                    return pm.getApplicationLabel(a).toString()
                            .compareToIgnoreCase(pm.getApplicationLabel(b).toString());
                }
            });
            final String[] labels = new String[apps.size()];
            final String[] packages = new String[apps.size()];
            for (int i = 0; i < apps.size(); i++) {
                labels[i] = pm.getApplicationLabel(apps.get(i)).toString();
                packages[i] = apps.get(i).packageName;
            }
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) {
                    progress.dismiss();
                    return;
                }
                progress.dismiss();
                List<Integer> availableIdx = new ArrayList<>();
                for (int i = 0; i < packages.length; i++) {
                    boolean configured = false;
                    for (GameConfig g : mGameConfigs) {
                        if (g.packageName.equals(packages[i])) {
                            configured = true;
                            break;
                        }
                    }
                    if (!configured) availableIdx.add(i);
                }
                final String[] availableLabels = new String[availableIdx.size()];
                for (int i = 0; i < availableIdx.size(); i++) {
                    availableLabels[i] = labels[availableIdx.get(i)];
                }
                new AlertDialog.Builder(context)
                        .setTitle(R.string.gs_select_app)
                        .setItems(availableLabels, (dialog, which) -> {
                            int idx = availableIdx.get(which);
                            showProfileSelector(new GameConfig(packages[idx],
                                    labels[idx], null));
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private void showProfileSelector(GameConfig game) {
        Context context = getContext();
        if (context == null) return;
        String[] profileNames = new String[PRESET_PROFILES.length];
        for (int i = 0; i < PRESET_PROFILES.length; i++) {
            profileNames[i] = PRESET_PROFILES[i][0];
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.gs_select_profile)
                .setItems(profileNames, (dialog, which) -> {
                    LinkedHashMap<String, String> props = new LinkedHashMap<>();
                    String[] profile = PRESET_PROFILES[which];
                    for (int i = 1; i + 1 < profile.length; i += 2) {
                        props.put(profile[i], profile[i + 1]);
                    }
                    game.props = props;
                    int existing = -1;
                    for (int i = 0; i < mGameConfigs.size(); i++) {
                        if (mGameConfigs.get(i).packageName.equals(game.packageName)) {
                            existing = i;
                            break;
                        }
                    }
                    if (existing >= 0) {
                        mGameConfigs.set(existing, game);
                    } else {
                        mGameConfigs.add(game);
                    }
                    saveConfig();
                    populateGameList();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showEditPropsDialog(GameConfig game) {
        Context context = getContext();
        if (context == null) return;
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad, pad, 0);

        final List<EditText> keyFields = new ArrayList<>();
        final List<EditText> valueFields = new ArrayList<>();
        for (Map.Entry<String, String> entry : game.props.entrySet()) {
            EditText keyField = new EditText(context);
            keyField.setText(entry.getKey());
            keyField.setHint(R.string.gs_key);
            EditText valueField = new EditText(context);
            valueField.setText(entry.getValue());
            valueField.setHint(R.string.gs_value);
            container.addView(keyField);
            container.addView(valueField);
            keyFields.add(keyField);
            valueFields.add(valueField);
        }
        if (keyFields.isEmpty()) {
            EditText keyField = new EditText(context);
            keyField.setHint("MODEL");
            EditText valueField = new EditText(context);
            valueField.setHint(R.string.gs_value);
            container.addView(keyField);
            container.addView(valueField);
            keyFields.add(keyField);
            valueFields.add(valueField);
        }

        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.gs_edit_app, game.appName))
                .setView(container)
                .setPositiveButton(R.string.gs_save, (dialog, which) -> {
                    LinkedHashMap<String, String> newProps = new LinkedHashMap<>();
                    for (int i = 0; i < keyFields.size(); i++) {
                        String k = keyFields.get(i).getText().toString().trim();
                        String v = valueFields.get(i).getText().toString().trim();
                        if (!k.isEmpty()) newProps.put(k, v);
                    }
                    for (int i = 0; i < mGameConfigs.size(); i++) {
                        if (mGameConfigs.get(i).packageName.equals(game.packageName)) {
                            mGameConfigs.get(i).props = newProps;
                            break;
                        }
                    }
                    saveConfig();
                    populateGameList();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showDeleteGameDialog(GameConfig game) {
        Context context = getContext();
        if (context == null) return;
        new AlertDialog.Builder(context)
                .setTitle(R.string.gs_remove_title)
                .setMessage(getString(R.string.gs_remove_message, game.appName))
                .setPositiveButton(R.string.gs_remove, (dialog, which) -> {
                    for (int i = mGameConfigs.size() - 1; i >= 0; i--) {
                        if (mGameConfigs.get(i).packageName.equals(game.packageName)) {
                            mGameConfigs.remove(i);
                        }
                    }
                    saveConfig();
                    populateGameList();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void saveConfig() {
        Context context = getContext();
        if (context == null) return;
        final boolean enabled = mEnabled;
        final List<GameConfig> snapshot = new ArrayList<>();
        for (GameConfig g : mGameConfigs) {
            snapshot.add(new GameConfig(g.packageName, g.appName, g.props));
        }
        SpoofUtils.runAsync(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("enabled", enabled);
                JSONObject gamesObj = new JSONObject();
                for (GameConfig game : snapshot) {
                    JSONObject propsObj = new JSONObject();
                    for (Map.Entry<String, String> entry : game.props.entrySet()) {
                        propsObj.put(entry.getKey(), entry.getValue());
                    }
                    gamesObj.put(game.packageName, propsObj);
                }
                json.put("games", gamesObj);
                Settings.Secure.putString(context.getContentResolver(),
                        GAMEPROPS_CONFIG_KEY, json.toString(2));
                Log.i(TAG, "Config saved successfully");
            } catch (Exception e) {
                Log.e(TAG, "Failed to save config", e);
            }
            SpoofUtils.runOnUi(() -> {
                if (isAdded()) {
                    Toast.makeText(requireContext(), R.string.gs_config_saved,
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.VIEW_UNKNOWN;
    }
}
