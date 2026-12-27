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

import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Which letters the bytes of a text file stand for. Newer files are Unicode, and one can tell. The older ones have one byte for
 * a letter and don't say which language that's for, so "ę" turns into "ê" somewhere else. But each language only uses a few of
 * the possible letters, and with the wrong ones it looks odd right away: that's what's counted here.
 */
final class Encoding {
    static final class Kind {
        final String charset;
        /** Languages that were written with it, the one with the most speakers first */
        final String[] languages;
        private final String[] letters;

        /** Each language with its letters beyond a to z: "pl ąćę" */
        Kind(String charset, String... languages) {
            this.charset = charset;
            this.languages = new String[languages.length];
            letters = new String[languages.length];
            for (int n = 0; n < languages.length; n++) {
                int at = languages[n].indexOf(' ');
                this.languages[n] = languages[n].substring(0, at);
                letters[n] = languages[n].substring(at + 1);
            }
        }

        @Nullable
        private Charset there() {
            try {
                return Charset.forName(charset);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    static final String UNICODE = "UTF-8";
    /** The likelier ones first. Those with more than one byte for a letter are told by whether it works out at all */
    static final Kind[] KINDS = {
            new Kind("windows-1250", "pl ąćęłńóśźż", "cs áčďéěíňóřšťúůýž", "hu áéíóöőúüű", "ro ăâîşţ", "sk áäčďéíľĺňóôŕšťúýž", "hr čćđšž", "sl čšž"),
            new Kind("windows-1252", "es áéíñóúü¿¡", "fr àâæçèéêëîïôùûüœ", "de äöüß", "pt áâãàçéêíóôõúü", "it àèéìíòóùú", "nl äëïéèöüó", "sv åäöé", "da æøåé", "nb æøåéòô", "fi äöå", "ca àçèéíïòóúü·"),
            new Kind("windows-1251", "uk абвгґдеєжзиіїйклмнопрстуфхцчшщьюя", "bg абвгдежзийклмнопрстуфхцчшщъьюя", "sr абвгдђежзијклљмнњопрстћуфхцчџш"),
            new Kind("windows-1253", "el αβγδεζηθικλμνξοπρσςτυφχψωάέήίόύώϊϋΐΰ"),
            new Kind("windows-1254", "tr çğıöşüâîû"),
            new Kind("windows-1257", "lt ąčęėįšųūž", "lv āčēģīķļņšūž", "et äõöüšž"),
            new Kind("windows-1256", "ar ابتثجحخدذرزسشصضطظعغفقكلمنهويءآأؤإئةىًٌٍَُِّْـ،؛؟"),
            new Kind("Shift_JIS", "ja "),
            new Kind("windows-949", "ko "),
            new Kind("GB18030", "zh-Hans "),
            new Kind("Big5", "zh-Hant "),
            // The same letters at other places
            new Kind("ISO-8859-2", "pl ąćęłńóśźż", "cs áčďéěíňóřšťúůýž", "hu áéíóöőúüű", "sk áäčďéíľĺňóôŕšťúýž", "hr čćđšž", "sl čšž"),
            new Kind("KOI8-U", "uk абвгґдеєжзиіїйклмнопрстуфхцчшщьюя"),
    };

    private Encoding() { }

    /** Hints: languages it's likely to be in, the likeliest first. They only matter if it isn't clear otherwise */
    static String guess(byte[] b, Collection<String> hints) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) return UNICODE;
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) return "UTF-16LE";
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) return "UTF-16BE";
        int even = 0, odd = 0, look = Math.min(b.length, 2000);
        for (int n = 0; n < look; n++) if (b[n] == 0) {
            if (n % 2 == 0) even++;
            else odd++;
        }
        if (odd > look / 4) return "UTF-16LE";
        if (even > look / 4) return "UTF-16BE";
        if (isUnicode(b)) return UNICODE;

