package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Contains device-local aliases and geometry only. Never serializes node text or a window title. */
final class DeliveryWindowReadAudit {
    record Frame(String source, int window, Boolean focused, Boolean active, int nodes,
                 DeliverySwipeProbe.Snapshot raw, DeliverySwipeProbe.Snapshot candidates,
                 DeliverySwipeProbe.Snapshot accepted, String filter) {
        String report(Function<String,String> alias) {
            return source + " · 창 " + window + " · 활성 " + flag(active)
                    + " / 포커스 " + flag(focused) + " · 검사 노드 " + nodes
                    + "\n  범위 적용 전 " + raw.format(alias)
                    + "\n  카드 필터 전 " + candidates.format(alias)
                    + "\n  채택 " + accepted.format(alias) + " · " + filter;
        }
        private static String flag(Boolean value) { return value == null ? "미확인" : value ? "예" : "아니요"; }
    }

    static final class Comparison {
        private static final int LIMIT = 8;
        private final Frame before;
        private final List<Frame> after = new ArrayList<>();
        private String failure;
        private int repeated, dropped;

        Comparison(Frame before) { this.before = before; }

        void add(Frame frame) {
            if (frame == null) return;
            if (!after.isEmpty() && after.get(after.size()-1).equals(frame)) { repeated++; return; }
            if (after.size() == LIMIT) { after.remove(1); dropped++; }
            after.add(frame);
        }

        void failure(String reason) { failure = reason; }

        String report(Function<String,String> alias) {
            var out = new StringBuilder("\n창·노드 비교");
            if (before != null) out.append("\n이동 전 ").append(before.report(alias));
            for (int i=0;i<after.size();i++) {
                Frame frame = after.get(i);
                out.append("\n이동 후 ").append(i+1).append(". ").append(frame.report(alias));
                if (before != null) out.append("\n  비교 ").append(outcome(before,frame));
            }
            if (failure != null) out.append("\n조회 실패 사유 ").append(failure);
            if (repeated+dropped > 0) out.append("\n동일 조회 ").append(repeated)
                    .append("회 / 중간 변화 생략 ").append(dropped).append("회");
            return out.toString();
        }
    }

    static String outcome(Frame before, Frame after) {
        if (!before.accepted().keys().equals(after.accepted().keys())) return "최종 판독 구역 순서 변경";
        if (!before.candidates().equals(after.candidates())) return "카드 필터 전 후보가 바뀌었으나 채택 순서는 동일";
        if (!before.raw().equals(after.raw())) return "범위 적용 전 후보가 바뀌었으나 카드 필터 입력은 동일";
        if (!before.accepted().equals(after.accepted())) return "채택 순서는 같지만 카드 좌표 변경";
        return "새로 조회한 창에서도 범위 적용 전 후보와 채택 순서·좌표 동일";
    }

    /** A read-only comparison. The simulated union is not sent to the sweep, watch, or store. */
    static final class PassiveComparison {
        static final long WINDOW_MS = 2_300;

        record Read(int window, long at, DeliverySwipeProbe.Snapshot geometry,
                    Map<String,DeliveryProgress.Zone> zones) {
            Read { zones = Map.copyOf(zones); }
            String line(long finished, Function<String,String> alias) {
                if (geometry == null || zones.isEmpty()) return "창 " + window + " · 판독 없음";
                var quantities = geometry.keys().stream().filter(zones::containsKey)
                        .map(key -> alias.apply(key) + "=" + zones.get(key).remaining()).toList();
                String delta = at < finished ? "종료 " + (finished-at) + "ms 전" : "종료 +" + (at-finished) + "ms";
                return "창 " + window + " · " + delta + " · " + total(zones)
                        + " · " + String.join("·",quantities) + "\n  " + geometry.format(alias);
            }
        }

        private final long finished;
        private final int window;
        private final Read automatic;
        private final Map<String,DeliveryProgress.Zone> cumulative;
        private Read first, last, lastStable;
        private boolean complete;
        private String cancelled;
        private int samples, postScrolls;

        PassiveComparison(long finished,int window,Read automatic,Map<String,DeliveryProgress.Zone> cumulative) {
            this.finished = finished;
            this.window = window;
            this.automatic = automatic;
            this.cumulative = Map.copyOf(cumulative);
        }

        boolean capturing(long now) { return !complete && now >= finished && now-finished <= WINDOW_MS; }
        void finish() { complete = true; }
        void interrupt(String reason,long now) {
            if (capturing(now)) { cancelled = reason; complete = true; }
        }
        void scroll(long now) { if (capturing(now)) postScrolls++; }

        void observe(Read read,boolean stable) {
            if (!capturing(read.at())) return;
            if (read.window() != window) { interrupt("스마일마스터 창 변경",read.at()); return; }
            if (first == null) first = read;
            last = read;
            if (stable && !read.zones().isEmpty()) lastStable = read;
            samples++;
        }

        String report(Function<String,String> alias) {
            var out = new StringBuilder("자동 종료 직후 평소 판독 비교");
            if (automatic != null) out.append("\n자동 마지막 판독 · ").append(automatic.line(finished,alias));
            else out.append("\n자동 마지막 판독 · 자료 없음");
            out.append("\n자동 누적 결과 · ").append(total(cumulative));
            if (first != null) out.append("\n평소 판독 첫 조회 · ").append(first.line(finished,alias));
            if (last != null && !samePage(first,last)) out.append("\n평소 판독 마지막 조회 · ").append(last.line(finished,alias));
            if (lastStable != null) out.append("\n평소 판독 안정값 · ").append(lastStable.line(finished,alias));
            out.append("\n평소 판독 ").append(samples).append("회 / 종료 후 같은 창 스크롤 이벤트 ").append(postScrolls).append("회");
            if (cancelled != null) return out.append("\n비교 중단 · ").append(cancelled).toString();
            if (!complete) return out.append("\n비교 수집 중").toString();
            if (automatic == null || automatic.zones().isEmpty() || lastStable == null
                    || !samePage(lastStable,last)) return out.append("\n비교 미확정 · 두 경로의 최종 안정값이 필요").toString();
            if (postScrolls > 0) out.append("\n주의 · 관찰 중 이동 이벤트가 있어 동일 위치 여부는 영상과 대조 필요");
            var union = new LinkedHashMap<>(cumulative);
            union.putAll(lastStable.zones());
            return out.append(samePage(automatic,lastStable) ? "\n비교 · 두 판독의 구역 순서·수량·좌표가 같음"
                    : "\n비교 · 두 판독의 구역 순서·수량 또는 좌표가 다름")
                    .append("\n평소 판독과 자동 누적의 구역별 합산 예시(미적용) · ").append(total(union)).toString();
        }

        private static boolean samePage(Read a,Read b) {
            return a != null && b != null && a.window() == b.window() && a.zones().equals(b.zones())
                    && DeliverySwipeProbe.sameGeometry(a.geometry(),b.geometry(),2);
        }

        private static String total(Map<String,DeliveryProgress.Zone> zones) {
            return zones.isEmpty() ? "판독 없음" : zones.size() + "구역·"
                    + zones.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum() + "건";
        }
    }
}
