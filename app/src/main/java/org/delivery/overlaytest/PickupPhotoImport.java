package org.delivery.overlaytest;

import java.util.LinkedHashSet;
import java.util.List;

/** Analyzes one photograph at a time. Nothing combines the OCR text of different photographs. */
final class PickupPhotoImport {
    record Photo(int number, List<PickupBatchItem> items, List<String> notes) {
        static Photo failed(int number, String reason) { return new Photo(number, List.of(), List.of(reason)); }
        boolean needsRetry() { return !notes.isEmpty() || items.isEmpty(); }
    }

    static Photo analyze(int number, String raw, List<PickupDeliveryTable.Word> words, PickupRules rules) {
        if (raw == null || raw.isBlank()) return Photo.failed(number, "문자를 찾지 못했습니다.");
        if (raw.length() > 120_000) return Photo.failed(number, "문자가 너무 많습니다. 필요한 부분만 선택해 다시 인식하세요.");
        if (rules == null) return Photo.failed(number, "문자 분석 규칙을 불러오지 못했습니다.");
        var notes = new LinkedHashSet<String>();
        List<PickupBatchItem> items;
        var table = PickupDeliveryTable.read(words);
        if (table != null) {
            if (table.ambiguous()) return Photo.failed(number, "배송정보 표가 여러 개이거나 행이 겹칩니다. 한 표만 선택해 다시 인식하세요.");
            var item = new PickupText(rules).deliveryTableRecipient(table.cells());
            var original = new java.util.ArrayList<String>();
            for (String field : List.of("이름", "주소", "전화번호1", "전화번호2", "배송요청사항")) {
                if (table.cells().containsKey(field)) original.add(field + " " + table.cells().get(field));
            }
            String displayed = String.join("\n", original);
            if (displayed.length() <= 8000) item.sourceText = displayed;
            items = List.of(item);
        } else {
            var result = new BatchPickupParser(rules).parse(raw, false);
            items = result.items();
            notes.addAll(result.errors());
            if (items.isEmpty() && notes.isEmpty()) notes.add("수하인 정보를 찾지 못했습니다.");
        }
        for (var item : items) {
            var draft = new PickupBatch();
            for (String field : PickupText.PARTY_FIELDS) {
                String key = "r" + field;
                if (draft.contactIssue(item, key) != null) notes.add("수하인 " + field + " 확인 필요");
            }
        }
        return new Photo(number, List.copyOf(items), List.copyOf(notes));
    }

    private PickupPhotoImport() {}
}
