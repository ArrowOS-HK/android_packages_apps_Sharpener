/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Per-app CPU/GPU spoofing configuration. */
public class AdvancedAppSpoofSettings extends SettingsPreferenceFragment {
    private static final String KEY_ENABLED = "advanced_app_spoof_enabled";
    private static final String KEY_CONFIG = "advanced_app_spoof_config";

    private static final class SpoofRule {
        final String pkg;
        final String gpu;
        final String cpu;

        SpoofRule(String pkg, String gpu, String cpu) {
            this.pkg = pkg;
            this.gpu = gpu == null ? "" : gpu;
            this.cpu = cpu == null ? "" : cpu;
        }
    }

    private static final LinkedHashMap<String, String> GPU_DISPLAY = new LinkedHashMap<>();
    static {
        GPU_DISPLAY.put("", "None");
        GPU_DISPLAY.put("adreno840", "Adreno 840  \u00b7  Snapdragon 8 Elite Gen 5");
        GPU_DISPLAY.put("adreno830", "Adreno 830  \u00b7  Snapdragon 8 Elite");
        GPU_DISPLAY.put("adreno750", "Adreno 750  \u00b7  Snapdragon 8 Gen 3");
        GPU_DISPLAY.put("adreno740", "Adreno 740  \u00b7  Snapdragon 8 Gen 2");
        GPU_DISPLAY.put("adreno735", "Adreno 735  \u00b7  Snapdragon 8s Gen 3");
        GPU_DISPLAY.put("adreno730", "Adreno 730  \u00b7  Snapdragon 8 Gen 1");
        GPU_DISPLAY.put("adreno720", "Adreno 720  \u00b7  Snapdragon 7s Gen 3");
        GPU_DISPLAY.put("mali_g925", "Mali-G925 Immortalis  \u00b7  Dimensity 9400");
        GPU_DISPLAY.put("mali_g920", "Mali-G920 Immortalis  \u00b7  Dimensity 9400+");
        GPU_DISPLAY.put("mali_g720", "Mali-G720 Immortalis  \u00b7  Dimensity 9300");
        GPU_DISPLAY.put("mali_g715", "Mali-G715 Immortalis  \u00b7  Dimensity 9200+");
        GPU_DISPLAY.put("mali_g615", "Mali-G615  \u00b7  Dimensity 8300 / 8350");
        GPU_DISPLAY.put("mali_g78", "Mali-G78 MP24  \u00b7  Kirin 9000");
        GPU_DISPLAY.put("maleoon930", "Maleoon 930  \u00b7  Kirin 9030 Pro / 9030S");
        GPU_DISPLAY.put("maleoon920", "Maleoon 920  \u00b7  Kirin 9020");
        GPU_DISPLAY.put("maleoon910", "Maleoon 910  \u00b7  Kirin 9010");
        GPU_DISPLAY.put("xclipse940", "Samsung Xclipse 940  \u00b7  Exynos 2400");
        GPU_DISPLAY.put("xclipse920", "Samsung Xclipse 920  \u00b7  Exynos 2200");
        GPU_DISPLAY.put("apple_a18pro", "Apple A18 Pro GPU");
        GPU_DISPLAY.put("apple_a17pro", "Apple A17 Pro GPU");
    }

    private static final LinkedHashMap<String, String> CPU_DISPLAY = new LinkedHashMap<>();
    static {
        CPU_DISPLAY.put("", "None");
        CPU_DISPLAY.put("sd8elitegen5", "Snapdragon 8 Elite Gen 5 (SM8850)");
        CPU_DISPLAY.put("sd8elite", "Snapdragon 8 Elite (SM8750)");
        CPU_DISPLAY.put("sd8gen3", "Snapdragon 8 Gen 3 (SM8650)");
        CPU_DISPLAY.put("sd8gen2", "Snapdragon 8 Gen 2 (SM8550)");
        CPU_DISPLAY.put("dimensity9400plus", "Dimensity 9400+ (MT6991)");
        CPU_DISPLAY.put("dimensity9400", "Dimensity 9400 (MT6989)");
        CPU_DISPLAY.put("dimensity8350", "Dimensity 8350 (MT6897)");
        CPU_DISPLAY.put("kirin9030pro", "Kirin 9030 Pro");
        CPU_DISPLAY.put("kirin9030s", "Kirin 9030S");
        CPU_DISPLAY.put("kirin9020", "Kirin 9020");
        CPU_DISPLAY.put("kirin9020a", "Kirin 9020A");
        CPU_DISPLAY.put("kirin9000s", "Kirin 9000S");
        CPU_DISPLAY.put("kirin9000", "Kirin 9000");
        CPU_DISPLAY.put("xuanjie_o1", "Xiaomi Xring O1");
        CPU_DISPLAY.put("xuanjie_o3", "Xiaomi Xring O3");
    }

