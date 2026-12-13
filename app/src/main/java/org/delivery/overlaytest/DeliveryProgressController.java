package org.delivery.overlaytest;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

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
    private DeliveryZoneSweep sweep;
    private DeliveryZoneSweep.Result lastRefresh;
    private DeliveryZoneSweep.Frame pendingFrame;
    private long pendingSince, nextFrameAt, deadline, requestedUntil;
    private int diagnosticWindow = -1;
    private long diagnosticUntil;
    private String sweepSelection;
    private View touchGuard;
    private static final long SWEEP_LIMIT_MS = 32_000, EMPTY_LIMIT_MS = 2_800;
    private final Runnable expireSweep = () -> finishSweep(true);

    DeliveryProgressController(DeliveryService service) {
        this.service = service;
        banner = new DeliveryProgressBanner(service, this::requestRefresh, this::userInteracted, this::requestCardDiagnostic);
        store = DeliveryProgressStore.get(service);
    }

    void requestRefresh() {
        if (sweep != null) return;
        requestedUntil = SystemClock.elapsedRealtime() + 5_000;
        service.requestDeliveryRead();
    }

    void cancelRequestedRefresh() { requestedUntil = 0; }

    void userInteracted() { if (sweep != null) finishSweep(false); }

    private void requestCardDiagnostic() {
        if (!"parser-staging".equals(BuildConfig.PARSER_RULES_REF) || !deliveryPage || sweep != null) return;
        diagnosticWindow = currentWindow;
        diagnosticUntil = SystemClock.elapsedRealtime() + 4_000;
        service.requestDeliveryRead();
    }

    void leave() {
        deliveryHidden();
        currentWindow = -1;
        sampledAt = -1;
        evidence = null;
    }

    private void deliveryHidden() {
        diagnosticWindow = -1;
        finishSweep(false);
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
            if (!today.equals(date)) lastRefresh = null;
            date = today;
        }
        if (deliveryPage && definitelyNotDelivery) deliveryHidden();
        if (sampledAt >= 0 && uptime - sampledAt < 300) return;
        sampledAt = uptime;
        try {
            if (coveredByActiveWindow()) { leave(); return; }
            var viewport = viewport();
            boolean diagnosing = diagnosticWindow == currentWindow && uptime <= diagnosticUntil;
            var reader = new Tree(viewport,diagnosing);
            var tree = reader.read(root, 0);
            if (tree == null) { deliveryHidden(); evidence = null; return; }
            var day = store.today(now);
            observeReconciliation(day, DeliveryProgressReader.reconciliation(tree), uptime);
            if (definitelyNotDelivery || !hasDeliveryHeading(tree, viewport)) {
                deliveryHidden();
                return;
            }
            deliveryPage = true;
            var trace = diagnosing ? new DeliveryProgressReader.Trace() : null;
            var reading = DeliveryProgressReader.read(tree, viewport, trace);
            var keys = new LinkedHashMap<String, DeliveryProgress.Zone>();
            String selectedKey = null, selectedName = "", schedule = "";
            int selections = 0;
            for (var card : reading.cards()) {
                String key = store.token(today, card.name(), card.schedule());
                if (key == null || keys.put(key, new DeliveryProgress.Zone(card.remaining(), card.initial())) != null) {
                    if (diagnosing) copyCardDiagnostic(reader,tree,viewport,trace,reading,0,0,
                            key == null ? "구역 식별 키 사용 불가" : "동일 구역 키 충돌");
                    deliveryHidden();
                    return;
                }
                if (card.selected()) { selections++; selectedKey = key; selectedName = card.name(); schedule = card.schedule(); }
            }
            var sample = new DeliveryProgress.Sample(keys, reading.allZones() && !reader.missingNodes, reading.explicitZero());
            if (diagnosing) {
                long sum = keys.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum();
                copyCardDiagnostic(reader,tree,viewport,trace,reading,keys.size(),sum,
                        keys.isEmpty() ? "묶인 카드 없음" : "현재 화면 집계 입력 통과");
            }
            if (sweep == null && requestedUntil != 0) {
                boolean requested = uptime <= requestedUntil;
                requestedUntil = 0;
                if (requested && reading.headerBottom() >= 0) {
                    if (guardTouches(viewport)) {
                        sweep = new DeliveryZoneSweep();
                        lastRefresh = null;
                        pendingFrame = null;
                        sweepSelection = selections == 1 ? selectedKey : null;
                        nextFrameAt = uptime;
                        deadline = uptime + SWEEP_LIMIT_MS;
                        watch.suspend();
                        banner.setRefreshing(true);
                        service.postDeliveryTimeout(expireSweep, SWEEP_LIMIT_MS);
                    } else {
                        lastRefresh = new DeliveryZoneSweep.Result(keys,false);
                        store.setLatestSweep(today,lastRefresh);
                    }
                }
            }
            if (sweep != null) {
                // Never send sweep observations into the completion watcher.
                if (sweepSelection != null && selections == 1 && !sweepSelection.equals(selectedKey)) finishSweep(true);
                else advanceSweep(root, reading, viewport, sample, uptime);
                banner.show(sweep == null ? DeliveryProgressText.refreshed(lastRefresh,day,now)
                                : DeliveryProgressText.refreshing(sweep.count()),
                        viewport, reading.headerBottom(), reading.controlsTop());
                return;
            }
            var result = watch.observe(day, sample, now, uptime);
            if (result.changed()) store.save(day);
            if (lastRefresh != null) {
                boolean changed = result.stable() && result.sample().zones().entrySet().stream().anyMatch(entry -> {
                    var old = lastRefresh.zones().get(entry.getKey());
                    return old == null || old.remaining() != entry.getValue().remaining();
                });
                if (changed) lastRefresh = null;
                else if (reading.headerBottom() >= 0) {
                    banner.show(DeliveryProgressText.refreshed(lastRefresh,day,now), viewport,
                            reading.headerBottom(), reading.controlsTop());
                    return;
                }
            }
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

    private void copyCardDiagnostic(Tree reader, DeliveryProgressReader.Node tree,
                                    DeliveryProgressReader.Box viewport, DeliveryProgressReader.Trace trace,
                                    DeliveryProgressReader.Reading reading, int accepted, long sum, String state) {
        diagnosticWindow = -1;
        var band = DeliveryProgressReader.diagnosticBand(tree,viewport);
        try {
            var audit = reader.audit(band);
            String commit = BuildConfig.SOURCE_COMMIT;
            String build = BuildConfig.VERSION_NAME + " · " + commit.substring(0,Math.min(7,commit.length()));
            var report = audit.report(build,band != null,trace,reading,sum,accepted,state);
            var clip = ClipData.newPlainText("배송 카드 진단 요약",report);
            var metadata = new PersistableBundle();
            metadata.putBoolean("android.content.extra.IS_SENSITIVE",true);
            clip.getDescription().setExtras(metadata);
            service.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            Toast.makeText(service,"개인정보 없는 카드 진단 요약을 복사했어요.",Toast.LENGTH_SHORT).show();
        } catch (RuntimeException unavailable) {
            Toast.makeText(service,"카드 진단을 복사하지 못했어요. 다시 시도해 주세요.",Toast.LENGTH_SHORT).show();
        }
    }

    private boolean guardTouches(DeliveryProgressReader.Box viewport) {
        var manager = service.getSystemService(WindowManager.class);
        var guard = new View(service);
        guard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        guard.setOnTouchListener((view,event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                userInteracted();
                service.requestDeliveryRead();
            }
            return true;
        });
        var params = new WindowManager.LayoutParams(viewport.width(), viewport.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = viewport.left();
        params.y = viewport.top();
        if (Build.VERSION.SDK_INT >= 30) params.setFitInsetsTypes(0);
        try {
            manager.addView(guard,params);
            touchGuard = guard;
            return true;
        } catch (RuntimeException failed) { return false; }
    }

    private void finishSweep(boolean keepResult) {
        if (sweep == null) return;
        sweep.stop();
        var result = sweep.result();
        sweep = null;
        sweepSelection = null;
        pendingFrame = null;
        banner.setRefreshing(false);
        service.cancelDeliveryTimeout(expireSweep);
        if (touchGuard != null) {
            touchGuard.setVisibility(View.GONE);
            try { service.getSystemService(WindowManager.class).removeViewImmediate(touchGuard); }
            catch (RuntimeException ignored) { }
            touchGuard = null;
        }
        watch.suspend();
        if (!keepResult) return;
        long now = System.currentTimeMillis();
        var day = store.today(now);
        if (!day.date.equals(date)) { lastRefresh = new DeliveryZoneSweep.Result(java.util.Map.of(),false); return; }
        lastRefresh = result;
        if (day.refreshRemaining(result.zones())) store.save(day);
        store.setLatestSweep(day.date, result);
    }

    private void advanceSweep(AccessibilityNodeInfo root, DeliveryProgressReader.Reading reading,
                              DeliveryProgressReader.Box viewport, DeliveryProgress.Sample sample, long uptime) {
        if (uptime >= deadline) { finishSweep(true); return; }
        if (uptime < nextFrameAt) return;
        if (sample.zones().isEmpty()) {
            pendingFrame = null;
            if (uptime - nextFrameAt >= EMPTY_LIMIT_MS) finishSweep(true);
            return;
        }
        ScrollTarget target = findTarget(root, reading, viewport, 0);
        try {
            boolean all = sample.allZones();
            boolean left = all || target != null && target.leftEdge(reading.cards());
            boolean right = all || target != null && target.rightEdge(reading.cards());
            var entries = new ArrayList<DeliveryZoneSweep.Entry>();
            var keys = new ArrayList<>(sample.zones().keySet());
            for (int i=0;i<reading.cards().size() && i<keys.size();i++) {
                String key = keys.get(i);
                entries.add(new DeliveryZoneSweep.Entry(key,sample.zones().get(key),reading.cards().get(i).column()));
            }
            int columns = all ? keys.size() : target == null ? -1 : target.columns();
            var frame = new DeliveryZoneSweep.Frame(entries,left,right,columns);
            if (!frame.equals(pendingFrame)) { pendingFrame = frame; pendingSince = uptime; return; }
            if (uptime - pendingSince < 320) return;
            var move = sweep.accept(frame);
            if (sweep.done()) { finishSweep(true); return; }
            if (move != DeliveryZoneSweep.Move.NONE) {
                if (target == null || !target.move(move)) { finishSweep(true); return; }
                pendingFrame = null;
                nextFrameAt = uptime + 500;
            }
        } finally {
            if (target != null) target.node().recycle();
        }
    }

    private record ScrollTarget(AccessibilityNodeInfo node, DeliveryProgressReader.Box box, int left, int right, int columns) {
        boolean leftEdge(List<DeliveryProgressReader.Card> cards) {
            return (right != 0 && left == 0) || columns > 0 && cards.stream().anyMatch(card -> card.column() == 0);
        }
        boolean rightEdge(List<DeliveryProgressReader.Card> cards) {
            return (left != 0 && right == 0) || columns > 0 && cards.stream().anyMatch(card -> card.column() == columns - 1);
        }
        boolean move(DeliveryZoneSweep.Move direction) {
            int action = direction == DeliveryZoneSweep.Move.LEFT ? left : right;
            return action != 0 && node.performAction(action);
        }
    }

    @SuppressWarnings("deprecation")
    private static ScrollTarget findTarget(AccessibilityNodeInfo node, DeliveryProgressReader.Reading reading,
                                           DeliveryProgressReader.Box view, int depth) {
        if (depth > 30 || !node.isVisibleToUser() || !DeliveryService.MALPS.contentEquals(
                node.getPackageName() == null ? "" : node.getPackageName())) return null;
        var rect = new Rect();
        node.getBoundsInScreen(rect);
        var box = new DeliveryProgressReader.Box(rect.left,rect.top,rect.right,rect.bottom);
        if (!box.visibleIn(view) || box.top() >= reading.headerBottom()) return null;
        var list = node.getActionList();
        var collection = node.getCollectionInfo();
        int columns = collection != null && collection.getRowCount() == 1 ? collection.getColumnCount() : -1;
        CharSequence cls = node.getClassName();
        var a = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT;
        var b = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT;
        boolean horizontal = columns > 1 || list.contains(a) || list.contains(b)
                || cls != null && cls.toString().endsWith("HorizontalScrollView");
        ScrollTarget found = null;
        if (horizontal && box.height() * 4L <= view.height() && box.width() * 2L >= view.width()
                && box.bottom() <= reading.headerBottom() && reading.cards().stream().allMatch(card ->
                card.box().visibleIn(box) && card.box().top() >= box.top() && card.box().bottom() <= box.bottom())) {
            int left = action(list,a,AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            int right = action(list,b,AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if (left != 0 || right != 0 || columns > 1)
                found = new ScrollTarget(AccessibilityNodeInfo.obtain(node),box,left,right,columns);
        }
        for (int i=0;i<node.getChildCount();i++) {
            var child = node.getChild(i);
            if (child == null) continue;
            ScrollTarget other;
            try { other = findTarget(child,reading,view,depth+1); }
            finally { child.recycle(); }
            if (other == null) continue;
            if (found == null) found = other;
            else {
                // Prefer the tighter enclosing strip. Both candidates have already been constrained to the header.
                if (other.box().width() * (long) other.box().height() < found.box().width() * (long) found.box().height()) {
                    found.node().recycle();
                    found = other;
                } else other.node().recycle();
            }
        }
        return found;
    }

    private static int action(List<AccessibilityNodeInfo.AccessibilityAction> actions,
                              AccessibilityNodeInfo.AccessibilityAction directional,
                              AccessibilityNodeInfo.AccessibilityAction generic) {
        if (actions.contains(directional)) return directional.getId();
        return actions.contains(generic) ? generic.getId() : 0;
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
        private final ArrayList<AuditNode> auditNodes;
        private int nodes;
        private boolean missingNodes;
        private record AuditNode(DeliveryProgressReader.Box box,int textMask,int descriptionMask,
                                 boolean visible,boolean usesDescription) {}
        Tree(DeliveryProgressReader.Box viewport, boolean diagnosing) {
            this.viewport = viewport;
            auditNodes = diagnosing ? new ArrayList<>() : null;
        }

        DeliveryCardDiagnostic audit(DeliveryProgressReader.Box band) {
            var audit = new DeliveryCardDiagnostic();
            if (band == null || auditNodes == null) return audit;
            for (var node : auditNodes) {
                var box = node.box();
                int center = box.top() + box.height()/2;
                if (!box.visibleIn(band) || center < band.top() || center >= band.bottom()
                        || box.height() > band.height()) continue;
                if (box.left() < band.left() || box.right() > band.right()) audit.clipped();
                else audit.nodeMasks(node.textMask(),node.descriptionMask(),node.visible(),node.usesDescription());
            }
            if (missingNodes) audit.missingChild();
            return audit;
        }

        DeliveryProgressReader.Node read(AccessibilityNodeInfo info, int depth) {
            if (++nodes > 2000 || depth > 42) throw new IllegalStateException("Incomplete window");
            CharSequence owner = info.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return null;
            boolean visible = info.isVisibleToUser();
            if (!visible && auditNodes == null) return null;
            var screen = new Rect();
            info.getBoundsInScreen(screen);
            var box = new DeliveryProgressReader.Box(screen.left, screen.top, screen.right, screen.bottom);
            if (depth > 0 && !box.visibleIn(viewport)) return null;
            String text = "";
            if (!info.isPassword() && !info.isEditable()) {
                CharSequence raw = info.getText();
                boolean usesDescription = raw == null || raw.length() == 0;
                boolean auditHere = auditNodes != null && box.width() > 0 && box.height() > 0
                        && box.top() >= viewport.top() && box.bottom() <= viewport.top()+viewport.height()/3;
                CharSequence description = usesDescription || auditHere ? info.getContentDescription() : null;
                if (auditHere) auditNodes.add(new AuditNode(box,DeliveryProgressReader.diagnosticFields(raw),
                        DeliveryProgressReader.diagnosticFields(description),visible,usesDescription));
                CharSequence value = usesDescription ? description : raw;
                if (value != null && value.length() <= 160) text = value.toString().strip();
            }
            if (!visible) return null;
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
