package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** One requested scan. Window movement is separate from accepting new card data. */
final class DeliveryZoneSweep {
    enum Move { NONE, LEFT, RIGHT }
    enum ReadDecision { WAIT, CHANGED, UNEXPECTED, SAME, EMPTY }
    static final long SETTLE_MS = 320, QUIET_MS = 400, POST_MOVE_LIMIT_MS = 3_200;

    /** An accepted movement does not make the first unchanged or empty provider response final. */
    static ReadDecision afterMove(boolean requested, long sinceReady, long stableFor, long quietFor,
                                  List<String> before, Frame after) {
        boolean present = after != null && !after.entries().isEmpty();
        if (present && stableFor >= SETTLE_MS && quietFor >= QUIET_MS && actuallyMoved(before,after))
            return requested ? ReadDecision.CHANGED : ReadDecision.UNEXPECTED;
        if (requested && sinceReady < POST_MOVE_LIMIT_MS) return ReadDecision.WAIT;
        if (!present) return ReadDecision.EMPTY;
        return stableFor >= SETTLE_MS && quietFor >= QUIET_MS ? ReadDecision.SAME : ReadDecision.EMPTY;
    }

    static final class MotionTrace {
        private static final int MAX_STEPS = 80;
        int targetFound, targetMissing, nodeAccepted, nodeRejected, nodeChanged, nodeUnchanged;
        int swipeAccepted, swipeRejected, swipeChanged, swipeUnchanged;
        int refreshedTrees, refreshErrors, scrollEvents, windowScrollEvents;
        boolean leftConfirmed, rightConfirmed, restored, cancelled;
        private final List<Step> steps = new ArrayList<>();
        private final Map<String,String> aliases = new LinkedHashMap<>();
        private String initial = "", end = "진행 중";

        final class Step {
            final int index;
            final Move direction;
            final String method;
            final int beforeCount, beforeTotal;
            final String beforeOrder;
            private String afterOrder = "미확정", swipePath = "";
            int emptyReads, repeatedReads, freshReads;
            String request = "대기", decision = "대기";
            int afterCount = -1, afterTotal, added, cumulativeCount;
            long cumulativeTotal;
            DeliverySwipeProbe.Trial probe;
            DeliveryWindowReadAudit.Comparison windowRead;
            int geometryTolerance;

            Step(int index, Move direction,String method,Frame frame) {
                this.index = index;
                this.direction = direction;
                this.method = method;
                beforeCount = frame.entries().size();
                beforeTotal = visibleTotal(frame);
                beforeOrder = aliasOrder(frame);
            }

            void observed(Frame frame, int newCount,int totalCount,long total,String reason) {
                afterCount = frame == null ? 0 : frame.entries().size();
                afterTotal = frame == null ? 0 : visibleTotal(frame);
                afterOrder = frame == null ? "판독 없음" : aliasOrder(frame);
                added = newCount;
                cumulativeCount = totalCount;
                cumulativeTotal = total;
                decision = reason;
            }

            void path(DeliveryProgressReader.Box row, int start, int end, int y, boolean safe) {
                swipePath = "\n스와이프 px (" + start + "," + y + ") → (" + end + "," + y + ")"
                        + (row != null ? " · 카드 줄 x " + row.left() + "–" + row.right()
                            + " / y " + row.top() + "–" + row.bottom() : " · 카드 줄 미확인")
                        + (safe ? " · 실제 카드 줄 안" : " · 경계 미확인 · 전송 안 함");
            }

            String line() {
                return "\n" + index + ". " + (direction == Move.LEFT ? "왼쪽" : "오른쪽") + " " + method + " · " + request
                        + "\n보이는 " + beforeCount + "개·" + beforeTotal + "건 → "
                        + (afterCount < 0 ? "미확정" : afterCount == 0 ? "판독 없음" : afterCount + "개·" + afterTotal + "건")
                        + " · 추가 " + added + "개 · 누적 " + cumulativeCount + "개·" + cumulativeTotal + "건"
                        + "\n구역 순서 " + beforeOrder + " → " + afterOrder + " · 새 구역 " + added + "개"
                        + swipePath
                        + "\n새 조회 " + freshReads + "회 / 빈 응답 " + emptyReads + "회 / 같은 카드 " + repeatedReads + "회 · " + decision
                        + (probe == null ? "" : probe.format(MotionTrace.this::aliasFor,geometryTolerance))
                        + (windowRead == null ? "" : windowRead.report(MotionTrace.this::aliasFor));
            }
        }

