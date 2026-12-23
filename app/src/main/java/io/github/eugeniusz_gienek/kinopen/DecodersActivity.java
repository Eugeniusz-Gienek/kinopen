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

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Which kinds of video the phone decodes, by hardware or by software */
@OptIn(markerClass = UnstableApi.class)
public class DecodersActivity extends Page {
    /** What videos mostly are nowadays comes first, also when the phone has nothing for it */
    private static final String[] FIRST = {MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_VP9,
                                           MimeTypes.VIDEO_DOLBY_VISION};

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_decoders);
        keepClear(findViewById(R.id.page));

        Map<String, List<Decoders.One>> kinds = new LinkedHashMap<>();
        for (String mime : FIRST) kinds.put(mime, new ArrayList<>());
        for (Decoders.One d : Decoders.video()) kinds.computeIfAbsent(d.mime, m -> new ArrayList<>()).add(d);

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
            boolean none = kind.getValue().isEmpty();
            how.setText(none ? R.string.decoder_none : hardware ? R.string.decoder_hardware : R.string.decoder_software_only);
            how.setTextColor(getColor(none ? R.color.text_dim : hardware ? R.color.hardware : R.color.software));
            TextView all = card.findViewById(R.id.decoder_list);
            all.setText(String.join("\n", lines));
            all.setVisibility(none ? View.GONE : View.VISIBLE);
            list.addView(card);
        }
    }
}
