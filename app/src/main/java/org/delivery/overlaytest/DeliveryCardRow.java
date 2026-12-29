package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The whole zone-card row of 배달완료, cards beside the screen included, read without moving it.
 * Smile Master lists every card at once. The row is trusted only when each of its cards was read in full,
 * it agrees with every card on screen and it stayed the same for a moment; otherwise the sweep swipes as before.
 */
final class DeliveryCardRow {
    static final long STABLE_MS = 400, LIMIT_MS = 1_600;
    private static final int MAX_CARDS = 100;

    private final long startedAt;
    private Map<String, DeliveryProgress.Zone> candidate;
    private long since;

    DeliveryCardRow(long uptime) { startedAt = uptime; }

    boolean expired(long uptime) { return uptime - startedAt >= LIMIT_MS; }

    /** The cards of the row, or null when one is unreadable, listed twice or differs from the screen. */
    static List<DeliveryProgressReader.Card> cards(List<List<String>> row, List<DeliveryProgressReader.Card> onScreen) {
        if (row == null || row.isEmpty() || row.size() > MAX_CARDS || onScreen.isEmpty()) return null;
        var cards = new ArrayList<DeliveryProgressReader.Card>();
        var quantities = new LinkedHashMap<String, Integer>();
        for (var texts : row) {
            var card = DeliveryProgressReader.rowCard(texts);
            if (card == null || quantities.put(identity(card), card.remaining()) != null) return null;
            cards.add(card);
        }
        for (var card : onScreen)
            if (!Integer.valueOf(card.remaining()).equals(quantities.get(identity(card)))) return null;
        return cards;
    }

    /** True once the same whole row was read again after a moment. Null means this read was not usable. */
    boolean settled(Map<String, DeliveryProgress.Zone> zones, long uptime) {
        if (zones == null || !zones.equals(candidate)) {
            candidate = zones == null ? null : new LinkedHashMap<>(zones);
            since = uptime;
            return false;
        }
        return uptime - since >= STABLE_MS;
    }

    /** One saved key per card; null when two cards would share a key or a key is missing. */
    static Map<String, DeliveryProgress.Zone> zones(List<DeliveryProgressReader.Card> cards, List<String> scanned,
                                                   java.util.function.UnaryOperator<String> canonical) {
        if (cards == null || cards.size() != scanned.size() || scanned.stream().anyMatch(java.util.Objects::isNull)) return null;
        var own = new HashSet<>(scanned);
        var zones = new LinkedHashMap<String, DeliveryProgress.Zone>();
        for (int i = 0; i < cards.size(); i++) {
            String key = canonical.apply(scanned.get(i));
            // The same rule as the cards on screen: two named time windows stay separate.
            if (own.contains(key)) key = scanned.get(i);
            var card = cards.get(i);
            if (key == null || zones.put(key, new DeliveryProgress.Zone(card.remaining(), card.initial())) != null) return null;
        }
        return zones;
    }

    /**
     * Ties a success notice to the one zone that then left the whole row while every other zone kept its count.
     * It survives the photo screen, another app and a tap on a card, none of which can change the row by itself.
     * A card that leaves without a notice, or after a cancelled scan, never counts.
     */
    static final class Vanish {
        static final long SETTLE_MS = 1_200, LATE_NOTICE_MS = 8_000, NOTICE_MS = 600_000;
        private static final long GAP_MS = 3_000;
        record Gone(String key, int count) {}

        private Map<String, Integer> last, pending;
        private long pendingAt, seenAt, sentAt = -1;
        /** A zone just left the row without any success notice: for the diagnostic only. */
        boolean unexplained;

        void reset() {
            last = pending = null;
            sentAt = -1;
        }

        void sent(long uptime) { if (last != null) sentAt = uptime; }

        /** Null while the row is unreadable, still settling or explained by something else than one finished zone. */
        Gone observe(Map<String, DeliveryProgress.Zone> zones, long uptime) {
            unexplained = false;
            if (zones == null) { pending = null; return null; }
            var row = new LinkedHashMap<String, Integer>();
            zones.forEach((key, zone) -> { if (zone.remaining() > 0) row.put(key, zone.remaining()); });
            if (!row.equals(pending) || uptime - seenAt > GAP_MS) {
                pending = row;
                pendingAt = uptime;
            }
            seenAt = uptime;
            if (sentAt >= 0 && uptime - sentAt > NOTICE_MS) sentAt = -1;
            long held = uptime - pendingAt;
            if (held < SETTLE_MS) return null;
            if (row.equals(last)) {
                // The notice belonged to a change already seen; it must not wait for the next card.
                if (held > LATE_NOTICE_MS && uptime - sentAt > LATE_NOTICE_MS) sentAt = -1;
                return null;
            }
            var gone = gone(last, row);
            if (gone != null && sentAt < 0 && held < LATE_NOTICE_MS) return null;
            boolean linked = gone != null && sentAt >= 0;
            unexplained = gone != null && !linked;
            last = row;
            sentAt = -1;
            return linked ? gone : null;
        }

        /** Whether another read is needed soon to finish a decision. */
        boolean settling() { return sentAt >= 0 && last != null && pending != null && !pending.equals(last); }

        private static Gone gone(Map<String, Integer> before, Map<String, Integer> after) {
            if (before == null || after.size() != before.size() - 1 || !before.entrySet().containsAll(after.entrySet())) return null;
            for (var entry : before.entrySet())
                if (!after.containsKey(entry.getKey())) return new Gone(entry.getKey(), entry.getValue());
            return null;
        }
    }

    private static String identity(DeliveryProgressReader.Card card) { return card.name() + "\n" + card.schedule(); }
}
