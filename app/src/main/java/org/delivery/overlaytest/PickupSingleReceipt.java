package org.delivery.overlaytest;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.UUID;

/** Observe a single manually submitted form. Never clicks, retries or dismisses a dialog. */
final class PickupSingleReceipt {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable CHECK = PickupSingleReceipt::check;
    private static PickupBatchFlow.Entry entry;
    private static String[] addresses;
    private static long started, clicked;
    private static int formWindow;
    private static String actualFare;

    static void arm(PickupInputTest.Node form, PickupFlow.Draft draft, String[] expectedAddresses) {
        clear();
        var snapshot = PickupBatchForm.read(form);
        if (snapshot == null || expectedAddresses == null || snapshot.consent().info.isChecked()) return;
        entry = new PickupBatchFlow.Entry(UUID.randomUUID().toString(), draft);
        addresses = expectedAddresses.clone();
        formWindow = form.info.getWindowId();
        started = SystemClock.uptimeMillis();
        MAIN.postDelayed(CHECK, 180_000);
    }

    static void clear() {
        MAIN.removeCallbacks(CHECK);
        entry = null;
        addresses = null;
        actualFare = null;
        started = clicked = 0;
    }

    static void onEvent(AccessibilityEvent event) {
        if (entry == null || clicked != 0 || event.getEventTime() < started
                || event.getEventTime() - started >= 180_000
                || event.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED
                || event.getWindowId() != formWindow
                || !DeliveryService.MALPS.contentEquals(String.valueOf(event.getPackageName()))) return;
        var source = event.getSource();
        try {
            if (source == null || !source.isEnabled() || !source.isVisibleToUser() || !source.isClickable()
                    || !"android.widget.Button".contentEquals(String.valueOf(source.getClassName()))
                    || !"접수".equals(String.valueOf(source.getText()).trim())) return;
            captureClick(source);
        } finally {
            if (source != null) source.recycle();
        }
    }

    private static void captureClick(AccessibilityNodeInfo source) {
        var service = DeliveryService.current;
        if (service == null) { clear(); return; }
        // The click may already have opened a new active window. Retain the button's
        // own window hierarchy for final verification instead of trusting the popup.
        var root = AccessibilityNodeInfo.obtain(source);
        var nodes = new ArrayList<AccessibilityNodeInfo>();
        try {
            for (int depth = 0; depth < 40; depth++) {
                var parent = root.getParent();
                if (parent == null) break;
                root.recycle();
                root = parent;
            }
            if (root.getWindowId() != formWindow
                    || !DeliveryService.MALPS.contentEquals(String.valueOf(root.getPackageName()))) { clear(); return; }
            var form = PickupFlow.personalForm(PickupInputTest.read(root, nodes, 0));
            var snapshot = PickupBatchForm.read(form);
            if (snapshot == null || !snapshot.consent().info.isChecked()
                    || !PickupFlow.verify(form, entry.draft(), addresses, false)) { clear(); return; }
            actualFare = PickupBatchForm.displayedFare(form);
            if (actualFare.isEmpty()) { clear(); return; }
            clicked = SystemClock.uptimeMillis();
            MAIN.removeCallbacks(CHECK);
            MAIN.post(CHECK);
        } catch (RuntimeException unavailable) { clear(); }
        finally {
            for (var node : nodes) node.recycle();
            if (root != null) root.recycle();
        }
    }

    private static void check() {
        if (entry == null || clicked == 0 || SystemClock.uptimeMillis() - clicked >= 20_000) { clear(); return; }
        var service = DeliveryService.current;
        if (service == null || PickupBatchFlow.active() || PickupFlow.active()) { clear(); return; }
        var root = service.getRootInActiveWindow();
        var nodes = new ArrayList<AccessibilityNodeInfo>();
        try {
            if (root != null && DeliveryService.MALPS.contentEquals(String.valueOf(root.getPackageName()))
                    && PickupBatchForm.successButton(PickupInputTest.read(root, nodes, 0)) != null) {
                var receipt = entry;
                String fare = actualFare;
                clear();
                PickupBatchHistory.append(service, receipt, fare);
                return;
            }
        } catch (Exception unavailable) { clear(); return; }
        finally {
            for (var node : nodes) node.recycle();
            if (root != null) root.recycle();
        }
        MAIN.postDelayed(CHECK, 150);
    }

    private PickupSingleReceipt() {}
}
