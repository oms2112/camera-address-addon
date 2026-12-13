package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Finds boundaries only. The original substring for each row is analyzed by PickupText. */
final class PickupRecipientList {
    record Range(int start, int end) {}
    record Parsed(List<PickupBatchItem> items, boolean needsReview, boolean boundaryReview,
                  List<Range> ranges, List<Range> excluded) {
        Parsed(List<PickupBatchItem> items, boolean needsReview, boolean boundaryReview) {
            this(items, needsReview, boundaryReview, List.of(), List.of());
        }
    }
    private record Located(int offset, boolean blankBefore, PickupText.RecipientLine evidence) {}
    private record Edge(int end, int score, boolean contact) {}
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final int MAX_ROW_LINES = 22;

    static Parsed parse(String block, PickupRules rules) {
        var engine = new PickupText(rules);
        var lines = new ArrayList<Located>();
        var breaks = LINE_BREAK.matcher(block);
        int offset = 0;
        boolean blank = false;
        while (offset < block.length()) {
            boolean more = breaks.find();
            String raw = block.substring(offset, more ? breaks.start() : block.length());
            if (raw.length() > 8_000 || lines.size() >= 2_000) return new Parsed(List.of(), true, true);
            var evidence = engine.recipientLine(raw);
            if (!evidence.gap()) {
                lines.add(new Located(offset, blank, evidence));
                blank = false;
            } else blank |= raw.isBlank();
            offset = more ? breaks.end() : block.length();
        }
        int size = lines.size();
        if (size == 0) return new Parsed(List.of(), false, false);
        boolean[] fenced = independentParagraphs(lines);
        var graph = new ArrayList<List<Edge>>(size);
        for (int i = 0; i < size; i++) graph.add(candidates(lines, i, engine, fenced));
        int[] best = new int[size + 1];
        for (int i = size - 1; i >= 0; i--) {
            best[i] = graph.get(i).stream().mapToInt(edge -> edge.score() + best[edge.end()]).max().orElseThrow();
        }

        // A break crossed by any optimal interpretation is not a confirmed break.
        // Retain complete, agreed ranges outside the disputed portion.
        boolean[] reachable = new boolean[size + 1];
        int[] crossing = new int[size + 1];
        reachable[0] = true;
        for (int i = 0; i < size; i++) if (reachable[i]) {
            for (Edge edge : graph.get(i)) if (edge.score() + best[edge.end()] == best[i]) {
                reachable[edge.end()] = true;
                if (edge.end() > i + 1) {
                    crossing[i + 1]++;
                    crossing[edge.end()]--;
                }
            }
        }
        var items = new ArrayList<PickupBatchItem>();
        var ranges = new ArrayList<Range>();
        var excluded = new ArrayList<Range>();
        boolean review = false, boundaryReview = false;
        int from = 0, active = 0;
        for (int end = 1; end <= size; end++) {
            active += crossing[end];
            if (active != 0) continue;
            final int last = end, first = from;
            int start = from == 0 ? 0 : lines.get(from).offset();
            int finish = end == size ? block.length() : lines.get(end).offset();
            var edge = graph.get(first).stream().filter(e -> e.end() == last && e.contact()
                    && e.score() + best[last] == best[first]).findFirst();
            if (edge.isPresent() && graph.get(from).stream().filter(e -> e.score() + best[e.end()] == best[first]).count() == 1) {
                int count = items.size();
                review |= append(block, rules, start, finish, items);
                if (items.size() > count) ranges.add(new Range(start, finish));
                else excluded.add(new Range(start, finish));
            }
            else if (lines.subList(from, end).stream().anyMatch(line -> line.evidence().contact())) {
                boundaryReview = true;
                excluded.add(new Range(start, finish));
            }
            from = end;
        }
        return new Parsed(List.copyOf(items), review || boundaryReview, boundaryReview, List.copyOf(ranges), List.copyOf(excluded));
    }

