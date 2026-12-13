package org.delivery.overlaytest;

import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Read-only adapter for Smiles Master's already active accessibility window. */
final class DeliveryProgressController {
    private final DeliveryService service;
    private final DeliveryProgressBanner banner;
    private final DeliveryProgressStore store;
    private final DeliveryProgress.Watch watch = new DeliveryProgress.Watch();
    private LocalDate date;
    private int currentWindow = -1;
    private long sampledAt = -1, evidenceAt;
    private boolean deliveryPage;
    private DeliveryProgressReader.Reconciliation evidence;

    DeliveryProgressController(DeliveryService service) {
        this.service = service;
        banner = new DeliveryProgressBanner(service);
        store = DeliveryProgressStore.get(service);
    }

    void leave() {
        deliveryHidden();
        currentWindow = -1;
        sampledAt = -1;
        evidence = null;
    }

    private void deliveryHidden() {
        watch.suspend();
        banner.leaveScreen();
        deliveryPage = false;
    }

    void checkWindowCoverage() {
        if (deliveryPage && coveredByActiveWindow()) leave();
    }

    /** A system shade can take focus before Android switches the reported active root.
     * Read window geometry and focus only, never the covering window's accessibility content. */
    private boolean coveredByActiveWindow() {
        var windows = service.getWindows();
        try {
            AccessibilityWindowInfo route = null;
            for (var window : windows) {
                if (window.getId() == currentWindow) { route = window; break; }
            }
            // The active delivery root can be available while the window list is between updates.
            // Absence from that list alone does not establish that something is covering it.
            if (route == null) return false;
            var bounds = windowBounds(route);
            for (var window : windows) {
                if (window.getLayer() <= route.getLayer()) continue;
                int type = window.getType();
                // A full-size inactive system window can exist behind a collapsed shade.
                // Require a foreground signal as well as overlap before hiding the banner.
                if ((type == AccessibilityWindowInfo.TYPE_SYSTEM || type == AccessibilityWindowInfo.TYPE_APPLICATION)
                        && DeliveryProgressPlacement.isForegroundCover(bounds, windowBounds(window),
                        window.isActive(), window.isFocused())) return true;
            }
            return false;
        } finally {
            for (var window : windows) window.recycle();
        }
    }

