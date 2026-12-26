package org.delivery.overlaytest;

import java.util.Locale;

/**
 * Packet work for the Smile Master font block: reads IPv4/UDP DNS queries from the VPN interface,
 * answers Google Fonts names with NXDOMAIN and wraps forwarded answers back into packets.
 * Pure byte handling so it runs in host tests.
 */
final class FontBlockDns {
    static final String[] BLOCKED = {"fonts.googleapis.com", "fonts.gstatic.com"};

    /** A DNS query found in one IPv4/UDP packet; addresses and ports are kept to address the reply. */
    record Query(byte[] source, byte[] destination, int sourcePort, int destinationPort, byte[] dns, String name) {}

    /** Returns the query in an IPv4 UDP packet to port 53, or null for anything else. */
    static Query parse(byte[] packet, int length) {
        if (length < 28 || (packet[0] >> 4 & 0xF) != 4) return null;
        int headerLength = (packet[0] & 0xF) * 4;
        if (headerLength < 20 || length < headerLength + 8 || packet[9] != 17) return null;
        int total = u16(packet, 2);
        if (total < headerLength + 8 || total > length) return null;
        // Fragments cannot be answered from one packet.
        if ((u16(packet, 6) & 0x3FFF) != 0) return null;
        int udp = headerLength;
        int destinationPort = u16(packet, udp + 2);
        int udpLength = u16(packet, udp + 4);
        if (destinationPort != 53 || udpLength < 8 + 12 || udp + udpLength > total) return null;
        byte[] dns = new byte[udpLength - 8];
        System.arraycopy(packet, udp + 8, dns, 0, dns.length);
        if ((dns[2] & 0x80) != 0 || u16(dns, 4) != 1) return null; // a response, or not one question
        String name = questionName(dns);
        if (name == null) return null;
        byte[] source = new byte[4], destination = new byte[4];
        System.arraycopy(packet, 12, source, 0, 4);
        System.arraycopy(packet, 16, destination, 0, 4);
        return new Query(source, destination, u16(packet, udp), destinationPort, dns, name);
    }

    static boolean blocked(String name) {
        String host = name.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        for (String blocked : BLOCKED) if (host.equals(blocked) || host.endsWith("." + blocked)) return true;
        return false;
    }

    /** The question's name, or null when it is not a plain uncompressed name. */
    static String questionName(byte[] dns) {
        var name = new StringBuilder();
        int at = 12;
        while (true) {
            if (at >= dns.length) return null;
            int label = dns[at] & 0xFF;
            if (label == 0) break;
            if (label > 63 || at + 1 + label > dns.length || name.length() + label > 253) return null;
            if (name.length() > 0) name.append('.');
            for (int i = 1; i <= label; i++) {
                int c = dns[at + i] & 0xFF;
                if (c < 0x21 || c > 0x7E) return null;
                name.append((char) c);
            }
            at += 1 + label;
        }
        if (at + 5 > dns.length) return null; // QTYPE and QCLASS
        return name.toString();
    }

    /** NXDOMAIN for the query: the same ID and question, no answers. */
    static byte[] nxdomain(byte[] query) {
        int questionEnd = 12;
        while ((query[questionEnd] & 0xFF) != 0) questionEnd += 1 + (query[questionEnd] & 0xFF);
        questionEnd += 5;
        byte[] reply = new byte[questionEnd];
        System.arraycopy(query, 0, reply, 0, questionEnd);
        reply[2] = (byte) (0x80 | query[2] & 0x01 | 0x04); // response, keep RD, authoritative
        reply[3] = (byte) (0x80 | 0x03);                   // recursion available, NXDOMAIN
        reply[6] = reply[7] = reply[8] = reply[9] = reply[10] = reply[11] = 0;
        return reply;
    }

    /**
     * The block answer: 0.0.0.0 for A, :: for AAAA, an empty answer for other types. Unlike NXDOMAIN it
     * stops the phone from retrying the name with its search domains, and the connection fails at once.
     */
    static byte[] sinkhole(byte[] query) {
        int questionEnd = 12;
        while ((query[questionEnd] & 0xFF) != 0) questionEnd += 1 + (query[questionEnd] & 0xFF);
        int type = u16(query, questionEnd + 1);
        questionEnd += 5;
        int size = type == 1 ? 4 : type == 28 ? 16 : 0;
        byte[] reply = new byte[questionEnd + (size > 0 ? 12 + size : 0)];
        System.arraycopy(query, 0, reply, 0, questionEnd);
        reply[2] = (byte) (0x80 | query[2] & 0x01 | 0x04);
        reply[3] = (byte) 0x80; // NOERROR
        reply[6] = 0; reply[7] = (byte) (size > 0 ? 1 : 0);
        reply[8] = reply[9] = reply[10] = reply[11] = 0;
        if (size > 0) {
            int at = questionEnd;
            reply[at] = (byte) 0xC0; reply[at + 1] = 12; // name: pointer to the question
            put16(reply, at + 2, type);
            put16(reply, at + 4, 1);
            put16(reply, at + 6, 0); put16(reply, at + 8, 60); // TTL 60 s
            put16(reply, at + 10, size);                       // address stays all zeros
        }
        return reply;
    }

