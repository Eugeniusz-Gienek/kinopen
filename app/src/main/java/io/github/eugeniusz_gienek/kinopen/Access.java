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
package io.github.eugeniusz_gienek.kinopen;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/** May Kinopen see the videos on the phone? Only asked for its own list of them: opening one from elsewhere needs nothing */
final class Access {
    static final int NONE = 0, SOME = 1, ALL = 2;

    private Access() { }

    static int now(Context context) {
        if (has(context, Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? Manifest.permission.READ_MEDIA_VIDEO
                                                                               : Manifest.permission.READ_EXTERNAL_STORAGE)) return ALL;
        // Only those that were picked for Kinopen
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
               && has(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ? SOME : NONE;
    }

    /** The phone's music, and its playlists: Android counts them as the same */
    static boolean music(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? has(context, Manifest.permission.READ_MEDIA_AUDIO) : now(context) != NONE;
    }

    static void askMusic(Activity from, int request) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) from.requestPermissions(new String[]{Manifest.permission.READ_MEDIA_AUDIO}, request);
        else ask(from, request);
    }

    static boolean musicOnlyInSettings(Activity from) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? !from.shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_AUDIO)
                                                                      : onlyInSettings(from);
    }

    private static boolean has(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("InlinedApi")
    static void ask(Activity from, int request) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            from.requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}, request);
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            from.requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO}, request);
        else from.requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, request);
    }

    /** After a no: Android doesn't show its question anymore, only the settings are left */
    static boolean onlyInSettings(Activity from) {
        return !from.shouldShowRequestPermissionRationale(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                                                  ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    static Intent settings(Context context) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.getPackageName(), null));
    }
}
