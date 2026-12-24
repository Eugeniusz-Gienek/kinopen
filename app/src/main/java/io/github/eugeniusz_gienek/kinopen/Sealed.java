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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Something that only opens with the right password: AES-256-GCM, with a key made from the password by PBKDF2 (HMAC-SHA256).
 * The file: "KINOPEN1", the rounds (4 bytes, big-endian), the salt (16), the IV (12), and the rest is what's encrypted. What
 * comes before that can't be changed, either, or it doesn't open.
 */
final class Sealed {
    /** The password is wrong, or the file is damaged: one can't tell which */
    static final class Shut extends Exception {
        Shut(Throwable why) {
            super(why);
        }
    }

    private static final byte[] MARK = "KINOPEN1".getBytes(StandardCharsets.US_ASCII);
    /** As many as make a guess expensive, and still bearable for the one who knows it */
    private static final int ROUNDS = 600_000, MOST_ROUNDS = 10_000_000;
    private static final int SALT = 16, IV = 12, TAG_BITS = 128, HEAD = MARK.length + 4 + SALT + IV;

    private Sealed() { }

    static byte[] seal(byte[] what, char[] password) throws GeneralSecurityException {
        return seal(what, password, ROUNDS);
    }

    static byte[] seal(byte[] what, char[] password, int rounds) throws GeneralSecurityException {
        byte[] salt = new byte[SALT], iv = new byte[IV];
        SecureRandom r = new SecureRandom();
        r.nextBytes(salt);
        r.nextBytes(iv);
        byte[] head = ByteBuffer.allocate(HEAD).put(MARK).putInt(rounds).put(salt).put(iv).array();
        byte[] locked = cipher(Cipher.ENCRYPT_MODE, password, rounds, salt, iv, head).doFinal(what);
        return ByteBuffer.allocate(HEAD + locked.length).put(head).put(locked).array();
    }

    static boolean is(byte[] file) {
        return file.length > HEAD && Arrays.equals(MARK, Arrays.copyOf(file, MARK.length));
    }

    static byte[] open(byte[] file, char[] password) throws GeneralSecurityException, IOException, Shut {
        if (!is(file)) throw new IOException("Something else");
        ByteBuffer b = ByteBuffer.wrap(file);
        byte[] salt = new byte[SALT], iv = new byte[IV];
        b.position(MARK.length);
        int rounds = b.getInt();
        if (rounds < 1 || rounds > MOST_ROUNDS) throw new IOException("Damaged");
        b.get(salt).get(iv);
        try {
            return cipher(Cipher.DECRYPT_MODE, password, rounds, salt, iv, Arrays.copyOf(file, HEAD)).doFinal(file, HEAD, file.length - HEAD);
        } catch (AEADBadTagException e) {
            throw new Shut(e);
        }
    }

    private static Cipher cipher(int mode, char[] password, int rounds, byte[] salt, byte[] iv, byte[] head) throws GeneralSecurityException {
        PBEKeySpec how = new PBEKeySpec(password, salt, rounds, 256);
        byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(how).getEncoded();
        how.clearPassword();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(head);
        return c;
    }
}
