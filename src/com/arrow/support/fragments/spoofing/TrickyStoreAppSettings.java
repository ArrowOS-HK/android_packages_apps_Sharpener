/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.android.settings.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Target app and per-app verification mode picker for TrickyStore. */
public class TrickyStoreAppSettings extends Fragment {
    static final String TARGET_KEY = "spoof_trickystore_target";
    private static final Set<String> DEFAULT_TARGETS = new HashSet<>(Arrays.asList(
            "com.google.android.gms",
            "com.android.vending"
    ));
    private static final Map<String, TargetMode> DEFAULT_TARGET_MODES = new HashMap<>();
    static {
        DEFAULT_TARGET_MODES.put("com.revolut.revolut", TargetMode.CERT_GEN);
    }
    private static final String[] EXCLUDED_SUFFIXES = {
            ".auto_generated", ".appsearch", ".backup", ".carrier",
            ".cellbroadcast", ".cts", ".federated", ".ims", ".overlay",
            ".qti", ".qualcomm", ".resources", ".systemui.clocks",
            ".systemui.plugin", ".theme", ".iconpack",
    };

    private enum TargetMode {
        AUTO("", R.string.ts_mode_auto),
        LEAF_HACK("?", R.string.ts_mode_leaf),
        CERT_GEN("!", R.string.ts_mode_cert);

        final String symbol;
        final int labelRes;

        TargetMode(String symbol, int labelRes) {
            this.symbol = symbol;
            this.labelRes = labelRes;
        }
    }

    private static final class AppState {
        final String packageName;
        final String label;
        final Drawable icon;
        final boolean isSystem;
        boolean selected;
        TargetMode mode;

