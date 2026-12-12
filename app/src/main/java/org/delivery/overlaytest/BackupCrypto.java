package org.delivery.overlaytest;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

final class BackupCrypto {
    static final int PORTABLE = 0x43414231; // CAB1
    static final int INTERNAL = 0x43414931; // CAI1
    private static final int SALT_BYTES = 16;
    private static final int NONCE_BYTES = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    static byte[] encrypt(byte[] data, char[] password, SecretKey deviceKey) throws GeneralSecurityException {
        boolean portable = password != null;
        byte[] salt = new byte[portable ? SALT_BYTES : 0];
        RANDOM.nextBytes(salt);
        SecretKey key = portable ? derive(password, salt) : deviceKey;
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] nonce = cipher.getIV();
        byte[] header = ByteBuffer.allocate(4 + salt.length + NONCE_BYTES)
                .putInt(portable ? PORTABLE : INTERNAL).put(salt).put(nonce).array();
        cipher.updateAAD(header);
        byte[] encrypted = cipher.doFinal(data);
        return ByteBuffer.allocate(header.length + encrypted.length).put(header).put(encrypted).array();
    }

    static byte[] decrypt(byte[] data, char[] password, SecretKey deviceKey) throws GeneralSecurityException {
        int saltSize = password == null ? 0 : SALT_BYTES;
        int headerSize = 4 + saltSize + NONCE_BYTES;
        if (data.length < headerSize + 16) throw new GeneralSecurityException("Incomplete backup");
        ByteBuffer buffer = ByteBuffer.wrap(data);
        if (buffer.getInt() != (password == null ? INTERNAL : PORTABLE)) {
            throw new GeneralSecurityException("Unsupported backup format");
        }
        byte[] salt = new byte[saltSize];
        byte[] nonce = new byte[NONCE_BYTES];
        buffer.get(salt).get(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, password == null ? deviceKey : derive(password, salt),
                new GCMParameterSpec(128, nonce));
        cipher.updateAAD(data, 0, headerSize);
        return cipher.doFinal(data, headerSize, data.length - headerSize);
    }

    private static SecretKey derive(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, 600_000, 256);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            try { return new SecretKeySpec(key, "AES"); }
            finally { Arrays.fill(key, (byte) 0); }
        } finally {
            spec.clearPassword();
        }
    }

    private BackupCrypto() {}
}
