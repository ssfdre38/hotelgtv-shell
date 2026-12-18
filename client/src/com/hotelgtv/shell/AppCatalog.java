package com.hotelgtv.shell;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AppCatalog {

    public static final class GuestApp {
        public final String packageName;
        public final String label;
        public final Drawable banner;
        public final Drawable icon;
        public final int fallbackColor;

        public GuestApp(String packageName, String label, Drawable banner, Drawable icon, int fallbackColor) {
            this.packageName = packageName;
            this.label = label;
            this.banner = banner;
            this.icon = icon;
            this.fallbackColor = fallbackColor;
        }
    }

    public static List<GuestApp> loadApprovedApps(Context ctx, List<String> approvedPackages) {
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();

        Map<String, ResolveInfo> installedTv = new LinkedHashMap<>();
        Intent tvIntent = new Intent(Intent.ACTION_MAIN);
        tvIntent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<ResolveInfo> tvList = pm.queryIntentActivities(tvIntent, 0);
        if (tvList != null) {
            for (ResolveInfo ri : tvList) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg)) continue;
                if (!installedTv.containsKey(pkg)) installedTv.put(pkg, ri);
            }
        }

        List<GuestApp> out = new ArrayList<>();
        if (approvedPackages != null && !approvedPackages.isEmpty()) {
            for (String pkg : approvedPackages) {
                ResolveInfo ri = installedTv.get(pkg);
                if (ri != null) {
                    out.add(toGuestApp(pm, ri));
                }
            }
        }

        // Safe fallback if hotel approved list didn't match installed apps
        if (out.isEmpty()) {
            for (ResolveInfo ri : installedTv.values()) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.contains("settings") || pkg.contains("vending") || pkg.contains("decktv")) continue;
                out.add(toGuestApp(pm, ri));
                if (out.size() >= 6) break;
            }
        }
        return out;
    }

    private static GuestApp toGuestApp(PackageManager pm, ResolveInfo ri) {
        String pkg = ri.activityInfo.packageName;
        CharSequence seq = ri.loadLabel(pm);
        String label = (seq != null && seq.length() > 0) ? seq.toString().trim() : pkg;
        ApplicationInfo ai = ri.activityInfo.applicationInfo;

        Drawable banner = null;
        try {
            banner = ri.activityInfo.loadBanner(pm);
            if (banner == null && ai != null) banner = ai.loadBanner(pm);
        } catch (Throwable ignored) {
        }

        Drawable icon = null;
        try {
            icon = ri.activityInfo.loadIcon(pm);
        } catch (Throwable ignored) {
        }

        int h = Math.abs(pkg.hashCode()) % 360;
        int col = Color.HSVToColor(new float[]{h, 0.35f, 0.24f});
        return new GuestApp(pkg, label, banner, icon, col);
    }

    public static boolean launch(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