    /** Wraps a DNS answer in an IPv4/UDP packet back to the asking app. */
    static byte[] reply(Query query, byte[] dns, int dnsLength) {
        int total = 20 + 8 + dnsLength;
        byte[] packet = new byte[total];
        packet[0] = 0x45;
        put16(packet, 2, total);
        packet[6] = 0x40; // don't fragment
        packet[8] = 64;
        packet[9] = 17;
        System.arraycopy(query.destination(), 0, packet, 12, 4);
        System.arraycopy(query.source(), 0, packet, 16, 4);
        put16(packet, 10, checksum(packet, 0, 20));
        put16(packet, 20, query.destinationPort());
        put16(packet, 22, query.sourcePort());
        put16(packet, 24, 8 + dnsLength);
        // UDP checksum 0 is allowed on IPv4.
        System.arraycopy(dns, 0, packet, 28, dnsLength);
        return packet;
    }

    /** True when an upstream answer belongs to this query (same ID). */
    static boolean answers(byte[] query, byte[] answer, int length) {
        return length >= 12 && answer[0] == query[0] && answer[1] == query[1] && (answer[2] & 0x80) != 0;
    }

    /**
     * Answers kept for their DNS lifetime so a repeated name is answered at once, as the phone's own
     * resolver would. Keyed by the question (name, type, class) without case; at most 512 names.
     */
    static final class Cache {
        private static final long MAX_SECONDS = 300, NEGATIVE_SECONDS = 30;
        private record Kept(byte[] answer, long until) {}
        private final java.util.LinkedHashMap<String, Kept> entries = new java.util.LinkedHashMap<>(64, 0.75f, true) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Kept> eldest) { return size() > 512; }
        };

        synchronized byte[] get(byte[] query, long nowMillis) {
            String key = key(query);
            Kept entry = key == null ? null : entries.get(key);
            if (entry == null) return null;
            if (entry.until() <= nowMillis) { entries.remove(key); return null; }
            byte[] answer = entry.answer().clone();
            answer[0] = query[0];
            answer[1] = query[1];
            return answer;
        }

        synchronized void put(byte[] query, byte[] answer, int length, long nowMillis) {
            String key = key(query);
            if (key == null || length < 12) return;
            int rcode = answer[3] & 0x0F;
            long seconds;
            if (rcode == 3) seconds = NEGATIVE_SECONDS;
            else if (rcode != 0 || (answer[2] & 0x02) != 0) return; // errors and truncated answers are not kept
            else {
                long ttl = minimumTtl(answer, length);
                if (ttl <= 0) return;
                seconds = Math.min(ttl, MAX_SECONDS);
            }
            entries.put(key, new Kept(java.util.Arrays.copyOf(answer, length), nowMillis + seconds * 1_000));
        }

        private static String key(byte[] query) {
            int at = 12;
            while (at < query.length && (query[at] & 0xFF) != 0) at += 1 + (query[at] & 0xFF);
            if (at + 5 > query.length) return null;
            return new String(query, 12, at + 5 - 12, java.nio.charset.StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        }
    }

    /** Smallest TTL among the answer records, 0 when there are none or the message cannot be read. */
    static long minimumTtl(byte[] dns, int length) {
        int questions = u16(dns, 4), records = u16(dns, 6);
        if (records == 0) return 0;
        int at = 12;
        for (int q = 0; q < questions; q++) {
            at = skipName(dns, at, length);
            if (at < 0 || at + 4 > length) return 0;
            at += 4;
        }
        long minimum = Long.MAX_VALUE;
        for (int r = 0; r < records; r++) {
            at = skipName(dns, at, length);
            if (at < 0 || at + 10 > length) return 0;
            long ttl = ((long) u16(dns, at + 4) << 16) | u16(dns, at + 6);
            int data = u16(dns, at + 8);
            at += 10 + data;
            if (at > length) return 0;
            minimum = Math.min(minimum, ttl);
        }
        return minimum;
    }

    private static int skipName(byte[] dns, int at, int length) {
        while (at < length) {
            int label = dns[at] & 0xFF;
            if (label == 0) return at + 1;
            if ((label & 0xC0) == 0xC0) return at + 2 <= length ? at + 2 : -1;
            if (label > 63) return -1;
            at += 1 + label;
        }
        return -1;
    }

    static int checksum(byte[] data, int offset, int length) {
        long sum = 0;
        for (int i = offset; i < offset + length - 1; i += 2) sum += u16(data, i);
        if ((length & 1) != 0) sum += (data[offset + length - 1] & 0xFF) << 8;
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        return (int) (~sum & 0xFFFF);
    }

    private static int u16(byte[] data, int at) { return (data[at] & 0xFF) << 8 | data[at + 1] & 0xFF; }

    private static void put16(byte[] data, int at, int value) {
        data[at] = (byte) (value >> 8);
        data[at + 1] = (byte) value;
    }

    private FontBlockDns() {}
}