        Step start(Move direction,String method,Frame frame) {
            var step = new Step(steps.size()+1,direction,method,frame);
            if (steps.size() < MAX_STEPS) steps.add(step);
            return step;
        }

        void initial(Frame frame) {
            if (initial.isEmpty() && !frame.entries().isEmpty())
                initial = "\n첫 화면 " + frame.entries().size() + "구역·" + visibleTotal(frame) + "건 · " + aliasOrder(frame);
        }

        void end(String reason,Result result) {
            end = reason + " · 확인 " + result.zones().size() + "구역·" + result.remaining() + "건"
                    + (result.entire() ? " (전체)" : " (일부/미확인)");
        }

        String summary() {
            var out = new StringBuilder("자동 갱신 진단\n① 가로 대상 찾음 " + targetFound + " / 못 찾음 " + targetMissing
                    + "\n② 접근성 요청 성공 " + nodeAccepted + " / 실패 " + nodeRejected
                    + "\n③ 접근성 후 카드 변경 " + nodeChanged + " / 미변경 " + nodeUnchanged
                    + "\n스와이프 요청 성공 " + swipeAccepted + " / 실패 " + swipeRejected
                    + " · 카드 변경 " + swipeChanged + " / 미변경 " + swipeUnchanged
                    + "\n왼쪽 끝 " + (leftConfirmed ? "확인" : "미확인") + " · 오른쪽 끝 " + (rightConfirmed ? "확인" : "미확인")
                    + " · 원위치 " + (restored ? "확인" : "미확인") + (cancelled ? " · 중단" : "")
                    + "\n노드 새 조회 " + refreshedTrees + "회 / 실패 " + refreshErrors + "회 / 상단 이동 이벤트 " + scrollEvents
                    + "회 / 같은 창 스크롤 이벤트 " + windowScrollEvents + "회"
                    + initial);
            for (var step : steps) out.append(step.line());
            return out.append("\n종료 · ").append(end).toString();
        }

        private static int visibleTotal(Frame frame) {
            return frame.entries().stream().mapToInt(entry -> entry.zone().remaining()).sum();
        }

        private String aliasOrder(Frame frame) {
            return String.join("·",frame.keys().stream().map(this::aliasFor).toList());
        }

        String aliasFor(String key) { return aliases.computeIfAbsent(key, ignored -> alias(aliases.size())); }

        private static String alias(int index) {
            StringBuilder result = new StringBuilder();
            for (int n = index + 1; n > 0; n = (n - 1) / 26)
                result.append((char)('A' + (n - 1) % 26));
            return result.reverse().toString();
        }
    }
    private enum Phase { LEFT_EDGE, READ_RIGHT, RESTORE, DONE }
    record Entry(String key, DeliveryProgress.Zone zone, int column) {}
    /**
     * edges are cards parsed in full but clipped at a side of the rail. On a long row a flick can jump
     * from one end to the other so that a middle card is never wholly on screen; the clipped reading
     * is then the only one of it. Edges join the ledger and the overlap between frames, never the
     * visible keys used to detect movement.
     */
    record Frame(List<Entry> entries, boolean leftEdge, boolean rightEdge, int columns, boolean coveredRow,
                 boolean marginAtLeft, boolean marginAtRight, List<Entry> edges) {
        Frame {
            entries = List.copyOf(entries);
            var seen = new java.util.HashSet<String>();
            entries.forEach(entry -> seen.add(entry.key()));
            edges = edges.stream().filter(edge -> seen.add(edge.key())).toList();
        }
        Frame(List<Entry> entries, boolean leftEdge, boolean rightEdge, int columns, boolean coveredRow,
              boolean marginAtLeft, boolean marginAtRight) {
            this(entries,leftEdge,rightEdge,columns,coveredRow,marginAtLeft,marginAtRight,List.of());
        }
        Frame(List<Entry> entries, boolean leftEdge, boolean rightEdge, int columns) {
            this(entries,leftEdge,rightEdge,columns,false,false,false);
        }
        Frame withEdges(List<Entry> clipped) {
            return new Frame(entries,leftEdge,rightEdge,columns,coveredRow,marginAtLeft,marginAtRight,clipped);
        }
        List<String> keys() { return entries.stream().map(Entry::key).toList(); }
        /** Every card read in full on this frame, clipped edges included. */
        List<Entry> reach() {
            var all = new ArrayList<>(entries);
            all.addAll(edges);
            return all;
        }
        List<String> reachKeys() { return reach().stream().map(Entry::key).toList(); }
        boolean samePlacement(Frame other) {
            return other != null && keys().equals(other.keys()) && leftEdge == other.leftEdge
                    && rightEdge == other.rightEdge && columns == other.columns && coveredRow == other.coveredRow
                    && marginAtLeft == other.marginAtLeft && marginAtRight == other.marginAtRight
                    && entries.stream().map(Entry::column).toList().equals(other.entries.stream().map(Entry::column).toList());
        }
    }
    record Result(Map<String, DeliveryProgress.Zone> zones, boolean entire) {
        Result { zones = Collections.unmodifiableMap(new LinkedHashMap<>(zones)); }
        long remaining() { return zones.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum(); }
        Result visibleUpdate(Map<String,DeliveryProgress.Zone> visible) {
            if (!zones.keySet().containsAll(visible.keySet())) return null;
            if (visible.entrySet().stream().noneMatch(e -> e.getValue().remaining() != zones.get(e.getKey()).remaining()))
                return this;
            var updated = new LinkedHashMap<>(zones);
            updated.putAll(visible);
            return new Result(updated,entire);
        }
    }

