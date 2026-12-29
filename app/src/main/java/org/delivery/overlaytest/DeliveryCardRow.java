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

    private static String identity(DeliveryProgressReader.Card card) { return card.name() + "\n" + card.schedule(); }
}
