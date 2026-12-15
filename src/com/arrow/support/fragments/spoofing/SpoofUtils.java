/*
 * SPDX-FileCopyrightText: 2026 kenway214
 * SPDX-License-Identifier: Apache-2.0
 */
package com.arrow.support.fragments.spoofing;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small shared helpers for the spoofing screens. */
final class SpoofUtils {
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SpoofUtils() {}

    static void runAsync(Runnable background) {
        EXECUTOR.execute(background);
    }

    static void runAsync(Runnable background, Runnable onUi) {
        EXECUTOR.execute(() -> {
            try {
                background.run();
            } finally {
                if (onUi != null) {
                    MAIN.post(onUi);
                }
            }
        });
    }

    static void runOnUi(Runnable r) {
        MAIN.post(r);
    }

    static void stopPackage(Context context, String pkg) {
        try {
            ActivityManager am = context.getSystemService(ActivityManager.class);
            if (am != null) {
                am.forceStopPackage(pkg);
            }
        } catch (Exception ignored) {
        }
    }

    static String readAll(InputStream in, int maxBytes) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Input is too large");
                }
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static String readAll(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            while ((read = input.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static String getAppLabel(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    static final class AppEntry {
        final String packageName;
        final String label;
        final Drawable icon;
        final boolean isSystem;

        AppEntry(String packageName, String label, Drawable icon, boolean isSystem) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.isSystem = isSystem;
        }
    }

    static List<AppEntry> loadInstalledApps(Context context, boolean includeSystem,
            Set<String> excluded, boolean matchAnyUser) {
        PackageManager pm = context.getPackageManager();
        List<AppEntry> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<ApplicationInfo> apps = matchAnyUser
                ? getInstalledApplicationsAnyUser(pm)
                : pm.getInstalledApplications(PackageManager.GET_META_DATA);
        for (ApplicationInfo ai : apps) {
            if (ai == null || !seen.add(ai.packageName)) continue;
            if (excluded != null && excluded.contains(ai.packageName)) continue;
            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (isSystem && !includeSystem) continue;
            String label;
            Drawable icon;
            try {
                label = ai.loadLabel(pm).toString();
                icon = ai.loadIcon(pm);
            } catch (Exception e) {
                label = ai.packageName;
                icon = null;
            }
            result.add(new AppEntry(ai.packageName, label, icon, isSystem));
        }
        Collections.sort(result, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.label.toLowerCase(Locale.getDefault())
                        .compareTo(b.label.toLowerCase(Locale.getDefault()));
            }
        });
        return result;
    }

    @SuppressWarnings("deprecation")
    private static List<ApplicationInfo> getInstalledApplicationsAnyUser(PackageManager pm) {
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.MATCH_ANY_USER);
        return apps != null ? apps : new ArrayList<>();
    }
}
