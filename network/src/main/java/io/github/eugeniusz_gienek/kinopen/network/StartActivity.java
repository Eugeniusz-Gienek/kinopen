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
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The servers. Watching happens in Kinopen */
public class StartActivity extends Page {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_start);
        keepClear(findViewById(R.id.page));
        findViewById(R.id.add).setOnClickListener(v -> startActivity(new Intent(this, ServerActivity.class)));
        findViewById(R.id.licences).setOnClickListener(v -> licences());
        ((TextView) findViewById(R.id.version)).setText(getString(R.string.version, BuildConfig.VERSION_NAME));
    }

    private void licences() {
        StringBuilder all = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getResources().openRawResource(R.raw.licences), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) all.append(l).append('\n');
        } catch (IOException e) {
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.licences).setMessage(all).setPositiveButton(R.string.close, null).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ViewGroup list = findViewById(R.id.list);
        list.removeAllViews();
        List<Server> all = Servers.all(this);
        for (Server s : all) {
            View row = getLayoutInflater().inflate(R.layout.server, list, false);
            ((TextView) row.findViewById(R.id.server_name)).setText(s.title());
            ((TextView) row.findViewById(R.id.server_about)).setText(s.about());
            row.setOnClickListener(v -> startActivity(new Intent(this, ServerActivity.class).putExtra(Contract.SERVER, s.id)));
            list.addView(row);
        }
        findViewById(R.id.none).setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);

        Intent kinopen = getPackageManager().getLaunchIntentForPackage(Contract.KINOPEN);
        findViewById(R.id.no_kinopen).setVisibility(kinopen == null ? View.VISIBLE : View.GONE);
        View open = findViewById(R.id.open_kinopen);
        open.setVisibility(kinopen == null || all.isEmpty() ? View.GONE : View.VISIBLE);
        open.setOnClickListener(v -> startActivity(kinopen));
    }
}
