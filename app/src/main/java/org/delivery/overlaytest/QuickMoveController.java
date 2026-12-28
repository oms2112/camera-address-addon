package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 바로가기 버튼: one small button at the right edge, on 배달완료 and 집하완료 only, that goes to the other of the
 * two through the main screen. It presses only the system Back, those two menu tiles and, to leave
 * 집하완료 with scans waiting, its 일반집하 tab; 전송, 저장 and
 * every dialog stay with the driver. QuickMove holds the rules.
 */
final class QuickMoveController {
    static final String ENABLED = "quick_move_enabled";
    private static final String POSITION = "quick_move_y";
    private static final long READ_DELAY_MS = 150, QUIET_READ_MS = 1_000, MOVE_POLL_MS = 120,
            HIDE_GRACE_MS = 1_500;
    private static final int MAX_NODES = 3_000;
    private static final int WHITE = 0xFFF9FAFB, FILL = 0xE61F2933;

    private final DeliveryService service;
    private final SharedPreferences settings;
    private final WindowManager windows;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable read = this::read, step = this::step;
    private LinearLayout bar;
    private WindowManager.LayoutParams barParams;
    private String barState;
    private View shield;
    private boolean readQueued;
    private QuickMove move;
    /** Scans waiting on 전산집하: as last read, and as left behind by this move. A count only. */
    private int tabUnsent, unsent;
    private String page = "";
    private long lastReadAt = -QUIET_READ_MS, lastPageAt;

    QuickMoveController(DeliveryService service) {
        this.service = service;
        settings = AddonState.preferences(service);
        windows = service.getSystemService(WindowManager.class);
    }

    private boolean enabled() { return settings.getBoolean(ENABLED, false); }