        String best = "windows-1252";
        double most = -Double.MAX_VALUE;
        byte[] some = b.length > 200_000 ? java.util.Arrays.copyOf(b, 200_000) : b;
        for (Kind k : KINDS) {
            Charset c = k.there();
            if (c == null) continue;
            String text = new String(some, c);
            for (int n = 0; n < k.languages.length; n++) {
                double points = k.letters[n].isEmpty() ? asian(text, k.languages[n]) : points(text, k.letters[n]);
                int hint = 0;
                for (String h : hints) {
                    if (h.equals(k.languages[n]) || h.startsWith("zh") && k.languages[n].startsWith("zh")) {
                        points += 0.06 / (1 + hint);
                        break;
                    }
                    hint++;
                }
                if (points <= most) continue;
                most = points;
                best = k.charset;
            }
        }
        return best;
    }

    /** One that's cut off or a few broken places don't matter */
    private static boolean isUnicode(byte[] b) {
        int good = 0, bad = 0;
        for (int n = 0; n < b.length; n++) {
            int c = b[n] & 0xFF;
            if (c < 0x80) continue;
            int more = c >= 0xC2 && c < 0xE0 ? 1 : c >= 0xE0 && c < 0xF0 ? 2 : c >= 0xF0 && c < 0xF5 ? 3 : 0;
            boolean fits = more > 0;
            for (int k = 1; k <= more && fits; k++) fits = n + k >= b.length || (b[n + k] & 0xC0) == 0x80;
            if (fits) {
                good++;
                n += more;
            } else bad++;
        }
        return bad == 0 || good > bad * 20;
    }

    /** From 1, all are letters of this language, down to far below 0 */
    private static double points(String text, String letters) {
        int good = 0, all = 0;
        double bad = 0;
        boolean latin = letters.charAt(0) < 0x250 || letters.charAt(0) == 'ą';
        for (int n = 0; n < text.length(); n++) {
            char c = text.charAt(n);
            if (c < 0x80) continue;
            // Quotes, dashes, notes and the like say nothing
            if ("„“”‚‘’«»–—…•♪\u00A0°®©™€£§×¡¿·".indexOf(c) >= 0 && letters.indexOf(c) < 0) continue;
            all++;
            char small = Character.toLowerCase(c);
            boolean one = letters.indexOf(small) >= 0;
            if (one) good++;
            else bad += Character.isLetter(c) ? 1 : 1.5;
            // A big one right after a small one, or letters from two scripts in one word
            char before = n == 0 ? ' ' : text.charAt(n - 1), next = n + 1 < text.length() ? text.charAt(n + 1) : ' ';
            if (one && c != small && Character.isLowerCase(before)) bad += 0.7;
            if (one && !latin && (ascii(before) || ascii(next))) bad += 1;
        }
        return all == 0 ? 0 : (good - 2 * bad) / all;
    }

    private static boolean ascii(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /** It either works out, with the signs people really use, or it doesn't */
    private static double asian(String text, String language) {
        int good = 0, all = 0;
        double bad = 0;
        for (int n = 0; n < text.length(); n++) {
            char c = text.charAt(n);
            if (c < 0x80) continue;
            all++;
            Character.UnicodeBlock in = Character.UnicodeBlock.of(c);
            if (c == '\uFFFD' || in == Character.UnicodeBlock.PRIVATE_USE_AREA) bad += 3;
            else if (in == Character.UnicodeBlock.HIRAGANA || in == Character.UnicodeBlock.KATAKANA) {
                if (language.equals("ja")) good++;
                else bad += 1;
            } else if (in == Character.UnicodeBlock.HANGUL_SYLLABLES) {
                if (language.equals("ko")) good++;
                else bad += 1;
            } else if (in == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) {
                // The ones of Chinese without its own small words aren't Chinese
                if (language.startsWith("zh")) good++;
                else if (language.equals("ja")) good++;
                else bad += 0.5;
            } else if (in == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION || in == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS && c < '\uFF61'
                       || in == Character.UnicodeBlock.GENERAL_PUNCTUATION) all--;
            // Single bytes of something else turn into these
            else bad += 1.5;
        }
        if (all < 4) return -1;
        double points = (good - 2 * bad) / all;
        if (!language.startsWith("zh") && !language.equals("ja")) return points;
        // Whichever it is, words like "is", "not" and "you" are in every film
        String often = language.equals("zh-Hans") ? "的是不我你在了有这个们说来么" : language.equals("zh-Hant") ? "的是不我你在了有這個們說來麼" : "のにはをたがでてとしれさいうるんっ";
        int some = 0;
        for (int n = 0; n < text.length(); n++) if (often.indexOf(text.charAt(n)) >= 0) some++;
        return points - (some * 100 < all * 8 ? 0.6 : 0);
    }

    static String text(byte[] b, String charset) {
        Charset c;
        try {
            c = Charset.forName(charset);
        } catch (IllegalArgumentException e) {
            c = StandardCharsets.UTF_8;
        }
        String s = c.decode(ByteBuffer.wrap(b)).toString();
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    /** What one could choose if it isn't right. One for each group of languages */
    static List<Kind> choices() {
        List<Kind> all = new ArrayList<>();
        for (Kind k : KINDS) if (!k.charset.startsWith("ISO") && !k.charset.startsWith("KOI") && k.there() != null) all.add(k);
        return all;
    }

    /** "Polish, Czech, Hungarian, …" */
    static String name(Kind k, Locale in) {
        List<String> all = new ArrayList<>();
        for (String l : k.languages) if (all.size() < 5) all.add(Locale.forLanguageTag(l).getDisplayName(in));
        return String.join(", ", all) + (k.languages.length > 5 ? "…" : "");
    }
}
