package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 인터넷 다시 연결: runs only when the driver presses the button. Android keeps 비행기 모드 from apps, so its
 * quick settings tile is pressed instead, on and then off. Reconnect holds the rules. A run that could
 * not switch it off, or was cut short, opens the phone's own setting and says so.
 */
final class ReconnectController {
    static final String ENABLED = "reconnect_button_enabled";
    private static final String PENDING = "reconnect_airplane_pending", RESULT = "reconnect_last_result";
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final long POLL_MS = 80, STEADY_MS = 300, SEND_QUIET_MS = 15_000;
    private static final int MAX_NODES = 1_500;

    private final DeliveryService service;
    private final SharedPreferences settings;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable step = this::step;
    private Reconnect run;
    private View cover;
    private WindowManager.LayoutParams coverParams;
    private long sentAt = -SEND_QUIET_MS;
    private String tileKind = "", pressNote = "";
    private final Rect tileAt = new Rect();
    private long tileSince, startedAt;

    ReconnectController(DeliveryService service) {
        this.service = service;
        settings = AddonState.preferences(service);
    }

    static String status(SharedPreferences settings) {
        return "마지막 결과 · " + settings.getString(RESULT, "아직 사용 안 함");
    }

    /** Remembers only when a send-like button was pressed, never its text. */
    void onEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED || !settings.getBoolean(ENABLED, false)) return;
        boolean sends = false;
        for (CharSequence part : event.getText()) if (part != null) sends |= Reconnect.sends(part.toString());
        if (!sends) try {
            var source = event.getSource();
            if (source != null) sends = sendsInside(source, 0);
        } catch (RuntimeException gone) { /* A page that already closed. */ }
        if (sends) sentAt = SystemClock.elapsedRealtime();
    }

    private static boolean sendsInside(AccessibilityNodeInfo node, int depth) {
        CharSequence text = node.getText();
        if (text != null && Reconnect.sends(text.toString())) return true;
        for (int i = 0; depth < 2 && i < Math.min(6, node.getChildCount()); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null && sendsInside(child, depth + 1)) return true;
        }
        return false;
    }

    void start() {
        if (run != null) return;
        if (SystemClock.elapsedRealtime() - sentAt < SEND_QUIET_MS) {
            toast("방금 전송한 내용이 있을 수 있어요. 15초쯤 뒤에 다시 눌러 주세요.");
            return;
        }
        if (service.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) {
            toast("통화 중에는 다시 연결할 수 없어요.");
            return;
        }
        run = new Reconnect();
        startedAt = SystemClock.elapsedRealtime();
        tileKind = pressNote = "";
        tileAt.setEmpty();
        showCover();
        step();
    }

    private void step() {
        main.removeCallbacks(step);
        if (run == null) return;
        AccessibilityNodeInfo tile = null;
        try { tile = findTile(); } catch (RuntimeException gone) { /* The panel is moving; read again. */ }
        var act = run.next(airplane(), steady(tile), SystemClock.elapsedRealtime());
        if (run.on() && !settings.getBoolean(PENDING, false)) settings.edit().putBoolean(PENDING, true).apply();
        switch (act) {
            case WAIT -> { }
            case OPEN_PANEL -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS);
            case PRESS -> {
                // Set before the press: the process may be gone before the switch reports back.
                settings.edit().putBoolean(PENDING, true).commit();
                boolean taken = false;
                try { taken = tile.performAction(AccessibilityNodeInfo.ACTION_CLICK); } catch (RuntimeException gone) { }
                if (!run.on()) pressNote += (questionOpen() ? " · 확인창 있음" : "") + (tile.isEnabled() ? "" : " · 버튼 꺼짐 상태")
                        + (taken ? " · 클릭 받음" : " · 클릭 거절");
            }
            case TAP -> {
                settings.edit().putBoolean(PENDING, true).commit();
                if (!run.on()) pressNote = "터치";
                tap(new Rect(tileAt));
            }
            case DONE -> {
                finish("성공", "비행기 모드를 껐어요. 신호가 잡히면 화면을 다시 열어 보세요.");
                return;
            }
            case ALREADY_ON -> {
                finish("이미 비행기 모드", "비행기 모드가 이미 켜져 있어요. 직접 꺼 주세요.");
                return;
            }
            case NO_TILE -> {
                finish("비행기 모드 버튼 못 찾음", "빠른 설정에서 비행기 모드 버튼을 찾지 못했어요. 상단바 첫 화면에 넣어 주세요.");
                return;
            }
            case NOT_SWITCHED -> {
                finish("눌렀지만 안 켜짐", "비행기 모드가 켜지지 않았어요. 바뀐 것은 없어요.");
                // A switch slower than the wait must not leave the phone cut off.
                main.postDelayed(this::checkLeftOn, 5_000);
                return;
            }
            case STILL_ON -> {
                finish("끄지 못함", null);
                checkLeftOn();
                return;
            }
        }
        main.postDelayed(step, POLL_MS);
    }

    private void finish(String result, String message) {
        run = null;
        main.removeCallbacks(step);
        removeCover();
        var edit = settings.edit().putString(RESULT, result + (tileKind.isEmpty() ? "" : " · " + tileKind)
                + (pressNote.isEmpty() ? "" : " · " + pressNote)
                + " · " + (SystemClock.elapsedRealtime() - startedAt + 500) / 1_000 + "초");
        if (!airplane() && !result.startsWith("눌렀지만")) edit.putBoolean(PENDING, false);
        edit.apply();
        closePanel();
        if (message != null) toast(message);
    }

    /** After a failed or interrupted run, also when the service or the screen comes back. */
    void checkLeftOn() {
        if (run != null || !settings.getBoolean(PENDING, false)) return;
        settings.edit().putBoolean(PENDING, false).apply();
        if (!airplane()) return;
        toast("비행기 모드가 켜져 있어요! 전화와 인터넷이 안 돼요. 지금 꺼 주세요.");
        try {
            service.startActivity(new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException unavailable) { /* The message above still says what to do. */ }
    }

    private boolean airplane() {
        return Settings.Global.getInt(service.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
    }

    private void closePanel() {
        if (Build.VERSION.SDK_INT >= 31)
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        else try { service.sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)); } catch (RuntimeException refused) { }
    }

    // ---- the quick settings tile ----

    /** The panel slides in; a press on a tile still moving can be taken and ignored. */
    private boolean steady(AccessibilityNodeInfo tile) {
        long now = SystemClock.elapsedRealtime();
        Rect box = new Rect();
        if (tile != null) tile.getBoundsInScreen(box);
        if (tile == null || box.isEmpty() || !tile.isVisibleToUser()) {
            tileAt.setEmpty();
            return false;
        }
        openCover();
        if (!box.equals(tileAt)) {
            tileAt.set(box);
            tileSince = now;
        }
        return now - tileSince >= STEADY_MS;
    }

    private void tap(Rect box) {
        if (box.isEmpty()) return;
        var path = new Path();
        path.moveTo(box.exactCenterX(), box.exactCenterY());
        service.dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50)).build(), null, null);
    }

    /** The cover would take the touch itself, so it lets touches through from when the tile is first seen. */
    private void openCover() {
        if (cover == null || (coverParams.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) return;
        coverParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { service.getSystemService(WindowManager.class).updateViewLayout(cover, coverParams); }
        catch (RuntimeException gone) { }
    }

    /** Whether the phone answered the press with a question; it is only noted, never answered. */
    private boolean questionOpen() {
        try {
            for (AccessibilityWindowInfo window : service.getWindows()) {
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || root.getPackageName() == null) continue;
                String owner = root.getPackageName().toString();
                if (owner.equals(DeliveryService.MALPS) || owner.equals(service.getPackageName())) continue;
                for (String word : new String[]{"켜기", "확인", "취소"})
                    for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(word))
                        if (node.isVisibleToUser() && node.getText() != null && word.contentEquals(node.getText())) return true;
            }
        } catch (RuntimeException gone) { /* Only a note. */ }
        return false;
    }

    private static final class Best {
        AccessibilityNodeInfo node;
        int score = -1, nodes;
    }

    private AccessibilityNodeInfo findTile() {
        var best = new Best();
        for (AccessibilityWindowInfo window : service.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null || !SYSTEM_UI.contentEquals(root.getPackageName())) continue;
            search(root, best, 0);
        }
        if (best.node != null) {
            CharSequence kind = best.node.getClassName();
            String name = kind == null ? "?" : kind.toString();
            tileKind = name.substring(name.lastIndexOf('.') + 1) + " " + best.score;
        }
        return best.node;
    }

    /**
     * Samsung's tile can be an icon switch with a separate label that opens a detail page, so a
     * switch wins over a plain button, and a button over a label's clickable parent.
     */
    private static void search(AccessibilityNodeInfo node, Best best, int depth) {
        if (node == null || ++best.nodes > MAX_NODES || depth > 40) return;
        if (Reconnect.tileName(node.getContentDescription()) || Reconnect.tileName(node.getText())) {
            AccessibilityNodeInfo target = node;
            for (int up = 0; target != null && !target.isClickable() && up < 3; up++) target = target.getParent();
            if (target != null && target.isClickable()) {
                CharSequence kind = target.getClassName();
                int score = (target.isCheckable() || kind != null && kind.toString().endsWith("Switch") ? 8 : 0)
                        + (Reconnect.tileName(node.getContentDescription()) ? 4 : 0)
                        + (target.isVisibleToUser() ? 2 : 0) + (target == node ? 1 : 0);
                if (score > best.score) {
                    best.score = score;
                    best.node = target;
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) search(node.getChild(i), best, depth + 1);
    }

    // ---- cover ----

    /** Keeps the screen on and stray touches off the panel while 비행기 모드 is being switched. */
    private void showCover() {
        var box = new FrameLayout(service);
        box.setOnTouchListener((v, motion) -> true);
        var label = new TextView(service);
        label.setText("인터넷 다시 연결 중…\n전화와 인터넷이 잠깐 끊겨요");
        label.setTextSize(17);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(0xFFF9FAFB);
        label.setGravity(Gravity.CENTER);
        label.setPadding(dp(24), dp(18), dp(24), dp(18));
        var fill = new GradientDrawable();
        fill.setColor(0xF21F2933);
        fill.setCornerRadius(dp(16));
        label.setBackground(fill);
        var place = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        place.bottomMargin = dp(96);
        box.addView(label, place);
        var params = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT);
        try {
            service.getSystemService(WindowManager.class).addView(box, params);
            cover = box;
            coverParams = params;
        } catch (RuntimeException refused) {
            cover = null;
        }
    }

    private void removeCover() {
        var view = cover;
        cover = null;
        if (view != null) try { service.getSystemService(WindowManager.class).removeViewImmediate(view); } catch (RuntimeException gone) { }
    }

    /** The service is going away: nothing can be pressed any more. The next connection checks PENDING. */
    void disconnect() {
        run = null;
        main.removeCallbacksAndMessages(null);
        removeCover();
    }

    private void toast(String text) { Toast.makeText(service, text, Toast.LENGTH_LONG).show(); }
    private int dp(int value) { return Math.round(value * service.getResources().getDisplayMetrics().density); }
}
