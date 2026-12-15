/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Play Integrity Fix (PIF) configuration screen. */
public class PlayIntegrityFix extends SettingsPreferenceFragment {
    private static final String TAG = "PlayIntegrityFix";
    private static final String PIF_CONFIG_KEY = "spoof_pif_config";
    private static final String PIF_CONFIG_NAME = "pif.json";
    private static final String GOOGLE_URL = "https://developer.android.com";
    private static final String FLASH_URL = "https://flash.android.com";
    private static final String FLASH_API = "https://content-flashstation-pa.googleapis.com/v1/builds";
    private static final String PIXEL_BULLETIN_URL = "https://source.android.com/docs/security/bulletin/pixel";
    private static final String VENDING_PACKAGE = "com.android.vending";
    private static final String PHOTOS_PACKAGE = "com.google.android.apps.photos";
    private static final int REQUEST_IMPORT = 3001;

    private static final LinkedHashMap<String, String> DEVICE_MODEL_MAP = new LinkedHashMap<>();
    static {
        DEVICE_MODEL_MAP.put("oriole", "Pixel 6");
        DEVICE_MODEL_MAP.put("raven", "Pixel 6 Pro");
        DEVICE_MODEL_MAP.put("bluejay", "Pixel 6a");
        DEVICE_MODEL_MAP.put("panther", "Pixel 7");
        DEVICE_MODEL_MAP.put("cheetah", "Pixel 7 Pro");
        DEVICE_MODEL_MAP.put("lynx", "Pixel 7a");
        DEVICE_MODEL_MAP.put("shiba", "Pixel 8");
        DEVICE_MODEL_MAP.put("tangorpro", "Pixel Tablet");
        DEVICE_MODEL_MAP.put("felix", "Pixel Fold");
        DEVICE_MODEL_MAP.put("husky", "Pixel 8 Pro");
        DEVICE_MODEL_MAP.put("akita", "Pixel 8a");
        DEVICE_MODEL_MAP.put("tokay", "Pixel 9");
        DEVICE_MODEL_MAP.put("caiman", "Pixel 9 Pro");
        DEVICE_MODEL_MAP.put("komodo", "Pixel 9 Pro XL");
        DEVICE_MODEL_MAP.put("comet", "Pixel 9 Pro Fold");
        DEVICE_MODEL_MAP.put("tegu", "Pixel 9a");
        DEVICE_MODEL_MAP.put("frankel", "Pixel 10");
        DEVICE_MODEL_MAP.put("blazer", "Pixel 10 Pro");
        DEVICE_MODEL_MAP.put("mustang", "Pixel 10 Pro XL");
        DEVICE_MODEL_MAP.put("rango", "Pixel 10 Pro Fold");
        DEVICE_MODEL_MAP.put("stallion", "Pixel 10a");
    }

    private enum PifChannel { LATEST_RELEASE, CANARY }

    private static final class PifDevice {
        final String product;
        final String device;
        final String model;
        final String otaUrl;

        PifDevice(String product, String device, String model, String otaUrl) {
            this.product = product;
            this.device = device;
            this.model = model;
            this.otaUrl = otaUrl;
        }
    }

    private static final class PifFetchResult {
        final boolean success;
        final String model;
        final JSONObject pifData;
        final String message;

        private PifFetchResult(boolean success, String model, JSONObject pifData, String message) {
            this.success = success;
            this.model = model;
            this.pifData = pifData;
            this.message = message;
        }

        static PifFetchResult success(String model, JSONObject data) {
            return new PifFetchResult(true, model, data, null);
        }

        static PifFetchResult error(String message) {
            return new PifFetchResult(false, null, null, message);
        }
    }

    private static final class DeviceFetch {
        final List<PifDevice> devices;
        final String apiKey;

        DeviceFetch(List<PifDevice> devices, String apiKey) {
            this.devices = devices;
            this.apiKey = apiKey;
        }
    }

