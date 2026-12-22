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

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.internal.util.arrow.ThemeUtils;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settingslib.Utils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Shared 3-column grid overlay picker for independent status bar icon categories
 * (e.g., mobile signal and Wi-Fi indicator overlays).
 */
public abstract class StatusBarIconOverlayPicker extends SettingsPreferenceFragment {

    private RecyclerView mRecyclerView;
    private ThemeUtils mThemeUtils;
    private List<String> mPkgs;

    protected abstract @StringRes int getTitleRes();

    protected abstract String getCategory();

    protected abstract String[] getPreviewDrawableNames();

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getActivity().setTitle(getTitleRes());

        mThemeUtils = new ThemeUtils(getActivity());
        final List<String> rawPkgs = mThemeUtils.getOverlayPackagesForCategory(getCategory(), "android");
        final List<String> customPkgs = new ArrayList<>();
        for (String pkg : rawPkgs) {
            if (!"android".equals(pkg)) {
                customPkgs.add(pkg);
            }
        }
        final Context ctx = getActivity();
        customPkgs.sort(Comparator.comparing(pkg -> getLabel(ctx, pkg), String.CASE_INSENSITIVE_ORDER));

        mPkgs = new ArrayList<>(rawPkgs.size());
        mPkgs.add("android");
        mPkgs.addAll(customPkgs);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        final View view = inflater.inflate(R.layout.item_view, container, false);
        mRecyclerView = view.findViewById(R.id.recycler_view);
        mRecyclerView.setLayoutManager(new GridLayoutManager(getActivity(), 3));
        mRecyclerView.setAdapter(new Adapter(getActivity()));
        return view;
    }

    @Override
    public int getMetricsCategory() {
        return MetricsEvent.ARROW;
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.CustomViewHolder> {
        private final ColorStateList mIconTint;
        private final int mIconPaddingPx;
        private String mSelectedPkg;

        Adapter(Context context) {
            mIconTint = Utils.getColorAttr(context, android.R.attr.textColorPrimary);
            mIconPaddingPx = Math.round(4f * context.getResources().getDisplayMetrics().density);
            mSelectedPkg = mThemeUtils.getOverlayInfos(getCategory()).stream()
                    .filter(info -> info.isEnabled())
                    .map(info -> info.packageName)
                    .findFirst()
                    .orElse("android");
        }

        @NonNull
        @Override
        public CustomViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.icon_option, parent, false);
            final CustomViewHolder holder = new CustomViewHolder(v);
            for (ImageView iv : holder.images) {
                iv.setBackground(null);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setPadding(mIconPaddingPx, mIconPaddingPx, mIconPaddingPx, mIconPaddingPx);
                iv.setImageTintList(mIconTint);
            }
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull CustomViewHolder holder, int position) {
            final String iconPkg = mPkgs.get(position);
            final String[] names = getPreviewDrawableNames();
            for (int i = 0; i < holder.images.length && i < names.length; i++) {
                final Drawable d = getOverlayDrawable(holder.images[i].getContext(), iconPkg, names[i]);
                if (d != null) {
                    d.mutate();
                }
                holder.images[i].setImageDrawable(d);
                holder.images[i].setImageTintList(mIconTint);
            }

            holder.name.setText(getLabel(holder.name.getContext(), iconPkg));

            holder.itemView.setActivated(iconPkg.equals(mSelectedPkg));
            holder.itemView.setOnClickListener(v -> {
                if (iconPkg.equals(mSelectedPkg)) {
                    return;
                }
                final String prev = mSelectedPkg;
                mSelectedPkg = iconPkg;
                updateActivatedStatus(prev, false);
                updateActivatedStatus(iconPkg, true);
                mThemeUtils.setOverlayEnabled(getCategory(), iconPkg);
            });
        }

        @Override
        public int getItemCount() {
            return mPkgs.size();
        }

        private void updateActivatedStatus(String pkg, boolean isActivated) {
            final int index = mPkgs.indexOf(pkg);
            if (index < 0) {
                return;
            }
            final RecyclerView.ViewHolder vh = mRecyclerView.findViewHolderForAdapterPosition(index);
            if (vh != null && vh.itemView != null) {
                vh.itemView.setActivated(isActivated);
            } else {
                notifyItemChanged(index);
            }
        }

        class CustomViewHolder extends RecyclerView.ViewHolder {
            final TextView name;
            final ImageView[] images;

            CustomViewHolder(View itemView) {
                super(itemView);
                name = itemView.findViewById(R.id.option_label);
                images = new ImageView[] {
                        itemView.findViewById(R.id.image1),
                        itemView.findViewById(R.id.image2),
                        itemView.findViewById(R.id.image3),
                        itemView.findViewById(R.id.image4),
                };
            }
        }
    }

    @Nullable
    private Drawable getOverlayDrawable(Context context, String pkg, String drawableName) {
        try {
            final PackageManager pm = context.getPackageManager();
            final Resources res = "android".equals(pkg)
                    ? Resources.getSystem()
                    : pm.getResourcesForApplication(pkg);
            final int resId = res.getIdentifier(drawableName, "drawable", pkg);
            if (resId == 0) {
                final int fallbackId = Resources.getSystem().getIdentifier(
                        drawableName, "drawable", "android");
                return fallbackId != 0 ? Resources.getSystem().getDrawable(fallbackId, context.getTheme()) : null;
            }
            return res.getDrawable(resId, context.getTheme());
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException e) {
            return null;
        }
    }

    private String getLabel(Context context, String pkg) {
        if ("android".equals(pkg)) {
            return context.getString(R.string.sharpener_default);
        }
        final PackageManager pm = context.getPackageManager();
        try {
            return pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }
}
