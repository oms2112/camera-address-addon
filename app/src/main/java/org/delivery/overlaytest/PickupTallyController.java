package org.delivery.overlaytest;

import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * The 집하 banner on Smile Master's 집하완료 → 전산집하 screen. It reads the screen and Smile Master's own
 * confirm dialog and success toast; it never presses 전송, 예 or any other driver-app control.
 */
final class PickupTallyController {
    private static final int WHITE = 0xFFF9FAFB, MUTED = 0xFFC9CDD3,
            YELLOW = 0xFFFFD34E, MINT = 0xFF82F5B7, BUTTON = 0xFF41444A, NONE = 0xFFFFB38A;
    private static final int VISIBLE_ROWS = 3, ROW_DP = 42;
    private static final long READ_DELAY_MS = 120, POLL_MS = 700, QUIET_READ_MS = 1_000;

    private record Screen(Rect send, Rect dialog, int count, int listTop) {}

    private final DeliveryService service;
    private final PickupTallyStore store;
    private final WindowManager windows;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PickupTally.Send send = new PickupTally.Send();
    private final Runnable read = this::read;
    private Screen screen;
    private LinearLayout banner;
    private WindowManager.LayoutParams bannerParams;
    private String bannerState;
    private View question;
    private String questionState;

    PickupTallyController(DeliveryService service) {
        this.service = service;
        store = PickupTallyStore.get(service);
        windows = service.getSystemService(WindowManager.class);
    }