    private final Map<String, DeliveryProgress.Zone> collected = new LinkedHashMap<>();
    private final Map<Integer,String> indexed = new LinkedHashMap<>();
    private final java.util.Set<String> forwardKeys = new LinkedHashSet<>();
    private int expectedColumns;
    private List<String> origin, previous;
    private List<String> movedFrom;
    private Move lastMove = Move.NONE;
    private Phase phase = Phase.LEFT_EDGE;
    private boolean contiguous = true, rowCoverage, verifiedStart, restored;
    private List<String> unverifiedStart;
    private boolean confirmOnRestore;
    private Result result;
    private int moves;
    private static final int MAX_MOVES = 36, MAX_ZONES = 100;

    int count() { return collected.size(); }
    long remaining() { return collected.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum(); }
    int newCards(Frame frame) {
        return (int)frame.reach().stream().filter(e -> !collected.containsKey(e.key())).count();
    }
    boolean done() { return phase == Phase.DONE; }
    Result result() { return result; }
    boolean restored() { return restored; }

    static boolean actuallyMoved(List<String> before, Frame after) {
        return !before.isEmpty() && !after.entries().isEmpty() && !before.equals(after.keys());
    }

    /** Repeated cards can have fresh quantities even when no movement was confirmed. */
    void updateKnown(Frame frame) {
        for (Entry entry : frame.reach())
            if (collected.containsKey(entry.key())) collected.put(entry.key(),entry.zone());
        if (result != null) result = new Result(collected,result.entire());
    }

    /** No-motion or rejected requests advance only to an explicitly partial search, never to an edge. */
    Move blocked(Frame frame) {
        if (done()) return Move.NONE;
        updateKnown(frame);
        movedFrom = null;
        if (phase == Phase.LEFT_EDGE) {
            phase = Phase.READ_RIGHT;
            verifiedStart = false;
            boolean onlyThisPage = collected.keySet().equals(new java.util.HashSet<>(frame.reachKeys()));
            contiguous = onlyThisPage;
            expectedColumns = frame.columns();
            rowCoverage = onlyThisPage && frame.coveredRow() && frame.marginAtLeft();
            unverifiedStart = onlyThisPage ? frame.keys() : null;
            previous = frame.reachKeys();
            forwardKeys.addAll(previous);
            merge(frame);
            return done() ? Move.NONE : move(Move.RIGHT,frame.keys());
        }
        if (phase == Phase.READ_RIGHT) {
            result = new Result(collected,false);
            if (frame.keys().equals(origin)) {
                // The last request may have moved visually while the provider kept the old frame.
                // Do not report a restoration from the very snapshot that failed to prove movement.
                stop();
                return Move.NONE;
            }
            phase = Phase.RESTORE;
            return restore(frame);
        }
        stop();
        return Move.NONE;
    }

