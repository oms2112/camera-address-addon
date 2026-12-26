package org.delivery.overlaytest;

import java.io.ByteArrayOutputStream;

/** Packet checks for the Smile Master font block VPN. */
public final class FontBlockDnsFixtures {
    private static int checks;

    public static void main(String[] args) {
        byte[] font = packet(query(0x1234, "fonts.googleapis.com", 1), 17, 53);
        var parsed = FontBlockDns.parse(font, font.length);
        check(parsed != null && parsed.name().equals("fonts.googleapis.com") && parsed.sourcePort() == 40000,
                "a UDP query to port 53 is read with its name and port");
        check(FontBlockDns.blocked(parsed.name()) && FontBlockDns.blocked("FONTS.GSTATIC.COM.")
                && FontBlockDns.blocked("a.fonts.gstatic.com"), "both Google Fonts hosts and subdomains are blocked");
        check(!FontBlockDns.blocked("myfonts.gstatic.com") && !FontBlockDns.blocked("fonts.googleapis.com.example")
                && !FontBlockDns.blocked("www.google.com") && !FontBlockDns.blocked("gstatic.com"),
                "look-alike and other Google names pass through");
        byte[] refused = FontBlockDns.nxdomain(parsed.dns());
        check(refused[0] == 0x12 && refused[1] == 0x34 && (refused[2] & 0x80) != 0 && (refused[3] & 0x0F) == 3
                && refused[5] == 1 && refused[7] == 0 && refused.length == parsed.dns().length,
                "NXDOMAIN keeps the ID and question and has no answer");
        byte[] reply = FontBlockDns.reply(parsed, refused, refused.length);
        check(FontBlockDns.checksum(reply, 0, 20) == 0, "the reply's IPv4 header checksum is valid");
        check(reply[12] == 10 && reply[15] == 2 && reply[16] == 10 && reply[19] == 1
                && ((reply[20] & 0xFF) << 8 | reply[21] & 0xFF) == 53
                && ((reply[22] & 0xFF) << 8 | reply[23] & 0xFF) == 40000
                && ((reply[2] & 0xFF) << 8 | reply[3] & 0xFF) == reply.length,
                "addresses and ports are swapped and lengths match");
        check(FontBlockDns.answers(parsed.dns(), refused, refused.length)
                && !FontBlockDns.answers(parsed.dns(), parsed.dns(), parsed.dns().length),
                "only a response with the same ID answers the query");
        byte[] tcp = packet(query(1, "fonts.gstatic.com", 1), 6, 53);
        byte[] other = packet(query(1, "fonts.gstatic.com", 1), 17, 443);
        byte[] answer = query(1, "example.com", 1);
        answer[2] |= (byte) 0x80;
        byte[] response = packet(answer, 17, 53);
        check(FontBlockDns.parse(tcp, tcp.length) == null && FontBlockDns.parse(other, other.length) == null
                && FontBlockDns.parse(response, response.length) == null, "TCP, other ports and responses are ignored");
        byte[] broken = packet(query(1, "fonts.gstatic.com", 1), 17, 53);
        broken[28 + 12] = 70; // label longer than allowed
        check(FontBlockDns.parse(broken, broken.length) == null && FontBlockDns.parse(font, 20) == null,
                "malformed and truncated packets are ignored");
        byte[] ask = query(0x0101, "Example.COM", 1);
        byte[] reply1 = answer(ask, 120);
        var cache = new FontBlockDns.Cache();
        check(FontBlockDns.minimumTtl(reply1, reply1.length) == 120, "the answer TTL is read through a compressed name");
        cache.put(ask, reply1, reply1.length, 1_000);
        byte[] again = query(0x0202, "example.com", 1);
        byte[] hit = cache.get(again, 60_000);
        check(hit != null && hit[0] == 0x02 && hit[1] == 0x02 && hit.length == reply1.length,
                "a repeated name is answered from memory with the new ID, case ignored");
        check(cache.get(query(0x0303, "example.com", 28), 60_000) == null, "another record type is not answered from memory");
        check(cache.get(again, 121_001) == null, "an answer is forgotten when its TTL runs out");
        byte[] longLived = answer(ask, 86_400);
        cache.put(ask, longLived, longLived.length, 0);
        check(cache.get(again, 299_000) != null && cache.get(again, 301_000) == null, "a long TTL is kept at most five minutes");
        byte[] failed = answer(ask, 60);
        failed[3] = (byte) 0x82; // SERVFAIL
        var fresh = new FontBlockDns.Cache();
        fresh.put(ask, failed, failed.length, 0);
        check(fresh.get(again, 1) == null, "a server failure is not remembered");
        byte[] sunkA = FontBlockDns.sinkhole(parsed.dns());
        check(sunkA[0] == 0x12 && (sunkA[3] & 0x0F) == 0 && sunkA[7] == 1 && sunkA.length == parsed.dns().length + 16
                && FontBlockDns.minimumTtl(sunkA, sunkA.length) == 60
                && sunkA[sunkA.length - 1] == 0 && sunkA[sunkA.length - 4] == 0,
                "a blocked A lookup gets one 0.0.0.0 answer, not NXDOMAIN");
        byte[] six = query(0x0404, "fonts.gstatic.com", 28);
        byte[] sunk6 = FontBlockDns.sinkhole(six);
        check(sunk6[7] == 1 && sunk6.length == six.length + 28, "a blocked AAAA lookup gets one :: answer");
        byte[] https = query(0x0505, "fonts.gstatic.com", 65);
        byte[] sunkHttps = FontBlockDns.sinkhole(https);
        check(sunkHttps[7] == 0 && (sunkHttps[3] & 0x0F) == 0 && sunkHttps.length == https.length,
                "other record types get an empty answer");
        System.out.println(checks + " font block DNS checks passed");
    }