    private static DeliveryProgressReader.Box windowBounds(AccessibilityWindowInfo window) {
        var bounds = new Rect();
        window.getBoundsInScreen(bounds);
        return new DeliveryProgressReader.Box(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    void observe(AccessibilityNodeInfo root, boolean definitelyNotDelivery) {
        long uptime = SystemClock.elapsedRealtime(), now = System.currentTimeMillis();
        LocalDate today = DeliveryProgress.date(now);
        if (root.getWindowId() != currentWindow || !today.equals(date)) {
            leave();
            currentWindow = root.getWindowId();
            date = today;
        }
        if (deliveryPage && definitelyNotDelivery) deliveryHidden();
        if (sampledAt >= 0 && uptime - sampledAt < 300) return;
        sampledAt = uptime;
        try {
            if (coveredByActiveWindow()) { leave(); return; }
            var viewport = viewport();
            var reader = new Tree(viewport);
            var tree = reader.read(root, 0);
            if (tree == null) { deliveryHidden(); evidence = null; return; }
            var day = store.today(now);
            observeReconciliation(day, DeliveryProgressReader.reconciliation(tree), uptime);
            if (definitelyNotDelivery || !hasDeliveryHeading(tree, viewport)) {
                deliveryHidden();
                return;
            }
            deliveryPage = true;
            var reading = DeliveryProgressReader.read(tree, viewport);
            var keys = new LinkedHashMap<String, DeliveryProgress.Zone>();
            String selectedKey = null, selectedName = "", schedule = "";
            int selections = 0;
            for (var card : reading.cards()) {
                String key = store.token(today, card.name(), card.schedule());
                if (key == null || keys.put(key, new DeliveryProgress.Zone(card.remaining(), card.initial())) != null) {
                    deliveryHidden();
                    return;
                }
                if (card.selected()) { selections++; selectedKey = key; selectedName = card.name(); schedule = card.schedule(); }
            }
            var sample = new DeliveryProgress.Sample(keys, reading.allZones() && !reader.missingNodes, reading.explicitZero());
            var result = watch.observe(day, sample, now, uptime);
            if (result.changed()) store.save(day);
            if (!result.stable()) {
                if (reading.cards().isEmpty()) {
                    if (reading.headerBottom() < 0) banner.hide();
                    else banner.show(DeliveryProgressText.unreadable(day.paused()),
                            viewport, reading.headerBottom(), reading.controlsTop());
                }
                else banner.show(DeliveryProgressText.checking(day, sample, now),
                        viewport, reading.headerBottom(), reading.controlsTop());
                return;
            }
            var data = DeliveryProgressText.banner(day, result.sample(), selections == 1 ? day.zone(selectedKey) : null,
                    selectedName, schedule, now);
            banner.show(data, viewport, reading.headerBottom(), reading.controlsTop());
        } catch (RuntimeException unavailable) {
            // A display-only feature must not interrupt the existing delivery/scan flow.
            deliveryHidden();
            evidence = null;
        }
    }

    private void observeReconciliation(DeliveryProgress.Day day, DeliveryProgressReader.Reconciliation current, long uptime) {
        if (current.departed() == null && current.matchedWithoutDeparture() == null) { evidence = null; return; }
        if (!current.equals(evidence)) { evidence = current; evidenceAt = uptime; return; }
        if (uptime - evidenceAt >= 350 && day.reconcile(current.departed(), current.matchedWithoutDeparture())) store.save(day);
    }

    private static boolean hasDeliveryHeading(DeliveryProgressReader.Node node, DeliveryProgressReader.Box viewport) {
        if (node.box().top() < viewport.top() + viewport.height() / 4
                && node.text().replaceAll("\\s+", "").equals("배달완료")) return true;
        for (var child : node.children()) if (hasDeliveryHeading(child, viewport)) return true;
        return false;
    }

    @SuppressWarnings("deprecation")
    private DeliveryProgressReader.Box viewport() {
        WindowManager manager = service.getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= 30) {
            var metrics = manager.getCurrentWindowMetrics();
            var bounds = metrics.getBounds();
            var insets = metrics.getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            return new DeliveryProgressReader.Box(bounds.left + insets.left, bounds.top + insets.top,
                    bounds.right - insets.right, bounds.bottom - insets.bottom);
        }
        var size = new android.graphics.Point();
        manager.getDefaultDisplay().getRealSize(size);
        return new DeliveryProgressReader.Box(0, 0, size.x, size.y);
    }

    private static final class Tree {
        private final DeliveryProgressReader.Box viewport;
        private int nodes;
        private boolean missingNodes;
        Tree(DeliveryProgressReader.Box viewport) { this.viewport = viewport; }

        DeliveryProgressReader.Node read(AccessibilityNodeInfo info, int depth) {
            if (++nodes > 2000 || depth > 42) throw new IllegalStateException("Incomplete window");
            CharSequence owner = info.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner) || !info.isVisibleToUser()) return null;
            var screen = new Rect();
            info.getBoundsInScreen(screen);
            var box = new DeliveryProgressReader.Box(screen.left, screen.top, screen.right, screen.bottom);
            if (depth > 0 && !box.visibleIn(viewport)) return null;
            String text = "";
            if (!info.isPassword() && !info.isEditable()) {
                CharSequence value = info.getText();
                if (value == null || value.length() == 0) value = info.getContentDescription();
                if (value != null && value.length() <= 160) text = value.toString().strip();
            }
            var collection = info.getCollectionInfo();
            int columns = collection != null && collection.getRowCount() == 1 ? collection.getColumnCount() : -1;
            var item = info.getCollectionItemInfo();
            int column = item != null && item.getRowIndex() == 0 && item.getColumnSpan() == 1 ? item.getColumnIndex() : -1;
            CharSequence name = info.getClassName();
            boolean horizontal = columns > 0 || name != null && name.toString().endsWith("HorizontalScrollView");
            if (!horizontal) {
                for (var action : info.getActionList())
                    if (action.equals(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT)
                            || action.equals(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT)) { horizontal = true; break; }
            }
            boolean selected = info.isSelected() || info.isCheckable() && info.isChecked() || item != null && item.isSelected();
            var children = new ArrayList<DeliveryProgressReader.Node>();
            for (int i = 0; i < info.getChildCount(); i++) {
                var child = info.getChild(i);
                if (child == null) { missingNodes = true; continue; }
                try {
                    var childNode = read(child, depth + 1);
                    if (childNode != null) children.add(childNode);
                } finally { child.recycle(); }
            }
            return new DeliveryProgressReader.Node(text, box, selected, horizontal, columns, column, children);
        }
    }
}