        AppState(String packageName, String label, Drawable icon, boolean isSystem,
                boolean selected, TargetMode mode) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.isSystem = isSystem;
            this.selected = selected;
            this.mode = mode;
        }
    }

    private final List<AppState> mAllApps = new ArrayList<>();
    private final List<AppState> mFilteredApps = new ArrayList<>();
    private String mQuery = "";
    private boolean mShowSystem;
    private SharedAdapter mAdapter;
    private TextView mSubtitle;
    private ProgressBar mProgress;
    private ListView mList;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActivity() != null) {
            getActivity().setTitle(R.string.tricky_store_title);
        }
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        final Context context = requireContext();
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        int smallPad = (int) (8 * density);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, smallPad, pad, 0);

        TextView title = new TextView(context);
        title.setText(R.string.ts_manage_target_apps);
        title.setTextSize(20);
        title.setPadding(0, pad, 0, 0);
        root.addView(title);

        mSubtitle = new TextView(context);
        mSubtitle.setText(R.string.ts_no_targets);
        mSubtitle.setPadding(0, smallPad, 0, smallPad);
        root.addView(mSubtitle);

        EditText search = new EditText(context);
        search.setHint(R.string.search_apps);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                mQuery = s.toString();
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        root.addView(search);

        CheckBox showSystem = new CheckBox(context);
        showSystem.setText(R.string.show_system_apps);
        showSystem.setChecked(mShowSystem);
        showSystem.setOnCheckedChangeListener((buttonView, isChecked) -> {
            mShowSystem = isChecked;
            loadApps();
        });
        root.addView(showSystem);

        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        Button selectAll = new Button(context);
        selectAll.setText(R.string.select_all);
        selectAll.setOnClickListener(v -> {
            for (AppState state : mFilteredApps) {
                state.selected = true;
            }
            saveTargets();
            updateSubtitle();
            mAdapter.notifyDataSetChanged();
        });
        Button autoSelect = new Button(context);
        autoSelect.setText(R.string.auto_select);
        autoSelect.setOnClickListener(v -> {
            for (AppState state : mAllApps) {
                boolean selected = DEFAULT_TARGETS.contains(state.packageName)
                        || DEFAULT_TARGET_MODES.containsKey(state.packageName);
                state.selected = selected;
                TargetMode mode = DEFAULT_TARGET_MODES.get(state.packageName);
                state.mode = mode != null ? mode : TargetMode.AUTO;
            }
            saveTargets();
            updateSubtitle();
            mAdapter.notifyDataSetChanged();
            Set<String> kill = new HashSet<>(DEFAULT_TARGETS);
            kill.addAll(DEFAULT_TARGET_MODES.keySet());
            for (String pkg : kill) {
                SpoofUtils.stopPackage(context, pkg);
            }
        });
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        buttons.addView(selectAll, btnParams);
        buttons.addView(autoSelect, new LinearLayout.LayoutParams(btnParams));
        root.addView(buttons);

        mProgress = new ProgressBar(context);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        progressParams.gravity = Gravity.CENTER_HORIZONTAL;
        progressParams.topMargin = pad;
        root.addView(mProgress, progressParams);

        mList = new ListView(context);
        root.addView(mList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        mAdapter = new SharedAdapter();
        mList.setAdapter(mAdapter);

        loadApps();
        return root;
    }

    private Map<String, TargetMode> loadTargetMap() {
        Map<String, TargetMode> result = new LinkedHashMap<>();
        Context context = getContext();
        if (context == null) return result;
        String content = Settings.Secure.getString(context.getContentResolver(), TARGET_KEY);
        if (content == null) return result;
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.endsWith("?")) {
                result.put(trimmed.substring(0, trimmed.length() - 1), TargetMode.LEAF_HACK);
            } else if (trimmed.endsWith("!")) {
                result.put(trimmed.substring(0, trimmed.length() - 1), TargetMode.CERT_GEN);
            } else {
                result.put(trimmed, TargetMode.AUTO);
            }
        }
        return result;
    }

    private void saveTargets() {
        Context context = getContext();
        if (context == null) return;
        StringBuilder sb = new StringBuilder();
        for (AppState state : mAllApps) {
            if (!state.selected) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(state.packageName).append(state.mode.symbol);
        }
        Settings.Secure.putString(context.getContentResolver(), TARGET_KEY, sb.toString());
    }

    private void loadApps() {
        Context context = getContext();
        if (context == null) return;
        final boolean showSystem = mShowSystem;
        if (mProgress != null) mProgress.setVisibility(View.VISIBLE);
        if (mList != null) mList.setVisibility(View.INVISIBLE);
        SpoofUtils.runAsync(() -> {
            PackageManager pm = context.getPackageManager();
            Set<String> overlayPackages = new HashSet<>();
            List<PackageInfo> packages = pm.getInstalledPackages(0);
            if (packages != null) {
                for (PackageInfo pi : packages) {
                    if (pi.overlayTarget != null) overlayPackages.add(pi.packageName);
                }
            }
            final Map<String, TargetMode> targetMap = loadTargetMap();
            Set<String> targeted = targetMap.keySet();
            List<ApplicationInfo> installed = pm.getInstalledApplications(
                    PackageManager.GET_META_DATA);
            List<ApplicationInfo> filtered = new ArrayList<>();
            for (ApplicationInfo app : installed) {
                if (overlayPackages.contains(app.packageName)) continue;
                boolean isSystem = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (isSystem) {
                    boolean suffixExcluded = false;
                    for (String suffix : EXCLUDED_SUFFIXES) {
                        if (app.packageName.contains(suffix)) {
                            suffixExcluded = true;
                            break;
                        }
                    }
                    if (suffixExcluded) continue;
                }
                if (isSystem && !showSystem && !targeted.contains(app.packageName)) continue;
                filtered.add(app);
            }
            Collections.sort(filtered, new Comparator<ApplicationInfo>() {
                @Override
                public int compare(ApplicationInfo a, ApplicationInfo b) {
                    boolean ta = targeted.contains(a.packageName);
                    boolean tb = targeted.contains(b.packageName);
                    if (ta != tb) return ta ? -1 : 1;
                    return pm.getApplicationLabel(a).toString().toLowerCase(Locale.getDefault())
                            .compareTo(pm.getApplicationLabel(b).toString()
                                    .toLowerCase(Locale.getDefault()));
                }
            });
            final List<AppState> loaded = new ArrayList<>();
            for (ApplicationInfo app : filtered) {
                String label = pm.getApplicationLabel(app).toString();
                Drawable icon;
                try {
                    icon = pm.getApplicationIcon(app);
                } catch (Exception e) {
                    icon = null;
                }
                TargetMode mode = targetMap.containsKey(app.packageName)
                        ? targetMap.get(app.packageName) : TargetMode.AUTO;
                loaded.add(new AppState(app.packageName, label, icon,
                        (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0,
                        targetMap.containsKey(app.packageName), mode));
            }
            final boolean thisShowSystem = showSystem;
            SpoofUtils.runOnUi(() -> {
                if (!isAdded() || getView() == null) return;
                if (thisShowSystem != mShowSystem) return;
                mAllApps.clear();
                mAllApps.addAll(loaded);
                applyFilter();
                updateSubtitle();
                if (mProgress != null) mProgress.setVisibility(View.GONE);
                if (mList != null) mList.setVisibility(View.VISIBLE);
            });
        });
    }

    private void applyFilter() {
        mFilteredApps.clear();
        String query = mQuery.toLowerCase(Locale.getDefault());
        for (AppState state : mAllApps) {
            if (query.isEmpty()
                    || state.label.toLowerCase(Locale.getDefault()).contains(query)
                    || state.packageName.toLowerCase(Locale.getDefault()).contains(query)) {
                mFilteredApps.add(state);
            }
        }
        if (mAdapter != null) mAdapter.notifyDataSetChanged();
    }

    private void updateSubtitle() {
        if (mSubtitle == null) return;
        int active = 0;
        for (AppState state : mAllApps) if (state.selected) active++;
        if (active == 0) {
            mSubtitle.setText(R.string.ts_no_targets);
        } else {
            mSubtitle.setText(getString(R.string.ts_target_apps_count, active));
        }
    }

    private final class SharedAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mFilteredApps.size();
        }

        @Override
        public Object getItem(int position) {
            return mFilteredApps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.spoof_app_row, parent, false);
            }
            final AppState state = mFilteredApps.get(position);
            CheckBox checkbox = view.findViewById(R.id.spoof_checkbox);
            ImageView icon = view.findViewById(R.id.spoof_icon);
            TextView title = view.findViewById(R.id.spoof_title);
            TextView summary = view.findViewById(R.id.spoof_summary);
            Button mode = view.findViewById(R.id.spoof_mode);
            Context context = view.getContext();

            checkbox.setOnCheckedChangeListener(null);
            checkbox.setChecked(state.selected);
            checkbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                state.selected = isChecked;
                saveTargets();
                updateSubtitle();
                notifyDataSetChanged();
            });
            if (state.icon != null) {
                icon.setImageDrawable(state.icon);
            } else {
                icon.setImageResource(android.R.drawable.sym_def_app_icon);
            }
            title.setText(state.label);
            summary.setText(state.packageName
                    + (state.isSystem ? " \u00b7 " + context.getString(R.string.system_badge) : ""));
            mode.setVisibility(state.selected ? View.VISIBLE : View.GONE);
            mode.setText(state.mode.labelRes);
            mode.setOnClickListener(v -> {
                TargetMode[] values = TargetMode.values();
                state.mode = values[(state.mode.ordinal() + 1) % values.length];
                saveTargets();
                notifyDataSetChanged();
            });
            view.setOnClickListener(v -> {
                state.selected = !state.selected;
                saveTargets();
                updateSubtitle();
                notifyDataSetChanged();
            });
            return view;
        }
    }
}
