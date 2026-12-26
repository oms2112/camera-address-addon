package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayDeque;
import java.util.Set;

/**
 * 두 번 누름 방지: a second tap on a Smile Master main-menu tile opens the same page twice, and the
 * newer copy's loader never ends because the older copy takes its answers. When a tile tap is
 * reported, an invisible overlay swallows touches until Smile Master opens its next window, at most
 * HOLD_MS. Only the main screen's quick-menu tiles start it; buttons inside pages never do.
 */
final class MenuTapGuard {
    static final String ENABLED = "menu_tap_guard_enabled";
    private static final long HOLD_MS = 2_000;
    /** Smile Master 1.6.3 MAN0001 quick-menu tiles (button text). */
    static final Set<String> TILES = Set.of("집배달예정", "집배달출발", "집하완료", "배달완료", "지도공통", "사진전송",
            "집배달현황", "분류코드 검색", "SM별 정산", "재해예방");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> recent = new ArrayDeque<>();
    private static AccessibilityService service;
    private static View guard;
    private static int clicks, tiles, swallowed;
    private static final Runnable RELEASE = MenuTapGuard::release;

    static void onEvent(AccessibilityService owner, AccessibilityEvent event, boolean on) {
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // The page (or a dialog) is open: let touches through at once.
            if (guard != null) MAIN.post(RELEASE);
            return;
        }
        if (type != AccessibilityEvent.TYPE_VIEW_CLICKED || !on) return;
        clicks++;
        String label = label(event);
        if (!TILES.contains(label)) label = tileInside(event);
        if (label == null) return;
        service = owner;
        tiles++;
        remember(label);
        MAIN.post(MenuTapGuard::hold);
    }

    /** For the switch's status line: counts and the last tiles seen, no customer data. */
    static String status() {
        var out = new StringBuilder("스마일 마스터 누름 ").append(clicks).append("번 · 메뉴 눌림 ").append(tiles).append("번 · 두 번째 터치 막음 ").append(swallowed).append("번");
        if (!recent.isEmpty()) out.append(" · 최근 ").append(String.join(", ", recent));
        return out.toString();
    }

    private static void hold() {
        var owner = service;
        if (owner == null) return;
        MAIN.removeCallbacks(RELEASE);
        if (guard == null) {
            try {
                var manager = owner.getSystemService(WindowManager.class);
                var view = new View(owner);
                view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                view.setOnTouchListener((v, motion) -> {
                    if (motion.getActionMasked() == MotionEvent.ACTION_DOWN) swallowed++;
                    return true;
                });
                var params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                params.gravity = Gravity.TOP | Gravity.LEFT;
                if (Build.VERSION.SDK_INT >= 30) params.setFitInsetsTypes(0);
                manager.addView(view, params);
                guard = view;
            } catch (RuntimeException failed) {
                guard = null;
                return;
            }
        }
        MAIN.postDelayed(RELEASE, HOLD_MS);
    }

    private static void release() {
        MAIN.removeCallbacks(RELEASE);
        var view = guard;
        guard = null;
        if (view == null || service == null) return;
        view.setVisibility(View.GONE);
        try { service.getSystemService(WindowManager.class).removeViewImmediate(view); }
        catch (RuntimeException ignored) { }
    }

    private static String label(AccessibilityEvent event) {
        var out = new StringBuilder();
        for (CharSequence part : event.getText()) if (part != null) out.append(part);
        if (out.length() == 0 && event.getContentDescription() != null) out.append(event.getContentDescription());
        return out.toString().trim().replaceAll("\\s+", " ");
    }

    /** A page button reports no text itself; its tile name sits in a child (the button's text span). */
    private static String tileInside(AccessibilityEvent event) {
        android.view.accessibility.AccessibilityNodeInfo source;
        try { source = event.getSource(); } catch (RuntimeException gone) { return null; }
        if (source == null) return null;
        var whole = new StringBuilder();
        String found = find(source, whole, 0, new int[1]);
        if (found != null) return found;
        String joined = whole.toString().trim().replaceAll("\\s+", " ");
        return TILES.contains(joined) ? joined : null;
    }

    private static String find(android.view.accessibility.AccessibilityNodeInfo node, StringBuilder whole, int depth, int[] seen) {
        if (node == null || depth > 4 || seen[0]++ > 30) return null;
        CharSequence text = node.getText(), said = node.getContentDescription();
        for (CharSequence value : new CharSequence[]{text, said}) {
            if (value == null) continue;
            String clean = value.toString().trim().replaceAll("\\s+", " ");
            if (TILES.contains(clean)) return clean;
            if (!clean.isEmpty()) whole.append(clean).append(' ');
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            String found;
            try { found = find(node.getChild(i), whole, depth + 1, seen); } catch (RuntimeException gone) { continue; }
            if (found != null) return found;
        }
        return null;
    }

    private static void remember(String label) {
        recent.remove(label);
        recent.addFirst(label);
        while (recent.size() > 3) recent.removeLast();
    }

    private MenuTapGuard() {}
}
