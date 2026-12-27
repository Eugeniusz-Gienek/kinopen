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
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Language;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/** Saves all settings to a file somebody chooses, and brings them back from there. For the settings page */
final class BackupDialogs {
    /** What the page gets back from the phone's file picker */
    static final int SAVE = 20, LOAD = 21;
    private static final int LEAST = 8, MOST_BYTES = 64 << 20;

    private final Activity page;
    private final Runnable changed;

    BackupDialogs(Activity page, Runnable changed) {
        this.page = page;
        this.changed = changed;
    }

    /** Older phones don't have all it takes */
    static boolean possible() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
    }

    /** Sealed, waiting for the place where it goes. Android may end the app while somebody looks for one */
    private static File waiting(Context context) {
        return new File(context.getNoBackupFilesDir(), "backup");
    }

    // ---- To a file

    void save() {
        // Without a word about it, the servers would be missing in the file
        if (Addon.warn(page)) return;
        askPassword(R.string.backup_save, Addon.installed(page) ? R.string.backup_save_servers : R.string.backup_save_about, true, password -> {
            AlertDialog moment = moment();
            work(() -> {
                byte[] all = Backup.all(page.getApplicationContext());
                try (OutputStream out = new FileOutputStream(waiting(page))) {
                    out.write(Sealed.seal(all, password));
                }
                Arrays.fill(password, ' ');
                return null;
            }, moment, x -> {
                String name = "kinopen-" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()) + ".backup";
                pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).putExtra(Intent.EXTRA_TITLE, name), SAVE);
            });
        });
    }

    private void saveTo(Uri to) {
        work(() -> {
            File f = waiting(page);
            // "t": over what's there, if it's an older one
            try (OutputStream out = page.getContentResolver().openOutputStream(to, "wt")) {
                if (out == null) throw new FileNotFoundException();
                try (InputStream in = new FileInputStream(f)) {
                    out.write(read(in));
                }
            } finally {
                if (!f.delete()) f.deleteOnExit();
            }
            return null;
        }, moment(), x -> say(R.string.backup_saved, page.getString(R.string.backup_saved_about)));
    }

    // ---- And back

    void load() {
        if (Addon.warn(page)) return;
        pick(new Intent(Intent.ACTION_OPEN_DOCUMENT), LOAD);
    }

    private void loadFrom(Uri from) {
        work(() -> {
            try (InputStream in = page.getContentResolver().openInputStream(from)) {
                if (in == null) throw new FileNotFoundException();
                return read(in);
            }
        }, null, file -> {
            if (Sealed.is(file)) open(file, R.string.backup_load_about);
            else say(R.string.backup_load, page.getString(R.string.backup_other_file));
        });
    }

    private void open(byte[] file, int about) {
        askPassword(R.string.backup_load, about, false, password -> work(() -> {
            try {
                return Backup.back(page.getApplicationContext(), Sealed.open(file, password));
            } catch (Sealed.Shut e) {
                return null;
            } finally {
                Arrays.fill(password, ' ');
            }
        }, moment(), back -> {
            if (back == null) {
                open(file, R.string.backup_wrong);
                return;
            }
            changed.run();
            say(R.string.backup_loaded, back.servers > 0 ? page.getString(R.string.backup_loaded_servers, back.servers)
                    : back.servers < 0 ? page.getString(R.string.backup_loaded_no_addon) : page.getString(R.string.backup_loaded_about), () -> {
                if (back.language == null || back.language.equals(Language.now(page))) return;
                Language.set(page, back.language);
                NetworkActivity.speak(page);
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) page.recreate();
            });
        }));
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] b = new byte[16 << 10];
        for (int n; (n = in.read(b)) > 0 && all.size() <= MOST_BYTES; ) all.write(b, 0, n);
        return all.toByteArray();
    }

    // ---- The parts

    /** True if it was for this */
    boolean result(int request, int result, @Nullable Intent data) {
        if (request != SAVE && request != LOAD) return false;
        Uri uri = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (uri != null && request == SAVE) saveTo(uri);
        else if (uri != null) loadFrom(uri);
        else if (request == SAVE && !waiting(page).delete()) waiting(page).deleteOnExit();
        return true;
    }

    private void pick(Intent how, int request) {
        try {
            page.startActivityForResult(how.addCategory(Intent.CATEGORY_OPENABLE).setType(request == SAVE ? "application/octet-stream" : "*/*"), request);
        } catch (ActivityNotFoundException e) {
            say(request == SAVE ? R.string.backup_save : R.string.backup_load, page.getString(R.string.backup_no_picker));
        }
    }

    private interface Got<T> {
        void is(T what);
    }

    private interface Job<T> {
        T run() throws IOException, GeneralSecurityException, JSONException;
    }

    /** Not on the main thread: the password takes its time on purpose */
    private <T> void work(Job<T> job, @Nullable AlertDialog moment, Got<T> then) {
        new Thread(() -> {
            T got = null;
            Exception why = null;
            try {
                got = job.run();
            } catch (IOException | GeneralSecurityException | JSONException | RuntimeException e) {
                Log.w("Kinopen", "Backup: " + e.getClass());
                why = e;
            }
            T is = got;
            boolean ok = why == null;
            page.runOnUiThread(() -> {
                if (page.isFinishing() || page.isDestroyed()) return;
                if (moment != null) moment.dismiss();
                if (ok) then.is(is);
                else say(R.string.backup, page.getString(R.string.backup_failed));
            });
        }, "backup").start();
    }

    private AlertDialog moment() {
        return new AlertDialog.Builder(page).setMessage(R.string.backup_moment).setCancelable(false).show();
    }

    private void say(int title, String what) {
        say(title, what, () -> { });
    }

    private void say(int title, String what, Runnable then) {
        new AlertDialog.Builder(page).setTitle(title).setMessage(what).setPositiveButton(R.string.close, null).setOnDismissListener(d -> then.run()).show();
    }

    /** Twice for a new one: a slip of the finger, and nobody could ever open it */
    private void askPassword(int title, int about, boolean fresh, Got<char[]> then) {
        LinearLayout all = new LinearLayout(page);
        all.setOrientation(LinearLayout.VERTICAL);
        int side = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24, page.getResources().getDisplayMetrics()));
        all.setPadding(side, side / 3, side, 0);
        TextView t = new TextView(page);
        t.setText(about);
        t.setTextSize(15);
        t.setTextColor(page.getColor(R.color.text_dim));
        all.addView(t);
        EditText first = field(R.string.backup_password, R.id.password), second = field(R.string.backup_password_again, R.id.password_again);
        all.addView(first);
        if (fresh) all.addView(second);
        AlertDialog d = new AlertDialog.Builder(page).setTitle(title).setView(all).setPositiveButton(R.string.go_on, null)
                .setNegativeButton(R.string.cancel, null).create();
        if (d.getWindow() != null) d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] p = new char[first.length()];
            first.getText().getChars(0, p.length, p, 0);
            if (fresh && p.length < LEAST) first.setError(page.getString(R.string.backup_password_short, LEAST));
            else if (fresh && !first.getText().toString().contentEquals(second.getText())) second.setError(page.getString(R.string.backup_password_other));
            else if (p.length > 0) {
                d.dismiss();
                then.is(p);
            }
        });
        first.requestFocus();
    }

    private EditText field(int hint, int id) {
        EditText e = new EditText(page);
        e.setId(id);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }
}
