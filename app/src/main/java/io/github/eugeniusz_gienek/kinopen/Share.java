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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.view.Menu;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.File;

/**
 * Hands a video or a picture to another app. That one gets an address which only it can open, and only for this one file,
 * as Android wants it. For a video on a server the add-on reads it while the other app does, so nothing has to be downloaded
 * first, and the other app never learns how to get to the server.
 */
final class Share {
    private Share() { }

    /** Where other apps get files of the phone from Kinopen (see the manifest) */
    static String files(Context context) {
        return context.getPackageName() + ".files";
    }

    /** For the menu of a video */
    static void choices(Activity from, Menu m, Uri video, String name) {
        m.add(R.string.report_share).setOnMenuItemClickListener(i -> {
            video(from, video, name);
            return true;
        });
        if (Contract.isFile(video)) m.add(R.string.save_as).setOnMenuItemClickListener(i -> {
            Saving.start(from, video, name);
            return true;
        });
    }

    static void video(Activity from, Uri video, String name) {
        // An address like that can have a password in it
        if (Contract.isLink(video)) {
            saveFirst(from, video, name);
            return;
        }
        Uri to = video;
        if (ContentResolver.SCHEME_FILE.equals(video.getScheme()) && video.getPath() != null) {
            File f = new File(video.getPath());
            if (!f.canRead()) {
                Toast.makeText(from, R.string.gone, Toast.LENGTH_LONG).show();
                return;
            }
            try {
                to = FileProvider.getUriForFile(from, files(from), f);
            } catch (IllegalArgumentException e) {
                // Not where other apps' files are either
                saveFirst(from, video, name);
                return;
            }
        } else if (Contract.isOurs(video)) {
            if (Addon.warn(from)) return;
            ProviderInfo addon = from.getPackageManager().resolveContentProvider(Contract.ADDON, 0);
            if (addon == null || !addon.grantUriPermissions) {
                new AlertDialog.Builder(from).setTitle(R.string.share_addon_title).setMessage(R.string.share_addon)
                        .setPositiveButton(R.string.network_get, (d, which) -> NetworkActivity.get(from))
                        .setNegativeButton(R.string.cancel, null).show();
                return;
            }
        }
        String type = Store.type(name);
        try {
            send(from, to, name, type == null ? "video/*" : type);
        } catch (SecurityException e) {
            Now.INSTANCE.note("not for others: " + e);
            saveFirst(from, video, name);
        }
    }

    /** The app it comes from only lets Kinopen have it, or its address isn't for others */
    private static void saveFirst(Activity from, Uri video, String name) {
        new AlertDialog.Builder(from).setTitle(R.string.share_not_from_there).setMessage(R.string.share_save_first)
                .setPositiveButton(R.string.save_as, (d, which) -> Saving.start(from, video, name))
                .setNegativeButton(R.string.cancel, null).show();
    }

    static Intent intent(Context context, Uri what, @Nullable String name, String type) {
        Intent i = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, what).putExtra(Intent.EXTRA_SUBJECT, name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(new ClipData(name, new String[]{type}, new ClipData.Item(what)));
        return Intent.createChooser(i, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static void send(Activity from, Uri what, @Nullable String name, String type) {
        try {
            from.startActivity(intent(from, what, name, type));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(from, R.string.share_nobody, Toast.LENGTH_LONG).show();
        }
    }
}
