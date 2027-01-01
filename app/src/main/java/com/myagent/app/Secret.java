package com.myagent.app;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keeps the API key encrypted with a key that never leaves the phone's Keystore. */
final class Secret {
    private static final String ALIAS = "api-key", STORED = "key_enc";

    private static SecretKey master() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            maker.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            maker.generateKey();
        }
        return (SecretKey) store.getKey(ALIAS, null);
    }

    static void save(SharedPreferences prefs, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, master());
            byte[] sealed = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            prefs.edit().putString(STORED, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(sealed, Base64.NO_WRAP)).remove("key").apply();
        } catch (Exception e) {
            // Never fall back to storing it in plain text.
            prefs.edit().remove(STORED).apply();
        }
    }

    static String load(SharedPreferences prefs) {
        // A key saved by an older version is encrypted the first time it is read.
        String old = prefs.getString("key", null);
        if (old != null) {
            save(prefs, old);
            return old;
        }
        try {
            String[] parts = prefs.getString(STORED, "").split(":");
            if (parts.length != 2) return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, master(),
                    new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