    void onEvent(AccessibilityEvent event) {
        if (!store.enabled() && !store.autoComputerTab()) {
            hide();
            return;
        }
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            CharSequence source = event.getClassName();
            if (source != null && "android.widget.Toast".contentEquals(source)
                    && PickupCompletionText.sentToast(TextUtils.join(" ", event.getText()))) onSent();
            return;
        }
        main.removeCallbacks(read);
        main.postDelayed(read, READ_DELAY_MS);
    }

    private long lastReadAt = -QUIET_READ_MS;

    /**
     * Called while Smile Master is in front. A list restored after an app restart or a screen unlock can
     * sit still without sending another event, so read it anyway when nothing has read it lately.
     */
    void ensureRead() {
        if (!store.enabled() && !store.autoComputerTab()) return;
        if (SystemClock.elapsedRealtime() - lastReadAt >= QUIET_READ_MS) read();
    }

    void hide() {
        main.removeCallbacks(read);
        screen = null;
        send.leave();
        removeQuestion();
        removeBanner();
    }

    private void read() {
        main.removeCallbacks(read);
        lastReadAt = SystemClock.elapsedRealtime();
        Screen next = readScreen();
        if (next != null && !store.enabled()) next = null;
        if (next == null) {
            if (screen != null) hide();
            return;
        }
        screen = next;
        send.observe(next.dialog() != null, next.count(), SystemClock.elapsedRealtime());
        render();
        main.postDelayed(read, POLL_MS);
    }

    private Screen readScreen() {
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException unavailable) { return null; }
        if (root == null) return null;
        try {
            CharSequence owner = root.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return null;
            Rect bounds = new Rect();
            root.getBoundsInScreen(bounds);
            // A window shrunk into the recent-apps or pop-up view is not the driver's working screen.
            if (bounds.width() < service.getResources().getDisplayMetrics().widthPixels * 9 / 10) return null;
            var found = new Found();
            try {
                walk(root, found, 0);
                autoComputerTab(found, bounds);
            } finally {
                if (found.computerTab != null) found.computerTab.recycle();
            }
            if (!found.computerPage()) {
                if (found.nodes > MAX_NODES) PickupCompletionProbe.note("집하 배너 · 화면 노드가 많아 전산집하 화면을 확인하지 못함");
                return null;
            }
            // 서비스 구분 alone marks 전산집하. Without 전송 read, the banner sits above the bottom bar.
            if (found.send == null) found.send = new Rect(bounds.left, bounds.bottom - dp(BOTTOM_BAR_DP), bounds.right, bounds.bottom);
            if (found.yes != null) found.dialog = dialogBox(root, found, bounds);
            int listTop = found.list != null ? found.list.top : found.send.top / 2;
            return new Screen(found.send, found.yes != null ? found.dialog : null,
                    found.yes != null ? found.count : -1, listTop);
        } catch (RuntimeException unavailable) {
            return null;
        } finally {
            root.recycle();
        }
    }

    private static final class Found {
        Rect send, yes, dialog, list, message;
        int count = -1, nodes;
        /** 일반집하 has loaded: its empty-list message or a waybill card is on screen. */
        boolean general, listLoaded;
        /** 서비스 구분 is shown on 전산집하 only, near the top, before any scanned row. */
        boolean serviceKind;
        boolean computerPage() { return send != null || serviceKind; }
        AccessibilityNodeInfo computerTab;
    }

    private static final int MAX_NODES = 3_000;
    /** Smile Master's bottom bar (문자 · 스캔 · 전체스캔취소 · 전송), measured on the field screen. */
    private static final int BOTTOM_BAR_DP = 64;

    private void walk(AccessibilityNodeInfo node, Found found, int depth) {
        if (node == null || ++found.nodes > MAX_NODES || depth > 40) return;
        String id = node.getViewIdResourceName();
        // A scanned row's view id is its waybill number; only its presence is used, never the number.
        if (id != null && WAYBILL_CARD.matcher(id.substring(id.indexOf('/') + 1).replaceFirst("_chk$", "")).matches()) {
            if (node.isVisibleToUser()) found.listLoaded = true;
            // A scanned row holds nothing the banner needs. Rows are skipped whole, or a long scan list
            // (50 rows and more) used up the node budget before 전송 below it was reached.
            return;
        }
        if (id != null) {
            switch (id.substring(id.indexOf('/') + 1)) {
                case "cmptTrsmBtnC" -> {
                    if (node.isVisibleToUser()) node.getBoundsInScreen(found.send = new Rect());
                }
                case "cmptTrsmYesBtn" -> {
                    if (node.isVisibleToUser()) {
                        node.getBoundsInScreen(found.yes = new Rect());
                    }
                }
                case "pop2Txt2" -> {
                    found.count = PickupCompletionText.confirmCount(node.getText());
                    node.getBoundsInScreen(found.message = new Rect());
                }
                case "cldl0301LstUl" -> node.getBoundsInScreen(found.list = new Rect());
                case "cmptTrsmBtnG" -> found.general |= node.isVisibleToUser();
                default -> { }
            }
        }
        CharSequence text = node.getText();
        if (!found.serviceKind && text != null && node.isVisibleToUser()
                && "서비스구분".equals(text.toString().replaceAll("[\\s\\p{Z}]+", ""))) found.serviceKind = true;
        if (found.computerTab == null && text != null && "전산집하".contentEquals(text.toString().trim())
                && node.isVisibleToUser()) found.computerTab = AccessibilityNodeInfo.obtain(node);
        if (text != null && node.isVisibleToUser()
                && (text.toString().replaceAll("\\s+", "").equals("조회된결과가없습니다.")
                    || WAYBILL_CARD.matcher(text.toString().trim()).matches())) found.listLoaded = true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { walk(child, found, depth + 1); } finally { child.recycle(); }
        }
    }

    /** Whether this visit to 집하완료 has already been moved (or left) on 일반집하. */
    private boolean autoTabUsed;
    /**
     * When 일반집하's list was first seen loaded. Load time depends on the data connection, so the tap
     * waits for 일반집하 to finish loading (a waybill card or "조회된 결과가 없습니다.") rather than for a
     * fixed time.
     */
    private long generalSeenAt;
    private static final long AUTO_TAB_DELAY_MS = 300;
    private static final java.util.regex.Pattern WAYBILL_CARD = java.util.regex.Pattern.compile("\\d{4}-?\\d{4}-?\\d{4}|\\d{10,13}");
    private final Runnable autoTabRead = this::read;

    /**
     * Moves 집하완료 from 일반집하 to 전산집하 once per visit. Only the tab is touched; if the driver
     * goes back to 일반집하 by hand, the visit is left alone until they leave 집하완료.
     */
    private void autoComputerTab(Found found, Rect window) {
        if (service.leavingPickup()) return;
        if (!found.computerPage() && !found.general) {
            autoTabUsed = false;
            generalSeenAt = 0;
            main.removeCallbacks(autoTabRead);
            return;
        }
        if (found.computerPage()) {
            autoTabUsed = true;
            generalSeenAt = 0;
            main.removeCallbacks(autoTabRead);
            return;
        }
        if (autoTabUsed || !store.autoComputerTab() || found.computerTab == null || !found.listLoaded) {
            generalSeenAt = 0;
            return;
        }
        Rect tab = new Rect();
        found.computerTab.getBoundsInScreen(tab);
        if (tab.isEmpty() || tab.top > window.top + window.height() / 3) return;
        long now = SystemClock.uptimeMillis();
        if (generalSeenAt == 0) generalSeenAt = now;
        long wait = AUTO_TAB_DELAY_MS - (now - generalSeenAt);
        if (wait > 0) {
            // Check again once the page has settled; a fresh read decides whether to tap.
            main.removeCallbacks(autoTabRead);
            main.postDelayed(autoTabRead, wait + 50);
            return;
        }
        autoTabUsed = true;
        if (clickable(found.computerTab)) return;
        var path = new android.graphics.Path();
        path.moveTo(tab.exactCenterX(), tab.exactCenterY());
        service.dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 50))
                .build(), null, null);
    }

    private static boolean clickable(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = AccessibilityNodeInfo.obtain(node);
        try {
            for (int depth = 0; current != null && depth < 4; depth++) {
                if (current.isClickable()) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                AccessibilityNodeInfo parent = current.getParent();
                current.recycle();
                current = parent;
            }
            return false;
        } catch (RuntimeException gone) {
            return false;
        } finally {
            if (current != null) current.recycle();
        }
    }

    /** Smile Master's dialog card: the smallest node holding both its message and its 예 button. */
    private Rect dialogBox(AccessibilityNodeInfo root, Found found, Rect window) {
        Rect fallback = new Rect(found.yes);
        if (found.message == null) return fallback;
        fallback.union(found.message);
        Rect[] best = {null};
        smallestContaining(root, fallback, window, best, new int[]{0}, 0);
        return best[0] != null ? best[0] : fallback;
    }

    private void smallestContaining(AccessibilityNodeInfo node, Rect inner, Rect window, Rect[] best, int[] count, int depth) {
        if (node == null || ++count[0] > 900 || depth > 40) return;
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (!r.contains(inner)) return;
        // The dimmed backdrop covers the whole window; the card is smaller.
        if (r.width() * r.height() < window.width() * window.height() * 7 / 10
                && (best[0] == null || r.width() * r.height() < best[0].width() * best[0].height())) best[0] = r;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { smallestContaining(child, inner, window, best, count, depth + 1); } finally { child.recycle(); }
        }
    }

    private void onSent() {
        var commit = send.sent(SystemClock.elapsedRealtime());
        if (commit == null) return;
        var list = store.businesses();
        var day = store.day(PickupTallyStore.today());
        String name = PickupTally.name(commit.key(), day, list);
        String key = commit.key();
        // A business deleted while selected is kept under its saved name.
        day.add(key, name, commit.count());
        store.save(day);
        Toast.makeText(service, name + " " + commit.count() + "건 저장 · 오늘 집하 " + day.total() + "건",
                Toast.LENGTH_SHORT).show();
        render();
    }

    private void render() {
        if (screen == null) return;
        var list = store.businesses();
        var day = store.day(PickupTallyStore.today());
        String selected = send.selected();
        if (selected != null && list.stream().noneMatch(b -> b.id().equals(selected))) send.forget(selected);
        if (send.asking() && screen.dialog() != null) showQuestion(screen.dialog(), screen.count());
        else removeQuestion();
        showBanner(list, day);
    }

    // ---- banner ----

    private void showBanner(List<PickupTally.Business> list, PickupTally.Day day) {
        int width = service.getResources().getDisplayMetrics().widthPixels;
        int bottom = screen.send().top - dp(6);
        int ceiling = Math.max(screen.listTop(), screen.dialog() != null ? screen.dialog().bottom + dp(6) : 0);
        int available = bottom - ceiling;
        if (available < dp(56)) {
            removeBanner();
            return;
        }
        var order = PickupTally.bannerOrder(list, day);
        boolean collapsed = store.collapsed();
        String state = collapsed + "|" + store.transparency() + "|" + send.selected() + "|" + send.choice() + "|" + available + "|"
                + order + "|" + day.counts + "|" + day.done + "|" + day.none;
        if (banner == null || !state.equals(bannerState)) {
            var view = buildBanner(list, order, day, collapsed, available);
            int height = measure(view, width - dp(16));
            var params = new WindowManager.LayoutParams(width - dp(16), height,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.LEFT | Gravity.TOP;
            params.x = dp(8);
            params.y = bottom - height;
            removeBanner();
            try {
                windows.addView(view, params);
            } catch (RuntimeException unavailable) {
                return;
            }
            banner = view;
            bannerParams = params;
            bannerState = state;
        } else {
            int y = bottom - bannerParams.height;
            if (bannerParams.y != y) {
                bannerParams.y = y;
                try { windows.updateViewLayout(banner, bannerParams); } catch (RuntimeException ignored) { }
            }
        }
    }

    private LinearLayout buildBanner(List<PickupTally.Business> list, List<PickupTally.Business> order,
                                     PickupTally.Day day, boolean collapsed, int available) {
        var root = column();
        root.setPadding(dp(10), 0, dp(6), dp(6));
        root.setBackground(shape(DeliveryProgressText.bannerBackground(store.transparency()), 14));
        root.setElevation(dp(3));

        var header = new LinearLayout(service);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(40));
        var heading = column();
        heading.setPadding(0, dp(4), 0, dp(4));
        var title = label(13, WHITE, true);
        title.setText("집하 · " + target(order));
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        heading.addView(title, new LinearLayout.LayoutParams(-1, -2));
        if (!list.isEmpty()) {
            int finished = 0;
            for (var b : list) if (day.isDone(b.id())) finished++;
            var progress = label(12, YELLOW, true);
            progress.setText("업체 " + finished + "곳 완료 · 남은 업체 " + (list.size() - finished) + "곳");
            progress.setSingleLine();
            heading.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        }
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        var total = label(12, MINT, true);
        total.setText("오늘 " + day.total() + "건");
        total.setPadding(dp(6), 0, dp(4), 0);
        header.addView(total, new LinearLayout.LayoutParams(-2, -2));
        var toggle = label(12, WHITE, true);
        toggle.setText(collapsed ? "펼치기" : "접기");
        toggle.setGravity(Gravity.CENTER);
        toggle.setMinWidth(dp(56));
        toggle.setMinHeight(dp(40));
        toggle.setContentDescription(collapsed ? "집하 업체 목록 펼치기" : "집하 업체 목록 접기");
        toggle.setOnClickListener(v -> { store.setCollapsed(!collapsed); render(); });
        header.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));
        if (collapsed) return root;

        var rows = column();
        if (order.isEmpty()) {
            var empty = label(13, MUTED, false);
            empty.setText("등록한 업체가 없어요. SM비서 → 집하 현황 → 업체 목록에서 추가하세요. "
                    + "선택 없이 전송하면 반품이나 기타 집하로 저장할지 물어봐요.");
            empty.setPadding(0, dp(2), dp(4), dp(4));
            rows.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            root.addView(rows, new LinearLayout.LayoutParams(-1, -2));
            return root;
        }
        for (var business : order)
            rows.addView(row(business, list.indexOf(business) + 1, day), new LinearLayout.LayoutParams(-1, dp(ROW_DP)));
        var scroll = new ScrollView(service);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        int natural = order.size() * dp(ROW_DP);
        // Three and a half rows: the cut row shows there is more to scroll.
        int cap = Math.min(dp(ROW_DP) * VISIBLE_ROWS + dp(ROW_DP) / 2, available - dp(60));
        int height = Math.max(Math.min(natural, cap), Math.min(natural, dp(ROW_DP)));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, height));
        return root;
    }

    private String target(List<PickupTally.Business> order) {
        String selected = send.selected();
        if (selected != null) for (var b : order) if (b.id().equals(selected)) return b.name() + " 선택됨";
        if (PickupTally.RETURN.equals(send.choice())) return "반품으로 저장";
        if (PickupTally.OTHER.equals(send.choice())) return "기타 집하로 저장";
        return "업체를 선택하세요";
    }

    private View row(PickupTally.Business business, int number, PickupTally.Day day) {
        var row = new LinearLayout(service);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean done = day.isDone(business.id());
        boolean chosen = business.id().equals(send.selected());
        int count = day.count(business.id());
        boolean none = done && day.isNone(business.id()) && count == 0;
        // Bright colours with a shadow stay readable when the background is made transparent.
        var name = label(13, none ? NONE : done ? MINT : chosen ? YELLOW : WHITE, true);
        String status = done ? (day.isNone(business.id()) && count == 0 ? " · 집하없음" : " · " + count + "건")
                : count > 0 ? " · " + count + "건" : "";
        name.setText((done ? "✓ " : chosen ? "▶ " : "") + number + ". " + business.name() + status);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (done) {
            row.addView(button("수정", false, () -> {
                var today = store.day(PickupTallyStore.today());
                today.reopen(business.id());
                store.save(today);
                render();
            }, business.name() + " 다시 열기"), buttonParams(52));
            return row;
        }
        var select = button(chosen ? "선택됨" : "선택", chosen, () -> { send.select(business.id()); render(); },
                business.name() + (chosen ? " 선택 해제" : " 선택"));
        select.setSelected(chosen);
        row.addView(select, buttonParams(56));
        row.addView(button("집하없음", false, () -> {
            var today = store.day(PickupTallyStore.today());
            today.markNone(business.id(), business.name());
            store.save(today);
            send.forget(business.id());
            render();
        }, business.name() + " 집하 없음으로 완료"), buttonParams(70));
        return row;
    }

    private LinearLayout.LayoutParams buttonParams(int widthDp) {
        var params = new LinearLayout.LayoutParams(dp(widthDp), dp(36));
        params.leftMargin = dp(4);
        return params;
    }

    // ---- question over Smile Master's confirm dialog ----

    private void showQuestion(Rect dialog, int count) {
        String state = dialog.toShortString() + "|" + count;
        if (question != null && state.equals(questionState)) return;
        removeQuestion();
        var root = column();
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(18), dp(14), dp(18), dp(14));
        root.setBackground(shape(0xFF1F2933, 14));
        root.setElevation(dp(6));
        // Touches on the card must not reach Smile Master's dialog below.
        root.setClickable(true);
        var title = label(19, WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setText("업체가 선택되지 않았습니다.\n어떤 건인가요?");
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));
        var detail = label(14, MUTED, false);
        detail.setGravity(Gravity.CENTER);
        detail.setText("스캔된 데이터 " + count + "건\n고른 뒤 스마일마스터의 '예'를 직접 눌러 주세요.");
        detail.setPadding(0, dp(8), 0, dp(14));
        root.addView(detail, new LinearLayout.LayoutParams(-1, -2));
        var buttons = new LinearLayout(service);
        buttons.addView(button(PickupTally.RETURN_NAME, true, () -> { send.choose(PickupTally.RETURN); render(); },
                "반품으로 저장"), weighted());
        buttons.addView(button(PickupTally.OTHER_NAME, true, () -> { send.choose(PickupTally.OTHER); render(); },
                "기타 집하로 저장"), weighted());
        buttons.addView(button("취소", false, () -> { send.dismiss(); render(); },
                "닫고 업체 선택하기"), weighted());
        root.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        var params = new WindowManager.LayoutParams(dialog.width(), dialog.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.LEFT | Gravity.TOP;
        params.x = dialog.left;
        params.y = dialog.top;
        try {
            windows.addView(root, params);
        } catch (RuntimeException unavailable) {
            return;
        }
        question = root;
        questionState = state;
    }

    private LinearLayout.LayoutParams weighted() {
        var params = new LinearLayout.LayoutParams(0, dp(56), 1);
        params.leftMargin = params.rightMargin = dp(3);
        return params;
    }

    private void removeQuestion() {
        if (question == null) return;
        try { windows.removeViewImmediate(question); } catch (RuntimeException ignored) { }
        question = null;
        questionState = null;
    }

    private void removeBanner() {
        if (banner == null) return;
        try { windows.removeViewImmediate(banner); } catch (RuntimeException ignored) { }
        banner = null;
        bannerParams = null;
        bannerState = null;
    }

    // ---- views ----

    private int measure(View view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return view.getMeasuredHeight();
    }

    private TextView button(String text, boolean primary, Runnable run, String description) {
        var view = label(12, primary ? 0xFF232524 : WHITE, true);
        if (primary) view.setShadowLayer(0, 0, 0, 0);
        view.setText(text);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine();
        view.setPadding(dp(4), 0, dp(4), 0);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), shape(primary ? YELLOW : BUTTON, 8), null));
        view.setContentDescription(description);
        view.setOnClickListener(v -> run.run());
        return view;
    }

    private TextView label(int size, int color, boolean bold) {
        var view = new TextView(service);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setShadowLayer(dp(2), 0, dp(1) / 2f, 0xB3000000);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private LinearLayout column() {
        var layout = new LinearLayout(service);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private GradientDrawable shape(int color, int radius) {
        var shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * service.getResources().getDisplayMetrics().density);
    }
}
