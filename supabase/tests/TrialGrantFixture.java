import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import org.delivery.license.TrialGrant;

public final class TrialGrantFixture {
    public static void main(String[] args) throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var key = generator.generateKeyPair();
        String publicKey = Base64.getEncoder().encodeToString(key.getPublic().getEncoded());
        String device = "A".repeat(16);
        long issued = 1_800_000_000_000L;
        long twelve = 12 * TrialGrant.RECHECK_MS;
        var days = check(key,publicKey,device,"active",issued+5*86_400_000L,issued,issued+twelve);
        require(days.active(TrialGrant.RECHECK_MS));
        require(days.active(twelve-1));
        require(!days.active(twelve) && !days.active(-1));
        long shortExpiry = issued+40_000;
        var shortGrant = check(key,publicKey,device,"active",shortExpiry,issued,shortExpiry);
        require(shortGrant.active(39_999) && !shortGrant.active(40_000));
        require(!check(key,publicKey,device,"paused",issued+86_400_000L,issued,issued).active(0));
        for (String state : new String[]{"active","expired","paused"}) {
            String alias = Base64.getUrlEncoder().withoutPadding().encodeToString("월곶  택배".getBytes(StandardCharsets.UTF_8));
            long expiry = state.equals("expired") ? issued-1 : issued+12*TrialGrant.RECHECK_MS;
            var token = signed(key,String.join("\n","2",device,state,String.valueOf(expiry),
                    String.valueOf(issued),String.valueOf(state.equals("active") ? expiry : issued),"LP-00125",alias));
            var online = TrialGrant.verify(token,device,publicKey);
            require(online != null && online.profile().name().equals("월곶  택배") && online.profile().number().equals("LP-00125"));
            require(online.active(0) == state.equals("active"));
            require(TrialGrant.verify(token,"B".repeat(16),publicKey) == null);
        }
        require(TrialGrant.RETRY_MS == 300_000L && TrialGrant.RECHECK_MS == 3_600_000L);
        System.out.println("Signed Android trial lease checks passed");
    }

    private static TrialGrant check(KeyPair key,String publicKey,String device,String state,long expiry,long issued,long end) throws Exception {
        String token = signed(key,String.join("\n","1",device,state,String.valueOf(expiry),String.valueOf(issued),String.valueOf(end)));
        require(TrialGrant.verify(token,"B".repeat(16),publicKey) == null);
        require(TrialGrant.verify((token.startsWith("A") ? "B" : "A") + token.substring(1),device,publicKey) == null);
        var verified = TrialGrant.verify(token,device,publicKey);
        require(verified != null && verified.profile() == null);
        return verified;
    }

    private static String signed(KeyPair key,String fields) throws Exception {
        byte[] payload = fields.getBytes(StandardCharsets.UTF_8);
        var signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key.getPrivate());
        signer.update(payload);
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString(payload) + "." + encoder.encodeToString(signer.sign());
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("Trial authorization invariant failed");
    }
}
