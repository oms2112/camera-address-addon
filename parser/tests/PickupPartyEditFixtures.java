package org.delivery.overlaytest;

import static org.delivery.overlaytest.PickupPartyEdit.Decision.*;

public final class PickupPartyEditFixtures {
    private static int checks;

    public static void main(String[] args) {
        String phone = "01000000123", detail = "(가상동) 가상빌라 302호";
        check(PickupPartyEdit.issue("전화번호1", phone, true).contains("원문과 대조"), "phone is blocked by analysis, not its format");
        check(PickupPartyEdit.issue("상세주소", detail, true).contains("원문과 대조"), "detail is blocked by analysis, not its format");
        check(PickupPartyEdit.decision("전화번호1", phone, phone, true) == CONFIRM, "same valid phone explicitly confirmed");
        check(PickupPartyEdit.decision("상세주소", detail, detail, true) == CONFIRM, "same valid detail explicitly confirmed");
        check(PickupPartyEdit.issue("전화번호1", phone, false) == null, "confirmed phone passes readiness");
        check(PickupPartyEdit.issue("상세주소", detail, false) == null, "confirmed detail passes readiness");
        check(PickupPartyEdit.decision("전화번호1", phone, phone, false) == KEEP, "normal unchanged save keeps provenance");
        String newPhone = "010-0000-0124", newDetail = "별관 2층 오른쪽 사무실";
        check(PickupPartyEdit.decision("전화번호1", phone, newPhone, true) == EDIT, "edited phone");
        check(PickupPartyEdit.decision("상세주소", detail, newDetail, true) == EDIT, "edited detail");
        check(PickupPartyEdit.issue("전화번호1", newPhone, false) == null, "edited phone revalidated");
        check(PickupPartyEdit.issue("상세주소", newDetail, false) == null, "edited free-form detail revalidated");
        String invalid = "010-0000-012";
        check(PickupPartyEdit.decision("전화번호1", invalid, invalid, true) == KEEP, "unchanged invalid number not confirmed");
        check(PickupPartyEdit.issue("전화번호1", invalid, true).contains("전화번호 형식"), "format error takes priority over analysis review");
        check(PickupPartyEdit.decision("전화번호1", phone, invalid, true) == EDIT, "invalid edit can be retained as a draft");
        check(PickupPartyEdit.issue("전화번호1", invalid, false).contains("전화번호 형식"), "manual source does not bypass validation");
        check(PickupPartyEdit.issue("상세주소", detail, false) == null, "phone error does not affect detail");
        check(PickupPartyEdit.issue("전화번호1", "", false).contains("필수"), "missing required phone remains blocked");
        check(PickupPartyEdit.issue("전화번호2", invalid, false).contains("전화번호 형식"), "supplied optional phone must also be valid");
        check(PickupPartyEdit.decision("상세주소", detail, "", true) == EDIT
                && PickupPartyEdit.issue("상세주소", "", false) == null, "optional detail can be cleared explicitly");
        check(PickupPartyEdit.decision("상세주소", "", "", true) == KEEP
                && PickupPartyEdit.issue("상세주소", "", true) != null, "unresolved missing candidate is not silently accepted");
        check(PickupPartyEdit.issue("전화번호2", "", false) == null, "ordinary optional phone can be blank");
        check(PickupPartyEdit.issue("기본주소", "경기도 시흥시 시청로 20", false) == null, "valid base address");
        check(PickupPartyEdit.issue("기본주소", "시청로 20", false).contains("기본주소"), "invalid base address has a specific reason");
        check(PickupPartyEdit.issue("이름", "입금완료", false).contains("이름"), "invalid name has its own reason");
        System.out.println(checks + " single pickup contact save/revalidation checks passed");
    }

    private static void check(boolean valid, String name) {
        if (!valid) throw new AssertionError(name);
        checks++;
    }
}
