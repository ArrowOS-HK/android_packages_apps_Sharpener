/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.android.settings.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Searchable app picker dialog with an optional "show system apps" toggle. */
final class AppPickerDialog {
    interface OnAppPicked {
        void onPicked(SpoofUtils.AppEntry app);
    }

    private AppPickerDialog() {}

    static void show(Context context, int titleRes, List<SpoofUtils.AppEntry> allApps,
            Set<String> excluded, OnAppPicked callback) {
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, 0);

        EditText search = new EditText(context);
        search.setHint(R.string.search_apps);
        search.setSingleLine(true);
        root.addView(search);

        CheckBox showSystem = new CheckBox(context);
        showSystem.setText(R.string.show_system_apps);
        root.addView(showSystem);

        ListView list = new ListView(context);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (360 * density)));
        root.addView(list);

        final List<SpoofUtils.AppEntry> filtered = new ArrayList<>();

        final class PickerAdapter extends BaseAdapter {
            @Override
            public int getCount() {
                return filtered.size();
            }

            @Override
            public Object getItem(int position) {
                return filtered.get(position);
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
                            .inflate(R.layout.spoof_picker_row, parent, false);
                }
                SpoofUtils.AppEntry app = filtered.get(position);
                ImageView icon = view.findViewById(R.id.spoof_icon);
                TextView title = view.findViewById(R.id.spoof_title);
                TextView summary = view.findViewById(R.id.spoof_summary);
                if (app.icon != null) {
                    icon.setImageDrawable(app.icon);
                } else {
                    icon.setImageResource(android.R.drawable.sym_def_app_icon);
                }
                title.setText(app.label);
                summary.setText(app.packageName);
                return view;
            }
        }

        final PickerAdapter adapter = new PickerAdapter();
        list.setAdapter(adapter);

        final String[] queryHolder = {""};
        final Runnable filter = () -> {
            filtered.clear();
            String q = queryHolder[0].toLowerCase(Locale.getDefault());
            boolean sys = showSystem.isChecked();
            for (SpoofUtils.AppEntry app : allApps) {
                if (excluded != null && excluded.contains(app.packageName)) continue;
                if (app.isSystem && !sys) continue;
                if (!q.isEmpty()
                        && !app.label.toLowerCase(Locale.getDefault()).contains(q)
                        && !app.packageName.toLowerCase(Locale.getDefault()).contains(q)) {
                    continue;
                }
                filtered.add(app);
            }
            adapter.notifyDataSetChanged();
        };

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                queryHolder[0] = s.toString();
                filter.run();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        showSystem.setOnCheckedChangeListener((buttonView, isChecked) -> filter.run());
        filter.run();

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(titleRes)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            callback.onPicked(filtered.get(position));
        });
        dialog.show();
    }
}
