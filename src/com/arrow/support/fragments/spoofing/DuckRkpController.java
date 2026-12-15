/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.util.Log;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.text.DateFormat;
import java.util.Date;

/** State and control helper for the Duck device-RKP keybox provisioning section. */
final class DuckRkpController {
    private static final String TAG = "DuckRkp";

    private interface Action {
        void run() throws Exception;
    }

    private final SettingsPreferenceFragment mFragment;
    private final Runnable mOnKeyboxChanged;
    private final boolean mOwner;
    private final SwitchPreference mToggle;
    private final Preference mProvision;
    private final Preference mStatus;
    private final Preference mCertificates;
    private final Preference mConflicts;
    private final Preference mDiagnostics;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private Bundle mState;
    private boolean mChanging;
    private boolean mResumed;
    private boolean mRefreshing;

    private final Runnable mPoll = new Runnable() {
        @Override
        public void run() {
            if (!mResumed) return;
            if (!mRefreshing) refresh();
            mHandler.postDelayed(this, 1500);
        }
    };

    DuckRkpController(SettingsPreferenceFragment fragment, Runnable onKeyboxChanged) {
        mFragment = fragment;
        mOnKeyboxChanged = onKeyboxChanged;
        mOwner = UserHandle.myUserId() == UserHandle.USER_SYSTEM;
        mToggle = fragment.findPreference("ts_rkp_enabled");
        mProvision = fragment.findPreference("ts_rkp_provision");
        mStatus = fragment.findPreference("ts_rkp_status");
        mCertificates = fragment.findPreference("ts_rkp_certificates");
        mConflicts = fragment.findPreference("ts_rkp_conflicts");
        mDiagnostics = fragment.findPreference("ts_rkp_diagnostics");
    }

    boolean hasKeybox() {
        return mState != null && mState.getBoolean("has_keybox");
    }

    boolean hasGeneratedKeybox() {
        return hasKeybox() && mState != null && !mState.getBoolean("imported");
    }

    void start() {
        if (mToggle != null) mToggle.setEnabled(false);
        if (mProvision != null) mProvision.setEnabled(false);
        if (mDiagnostics != null) {
            mDiagnostics.setOnPreferenceClickListener(preference -> {
                if (mState != null && mState.getString("diagnostics") != null) {
                    String report = mState.getString("diagnostics");
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("application/json");
                    intent.putExtra(Intent.EXTRA_TEXT, report);
                    try {
                        mFragment.startActivity(Intent.createChooser(intent,
                                mFragment.getString(R.string.ts_rkp_diagnostics)));
                    } catch (Exception e) {
                        toast(R.string.ts_rkp_action_failed);
                    }
                }
                return true;
            });
        }
        if (mToggle != null) {
            mToggle.setOnPreferenceChangeListener((preference, value) -> {
                final boolean enabled = (Boolean) value;
                change(() -> ActivityManager.getService().setDuckRkpEnabled(enabled));
                return false;
            });
        }
        if (mProvision != null) {
            mProvision.setOnPreferenceClickListener(preference -> {
                change(() -> ActivityManager.getService().provisionDuckRkp());
                return true;
            });
        }
    }

    void resume() {
        mResumed = true;
        mHandler.removeCallbacks(mPoll);
        mHandler.post(mPoll);
    }

    void pause() {
        mResumed = false;
        mHandler.removeCallbacks(mPoll);
    }

    void destroy() {
        mResumed = false;
        mHandler.removeCallbacksAndMessages(null);
    }

    private void change(Action action) {
        if (mChanging) return;
        mChanging = true;
        render();
        SpoofUtils.runAsync(() -> {
            boolean failed = false;
            try {
                action.run();
            } catch (Throwable t) {
                failed = true;
                Log.w(TAG, "RKP action failed", t);
            }
            final boolean result = failed;
            SpoofUtils.runOnUi(() -> {
                mChanging = false;
                if (!mFragment.isAdded()) return;
                if (result) {
                    Toast.makeText(mFragment.requireContext(), R.string.ts_rkp_action_failed,
                            Toast.LENGTH_LONG).show();
                }
                refresh();
            });
        });
    }

