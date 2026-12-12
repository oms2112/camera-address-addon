package org.delivery.overlaytest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

final class RuleSignatureFixtures {
    private static final String REPOSITORY = "oms2112/camera-address-addon";

    public static void main(String[] args) throws Exception {
        Path path = Path.of(args[0]);
        String channel = args.length > 2 ? args[2] : "parser-staging";
        String otherChannel = channel.equals("parser-live") ? "parser-staging" : "parser-live";
        byte[] manifest = Files.readAllBytes(path.resolve(PickupRuleManifest.MANIFEST));
        byte[] signature = Files.readAllBytes(path.resolve(PickupRuleSignature.FILE));
        PickupRuleSignature.verify(REPOSITORY, channel, manifest, signature);
        rejects(() -> PickupRuleSignature.verify(REPOSITORY, channel, manifest, new byte[0]));
        byte[] wrongSignature = signature.clone();
        wrongSignature[wrongSignature.length - 5] = (byte) (wrongSignature[wrongSignature.length - 5] == 'A' ? 'B' : 'A');
        rejects(() -> PickupRuleSignature.verify(REPOSITORY, channel, manifest, wrongSignature));
        byte[] changedManifest = manifest.clone();
        changedManifest[0] ^= 1;
        rejects(() -> PickupRuleSignature.verify(REPOSITORY, channel, changedManifest, signature));
        rejects(() -> PickupRuleSignature.verify(REPOSITORY, otherChannel, manifest, signature));
        rejects(() -> PickupRuleSignature.verify("example/example", channel, manifest, signature));
        String metadata = new String(manifest, StandardCharsets.UTF_8);
        String appVersion = args.length > 1 ? args[1] : "1.2.110";
        var info = new PickupRuleManifest(metadata, appVersion);
        rejects(() -> new PickupRuleManifest(metadata, "1.2.109"));
        if (PickupRuleManifest.acceptsRemoteVersion(3, 4, 4)
                || PickupRuleManifest.acceptsRemoteVersion(4, 4, 4)
                || PickupRuleManifest.acceptsRemoteVersion(3, 1, 4)
                || !PickupRuleManifest.acceptsRemoteVersion(4, 1, 4)
                || !PickupRuleManifest.acceptsRemoteVersion(5, 1, 4)) {
            throw new AssertionError("Remote version policy failed after an explicit rollback");
        }
        for (String name : new String[]{PickupRuleManifest.PARSER, PickupRuleManifest.ADDRESS}) {
            byte[] bytes = Files.readAllBytes(path.resolve(name));
            info.verify(name, bytes);
            bytes[0] ^= 1;
            rejects(() -> info.verify(name, bytes));
        }
        ParserFixtures.main(new String[]{args[0], appVersion});
        System.out.println("Signature, missing signature, tampering, channel isolation and version checks passed");
    }

    private static void rejects(Check check) throws Exception {
        try {
            check.run();
        } catch (Exception invalid) {
            return;
        }
        throw new AssertionError("Invalid rule bundle accepted");
    }

    private interface Check {
        void run() throws Exception;
    }
}
