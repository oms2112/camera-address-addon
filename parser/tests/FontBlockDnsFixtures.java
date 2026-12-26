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
