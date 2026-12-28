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
 * 바로가기 버튼: a small [<] at the right edge, on 배달완료 and 집하완료 only. Opened, so that a stray touch does
 * nothing, it shows one button that goes to the other of the
 * two through the main screen. It presses only the system Back, those two menu tiles and 예 on
 * Smile Master's "이동 하시겠습니까?" about unsent scans; 전송, 저장 and every other dialog stay with the driver. QuickMove holds the rules.
 */
final class QuickMoveController {
    static final String ENABLED = "quick_move_enabled";
    private static final String POSITION = "quick_move_y", TIMING = "quick_move_timing";
    private static final long READ_DELAY_MS = 150, QUIET_READ_MS = 1_000, MOVE_POLL_MS = 60,
            HIDE_GRACE_MS = 1_500, FOLD_MS = 5_000;
    private static final int MAX_NODES = 3_000;
    private static final int WHITE = 0xFFF9FAFB, FILL = 0xE61F2933;

    private final DeliveryService service;
    private final SharedPreferences settings;
    private final WindowManager windows;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable read = this::read, step = this::step, fold = this::fold;
    private LinearLayout bar;
    private WindowManager.LayoutParams barParams;
    private String barState;
    private View shield;
    private boolean readQueued, open;
    private QuickMove move;
    private String page = "";
    private long lastReadAt = -QUIET_READ_MS, lastPageAt;

    QuickMoveController(DeliveryService service) {
        this.service = service;
        settings = AddonState.preferences(service);
        windows = service.getSystemService(WindowManager.class);
    }

    private boolean enabled() { return settings.getBoolean(ENABLED, false); }

    static String status(SharedPreferences settings) {
        return "마지막 이동 · " + settings.getString(TIMING, "아직 없음");
    }

    /** During a move the other readers of the page pause: each reads all of it, on this same thread. */
    boolean moving() { return move != null; }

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
        main.removeCallbacks(fold);
        open = false;
        move = new QuickMove(target, SystemClock.elapsedRealtime());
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
            case ANSWER_LEAVE -> {
                if (!answerLeave()) {
                    finish("확인창을 누르지 못했어요. 예를 직접 눌러 주세요.");
                    return;
                }
            }
            case OPEN_TILE -> {
                if (!openTile(move.target())) {
                    finish("메인 화면에서 메뉴를 찾지 못했어요. 직접 눌러 주세요.");
                    return;
                }
            }
            case ARRIVED -> {
                page = move.target();
                boolean unsent = move.answered();
                settings.edit().putString(TIMING, move.timing(SystemClock.elapsedRealtime())).apply();
                finish(null);
                if (unsent) Toast.makeText(service, "전송 안 한 스캔이 " + (page.equals(QuickMove.DELIVERY) ? "집하완료" : "배달완료")
                        + "에 남아 있어요. 잊지 말고 전송해 주세요.", Toast.LENGTH_LONG).show();
                return;
            }
            case STOP_DIALOG -> {
                finish("확인창이 떠서 멈췄어요. 확인창을 먼저 처리해 주세요.");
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
                return dialogs && leaveAsked(root) ? QuickMove.View.LEAVE_QUESTION : QuickMove.View.DIALOG;
            var labels = new ArrayList<QuickMove.Label>();
            int[] nodes = {0};
            collect(root, labels, window.top + window.height() / 8, nodes, 0);
            // A title drawn after the cut would be missed, so a tree this large is not trusted.
            var view = nodes[0] > MAX_NODES ? QuickMove.View.UNREADABLE
                    : QuickMove.view(labels, window.left, window.top, window.right, window.bottom);
            // The header alone settles these; reading the whole main screen took most of a move.
            if (!dialogs || view.kind() == QuickMove.Kind.HOME || view.kind() == QuickMove.Kind.GUARDED
                    || move != null && view.title().equals(move.target())) return view;
            if (leaveAsked(root)) return QuickMove.View.LEAVE_QUESTION;
            return questionShown(root, new int[]{0}, 0) ? QuickMove.View.DIALOG : view;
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

    private static boolean leaveAsked(AccessibilityNodeInfo root) {
        var texts = new ArrayList<String>();
        texts(root, texts, new int[]{0}, 0);
        return QuickMove.leaveQuestion(texts);
    }

    private static void texts(AccessibilityNodeInfo node, List<String> out, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40 || parcelRow(node)) return;
        CharSequence text = node.getText();
        if (text != null && text.length() > 0 && text.length() < 200 && node.isVisibleToUser()) out.add(text.toString());
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { texts(child, out, nodes, depth + 1); } finally { child.recycle(); }
        }
    }

    /** Presses 예 on the leave question, read again from the same window it is pressed in. */
    private boolean answerLeave() {
        AccessibilityNodeInfo root = null;
        try {
            root = service.getRootInActiveWindow();
            if (root == null || root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())
                    || !leaveAsked(root)) return false;
            return pressYes(root, new int[]{0}, 0);
        } catch (RuntimeException gone) {
            return false;
        } finally {
            if (root != null) root.recycle();
        }
    }

    /** Never the 예 of the send box (cmptTrsmYesBtn), whatever else is on screen. */
    private static boolean pressYes(AccessibilityNodeInfo node, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40 || viewId(node).equals("cmptTrsmYesBtn")) return false;
        CharSequence text = node.getText();
        if (text != null && text.toString().trim().equals("예") && node.isVisibleToUser() && node.isClickable())
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (pressYes(child, nodes, depth + 1)) return true; } finally { child.recycle(); }
        }
        return false;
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

    /** Presses the 배달완료 or 집하완료 tile of the main screen, found by its menu id or its exact name. */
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
            return press(root, menuId, target, header, new int[]{0}, 0);
        } catch (RuntimeException gone) {
            return false;
        } finally {
            root.recycle();
        }
    }

    private static boolean press(AccessibilityNodeInfo node, String menuId, String name, int header, int[] nodes, int depth) {
        if (node == null || ++nodes[0] > MAX_NODES || depth > 40) return false;
        if (viewId(node).equals(menuId) && pressInside(node, 0)) return true;
        CharSequence text = node.getText();
        if (text != null && name.equals(QuickMove.clean(text.toString())) && node.isVisibleToUser()) {
            Rect box = new Rect();
            node.getBoundsInScreen(box);
            if (box.top >= header && pressOutside(node)) return true;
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
        String state = page + "|" + open + "|" + (move == null ? "" : move.target());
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
        var handle = new ImageView(service);
        handle.setImageResource(R.drawable.ui_chevron_right);
        handle.setImageTintList(ColorStateList.valueOf(WHITE));
        handle.setScaleType(ImageView.ScaleType.CENTER);
        handle.setScaleX(open ? 1 : -1);
        handle.setContentDescription(open ? "바로가기 접기" : "바로가기 펼치기, 위아래로 끌면 옮길 수 있어요");
        handle.setOnTouchListener(new Drag());
        handle.setOnClickListener(v -> {
            open = !open;
            main.removeCallbacks(fold);
            if (open) main.postDelayed(fold, FOLD_MS);
            render();
        });
        // Narrow while folded, so it covers little of the parcel list.
        bar.addView(handle, new LinearLayout.LayoutParams(dp(open ? 48 : 32), -1));
        if (!open) return;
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
        button.setContentDescription(name(target) + " 화면으로 이동");
        button.setOnClickListener(v -> start(target));
        bar.addView(button, new LinearLayout.LayoutParams(dp(64), -1));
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

    private void fold() {
        open = false;
        if (bar != null) render();
    }

    private void removeBar() {
        main.removeCallbacks(fold);
        open = false;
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
