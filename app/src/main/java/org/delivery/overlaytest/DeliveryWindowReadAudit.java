package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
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
}
