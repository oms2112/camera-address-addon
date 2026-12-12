package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class BatchPickupParser {
    private static final Pattern SEPARATOR = Pattern.compile("(?m)^\\h*(?:[-=─]{3,}|(?:제\\h*)?[0-9]{1,3}\\h*번\\h*(?:접수)?\\h*[:：]?)\\h*$");
    private final PickupRules rules;
    private final Pattern roles;

    BatchPickupParser(PickupRules rules) {
        this.rules = rules;
        roles = Pattern.compile("(?m)^\\h*(?:[■●•*]\\h*)?(?:(" + rules.roleAlternatives(true)
                + ")|(" + rules.roleAlternatives(false) + "))(?=$|[\\s:：=]|[은는]\\s)");
    }

    PickupBatchResult parse(String source, boolean single) {
        var items = new ArrayList<PickupBatchItem>();
        var errors = new ArrayList<String>();
        if (source.isBlank()) return new PickupBatchResult(List.of(), List.of("문자를 입력하세요."), false);
        if (source.length() > 240_000)
            return new PickupBatchResult(List.of(), List.of("원문이 너무 깁니다. 일부를 선택해 따로 분석해 주세요."), true);
        String[] blocks = SEPARATOR.split(source);
        boolean separated = SEPARATOR.matcher(source).find();
        boolean recipientList = false;
        for (String block : blocks) {
            if (block.isBlank()) continue;
            var marks = roleBoundaries(block);
            if (!single && marks.isEmpty()) {
                var recipients = PickupRecipientList.parse(block, rules);
                if (!recipients.items().isEmpty()) {
                    recipientList = true;
                    items.addAll(recipients.items());
                    if (recipients.needsReview()) errors.add("확인이 필요한 수하인 정보가 있습니다. 원문과 접수 건을 확인하세요.");
                    continue;
                }
            }
            var segments = split(block, single, separated, marks);
            if (segments.isEmpty()) errors.add("접수 건 경계가 불명확합니다. 각 건 사이에 ---를 넣거나 개별 추가를 이용하세요.");
            for (Segment segment : segments) {
                if (segment.text().length() > 8_000) {
                    errors.add("한 건의 문자가 8,000자를 초과합니다. 원문에서 범위를 확인하세요.");
                    continue;
                }
                var result = PickupText.parse(segment.text(), rules);
                var item = new PickupBatchItem(result, segment.sharedSender());
                if (result.ambiguousParties() || !item.hasAnalysis()) errors.add("송수하인 또는 접수 건을 구분할 수 없습니다. 원문을 확인하세요.");
                else items.add(item);
            }
        }
        if (single && items.size() != 1) errors.add("개별 추가에는 접수 문자 한 건만 넣어 주세요.");
        if (items.isEmpty() && errors.isEmpty()) errors.add("분석할 접수 정보가 없습니다.");
        return new PickupBatchResult(List.copyOf(items), List.copyOf(errors), !single || !errors.isEmpty(), recipientList);
    }

    private record Boundary(int offset, boolean sender) {}
    private record Segment(String text, boolean sharedSender) {}

    private List<Boundary> roleBoundaries(String block) {
        var marks = new ArrayList<Boundary>();
        var matcher = roles.matcher(block);
        while (matcher.find()) {
            int end = matcher.end();
            while (end < block.length() && block.charAt(end) != '\n' && block.charAt(end) != '\r') end++;
            if (!PickupRecipientList.isTableHeader(block.substring(matcher.start(), end)))
                marks.add(new Boundary(matcher.start(), matcher.group(1) != null));
        }
        return marks;
    }

    private List<Segment> split(String block, boolean single, boolean separated, List<Boundary> marks) {
        long senders = marks.stream().filter(Boundary::sender).count();
        long receivers = marks.size() - senders;
        if (senders <= 1 && receivers <= 1) {
            if (!single && !separated && marks.size() < 2 && receivers == 0) return List.of();
            return List.of(new Segment(block, false));
        }
        if (single) return List.of();
        var segments = new ArrayList<Segment>();
        if (senders == 0 && receivers > 1) {
            for (int i = 0; i < marks.size(); i++)
                segments.add(new Segment(block.substring(i == 0 ? 0 : marks.get(i).offset(),
                        i + 1 < marks.size() ? marks.get(i + 1).offset() : block.length()), false));
            return segments;
        }
        if (senders == 1 && receivers > 1 && marks.get(0).sender()) {
            String sender = block.substring(0, marks.get(1).offset());
            for (int i = 1; i < marks.size(); i++)
                segments.add(new Segment(sender + "\n" + block.substring(marks.get(i).offset(),
                        i + 1 < marks.size() ? marks.get(i + 1).offset() : block.length()), true));
            return segments;
        }
        if (senders != receivers) return List.of();
        boolean senderFirst = marks.get(0).sender();
        for (int i = 0; i < marks.size(); i += 2) {
            if (marks.get(i).sender() != senderFirst || marks.get(i + 1).sender() == senderFirst) return List.of();
            segments.add(new Segment(block.substring(i == 0 ? 0 : marks.get(i).offset(),
                    i + 2 < marks.size() ? marks.get(i + 2).offset() : block.length()), false));
        }
        return segments;
    }
}
