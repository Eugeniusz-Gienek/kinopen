/*
 * Copyright 2026 Eugeniusz-Gienek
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
package io.github.eugeniusz_gienek.kinopen.common;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

/**
 * Whether Kinopen and its add-on have the same version. They're made for each other and tried out together only like that, so
 * any other two don't work together at all: better than something that goes wrong now and then, and nobody knows why
 */
public final class Match {
    private static final String NEWEST = "https://github.com/Eugeniusz-Gienek/kinopen/releases/latest";

    /** For tests: the other one has this version. Its name, and its number */
    public static volatile String pretended;

    /** The version of each, or null if it isn't there */
    public final String kinopen, addon;
    private final long kinopens, addons;

    private Match(String kinopen, long kinopens, String addon, long addons) {
        this.kinopen = kinopen;
        this.kinopens = kinopens;
        this.addon = addon;
        this.addons = addons;
    }

    public static Match now(Context context) {
        PackageInfo k = of(context, Contract.KINOPEN), a = of(context, Contract.ADDON);
        String p = pretended;
        boolean inKinopen = context.getPackageName().equals(Contract.KINOPEN);
        String other = p == null ? null : p.substring(0, p.indexOf(' '));
        long others = p == null ? 0 : Long.parseLong(p.substring(p.indexOf(' ') + 1));
        return new Match(p != null && !inKinopen ? other : k == null ? null : k.versionName, p != null && !inKinopen ? others : number(k),
                         p != null && inKinopen ? other : a == null ? null : a.versionName, p != null && inKinopen ? others : number(a));
    }

    private static PackageInfo of(Context context, String app) {
        try {
            return context.getPackageManager().getPackageInfo(app, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static long number(PackageInfo p) {
        return p == null ? 0 : Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? p.getLongVersionCode() : p.versionCode;
    }

    /** With only one of them there's nothing that could be wrong */
    public boolean fits() {
        return kinopen == null || addon == null || kinopens == addons;
    }

    /** That's the one to update */
    public boolean addonIsOlder() {
        return addons < kinopens;
    }

    public String older() {
        return addonIsOlder() ? Contract.ADDON : Contract.KINOPEN;
    }

    // ---- What to do about it

    /** To where it came from: the page in F-Droid, or Obtainium, or the page with the newest version */
    public void update(Activity from) {
        PackageManager all = from.getPackageManager();
        String app = older(), by = installer(all, app);
        // Android may not tell for another app
        if (by == null) by = installer(all, from.getPackageName());
        if (by != null) {
            if (go(from, new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + app)).setPackage(by))) return;
            // It has no page for that one, but it's in its list
            Intent list = by.contains("obtainium") ? all.getLaunchIntentForPackage(by) : null;
            if (list != null && go(from, list)) return;
        }
        if (!go(from, new Intent(Intent.ACTION_VIEW, Uri.parse(NEWEST)))) Toast.makeText(from, NEWEST, Toast.LENGTH_LONG).show();
    }

    /** Android's page about it has the button for that. Doing it from here would take one more permission */
    public static void remove(Activity from) {
        go(from, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", Contract.ADDON, null)));
    }

    @SuppressWarnings("deprecation")
    private static String installer(PackageManager all, String app) {
        try {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? all.getInstallSourceInfo(app).getInstallingPackageName() : all.getInstallerPackageName(app);
        } catch (PackageManager.NameNotFoundException | IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean go(Activity from, Intent to) {
        try {
            from.startActivity(to);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }
}
