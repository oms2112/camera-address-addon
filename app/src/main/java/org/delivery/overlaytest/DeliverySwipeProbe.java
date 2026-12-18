package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Screen geometry and event metadata only. Never reads event text or changes the delivery model. */
final class DeliverySwipeProbe {
    enum Source {
        MISSING("출처 노드 없음"), STRIP("상단 카드 줄"), CONTAINER("카드 줄을 포함한 큰 영역"),
        OTHER("카드 줄 이외 영역"), OTHER_OWNER("출처 창 또는 앱 불일치"), UNKNOWN("카드 줄 경계 미확인");
        final String label;
        Source(String label) { this.label = label; }
    }

    record Spot(String key, DeliveryProgressReader.Box box) {}
    record Snapshot(DeliveryProgressReader.Box band, List<Spot> spots) {
        Snapshot { spots = List.copyOf(spots); }
        List<String> keys() { return spots.stream().map(Spot::key).toList(); }
        String format(Function<String,String> alias) {
            return spots.isEmpty() ? "판독 없음" : String.join(" · ",spots.stream()
                    .map(spot -> alias.apply(spot.key()) + point(spot.box())).toList());
        }
    }

    static Source source(DeliveryProgressReader.Box band, DeliveryProgressReader.Box box, boolean sameOwner) {
        if (box == null) return Source.MISSING;
        if (!sameOwner) return Source.OTHER_OWNER;
        if (band == null) return Source.UNKNOWN;
        int middleY = box.top()+box.height()/2;
        if (box.visibleIn(band) && box.width()*2L >= band.width() && box.height() <= band.height()*3L/2
                && middleY >= band.top() && middleY < band.bottom()) return Source.STRIP;
        if (box.top() <= band.top() && box.bottom() >= band.bottom() && box.width()*2L >= band.width()
                && box.height() > band.height()*3L/2 && box.visibleIn(band)) return Source.CONTAINER;
        return Source.OTHER;
    }

    record Event(Source source, DeliveryProgressReader.Box bounds, int x, int maxX, Integer dx, Integer dy) {
        String format() {
            // Android defaults to 0/0 when an offset/range was not supplied, and -1 for an unset delta.
            boolean offset = x >= 0 && (x > 0 || maxX > 0) && (maxX <= 0 || x <= maxX);
            return source.label + (bounds == null ? "" : " " + point(bounds))
                    + " · x " + (offset ? x : "미제공") + " / 최대 x " + (maxX > 0 ? maxX : "미제공")
                    + " / Δx " + field(dx) + " / Δy " + field(dy);
        }
        private static String field(Integer value) {
            return value == null || value == -1 ? "미제공" : value + "px";
        }
    }

    static final class Trial {
        private static final int MAX_EVENTS = 32;
        private final Snapshot before;
        private Snapshot after;
        private final List<Event> events = new ArrayList<>();
        private int omitted;
        Trial(Snapshot before) { this.before = before; }
        Snapshot before() { return before; }
        void observe(Snapshot frame) {
            if (frame != null && !frame.spots().isEmpty()) after = frame;
        }
        void event(Event event) {
            if (events.size() < MAX_EVENTS) events.add(event);
            else omitted++;
        }
        String format(Function<String,String> alias, int tolerance) {
            var out = new StringBuilder("\n카드 좌표 px " + before.format(alias) + " → "
                    + (after == null ? "판독 없음" : after.format(alias)));
            Integer shift = shift(before,after,tolerance);
            out.append("\n공통 카드 가로 이동 ").append(shift == null ? "확인 불가" : shift + "px")
                    .append(" · 이벤트 ").append(events.size()+omitted).append("회");
            int i = 0;
            for (Event event : events) out.append("\n  ").append(++i).append(". ").append(event.format());
            if (omitted != 0) out.append("\n  세부 기록 한도 초과 ").append(omitted).append("회");
            return out.toString();
        }
    }

    static boolean sameGeometry(Snapshot a, Snapshot b, int tolerance) {
        if (a == null || b == null || !Objects.equals(a.band(),b.band()) || !a.keys().equals(b.keys())) return false;
        for (int i=0;i<a.spots().size();i++) {
            var first = a.spots().get(i).box();
            var next = b.spots().get(i).box();
            if (Math.abs(first.left()-next.left()) > tolerance || Math.abs(first.right()-next.right()) > tolerance
                    || Math.abs(first.top()-next.top()) > tolerance || Math.abs(first.bottom()-next.bottom()) > tolerance)
                return false;
        }
        return true;
    }

    /**
     * A free strip follows a drag at least as far as the finger moved. When the cards moved in the
     * drag's direction but stopped well short of the finger, and short of one card pitch (so a snap
     * to the next card cannot explain it), the strip ran into its end during the drag.
     */
    static boolean stoppedShort(Snapshot before, Snapshot after, DeliveryZoneSweep.Move direction,
                                int travel, int pitch, int tolerance) {
        Integer dx = shift(before,after,tolerance);
        if (dx == null || travel <= 0 || pitch <= 0) return false;
        int moved = direction == DeliveryZoneSweep.Move.RIGHT ? -dx : direction == DeliveryZoneSweep.Move.LEFT ? dx : 0;
        return moved >= tolerance*2 && moved*4L <= travel*3L && moved <= pitch-tolerance*2;
    }

    /** A layout change or a single matching card is not evidence of horizontal strip movement. */
    static Integer shift(Snapshot before, Snapshot after, int tolerance) {
        if (before == null || after == null || before.band() == null || !before.band().equals(after.band())) return null;
        var offsets = new ArrayList<Integer>();
        for (Spot first : before.spots()) for (Spot next : after.spots()) {
            if (!first.key().equals(next.key())) continue;
            var a = first.box(); var b = next.box();
            if (Math.abs(a.top()-b.top()) <= tolerance && Math.abs(a.bottom()-b.bottom()) <= tolerance
                    && Math.abs(a.width()-b.width()) <= tolerance)
                offsets.add((b.left()+b.right()-a.left()-a.right())/2);
        }
        if (offsets.size() < 2) return null;
        offsets.sort(Integer::compareTo);
        return offsets.get(offsets.size()-1)-offsets.get(0) > tolerance ? null : offsets.get(offsets.size()/2);
    }

    static boolean movedInDirection(Snapshot before, Snapshot after, DeliveryZoneSweep.Move direction, int tolerance) {
        Integer dx = shift(before,after,tolerance);
        return dx != null && (direction == DeliveryZoneSweep.Move.RIGHT && dx <= -tolerance*2
                || direction == DeliveryZoneSweep.Move.LEFT && dx >= tolerance*2);
    }

    private static String point(DeliveryProgressReader.Box box) {
        return "[" + box.left() + "," + box.top() + "–" + box.right() + "," + box.bottom() + "]";
    }
}
