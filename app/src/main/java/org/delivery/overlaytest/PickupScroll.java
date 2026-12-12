package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import java.util.function.BooleanSupplier;
import org.delivery.overlaytest.PickupInputTest.Node;
import static android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD;

/** Scrolling mechanics only. Each caller identifies its own screen and scroll viewport. */
final class PickupScroll {
    private PickupScroll() {}

    static boolean forward(Node viewport) {
        return viewport.info.getActionList().contains(ACTION_SCROLL_FORWARD)
                && viewport.info.performAction(ACTION_SCROLL_FORWARD.getId());
    }

    static Rect bounds(Node node) {
        Rect result = new Rect();
        node.info.getBoundsInScreen(result);
        return result;
    }

    static boolean onScreen(Node target, Node viewport) {
        if (target == null || !target.info.isVisibleToUser()) return false;
        Rect area = bounds(viewport);
        Rect item = bounds(target);
        // Node bounds and the active form viewport use the same screen coordinate space;
        // a service resource's display metrics can use a different app-window size.
        return viewport.info.getWindowId() == target.info.getWindowId() && !area.isEmpty() && !item.isEmpty()
                && area.contains(item.centerX(), item.centerY());
    }

    private static Rect screen() {
        var service = DeliveryService.current;
        if (service == null) return null;
        var metrics = service.getResources().getDisplayMetrics();
        return new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);
    }

    static boolean swipeUp(Rect viewport, int windowId, Handler handler, BooleanSupplier stillSearching) {
        var service = DeliveryService.current;
        Rect screen = screen();
        Rect area = new Rect(viewport);
        if (service == null || screen == null || !area.intersect(screen)
                || area.height() < 96 * service.getResources().getDisplayMetrics().density) return false;
        Path path = new Path();
        path.moveTo(area.centerX(), area.top + area.height() * 0.78f);
        path.lineTo(area.centerX(), area.top + area.height() * 0.22f);
        var gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 330)).build();
        PickupFlowOverlay.passGestures(true);
        handler.postDelayed(() -> {
            var root = service.getRootInActiveWindow();
            try {
                if (!stillSearching.getAsBoolean() || root == null || root.getWindowId() != windowId
                        || !DeliveryService.MALPS.contentEquals(String.valueOf(root.getPackageName()))) {
                    PickupFlowOverlay.passGestures(false);
                    return;
                }
                var callback = new AccessibilityService.GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription completed) { PickupFlowOverlay.passGestures(false); }
                    @Override public void onCancelled(GestureDescription cancelled) { PickupFlowOverlay.passGestures(false); }
                };
                if (!service.dispatchGesture(gesture, callback, handler)) PickupFlowOverlay.passGestures(false);
            } catch (RuntimeException unavailable) {
                PickupFlowOverlay.passGestures(false);
            } finally {
                if (root != null) root.recycle();
            }
        }, 60);
        return true;
    }
}
