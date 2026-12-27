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

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class EncodingTest {
    private static final List<String> NOBODY = Collections.emptyList();

    private static void told(String text, String charset, String... hints) {
        byte[] b = ("1\r\n00:00:01,000 --> 00:00:02,000\r\n" + text + "\r\n\r\n").getBytes(Charset.forName(charset));
        assertEquals(text, charset, Encoding.guess(b, Arrays.asList(hints)));
        assertEquals(text, Encoding.text(b, charset).split("\r\n")[2]);
    }

    @Test
    public void tellsTheLanguageOfOldFiles() {
        told("Dzień dobry! Cześć, już idę. Źle się czuję, żółta łódź.", "windows-1250");
        told("Příliš žluťoučký kůň úpěl ďábelské ódy. Děkuji!", "windows-1250");
        told("Köszönöm szépen, jó estét! Hová mész, öreg? Előbb-utóbb megtűröm.", "windows-1250");
        told("Bună ziua! Ce faci? Mulţumesc, sînt bine. Și tu?".replace("Ș", "Ş"), "windows-1250");
        told("Šta radiš? Čekaj me ovdje, moći ćeš doći kući. Đavo!", "windows-1250");
        told("¿Qué pasa? ¡Mañana será otro día, señor!", "windows-1252");
        told("Où est-ce que tu étais ? Ça va, très bien. Même là-bas, garçon !", "windows-1252");
        told("Schöne Grüße aus Köln. Wir müssen später gehen, weißt du?", "windows-1252");
        told("Você não está bem? A situação é difícil, irmão.", "windows-1252");
        told("Perché no? È così, andrà più tardi. Sì!", "windows-1252");
        told("Hvad gør du? Jeg er på vej, så vær stille. Ærlig talt!", "windows-1252");
        told("Привіт! Як справи? Їжак з'їв яблуко, а ґава полетіла.", "windows-1251");
        told("Здравей, как си? Щъркелът отлетя на юг.", "windows-1251");
        told("Здраво, шта радиш? Љубав и њежност, џеп и ђак.", "windows-1251");
        told("Καλημέρα, τι κάνεις; Πού πηγαίνεις απόψε;", "windows-1253");
        told("Günaydın, nasılsın? Şimdi gidiyoruz, değil mi? İyi akşamlar!", "windows-1254");
        told("Labas rytas! Kaip sekasi? Ačiū, viskas gerai. Žąsys skrenda į pietus, ūkininkė.", "windows-1257");
        told("مرحبا، كيف حالك؟ أنا بخير، شكرا جزيلا.", "windows-1256");
        told("おはようございます。元気ですか？今日はとても寒いですね。", "Shift_JIS");
        told("안녕하세요. 어디 가세요? 저는 집에 갑니다.", "windows-949");
        told("你好，我是来说这个的。你们在哪里？我不知道。", "GB18030");
        told("你好，我是來說這個的。你們在哪裡？我不知道。", "Big5");
        // Letters on other places
        told("Dzień dobry! Cześć, już idę. Źle się czuję, żółta łódź.", "ISO-8859-2");
        told("Привіт! Як справи? Їжак з'їв яблуко, а ґава полетіла.", "KOI8-U");
    }

    @Test
    public void hintsOnlyMatterIfItIsNotClear() {
        // The same bytes in most of them: nothing to choose, and nothing to go wrong
        byte[] b = "Schöne Grüße".getBytes(Charset.forName("windows-1252"));
        assertEquals("Schöne Grüße", Encoding.text(b, Encoding.guess(b, Collections.singletonList("pl"))));
        told("Cześć, już idę. Źle się czuję.", "windows-1250", "uk", "en");
        told("Як справи? Їжак з'їв яблуко.", "windows-1251", "pl", "en");
    }

    @Test
    public void knowsUnicode() {
        assertEquals("UTF-8", Encoding.guess("Zażółć gęślą jaźń".getBytes(StandardCharsets.UTF_8), NOBODY));
        assertEquals("UTF-8", Encoding.guess("Only plain letters".getBytes(StandardCharsets.US_ASCII), NOBODY));
        assertEquals("UTF-8", Encoding.guess("\uFEFFЇжак".getBytes(StandardCharsets.UTF_8), NOBODY));
        assertEquals("UTF-16LE", Encoding.guess("\uFEFFŁódź".getBytes(StandardCharsets.UTF_16LE), NOBODY));
        assertEquals("UTF-16BE", Encoding.guess("Without a mark, but one can tell".getBytes(StandardCharsets.UTF_16BE), NOBODY));
        assertEquals("Łódź", Encoding.text("\uFEFFŁódź".getBytes(StandardCharsets.UTF_16LE), "UTF-16LE"));
        // Cut off in the middle of a letter
        byte[] b = "Zażółć gęślą jaźń".getBytes(StandardCharsets.UTF_8);
        assertEquals("UTF-8", Encoding.guess(Arrays.copyOf(b, b.length - 1), NOBODY));
    }
}