    void onEvent(AccessibilityEvent event) {
        if (!enabled()) {
            hide();
            return;
        }
        if (move != null || event.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return;
        // Not pushed back by later events: a page that keeps changing is still read.
        if (readQueued) return;
        readQueued = true;
        main.postDelayed(read, READ_DELAY_MS);
    }

    /** Called while Smile Master is in front, for a page that sits still and sends no event. */
    void ensureRead() {
        if (!enabled()) hide();
        else if (move == null && SystemClock.elapsedRealtime() - lastReadAt >= QUIET_READ_MS) read();
    }

    void hide() {
        main.removeCallbacks(read);
        readQueued = false;
        endMove();
        removeBar();
    }

    private void read() {
        main.removeCallbacks(read);
        readQueued = false;
        if (move != null) return;
        long now = SystemClock.elapsedRealtime();
        lastReadAt = now;
        QuickMove.View view = look(false);
        if (view.kind() == QuickMove.Kind.PAGE && QuickMove.other(view.title()) != null) {
            page = view.title();
            lastPageAt = now;
            render();
        } else if (view.kind() != QuickMove.Kind.DIALOG && view.kind() != QuickMove.Kind.UNREADABLE
                || now - lastPageAt >= HIDE_GRACE_MS) removeBar();
    }

    // ---- moving ----

    private void start(String target) {
        if (move != null || target == null) return;
        move = new QuickMove(target, SystemClock.elapsedRealtime());
        unsent = 0;
        render();
        showShield();
        step();
    }

    private void step() {
        main.removeCallbacks(step);
        if (move == null) return;
        if (!enabled() || PickupFlow.active() || PickupBatchFlow.active()) {
            hide();
            return;
        }
        // The read and the press happen in one go, so a press always belongs to the page just read.
        switch (move.next(look(true), SystemClock.elapsedRealtime())) {
            case WAIT -> { }
            case BACK -> {
                if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
                    finish("이동하지 못했어요. 직접 이동해 주세요.");
                    return;
                }
            }
            case GENERAL_TAB -> {
                unsent = tabUnsent;
                pressGeneralTab();
            }
            case OPEN_TILE -> {
                if (!openTile(move.target())) {
                    finish("메인 화면에서 메뉴를 찾지 못했어요. 직접 눌러 주세요.");
                    return;
                }
            }
            case ARRIVED -> {
                page = move.target();
                int left = unsent;
                finish(null);
                if (left > 0) Toast.makeText(service, "전송 안 한 집하 스캔 " + left + "건이 남아 있어요. 잊지 말고 전송해 주세요.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            case STOP_DIALOG -> {
                finish("스마일 마스터 확인창이 떠서 멈췄어요. 취소를 누르고 스캔을 전송한 뒤 이동해 주세요.");
                return;
            }
            case STOP_GUARDED -> {
                finish("이 화면을 먼저 마무리한 뒤 다시 눌러 주세요.");
                return;
            }
            case STOP_STUCK -> {
                finish("화면이 넘어가지 않아 멈췄어요. 직접 이동해 주세요.");
                return;
            }
        }
        main.postDelayed(step, MOVE_POLL_MS);
    }

    /** While leaving 집하완료, 일반집하 must not be turned back to 전산집하 by the automatic tab. */
    boolean leavingPickup() { return move != null && !QuickMove.PICKUP.equals(move.target()); }

    private void finish(String message) {
        endMove();
        // Where the move ended is not known here unless it arrived; the next read shows the button again.
        if (message == null) {
            lastPageAt = SystemClock.elapsedRealtime();
            render();
        } else removeBar();
        read();
        if (message != null) Toast.makeText(service, message, Toast.LENGTH_LONG).show();
    }

    private void endMove() {
        main.removeCallbacks(step);
        move = null;
        var view = shield;
        shield = null;
        if (view != null) try { windows.removeViewImmediate(view); } catch (RuntimeException gone) { }
    }

    // ---- reading Smile Master ----

    /** Only page titles are used; nothing read here is kept or logged. */
    private QuickMove.View look(boolean dialogs) {
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException unavailable) { return QuickMove.View.UNREADABLE; }
        if (root == null) return QuickMove.View.UNREADABLE;
        try {
            CharSequence owner = root.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return QuickMove.View.UNREADABLE;
            Rect window = new Rect();
            root.getBoundsInScreen(window);
            var screen = service.getResources().getDisplayMetrics();
            if (window.width() < screen.widthPixels * 9 / 10 || window.height() < screen.heightPixels / 2)
                return QuickMove.View.DIALOG;
            if (dialogs && questionShown(root, new int[]{0}, 0)) return QuickMove.View.DIALOG;
            var labels = new ArrayList<QuickMove.Label>();
            int[] nodes = {0};
            collect(root, labels, window.top + window.height() / 8, nodes, 0);
            // A title drawn after the cut would be missed, so a tree this large is not trusted.
            if (nodes[0] > MAX_NODES) return QuickMove.View.UNREADABLE;
            var view = QuickMove.view(labels, window.left, window.top, window.right, window.bottom);
            if (!dialogs || view.kind() != QuickMove.Kind.PAGE || !view.title().equals(QuickMove.PICKUP)) return view;
            int waiting = computerTabBadge(root, new int[]{0}, 0);
            if (waiting < 0) return view;
            tabUnsent = waiting;
            return view.onComputerTab();
        } catch (RuntimeException gone) {
            return QuickMove.View.UNREADABLE;
        } finally {
            root.recycle();
        }
    }

