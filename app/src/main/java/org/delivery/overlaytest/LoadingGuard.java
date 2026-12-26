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
import java.util.List;
import java.util.Locale;

/**
 * 로딩 자동 닫기: Smile Master sometimes leaves its page loader (rings in the middle of the screen) on
 * 배달완료 or 집하완료 for half a minute, and one Back clears it and shows the list. This presses Back
 * once for the driver, only when: the switch is on; the loader ({@link LoadingSpinner}, gaps under GAP_MS
 * ignored) appeared within ENTRY_MS of a screen opening, not after a 전송/저장-like tap; it is still there after WAIT_MS and again
 * at the moment of pressing. After pressing it stays quiet for QUIET_MS.
 */
final class LoadingGuard {
    static final String ENABLED = "loading_guard_enabled";
    static final long WAIT_MS = 4_000;
    private static final long POLL_MS = 400, ENTRY_MS = 6_000, WATCH_MS = 90_000, QUIET_MS = 20_000, GAP_MS = 1_500;
    /** A tap on one of these may start a real save; its loading window is never closed. */
    private static final String[] SAVING = {"전송", "저장", "등록", "처리", "확인", "서명", "촬영", "완료처리", "보내기"};
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> log = new ArrayDeque<>();
    private static AccessibilityService service;
    private static long screenOpened = -1, savingTap = -1, seen = -1, pressed = -1, lastShown = -1;
    private static boolean acted;
    private static int closed;
    private static final Runnable CHECK = LoadingGuard::check;

    static void onEvent(AccessibilityService owner, AccessibilityEvent event, boolean on) {
        service = owner;
        int type = event.getEventType();
        long now = SystemClock.elapsedRealtime();
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            String label = label(event);
            for (String word : SAVING) if (label.contains(word)) { savingTap = now; break; }
            return;
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return;
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (seen < 0) screenOpened = now;
        if (!on) return;
        MAIN.removeCallbacks(CHECK);
        MAIN.postDelayed(CHECK, 200);
    }

    static String report() {
        var out = new StringBuilder("로딩 자동 닫기 ").append(closed).append("번");
        for (String line : log) out.append('\n').append(line);
        return out.toString();
    }

    private static void check() {
        var owner = service;
        if (owner == null) return;
        long now = SystemClock.elapsedRealtime();
        boolean loading = spinnerShown(owner);
        if (loading) lastShown = now;
        // The page redraws its loader now and then; a gap shorter than GAP_MS is the same loader.
        boolean ongoing = loading || seen >= 0 && now - lastShown < GAP_MS;
        if (!ongoing) {
            seen = -1;
            acted = false;
        } else if (seen < 0) {
            seen = now;
            acted = false;
            boolean entry = screenOpened >= 0 && now - screenOpened <= ENTRY_MS;
            boolean saving = savingTap >= 0 && now - savingTap <= 15_000;
            boolean quiet = pressed >= 0 && now - pressed < QUIET_MS;
            if (!entry || saving || quiet) acted = true; // not a fresh entry loader: leave it to the driver
            if (saving) note("저장 버튼 뒤 로딩 · 건드리지 않음");
            else if (!entry && !quiet) note("화면 진입 로딩이 아님 · 건드리지 않음");
        }
        // Press only on a poll that sees the loader itself, and look once more right before pressing:
        // a Back with the loader gone would leave the screen.
        if (ongoing && loading && !acted && now - seen >= WAIT_MS && spinnerShown(owner)) {
            acted = true;
            closed++;
            pressed = now;
            note(String.format(Locale.KOREA, "%.1f초 뒤 뒤로가기로 닫음", (now - seen) / 1000.0));
            owner.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        }
        boolean watching = ongoing ? now - seen < WATCH_MS : screenOpened >= 0 && now - screenOpened < ENTRY_MS;
        if (watching) {
            MAIN.removeCallbacks(CHECK);
            MAIN.postDelayed(CHECK, POLL_MS);
        }
    }

