package org.delivery.overlaytest;

import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows 착불등록 beside the title of Smile Master's 화물추적 or 배달 상세정보 page. Pressing it reads the page and keeps
 * the parcel in 착불 관리 when its 운임구분 is 착불. It only reads; it never acts on Smile Master.
 */
final class CodTrackController {
    private static final long READ_DELAY_MS = 150, POLL_MS = 800, QUIET_READ_MS = 1_000;
    private final DeliveryService service;
    private final CodStore store;
    private final WindowManager windows;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable read = this::read;
    private TextView button;
    /** 배달 상세정보 has its close button top right: the 착불등록 button goes on the left there. */
    private boolean titleOnLeft;
    private Rect shownAt;
    private boolean shownOnLeft;

    CodTrackController(DeliveryService service) {
        this.service = service;
        store = CodStore.get(service);
        windows = service.getSystemService(WindowManager.class);
    }

    void onEvent(AccessibilityEvent event) {
        if (!store.buttonEnabled()) {
            hide();
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return;
        main.removeCallbacks(read);
        main.postDelayed(read, READ_DELAY_MS);
    }

    private long lastReadAt = -QUIET_READ_MS;

    /**
     * Called while Smile Master is in front. A page that sits still sends no event, and one that keeps
     * changing (a fading scroll bar) keeps pushing the delayed read back: read anyway now and then.
     */
    void ensureRead() {
        if (store.buttonEnabled() && android.os.SystemClock.elapsedRealtime() - lastReadAt >= QUIET_READ_MS) read();
    }

    void hide() {
        main.removeCallbacks(read);
        removeButton();
    }

    private void read() {
        main.removeCallbacks(read);
        lastReadAt = android.os.SystemClock.elapsedRealtime();
        Rect title = store.buttonEnabled() ? titleRow() : null;
        if (title == null) {
            removeButton();
            return;
        }
        // Only a parcel whose 운임구분 reads 착불 gets the button.
        CodLedger.Parcel parcel = readParcel();
        if (parcel != null && parcel.cod()) show(title);
        else removeButton();
        // Fixed wording only: why a 화물추적 page got no button, never what the page says.
        PickupCompletionProbe.note(parcel == null ? "착불 버튼 · 화물추적 확인 · 받는사람·운송장·운임구분 중 미확인"
                : parcel.cod() ? (button != null ? "착불 버튼 · 표시" : "착불 버튼 · 착불 확인 · 표시 실패")
                : "착불 버튼 · 착불 아님 · 숨김");
        if (parcel == null) PickupCompletionProbe.keepScreen();
        main.postDelayed(read, POLL_MS);
    }

    private AccessibilityNodeInfo malpsRoot() {
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException unavailable) { return null; }
        if (root == null) return null;
        CharSequence owner = root.getPackageName();
        Rect bounds = new Rect();
        root.getBoundsInScreen(bounds);
        if (owner == null || !DeliveryService.MALPS.contentEquals(owner)
                || bounds.width() < service.getResources().getDisplayMetrics().widthPixels * 9 / 10) {
            root.recycle();
            return null;
        }
        return root;
    }

    /** The bounds of the visible 화물추적 or 배달 상세정보 page title, or null on any other page. */
    private Rect titleRow() {
        AccessibilityNodeInfo root = malpsRoot();
        if (root == null) return null;
        try {
            int limit = service.getResources().getDisplayMetrics().heightPixels / 8;
            return findTitle(root, limit, new int[]{0}, 0);
        } catch (RuntimeException gone) {
            return null;
        } finally {
            root.recycle();
        }
    }

    private Rect findTitle(AccessibilityNodeInfo node, int limit, int[] count, int depth) {
        if (node == null || ++count[0] > 900 || depth > 40) return null;
        CharSequence text = node.getText();
        if (text != null && node.isVisibleToUser()) {
            String title = text.toString().trim();
            if (title.equals("화물추적") || title.equals("배달 상세정보")) {
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                if (r.top < limit && !r.isEmpty()) {
                    titleOnLeft = title.equals("배달 상세정보");
                    return r;
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try {
                Rect found = findTitle(child, limit, count, depth + 1);
                if (found != null) return found;
            } finally {
                child.recycle();
            }
        }
        return null;
    }

    private void show(Rect title) {
        if (button != null && title.equals(shownAt) && titleOnLeft == shownOnLeft) return;
        removeButton();
        var view = new TextView(service);
        view.setText("착불등록");
        view.setTextSize(14);
        view.setTypeface(null, Typeface.BOLD);
        view.setTextColor(0xFFFFFFFF);
        view.setGravity(Gravity.CENTER);
        var fill = new GradientDrawable();
        fill.setColor(0xFF1F2933);
        fill.setCornerRadius(dp(22));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), fill, null));
        view.setElevation(dp(4));
        view.setContentDescription("착불등록, 이 화물을 착불 관리에 등록");
        view.setOnClickListener(v -> register());
        int width = dp(96), height = dp(44);
        var params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.LEFT | Gravity.TOP;
        params.x = titleOnLeft ? dp(10) : service.getResources().getDisplayMetrics().widthPixels - width - dp(10);
        params.y = Math.max(0, title.centerY() - height / 2);
        try {
            windows.addView(view, params);
            button = view;
            shownAt = new Rect(title);
            shownOnLeft = titleOnLeft;
        } catch (RuntimeException refused) {
            button = null;
        }
    }

    private void removeButton() {
        if (button == null) return;
        try { windows.removeViewImmediate(button); } catch (RuntimeException gone) { }
        button = null;
        shownAt = null;
    }

    private void register() {
        CodLedger.Parcel parcel = readParcel();
        if (parcel == null) {
            toast("화물 정보를 읽지 못했어요. 화면이 다 열린 뒤 다시 눌러 주세요.");
            return;
        }
        if (!parcel.cod()) {
            toast("착불 건이 아니에요 (운임구분: " + parcel.fareType() + ")");
            return;
        }
        var list = store.entries();
        if (CodLedger.registered(list, parcel.waybill())) {
            toast("이미 등록되어 있습니다.");
            return;
        }
        store.save(CodLedger.register(list, CodLedger.Entry.of(parcel, CodStore.today())));
        toast("착불 등록 · " + parcel.name() + " " + CodLedger.won(parcel.fare()));
    }

    private CodLedger.Parcel readParcel() {
        AccessibilityNodeInfo root = malpsRoot();
        if (root == null) return null;
        try {
            var items = new ArrayList<CodLedger.Item>();
            collect(root, items, new int[]{0}, 0);
            return CodLedger.parse(items);
        } catch (RuntimeException gone) {
            return null;
        } finally {
            root.recycle();
        }
    }

    private static void collect(AccessibilityNodeInfo node, List<CodLedger.Item> out, int[] count, int depth) {
        if (node == null || ++count[0] > 2500 || depth > 50) return;
        CharSequence text = node.getText();
        if (text == null || text.length() == 0) text = node.getContentDescription();
        if (text != null && text.length() > 0) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            out.add(new CodLedger.Item(text.toString(), r.left, r.top, r.right, r.bottom));
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { collect(child, out, count, depth + 1); } finally { child.recycle(); }
        }
    }

    private void toast(String text) {
        Toast.makeText(service, text, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * service.getResources().getDisplayMetrics().density);
    }
}