    // A blank line alone is weak evidence. Independent name+address groups on both
    // sides make it an ownership boundary, including when one phone is malformed.
    private static boolean[] independentParagraphs(List<Located> lines) {
        boolean[] fenced = new boolean[lines.size()];
        int from = 0;
        boolean previous = false;
        while (from < lines.size()) {
            int end = from;
            int names = 0, addresses = 0;
            do {
                var row = lines.get(end).evidence();
                if (!row.name().isEmpty()) names++;
                if (row.address()) addresses++;
                end++;
            } while (end < lines.size() && !lines.get(end).blankBefore());
            boolean independent = names >= 1 && addresses == 1;
            fenced[from] = previous && independent;
            previous = independent;
            from = end;
        }
        return fenced;
    }

    private static List<Edge> candidates(List<Located> lines, int from, PickupText engine, boolean[] fenced) {
        var edges = new ArrayList<Edge>();
        edges.add(new Edge(from + 1, 0, false));
        boolean address = false, phone = false, name = false;
        boolean strongName = false;
        int phoneCount = 0, phoneAt = -2;
        int nearby = 0;
        for (int i = from; i < lines.size() && i < from + MAX_ROW_LINES; i++) {
            if (i > from && fenced[i]) break;
            var part = lines.get(i).evidence();
            boolean newPhone = !part.phone().isEmpty(), invalidPhone = part.phoneReview() && !part.secondary();
            boolean newName = !part.name().isEmpty();
            if (address && phone && name && engine.trailingProductCandidate(part,
                    i + 1 < lines.size() && !lines.get(i + 1).evidence().cargo().isEmpty(), strongName)) {
                newName = false;
                nearby += 3;
            }
            boolean paired = newPhone && phone && phoneCount == 1 && part.phone2().isEmpty()
                    && (part.secondary() || i == phoneAt + 1 && !part.address() && !newName
                        && !lines.get(i).blankBefore() && !lines.get(phoneAt).evidence().address());
            if (part.address() && address || newPhone && phone && !paired || invalidPhone && phone || newName && name) break;
            if (newPhone || invalidPhone) {
                phoneAt = i;
                phoneCount += part.phone2().isEmpty() ? 1 : 2;
                if (paired) nearby += 2;
            }
            if (!part.contact()) {
                if (!part.detail().isEmpty()) nearby += address ? 3 : -2;
                if (!part.cargo().isEmpty()) nearby += address || phone || name ? 2 : -1;
                if (part.postal()) nearby += address ? 1 : 2;
                if (part.detail().isEmpty() && part.cargo().isEmpty() && !part.postal())
                    nearby += address || phone ? 1 : -1;
            }
            address |= part.address();
            phone |= newPhone || invalidPhone;
            name |= newName;
            if (newName) strongName = part.named() || part.hardAnchor() || PickupText.structuredName(part.name());
            if (!address && !phone) continue;
            int signals = (address ? 1 : 0) + (phone ? 1 : 0) + (name ? 1 : 0);
            int score = (signals == 3 ? 100 : signals == 2 ? 30 : 5) + nearby;
            if (from > 0 && lines.get(from).blankBefore() && signals > 1) score++;
            // A single phone alone is evidence, not an independent shipment.
            if (signals > 1 || address) edges.add(new Edge(i + 1, score, true));
        }
        return edges;
    }

    private static boolean append(String block, PickupRules rules, int start, int end, List<PickupBatchItem> items) {
        if (end - start > 8_000) return true;
        var result = PickupText.parse(block.substring(start, end), rules);
        var fields = result.fields();
        boolean anchored = fields.containsKey("r기본주소") || fields.containsKey("r전화번호1");
        boolean named = fields.containsKey("r이름");
        if (!anchored || result.ambiguousParties()) return true;
        items.add(new PickupBatchItem(result, false));
        return !named || !fields.containsKey("r기본주소") || !fields.containsKey("r전화번호1") || !result.uncertain().isEmpty();
    }

    private PickupRecipientList() {}
}
