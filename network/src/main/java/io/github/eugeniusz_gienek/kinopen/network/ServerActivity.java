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
package io.github.eugeniusz_gienek.kinopen.network;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import okhttp3.HttpUrl;

/** The form for a server. It's only kept when it works, so that nobody finds out later that it doesn't */
public class ServerActivity extends Page {
    private static final int KEY = 1, KEY_MOST = 64 << 10;

    private Server server;
    private boolean fresh, trying;
    private RadioGroup kind;
    private EditText address, port, user, password, passphrase, folder, name;
    private TextView problem;
    private Button save;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Passwords are typed here: not for screenshots, nor for the pictures of the recent apps
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_server);
        keepClear(findViewById(R.id.page));
        kind = findViewById(R.id.kind);
        address = findViewById(R.id.address);
        port = findViewById(R.id.port);
        user = findViewById(R.id.user);
        password = findViewById(R.id.password);
        passphrase = findViewById(R.id.passphrase);
        folder = findViewById(R.id.folder);
        name = findViewById(R.id.name);
        problem = findViewById(R.id.problem);
        save = findViewById(R.id.save);

        server = Servers.one(this, getIntent().getStringExtra(Contract.SERVER));
        fresh = server == null;
        if (fresh) server = new Server();
        ((TextView) findViewById(R.id.head_title)).setText(fresh ? R.string.add_server : R.string.change_server);
        if (state == null) {
            kind.check(Server.SMB.equals(server.kind) ? R.id.kind_smb : Server.NFS.equals(server.kind) ? R.id.kind_nfs : Server.DAV.equals(server.kind) ? R.id.kind_dav : R.id.kind_sftp);
            address.setText(server.address);
            port.setText(server.port > 0 ? String.valueOf(server.port) : "");
            user.setText(server.user);
            password.setText(server.password);
            passphrase.setText(server.passphrase);
            folder.setText(server.folder);
            name.setText(server.name);
        } else {
            server.key = state.getString("key", "");
            server.keyName = state.getString("keyName", "");
        }
        findViewById(R.id.kind_nfs).setVisibility(Nfs.THERE ? View.VISIBLE : View.GONE);
        kind.setOnCheckedChangeListener((g, id) -> show());
        address.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                show();
            }
        });
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.key).setOnClickListener(v -> {
            if (server.key.isEmpty()) pickKey();
            else {
                server.key = server.keyName = "";
                show();
            }
        });
        save.setOnClickListener(v -> tryIt());
        View remove = findViewById(R.id.remove);
        remove.setVisibility(fresh ? View.GONE : View.VISIBLE);
        remove.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(getString(R.string.remove_title, server.title()))
                .setMessage(R.string.remove_about)
                .setPositiveButton(R.string.remove, (d, which) -> remove())
                .setNegativeButton(R.string.cancel, null).show());
        show();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("key", server.key);
        out.putString("keyName", server.keyName);
    }

    private String chosen() {
        int id = kind.getCheckedRadioButtonId();
        return id == R.id.kind_smb ? Server.SMB : id == R.id.kind_nfs ? Server.NFS : id == R.id.kind_dav ? Server.DAV : Server.SFTP;
    }

    /** Each kind has its own questions */
    private void show() {
        String k = chosen();
        boolean dav = Server.DAV.equals(k), sftp = Server.SFTP.equals(k), nfs = Server.NFS.equals(k), key = !server.key.isEmpty();
        address.setHint(dav ? R.string.address_hint_dav : R.string.address_hint);
        port.setHint(getString(R.string.port_hint, Server.SMB.equals(k) ? 445 : nfs ? 2049 : 22));
        ((TextView) findViewById(R.id.user_label)).setText(nfs ? R.string.user_id : R.string.user);
        user.setHint(nfs ? getString(R.string.user_id_hint) : null);
        findViewById(R.id.password_part).setVisibility(nfs ? View.GONE : View.VISIBLE);
        findViewById(R.id.nfs_about).setVisibility(nfs ? View.VISIBLE : View.GONE);
        folder.setHint(sftp ? R.string.folder_hint_sftp : R.string.folder_hint_smb);
        findViewById(R.id.port_part).setVisibility(dav ? View.GONE : View.VISIBLE);
        findViewById(R.id.folder_part).setVisibility(dav ? View.GONE : View.VISIBLE);
        String to = text(address).toLowerCase(Locale.ROOT);
        findViewById(R.id.address_open).setVisibility(dav && (to.startsWith("http://") || to.startsWith("dav://") || to.startsWith("webdav://"))
                                                                    ? View.VISIBLE : View.GONE);
        TextView b = findViewById(R.id.key);
        b.setVisibility(sftp ? View.VISIBLE : View.GONE);
        b.setText(key ? getString(R.string.key_remove, server.keyName) : getString(R.string.key_use));
        findViewById(R.id.passphrase_part).setVisibility(sftp && key ? View.VISIBLE : View.GONE);
    }

    // ---- The key

    private void pickKey() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), KEY);
        } catch (ActivityNotFoundException e) {
            say(getString(R.string.key_no_picker));
        }
    }

    @Override
    protected void onActivityResult(int request, int result, @Nullable Intent data) {
        super.onActivityResult(request, result, data);
        if (request != KEY || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0 && all.size() <= KEY_MOST; ) all.write(b, 0, n);
            String text = new String(all.toByteArray(), StandardCharsets.UTF_8);
            // The one next to it that ends with .pub is easily taken by mistake
            if (all.size() > KEY_MOST || !text.contains("PRIVATE KEY") && !text.startsWith("PuTTY-User-Key-File")) {
                say(getString(R.string.key_wrong));
                return;
            }
            server.key = text;
            server.keyName = nameOf(uri);
            say(null);
            show();
        } catch (IOException | RuntimeException e) {
            say(getString(R.string.key_wrong));
        }
    }

    private String nameOf(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // Its address has to do
        }
        return String.valueOf(uri.getLastPathSegment());
    }

    // ---- Does it work?

    private static String text(EditText e) {
        return e.getText().toString().trim();
    }

    /** From the form. The identity only goes with the server it was from */
    private Server filled() {
        Server s = new Server();
        s.id = server.id;
        s.kind = chosen();
        s.user = text(user);
        if (Server.DAV.equals(s.kind)) {
            s.address = Dav.address(text(address));
            // The address is shown in the list, so nobody's name and password belong in there
            HttpUrl u = HttpUrl.parse(s.address);
            if (u != null && (!u.username().isEmpty() || !u.password().isEmpty())) {
                if (s.user.isEmpty()) s.user = u.username();
                s.address = u.newBuilder().username("").password("").build().toString();
            }
        } else {
            try {
                s.port = text(port).isEmpty() ? 0 : Integer.parseInt(text(port));
            } catch (NumberFormatException e) {
                s.port = 0;
            }
            s.folder = text(folder);
            s.typed(text(address));
        }
        s.password = Server.NFS.equals(s.kind) ? "" : password.getText().toString();
        s.name = text(name);
        if (Server.SFTP.equals(s.kind)) {
            s.key = server.key;
            s.keyName = server.keyName;
            s.passphrase = server.key.isEmpty() ? "" : passphrase.getText().toString();
            if (s.address.equals(server.address) && s.realPort() == server.realPort()) s.identity = server.identity;
        }
        return s;
    }

    private void tryIt() {
        if (text(address).isEmpty()) {
            say(getString(R.string.address_missing));
            address.requestFocus();
            return;
        }
        Server s = filled();
        if (Server.NFS.equals(s.kind) && !Nfs.isWho(s.user)) {
            say(getString(R.string.user_id_wrong));
            user.requestFocus();
            return;
        }
        tryIt(s);
    }

    private void tryIt(Server s) {
        if (trying) return;
        busy(true);
        new Thread(() -> {
            Problem why = null;
            try {
                Connection c = Connection.to(s);
                try {
                    c.list("");
                } finally {
                    c.close();
                }
                Servers.put(getApplicationContext(), s);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("KinopenNetwork", "It doesn't work: " + e, e);
                why = Problem.of(e);
            }
            Problem p = why;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                busy(false);
                if (p == null) finish();
                else if (p.what == Problem.What.NEW_IDENTITY) introduce(s, p);
                else say(p.words(this));
            });
        }, "try").start();
    }

    /** The first time one can't know if it's really the right server at the other end. Whoever set it up can */
    private void introduce(Server s, Problem p) {
        new AlertDialog.Builder(this).setTitle(R.string.identity_title)
                .setMessage(getString(R.string.identity_about, s.address, p.detail))
                .setPositiveButton(R.string.identity_right, (d, which) -> {
                    s.identity = p.identity == null ? "" : p.identity;
                    tryIt(s);
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void busy(boolean on) {
        trying = on;
        save.setEnabled(!on);
        save.setAlpha(on ? 0.6f : 1);
        save.setText(on ? R.string.connecting : R.string.connect);
        if (on) say(null);
    }

    private void say(@Nullable String what) {
        problem.setText(what);
        problem.setVisibility(what == null ? View.GONE : View.VISIBLE);
        // It can be further down than the screen goes
        if (what != null) problem.post(() -> problem.requestRectangleOnScreen(new Rect(0, 0, problem.getWidth(), problem.getHeight() + save.getHeight())));
    }

    private void remove() {
        try {
            Servers.remove(this, server.id);
            finish();
        } catch (IOException e) {
            say(getString(R.string.problem_other, e.getMessage()));
        }
    }
}
