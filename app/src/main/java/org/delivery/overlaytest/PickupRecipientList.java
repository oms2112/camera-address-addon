package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Finds boundaries only. The original substring for each row is analyzed by PickupText. */
final class PickupRecipientList {
    record Parsed(List<PickupBatchItem> items, boolean needsReview) {}
    private record Located(int offset, PickupText.RecipientLine evidence) {}
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    static Parsed parse(String block, PickupRules rules) {
        var engine = new PickupText(rules);
        var lines = new ArrayList<Located>();
        var breaks = LINE_BREAK.matcher(block);
        int offset = 0;
        while (offset < block.length()) {
            boolean more = breaks.find();
            String raw = block.substring(offset, more ? breaks.start() : block.length());
            if (raw.length() > 8_000 || lines.size() >= 2_000) return new Parsed(List.of(), true);
            var evidence = engine.recipientLine(raw);
            if (!evidence.gap()) lines.add(new Located(offset, evidence));
            offset = more ? breaks.end() : block.length();
        }
        if (lines.isEmpty()) return new Parsed(List.of(), false);
        var items = new ArrayList<PickupBatchItem>();
        int from = 0, lastAnchor = -1, address = -1, phone = -1;
        boolean named = false, review = false;
        for (int i = 0; i < lines.size(); i++) {
            var next = lines.get(i).evidence();
            boolean repeated = (next.address() && address >= 0) || (!next.phone().isEmpty() && phone >= 0);
            boolean credible = address >= 0 && (phone >= 0 || named) || phone >= 0 && named;
            if (repeated && credible) {
                int boundary = findBoundary(lines, i, lastAnchor);
                if (supportedRight(lines, boundary, i)) {
                    review |= append(block, rules, lines, from, boundary, items);
                    from = boundary;
                    lastAnchor = address = phone = -1;
                    named = boundary < i && lines.subList(boundary, i).stream().anyMatch(row -> !row.evidence().name().isEmpty());
                }
            }
            if (next.address()) address = i;
            if (!next.phone().isEmpty()) phone = i;
            if (next.hardAnchor()) lastAnchor = i;
            named |= !next.name().isEmpty();
        }
        review |= append(block, rules, lines, from, lines.size(), items);
        return new Parsed(List.copyOf(items), review);
    }

    private static int findBoundary(List<Located> lines, int current, int lastAnchor) {
        if (!lines.get(current).evidence().name().isEmpty()) return current;
        int index = current - 1;
        while (index > lastAnchor && lines.get(index).evidence().postal()
                && !lines.get(index).evidence().contact()) index--;
        if (index > lastAnchor && lines.get(index).evidence().bareName()) return index;
        return index < current - 1 ? index + 1 : current;
    }

    private static boolean supportedRight(List<Located> lines, int start, int anchor) {
        boolean address = false, phone = false, name = false;
        for (int i = start; i < lines.size() && i < start + 20; i++) {
            var evidence = lines.get(i).evidence();
            if (i > anchor && (evidence.address() && address || !evidence.phone().isEmpty() && phone)) break;
            address |= evidence.address();
            phone |= !evidence.phone().isEmpty();
            name |= !evidence.name().isEmpty();
            if (address && phone && name) return true;
            // A standalone row that already contains a name and a distinct hard anchor is
            // still useful as a partial item. Do not split at an isolated name.
            if (evidence.hardAnchor() && !evidence.name().isEmpty()) return true;
        }
        return false;
    }

    private static boolean append(String block, PickupRules rules, List<Located> lines, int from, int to,
                                  List<PickupBatchItem> items) {
        int start = from == 0 ? 0 : lines.get(from).offset();
        int end = to == lines.size() ? block.length() : lines.get(to).offset();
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
