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

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Locks things with a key that stays in the phone's own safe: a copy of the file is worth nothing anywhere else */
final class Safe {
    private static final String STORE = "AndroidKeyStore", NAME = "servers", HOW = "AES/GCM/NoPadding";
    private static final int IV = 12, TAG_BITS = 128;

    private Safe() { }

    private static SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore s = KeyStore.getInstance(STORE);
        s.load(null);
        if (s.containsAlias(NAME)) return (SecretKey) s.getKey(NAME, null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        g.init(new KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                       .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                       .setKeySize(256).build());
        return g.generateKey();
    }

    static byte[] lock(byte[] open) throws GeneralSecurityException, IOException {
        Cipher c = Cipher.getInstance(HOW);
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV(), locked = c.doFinal(open), all = Arrays.copyOf(iv, iv.length + locked.length);
        System.arraycopy(locked, 0, all, iv.length, locked.length);
        return all;
    }

    static byte[] unlock(byte[] all) throws GeneralSecurityException, IOException {
        if (all.length < IV) throw new IOException("Too short");
        Cipher c = Cipher.getInstance(HOW);
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, all, 0, IV));
        return c.doFinal(all, IV, all.length - IV);
    }
}
