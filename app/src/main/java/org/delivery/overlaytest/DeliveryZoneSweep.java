package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One requested scan. Window movement is separate from accepting new card data. */
final class DeliveryZoneSweep {
    enum Move { NONE, LEFT, RIGHT }
    private enum Phase { LEFT_EDGE, READ_RIGHT, RESTORE, DONE }
    record Entry(String key, DeliveryProgress.Zone zone, int column) {}
    record Frame(List<Entry> entries, boolean leftEdge, boolean rightEdge, int columns) {
        Frame { entries = List.copyOf(entries); }
        List<String> keys() { return entries.stream().map(Entry::key).toList(); }
    }
    record Result(Map<String, DeliveryProgress.Zone> zones, boolean entire) {
        Result { zones = Collections.unmodifiableMap(new LinkedHashMap<>(zones)); }
        long remaining() { return zones.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum(); }
    }

    private final Map<String, DeliveryProgress.Zone> collected = new LinkedHashMap<>();
    private final Map<Integer,String> indexed = new LinkedHashMap<>();
    private int expectedColumns;
    private List<String> origin, previous;
    private List<String> movedFrom;
    private Move lastMove = Move.NONE;
    private Phase phase = Phase.LEFT_EDGE;
    private boolean contiguous = true;
    private Result result;
    private int moves;
    private static final int MAX_MOVES = 36, MAX_ZONES = 100;

    int count() { return collected.size(); }
    boolean done() { return phase == Phase.DONE; }
    Result result() { return result; }

    Move accept(Frame frame) {
        if (done() || frame.entries().isEmpty()) return Move.NONE;
        var keys = frame.keys();
        if (keys.stream().distinct().count() != keys.size()) { stop(); return Move.NONE; }
        if (origin == null) origin = keys;
        if (movedFrom != null && movedFrom.equals(keys)
                && !(lastMove == Move.LEFT && frame.leftEdge() || lastMove == Move.RIGHT && frame.rightEdge())) {
            // A successful action return is not evidence of a different page.
            stop();
            return Move.NONE;
        }
        movedFrom = null;
        if (phase == Phase.RESTORE) return restore(frame);
        if (phase == Phase.LEFT_EDGE) {
            merge(frame);
            if (done()) return Move.NONE;
            if (!frame.leftEdge()) return move(Move.LEFT, keys);
            // Only the traversal from the verified left edge can establish a full result.
            collected.clear();
            indexed.clear();
            expectedColumns = frame.columns();
            contiguous = true;
            phase = Phase.READ_RIGHT;
        } else if (previous != null && Collections.disjoint(previous, keys)) contiguous = false;
        for (String key : keys) {
            if (collected.containsKey(key) && previous != null && !previous.contains(key)) contiguous = false;
        }
        previous = keys;
        merge(frame);
        if (done()) return Move.NONE;
        if (!frame.rightEdge()) return move(Move.RIGHT, keys);
        boolean allColumns = expectedColumns > 0 && expectedColumns == collected.size()
                && indexed.size() == expectedColumns && indexed.values().stream().distinct().count() == expectedColumns;
        result = new Result(collected, contiguous && allColumns);
        phase = Phase.RESTORE;
        return restore(frame);
    }

    private void merge(Frame frame) {
        if (phase == Phase.READ_RIGHT && expectedColumns != frame.columns()) contiguous = false;
        for (Entry entry : frame.entries()) {
            if (!collected.containsKey(entry.key()) && collected.size() == MAX_ZONES) { stop(); return; }
            var old = collected.put(entry.key(), entry.zone());
            if (old != null && old.remaining() != entry.zone().remaining()) contiguous = false;
            if (phase == Phase.READ_RIGHT && entry.column() >= 0 && entry.column() < expectedColumns) {
                String previousKey = indexed.putIfAbsent(entry.column(),entry.key());
                if (previousKey != null && !previousKey.equals(entry.key())) contiguous = false;
            }
        }
    }

    private Move restore(Frame frame) {
        var keys = frame.keys();
        if (keys.equals(origin) || (!keys.isEmpty() && !origin.isEmpty() && keys.get(0).equals(origin.get(0)))
                || frame.leftEdge()) {
            stop();
            return Move.NONE;
        }
        return move(Move.LEFT, keys);
    }

    private Move move(Move direction, List<String> keys) {
        if (++moves > MAX_MOVES) { stop(); return Move.NONE; }
        movedFrom = new ArrayList<>(keys);
        lastMove = direction;
        return direction;
    }

    void stop() {
        if (result == null) result = new Result(collected, false);
        phase = Phase.DONE;
    }
}