    private final List<SpoofRule> mRules = new ArrayList<>();
    private boolean mEnabled = true;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.advanced_app_spoof);
        mEnabled = readEnabled();
        mRules.addAll(readRules());

        SwitchPreference enabledPref = findPreference("advanced_spoof_enabled");
        if (enabledPref != null) {
            enabledPref.setOnPreferenceChangeListener((preference, newValue) -> {
                mEnabled = (Boolean) newValue;
                writeEnabled(mEnabled);
                if (!mEnabled) {
                    for (SpoofRule rule : mRules) stopApp(rule.pkg);
                }
                refresh();
                return true;
            });
        }
        Preference addPref = findPreference("advanced_spoof_add");
        if (addPref != null) {
            addPref.setOnPreferenceClickListener(preference -> {
                pickAppForNewRule();
                return true;
            });
        }
        Preference clearPref = findPreference("advanced_spoof_clear");
        if (clearPref != null) {
            clearPref.setOnPreferenceClickListener(preference -> {
                showClearConfirm();
                return true;
            });
        }
        refresh();
    }

    private boolean readEnabled() {
        Context context = getContext();
        if (context == null) return true;
        return Settings.Secure.getInt(context.getContentResolver(), KEY_ENABLED, 1) != 0;
    }

    private void writeEnabled(boolean enabled) {
        Context context = getContext();
        if (context == null) return;
        Settings.Secure.putInt(context.getContentResolver(), KEY_ENABLED, enabled ? 1 : 0);
    }

    private List<SpoofRule> readRules() {
        List<SpoofRule> rules = new ArrayList<>();
        Context context = getContext();
        if (context == null) return rules;
        String json = Settings.Secure.getString(context.getContentResolver(), KEY_CONFIG);
        if (json == null || json.isEmpty()) return rules;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                rules.add(new SpoofRule(obj.optString("pkg"),
                        obj.optString("gpu"), obj.optString("cpu")));
            }
        } catch (Exception ignored) {
        }
        return rules;
    }

    private void persistRules() {
        Context context = getContext();
        if (context == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (SpoofRule rule : mRules) {
                JSONObject obj = new JSONObject();
                obj.put("pkg", rule.pkg);
                obj.put("gpu", rule.gpu);
                obj.put("cpu", rule.cpu);
                arr.put(obj);
            }
            Settings.Secure.putString(context.getContentResolver(), KEY_CONFIG, arr.toString());
        } catch (Exception ignored) {
        }
    }

    private void refresh() {
        Context context = getContext();
        if (context == null) return;
        SwitchPreference enabledPref = findPreference("advanced_spoof_enabled");
        if (enabledPref != null) {
            enabledPref.setChecked(mEnabled);
            enabledPref.setSummary(mEnabled
                    ? getString(R.string.advanced_spoof_count, mRules.size())
                    : getString(R.string.advanced_spoof_disabled));
        }
        Preference addPref = findPreference("advanced_spoof_add");
        if (addPref != null) addPref.setVisible(mEnabled);
        Preference clearPref = findPreference("advanced_spoof_clear");
        if (clearPref != null) {
            clearPref.setVisible(mEnabled && !mRules.isEmpty());
            clearPref.setEnabled(!mRules.isEmpty());
        }
        PreferenceCategory category = findPreference("advanced_spoof_rules_category");
        if (category != null) {
            category.removeAll();
            category.setVisible(mEnabled);
            if (mRules.isEmpty()) {
                Preference empty = new Preference(context);
                empty.setTitle(R.string.advanced_spoof_no_rules);
                empty.setSelectable(false);
                category.addPreference(empty);
            } else {
                for (SpoofRule rule : mRules) {
                    String label = SpoofUtils.getAppLabel(context.getPackageManager(), rule.pkg);
                    Preference pref = new Preference(context);
                    pref.setTitle(label);
                    String gpuLabel = GPU_DISPLAY.containsKey(rule.gpu)
                            ? GPU_DISPLAY.get(rule.gpu) : rule.gpu;
                    String cpuLabel = CPU_DISPLAY.containsKey(rule.cpu)
                            ? CPU_DISPLAY.get(rule.cpu) : rule.cpu;
                    pref.setSummary(rule.pkg + "\nGPU: " + gpuLabel + "\nCPU: " + cpuLabel);
                    pref.setOnPreferenceClickListener(p -> {
                        showRuleOptions(rule, label);
                        return true;
                    });
                    category.addPreference(pref);
                }
            }
        }
    }

    private void stopApp(String pkg) {
        Context context = getContext();
        if (context == null) return;
        try {
            ActivityManager am = context.getSystemService(ActivityManager.class);
            if (am != null) am.forceStopPackage(pkg);
        } catch (Exception ignored) {
        }
    }

    private void upsertRule(SpoofRule rule) {
        int idx = -1;
        for (int i = 0; i < mRules.size(); i++) {
            if (mRules.get(i).pkg.equals(rule.pkg)) {
                idx = i;
                break;
            }
        }
        if (idx >= 0) {
            mRules.set(idx, rule);
        } else {
            mRules.add(rule);
        }
        persistRules();
        stopApp(rule.pkg);
        refresh();
    }

    private void removeRule(SpoofRule rule) {
        for (int i = mRules.size() - 1; i >= 0; i--) {
            if (mRules.get(i).pkg.equals(rule.pkg)) {
                mRules.remove(i);
            }
        }
        persistRules();
        stopApp(rule.pkg);
        refresh();
    }

    private void showRuleOptions(SpoofRule rule, String label) {
        Context context = getContext();
        if (context == null) return;
        String[] options = {
                getString(R.string.spoof_edit),
                getString(R.string.spoof_remove),
        };
        new AlertDialog.Builder(context)
                .setTitle(label)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        choosePolicy(rule.pkg, rule.gpu, rule.cpu);
                    } else {
                        new AlertDialog.Builder(context)
                                .setTitle(R.string.advanced_spoof_remove_title)
                                .setMessage(getString(R.string.advanced_spoof_remove_confirm,
                                        label))
                                .setPositiveButton(R.string.spoof_remove, (d, w) ->
                                        removeRule(rule))
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showClearConfirm() {
        Context context = getContext();
        if (context == null) return;
        new AlertDialog.Builder(context)
                .setTitle(R.string.advanced_spoof_clear_all)
                .setMessage(R.string.advanced_spoof_clear_all_confirm)
                .setPositiveButton(R.string.advanced_spoof_clear_all, (dialog, which) -> {
                    for (SpoofRule rule : mRules) stopApp(rule.pkg);
                    mRules.clear();
                    persistRules();
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pickAppForNewRule() {
        Context context = getContext();
        if (context == null) return;
        SpoofUtils.runAsync(() -> {
            List<SpoofUtils.AppEntry> apps = SpoofUtils.loadInstalledApps(
                    context, true, null, true);
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) return;
                Set<String> existing = new HashSet<>();
                for (SpoofRule rule : mRules) existing.add(rule.pkg);
                AppPickerDialog.show(requireContext(), R.string.advanced_spoof_pick_app,
                        apps, existing, app -> choosePolicy(app.packageName, "", ""));
            });
        });
    }

    private void choosePolicy(String pkg, String currentGpu, String currentCpu) {
        choosePreset(R.string.advanced_spoof_label_gpu, GPU_DISPLAY, currentGpu,
                gpu -> choosePreset(R.string.advanced_spoof_label_cpu, CPU_DISPLAY,
                        currentCpu, cpu -> {
                            if (gpu.isEmpty() && cpu.isEmpty()) return;
                            upsertRule(new SpoofRule(pkg, gpu, cpu));
                        }));
    }

    private void choosePreset(int titleRes, LinkedHashMap<String, String> display,
            String current, Consumer<String> callback) {
        Context context = getContext();
        if (context == null) return;
        final List<String> keys = new ArrayList<>(display.keySet());
        final String[] labels = new String[keys.size()];
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            labels[i] = key.isEmpty() ? getString(R.string.advanced_spoof_none)
                    : display.get(key);
        }
        int checked = keys.indexOf(current);
        new AlertDialog.Builder(context)
                .setTitle(titleRes)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    callback.accept(keys.get(which));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.VIEW_UNKNOWN;
    }
}