    private Map<String, String> mActiveConfigData = new LinkedHashMap<>();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.play_integrity_fix);

        Preference fetchAuto = findPreference("pif_fetch_auto");
        if (fetchAuto != null) {
            fetchAuto.setOnPreferenceClickListener(preference -> {
                fetchAutomaticProfile();
                return true;
            });
        }
        Preference fetchBeta = findPreference("pif_fetch_beta");
        if (fetchBeta != null) {
            fetchBeta.setOnPreferenceClickListener(preference -> {
                showChannelSelectionDialog();
                return true;
            });
        }
        Preference importPref = findPreference("pif_import_config");
        if (importPref != null) {
            importPref.setOnPreferenceClickListener(preference -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                startActivityForResult(intent, REQUEST_IMPORT);
                return true;
            });
        }
        Preference deletePref = findPreference("pif_delete_config");
        if (deletePref != null) {
            deletePref.setOnPreferenceClickListener(preference -> {
                showDeleteDialog();
                return true;
            });
        }
        SwitchPreference photos = findPreference("spoof_pif_photos");
        if (photos != null) {
            photos.setOnPreferenceChangeListener((preference, newValue) -> {
                killPackage(PHOTOS_PACKAGE);
                killPackage(VENDING_PACKAGE);
                return true;
            });
        }
        refreshStatus();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_IMPORT && resultCode == Activity.RESULT_OK
                && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            Context context = getContext();
            if (context == null) return;
            SpoofUtils.runAsync(() -> {
                try {
                    String content;
                    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IllegalArgumentException("Cannot read config");
                        content = SpoofUtils.readAll(in);
                    }
                    final String normalized = normalizePifPayload(content);
                    boolean ok = Settings.Secure.putString(context.getContentResolver(),
                            PIF_CONFIG_KEY, normalized);
                    if (!ok) throw new IllegalStateException("Could not save profile");
                    killPackage(VENDING_PACKAGE);
                    SpoofUtils.runOnUi(() -> {
                        if (!isAdded()) return;
                        toast(getString(R.string.pif_imported_as, PIF_CONFIG_NAME));
                        refreshStatus();
                    });
                } catch (Exception e) {
                    SpoofUtils.runOnUi(() -> {
                        if (isAdded()) {
                            toast(getString(R.string.pif_failed,
                                    e.getMessage() != null ? e.getMessage() : ""));
                        }
                    });
                }
            });
        }
    }

    private void refreshStatus() {
        Context context = getContext();
        if (context == null) return;
        String content = Settings.Secure.getStringForUser(context.getContentResolver(),
                PIF_CONFIG_KEY, UserHandle.USER_CURRENT);
        mActiveConfigData = (content != null && !content.isEmpty())
                ? readConfigData(content) : new LinkedHashMap<>();
        boolean exists = !mActiveConfigData.isEmpty();

        Preference activePref = findPreference("pif_active_config");
        if (activePref != null) {
            if (exists) {
                String model = mActiveConfigData.containsKey("MODEL")
                        ? mActiveConfigData.get("MODEL") : "";
                String fingerprint = mActiveConfigData.containsKey("FINGERPRINT")
                        ? mActiveConfigData.get("FINGERPRINT") : "";
                activePref.setTitle(PIF_CONFIG_NAME);
                if (!model.isEmpty()) {
                    activePref.setSummary("MODEL: " + model
                            + (!fingerprint.isEmpty() ? "\nFINGERPRINT: " + fingerprint : ""));
                } else {
                    activePref.setSummary(R.string.pif_config_loaded);
                }
            } else {
                activePref.setTitle(R.string.pif_active_config);
                activePref.setSummary(R.string.pif_no_config);
            }
        }
        Preference deletePref = findPreference("pif_delete_config");
        if (deletePref != null) deletePref.setEnabled(exists);
        populateConfigDetails(mActiveConfigData);
    }

    private void populateConfigDetails(Map<String, String> data) {
        PreferenceCategory category = findPreference("pif_config_details_category");
        Context context = getContext();
        if (category == null || context == null) return;
        category.removeAll();
        if (data.isEmpty()) return;
        final String[] displayOrder = {
                "MODEL", "MANUFACTURER", "BRAND", "PRODUCT", "DEVICE",
                "FINGERPRINT", "SECURITY_PATCH", "ID", "RELEASE", "DEVICE_INITIAL_SDK_INT"
        };
        Set<String> shown = new HashSet<>();
        for (String key : displayOrder) {
            shown.add(key);
            if (!data.containsKey(key)) continue;
            Preference pref = new Preference(context);
            pref.setTitle(key);
            pref.setSummary(data.get(key));
            pref.setSelectable(false);
            category.addPreference(pref);
        }
        for (Map.Entry<String, String> entry : data.entrySet()) {
            String key = entry.getKey();
            if (shown.contains(key) || key.startsWith("spoof")
                    || "DEBUG".equals(key) || "verboseLogs".equals(key)) {
                continue;
            }
            Preference pref = new Preference(context);
            pref.setTitle(key);
            pref.setSummary(entry.getValue());
            pref.setSelectable(false);
            category.addPreference(pref);
        }
    }

    private void showDeleteDialog() {
        Context context = getContext();
        if (context == null) return;
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.pif_delete_title, PIF_CONFIG_NAME))
                .setMessage(R.string.pif_delete_message)
                .setPositiveButton(R.string.pif_delete, (dialog, which) -> {
                    try {
                        Settings.Secure.putString(context.getContentResolver(),
                                PIF_CONFIG_KEY, null);
                        toast(getString(R.string.pif_deleted, PIF_CONFIG_NAME));
                        refreshStatus();
                    } catch (Exception e) {
                        toast(getString(R.string.pif_failed,
                                e.getMessage() != null ? e.getMessage() : ""));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void setActionsEnabled(boolean enabled) {
        String[] actions = {"pif_fetch_auto", "pif_fetch_beta", "pif_import_config",
                "pif_delete_config"};
        for (String key : actions) {
            Preference p = findPreference(key);
            if (p != null) p.setEnabled(enabled);
        }
        if (enabled) refreshStatus();
    }

    private void fetchAutomaticProfile() {
        Context context = getContext();
        if (context == null) return;
        final Preference fetchPref = findPreference("pif_fetch_auto");
        setActionsEnabled(false);
        if (fetchPref != null) fetchPref.setSummary(R.string.pif_fetching);
        SpoofUtils.runAsync(() -> {
            PifFetchResult result;
            try {
                result = fetchAutomaticPif();
            } catch (Exception e) {
                result = PifFetchResult.error(e.getMessage() != null ? e.getMessage() : "");
            }
            final PifFetchResult finalResult = result;
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) return;
                if (finalResult.success) {
                    try {
                        String encoded = finalResult.pifData.toString(2);
                        if (!Settings.Secure.putString(requireContext().getContentResolver(),
                                PIF_CONFIG_KEY, encoded)) {
                            toast(getString(R.string.pif_failed, "Could not save profile"));
                        } else {
                            killPackage(VENDING_PACKAGE);
                            toast(getString(R.string.pif_auto_applied, finalResult.model));
                        }
                    } catch (Exception e) {
                        toast(getString(R.string.pif_failed,
                                e.getMessage() != null ? e.getMessage() : ""));
                    }
                } else {
                    toast(getString(R.string.pif_failed, finalResult.message));
                }
                if (fetchPref != null) fetchPref.setSummary(R.string.pif_fetch_auto_summary);
                setActionsEnabled(true);
            });
        });
    }

    private void showChannelSelectionDialog() {
        Context context = getContext();
        if (context == null) return;
        String[] channels = {
                getString(R.string.pif_channel_latest_release),
                getString(R.string.pif_channel_canary_release)
        };
        new AlertDialog.Builder(context)
                .setTitle(R.string.pif_select_channel)
                .setItems(channels, (dialog, which) -> {
                    PifChannel channel = which == 0 ? PifChannel.LATEST_RELEASE
                            : PifChannel.CANARY;
                    fetchDevicesForChannel(channel);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void fetchDevicesForChannel(PifChannel channel) {
        Context context = getContext();
        if (context == null) return;
        final Preference fetchPref = findPreference("pif_fetch_beta");
        if (fetchPref != null) {
            fetchPref.setSummary(R.string.pif_fetching);
            fetchPref.setEnabled(false);
        }
        Preference autoPref = findPreference("pif_fetch_auto");
        if (autoPref != null) autoPref.setEnabled(false);

        SpoofUtils.runAsync(() -> {
            DeviceFetch fetch;
            String error = null;
            try {
                if (channel == PifChannel.LATEST_RELEASE) {
                    fetch = new DeviceFetch(fetchAvailableDevices(), null);
                } else {
                    fetch = fetchAvailableCanaryDevices();
                }
            } catch (Exception e) {
                fetch = null;
                error = e.getMessage() != null ? e.getMessage() : "";
            }
            final DeviceFetch finalFetch = fetch;
            final String finalError = error;
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) return;
                if (finalFetch == null) {
                    toast(getString(R.string.pif_failed, finalError));
                } else if (finalFetch.devices.isEmpty()) {
                    toast(getString(R.string.pif_failed, "No devices found"));
                } else if (channel == PifChannel.CANARY
                        && (finalFetch.apiKey == null || finalFetch.apiKey.isEmpty())) {
                    toast(getString(R.string.pif_failed,
                            "Failed to extract Flash Tool API key"));
                } else {
                    final String[] modelNames = new String[finalFetch.devices.size()];
                    for (int i = 0; i < modelNames.length; i++) {
                        modelNames[i] = finalFetch.devices.get(i).model;
                    }
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.pif_select_device)
                            .setItems(modelNames, (dialog, which) ->
                                    generateAndSavePif(finalFetch.devices.get(which), channel,
                                            finalFetch.apiKey))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                    if (fetchPref != null) {
                        fetchPref.setSummary(R.string.pif_fetch_pixel_beta_summary);
                        fetchPref.setEnabled(true);
                    }
                    if (autoPref != null) autoPref.setEnabled(true);
                }
                if (finalFetch == null || finalFetch.devices.isEmpty()
                        || (channel == PifChannel.CANARY
                            && (finalFetch.apiKey == null || finalFetch.apiKey.isEmpty()))) {
                    if (fetchPref != null) {
                        fetchPref.setSummary(R.string.pif_fetch_pixel_beta_summary);
                        fetchPref.setEnabled(true);
                    }
                    if (autoPref != null) autoPref.setEnabled(true);
                }
            });
        });
    }

    private void generateAndSavePif(PifDevice device, PifChannel channel, String apiKey) {
        Context context = getContext();
        if (context == null) return;
        final Preference fetchPref = findPreference("pif_fetch_beta");
        if (fetchPref != null) {
            fetchPref.setSummary(R.string.pif_generating);
            fetchPref.setEnabled(false);
        }
        Preference autoPref = findPreference("pif_fetch_auto");
        if (autoPref != null) autoPref.setEnabled(false);

        SpoofUtils.runAsync(() -> {
            PifFetchResult result;
            try {
                if (channel == PifChannel.LATEST_RELEASE) {
                    result = buildPifFromDevice(device);
                } else {
                    result = buildCanaryPifFromDevice(device, apiKey != null ? apiKey : "");
                }
            } catch (Exception e) {
                result = PifFetchResult.error(e.getMessage() != null ? e.getMessage() : "");
            }
            final PifFetchResult finalResult = result;
            SpoofUtils.runOnUi(() -> {
                if (!isAdded()) return;
                if (finalResult.success) {
                    try {
                        Settings.Secure.putString(requireContext().getContentResolver(),
                                PIF_CONFIG_KEY, finalResult.pifData.toString(2));
                        killPackage(VENDING_PACKAGE);
                        toast(getString(R.string.pif_fetched_model, finalResult.model));
                    } catch (Exception e) {
                        toast(getString(R.string.pif_failed,
                                e.getMessage() != null ? e.getMessage() : ""));
                    }
                } else {
                    toast(getString(R.string.pif_failed, finalResult.message));
                }
                if (fetchPref != null) {
                    fetchPref.setSummary(R.string.pif_fetch_pixel_beta_summary);
                    fetchPref.setEnabled(true);
                }
                if (autoPref != null) autoPref.setEnabled(true);
                refreshStatus();
            });
        });
    }

    private void killPackage(String pkg) {
        Context context = getContext();
        if (context == null) return;
        SpoofUtils.stopPackage(context, pkg);
    }

    private void toast(String msg) {
        Context context = getContext();
        if (context != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.VIEW_UNKNOWN;
    }

    // ---------------------------------------------------------------------
    // Config parsing / normalization
    // ---------------------------------------------------------------------

    private static Map<String, String> readConfigData(String content) {
        Map<String, String> result = new LinkedHashMap<>();
        try {
            String trimmed = content.trim();
            if (trimmed.startsWith("{")) {
                JSONObject json = new JSONObject(trimmed);
                Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    result.put(key, json.optString(key, ""));
                }
            } else {
                for (String line : trimmed.split("\n")) {
                    String l = line.trim();
                    if (l.isEmpty() || l.startsWith("#") || l.startsWith("//")) continue;
                    int eq = l.indexOf('=');
                    if (eq > 0) {
                        result.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to read config", e);
            return new LinkedHashMap<>();
        }
        return result;
    }

    private static String normalizePifPayload(String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "{}";
        if (trimmed.startsWith("{")) return trimmed;
        try {
            JSONObject json = new JSONObject();
            for (String line : trimmed.split("\n")) {
                String stripped = line.trim();
                if (stripped.isEmpty() || stripped.startsWith("#")
                        || stripped.startsWith("//")) continue;
                int eq = stripped.indexOf('=');
                if (eq > 0) {
                    String key = stripped.substring(0, eq).trim();
                    String value = stripped.substring(eq + 1).trim();
                    int hash = value.indexOf('#');
                    if (hash >= 0) value = value.substring(0, hash).trim();
                    if (!key.isEmpty()) json.put(key, value);
                }
            }
            return json.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    // ---------------------------------------------------------------------
    // PIF fetching helpers
    // ---------------------------------------------------------------------

    private static PifFetchResult parseAutomaticProfile(String raw, String device)
            throws Exception {
        Map<String, String> fields = readConfigData(raw);
        String fingerprint = fields.containsKey("FINGERPRINT") ? fields.get("FINGERPRINT") : "";
        Pattern fpPattern = Pattern.compile(
                "google/(" + device + "_beta)/(" + device
                        + "):(CANARY|[0-9]+)/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+):user/release-keys");
        Matcher matcher = fpPattern.matcher(fingerprint);
        if (!matcher.matches()) throw new IllegalArgumentException("Invalid Pixel fingerprint");
        String model = fields.containsKey("MODEL") ? fields.get("MODEL") : "";
        if (!model.equals(DEVICE_MODEL_MAP.get(device))) {
            throw new IllegalArgumentException("Unexpected Pixel model");
        }
        if (!"Google".equals(fields.get("MANUFACTURER"))) {
            throw new IllegalArgumentException("Invalid manufacturer");
        }
        String patch = fields.containsKey("SECURITY_PATCH") ? fields.get("SECURITY_PATCH") : "";
        LocalDate.parse(patch);
        Integer initialSdk = null;
        try {
            if (fields.containsKey("DEVICE_INITIAL_SDK_INT")) {
                initialSdk = Integer.parseInt(fields.get("DEVICE_INITIAL_SDK_INT"));
            }
        } catch (NumberFormatException ignored) {
        }
        if (initialSdk == null || initialSdk < 21 || initialSdk > 100) {
            throw new IllegalArgumentException("Invalid initial SDK");
        }
        String id = matcher.group(4);
        String release = matcher.group(3);
        JSONObject json = new JSONObject();
        json.put("TYPE", "user");
        json.put("TAGS", "release-keys");
        json.put("ID", id);
        json.put("BRAND", "google");
        json.put("DEVICE", device);
        json.put("FINGERPRINT", fingerprint);
        json.put("MANUFACTURER", "Google");
        json.put("MODEL", model);
        json.put("PRODUCT", matcher.group(1));
        json.put("RELEASE", "CANARY".equals(release) ? releaseForBuildId(id) : release);
        json.put("SECURITY_PATCH", patch);
        json.put("DEVICE_INITIAL_SDK_INT", String.valueOf(initialSdk));
        json.put("SDK_INT", "32");
        json.put("DEBUG", false);
        return PifFetchResult.success(model, json);
    }

    private static PifFetchResult fetchAutomaticPif() {
        String[] sources = {
                "https://raw.githubusercontent.com/KOWX712/PlayIntegrityFix/bot/device_prop",
                "https://fastly.jsdelivr.net/gh/KOWX712/PlayIntegrityFix@bot/device_prop"
        };
        List<String> devices = new ArrayList<>(DEVICE_MODEL_MAP.keySet());
        Collections.shuffle(devices);
        if (devices.size() > 4) devices = devices.subList(0, 4);
        for (String device : devices) {
            for (String source : sources) {
                try {
                    String url = source + "/" + device + "_beta.prop";
                    HttpURLConnection conn = openConnection(url, 10000, 10000);
                    String raw;
                    try (InputStream in = conn.getInputStream()) {
                        byte[] bytes = readLimited(in, 16385);
                        if (bytes.length > 16384) {
                            throw new IllegalArgumentException("Profile too large");
                        }
                        raw = new String(bytes, StandardCharsets.UTF_8);
                    } finally {
                        conn.disconnect();
                    }
                    return parseAutomaticProfile(raw, device);
                } catch (Exception ignored) {
                }
            }
        }
        DeviceFetch canary = fetchAvailableCanaryDevices();
        if (canary.apiKey != null && !canary.apiKey.isEmpty()) {
            List<PifDevice> shuffled = new ArrayList<>(canary.devices);
            Collections.shuffle(shuffled);
            if (shuffled.size() > 4) shuffled = shuffled.subList(0, 4);
            for (PifDevice device : shuffled) {
                PifFetchResult result = buildCanaryPifFromDevice(device, canary.apiKey);
                if (result.success) {
                    String initialSdk;
                    switch (device.device) {
                        case "oriole":
                        case "raven":
                            initialSdk = "31";
                            break;
                        case "bluejay":
                            initialSdk = "32";
                            break;
                        case "panther":
                        case "cheetah":
                        case "lynx":
                        case "felix":
                        case "tangorpro":
                            initialSdk = "33";
                            break;
                        case "shiba":
                        case "husky":
                        case "akita":
                        case "tokay":
                        case "caiman":
                        case "komodo":
                        case "comet":
                            initialSdk = "34";
                            break;
                        case "tegu":
                        case "stallion":
                            initialSdk = "35";
                            break;
                        case "frankel":
                        case "blazer":
                        case "mustang":
                        case "rango":
                            initialSdk = "36";
                            break;
                        default:
                            continue;
                    }
                    try {
                        result.pifData.put("DEVICE_INITIAL_SDK_INT", initialSdk);
                    } catch (Exception ignored) {
                    }
                    return result;
                }
            }
        }
        return PifFetchResult.error(
                "Could not fetch a profile. Current configuration kept.");
    }

    private static HttpURLConnection openConnection(String url, int connectTimeout,
            int readTimeout) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(connectTimeout);
        conn.setReadTimeout(readTimeout);
        return conn;
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[512];
        int total = 0;
        int read;
        while (total < maxBytes && (read = in.read(buf, 0, Math.min(buf.length, maxBytes - total)))
                != -1) {
            out.write(buf, 0, read);
            total += read;
        }
        return out.toByteArray();
    }

    private static String readUrl(String url) throws Exception {
        HttpURLConnection conn = openConnection(url, 15000, 15000);
        try (InputStream in = conn.getInputStream()) {
            return SpoofUtils.readAll(in);
        } finally {
            conn.disconnect();
        }
    }

    private static String fetchPartialUrl(String url, int maxBytes) throws Exception {
        HttpURLConnection conn = openConnection(url, 15000, 15000);
        try (InputStream in = conn.getInputStream()) {
            byte[] bytes = readLimited(in, maxBytes);
            return new String(bytes, StandardCharsets.ISO_8859_1);
        } finally {
            conn.disconnect();
        }
    }

    private static List<PifDevice> fetchAvailableDevices() {
        try {
            String versionsHtml = readUrl(GOOGLE_URL + "/about/versions");
            Matcher vm = Pattern.compile(
                    "https://developer\\.android\\.com/about/versions/(\\d+)")
                    .matcher(versionsHtml);
            Set<Integer> known = new HashSet<>();
            while (vm.find()) known.add(Integer.parseInt(vm.group(1)));
            if (known.isEmpty()) return new ArrayList<>();
            List<Integer> sortedKnown = new ArrayList<>(known);
            Collections.sort(sortedKnown, Collections.reverseOrder());
            int maxVersion = sortedKnown.get(0);
            List<Integer> versions = new ArrayList<>();
            versions.add(maxVersion + 1);
            versions.addAll(sortedKnown);

            for (int version : versions) {
                try {
                    String otaHtml = readUrl(
                            GOOGLE_URL + "/about/versions/" + version + "/download-ota");
                    Matcher om = Pattern.compile(
                            "href=\"(https://dl\\.google\\.com/[^\"]*ota/([^/\"]+_beta)[^\"]*?)\"")
                            .matcher(otaHtml);
                    List<String[]> otaList = new ArrayList<>();
                    while (om.find()) otaList.add(new String[]{om.group(1), om.group(2)});
                    if (otaList.isEmpty()) continue;
                    List<PifDevice> devices = new ArrayList<>();
                    Set<String> seen = new HashSet<>();
                    for (String[] item : otaList) {
                        String otaUrl = item[0];
                        String product = item[1];
                        String device = product.replace("_beta", "");
                        if (!seen.add(device)) continue;
                        String model = DEVICE_MODEL_MAP.containsKey(device)
                                ? DEVICE_MODEL_MAP.get(device) : device;
                        devices.add(new PifDevice(product, device, model, otaUrl));
                    }
                    if (!devices.isEmpty()) return devices;
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return new ArrayList<>();
    }

    private static String releaseForBuildId(String buildId) {
        String id = buildId == null ? "" : buildId;
        String[] r14 = {"AP2", "AP1", "UP1", "UD1", "UQ1"};
        String[] r15 = {"AP3", "AP4", "BP1", "BP2", "VP1"};
        String[] r16 = {"CP1", "CP2", "CP3", "WP1", "WP2"};
        for (String p : r14) if (id.startsWith(p)) return "14";
        for (String p : r15) if (id.startsWith(p)) return "15";
        for (String p : r16) if (id.startsWith(p)) return "16";
        return "17";
    }

    private static PifFetchResult buildPifFromDevice(PifDevice pifDevice) {
        try {
            String partial = fetchPartialUrl(pifDevice.otaUrl, 4096);
            Matcher fm = Pattern.compile("post-build=(.*)").matcher(partial);
            if (!fm.find()) return PifFetchResult.error("Could not extract fingerprint");
            String fingerprint = fm.group(1).trim();
            Matcher sm = Pattern.compile("security-patch-level=(.*)").matcher(partial);
            if (!sm.find()) return PifFetchResult.error("Could not extract security patch");
            String securityPatch = sm.group(1).trim();

            String[] fpParts = fingerprint.split("/");
            String buildId = fpParts.length > 3 ? fpParts[3] : "";
            String release = "";
            if (fpParts.length > 2) {
                int colon = fpParts[2].indexOf(':');
                release = colon >= 0 ? fpParts[2].substring(colon + 1) : "";
            }
            if (release.isEmpty()) release = releaseForBuildId(buildId);

            JSONObject pifJson = new JSONObject();
            pifJson.put("TYPE", "user");
            pifJson.put("TAGS", "release-keys");
            pifJson.put("ID", buildId);
            pifJson.put("BRAND", "google");
            pifJson.put("DEVICE", pifDevice.device);
            pifJson.put("FINGERPRINT", fingerprint);
            pifJson.put("MANUFACTURER", "Google");
            pifJson.put("MODEL", pifDevice.model);
            pifJson.put("PRODUCT", pifDevice.product);
            pifJson.put("RELEASE", release);
            pifJson.put("SECURITY_PATCH", securityPatch);
            pifJson.put("DEVICE_INITIAL_SDK_INT", "21");
            pifJson.put("DEBUG", false);
            pifJson.put("SDK_INT", "32");
            return PifFetchResult.success(pifDevice.model, pifJson);
        } catch (Exception e) {
            return PifFetchResult.error("Failed: " + e.getMessage());
        }
    }

    private static DeviceFetch fetchAvailableCanaryDevices() {
        try {
            String versionsHtml = readUrl(GOOGLE_URL + "/about/versions");
            Matcher vm = Pattern.compile(
                    "https://developer\\.android\\.com/about/versions/(\\d+)")
                    .matcher(versionsHtml);
            Set<Integer> known = new HashSet<>();
            while (vm.find()) known.add(Integer.parseInt(vm.group(1)));
            if (known.isEmpty()) return new DeviceFetch(new ArrayList<>(), null);
            List<Integer> sortedKnown = new ArrayList<>(known);
            Collections.sort(sortedKnown, Collections.reverseOrder());
            int maxVersion = sortedKnown.get(0);
            List<Integer> versions = new ArrayList<>();
            versions.add(maxVersion + 1);
            versions.addAll(sortedKnown);

            Pattern rowPattern = Pattern.compile(
                    "<tr id=\"([^\"]+)\">\\s*<td[^>]*>([^<]+)</td>",
                    Pattern.DOTALL);

            for (int version : versions) {
                try {
                    String latestHtml = readUrl(GOOGLE_URL + "/about/versions/" + version);
                    Matcher qm = Pattern.compile(
                            "href=\"(/about/versions/" + version
                                    + "/qpr(\\d+)/download-ota)\"")
                            .matcher(latestHtml);
                    int bestQpr = -1;
                    String qprPath = null;
                    while (qm.find()) {
                        int qpr = Integer.parseInt(qm.group(2));
                        if (qpr > bestQpr) {
                            bestQpr = qpr;
                            qprPath = qm.group(1);
                        }
                    }
                    if (qprPath == null) continue;
                    String fiHtml = readUrl(GOOGLE_URL + qprPath);
                    List<PifDevice> devices = new ArrayList<>();
                    Set<String> seen = new HashSet<>();
                    Matcher rm = rowPattern.matcher(fiHtml);
                    while (rm.find()) {
                        String device = rm.group(1);
                        if (!seen.add(device)) continue;
                        String model = rm.group(2).trim();
                        if (model.isEmpty()) {
                            model = DEVICE_MODEL_MAP.containsKey(device)
                                    ? DEVICE_MODEL_MAP.get(device) : device;
                        }
                        devices.add(new PifDevice(device + "_beta", device, model, ""));
                    }
                    if (devices.isEmpty()) continue;
                    String flashHtml = readUrl(FLASH_URL);
                    Matcher km = Pattern.compile("AIza[0-9A-Za-z_-]{35}").matcher(flashHtml);
                    String apiKey = km.find() ? km.group(0) : null;
                    return new DeviceFetch(devices, apiKey);
                } catch (Exception ignored) {
                }
            }
            return new DeviceFetch(new ArrayList<>(), null);
        } catch (Exception e) {
            Log.e(TAG, "Canary device fetch failed", e);
            return new DeviceFetch(new ArrayList<>(), null);
        }
    }

    private static PifFetchResult buildCanaryPifFromDevice(PifDevice pifDevice, String apiKey) {
        try {
            if (apiKey.isEmpty()) return PifFetchResult.error("Flash Tool API key unavailable");
            String buildsUrl = FLASH_API + "?product=" + pifDevice.product + "&key=" + apiKey;
            HttpURLConnection conn = openConnection(buildsUrl, 15000, 15000);
            conn.setRequestProperty("Referer", FLASH_URL);
            conn.setRequestProperty("X-Goog-Api-Key", apiKey);
            String buildsJson;
            try (InputStream in = conn.getInputStream()) {
                buildsJson = SpoofUtils.readAll(in);
            } finally {
                conn.disconnect();
            }
            JSONObject root = new JSONObject(buildsJson);
            org.json.JSONArray buildsArray = root.optJSONArray("flashstationBuild");
            if (buildsArray == null) {
                return PifFetchResult.error(
                        "No flashstationBuild array in Flash Tool response");
            }
            String id = null;
            String incremental = null;
            String canaryId = null;
            for (int i = buildsArray.length() - 1; i >= 0; i--) {
                JSONObject b = buildsArray.optJSONObject(i);
                if (b == null) continue;
                JSONObject meta = b.optJSONObject("previewMetadata");
                if (meta == null || !meta.optBoolean("canary")) continue;
                String rc = b.optString("releaseCandidateName");
                String bid = b.optString("buildId");
                if (rc.isEmpty() || bid.isEmpty()) continue;
                id = rc;
                incremental = bid;
                String metaId = meta.optString("id");
                canaryId = metaId.contains("canary-") ? metaId : null;
                break;
            }
            if (id == null || incremental == null) {
                return PifFetchResult.error(
                        "No canary build found for " + pifDevice.product);
            }
            String fingerprint = "google/" + pifDevice.product + "/" + pifDevice.device
                    + ":CANARY/" + id + "/" + incremental + ":user/release-keys";
            String canaryMonth = null;
            if (canaryId != null) {
                Matcher cm = Pattern.compile("canary-(\\d{4})(\\d{2})").matcher(canaryId);
                if (cm.find()) canaryMonth = cm.group(1) + "-" + cm.group(2);
            }
            if (canaryMonth == null) {
                return PifFetchResult.error("Failed to derive canary month id");
            }
            String securityPatch;
            try {
                String bulletinHtml = readUrl(PIXEL_BULLETIN_URL);
                Matcher pm = Pattern.compile("<td>(" + canaryMonth + "-\\d{2})</td>")
                        .matcher(bulletinHtml);
                securityPatch = pm.find() ? pm.group(1) : canaryMonth + "-05";
            } catch (Exception e) {
                Log.d(TAG, "Bulletin fetch failed, using estimated patch: " + e.getMessage());
                securityPatch = canaryMonth + "-05";
            }
            JSONObject pifJson = new JSONObject();
            pifJson.put("TYPE", "user");
            pifJson.put("TAGS", "release-keys");
            pifJson.put("ID", id);
            pifJson.put("BRAND", "google");
            pifJson.put("DEVICE", pifDevice.device);
            pifJson.put("FINGERPRINT", fingerprint);
            pifJson.put("MANUFACTURER", "Google");
            pifJson.put("MODEL", pifDevice.model);
            pifJson.put("PRODUCT", pifDevice.product);
            pifJson.put("RELEASE", releaseForBuildId(id));
            pifJson.put("SECURITY_PATCH", securityPatch);
            pifJson.put("DEVICE_INITIAL_SDK_INT", "32");
            pifJson.put("DEBUG", false);
            pifJson.put("SDK_INT", "32");
            return PifFetchResult.success(pifDevice.model, pifJson);
        } catch (Exception e) {
            return PifFetchResult.error("Failed: " + e.getMessage());
        }
    }
}
