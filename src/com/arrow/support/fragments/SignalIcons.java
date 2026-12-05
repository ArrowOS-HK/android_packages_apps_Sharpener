/*
 * Copyright (C) 2026 ArrowOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.arrow.support.fragments;

import com.android.internal.util.arrow.ThemeUtils;
import com.android.settings.R;

/** Picker fragment for standalone mobile signal indicator icon overlays. */
public class SignalIcons extends StatusBarIconOverlayPicker {

    private static final String[] PREVIEW_DRAWABLES = {
            "ic_signal_cellular_1_4_bar",
            "ic_signal_cellular_2_4_bar",
            "ic_signal_cellular_3_4_bar",
            "ic_signal_cellular_4_4_bar",
    };

    @Override
    protected int getTitleRes() {
        return R.string.theme_customization_signal_icon_title;
    }

    @Override
    protected String getCategory() {
        return ThemeUtils.SIGNAL_ICON_KEY;
    }

    @Override
    protected String[] getPreviewDrawableNames() {
        return PREVIEW_DRAWABLES;
    }
}
