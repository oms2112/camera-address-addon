package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Staging check: does Smile Master list every zone card at once, also the ones beside the screen?
 * Turns one card row into a line of places and counts. Zones become letters, so the same zone can be
 * compared between 배달완료 and the map; a name never reaches the line.
 */
final class CardRowCheck {
    enum Place { INSIDE, CUT, OUTSIDE }

    /** One card's texts from top to bottom, and where the card lies. */
    record Raw(List<String> texts, int left, int right, boolean visible) {}
    private record Card(Place place, String letter, int pickup, int delivery) {}

    private static final Pattern COUNT = Pattern.compile("^\\d{1,4}$");
    private static final Pattern BOTH = Pattern.compile("^집\\s*(\\d{0,4})\\s*/\\s*배\\s*(\\d{0,4})$");
    private static final Pattern PIN = Pattern.compile("^(\\d{1,4})\\s*/\\s*(\\d{1,4})$");
    private static final Pattern TIME = Pattern.compile("^\\d{1,2}(?::\\d{2})?\\s*~\\s*\\d{1,2}(?::\\d{2})?\\s*시?$");

    private final Map<String, String> letters = new HashMap<>();

    /** The line to keep, or null when the row holds no count worth keeping. */
    String line(List<Raw> row, int screenLeft, int screenRight) {
        var cards = new ArrayList<Card>();
        int unread = 0, unsized = 0, hidden = 0;
        for (var raw : row) {
            var texts = raw.texts().stream().map(String::strip).filter(text -> !text.isEmpty()).toList();
            if (texts.isEmpty()) { unread++; continue; }
            String last = texts.get(texts.size() - 1);
            var both = BOTH.matcher(last);
            int pickup = -1, delivery;
            if (both.matches()) {
                pickup = number(both.group(1));
                delivery = number(both.group(2));
            } else if (COUNT.matcher(last).matches()) delivery = Integer.parseInt(last);
            else { unread++; continue; }
            boolean sized = raw.right() > raw.left();
            var place = !sized || raw.right() <= screenLeft || raw.left() >= screenRight ? Place.OUTSIDE
                    : raw.left() < screenLeft || raw.right() > screenRight ? Place.CUT : Place.INSIDE;
            if (!sized) unsized++;
            if (!raw.visible()) hidden++;
            cards.add(new Card(place, letter(texts.subList(0, texts.size() - 1)), pickup, delivery));
        }
        int deliveries = cards.stream().mapToInt(Card::delivery).sum();
        int pickups = cards.stream().mapToInt(card -> Math.max(0, card.pickup())).sum();
        if (deliveries + pickups == 0) return null;
        var out = new StringBuilder().append(cards.size()).append("개 · 배송 ").append(deliveries);
        if (cards.stream().anyMatch(card -> card.pickup() >= 0)) out.append(" · 집하 ").append(pickups);
        group(out, "화면 안", cards, Place.INSIDE);
        group(out, "걸침", cards, Place.CUT);
        group(out, "화면 밖", cards, Place.OUTSIDE);
        if (unread + unsized + hidden > 0) out.append(" | 못 읽음 ").append(unread)
                .append(" · 크기 없음 ").append(unsized).append(" · 비표시 ").append(hidden);
        return out.toString();
    }

    /** The pins of the main map, "집하/배달" each and without a zone; null when there are none. */
    static String pins(List<String> texts) {
        int pins = 0, pickups = 0, deliveries = 0;
        for (String text : texts) {
            var pin = PIN.matcher(text.strip());
            if (!pin.matches()) continue;
            pins++;
            pickups += Integer.parseInt(pin.group(1));
            deliveries += Integer.parseInt(pin.group(2));
        }
        return pins == 0 ? null : "핀 " + pins + "개 · 배송 " + deliveries + " · 집하 " + pickups;
    }

    /** Which tab of the main map is open: only that one says (집하 /배달). */
    static String mapTab(List<String> texts) {
        String tab = "";
        for (String text : texts) {
            String value = text.replaceAll("\\s", "");
            for (String name : List.of("예정", "출발", "완료")) if (value.contains("집배달" + name)) tab = name;
            if (value.contains("(집하/배달)") && !tab.isEmpty()) return tab;
        }
        return "?";
    }

    /** For a row whose cards have no box of their own: whether these texts, in order, make up one whole card. */
    static boolean whole(List<String> texts) {
        if (texts.isEmpty()) return false;
        String last = texts.get(texts.size() - 1).strip();
        return BOTH.matcher(last).matches() || COUNT.matcher(last).matches()
                && texts.stream().anyMatch(text -> TIME.matcher(text.strip()).matches());
    }

    private static int number(String digits) { return digits.isEmpty() ? 0 : Integer.parseInt(digits); }

    /** The same name and time always get the same letter while the app runs. */
    private String letter(List<String> key) {
        if (key.stream().allMatch(text -> TIME.matcher(text).matches())) return "?";
        String name = key.stream().filter(text -> !TIME.matcher(text).matches()).findFirst().orElse("");
        String time = key.stream().filter(text -> TIME.matcher(text).matches()).findFirst().orElse("");
        return letters.computeIfAbsent(name + "\n" + time.replaceAll("\\s", ""), unused -> {
            int index = letters.size();
            return index < 26 ? String.valueOf((char) ('A' + index)) : "Z" + (index - 25);
        });
    }

    private static void group(StringBuilder out, String title, List<Card> cards, Place place) {
        var found = cards.stream().filter(card -> card.place() == place).toList();
        if (found.isEmpty()) return;
        out.append(" | ").append(title);
        for (var card : found) {
            out.append(' ').append(card.letter()).append('=');
            if (card.pickup() >= 0) out.append("집").append(card.pickup()).append("배");
            out.append(card.delivery());
        }
    }

    /** Keeps the first lines of the day's work and the latest ones. */
    static List<String> keep(List<String> lines, String added) {
        var kept = new ArrayList<>(lines);
        kept.add(added);
        while (kept.size() > 60) kept.remove(20);
        return kept;
    }
}
