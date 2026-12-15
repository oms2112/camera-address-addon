package org.delivery.license;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Set;

/** Device-bound, signed authorization for an already registered Supabase trial or subscription. */
public record TrialGrant(String state,long expiry,long issued,long offlineUntil,Profile profile) {
    public record Profile(String name,String number) {}
    public static final long RECHECK_MS = 60 * 60_000L;
    public static final long RETRY_MS = 5 * 60_000L;
    private static final long MAX_OFFLINE_MS = 12 * RECHECK_MS;
    private static final Set<String> STATES = Set.of("active","expired","paused","transferred","unregistered");

    public static TrialGrant verify(String token,String device,String publicKey) {
        if (token.length() > 1_600 || device.isEmpty()) return null;
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length()-1) return null;
        try {
            var decoder = Base64.getUrlDecoder();
            byte[] payload = decoder.decode(token.substring(0,dot));
            var signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey))));
            signature.update(payload);
            if (!signature.verify(decoder.decode(token.substring(dot+1)))) return null;
            String[] fields = new String(payload,StandardCharsets.UTF_8).split("\n",-1);
            boolean legacy = fields.length == 6 && fields[0].equals("1");
            boolean withProfile = fields.length == 8 && fields[0].equals("2");
            if ((!legacy && !withProfile) || !fields[1].equals(device) || !STATES.contains(fields[2])) return null;
            long expiry = Long.parseLong(fields[3]), issued = Long.parseLong(fields[4]), offline = Long.parseLong(fields[5]);
            if (expiry < 0 || issued <= 0 || offline < issued || offline-issued > MAX_OFFLINE_MS) return null;
            if (fields[2].equals("active") && (offline > expiry || expiry <= issued)) return null;
            Profile profile = null;
            if (withProfile) {
                String number = fields[6];
                String name = new String(decoder.decode(fields[7]),StandardCharsets.UTF_8);
                if (!number.matches("LP-[0-9]{5,19}") || name.isBlank() || name.codePointCount(0,name.length()) > 60
                        || name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                                || c == 0x2028 || c == 0x2029)) return null;
                profile = new Profile(name,number);
            }
            return new TrialGrant(fields[2],expiry,issued,offline,profile);
        } catch (GeneralSecurityException | IllegalArgumentException invalid) {
            return null;
        }
    }

    public long serverTime(long elapsedSinceReceipt) { return issued + Math.max(0,elapsedSinceReceipt); }
    public boolean active(long elapsedSinceReceipt) {
        if (!"active".equals(state) || elapsedSinceReceipt < 0) return false;
        long now = serverTime(elapsedSinceReceipt);
        return now < expiry && now < offlineUntil;
    }
}
