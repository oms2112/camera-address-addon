package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pairs OCR cells within one screenshot. Coordinates are in the recognized bitmap. */
final class PickupDeliveryTable {
    record Word(String text, int left, int top, int right, int bottom) {
        double center() { return (top + bottom) / 2.0; }
    }
    record Match(Map<String, String> cells, boolean ambiguous) {}
    private record Row(int band, String key, int left, int end, int labelWords) {}

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("수취인명", "이름"), Map.entry("배송지주소", "주소"),
            Map.entry("연락처1", "전화번호1"), Map.entry("연락처2", "전화번호2"),
            Map.entry("배송메시지", "배송요청사항"), Map.entry("배송방법", "·배송방법"),
            Map.entry("오늘출발", "·오늘출발"), Map.entry("오늘출발여부", "·오늘출발"),
            Map.entry("발송기한", "·발송기한"), Map.entry("배송정보", "·배송정보"),
            Map.entry("우편번호", "·우편번호"));

    static Match read(List<Word> input) {
        if (input.isEmpty() || input.size() > 3000) return null;
        var words = input.stream().filter(w -> !w.text().isBlank() && w.right() > w.left() && w.bottom() > w.top())
                .sorted(Comparator.comparingDouble(Word::center).thenComparingInt(Word::left)).toList();
        if (words.isEmpty()) return null;
        var heights = words.stream().map(w -> w.bottom() - w.top()).sorted().toList();
        double height = Math.max(4, heights.get(heights.size() / 2));
        var bands = new ArrayList<List<Word>>();
        double baseline = Double.NEGATIVE_INFINITY;
        for (var word : words) {
            if (word.center() > baseline + height * .55) {
                bands.add(new ArrayList<>());
                baseline = word.center();
            }
            bands.get(bands.size() - 1).add(word);
        }
        bands.forEach(b -> b.sort(Comparator.comparingInt(Word::left)));
        var labels = new ArrayList<Row>();
        for (int i = 0; i < bands.size(); i++) {
            var band = bands.get(i);
            String text = "";
            Row best = null;
            for (int j = 0; j < Math.min(4, band.size()); j++) {
                Word word = band.get(j);
                if (j > 0 && word.left() - band.get(j - 1).right() > height * 1.35) break;
                text += PickupAddress.compact(word.text()).replaceAll("[:：*]", "");
                String key = LABELS.get(text);
                if (key != null) best = new Row(i, key, band.get(0).left(), word.right(), j + 1);
            }
            if (best != null) labels.add(best);
        }
        // A table must have independent recipient/address/primary contact labels in the same left column.
        var columns = new ArrayList<List<Row>>();
        for (var name : labels) {
            if (!name.key().equals("이름")) continue;
            var column = labels.stream().filter(row -> Math.abs(row.left() - name.left()) <= 2.25 * height).toList();
            if (column.stream().anyMatch(row -> row.key().equals("주소"))
                    && column.stream().anyMatch(row -> row.key().equals("전화번호1")) && !columns.contains(column))
                columns.add(column);
        }
        if (columns.isEmpty()) return null;
        if (columns.size() > 1) return new Match(Map.of(), true);
        var rows = columns.get(0);
        var keys = new java.util.HashSet<String>();
        if (rows.stream().filter(row -> !row.key().startsWith("·")).anyMatch(row -> !keys.add(row.key())))
            return new Match(Map.of(), true);

        double divider = rows.stream().filter(r -> !r.key().startsWith("·"))
                .mapToInt(Row::end).max().orElseThrow() + .20 * height;
        var cells = new LinkedHashMap<String, String>();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.key().startsWith("·")) continue;
            int from = row.band(), to = row.band();
            if (row.key().equals("주소")) {
                // The left label can be vertically centered while the right address wraps.
                // Do not occupy the band of another label even when that row has no value.
                from = i > 0 ? rows.get(i - 1).band() + 1 : row.band();
                to = i + 1 < rows.size() ? rows.get(i + 1).band() - 1 : Math.min(row.band() + 3, bands.size() - 1);
            }
            var lines = new ArrayList<String>();
            for (int j = from; j <= to; j++) {
                var band = bands.get(j);
                int first = j == row.band() ? row.labelWords() : 0;
                String line = band.subList(first, band.size()).stream().filter(word -> word.left() >= divider)
                        .map(Word::text).collect(java.util.stream.Collectors.joining(" ")).strip();
                if (!line.isEmpty()) lines.add(line);
            }
            cells.put(row.key(), String.join("\n", lines));
        }
        return new Match(Map.copyOf(cells), false);
    }

    private PickupDeliveryTable() {}
}
