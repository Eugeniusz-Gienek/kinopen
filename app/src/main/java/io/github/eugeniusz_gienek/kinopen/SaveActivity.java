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
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Speaks;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * "Save as…": what it's called and where it goes, with how much is free there. A video is then saved by Saving, which can
 * take long. A picture is saved right here, and whoever has asked for it learns where it is.
 */
public final class SaveActivity extends Speaks {
    /** With the answer for a picture: "Phone · Pictures/Kinopen" */
    static final String WHERE = "where", CALLED = "called";
    private static final String NAME = "name", PICTURE = "picture", BEFORE = "before", OURS = "ours", FOLDER = "folder", GONE = "gone";
    private static final int CHOOSE = 1;

    /** From a server, or from another app */
    static Intent video(Context from, Uri video, String name) {
        return new Intent(from, SaveActivity.class).setData(video).putExtra(NAME, name);
    }

    /** Ours: a file that nobody needs after this. Otherwise it's saved already, and only goes somewhere else. Gone: the usual place isn't there */
    static Intent picture(Context from, Uri picture, String name, boolean ours, boolean gone) {
        return new Intent(from, SaveActivity.class).setData(picture).putExtra(NAME, name).putExtra(PICTURE, true).putExtra(ours ? OURS : BEFORE, true).putExtra(GONE, gone);
    }

