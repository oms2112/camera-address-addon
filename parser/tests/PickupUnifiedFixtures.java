package org.delivery.overlaytest;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** All names, phone numbers and table layouts here are synthetic. */
public final class PickupUnifiedFixtures {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path rulesPath = Path.of(args[0]);
        var rules = PickupRules.read(Files.readString(rulesPath.resolve("parser_rules.json")),
                Files.readString(rulesPath.resolve("address_rules.json")));
        review();
        pictures(rules);
        directEntry();
        System.out.println(checks + " unified pickup, per-field review and photo layout checks passed");
    }

    private static void review() {
        var batch = new PickupBatch();
        common(batch);
        String phone = "01000000111", detail = "가상빌라 302호";
        var item = PickupBatchItem.recipient(Map.of("r이름", "가상 수신", "r기본주소", "서울 중구 세종대로 110",
                "r전화번호1", phone, "r상세주소", detail), Set.of("r전화번호1", "r상세주소"));
        check(batch.add(List.of(item)) && item.expanded && item.selected, "single card is expanded and selected");
        check(batch.selectedReady() == 0 && batch.prepaid(i -> true).orders() == 0, "pending fields excluded from start and settlement");
        item.saveContact("r전화번호1", phone, false);
        item.saveContact("r상세주소", detail, false);
        check(item.uncertain("r전화번호1") && item.uncertain("r상세주소"), "unchanged save without confirmation keeps both warnings");
        item.saveContact("r전화번호1", phone, true);
        check(!item.uncertain("r전화번호1") && item.confirmed("r전화번호1")
                && item.uncertain("r상세주소"), "same-value confirmation affects only the acknowledged field");
        check(batch.selectedReady() == 0 && batch.issues(item).equals(List.of("수하인 상세주소")), "remaining detail still blocks");
        item.saveContact("r상세주소", detail, true);
        check(batch.selectedReady() == 1 && batch.issues(item).isEmpty() && batch.prepaid(i -> true).won().equals("4000"),
                "confirming both fields updates readiness and settlement");
        check(PickupBatch.startLabel(batch.selectedReady()).equals("1건 접수 시작"), "single start label");

        var editedBatch = new PickupBatch();
        common(editedBatch);
        var edited = PickupBatchItem.recipient(Map.of("r이름", "가상 수신", "r기본주소", "서울 중구 세종대로 110",
                "r전화번호1", phone, "r상세주소", detail), Set.of("r전화번호1", "r상세주소"));
        editedBatch.add(List.of(edited));
        edited.saveContact("r전화번호1", "01000000122", false);
        edited.saveContact("r상세주소", "2층 검수실", false);
        check(editedBatch.issues(edited).isEmpty() && editedBatch.origin(edited, "r전화번호1").contains("직접 수정"), "direct edit recomputes validation");
        edited.saveContact("r전화번호1", "0100000012", false);
        check(editedBatch.issues(edited).equals(List.of("수하인 전화번호1"))
                && editedBatch.contactIssue(edited, "r전화번호1").contains("전화번호 형식"), "invalid replacement is still blocked with specific reason");
        edited.saveContact("r전화번호1", "", false);
        check(editedBatch.contactIssue(edited, "r전화번호1").contains("필수"), "blank replacement is still blocked");
    }

    private static void pictures(PickupRules rules) {
        var primary = picture(false);
        var secondary = picture(true);
        var first = PickupPhotoImport.analyze(1, "왼쪽 전체 라벨 먼저, 오른쪽 전체 값 다음", primary, rules);
        var second = PickupPhotoImport.analyze(2, "순서대로 읽을 수 없는 OCR 원문", secondary, rules);
        var broken = PickupPhotoImport.analyze(3, null, List.of(), rules);
        check(first.items().size() == 1 && second.items().size() == 1, "two independent tables yield two cards");
        check(broken.number() == 3 && broken.items().isEmpty() && !broken.notes().isEmpty(), "failed photo stays separately indexed");
        var a = first.items().get(0);
        var b = second.items().get(0);
        var batch = new PickupBatch();
        check(batch.add(List.of(a, b)) && !a.expanded && !b.expanded, "multiple cards use list defaults");
        check(batch.get(a, "r이름").equals("가상 첫수신") && batch.get(b, "r이름").equals("가상 둘수신 님"), "names remain isolated");
        check(batch.get(a, "r전화번호1").equals("01000000201") && batch.get(b, "r전화번호1").equals("01000000202"), "phone1 remains isolated");
        check(batch.get(a, "r전화번호2").isEmpty() && batch.get(b, "r전화번호2").equals("0510000202"), "blank and populated phone2 rows");
        check(batch.get(a, "r기본주소").equals("서울 중구 세종대로 110")
                && batch.get(b, "r기본주소").equals("부산 연제구 중앙대로 1001"), "wrapped base addresses without postcodes");
        check(batch.get(a, "r상세주소").equals("(가상동) 가상빌라 101동 201호")
                && batch.get(b, "r상세주소").equals("검증아파트 202동 302호"), "building and unit preserved");
        check(batch.get(a, "배송요청사항").isEmpty() && batch.requestForForm(a).equals("없음")
                && batch.get(b, "배송요청사항").equals("집 앞에 놔주세요"), "blank message does not borrow dispatch instruction or fall back");
        check(batch.get(a, "s이름").isEmpty() && batch.get(b, "상품명").isEmpty()
                && batch.issues(a).equals(List.of("송하인 이름", "송하인 전화번호1", "송하인 기본주소", "상품명")),
                "no sender or cargo invented");
        common(batch);
        check(batch.selectedReady() == 2 && PickupBatch.startLabel(batch.selectedReady()).equals("2건 접수 시작"), "common values complete both cards");
        b.selected = false;
        check(batch.prepaid(i -> true).orders() == 1, "unselected photo excluded from settlement");
        a.selected = false;
        batch.remove(b);
        check(a.selected && a.expanded && batch.selectedReady() == 1, "surviving single card is selected and opens");
        var adjusted = new ArrayList<>(primary);
        adjusted.replaceAll(w -> w.text().equals("010-0000-0201")
                ? new PickupDeliveryTable.Word("O1O-OOOO-0201", w.left(), w.top(), w.right(), w.bottom()) : w);
        var suggested = PickupPhotoImport.analyze(1, "표 OCR 후보", adjusted, rules).items().get(0);
        check(suggested.local("r전화번호1").equals("01000000201") && suggested.uncertain("r전화번호1"), "uncertain OCR phone needs confirmation");
        var duplicateTable = new ArrayList<>(primary);
        primary.forEach(w -> duplicateTable.add(new PickupDeliveryTable.Word(w.text(), w.left(), w.top()+500, w.right(), w.bottom()+500)));
        check(PickupPhotoImport.analyze(1, "겹친 표", duplicateTable, rules).items().isEmpty(), "ambiguous table not flattened");
        var ordinary = PickupPhotoImport.analyze(4, "받는 사람: 테스트 수신\n전화번호: 010-0000-0203\n주소: 대전 서구 둔산로 100\n상세주소: 1층 검수실", List.of(), rules);
        check(ordinary.items().size() == 1 && ordinary.items().get(0).local("r전화번호1").equals("01000000203"), "ordinary photo goes through the common parser");
        check(ordinary.items().get(0).sourceText.contains("1층 검수실"), "reviewable source preserved");
        var text = new BatchPickupParser(rules).parse("가상 일인\n010-0000-0241\n서울 중구 세종대로 110\n\n가상 이인\n010-0000-0242\n대전 서구 둔산로 100", false);
        check(text.items().size() == 2, "single intake also accepts multi-record text");
        for (int i = 1; i < PickupBatch.LIMIT; i++) check(batch.add(List.of(new PickupBatchItem())), "space before capacity");
        check(!batch.add(List.of(b)) && batch.items().size() == PickupBatch.LIMIT && b.local("r이름").equals("가상 둘수신 님"),
                "over-capacity photo can be kept outside the list");
    }

    private static List<PickupDeliveryTable.Word> picture(boolean second) {
        var words = new ArrayList<PickupDeliveryTable.Word>();
        put(words, 25, 20, "배송정보");
        put(words, 25, 58, "수취인명"); put(words, 200, 57, second ? "가상 둘수신 님" : "가상 첫수신");
        put(words, 25, 116, "배송지"); put(words, 65, 116, "주소");
        put(words, 200, 94, second ? "47599 부산 연제구" : "(12345) 서울 중구");
        put(words, 200, 116, second ? "중앙대로 1001" : "세종대로 110");
        put(words, 201, 140, second ? "검증아파트 202동 302호" : "(가상동) 가상빌라 101동 201호");
        put(words, 25, 179, "연락처"); put(words, 61, 179, "1");
        put(words, 200, 178, second ? "010-0000-0202" : "010-0000-0201");
        put(words, 25, 216, "연락처2"); if (second) put(words, 200, 215, "051-000-0202");
        put(words, 25, 251, "배송메시지"); if (second) put(words, 200, 251, "문 앞에 놔주세요");
        put(words, 25, 288, "배송방법"); put(words, 200, 288, "택배 · 010-0000-9999");
        put(words, 25, 325, "오늘출발"); put(words, 200, 325, "대상");
        put(words, 25, 362, "발송기한"); put(words, 200, 362, "테스트 발송 시간");
        java.util.Collections.reverse(words);
        return words;
    }

    private static void directEntry() {
        String amount = "화물가액", request = "배송요청사항", defaultRequest = "배송 전 연락바랍니다.";
        var batch = new PickupBatch();
        var item = PickupBatchItem.directDraft();
        item.edit("r이름", "검수 수신인");
        item.edit("r전화번호1", "01000000421");
        item.edit("r기본주소", "서울 중구 세종대로 110");
        item.edit("상품명", "검증용 서류");
        batch.add(List.of(item));
        var amountDraft = batch.optionalCargoDraft(item, amount);
        var requestDraft = batch.optionalCargoDraft(item, request);
        check(amountDraft.inputValue().isEmpty() && amountDraft.inputHint().equals("400000"), "new amount is blank with default hint");
        check(requestDraft.inputValue().isEmpty() && requestDraft.inputHint().equals(defaultRequest), "new request is blank with default hint");
        batch.saveCargoDraft(item, amount, amountDraft);
        batch.saveCargoDraft(item, request, requestDraft);
        check(!item.explicit(amount) && !item.explicit(request), "no local override written for untouched blank fields");
        check(batch.get(item, amount).equals("400000") && batch.origin(item, amount).equals("기본값"), "effective default amount has default origin");
        check(batch.requestForForm(item).equals(defaultRequest) && batch.origin(item, request).equals("기본값"), "effective default request has default origin");
        check(batch.optionalCargoDraft(item, amount).inputValue().isEmpty()
                && batch.optionalCargoDraft(item, request).inputValue().isEmpty(), "defaults remain blank on reopening");

        batch.setCommon(amount, "550000");
        batch.setCommon(request, "문 앞에 놔주세요");
        check(batch.optionalCargoDraft(item, amount).inputValue().isEmpty() && batch.optionalCargoDraft(item, amount).inputHint().equals("550000"),
                "common amount is separate from the direct editor");
        check(batch.optionalCargoDraft(item, request).inputValue().isEmpty() && batch.requestForForm(item).equals("문 앞에 놔주세요"),
                "common request applies without filling editor");
        amountDraft = batch.optionalCargoDraft(item, amount);
        amountDraft.editInput("123456", false);
        requestDraft = batch.optionalCargoDraft(item, request);
        requestDraft.editInput("없음", true);
        batch.saveCargoDraft(item, amount, amountDraft);
        batch.saveCargoDraft(item, request, requestDraft);
        check(batch.optionalCargoDraft(item, amount).inputValue().equals("123456")
                && batch.origin(item, amount).contains("직접 수정"), "manual amount survives reopening");
        check(batch.optionalCargoDraft(item, request).inputValue().equals("없음") && batch.requestForForm(item).equals("없음"),
                "explicit none survives common and default settings");
        requestDraft = batch.optionalCargoDraft(item, request);
        requestDraft.editInput("별관에 맡겨주세요", true);
        batch.saveCargoDraft(item, request, requestDraft);
        check(batch.optionalCargoDraft(item, request).inputValue().equals("별관에 맡겨주세요")
                && batch.requestForForm(item).equals("별관에 맡겨주세요"), "manual custom request survives reopening");
        for (String invalid : List.of("9999", "0", "-400000", "40.5", "abc")) {
            var bad = batch.optionalCargoDraft(item, amount);
            bad.editInput(invalid, false);
            check(bad.declaredValueIssue() != null && bad.inputValue().equals(invalid), "invalid explicit amount is not replaced");
        }
        var restored = batch.optionalCargoDraft(item, amount);
        restored.editInput("", false);
        batch.saveCargoDraft(item, amount, restored);
        check(batch.get(item, amount).equals("550000") && batch.optionalCargoDraft(item, amount).inputValue().isEmpty(), "clearing direct amount reuses common");
        requestDraft = batch.optionalCargoDraft(item, request);
        requestDraft.inherit();
        batch.saveCargoDraft(item, request, requestDraft);
        check(batch.requestForForm(item).equals("문 앞에 놔주세요"), "clearing direct request reuses common");
        batch.setCommon(amount, "");
        batch.setCommon(request, "");
        check(batch.requestForForm(item).equals(defaultRequest) && batch.get(item, amount).equals("400000"), "no common and no override restores defaults");
        var photo = PickupBatchItem.recipient(Map.of(), Set.of());
        photo.emptyDeliveryMessage();
        check(batch.optionalCargoDraft(photo, request).inputHint().isEmpty() && batch.requestForForm(photo).equals("없음"), "blank photographed row keeps source semantics");

        check(item.choosesSender() && !item.usesCommonSender() && batch.get(item, "s이름").isEmpty(), "new manual sender is direct with blank fields");
        batch.setCommon("s이름", "검수 공통인");
        batch.setCommon("s전화번호1", "01000000422");
        batch.setCommon("s기본주소", "경기 시흥시 시청로 20");
        check(batch.get(item, "s이름").isEmpty() && batch.selectedReady() == 0, "unchecked does not borrow a configured sender");
        item.saveContact("s이름", "검수 개별인", false);
        item.saveContact("s전화번호1", "01000000423", false);
        item.saveContact("s기본주소", "대전 서구 둔산로 100", false);
        item.saveContact("s상세주소", "2층 검수실", false);
        check(batch.selectedReady() == 1 && batch.origin(item, "s이름").contains("직접 수정"), "direct sender is ready");
        item.useCommonSender(true);
        check(batch.get(item, "s이름").equals("검수 공통인") && batch.get(item, "s전화번호1").equals("01000000422")
                && batch.get(item, "s상세주소").isEmpty(), "checked uses one complete source with no mixing");
        check(batch.origin(item, "s이름").equals("공통값") && batch.selectedReady() == 1, "checked common sender is ready and marked");
        batch.setCommon("s이름", "검수 변경인");
        check(batch.get(item, "s이름").equals("검수 변경인"), "checked reflects later changes to common information");
        item.useCommonSender(false);
        check(batch.get(item, "s이름").equals("검수 개별인") && batch.get(item, "s전화번호1").equals("01000000423")
                && batch.get(item, "s상세주소").equals("2층 검수실"), "unchecking restores the earlier individual sender");
        item.useCommonSender(true);
        batch.setCommon("s전화번호1", "");
        check(PickupBatch.COMMON_SENDER_INCOMPLETE.equals(batch.commonSenderIssue()) && batch.selectedReady() == 0,
                "partially configured sender cannot borrow the hidden phone number");
        batch.setCommon("s이름", "");
        batch.setCommon("s기본주소", "");
        check(PickupBatch.COMMON_SENDER_MISSING.equals(batch.commonSenderIssue()) && batch.selectedReady() == 0,
                "missing common sender is reported and cannot start");
        check(batch.get(item, "s이름").isEmpty() && batch.get(item, "s전화번호1").isEmpty()
                && item.local("s이름").equals("검수 개별인"), "missing common sender does not restore local values while checked");
        item.useCommonSender(false);
        check(batch.selectedReady() == 1 && batch.get(item, "s이름").equals("검수 개별인"), "unchecking restores readiness");
    }

    private static void put(List<PickupDeliveryTable.Word> words, int x, int y, String value) {
        words.add(new PickupDeliveryTable.Word(value, x, y, x + value.length() * 8, y + 16));
    }
    private static void common(PickupBatch batch) {
        batch.setCommon("s이름", "가상 발신");
        batch.setCommon("s전화번호1", "01000003000");
        batch.setCommon("s기본주소", "경기 시흥시 시청로 20");
        batch.setCommon("상품명", "검수용 서류");
    }
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }
}