    private void refresh() {
        if (!mOwner) {
            render();
            return;
        }
        mRefreshing = true;
        SpoofUtils.runAsync(() -> {
            Bundle next = null;
            try {
                next = ActivityManager.getService().getDuckRkpState();
            } catch (Throwable ignored) {
            }
            final Bundle result = next;
            SpoofUtils.runOnUi(() -> {
                mRefreshing = false;
                if (!mFragment.isAdded()) return;
                Bundle previous = mState;
                mState = result;
                render();
                if (result != null && previous != null && result.getBoolean("active")
                        && !result.getBoolean("imported")
                        && (result.getLong("revision") != previous.getLong("revision")
                            || !previous.getBoolean("active"))) {
                    stopPlayPackages();
                }
                if (result != null && (previous == null
                        || result.getLong("revision") != previous.getLong("revision")
                        || result.getBoolean("active") != previous.getBoolean("active")
                        || result.getBoolean("imported") != previous.getBoolean("imported"))) {
                    if (mOnKeyboxChanged != null) mOnKeyboxChanged.run();
                }
            });
        });
    }

    private void stopPlayPackages() {
        SpoofUtils.runAsync(() -> {
            try {
                final android.app.IActivityManager am = ActivityManager.getService();
                String[] packages = {"com.android.vending", "com.google.android.gms"};
                for (String pkg : packages) {
                    try {
                        am.forceStopPackage(pkg, UserHandle.USER_SYSTEM);
                    } catch (Throwable t) {
                        Log.w(TAG, "Could not force-stop " + pkg
                                + " after keybox change", t);
                    }
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private void render() {
        Bundle current = mState;
        boolean available = current != null && current.getBoolean("available");
        boolean imported = current != null && current.getBoolean("imported");
        boolean enabled = current != null && current.getBoolean("enabled");
        boolean busy = current != null && current.getBoolean("busy");
        if (mToggle != null) {
            mToggle.setChecked(enabled);
            mToggle.setEnabled(mOwner && (available || enabled) && !imported && !mChanging);
        }
        if (mProvision != null) {
            long retryAfter = current != null ? current.getLong("retry_after_ms", 0L) : 0L;
            mProvision.setEnabled(mOwner && available && enabled && !imported && !busy
                    && !mChanging
                    && (current == null || !current.getBoolean("provisioning_blocked"))
                    && retryAfter == 0L);
        }
        if (mDiagnostics != null) {
            mDiagnostics.setEnabled(mOwner && current != null
                    && current.getString("diagnostics") != null);
        }
        if (mCertificates != null) {
            mCertificates.setSummary(certificateSummary(current));
        }
        if (mConflicts != null) {
            String conflictSummary;
            if (!mOwner) {
                conflictSummary = mFragment.getString(R.string.ts_rkp_owner_only);
            } else if (current == null) {
                conflictSummary = mFragment.getString(R.string.ts_rkp_conflict_unavailable);
            } else {
                String scan = current.getString("conflict_scan");
                if ("detected".equals(scan)) {
                    String[] modules = current.getStringArray("conflicting_modules");
                    StringBuilder sb = new StringBuilder();
                    if (modules != null) {
                        for (int i = 0; i < modules.length; i++) {
                            if (i > 0) sb.append(", ");
                            sb.append(modules[i]);
                        }
                    }
                    conflictSummary = mFragment.getString(R.string.ts_rkp_conflict_detected,
                            sb.toString());
                } else if ("none_detected".equals(scan)) {
                    conflictSummary = mFragment.getString(R.string.ts_rkp_conflict_none);
                } else {
                    conflictSummary = mFragment.getString(R.string.ts_rkp_conflict_unavailable);
                }
            }
            mConflicts.setSummary(conflictSummary);
        }
        if (mStatus != null) {
            mStatus.setSummary(statusSummary(current, available, imported, enabled, busy));
        }
    }

    private String statusSummary(Bundle current, boolean available, boolean imported,
            boolean enabled, boolean busy) {
        if (!mOwner) return mFragment.getString(R.string.ts_rkp_owner_only);
        if (current == null) return mFragment.getString(R.string.ts_rkp_unavailable);
        if (imported) return mFragment.getString(R.string.ts_rkp_imported);
        if (!available) return mFragment.getString(R.string.ts_rkp_unavailable);
        if (!enabled) return mFragment.getString(R.string.ts_rkp_disabled);
        String requestState = current.getString("request_state");
        if ("timed_out_worker_running".equals(requestState)) {
            return mFragment.getString(R.string.ts_rkp_worker_timed_out);
        }
        if ("canceling_worker_running".equals(requestState)) {
            return mFragment.getString(R.string.ts_rkp_worker_canceling);
        }
        if (current.getBoolean("provisioning_blocked")) {
            int status = current.getInt("rejection_status");
            return status == 444
                    ? mFragment.getString(R.string.ts_rkp_not_registered, status)
                    : mFragment.getString(R.string.ts_rkp_request_refused, status);
        }
        String error = current.getString("error");
        if (error != null && !error.isEmpty()) {
            if (current.getBoolean("automatic_paused")) {
                return mFragment.getString(R.string.ts_rkp_auto_paused, error(current));
            }
            if (current.getLong("next_automatic_at") > 0) {
                return mFragment.getString(R.string.ts_rkp_auto_retry, error(current),
                        DateFormat.getDateTimeInstance().format(
                                new Date(current.getLong("next_automatic_at"))));
            }
            return error(current);
        }
        if (busy) {
            String stage = current.getString("stage");
            int res;
            if ("fetching".equals(stage)) {
                res = R.string.ts_rkp_fetching;
            } else if ("signing".equals(stage)) {
                res = R.string.ts_rkp_signing;
            } else if ("validating".equals(stage) || "saving".equals(stage)) {
                res = R.string.ts_rkp_validating;
            } else {
                res = R.string.ts_rkp_hardware;
            }
            return mFragment.getString(res);
        }
        if ("complete".equals(requestState)) {
            return mFragment.getString(R.string.ts_rkp_provision_complete);
        }
        if (current.getBoolean("active")) {
            return mFragment.getString(R.string.ts_rkp_stored);
        }
        if (current.getBoolean("waiting_for_network")) {
            return mFragment.getString(R.string.ts_rkp_waiting_network);
        }
        long expiresAt = current.getLong("expires_at");
        if (expiresAt >= 1 && expiresAt <= System.currentTimeMillis()) {
            return mFragment.getString(R.string.ts_rkp_expired);
        }
        return mFragment.getString(R.string.ts_rkp_idle);
    }

    private String certificateSummary(Bundle current) {
        if (!mOwner) return mFragment.getString(R.string.ts_rkp_owner_only);
        if (current == null) return mFragment.getString(R.string.ts_rkp_unavailable);
        String keySource = current.getString("key_source");
        int sourceRes;
        if ("generated".equals(keySource)) {
            sourceRes = R.string.ts_rkp_source_generated;
        } else if ("imported".equals(keySource)) {
            sourceRes = R.string.ts_rkp_source_imported;
        } else {
            sourceRes = R.string.ts_rkp_source_none;
        }
        String source = mFragment.getString(sourceRes);

        String certState = current.getString("certificate_state");
        int validationRes;
        if ("valid".equals(certState)) {
            validationRes = R.string.ts_rkp_chain_valid;
        } else if ("expired".equals(certState)) {
            validationRes = R.string.ts_rkp_chain_expired;
        } else if ("not_yet_valid".equals(certState)) {
            validationRes = R.string.ts_rkp_chain_not_yet_valid;
        } else if ("invalid".equals(certState)) {
            validationRes = R.string.ts_rkp_chain_invalid;
        } else if ("checking".equals(certState)) {
            validationRes = R.string.ts_rkp_chain_checking;
        } else if ("imported_unverified".equals(certState)) {
            validationRes = R.string.ts_rkp_chain_imported;
        } else {
            validationRes = R.string.ts_rkp_source_none;
        }
        String validation = mFragment.getString(validationRes);

        String revocationState = current.getString("revocation_status");
        int revocationRes;
        if ("good".equals(revocationState)) {
            revocationRes = R.string.ts_rkp_revocation_good;
        } else if ("revoked".equals(revocationState)) {
            revocationRes = R.string.ts_rkp_revocation_revoked;
        } else if ("suspended".equals(revocationState)) {
            revocationRes = R.string.ts_rkp_revocation_suspended;
        } else if ("stale".equals(revocationState)) {
            revocationRes = R.string.ts_rkp_revocation_stale;
        } else {
            revocationRes = R.string.ts_rkp_revocation_unknown;
        }
        String revocation = mFragment.getString(revocationRes);

        StringBuilder sb = new StringBuilder(source);
        if (current.getBoolean("has_keybox")) {
            sb.append('\n').append(validation);
            sb.append('\n').append(revocation);
            long checkedAt = current.getLong("revocation_checked_at");
            if (checkedAt > 0) {
                sb.append('\n').append(mFragment.getString(
                        current.getBoolean("revocation_stale")
                                ? R.string.ts_rkp_revocation_old
                                : R.string.ts_rkp_revocation_checked,
                        DateFormat.getDateTimeInstance().format(new Date(checkedAt))));
            }
            long expiresAt = current.getLong("expires_at");
            if ("generated".equals(keySource) && expiresAt > 0) {
                sb.append('\n').append(mFragment.getString(R.string.ts_rkp_chain_expiry,
                        DateFormat.getDateTimeInstance().format(new Date(expiresAt))));
            }
        }
        return sb.toString();
    }

    private String error(Bundle current) {
        String error = current.getString("error");
        if (error == null) return mFragment.getString(R.string.ts_rkp_action_failed);
        switch (error) {
            case "hal_rejected":
            case "native_rejected":
                return mFragment.getString(R.string.ts_rkp_hal_rejected,
                        current.getInt("detail"));
            case "native_unavailable":
                return mFragment.getString(R.string.ts_rkp_native_unavailable);
            case "native_transport":
                return mFragment.getString(R.string.ts_rkp_native_transport);
            case "invalid_hal_response":
                return mFragment.getString(R.string.ts_rkp_invalid_response);
            case "http_error":
                return mFragment.getString(R.string.ts_rkp_http_error,
                        current.getInt("detail"));
            case "hal_unsupported":
            case "hal_unavailable":
            case "missing_eek":
                return mFragment.getString(R.string.ts_rkp_unsupported);
            case "network_error":
                return mFragment.getString(R.string.ts_rkp_network_error);
            case "submission_unknown":
                return mFragment.getString(R.string.ts_rkp_submission_unknown);
            case "certificate_invalid":
            case "stored_key_invalid":
                return mFragment.getString(R.string.ts_rkp_invalid_chain);
            case "certificate_expired":
                return mFragment.getString(R.string.ts_rkp_certificate_expired);
            case "certificate_not_yet_valid":
                return mFragment.getString(R.string.ts_rkp_certificate_not_yet_valid);
            case "timeout":
            case "native_timeout":
                return mFragment.getString(R.string.ts_rkp_timeout_finished);
            case "canceled":
                return mFragment.getString(R.string.ts_rkp_canceled);
            case "save_failed":
                return mFragment.getString(R.string.ts_rkp_save_failed);
            default:
                return mFragment.getString(R.string.ts_rkp_action_failed);
        }
    }

    private void toast(int res) {
        if (mFragment.isAdded()) {
            Toast.makeText(mFragment.requireContext(), res, Toast.LENGTH_SHORT).show();
        }
    }
}