    private Uri from;
    private String called;
    private boolean picture, working;
    /** Somebody has chosen the place, and it isn't just the usual one */
    private boolean tapped;
    /** Of what's to be saved, or 0 as long as nobody knows */
    private long size;
    private List<Spots.Spot> spots = new ArrayList<>();
    @Nullable private Spots.Spot chosen;
    private EditText name;
    private RadioGroup list;
    private View save;

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        from = getIntent().getData();
        called = String.valueOf(getIntent().getStringExtra(NAME));
        picture = getIntent().getBooleanExtra(PICTURE, false);
        if (from == null) {
            finish();
            return;
        }
        setContentView(R.layout.save_as);
        // As wide as other boxes, also on a phone that lies
        DisplayMetrics screen = getResources().getDisplayMetrics();
        getWindow().setLayout(Math.round(Math.min(screen.widthPixels, 460 * screen.density)), WindowManager.LayoutParams.WRAP_CONTENT);
        name = findViewById(R.id.save_name);
        name.setText(Store.clean(called));
        list = findViewById(R.id.save_places);
        save = findViewById(R.id.save);
        save.setOnClickListener(v -> save());
        findViewById(R.id.save_cancel).setOnClickListener(v -> finish());
        findViewById(R.id.save_folder).setOnClickListener(v -> chooseFolder());
        findViewById(R.id.save_make_space).setOnClickListener(v -> Saving.makeSpace(this));
        fill(state == null ? null : state.getString(FOLDER));
        // The name is right in most cases, and the keyboard would only be in the way
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        new Thread(() -> {
            long is = 0;
            try (ParcelFileDescriptor f = getContentResolver().openFileDescriptor(from, "r")) {
                if (f != null) is = Math.max(0, f.getStatSize());
            } catch (IOException | RuntimeException e) {
                // Saving will say why
                Now.INSTANCE.later("no size: " + e);
            }
            long found = is;
            runOnUiThread(() -> {
                if (isFinishing() || found <= 0) return;
                size = found;
                fill(chosen == null ? null : chosen.id);
            });
        }, "size").start();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(FOLDER, chosen == null ? null : chosen.id);
    }

    /** Somebody may have made some space meanwhile */
    @Override
    protected void onRestart() {
        super.onRestart();
        if (list != null) fill(chosen == null ? null : chosen.id);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing() && !working && getIntent().getBooleanExtra(OURS, false)) dropOurs();
    }

    private void dropOurs() {
        File f = from == null || from.getPath() == null ? null : new File(from.getPath());
        if (f != null && f.exists() && !f.delete()) Now.INSTANCE.later("an old picture stays");
    }

    // ---- The places

    /** Id: of the one that's chosen now. Null: the same as the last time, or another one if it doesn't fit there */
    private void fill(@Nullable String id) {
        spots = Spots.all(this, called, picture);
        Spots.Spot last = Spots.last(this, called, picture), now = null, room = null;
        for (Spots.Spot s : spots) {
            if (s.id.equals(id)) now = s;
            if (room == null && s.takes(size)) room = s;
        }
        // One that somebody has tapped stays, even if it says that there's not enough space
        if (now == null || !tapped && !now.takes(size)) now = last != null && last.takes(size) || room == null ? last : room;
        if (now == null) now = spots.get(0);
        list.setOnCheckedChangeListener(null);
        // It would take the old one for the same as the new one
        list.clearCheck();
        list.removeAllViews();
        for (int n = 0; n < spots.size(); n++) {
            Spots.Spot s = spots.get(n);
            RadioButton b = (RadioButton) getLayoutInflater().inflate(R.layout.spot, list, false);
            b.setId(n + 1);
            b.setText(says(s));
            list.addView(b);
            if (s == now) list.check(n + 1);
        }
        chosen = now;
        list.setOnCheckedChangeListener((g, n) -> {
            if (n < 1 || n > spots.size()) return;
            tapped = true;
            chosen = spots.get(n - 1);
            show();
        });
        show();
    }

    private CharSequence says(Spots.Spot s) {
        boolean takes = s.takes(size);
        String free = s.free < 0 ? null : getString(takes ? R.string.save_free : R.string.save_too_little, Words.size(this, s.free));
        String below = s.folder.isEmpty() ? free == null ? "" : free : free == null ? s.folder : s.folder + " · " + free;
        SpannableString t = new SpannableString(s.label + "\n" + below);
        int at = s.label.length() + 1;
        t.setSpan(new AbsoluteSizeSpan(13, true), at, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setSpan(new ForegroundColorSpan(getColor(R.color.text_dim)), at, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!takes && free != null) t.setSpan(new ForegroundColorSpan(getColor(R.color.danger)), t.length() - free.length(), t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return t;
    }

    private void show() {
        TextView about = findViewById(R.id.save_about);
        about.setText(size > 0 && !picture ? Words.size(this, size) : null);
        about.setVisibility(size > 0 && !picture ? View.VISIBLE : View.GONE);
        TextView gone = findViewById(R.id.save_gone);
        gone.setVisibility(getIntent().getBooleanExtra(GONE, false) ? View.VISIBLE : View.GONE);
        boolean takes = chosen != null && chosen.takes(size), phoneFull = false;
        for (Spots.Spot s : spots) phoneFull |= s.isPhone() && !s.takes(size);
        findViewById(R.id.save_make_space).setVisibility(phoneFull ? View.VISIBLE : View.GONE);
        save.setEnabled(takes && !working);
        save.setAlpha(takes && !working ? 1 : .4f);
    }

    private void chooseFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        // It opens where such things usually are. From there everything else can be reached, cards and clouds, too
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + (picture ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_MOVIES)));
        try {
            startActivityForResult(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), CHOOSE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.backup_no_picker, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, @Nullable Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CHOOSE || result != RESULT_OK || data == null || data.getData() == null) return;
        Spots.Spot s = Spots.add(this, data.getData());
        if (s == null) {
            Toast.makeText(this, getString(R.string.report_failed, data.getData().getAuthority()), Toast.LENGTH_LONG).show();
            return;
        }
        tapped = true;
        fill(s.id);
    }

    // ---- And there it goes

    /** What it's called ends as it should, or nobody would know what it is */
    static String withEnd(String typed, String before) {
        String name = Store.clean(typed);
        int dot = before.lastIndexOf('.');
        String end = dot < 0 ? "" : before.substring(dot);
        if (end.isEmpty() || name.regionMatches(true, name.length() - end.length(), end, 0, end.length()) && name.length() > end.length()) return name;
        return (typed.trim().isEmpty() || name.equalsIgnoreCase(end.substring(1)) ? Store.clean(before.substring(0, dot)) : name) + end;
    }

    private void save() {
        Spots.Spot in = chosen;
        if (in == null || working) return;
        String as = withEnd(name.getText().toString(), called);
        // Only old Androids have a question about that
        if (in.isPhone() && !Store.allowed(this)) {
            Saving.allowed(this, a -> save());
            return;
        }
        boolean before = getIntent().getBooleanExtra(BEFORE, false);
        Spots.Spot usual = Spots.last(this, called, picture);
        if (before && usual != null && usual.id.equals(in.id) && as.equals(Store.clean(called))) {
            // That's where it is already
            finish();
            return;
        }
        Spots.choose(this, in, picture);
        if (!picture) {
            finish();
            Saving.begin(this, from, as, in);
            return;
        }
        working = true;
        show();
        Uri what = from;
        Context app = getApplicationContext();
        new Thread(() -> {
            Uri is = null;
            String why = null;
            try {
                Store.Target to = Store.file(app, in, as, true);
                try (InputStream i = app.getContentResolver().openInputStream(what)) {
                    if (i == null) throw new IOException();
                    copy(i, to.out);
                    is = to.done();
                } catch (IOException | RuntimeException e) {
                    to.drop();
                    throw e;
                }
                // It's somewhere else now
                if (before) Store.remove(app, what);
            } catch (IOException | RuntimeException e) {
                why = String.valueOf(e.getMessage());
            }
            Uri saved = is;
            String says = why;
            runOnUiThread(() -> {
                working = false;
                if (saved == null) {
                    Toast.makeText(app, getString(R.string.report_failed, says), Toast.LENGTH_LONG).show();
                    if (!isDestroyed()) show();
                    return;
                }
                setResult(RESULT_OK, new Intent().setDataAndType(saved, "image/png").putExtra(WHERE, in.says()).putExtra(CALLED, as));
                finish();
            });
        }, "save").start();
    }

    private static void copy(InputStream from, OutputStream to) throws IOException {
        byte[] b = new byte[1 << 16];
        for (int n; (n = from.read(b)) > 0; ) to.write(b, 0, n);
    }
}
