package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Staging-only, read-only recorder for Smile Master's 집하완료 screen. It never acts on a node.
 * Node text passes through {@link PickupCompletionText#sanitize} so only fixed labels and counts remain.
 */
final class PickupCompletionProbe {
    static final boolean ENABLED = "parser-staging".equals(BuildConfig.PARSER_RULES_REF);
    private static final int FRAMES = 10, EVENTS = 60, NODES = 400, LINES = 90;
    private static final long SETTLE_MS = 250;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> frames = new ArrayDeque<>();
    private static final ArrayDeque<String> events = new ArrayDeque<>();
    private static AccessibilityService service;
    private static String lastShape, lastTitles;
    private static boolean onScreen;
    private static long startedAt = -1;
    private static final Runnable SNAPSHOT = PickupCompletionProbe::snapshot;
    /** Another screen's logic (the 착불 button) asked for one structure of the page it could not read. */
    private static boolean keepNext;

    static void keepScreen() {
        if (!ENABLED || keepNext) return;
        keepNext = true;
        MAIN.removeCallbacks(SNAPSHOT);
        MAIN.postDelayed(SNAPSHOT, SETTLE_MS);
    }

    static void onEvent(AccessibilityService owner, AccessibilityEvent event) {
        if (!ENABLED) return;
        service = owner;
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            CharSequence source = event.getClassName();
            event("알림 " + shortName(source) + " · " + joined(event.getText()));
        } else if (type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (onScreen) event("누름 " + shortName(event.getClassName()) + " · " + clickLabel(event));
        } else if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && onScreen)
                event("창 변경 " + shortName(event.getClassName()) + " · " + joined(event.getText()));
            MAIN.removeCallbacks(SNAPSHOT);
            MAIN.postDelayed(SNAPSHOT, SETTLE_MS);
        }
    }

    static String report() {
        var out = new StringBuilder("집하 화면 진단 · ").append(BuildConfig.VERSION_NAME).append(' ');
        String sha = BuildConfig.SOURCE_COMMIT;
        out.append(sha.matches("[0-9a-f]{40}") ? sha.substring(0, 7) : "미확인");
        out.append("\n송장번호·이름·주소·전화번호는 기록하지 않습니다. 고정 문구와 개수만 남깁니다.");
        if (service != null) {
            var metrics = service.getResources().getDisplayMetrics();
            out.append("\n화면 ").append(metrics.widthPixels).append('×').append(metrics.heightPixels);
        }
        out.append("\n\n동작 기록 ").append(events.size()).append("건");
        for (String line : events) out.append('\n').append(line);
        out.append("\n\n화면 구조 ").append(frames.size()).append("개 (바뀔 때만 저장)");
        for (String frame : frames) out.append("\n\n").append(frame);
        return out.toString();
    }

    private static void snapshot() {
        var owner = service;
        if (owner == null) return;
        List<AccessibilityWindowInfo> windows;
        try { windows = owner.getWindows(); } catch (RuntimeException unavailable) { return; }
        var body = new StringBuilder();
        var titles = new ArrayList<String>();
        boolean pickup = false;
        try {
            for (AccessibilityWindowInfo window : windows) {
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null) continue;
                try {
                    CharSequence pkg = root.getPackageName();
                    if (pkg == null || !DeliveryService.MALPS.contentEquals(pkg)) continue;
                    var lines = new ArrayList<String>();
                    int[] count = {0};
                    boolean[] marker = {false};
                    walk(root, 0, lines, count, marker);
                    headerTitles(root, owner.getResources().getDisplayMetrics(), titles);
                    pickup |= marker[0];
                    Rect bounds = new Rect();
                    window.getBoundsInScreen(bounds);
                    body.append("\n창 ").append(window.getId()).append(" · 종류 ").append(window.getType())
                            .append(" · 층 ").append(window.getLayer()).append(" · 활성 ").append(window.isActive() ? "예" : "아니요")
                            .append(" · ").append(bounds.toShortString()).append(" · 노드 ").append(count[0]);
                    for (String line : lines) body.append("\n").append(line);
                } finally {
                    root.recycle();
                }
            }
        } finally {
            for (AccessibilityWindowInfo window : windows) window.recycle();
        }
        // Which wide titles share the header row, in tree order (the delivery banner's page test).
        String header = titles.isEmpty() ? "없음" : String.join(" → ", titles);
        if (!header.equals(lastTitles)) {
            event("제목 칸 " + header);
            lastTitles = header;
        }
        boolean kept = keepNext;
        keepNext = false;
        if (kept && !pickup) {
            String shape = body.toString();
            if (shape.equals(lastShape)) return;
            lastShape = shape;
            if (frames.size() == FRAMES) frames.removeFirst();
            frames.addLast(stamp() + " 착불 버튼이 읽지 못한 화면" + body);
            return;
        }
        if (!pickup) {
            if (onScreen) event("집하완료 화면 벗어남");
            onScreen = false;
            lastShape = null;
            return;
        }
        if (!onScreen) event("집하완료 화면 진입");
        onScreen = true;
        String shape = body.toString();
        if (shape.equals(lastShape)) return;
        lastShape = shape;
        if (frames.size() == FRAMES) frames.removeFirst();
        frames.addLast(stamp() + body);
    }

    private static void headerTitles(AccessibilityNodeInfo node, android.util.DisplayMetrics metrics, List<String> out) {
        if (node == null || out.size() >= 8) return;
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        String text = PickupCompletionText.sanitize(node.getText() != null && node.getText().length() > 0
                ? node.getText() : node.getContentDescription());
        if (!text.isEmpty() && r.top < metrics.heightPixels / 4 && r.width() >= metrics.widthPixels / 2)
            out.add("'" + text + "'" + (node.isVisibleToUser() ? "" : "(숨김)") + " " + r.top + "–" + r.bottom);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { headerTitles(child, metrics, out); } finally { child.recycle(); }
        }
    }

    private static void walk(AccessibilityNodeInfo node, int depth, List<String> lines, int[] count, boolean[] marker) {
        if (node == null || count[0] >= NODES) return;
        count[0]++;
        String text = PickupCompletionText.sanitize(node.getText());
        String desc = PickupCompletionText.sanitize(node.getContentDescription());
        if ("집하완료".equals(text) || "전산집하".equals(text) || "화물추적".equals(text)) marker[0] = true;
        String id = node.getViewIdResourceName();
        boolean clickable = node.isClickable();
        if (lines.size() < LINES && (!text.isEmpty() || !desc.isEmpty() || clickable || id != null)) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            var line = new StringBuilder("  ".repeat(Math.min(depth, 12)))
                    .append(shortName(node.getClassName()));
            if (id != null) line.append(" #").append(PickupCompletionText.sanitizeId(id));
            line.append(' ').append(r.toShortString());
            if (clickable) line.append(" 누름가능");
            if (node.isSelected()) line.append(" 선택됨");
            if (node.isChecked()) line.append(" 체크됨");
            if (!node.isVisibleToUser()) line.append(" 숨김");
            if (!text.isEmpty()) line.append(" '").append(text).append('\'');
            if (!desc.isEmpty()) line.append(" 설명'").append(desc).append('\'');
            if (node.getChildCount() > 0) line.append(" 자식").append(node.getChildCount());
            lines.add(line.toString());
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { walk(child, depth + 1, lines, count, marker); } finally { child.recycle(); }
        }
    }

    private static String clickLabel(AccessibilityEvent event) {
        String text = joined(event.getText());
        if (!text.isEmpty()) return text;
        String desc = PickupCompletionText.sanitize(event.getContentDescription());
        AccessibilityNodeInfo source = event.getSource();
        if (source == null) return desc.isEmpty() ? "글자 없음" : "설명'" + desc + "'";
        try {
            Rect r = new Rect();
            source.getBoundsInScreen(r);
            String id = source.getViewIdResourceName();
            return (id == null ? "" : "#" + PickupCompletionText.sanitizeId(id) + " ")
                    + r.toShortString() + (desc.isEmpty() ? "" : " 설명'" + desc + "'");
        } finally {
            source.recycle();
        }
    }

    private static String joined(List<CharSequence> parts) {
        var out = new ArrayList<String>();
        for (CharSequence part : parts) {
            String clean = PickupCompletionText.sanitize(part);
            if (!clean.isEmpty()) out.add("'" + clean + "'");
        }
        return String.join(" ", out);
    }

    /** A fixed-wording decision from another screen's logic (the delivery banner), logged once per change. */
    private static String lastNote;
    static void note(String line) {
        if (!ENABLED || line.equals(lastNote)) return;
        lastNote = line;
        event(line);
    }

    private static void event(String line) {
        if (events.size() == EVENTS) events.removeFirst();
        events.addLast(stamp() + " " + line);
    }

    private static String stamp() {
        long now = SystemClock.elapsedRealtime();
        if (startedAt < 0) startedAt = now;
        return String.format(java.util.Locale.ROOT, "+%.1f초", (now - startedAt) / 1000.0);
    }

    private static String shortName(CharSequence name) {
        if (name == null) return "?";
        String s = name.toString();
        return s.substring(s.lastIndexOf('.') + 1);
    }

    private PickupCompletionProbe() {}
}
