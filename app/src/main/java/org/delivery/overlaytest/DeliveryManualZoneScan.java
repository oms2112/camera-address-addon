package org.delivery.overlaytest;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only manual browse ledger. Scrolling and dispatch actions are not part of this class. */
final class DeliveryManualZoneScan {
    private static final int MAX_ZONES = 100;
    private final Map<String,DeliveryProgress.Zone> zones = new LinkedHashMap<>();
    private final Map<Integer,String> columns = new HashMap<>();
    private DeliveryZoneSweep.Frame pending;
    private long pendingAt;
    private int expectedColumns = -1;
    private boolean leftSeen, rightSeen, contradictory, entireViewport;

    boolean observe(DeliveryZoneSweep.Frame frame, long uptime) {
        if (frame.entries().isEmpty() || new HashSet<>(frame.keys()).size() != frame.entries().size()) {
            pending = null;
            return false;
        }
        if (!frame.equals(pending)) {
            pending = frame;
            pendingAt = uptime;
            return false;
        }
        if (uptime-pendingAt < DeliveryZoneSweep.SETTLE_MS) return false;
        leftSeen |= frame.leftEdge();
        rightSeen |= frame.rightEdge();
        if (frame.columns() > 0) {
            if (expectedColumns < 0) expectedColumns = frame.columns();
            else if (expectedColumns != frame.columns()) contradictory = true;
        }
        if (frame.leftEdge() && frame.rightEdge() && frame.columns() == frame.entries().size()
                && frame.entries().size() == new HashSet<>(frame.keys()).size())
            entireViewport = new HashSet<>(frame.keys()).containsAll(zones.keySet());
        for (var entry : frame.entries()) {
            if (!zones.containsKey(entry.key()) && zones.size() == MAX_ZONES) {
                contradictory = true;
                continue;
            }
            zones.put(entry.key(),entry.zone());
            if (entry.column() >= 0 && entry.column() < frame.columns()) {
                String old = columns.putIfAbsent(entry.column(),entry.key());
                if (old != null && !old.equals(entry.key())) contradictory = true;
            }
        }
        if (entireViewport && frame.leftEdge() && frame.rightEdge()
                && !new HashSet<>(frame.keys()).containsAll(zones.keySet())) entireViewport = false;
        return true;
    }

    DeliveryZoneSweep.Result result() {
        // Without the entire declared viewport, both edges and every unique indexed slot
        // are needed. A card row that merely stops moving is not proof of either edge.
        boolean indexed = expectedColumns > 0 && columns.size() == expectedColumns && zones.size() == expectedColumns
                && new HashSet<>(columns.values()).equals(zones.keySet());
        boolean all = !contradictory && (entireViewport && zones.size() == expectedColumns
                || leftSeen && rightSeen && indexed);
        return new DeliveryZoneSweep.Result(zones,all);
    }

    static DeliveryZoneSweep.Result refreshKnown(DeliveryZoneSweep.Result result, Map<String,DeliveryProgress.Zone> visible) {
        var merged = new LinkedHashMap<>(result.zones());
        visible.forEach((key,zone) -> { if (merged.containsKey(key)) merged.put(key,zone); });
        boolean newPositiveZone = visible.entrySet().stream().anyMatch(entry -> entry.getValue().remaining() > 0
                && !result.zones().containsKey(entry.getKey()));
        boolean entire = result.entire() && !newPositiveZone;
        return result.entire() == entire && result.zones().equals(merged)
                ? result : new DeliveryZoneSweep.Result(merged,entire);
    }
}
