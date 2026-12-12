package org.delivery.overlaytest;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class PickupBatchJournal {
    private static final String KEY = "pickup_batch_run_v1";
    private final AtomicFile file;
    private final int maximumBytes;

    PickupBatchJournal(Context context) { this(context, "pickup-current-run", 16_000); }

    PickupBatchJournal(Context context, String fileName, int maximumBytes) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), fileName));
        this.maximumBytes = maximumBytes;
    }

    boolean exists() {
        File base = file.getBaseFile();
        return base.exists() || new File(base.getPath() + ".bak").exists()
                || new File(base.getPath() + ".new").exists();
    }
    void clear() { file.delete(); }

    void write(String record) throws Exception {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] payload = cipher.doFinal(record.getBytes(StandardCharsets.UTF_8));
        if (payload.length + cipher.getIV().length > maximumBytes) throw new java.io.IOException("pickup store length");
        var out = file.startWrite();
        try {
            out.write(cipher.getIV());
            out.write(payload);
            file.finishWrite(out);
        } catch (Exception failure) {
            file.failWrite(out);
            throw failure;
        }
    }

    String read() throws Exception {
        if (file.getBaseFile().length() > maximumBytes) throw new java.io.IOException("pickup store length");
        byte[] data = file.readFully();
        if (data.length < 28 || data.length > maximumBytes) throw new java.io.IOException("batch journal length");
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, data, 0, 12));
        return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
    }

    private static synchronized SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.getKey(KEY, null) instanceof SecretKey saved) return saved;
        var generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }
}