    private static byte[] query(int id, String name, int type) {
        var out = new ByteArrayOutputStream();
        out.write(id >> 8); out.write(id); out.write(0x01); out.write(0);
        out.write(0); out.write(1); for (int i = 0; i < 6; i++) out.write(0);
        for (String label : name.split("\\.")) { out.write(label.length()); out.writeBytes(label.getBytes()); }
        out.write(0); out.write(0); out.write(type); out.write(0); out.write(1);
        return out.toByteArray();
    }

    /** A response to the query with one A record whose name is a pointer to the question. */
    private static byte[] answer(byte[] query, int ttl) {
        var out = new ByteArrayOutputStream();
        out.writeBytes(query);
        byte[] r = out.toByteArray();
        r[2] = (byte) 0x81; r[3] = (byte) 0x80; r[7] = 1;
        out = new ByteArrayOutputStream();
        out.writeBytes(r);
        out.write(0xC0); out.write(12); out.write(0); out.write(1); out.write(0); out.write(1);
        out.write(ttl >>> 24); out.write(ttl >>> 16); out.write(ttl >>> 8); out.write(ttl);
        out.write(0); out.write(4); out.write(93); out.write(184); out.write(216); out.write(34);
        return out.toByteArray();
    }

    private static byte[] packet(byte[] dns, int protocol, int port) {
        int total = 28 + dns.length;
        byte[] p = new byte[total];
        p[0] = 0x45; p[2] = (byte) (total >> 8); p[3] = (byte) total; p[8] = 64; p[9] = (byte) protocol;
        p[12] = 10; p[13] = 111; p[14] = (byte) 222; p[15] = 1;
        p[16] = 10; p[17] = 111; p[18] = (byte) 222; p[19] = 2;
        p[20] = (byte) (40000 >> 8); p[21] = (byte) 40000; p[22] = (byte) (port >> 8); p[23] = (byte) port;
        p[24] = (byte) ((8 + dns.length) >> 8); p[25] = (byte) (8 + dns.length);
        System.arraycopy(dns, 0, p, 28, dns.length);
        return p;
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
