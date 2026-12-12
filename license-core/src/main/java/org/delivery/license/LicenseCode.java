package org.delivery.license;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

public final class LicenseCode {
    private static final String ISSUER = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEMugXYbtd+d9p/8QAVMKvmEYdS7jyZ0lcpiXqgmTXYbS7dqMBb3U40MEF0udMGR+kw3W0JBc7Dc4rcsw4oAx7Zg==";
    private static final int DEVICE_BYTES = 12;
    private static final int PAYLOAD_BYTES = 1 + DEVICE_BYTES + Long.BYTES;
    public static final long DAY_MS = 86_400_000L;

    public static String deviceNumber(String androidId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("delivery-addon:v1:" + androidId).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, DEVICE_BYTES));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException(failure);
        }
    }

    public static String issue(String device, long expiry, String privateKey) throws GeneralSecurityException {
        byte[] id = Base64.getUrlDecoder().decode(device);
        if (id.length != DEVICE_BYTES || expiry <= 0) throw new IllegalArgumentException("Invalid license fields");
        byte[] payload = ByteBuffer.allocate(PAYLOAD_BYTES).put((byte) 1).put(id).putLong(expiry).array();
        var signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(KeyFactory.getInstance("EC").generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey))));
        signer.update(payload);
        byte[] signature = signer.sign();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteBuffer.allocate(payload.length + signature.length).put(payload).put(signature).array());
    }

    public static long verify(String device, String code) {
        if (code.length() > 180) return 0;
        try {
            byte[] encoded = Base64.getUrlDecoder().decode(code);
            if (encoded.length <= PAYLOAD_BYTES || encoded[0] != 1) return 0;
            byte[] id = Base64.getUrlDecoder().decode(device);
            if (!MessageDigest.isEqual(id, Arrays.copyOfRange(encoded, 1, 1 + DEVICE_BYTES))) return 0;
            var verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(ISSUER))));
            verifier.update(encoded, 0, PAYLOAD_BYTES);
            if (!verifier.verify(encoded, PAYLOAD_BYTES, encoded.length - PAYLOAD_BYTES)) return 0;
            return Math.max(0, ByteBuffer.wrap(encoded, 1 + DEVICE_BYTES, Long.BYTES).getLong());
        } catch (GeneralSecurityException | IllegalArgumentException failure) {
            return 0;
        }
    }

    private LicenseCode() {}
}