    /** Texts of the header row. Anything that starts below it is skipped whole, however long the list is. */
    private static void collect(AccessibilityNodeInfo node, List<QuickMove.Label> out, int limit, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40) return;
        Rect box = new Rect();
        node.getBoundsInScreen(box);
        if (box.top >= limit || parcelRow(node)) return;
        CharSequence text = node.getText();
        if (text == null || text.length() == 0) text = node.getContentDescription();
        if (text != null && text.length() > 0 && node.isVisibleToUser())
            out.add(new QuickMove.Label(text.toString(), box.left, box.top, box.right, box.bottom));
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { collect(child, out, limit, nodes, depth + 1); } finally { child.recycle(); }
        }
    }

    /** The number on 전산집하's 전송 button, or -1 when that tab is not the one shown. */
    private static int computerTabBadge(AccessibilityNodeInfo node, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40 || parcelRow(node)) return -1;
        if (viewId(node).equals("cmptTrsmBtnC")) {
            if (!node.isVisibleToUser()) return -1;
            int badge = QuickMove.badge(node.getText());
            for (int i = 0; badge == 0 && i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;
                try { if (child.isVisibleToUser()) badge = QuickMove.badge(child.getText()); } finally { child.recycle(); }
            }
            return badge;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                int badge = computerTabBadge(child, nodes, depth + 1);
                if (badge >= 0) return badge;
            } finally { child.recycle(); }
        }
        return -1;
    }

    /** Shows the other tab of 집하완료; it changes what is listed and cancels no scan. */
    private void pressGeneralTab() {
        AccessibilityNodeInfo root = null;
        try {
            root = service.getRootInActiveWindow();
            if (root == null || root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) return;
            Rect window = new Rect();
            root.getBoundsInScreen(window);
            press(root, null, "일반집하", window.top, new int[]{0}, 0);
        } catch (RuntimeException gone) {
            // The move goes on with a plain Back.
        } finally {
            if (root != null) root.recycle();
        }
    }

    /** Smile Master's own question boxes are drawn inside the page. */
    private static boolean questionShown(AccessibilityNodeInfo node, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40 || parcelRow(node)) return false;
        String id = viewId(node);
        if ((id.equals("cmptTrsmYesBtn") || id.equals("pop2Txt2") || id.equals("popPhoneTxt"))
                && node.isVisibleToUser()) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (questionShown(child, nodes, depth + 1)) return true; } finally { child.recycle(); }
        }
        return false;
    }

    /** The parcel list, or one row of it: a row's view id is its waybill number, used only for its shape. */
    private static boolean parcelRow(AccessibilityNodeInfo node) {
        String id = viewId(node);
        return id.equals("cldl0301LstUl") || id.equals("cldl0401LstUl") || ROW.matcher(id).matches();
    }

    private static final java.util.regex.Pattern ROW =
            java.util.regex.Pattern.compile("(?:\\d{4}-?\\d{4}-?\\d{4}|\\d{10,13})(?:_chk)?");

    private static String viewId(AccessibilityNodeInfo node) {
        String id = node.getViewIdResourceName();
        return id == null ? "" : id.substring(id.indexOf('/') + 1);
    }

    /** Presses the 배달완료 or 집하완료 tile of the main screen: by its menu id, else by its exact name. */
    private boolean openTile(String target) {
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException unavailable) { return false; }
        if (root == null) return false;
        try {
            CharSequence owner = root.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return false;
            Rect window = new Rect();
            root.getBoundsInScreen(window);
            int header = window.top + window.height() / 8;
            String menuId = target.equals(QuickMove.PICKUP) ? "CLDL0301" : "CLDL0401";
            return press(root, menuId, null, header, new int[]{0}, 0) || press(root, null, target, header, new int[]{0}, 0);
        } catch (RuntimeException gone) {
            return false;
        } finally {
            root.recycle();
        }
    }

    private static boolean press(AccessibilityNodeInfo node, String menuId, String name, int header, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40) return false;
        if (menuId != null) {
            if (viewId(node).equals(menuId)) return pressInside(node, 0);
        } else {
            Rect box = new Rect();
            node.getBoundsInScreen(box);
            CharSequence text = node.getText();
            if (text != null && box.top >= header && name.equals(QuickMove.clean(text.toString())) && pressOutside(node)) return true;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (press(child, menuId, name, header, nodes, depth + 1)) return true; } finally { child.recycle(); }
        }
        return false;
    }

    private static boolean pressInside(AccessibilityNodeInfo node, int depth) {
        if (node.isClickable()) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        for (int i = 0; depth < 3 && i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (pressInside(child, depth + 1)) return true; } finally { child.recycle(); }
        }
        return false;
    }

    private static boolean pressOutside(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = AccessibilityNodeInfo.obtain(node);
        try {
            for (int depth = 0; current != null && depth < 3; depth++) {
                if (current.isClickable()) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                AccessibilityNodeInfo parent = current.getParent();
                current.recycle();
                current = parent;
            }
            return false;
        } finally {
            if (current != null) current.recycle();
        }
    }

    // ---- the button ----

    private void render() {
        if (!enabled()) return;
        String state = page + "|" + (move == null ? "" : move.target());
        if (bar != null && state.equals(barState)) return;
        if (bar == null) {
            var view = new LinearLayout(service);
            view.setGravity(Gravity.CENTER_VERTICAL);
            var fill = new GradientDrawable();
            fill.setColor(FILL);
            float r = dp(14);
            fill.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
            view.setBackground(fill);
            view.setElevation(dp(4));
            var params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, dp(56),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.RIGHT | Gravity.TOP;
            params.y = place(settings.getFloat(POSITION, 0.38f));
            try { windows.addView(view, params); } catch (RuntimeException refused) { return; }
            bar = view;
            barParams = params;
        }
        barState = state;
        bar.removeAllViews();
        if (move != null) {
            bar.addView(text(name(move.target()) + "로 이동 중…", WHITE), new LinearLayout.LayoutParams(-2, -1));
            return;
        }
        String target = QuickMove.other(page);
        var button = new LinearLayout(service);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, new ColorDrawable(0xFFFFFFFF)));
        var icon = new ImageView(service);
        icon.setImageResource(R.drawable.ui_arrow_swap);
        icon.setImageTintList(ColorStateList.valueOf(WHITE));
        button.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        var label = text(name(target).substring(0, 2), WHITE);
        label.setTextSize(13);
        label.setPadding(0, 0, 0, 0);
        button.addView(label, new LinearLayout.LayoutParams(-2, -2));
        button.setContentDescription(name(target) + " 화면으로 이동, 위아래로 끌면 옮길 수 있어요");
        button.setOnTouchListener(new Drag());
        button.setOnClickListener(v -> start(target));
        bar.addView(button, new LinearLayout.LayoutParams(dp(48), -1));
    }

    private static String name(String target) {
        return target.equals(QuickMove.DELIVERY) ? "배송완료" : target;
    }

    private TextView text(String value, int color) {
        var view = new TextView(service);
        view.setText(value);
        view.setTextSize(15);
        view.setTypeface(null, Typeface.BOLD);
        view.setTextColor(color);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), 0, dp(14), 0);
        return view;
    }

    /** Swallows touches during a move, so no second page is opened by an impatient tap. */
    private void showShield() {
        var view = new View(service);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setOnTouchListener((v, motion) -> true);
        var params = new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) params.setFitInsetsTypes(0);
        try {
            windows.addView(view, params);
            shield = view;
        } catch (RuntimeException refused) {
            shield = null;
        }
    }

    private void removeBar() {
        var view = bar;
        bar = null;
        barState = null;
        if (view != null) try { windows.removeViewImmediate(view); } catch (RuntimeException gone) { }
    }

    private int place(float share) {
        int height = service.getResources().getDisplayMetrics().heightPixels;
        return Math.max(dp(96), Math.min(height - dp(160), Math.round(height * share)));
    }

    /** Up and down only; a short touch is still a tap. */
    private final class Drag implements View.OnTouchListener {
        private float from;
        private int startY;
        private boolean dragging;

        @Override public boolean onTouch(View view, MotionEvent event) {
            if (bar == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    from = event.getRawY();
                    startY = barParams.y;
                    dragging = false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float moved = event.getRawY() - from;
                    if (!dragging && Math.abs(moved) < ViewConfiguration.get(service).getScaledTouchSlop()) return false;
                    if (!dragging) {
                        dragging = true;
                        view.setPressed(false);
                        view.cancelLongPress();
                    }
                    float height = service.getResources().getDisplayMetrics().heightPixels;
                    barParams.y = place((startY + moved) / height);
                    try { windows.updateViewLayout(bar, barParams); } catch (RuntimeException gone) { }
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return false;
                    dragging = false;
                    settings.edit().putFloat(POSITION, barParams.y
                            / (float) service.getResources().getDisplayMetrics().heightPixels).apply();
                    return true;
                }
                default -> { }
            }
            return dragging;
        }
    }

    private int dp(int value) {
        return Math.round(value * service.getResources().getDisplayMetrics().density);
    }
}
