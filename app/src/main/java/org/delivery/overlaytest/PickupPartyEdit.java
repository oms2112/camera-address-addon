package org.delivery.overlaytest;

final class PickupPartyEdit {
    enum Decision { KEEP, CONFIRM, EDIT }

    private PickupPartyEdit() {}

    static boolean required(String field) {
        return switch (field) {
            case "이름", "전화번호1", "기본주소" -> true;
            default -> false;
        };
    }

    static String valueIssue(String field, String value) {
        if (value.isEmpty()) return required(field) ? "필수 입력 항목입니다." : null;
        return switch (field) {
            case "이름" -> PickupText.usableName(value) ? null : "이름 또는 업체명을 확인해 주세요.";
            case "전화번호1", "전화번호2" -> PickupText.normalizedPhone(value).isEmpty()
                    ? "전화번호 형식이 올바르지 않습니다. 전체 번호를 확인해 주세요." : null;
            case "기본주소" -> {
                var address = PickupAddress.parse(value);
                yield address == null || address.province().isEmpty()
                        ? "시·도와 시·군·구를 포함한 도로명 또는 지번 기본주소를 확인해 주세요." : null;
            }
            // Optional free-form detail. Address-result matching still runs in PickupAddressTest.
            default -> null;
        };
    }

    static String issue(String field, String value, boolean analysisReview) {
        String invalid = valueIssue(field, value);
        if (invalid != null) return invalid;
        if (!analysisReview) return null;
        return value.isEmpty() ? "분석에서 이 항목을 추출하지 못했습니다. 원문을 확인해 주세요."
                : "자동 분석한 값입니다. 원문과 대조한 뒤 수정 완료를 눌러 주세요.";
    }

    static Decision decision(String field, String saved, String draft, boolean analysisReview) {
        if (!draft.equals(saved)) return Decision.EDIT;
        return analysisReview && !draft.isEmpty() && valueIssue(field, draft) == null
                ? Decision.CONFIRM : Decision.KEEP;
    }
}
