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
 * 로딩 자동 닫기: Smile Master sometimes keeps its loading window over 배달완료 or 집하완료 long after
 * the page is ready, and one Back closes it. This presses Back once for the driver, only when:
 * the switch is on; the window is a bare loading window (smaller than the screen, no text, nothing to
 * press); it appeared right after a screen opened, not after a 전송/저장 tap; it is still there after
 * WAIT_MS and again at the moment of pressing. Never more than once per loading window.
 */
final class LoadingGuard {
    static final String ENABLED = "loading_guard_enabled";
    static final long WAIT_MS = 4_000;
    private static final long POLL_MS = 400, ENTRY_MS = 2_500, GIVE_UP_MS = 90_000;
    /** A tap on one of these may start a real save; its loading window is never closed. */
    private static final String[] SAVING = {"전송", "저장", "등록", "처리", "확인", "서명", "촬영", "완료처리", "보내기"};
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> log = new ArrayDeque<>();
    private static AccessibilityService service;
    private static long screenOpened = -1, savingTap = -1, seen = -1;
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
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && seen < 0) screenOpened = now;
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
        boolean loading = loadingWindow(owner);
        if (!loading) {
            seen = -1;
            acted = false;
            return;
        }
        if (seen < 0) {
            seen = now;
            acted = false;
            boolean entry = screenOpened >= 0 && now - screenOpened <= ENTRY_MS;
            boolean saving = savingTap >= 0 && now - savingTap <= 15_000;
            if (!entry || saving) {
                acted = true; // not an entry spinner: leave it to the driver
                note(saving ? "저장 버튼 뒤 로딩 · 건드리지 않음" : "화면 진입 로딩이 아님 · 건드리지 않음");
            }
        }
        if (!acted && now - seen >= WAIT_MS) {
            // Look once more right before pressing: a Back with the window gone would leave the screen.
            if (loadingWindow(owner)) {
                acted = true;
                closed++;
                note(String.format(Locale.KOREA, "%.1f초 뒤 뒤로가기로 닫음", (now - seen) / 1000.0));
                owner.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            }
        }
        if (now - seen < GIVE_UP_MS) {
            MAIN.removeCallbacks(CHECK);
            MAIN.postDelayed(CHECK, POLL_MS);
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
