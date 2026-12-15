/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.os.Bundle;

import androidx.preference.PreferenceScreen;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

/** Hub screen for spoofing, Play Integrity and attestation utilities. */
public class SpoofSettings extends SettingsPreferenceFragment {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.spoofing_settings);
        PreferenceScreen screen = getPreferenceScreen();
        if (screen != null) {
            screen.setTitle(getString(R.string.spoof_settings_title));
        }
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.VIEW_UNKNOWN;
    }
}
