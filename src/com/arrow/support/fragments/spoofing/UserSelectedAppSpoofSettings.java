/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Per-app device profile spoofing screen. */
public class UserSelectedAppSpoofSettings extends SettingsPreferenceFragment {
    private static final String SPOOFED_APPS_SETTING = "per_apps_device_spoof";
    private static final String SPOOFED_APPS_CACHE_SETTING = "per_apps_device_spoof_cache";
    private static final String SPOOFED_APPS_ENABLED_SETTING = "per_apps_device_spoof_enabled";
    private static final String CUSTOM_SPOOF_PROFILES_SETTING = "custom_spoof_profiles";

    private static final class CustomProfile {
        final String id;
        String name;
        String brand;
        String manufacturer;
        String device;
        String model;
        String fingerprint;
        String product;

        CustomProfile(String id, String name, String brand, String manufacturer,
                String device, String model, String fingerprint, String product) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.brand = brand == null ? "" : brand;
            this.manufacturer = manufacturer == null ? "" : manufacturer;
            this.device = device == null ? "" : device;
            this.model = model == null ? "" : model;
            this.fingerprint = fingerprint == null ? "" : fingerprint;
            this.product = product == null ? "" : product;
        }
    }

    private final LinkedHashMap<String, String> mConfigured = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> mProfileLabelMap = new LinkedHashMap<>();
    private final List<CustomProfile> mCustomProfiles = new ArrayList<>();
    private String[] mProfileValues = new String[0];
    private String[] mProfileLabels = new String[0];
    private boolean mSpoofEnabled = true;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.user_selected_app_spoof);

        mProfileValues = getResources().getStringArray(R.array.perapp_spoof_profile_values);
        mProfileLabels = getResources().getStringArray(R.array.perapp_spoof_profile_labels);
        for (int i = 0; i < mProfileValues.length; i++) {
            mProfileLabelMap.put(mProfileValues[i],
                    i < mProfileLabels.length ? mProfileLabels[i] : mProfileValues[i]);
        }

        loadState();

        SwitchPreference enabledPref = findPreference("user_spoof_enabled");
        if (enabledPref != null) {
            enabledPref.setOnPreferenceChangeListener((preference, newValue) -> {
                setMasterEnabled((Boolean) newValue);
                return true;
            });
        }
        Preference addPref = findPreference("user_spoof_add_apps");
        if (addPref != null) {
            addPref.setOnPreferenceClickListener(preference -> {
                pickAppToAdd();
                return true;
            });
        }
        Preference profilesPref = findPreference("user_spoof_custom_profiles");
        if (profilesPref != null) {
            profilesPref.setOnPreferenceClickListener(preference -> {
                showCustomProfilesManager();
                return true;
            });
        }
        Preference clearPref = findPreference("user_spoof_clear_all");
        if (clearPref != null) {
            clearPref.setOnPreferenceClickListener(preference -> {
                showClearAllConfirm();
                return true;
            });
        }
        refresh();
    }

    private void loadState() {
        mSpoofEnabled = readEnabled();
        mConfigured.clear();
        mConfigured.putAll(readConfigured(mSpoofEnabled));
        mCustomProfiles.clear();
        mCustomProfiles.addAll(readCustomProfiles());
    }

    private Map<String, String> readMapSetting(String key) {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        Context context = getContext();
        if (context == null) return map;
        String stored = Settings.Secure.getString(context.getContentResolver(), key);
        if (stored == null || stored.trim().isEmpty()) return map;
        for (String entry : stored.split(",")) {
            String[] parts = entry.split(":");
            if (parts.length == 2 && !parts[0].trim().isEmpty()
                    && !parts[1].trim().isEmpty()) {
                map.put(parts[0], parts[1]);
            }
        }
        return map;
    }

    private void writeMapSetting(String key, Map<String, String> values) {
        Context context = getContext();
        if (context == null) return;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(entry.getKey()).append(':').append(entry.getValue());
        }
        Settings.Secure.putString(context.getContentResolver(), key, sb.toString());
    }

    private boolean readEnabled() {
        Context context = getContext();
        if (context == null) return true;
        return Settings.Secure.getInt(context.getContentResolver(),
                SPOOFED_APPS_ENABLED_SETTING, 1) == 1;
    }

    private void writeEnabled(boolean enabled) {
        Context context = getContext();
        if (context == null) return;
        Settings.Secure.putInt(context.getContentResolver(),
                SPOOFED_APPS_ENABLED_SETTING, enabled ? 1 : 0);
    }

    private Map<String, String> readConfigured(boolean enabled) {
        if (enabled) {
            Map<String, String> active = readMapSetting(SPOOFED_APPS_SETTING);
            if (!active.isEmpty()) {
                writeMapSetting(SPOOFED_APPS_CACHE_SETTING, active);
                return active;
            }
            return readMapSetting(SPOOFED_APPS_CACHE_SETTING);
        }
        return readMapSetting(SPOOFED_APPS_CACHE_SETTING);
    }

    private void writeConfigured(Map<String, String> values, boolean enabled) {
        writeMapSetting(SPOOFED_APPS_CACHE_SETTING, values);
        if (enabled) {
            writeMapSetting(SPOOFED_APPS_SETTING, values);
        } else {
            writeMapSetting(SPOOFED_APPS_SETTING, new LinkedHashMap<>());
        }
    }

    private void persistConfigured() {
        writeConfigured(mConfigured, mSpoofEnabled);
    }

    private List<CustomProfile> readCustomProfiles() {
        List<CustomProfile> profiles = new ArrayList<>();
        Context context = getContext();
        if (context == null) return profiles;
        String jsonStr = Settings.Secure.getString(context.getContentResolver(),
                CUSTOM_SPOOF_PROFILES_SETTING);
        if (jsonStr == null || jsonStr.trim().isEmpty()) return profiles;
        try {
            JSONArray arr = new JSONArray(jsonStr);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                profiles.add(new CustomProfile(
                        obj.getString("id"),
                        obj.getString("name"),
                        obj.getString("brand"),
                        obj.getString("manufacturer"),
                        obj.getString("device"),
                        obj.getString("model"),
                        obj.optString("fingerprint", ""),
                        obj.optString("product", "")));
            }
        } catch (Exception ignored) {
        }
        return profiles;
    }

    private void writeCustomProfiles(List<CustomProfile> profiles) {
        Context context = getContext();
        if (context == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (CustomProfile profile : profiles) {
                JSONObject obj = new JSONObject();
                obj.put("id", profile.id);
                obj.put("name", profile.name);
                obj.put("brand", profile.brand);
                obj.put("manufacturer", profile.manufacturer);
                obj.put("device", profile.device);
                obj.put("model", profile.model);
                obj.put("fingerprint", profile.fingerprint);
                obj.put("product", profile.product);
                arr.put(obj);
            }
            Settings.Secure.putString(context.getContentResolver(),
                    CUSTOM_SPOOF_PROFILES_SETTING, arr.toString());
        } catch (Exception ignored) {
        }
    }

    private Set<String> allKnownConfiguredPackages() {
        Set<String> keys = new LinkedHashSet<>(mConfigured.keySet());
        keys.addAll(readMapSetting(SPOOFED_APPS_SETTING).keySet());
        keys.addAll(readMapSetting(SPOOFED_APPS_CACHE_SETTING).keySet());
        return keys;
    }

    private void setMasterEnabled(boolean enabled) {
        Set<String> targets = allKnownConfiguredPackages();
        mSpoofEnabled = enabled;
        writeEnabled(enabled);
        if (enabled) {
            Map<String, String> cached = readMapSetting(SPOOFED_APPS_CACHE_SETTING);
            writeMapSetting(SPOOFED_APPS_SETTING, cached);
            mConfigured.clear();
            mConfigured.putAll(cached);
        } else {
            Map<String, String> active = readMapSetting(SPOOFED_APPS_SETTING);
            writeMapSetting(SPOOFED_APPS_CACHE_SETTING, active);
            writeMapSetting(SPOOFED_APPS_SETTING, new LinkedHashMap<>());
            mConfigured.clear();
            mConfigured.putAll(active);
        }
        Context context = getContext();
        if (context != null) {
            for (String pkg : targets) SpoofUtils.stopPackage(context, pkg);
        }
        refresh();
    }

    private void clearAllConfigured() {
        Set<String> targets = allKnownConfiguredPackages();
        mConfigured.clear();
        writeMapSetting(SPOOFED_APPS_CACHE_SETTING, new LinkedHashMap<>());
        writeMapSetting(SPOOFED_APPS_SETTING, new LinkedHashMap<>());
        Context context = getContext();
        if (context != null) {
            for (String pkg : targets) SpoofUtils.stopPackage(context, pkg);
        }
        refresh();
    }

    private void refresh() {
        Context context = getContext();
        if (context == null) return;
        SwitchPreference enabledPref = findPreference("user_spoof_enabled");
        if (enabledPref != null) {
            enabledPref.setChecked(mSpoofEnabled);
            enabledPref.setSummary(mSpoofEnabled
                    ? getString(R.string.app_spoofing_configured_count, mConfigured.size())
                    : getString(R.string.app_spoofing_disabled));
        }
        Preference addPref = findPreference("user_spoof_add_apps");
        if (addPref != null) addPref.setVisible(mSpoofEnabled);
        Preference profilesPref = findPreference("user_spoof_custom_profiles");
        if (profilesPref != null) profilesPref.setVisible(mSpoofEnabled);
        Preference clearPref = findPreference("user_spoof_clear_all");
        if (clearPref != null) {
            clearPref.setVisible(mSpoofEnabled);
            clearPref.setEnabled(!mConfigured.isEmpty());
        }
        PreferenceCategory category = findPreference("user_spoof_configured_category");
        if (category != null) {
            category.removeAll();
            category.setVisible(mSpoofEnabled);
            if (mConfigured.isEmpty()) {
                Preference empty = new Preference(context);
                empty.setTitle(R.string.app_spoofing_no_apps_configured);
                empty.setSelectable(false);
                category.addPreference(empty);
            } else {
                for (Map.Entry<String, String> entry : mConfigured.entrySet()) {
                    final String pkg = entry.getKey();
                    final String profileId = entry.getValue();
                    String appLabel = SpoofUtils.getAppLabel(context.getPackageManager(), pkg);
                    String profileLabel = displayProfileLabel(profileId);
                    Preference pref = new Preference(context);
                    pref.setTitle(appLabel);
                    pref.setSummary(profileLabel + " \u00b7 " + pkg);
                    pref.setOnPreferenceClickListener(p -> {
                        showConfiguredAppOptions(pkg, appLabel);
                        return true;
                    });
                    category.addPreference(pref);
                }
            }
        }
    }

    private String displayProfileLabel(String profileId) {
        for (CustomProfile profile : mCustomProfiles) {
            if (profile.id.equals(profileId)) return profile.name;
        }
        String label = mProfileLabelMap.get(profileId);
        return label != null ? label : profileId;
    }

    private void stopPackage(String pkg) {
        Context context = getContext();
        if (context != null) SpoofUtils.stopPackage(context, pkg);
    }

    private void showConfiguredAppOptions(String pkg, String appLabel) {
        Context context = getContext();
        if (context == null) return;
        String[] options = {
                getString(R.string.app_spoofing_spoof_model),
                getString(R.string.spoof_remove),
        };
        new AlertDialog.Builder(context)
                .setTitle(appLabel)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        chooseProfile(label -> {
                            mConfigured.put(pkg, label);
                            persistConfigured();
                            if (mSpoofEnabled) stopPackage(pkg);
                            refresh();
                        });
                    } else {
                        new AlertDialog.Builder(context)
                                .setTitle(R.string.app_spoofing_remove_title)
                                .setMessage(getString(R.string.app_spoofing_remove_confirm,
                                        appLabel))
                                .setPositiveButton(R.string.spoof_remove, (d, w) -> {
                                    mConfigured.remove(pkg);
                                    persistConfigured();
                                    stopPackage(pkg);
                                    refresh();
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showClearAllConfirm() {
        Context context = getContext();
        if (context == null) return;
        new AlertDialog.Builder(context)
                .setTitle(R.string.app_spoofing_clear_all)
                .setMessage(R.string.app_spoofing_clear_all_confirm)
                .setPositiveButton(R.string.app_spoofing_clear_all, (dialog, which) ->
                        clearAllConfigured())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private interface ProfileCallback {
        void onChosen(String profileId);
    }

    private void chooseProfile(ProfileCallback callback) {
        Context context = getContext();
        if (context == null) return;
        List<String> ids = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (String value : mProfileValues) {
            if ("None".equals(value)) continue;
            ids.add(value);
            String label = mProfileLabelMap.get(value);
            labels.add(label != null ? label : value);
        }
        int builtinCount = ids.size();
        for (CustomProfile profile : mCustomProfiles) {
            ids.add(profile.id);
            labels.add(profile.name);
        }
        labels.add(getString(R.string.add_new_spoof_profile));
        String[] items = labels.toArray(new String[0]);
        new AlertDialog.Builder(context)
                .setTitle(R.string.user_select_spoofing_profile_title)
                .setItems(items, (dialog, which) -> {
                    if (which == builtinCount + mCustomProfiles.size()) {
                        showCustomProfileEditor(null, saved -> chooseProfile(callback));
                    } else {
                        callback.onChosen(ids.get(which));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pickAppToAdd() {
        Context context = getContext();
        if (context == null) return;
        SpoofUtils.runAsync(() -> {
            List<SpoofUtils.AppEntry> apps = SpoofUtils.loadInstalledApps(
                    context, true, null, true);
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) return;
                Set<String> excluded = new HashSet<>(mConfigured.keySet());
                AppPickerDialog.show(requireContext(), R.string.app_spoofing_add_apps,
                        apps, excluded, app -> {
                            chooseProfile(profileId -> {
                                mConfigured.put(app.packageName, profileId);
                                persistConfigured();
                                if (mSpoofEnabled) stopPackage(app.packageName);
                                refresh();
                            });
                        });
            });
        });
    }

    private void showCustomProfilesManager() {
        Context context = getContext();
        if (context == null) return;
        List<String> labels = new ArrayList<>();
        for (CustomProfile profile : mCustomProfiles) labels.add(profile.name);
        labels.add(getString(R.string.add_new_spoof_profile));
        String[] items = labels.toArray(new String[0]);
        new AlertDialog.Builder(context)
                .setTitle(R.string.custom_spoof_profiles_title)
                .setItems(items, (dialog, which) -> {
                    if (which == mCustomProfiles.size()) {
                        showCustomProfileEditor(null, saved -> {
                            refresh();
                            showCustomProfilesManager();
                        });
                    } else {
                        CustomProfile profile = mCustomProfiles.get(which);
                        String[] options = {
                                getString(R.string.spoof_edit),
                                getString(R.string.spoof_remove),
                        };
                        new AlertDialog.Builder(context)
                                .setTitle(profile.name)
                                .setItems(options, (d, w) -> {
                                    if (w == 0) {
                                        showCustomProfileEditor(profile, saved -> {
                                            refresh();
                                            showCustomProfilesManager();
                                        });
                                    } else {
                                        removeCustomProfile(profile);
                                        refresh();
                                        showCustomProfilesManager();
                                    }
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void removeCustomProfile(CustomProfile profile) {
        List<CustomProfile> updated = new ArrayList<>();
        for (CustomProfile p : mCustomProfiles) {
            if (!p.id.equals(profile.id)) updated.add(p);
        }
        writeCustomProfiles(updated);
        mCustomProfiles.clear();
        mCustomProfiles.addAll(updated);
        boolean changed = false;
        Iterator<Map.Entry<String, String>> it = mConfigured.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> entry = it.next();
            if (profile.id.equals(entry.getValue())) {
                it.remove();
                changed = true;
            }
        }
        if (changed) persistConfigured();
    }

    private interface ProfileSaved {
        void onSaved(CustomProfile profile);
    }

    private EditText addField(Context context, LinearLayout container, int hintRes,
            String value, int inputType) {
        EditText field = new EditText(context);
        field.setHint(hintRes);
        field.setText(value);
        field.setSingleLine(true);
        field.setInputType(inputType);
        container.addView(field);
        return field;
    }

    private void showCustomProfileEditor(CustomProfile initial, ProfileSaved callback) {
        Context context = getContext();
        if (context == null) return;
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        ScrollView scroll = new ScrollView(context);
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, 0);
        scroll.addView(container);

        EditText name = addField(context, container, R.string.custom_spoof_profile_name,
                initial != null ? initial.name : "", InputType.TYPE_CLASS_TEXT);
        EditText brand = addField(context, container, R.string.custom_spoof_profile_brand,
                initial != null ? initial.brand : "", InputType.TYPE_CLASS_TEXT);
        EditText manufacturer = addField(context, container,
                R.string.custom_spoof_profile_manufacturer,
                initial != null ? initial.manufacturer : "", InputType.TYPE_CLASS_TEXT);
        EditText device = addField(context, container, R.string.custom_spoof_profile_device,
                initial != null ? initial.device : "", InputType.TYPE_CLASS_TEXT);
        EditText model = addField(context, container, R.string.custom_spoof_profile_model,
                initial != null ? initial.model : "", InputType.TYPE_CLASS_TEXT);
        EditText fingerprint = addField(context, container,
                R.string.custom_spoof_profile_fingerprint,
                initial != null ? initial.fingerprint : "", InputType.TYPE_CLASS_TEXT);
        EditText product = addField(context, container, R.string.custom_spoof_profile_product,
                initial != null ? initial.product : "", InputType.TYPE_CLASS_TEXT);

        final EditText[] required = {name, brand, manufacturer, device, model};
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.add_custom_spoof_profile_title)
                .setView(scroll)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        Runnable validate = () -> {
            boolean valid = true;
            for (EditText field : required) {
                if (field.getText().toString().trim().isEmpty()) {
                    valid = false;
                    break;
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(valid);
        };
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                validate.run();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        };
        for (EditText field : required) field.addTextChangedListener(watcher);

        dialog.setOnShowListener(d -> {
            validate.run();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String id = initial != null ? initial.id
                        : "CUSTOM_" + System.currentTimeMillis();
                CustomProfile profile = new CustomProfile(
                        id,
                        name.getText().toString().trim(),
                        brand.getText().toString().trim(),
                        manufacturer.getText().toString().trim(),
                        device.getText().toString().trim(),
                        model.getText().toString().trim(),
                        fingerprint.getText().toString().trim(),
                        product.getText().toString().trim());
                List<CustomProfile> updated = new ArrayList<>();
                boolean replaced = false;
                for (CustomProfile p : mCustomProfiles) {
                    if (p.id.equals(profile.id)) {
                        updated.add(profile);
                        replaced = true;
                    } else {
                        updated.add(p);
                    }
                }
                if (!replaced) updated.add(profile);
                writeCustomProfiles(updated);
                mCustomProfiles.clear();
                mCustomProfiles.addAll(updated);
                dialog.dismiss();
                callback.onSaved(profile);
            });
        });
        dialog.show();
    }

    private void toast(String msg) {
        Context context = getContext();
        if (context != null) Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.VIEW_UNKNOWN;
    }
}