    /** The top Smile Master window shows the page loader in the middle. */
    static boolean spinnerShown(AccessibilityService owner) {
        List<AccessibilityWindowInfo> windows;
        try { windows = owner.getWindows(); } catch (RuntimeException unavailable) { return false; }
        for (var window : windows) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root;
            try { root = window.getRoot(); } catch (RuntimeException gone) { continue; }
            if (root == null || root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) continue;
            var boxes = new java.util.ArrayList<int[]>();
            collect(root, boxes, false, new int[1]);
            var metrics = owner.getResources().getDisplayMetrics();
            return LoadingSpinner.matches(boxes.toArray(new int[0][]), metrics.widthPixels, metrics.heightPixels);
        }
        return false;
    }

    /** Boxes of visible, text-less nodes inside the page. */
    private static void collect(AccessibilityNodeInfo node, java.util.List<int[]> boxes, boolean inWeb, int[] seen) {
        if (node == null || seen[0]++ > 1_500) return;
        String cls = node.getClassName() == null ? "" : node.getClassName().toString();
        boolean web = inWeb || cls.endsWith("WebView");
        if (inWeb && node.isVisibleToUser() && boxes.size() < 400) {
            CharSequence text = node.getText(), said = node.getContentDescription();
            if ((text == null || text.toString().trim().isEmpty()) && (said == null || said.toString().trim().isEmpty())) {
                var box = new Rect();
                node.getBoundsInScreen(box);
                boxes.add(new int[]{box.left, box.top, box.right, box.bottom});
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            try { collect(node.getChild(i), boxes, web, seen); } catch (RuntimeException gone) { }
        }
    }

    /** The top Smile Master window is a bare loading window: smaller than the screen, no text, no buttons. */
    static boolean loadingWindow(AccessibilityService owner) {
        List<AccessibilityWindowInfo> windows;
        try { windows = owner.getWindows(); } catch (RuntimeException unavailable) { return false; }
        var metrics = owner.getResources().getDisplayMetrics();
        for (var window : windows) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root;
            try { root = window.getRoot(); } catch (RuntimeException gone) { continue; }
            if (root == null) continue;
            CharSequence pkg = root.getPackageName();
            if (pkg == null || !DeliveryService.MALPS.contentEquals(pkg)) continue;
            // Only the topmost Smile Master window counts: the first in the list.
            var box = new Rect();
            window.getBoundsInScreen(box);
            boolean smaller = box.width() < metrics.widthPixels || box.height() < metrics.heightPixels - 400;
            int[] counts = new int[3]; // nodes, text, interactive
            count(root, counts);
            return smaller && box.width() > metrics.widthPixels / 2 && counts[0] <= 20 && counts[1] == 0 && counts[2] == 0;
        }
        return false;
    }

    static void count(AccessibilityNodeInfo node, int[] counts) {
        if (node == null || counts[0] > 20) return;
        counts[0]++;
        CharSequence text = node.getText(), said = node.getContentDescription();
        if (text != null && text.toString().trim().length() > 0 || said != null && said.toString().trim().length() > 0) counts[1]++;
        if (node.isClickable() || node.isEditable() || node.isCheckable() || node.isLongClickable()) counts[2]++;
        for (int i = 0; i < node.getChildCount(); i++) {
            try { count(node.getChild(i), counts); } catch (RuntimeException gone) { }
        }
    }

    private static String label(AccessibilityEvent event) {
        var out = new StringBuilder();
        for (CharSequence part : event.getText()) if (part != null) out.append(part);
        if (event.getContentDescription() != null) out.append(event.getContentDescription());
        return out.toString();
    }

    private static void note(String what) {
        log.addFirst(String.format(Locale.KOREA, "  %tH:%<tM:%<tS ", System.currentTimeMillis()) + what);
        while (log.size() > 12) log.removeLast();
    }

    private LoadingGuard() {}
}
