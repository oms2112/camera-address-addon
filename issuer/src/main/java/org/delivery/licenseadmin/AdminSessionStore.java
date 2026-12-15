package org.delivery.licenseadmin;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Base64;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores only the refresh token, encrypted for this app and this project origin. */
final class AdminSessionStore implements AdminClient.Sessions {
    private static final String KEY = "delivery_admin_session_v1";
    private static final String TOKEN = "refresh";
    private final SharedPreferences preferences;

    AdminSessionStore(Context context) {
        preferences = context.getSharedPreferences(KEY,Context.MODE_PRIVATE);
    }

    boolean hasSession() {
        return preferences.contains(TOKEN);
    }

    @Override public String load(String origin) throws IOException {
        String value = preferences.getString(TOKEN,null);
        if (value == null) return "";
        try {
            byte[] record = Base64.getDecoder().decode(value);
            var key = (SecretKey)keys().getKey(KEY,null);
            if (key == null || record.length <= 28) {
                clear();
                return "";
            }
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,record,0,12));
            cipher.updateAAD(origin.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(record,12,record.length-12),StandardCharsets.UTF_8);
        } catch (AEADBadTagException | IllegalArgumentException invalid) {
            clear();
            return "";
        } catch (GeneralSecurityException | IOException unavailable) {
            throw new AdminClient.StorageFailure("기기의 로그인 정보를 열지 못했어요. 다시 시도해 주세요.",unavailable);
        }
    }

    @Override public void save(String origin,String refreshToken) throws IOException {
        try {
            KeyStore keys = keys();
            var key = (SecretKey)keys.getKey(KEY,null);
            if (key == null) {
                var generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
                key = generator.generateKey();
            }
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key);
            cipher.updateAAD(origin.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            if (iv.length != 12) throw new GeneralSecurityException("Unexpected IV length");
            byte[] payload = cipher.doFinal(refreshToken.getBytes(StandardCharsets.UTF_8));
            byte[] record = new byte[iv.length + payload.length];
            System.arraycopy(iv,0,record,0,iv.length);
            System.arraycopy(payload,0,record,iv.length,payload.length);
            if (!preferences.edit().putString(TOKEN,Base64.getEncoder().encodeToString(record)).commit())
                throw new IOException("Could not persist administrator session");
        } catch (GeneralSecurityException | IOException unavailable) {
            throw new AdminClient.StorageFailure("기기에 로그인 정보를 저장하지 못했어요. 다시 시도해 주세요.",unavailable);
        }
    }

    @Override public void clear() throws IOException {
        if (!preferences.edit().remove(TOKEN).commit()) {
            throw new AdminClient.StorageFailure("기기에서 로그인 정보를 지우지 못했어요. 로그아웃을 다시 눌러 주세요.",null);
        }
    }

    private static KeyStore keys() throws GeneralSecurityException,IOException {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        return keys;
    }
}
