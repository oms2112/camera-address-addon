package org.delivery.overlaytest;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

final class PickupRuleSignature {
    static final String FILE = "manifest.sig";
    static final int MAX_BYTES = 128;
    private static final String STAGING_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEu6ozH4au7T6DDn8d29e6AfQPEjkRZSob0C3gWPNfr1LBIvj52s1ebYoMpwFMw7hjG5cGZA8g2HS78x9BVVWHJQ==";
    private static final String LIVE_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQVoVHR7KNodCfpJF2qJo7LE811M0jhTQEBls252iWHvtYb7T3Q/i4FHtHBxWZDFuxuIGVB/XICFwNTUL1rKDTQ==";

    static void verify(String repository, String channel, byte[] manifest, byte[] detached) throws Exception {
        if (!"oms2112/camera-address-addon".equals(repository))
            throw new SignatureException("No trusted signing key for this channel");
        String pin = switch (channel) {
            case "parser-staging" -> STAGING_KEY;
            case "parser-live" -> LIVE_KEY;
            default -> throw new SignatureException("No trusted signing key for this channel");
        };
        if (detached.length == 0 || detached.length > MAX_BYTES) throw new SignatureException("Invalid signature size");
        byte[] signature = Base64.getDecoder().decode(detached);
        var key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pin)));
        var verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(key);
        verifier.update(("camera-address-addon:parser-manifest:v1\n" + repository + "\n" + channel + "\n")
                .getBytes(StandardCharsets.US_ASCII));
        verifier.update(manifest);
        if (!verifier.verify(signature)) throw new SignatureException("Invalid rule manifest signature");
    }

    private PickupRuleSignature() {}
}
