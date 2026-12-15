/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** TrickyStore keybox, target and patch configuration screen. */
public class TrickyStore extends SettingsPreferenceFragment {
    private static final String KEYBOX_KEY = "spoof_trickystore_keybox";
    private static final String TARGET_KEY = TrickyStoreAppSettings.TARGET_KEY;
    static final String PATCH_KEY = "spoof_trickystore_patch";
    private static final String VENDING_PACKAGE = "com.android.vending";
    private static final String DROIDGUARD_PACKAGE = "com.google.android.gms.unstable";
    private static final String GMS_PACKAGE = "com.google.android.gms";
    private static final String RKPD_PACKAGE = "com.google.android.rkpdapp";
    private static final int REQUEST_KEYBOX = 3101;
    private static final int REQUEST_TARGETS = 3102;
    private static final int MAX_KEYBOX_BYTES = 1024 * 1024;

    private DuckRkpController mRkpController;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.tricky_store);
        mRkpController = new DuckRkpController(this, this::refreshStatus);
        mRkpController.start();

        Preference importPref = findPreference("ts_import_keybox");
        if (importPref != null) {
            importPref.setEnabled(UserHandle.myUserId() == UserHandle.USER_SYSTEM);
            importPref.setOnPreferenceClickListener(preference -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                startActivityForResult(intent, REQUEST_KEYBOX);
                return true;
            });
        }
        Preference deletePref = findPreference("ts_delete_keybox");
        if (deletePref != null) {
            deletePref.setOnPreferenceClickListener(preference -> {
                showDeleteKeyboxDialog();
                return true;
            });
        }
        Preference patchPref = findPreference("ts_security_patch");
        if (patchPref != null) {
            patchPref.setOnPreferenceClickListener(preference -> {
                showPatchDateDialog();
                return true;
            });
        }
        Preference importTargets = findPreference("ts_import_targets");
        if (importTargets != null) {
            importTargets.setOnPreferenceClickListener(preference -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("text/*");
                startActivityForResult(intent, REQUEST_TARGETS);
                return true;
            });
        }
        refreshStatus();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mRkpController != null) mRkpController.resume();
        refreshStatus();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (mRkpController != null) mRkpController.pause();
    }

    @Override
    public void onDestroy() {
        if (mRkpController != null) mRkpController.destroy();
        super.onDestroy();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final Context context = getContext();
        if (context == null) return;
        if (requestCode == REQUEST_KEYBOX) {
            SpoofUtils.runAsync(() -> {
                try {
                    byte[] bytes;
                    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IllegalArgumentException("Cannot read keybox");
                        bytes = readLimited(in, MAX_KEYBOX_BYTES + 1);
                    }
                    if (bytes.length > MAX_KEYBOX_BYTES) {
                        throw new IllegalArgumentException("Keybox is too large");
                    }
                    final String encoded = android.util.Base64.encodeToString(
                            bytes, android.util.Base64.NO_WRAP);
                    ActivityManager.getService().setSpoofTrickyStoreKeyBox(encoded);
                    SpoofUtils.runOnUi(() -> {
                        if (!isAdded()) return;
                        killGms();
                        toast(getString(R.string.ts_keybox_imported));
                        refreshStatus();
                    });
                } catch (Exception e) {
                    SpoofUtils.runOnUi(() -> {
                        if (isAdded()) {
                            toast(getString(R.string.ts_failed,
                                    e.getMessage() != null ? e.getMessage() : ""));
                        }
                    });
                }
            });
        } else if (requestCode == REQUEST_TARGETS) {
            SpoofUtils.runAsync(() -> {
                try {
                    String text;
                    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IllegalArgumentException("Cannot read target list");
                        text = SpoofUtils.readAll(in);
                    }
                    Settings.Secure.putString(context.getContentResolver(), TARGET_KEY, text);
                    SpoofUtils.runOnUi(() -> {
                        if (!isAdded()) return;
                        toast(getString(R.string.ts_target_list_imported));
                        refreshStatus();
                    });
                } catch (Exception e) {
                    SpoofUtils.runOnUi(() -> {
                        if (isAdded()) {
                            toast(getString(R.string.ts_failed,
                                    e.getMessage() != null ? e.getMessage() : ""));
                        }
                    });
                }
            });
        }
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int read;
        while (total < maxBytes
                && (read = in.read(buf, 0, Math.min(buf.length, maxBytes - total))) != -1) {
            out.write(buf, 0, read);
            total += read;
        }
        return out.toByteArray();
    }

    private void refreshStatus() {
        Context context = getContext();
        if (context == null) return;
        String keybox = Settings.Secure.getString(context.getContentResolver(), KEYBOX_KEY);
        boolean keyboxExists = (keybox != null && !keybox.isEmpty())
                || (mRkpController != null && mRkpController.hasKeybox());
        boolean owner = UserHandle.myUserId() == UserHandle.USER_SYSTEM;

        String targetContent = Settings.Secure.getString(context.getContentResolver(), TARGET_KEY);
        int targetCount = 0;
        if (targetContent != null && !targetContent.isEmpty()) {
            for (String line : targetContent.split("\n")) {
                if (!line.trim().isEmpty()) targetCount++;
            }
        }

        Preference importPref = findPreference("ts_import_keybox");
        if (importPref != null) {
            if (mRkpController != null && mRkpController.hasGeneratedKeybox()) {
                importPref.setSummary(R.string.ts_rkp_keybox_stored);
            } else if (keyboxExists) {
                importPref.setSummary(R.string.ts_keybox_installed);
            } else {
                importPref.setSummary(R.string.ts_no_keybox);
            }
        }
        Preference deletePref = findPreference("ts_delete_keybox");
        if (deletePref != null) deletePref.setEnabled(keyboxExists && owner);

        Preference managePref = findPreference("ts_manage_targets");
        if (managePref != null) {
            managePref.setSummary(targetCount > 0
                    ? getString(R.string.ts_target_apps_count, targetCount)
                    : getString(R.string.ts_no_targets));
        }

        String patchDate = Settings.Secure.getString(context.getContentResolver(), PATCH_KEY);
        Preference patchPref = findPreference("ts_security_patch");
        if (patchPref != null) {
            patchPref.setSummary(patchDate != null && !patchDate.isEmpty()
                    ? patchDate : getString(R.string.ts_no_patch));
        }
        Preference verificationPref = findPreference("ts_verification_mode");
        if (verificationPref != null) {
            verificationPref.setSummary(buildVerificationSummary(targetContent));
        }
    }

    private String buildVerificationSummary(String content) {
        if (content == null || content.isEmpty()) {
            return getString(R.string.ts_verification_mode_auto);
        }
        int auto = 0;
        int cert = 0;
        int leaf = 0;
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.endsWith("!")) cert++;
            else if (trimmed.endsWith("?")) leaf++;
            else auto++;
        }
        if (auto == 0 && cert == 0 && leaf == 0) {
            return getString(R.string.ts_verification_mode_auto);
        }
        List<String> parts = new ArrayList<>();
        if (auto > 0) parts.add(getString(R.string.ts_verification_auto_count, auto));
        if (cert > 0) parts.add(getString(R.string.ts_verification_cert_count, cert));
        if (leaf > 0) parts.add(getString(R.string.ts_verification_leaf_count, leaf));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(" \u00b7 ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    private void showDeleteKeyboxDialog() {
        Context context = getContext();
        if (context == null) return;
        new AlertDialog.Builder(context)
                .setTitle(R.string.ts_delete_keybox_title)
                .setMessage(R.string.ts_delete_keybox_message)
                .setPositiveButton(R.string.delete, (dialog, which) -> SpoofUtils.runAsync(() -> {
                    try {
                        ActivityManager.getService().setSpoofTrickyStoreKeyBox("");
                        SpoofUtils.runOnUi(() -> {
                            if (!isAdded()) return;
                            killGms();
                            toast(getString(R.string.ts_keybox_deleted));
                            refreshStatus();
                        });
                    } catch (Exception e) {
                        SpoofUtils.runOnUi(() -> {
                            if (isAdded()) {
                                toast(getString(R.string.ts_failed,
                                        e.getMessage() != null ? e.getMessage() : ""));
                            }
                        });
                    }
                }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showPatchDateDialog() {
        Context context = getContext();
        if (context == null) return;
        final String current = Settings.Secure.getString(context.getContentResolver(), PATCH_KEY);
        final EditText input = new EditText(context);
        input.setText(current != null ? current : "");
        input.setHint(R.string.ts_patch_date_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setPadding(48, 24, 48, 24);
        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.ts_security_patch)
                .setView(input)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.delete, (d, which) -> {
                    Settings.Secure.putString(requireContext().getContentResolver(), PATCH_KEY, "");
                    refreshStatus();
                })
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = input.getText().toString().trim();
                if (!value.isEmpty() && !Pattern.matches("\\d{4}-\\d{2}-\\d{2}", value)) {
                    toast(getString(R.string.ts_invalid_patch_date));
                    return;
                }
                Settings.Secure.putString(requireContext().getContentResolver(), PATCH_KEY, value);
                refreshStatus();
                dialog.dismiss();
            });
            if (current == null || current.isEmpty()) {
                dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setEnabled(false);
            }
        });
        dialog.show();
    }

    private void killGms() {
        Context context = getContext();
        if (context == null) return;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(
                    Context.ACTIVITY_SERVICE);
            if (am != null) {
                am.forceStopPackage(VENDING_PACKAGE);
                am.forceStopPackage(GMS_PACKAGE);
                am.forceStopPackage(RKPD_PACKAGE);
                am.forceStopPackage(DROIDGUARD_PACKAGE);
            }
            context.getPackageManager().clearApplicationUserData(VENDING_PACKAGE, null);
        } catch (Exception ignored) {
        }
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
}
