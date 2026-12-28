package org.delivery.overlaytest;

import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Staging only: quietly keeps what the card rows of 배달완료, its map and the main map say, so the driver has nothing to do
 * while working. Reads only; presses and scrolls nothing. No names are kept and no delivery count uses this.
 */
final class CardRowLog {
    private static final String KEY = "card_row_log";
    private static final long READ_GAP_MS = 2_000, LINE_GAP_MS = 15_000;
    private static final int MAX_NODES = 500, MAX_MAP_NODES = 1_500, MAX_CARDS = 40;

    private final DeliveryService service;
    private final SharedPreferences settings;
    private final CardRowCheck check = new CardRowCheck();
    private final Map<String, String> lastLine = new HashMap<>();
    private final Map<String, Long> lastLineAt = new HashMap<>();
    private long lastReadAt = -READ_GAP_MS;

    CardRowLog(DeliveryService service) {
        this.service = service;
        settings = AddonState.preferences(service);
    }

    static boolean available() { return "parser-staging".equals(BuildConfig.PARSER_RULES_REF); }

    static String text(SharedPreferences settings) { return settings.getString(KEY, ""); }

    void ensureRead() {
        long now = SystemClock.elapsedRealtime();
        if (!available() || now - lastReadAt < READ_GAP_MS) return;
        lastReadAt = now;
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException unavailable) { return; }
        if (root == null) return;
        try {
            CharSequence owner = root.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return;
            Rect window = new Rect();
            root.getBoundsInScreen(window);
            var search = new Search(window.top + window.height() / 8);
            search.find(root, 0);
            if (search.mainMap) search.page = "메인 지도 " + CardRowCheck.mapTab(search.texts);
            if (search.page == null) return;
            String line = search.cards.isEmpty() ? search.mainMap ? CardRowCheck.pins(search.texts) : null
                    : check.line(search.cards, window.left, window.right);
            if (line == null || line.equals(lastLine.get(search.page))
                    || now - lastLineAt.getOrDefault(search.page, -LINE_GAP_MS) < LINE_GAP_MS) return;
            lastLine.put(search.page, line);
            lastLineAt.put(search.page, now);
            String saved = text(settings);
            var lines = saved.isEmpty() ? List.<String>of() : List.of(saved.split("\n"));
            settings.edit().putString(KEY, String.join("\n", CardRowCheck.keep(lines,
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
                            + " " + search.page + " · " + line))).apply();
        } catch (RuntimeException gone) {
            // The page changed during the read; the next one tries again.
        } finally { root.recycle(); }
    }

    private static final class Search {
        private final int header;
        private final List<CardRowCheck.Raw> cards = new ArrayList<>();
        private String page;
        private final List<String> texts = new ArrayList<>();
        private boolean delivery, mainMap;
        private int nodes;

        Search(int header) { this.header = header; }

        /** Page order puts the title and the card row before the parcels, so the walk ends before those. */
        boolean find(AccessibilityNodeInfo node, int depth) {
            if (++nodes > (mainMap ? MAX_MAP_NODES : MAX_NODES) || depth > 40) return true;
            String id = node.getViewIdResourceName();
            id = id == null ? "" : id.substring(id.lastIndexOf('/') + 1);
            if (id.equals("com0201LstUl") || id.equals("cmptTmListUl") && delivery || id.equals("cldl0801LstUl") && mainMap) {
                page = id.equals("com0201LstUl") ? "지도" : "배달완료";
                var loose = new ArrayList<String>();
                for (int i = 0; i < node.getChildCount() && cards.size() < MAX_CARDS && i < MAX_CARDS * 4; i++) {
                    var card = node.getChild(i);
                    if (card == null) continue;
                    try {
                        Rect box = new Rect();
                        card.getBoundsInScreen(box);
                        var texts = new ArrayList<String>();
                        texts(card, texts, 0);
                        if (card.getChildCount() == 0) {
                            loose.addAll(texts);
                            if (!CardRowCheck.whole(loose)) continue;
                            texts = new ArrayList<>(loose);
                            loose.clear();
                        }
                        cards.add(new CardRowCheck.Raw(texts, box.left, box.right, card.isVisibleToUser()));
                    } finally { card.recycle(); }
                }
                // The 예정 tab of the main map has pins and no cards.
                return !mainMap || !cards.isEmpty();
            }
            if (node.getText() != null && node.getText().length() <= 40) {
                String text = node.getText().toString();
                if (!mainMap && text.replaceAll("\\s", "").equals("지도보기(신규)")) mainMap = true;
                else if (mainMap) texts.add(text);
            }
            if (!delivery && node.getText() != null && "배달완료".contentEquals(node.getText())) {
                Rect box = new Rect();
                node.getBoundsInScreen(box);
                delivery = box.bottom <= header;
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                var child = node.getChild(i);
                if (child == null) continue;
                try { if (find(child, depth + 1)) return true; }
                finally { child.recycle(); }
            }
            return false;
        }

        private static void texts(AccessibilityNodeInfo node, List<String> out, int depth) {
            if (depth > 6 || out.size() >= 6) return;
            if (node.getChildCount() == 0) {
                CharSequence text = node.getText();
                if (text == null || text.length() == 0) text = node.getContentDescription();
                if (text != null) out.add(text.toString());
                return;
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                var child = node.getChild(i);
                if (child == null) continue;
                try { texts(child, out, depth + 1); }
                finally { child.recycle(); }
            }
        }
    }
}
