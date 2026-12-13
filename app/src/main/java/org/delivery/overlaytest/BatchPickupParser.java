package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        var excluded = new ArrayList<PickupRecipientList.Range>();
        if (source.isBlank()) return new PickupBatchResult(List.of(), List.of("문자를 입력하세요."), false);
        if (source.length() > 240_000)
            return new PickupBatchResult(List.of(), List.of("원문이 너무 깁니다. 일부를 선택해 따로 분석해 주세요."), true);
        String original = source;
        source = PickupImportText.normalized(source);
        var shared = single ? new PickupBatchCommon.Result(source, Map.of(), Set.of(), List.of(), 0, false)
                : new PickupBatchCommon(rules, SEPARATOR).split(source);
        errors.addAll(shared.warnings());
        var blocks = new ArrayList<PickupRecipientList.Range>();
        var separator = SEPARATOR.matcher(shared.recipients());
        int next = 0;
        while (separator.find()) {
            blocks.add(new PickupRecipientList.Range(next, separator.start()));
            next = separator.end();
        }
        blocks.add(new PickupRecipientList.Range(next, shared.recipients().length()));
        boolean separated = blocks.size() > 1;
        boolean recipientList = false;
        boolean boundaryReview = false;
        for (var range : blocks) {
            String block = shared.recipients().substring(range.start(), range.end());
            if (block.isBlank()) continue;
            var marks = roleBoundaries(block);
            if (!single && marks.isEmpty()) {
                var recipients = PickupRecipientList.parse(block, rules);
                if (!recipients.items().isEmpty() || recipients.boundaryReview()) {
                    recipientList = true;
                    for (int i = 0; i < recipients.items().size(); i++) {
                        var item = recipients.items().get(i);
                        var span = recipients.ranges().get(i);
                        item.sourceRange = new PickupRecipientList.Range(range.start() + span.start(), range.start() + span.end());
                        items.add(item);
                    }
                    for (var lost : recipients.excluded())
                        excluded.add(new PickupRecipientList.Range(range.start() + lost.start(), range.start() + lost.end()));
                    if (recipients.boundaryReview() && recipients.excluded().isEmpty()) excluded.add(range);
                    boundaryReview |= recipients.boundaryReview();
                    if (recipients.needsReview() && !recipients.boundaryReview())
                        errors.add("확인이 필요한 수하인 정보가 있습니다. 원문과 접수 건을 확인하세요.");
                    continue;
                }
            }
            var segments = split(block, single, separated, marks);
            boolean mixed = marks.stream().anyMatch(Boundary::sender) && marks.stream().anyMatch(mark -> !mark.sender());
            if (!single && marks.size() > 1 && (segments.isEmpty() || mixed && marks.size() > 2)) {
                var recovery = recoverExplicit(block, marks);
                if (segments.isEmpty() || !recovery.segments().isEmpty() && recovery.excluded().isEmpty()
                        && recovery.segments().size() >= segments.size()) {
                    segments = recovery.segments();
                    for (var lost : recovery.excluded()) excluded.add(new PickupRecipientList.Range(range.start() + lost.start(), range.start() + lost.end()));
                    boundaryReview |= !recovery.excluded().isEmpty();
                }
            }
            if (segments.isEmpty()) {
                boundaryReview = true;
                if (excluded.stream().noneMatch(lost -> lost.start() >= range.start() && lost.end() <= range.end()))
                    excluded.add(range);
            }
            for (Segment segment : segments) {
                var segmentRange = new PickupRecipientList.Range(range.start()+segment.start(),range.start()+segment.end());
                if (segment.text().length() > 8_000) {
                    errors.add("한 건의 문자가 8,000자를 초과합니다. 원문에서 범위를 확인하세요.");
                    excluded.add(segmentRange);
                    continue;
                }
                var result = PickupText.parse(segment.text(), rules);
                var item = new PickupBatchItem(result, segment.sharedSender());
                if (result.ambiguousParties() || !item.hasAnalysis()) {
                    errors.add("송수하인 또는 접수 건을 구분할 수 없습니다. 원문을 확인하세요.");
                    excluded.add(segmentRange);
                }
                else if (!single && result.fields().keySet().stream().anyMatch(key -> key.startsWith("s"))
                        && result.fields().keySet().stream().noneMatch(key -> key.startsWith("r"))) {
                    errors.add("수하인 없이 보내는 사람만 있는 영역은 별도 접수 건으로 만들지 않았습니다. 공통 정보인지 원문을 확인하세요.");
                }
                else {
                    item.sourceRange = segmentRange;
                    items.add(item);
                }
            }
        }
        for (var item : items) {
            item.inheritImport(shared.values(), shared.uncertain());
            if (item.sourceRange != null && item.sourceRange.end() <= original.length()) {
                var range = item.sourceRange;
                if (range.end() - range.start() <= 8000) item.sourceText = original.substring(range.start(), range.end()).strip();
            }
        }
        if (boundaryReview)
            errors.add("접수 건 경계가 불명확한 부분은 자동으로 합치지 않았습니다. 원문에서 분리·병합을 확인하세요.");
        if (shared.expected() > 0 && shared.expected() != items.size())
            errors.add("원문에 명시된 " + shared.expected() + "건과 분석된 " + items.size() + "건이 다릅니다. 원문을 확인하세요.");
        if (single && items.size() != 1) errors.add("개별 추가에는 접수 문자 한 건만 넣어 주세요.");
        if (items.isEmpty() && errors.isEmpty()) errors.add("분석할 접수 정보가 없습니다.");
        return new PickupBatchResult(List.copyOf(items), List.copyOf(new java.util.LinkedHashSet<>(errors)),
                !single || !errors.isEmpty(), recipientList, shared.values(), shared.expected(), shared.scoped(), boundaryReview,
                List.copyOf(new java.util.LinkedHashSet<>(excluded)));
    }

    private record Boundary(int offset, boolean sender) {}
    private record Segment(String text, boolean sharedSender, int start, int end) {}
    private static Segment segment(String block, int start, int end) {
        return new Segment(block.substring(start,end), false, start, end);
    }
    private record Recovery(List<Segment> segments, List<PickupRecipientList.Range> excluded) {}

    private Recovery recoverExplicit(String block, List<Boundary> marks) {
        int n = marks.size();
        if (n > 500) return new Recovery(List.of(), List.of());
        // Edges represent complete contacts with disjoint evidence. Either one explicit
        // heading plus its inferred counterpart, or two complementary explicit headings.
        boolean[][] valid = new boolean[n][3];
        for (int i = 0; i < n; i++) for (int width = 1; width <= 2 && i + width <= n; width++) {
            if (width == 2 && marks.get(i).sender() == marks.get(i + 1).sender()) continue;
            int start = i == 0 ? 0 : marks.get(i).offset();
            int end = i + width < n ? marks.get(i + width).offset() : block.length();
            if (end - start > 8000) continue;
            var parsed = PickupText.parse(block.substring(start, end), rules);
            valid[i][width] = !parsed.ambiguousParties()
                    && List.of("s이름","s전화번호1","s기본주소","r이름","r전화번호1","r기본주소")
                    .stream().allMatch(key -> parsed.fields().containsKey(key) && !parsed.uncertain().contains(key));
        }
        int[] best = new int[n + 2];
        for (int i = n - 1; i >= 0; i--) {
            best[i] = best[i + 1];
            for (int width = 1; width <= 2; width++) if (valid[i][width])
                best[i] = Math.max(best[i], 1 + best[i + width]);
        }
        boolean[] reached = new boolean[n + 2], skipped = new boolean[n];
        boolean[][] possible = new boolean[n][3];
        reached[0] = true;
        for (int i = 0; i < n; i++) if (reached[i]) {
            if (best[i] == best[i + 1]) { skipped[i] = true; reached[i + 1] = true; }
            for (int width = 1; width <= 2; width++) if (valid[i][width] && best[i] == 1 + best[i + width]) {
                possible[i][width] = true;
                reached[i + width] = true;
            }
        }
        var recovered = new ArrayList<Segment>();
        var excluded = new ArrayList<PickupRecipientList.Range>();
        for (int i = 0; i < n;) {
            int start = i == 0 ? 0 : marks.get(i).offset();
            int width = possible[i][1] == possible[i][2] ? 0 : possible[i][1] ? 1 : 2;
            if (width > 0 && !skipped[i] && (i == 0 || !possible[i - 1][2])) {
                i += width;
                recovered.add(segment(block, start, i < n ? marks.get(i).offset() : block.length()));
            } else {
                i++;
                int end = i < n ? marks.get(i).offset() : block.length();
                if (!excluded.isEmpty() && excluded.get(excluded.size() - 1).end() == start)
                    start = excluded.remove(excluded.size() - 1).start();
                excluded.add(new PickupRecipientList.Range(start, end));
            }
        }
        return new Recovery(recovered, excluded);
    }

    private List<Boundary> roleBoundaries(String block) {
        var marks = new ArrayList<Boundary>();
        var matcher = roles.matcher(block);
        while (matcher.find()) {
            int end = matcher.end();
            while (end < block.length() && block.charAt(end) != '\n' && block.charAt(end) != '\r') end++;
            if (!PickupText.isTableHeader(block.substring(matcher.start(), end)))
                marks.add(new Boundary(matcher.start(), matcher.group(1) != null));
        }
        return marks;
    }

    private List<Segment> split(String block, boolean single, boolean separated, List<Boundary> marks) {
        long senders = marks.stream().filter(Boundary::sender).count();
        long receivers = marks.size() - senders;
        if (senders <= 1 && receivers <= 1) {
            if (!single && !separated && marks.isEmpty()) return List.of();
            return List.of(segment(block,0,block.length()));
        }
        if (single) return List.of();
        var segments = new ArrayList<Segment>();
        if (senders == 0 && receivers > 1) {
            for (int i = 0; i < marks.size(); i++)
                segments.add(segment(block, i == 0 ? 0 : marks.get(i).offset(),
                        i + 1 < marks.size() ? marks.get(i + 1).offset() : block.length()));
            return segments;
        }
        if (senders == 1 && receivers > 1 && marks.get(0).sender()) {
            String sender = block.substring(0, marks.get(1).offset());
            for (int i = 1; i < marks.size(); i++) {
                int start = marks.get(i).offset(), end = i + 1 < marks.size() ? marks.get(i + 1).offset() : block.length();
                segments.add(new Segment(sender + "\n" + block.substring(start, end), true, start, end));
            }
            return segments;
        }
        if (senders > receivers && marks.get(0).sender()) {
            int beginning = 0, inside = 0;
            for (int i = 1; i < marks.size(); i++) {
                Boundary next = marks.get(i);
                if (!next.sender()) {
                    if (++inside > 1) return List.of();
                } else {
                    segments.add(segment(block, beginning, next.offset()));
                    beginning = next.offset();
                    inside = 0;
                }
            }
            segments.add(segment(block, beginning, block.length()));
            return segments;
        }
        if (senders != receivers) return List.of();
        for (int i = 0; i < marks.size(); i += 2) {
            if (marks.get(i).sender() == marks.get(i + 1).sender()) return List.of();
            segments.add(segment(block, i == 0 ? 0 : marks.get(i).offset(),
                    i + 2 < marks.size() ? marks.get(i + 2).offset() : block.length()));
        }
        return segments;
    }
}
