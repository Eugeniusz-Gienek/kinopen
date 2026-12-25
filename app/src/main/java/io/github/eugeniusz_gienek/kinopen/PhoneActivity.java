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

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the screen can do, and which kinds of video the phone decodes, by hardware or by software */
@OptIn(markerClass = UnstableApi.class)
public class PhoneActivity extends Page {
    /** What videos mostly are nowadays comes first, also when the phone has nothing for it */
    private static final String[] FIRST = {MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_VP9,
                                           MimeTypes.VIDEO_DOLBY_VISION};

    /** Only of interest because Kinopen brings its own */
    private static final String[] OLD = {MimeTypes.VIDEO_MP4V, MimeTypes.VIDEO_MPEG2, MimeTypes.VIDEO_VC1, MimeTypes.VIDEO_MJPEG};
    private static final String[] SOUND = {MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS,
                                           MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3,
                                           MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD};

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_phone);
        keepClear(findViewById(R.id.page));
        head(R.string.phone);

        screen();
        Handler main = new Handler(Looper.getMainLooper());
        Context app = getApplicationContext();
        @SuppressWarnings("deprecation") Display display = getWindowManager().getDefaultDisplay();
        new Thread(() -> {
            String facts = Phone.text(Phone.facts(app, display));
            main.post(() -> {
                if (!isDestroyed()) ((TextView) findViewById(R.id.phone_facts)).setText(facts.trim());
            });
        }, "phone").start();
        findViewById(R.id.copy_all).setOnClickListener(v -> copy());
        meter = new Heat.Meter(this, this::heat);

        Map<String, List<Decoders.One>> kinds = new LinkedHashMap<>();
        for (String mime : FIRST) kinds.put(mime, new ArrayList<>());
        for (Decoders.One d : Decoders.video()) kinds.computeIfAbsent(d.mime, m -> new ArrayList<>()).add(d);

        for (String mime : OLD) if (Soft.decoder(mime) != null) kinds.computeIfAbsent(mime, m -> new ArrayList<>());

        ViewGroup list = findViewById(R.id.list);
        for (Map.Entry<String, List<Decoders.One>> kind : kinds.entrySet()) {
            View card = getLayoutInflater().inflate(R.layout.decoder, list, false);
            ((TextView) card.findViewById(R.id.decoder_kind)).setText(Tech.codec(kind.getKey()));
            boolean hardware = false;
            List<String> lines = new ArrayList<>();
            for (Decoders.One d : kind.getValue()) {
                hardware |= d.hardware;
                lines.add(getString(d.hardware ? R.string.decoder_hardware : R.string.decoder_software) + ": "
                          + (d.maxWidth > 0 ? getString(R.string.decoder_size, d.maxWidth, d.maxHeight) : getString(R.string.decoder_size_unknown))
                          + ", " + (d.fps4k > 0 ? getString(R.string.decoder_4k, d.fps4k) : getString(R.string.decoder_no_4k))
                          + "\n" + d.name);
            }
            TextView how = card.findViewById(R.id.decoder_how);
            if (Soft.decoder(kind.getKey()) != null) lines.add(getString(R.string.decoder_own));
            boolean none = lines.isEmpty();
            how.setText(none ? R.string.decoder_none : hardware ? R.string.decoder_hardware : R.string.decoder_software_only);
            how.setTextColor(getColor(none ? R.color.text_dim : hardware ? R.color.hardware : R.color.software));
            TextView all = card.findViewById(R.id.decoder_list);
            all.setText(String.join("\n", lines));
            all.setVisibility(none ? View.GONE : View.VISIBLE);
            list.addView(card);
        }

        List<String> lines = new ArrayList<>();
        for (String mime : SOUND)
            lines.add(Tech.codec(mime) + ": " + getString(Decoders.sound(mime) ? R.string.sound_phone
                                                           : Soft.decoder(mime) != null ? R.string.sound_own : R.string.sound_none));
        View card = getLayoutInflater().inflate(R.layout.decoder, list, false);
        ((TextView) card.findViewById(R.id.decoder_kind)).setText(R.string.sound);
        ((TextView) card.findViewById(R.id.decoder_list)).setText(String.join("\n", lines));
        list.addView(card);

        TextView about = findViewById(R.id.own_about);
        about.setVisibility(Soft.THERE ? View.VISIBLE : View.GONE);
        if (Soft.THERE) about.setText(getString(R.string.own_about, Soft.version()));
    }

    private Heat.Meter meter;

    @Override
    protected void onResume() {
        super.onResume();
        meter.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        meter.stop();
    }

    private void heat(Heat.Reading r) {
        String unknown = getString(R.string.heat_not_told);
        List<String> lines = new ArrayList<>();
        lines.add(getString(R.string.heat_battery) + ": " + (Float.isNaN(r.battery) ? unknown : Words.degrees(this, r.battery)));
        lines.add(getString(R.string.heat_cpu) + ": " + (Float.isNaN(r.cpu) ? unknown : Words.degrees(this, r.cpu)));
        lines.add(getString(R.string.heat_gpu) + ": " + (Float.isNaN(r.gpu) ? unknown : Words.degrees(this, r.gpu)));
        int[] words = {R.string.heat_status_0, R.string.heat_status_1, R.string.heat_status_2, R.string.heat_status_3, R.string.heat_status_4,
                       R.string.heat_status_5, R.string.heat_status_6};
        if (r.status >= 0) lines.add(getString(R.string.heat_android, getString(words[Math.min(r.status, words.length - 1)])));
        ((TextView) findViewById(R.id.phone_heat)).setText(String.join("\n", lines));
    }

    /** All that's on this page, for a message to somebody who helps */
    private void copy() {
        StringBuilder b = new StringBuilder("Kinopen ").append(BuildConfig.VERSION_NAME).append('\n');
        text(findViewById(R.id.list), b);
        ClipboardManager board = getSystemService(ClipboardManager.class);
        if (board == null) return;
        board.setPrimaryClip(ClipData.newPlainText(getString(R.string.phone), b));
        // Newer ones say so themselves
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
    }

    private static void text(View v, StringBuilder b) {
        if (v.getVisibility() != View.VISIBLE || v.isClickable() && !(v instanceof TextView && ((TextView) v).isTextSelectable())) return;
        if (v instanceof TextView && ((TextView) v).length() > 0) b.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) text(((ViewGroup) v).getChildAt(n), b);
    }

    @SuppressWarnings("deprecation")
    private void screen() {
        Display display = getWindowManager().getDefaultDisplay();
        Panel panel = new Panel(this);
        String hdr = Panel.hdr(display);
        List<String> lines = Panel.modes(display);
        lines.add(getString(R.string.screen_now, panel.now()));
        lines.add(hdr.isEmpty() ? getString(R.string.screen_no_hdr) : "HDR: " + hdr);
        ((TextView) findViewById(R.id.screen_modes)).setText(String.join("\n", lines));
        View compare = findViewById(R.id.compare);
        compare.setVisibility(panel.hasHigh() ? View.VISIBLE : View.GONE);
        compare.setOnClickListener(v -> startActivity(new Intent(this, CompareActivity.class)));
    }
}