    Move accept(Frame frame) {
        if (done() || frame.entries().isEmpty()) return Move.NONE;
        var keys = frame.keys();
        if (keys.stream().distinct().count() != keys.size()) { stop(); return Move.NONE; }
        if (origin == null) origin = keys;
        if (movedFrom != null && movedFrom.equals(keys)
                && !(lastMove == Move.LEFT && frame.leftEdge() || lastMove == Move.RIGHT && frame.rightEdge())) {
            // A successful action return is not evidence of a different page.
            updateKnown(frame);
            stop();
            return Move.NONE;
        }
        movedFrom = null;
        if (phase == Phase.RESTORE) {
            boolean newIdentity = newCards(frame) != 0;
            boolean wasEntire = result.entire();
            merge(frame);
            result = new Result(collected,wasEntire && !newIdentity);
            if (newIdentity) confirmOnRestore = false;
            return done() ? Move.NONE : restore(frame);
        }
        if (phase == Phase.LEFT_EDGE) {
            merge(frame);
            if (done()) return Move.NONE;
            if (!frame.leftEdge()) return move(Move.LEFT, keys);
            // Only the traversal from the verified left edge can establish a full result.
            indexed.clear();
            forwardKeys.clear();
            expectedColumns = frame.columns();
            contiguous = true;
            verifiedStart = true;
            rowCoverage = frame.coveredRow() && frame.marginAtLeft();
            phase = Phase.READ_RIGHT;
        }
        var reach = frame.reachKeys();
        if (previous != null && Collections.disjoint(previous, reach)) contiguous = false;
        for (String key : reach) {
            if (forwardKeys.contains(key) && previous != null && !previous.contains(key)) contiguous = false;
        }
        forwardKeys.addAll(reach);
        previous = reach;
        rowCoverage &= frame.coveredRow();
        merge(frame);
        if (done()) return Move.NONE;
        if (!frame.rightEdge()) return move(Move.RIGHT, keys);
        boolean allColumns = expectedColumns > 0 && expectedColumns == forwardKeys.size()
                && indexed.size() == expectedColumns && indexed.values().stream().distinct().count() == expectedColumns;
        // Some strips publish an exact horizontal offset but no column count. In
        // that case both proved ends and a filled, overlapping card row are required.
        boolean alignedEdges = expectedColumns <= 0 && rowCoverage && frame.marginAtRight();
        boolean carriesAllSeen = forwardKeys.equals(collected.keySet());
        result = new Result(collected, verifiedStart && contiguous && carriesAllSeen && (allColumns || alignedEdges));
        confirmOnRestore = !verifiedStart && unverifiedStart != null && contiguous && carriesAllSeen && (allColumns || alignedEdges);
        phase = Phase.RESTORE;
        return restore(frame);
    }

    private void merge(Frame frame) {
        if (phase == Phase.READ_RIGHT && expectedColumns != frame.columns()) contiguous = false;
        for (Entry entry : frame.reach()) {
            if (!collected.containsKey(entry.key()) && collected.size() == MAX_ZONES) { stop(); return; }
            collected.put(entry.key(), entry.zone());
            if (phase == Phase.READ_RIGHT && entry.column() >= 0 && entry.column() < expectedColumns) {
                String previousKey = indexed.putIfAbsent(entry.column(),entry.key());
                if (previousKey != null && !previousKey.equals(entry.key())) contiguous = false;
            }
        }
    }

    private Move restore(Frame frame) {
        var keys = frame.keys();
        if (confirmOnRestore && frame.leftEdge() && keys.equals(unverifiedStart))
            result = new Result(collected,true);
        restored = keys.equals(origin);
        if (restored || frame.leftEdge()) {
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

    /** The whole row was read in place: nothing to move, nothing to restore. */
    void acceptWholeRow(Map<String,DeliveryProgress.Zone> zones) {
        collected.clear();
        collected.putAll(zones);
        result = new Result(collected,true);
        restored = true;
        phase = Phase.DONE;
    }

    void stop() {
        if (result == null) result = new Result(collected, false);
        phase = Phase.DONE;
    }
}
