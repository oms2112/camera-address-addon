package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PickupBatch {
    static final int LIMIT = 20;
    static final String COMMON_SENDER_MISSING = "공통 송하인이 설정되지 않았어요";
    static final String COMMON_SENDER_INCOMPLETE = "공통 송하인 정보를 확인해 주세요.";
    static final String[] CARGO = {"상품명", "화물가액", "박스 수량", "운임구분", PickupFare.FIELD, PickupFare.TOTAL, "박스 규격", "화물중량", "배송요청사항", "신선식품", "배송 유형"};
    static final Map<String, String> DEFAULTS = Map.of("화물가액", "400000", "박스 수량", "1",
            "운임구분", "선불", "박스 규격", "5kg 110cm 이하", "배송요청사항", "배송 전 연락바랍니다.",
            PickupFare.FIELD, PickupFare.DEFAULT, "신선식품", "아니오", "배송 유형", "일반");
    private final List<PickupBatchItem> items = new ArrayList<>();
    private final Map<String, String> common = new LinkedHashMap<>();

    List<PickupBatchItem> items() { return List.copyOf(items); }
    PickupBatch withPreview(List<PickupBatchItem> additions) {
        var preview = new PickupBatch();
        preview.common.putAll(common);
        preview.items.addAll(items);
        preview.items.addAll(additions);
        return preview;
    }
    boolean add(List<PickupBatchItem> additions) {
        if (items.size() + additions.size() > LIMIT) return false;
        if (items.size() == 1 && !additions.isEmpty()) items.get(0).expanded = false;
        items.addAll(additions);
        if (items.size() == 1 && !additions.isEmpty()) prepareSingle();
        return true;
    }
    void remove(PickupBatchItem item) {
        if (items.remove(item)) prepareSingle();
    }
    int removeSelected() {
        int previous = items.size();
        items.removeIf(item -> item.selected);
        if (items.size() != previous) prepareSingle();
        return previous - items.size();
    }
    private void prepareSingle() {
        if (items.size() != 1) return;
        items.get(0).selected = true;
        items.get(0).expanded = true;
    }
    static String startLabel(long ready) { return ready + "건 접수 시작"; }
    void move(PickupBatchItem item, int delta) {
        int index = items.indexOf(item);
        int target = index + delta;
        if (index >= 0 && target >= 0 && target < items.size()) Collections.swap(items, index, target);
    }
    void selectAll(boolean selected) { items.forEach(item -> item.selected = selected); }
    String common(String key) { return common.getOrDefault(key, ""); }
    String commonSenderIssue() {
        if (java.util.Arrays.stream(PickupText.PARTY_FIELDS).allMatch(field -> common("s" + field).isEmpty()))
            return COMMON_SENDER_MISSING;
        for (String field : PickupText.PARTY_FIELDS)
            if (PickupPartyEdit.valueIssue(field, common("s" + field)) != null) return COMMON_SENDER_INCOMPLETE;
        return null;
    }
    void setCommon(String key, String value) {
        if (value.isBlank()) common.remove(key);
        else common.put(key, value.trim());
    }
    String get(PickupBatchItem item, String key) {
        if (key.startsWith("s") && item.choosesSender())
            return item.usesCommonSender() ? common(key) : item.local(key);
        if (item.explicit(key)) return item.local(key);
        if (item.uncertain(key)) return "";
        if (key.equals(PickupFare.FIELD) && item.explicit(PickupFare.TOTAL) && !item.local(PickupFare.TOTAL).isEmpty())
            return PickupFare.perBoxFromTotal(item.local(PickupFare.TOTAL), get(item, "박스 수량"));
        if (common.containsKey(key)) return common.get(key);
        if (item.sharedUncertain(key)) return "";
        String shared = item.shared(key);
        if (!shared.isEmpty()) return shared;
        return key.equals(PickupFare.FIELD) ? PickupFare.defaultFor(get(item, "박스 규격")) : DEFAULTS.getOrDefault(key, "");
    }
    String origin(PickupBatchItem item, String key) {
        if (key.startsWith("s") && item.choosesSender()) {
            if (item.usesCommonSender()) return common(key).isEmpty() ? "미입력" : "공통값";
            if (!item.explicit(key) && !item.uncertain(key)) return "미입력";
        }
        if (item.uncertain(key)) return "확인 필요";
        if (item.explicit(key)) return item.local(key).isEmpty() ? "개별 · 비움" : item.confirmed(key) ? "개별 · 사용자 확인"
                : item.manual(key) ? "개별 · 직접 수정" : "개별 · 문자 분석";
        if (key.equals(PickupFare.FIELD) && item.explicit(PickupFare.TOTAL) && !item.local(PickupFare.TOTAL).isEmpty())
            return "개별 · 명시 총액 기준";
        if (common.containsKey(key)) return "공통";
        if (item.sharedUncertain(key)) return "확인 필요";
        if (!item.shared(key).isEmpty()) return "공통 · 문자 분석";
        return DEFAULTS.containsKey(key) ? "기본값" : "미입력";
    }

    static boolean optionalCargo(String key) {
        return key.equals("화물가액") || key.equals("배송요청사항");
    }

    PickupCargoDraft optionalCargoDraft(PickupBatchItem item, String key) {
        String commonValue = common(key);
        String fallback = DEFAULTS.get(key), fallbackSource = "기본값";
        if (item == null) {
            return PickupCargoDraft.optional(commonValue, commonValue.isEmpty() ? "기본값" : "공통값",
                    fallback, fallbackSource, commonValue.isEmpty() ? fallback : "");
        }
        if (!commonValue.isEmpty()) {
            fallback = commonValue;
            fallbackSource = "공통값";
        } else if (item.sharedUncertain(key)) {
            fallback = "";
            fallbackSource = "확인 필요";
        } else if (!item.shared(key).isEmpty()) {
            fallback = item.shared(key);
            fallbackSource = "공통값";
        }
        return PickupCargoDraft.optional(item.local(key), origin(item, key), fallback, fallbackSource,
                item.explicit(key) || needsReview(item, key) ? "" : get(item, key));
    }

    void saveCargoDraft(PickupBatchItem item, String key, PickupCargoDraft draft) {
        if (draft.mode() == PickupCargoDraft.Mode.ORIGINAL) return;
        boolean reset = draft.mode() == PickupCargoDraft.Mode.INHERIT;
        if (item == null) setCommon(key, reset ? "" : draft.value());
        else if (reset) item.inherit(key);
        else item.edit(key, draft.value());
    }
    private String identity(PickupBatchItem item) {
        String phone = PickupText.normalizedPhone(get(item, "r전화번호1"));
        String address = get(item, "r기본주소").replaceAll("\\s+", "");
        String name = get(item, "r이름").replaceAll("\\s+", "");
        if (phone.isEmpty() || address.isEmpty() || name.isEmpty()) return "";
        return String.join("\n", name, phone, address, get(item, "r상세주소").replaceAll("\\s+", ""),
                get(item, "상품명").replaceAll("\\s+", ""), get(item, "박스 수량"));
    }
    String duplicate(PickupBatchItem item) {
        String key = identity(item);
        if (key.isEmpty() || key.equals(item.reviewedDuplicate)) return "";
        return items.stream().anyMatch(other -> other != item && key.equals(identity(other))) ? key : "";
    }
    List<String> issues(PickupBatchItem item) {
        var issues = new ArrayList<String>();
        for (String side : new String[]{"s", "r"}) {
            String prefix = side.equals("s") ? "송하인 " : "수하인 ";
            for (String field : PickupText.PARTY_FIELDS) {
                if (contactIssue(item, side + field) != null) issues.add(prefix + field);
            }
        }
        for (String key : CARGO) if (!(key.equals(PickupFare.TOTAL) && item.manual(PickupFare.FIELD))
                && needsReview(item, key)) issues.add(key);
        String name = get(item, "상품명");
        if (name.isBlank() || name.length() > 20) issues.add("상품명");
        if (!PickupFare.validDeclaredValue(get(item, "화물가액"))) issues.add("화물가액");
        if (PickupFare.quantityIssue(get(item, "박스 수량")) != null) issues.add("박스 수량");
        if (!get(item, "운임구분").matches("선불|현불|착불")) issues.add("운임구분");
        String size = get(item, "박스 규격");
        if (PickupFare.quantityIssue(get(item, "박스 수량")) == null && fares(item).issue() != null) issues.add(PickupFare.FIELD);
        if (PickupFare.minimum(size).isEmpty() || PickupFare.weightConflict(size, get(item, "화물중량"))) issues.add("박스 규격");
        if (item.explicit("배송요청사항") && get(item, "배송요청사항").isEmpty() && !item.hasEmptyDeliveryMessage())
            issues.add("배송요청사항");
        if (!get(item, "신선식품").matches("예|아니오")) issues.add("신선식품");
        if (!get(item, "배송 유형").matches("일반|특화")) issues.add("배송 유형");
        if (!duplicate(item).isEmpty()) issues.add("중복 후보");
        return List.copyOf(new java.util.LinkedHashSet<>(issues));
    }
    boolean missing(PickupBatchItem item, String issue) {
        String key = issueKey(issue);
        return get(item, key).isBlank() && !needsReview(item, key) && !issue.equals("중복 후보");
    }
    static String issueKey(String label) {
        return label.startsWith("송하인 ") ? "s" + label.substring(4)
                : label.startsWith("수하인 ") ? "r" + label.substring(4) : label;
    }
    String contactIssue(PickupBatchItem item, String key) {
        return PickupPartyEdit.issue(key.substring(1), get(item, key), needsReview(item, key));
    }
    String requestForForm(PickupBatchItem item) {
        return item.hasEmptyDeliveryMessage() ? "없음" : get(item, "배송요청사항");
    }
    private boolean needsReview(PickupBatchItem item, String key) {
        if (key.startsWith("s") && item.choosesSender()) return !item.usesCommonSender() && item.uncertain(key);
        return item.uncertain(key) || !item.explicit(key) && !common.containsKey(key) && item.sharedUncertain(key);
    }
    long selectedReady() { return items.stream().filter(item -> item.selected && issues(item).isEmpty()).count(); }
    PickupFare.Amounts fares(PickupBatchItem item) {
        boolean explicit = item.explicit(PickupFare.FIELD)
                || !item.explicit(PickupFare.TOTAL) && !origin(item, PickupFare.FIELD).equals("기본값");
        String reported = item.manual(PickupFare.FIELD) ? "" : get(item, PickupFare.TOTAL);
        return PickupFare.amounts(get(item, PickupFare.FIELD), reported, get(item, "박스 수량"),
                get(item, "박스 규격"), explicit);
    }
    record Prepaid(int orders, int boxes, String won) {}
    Prepaid prepaid(java.util.function.Predicate<PickupBatchItem> eligible) {
        int orders = 0, boxes = 0;
        var amount = java.math.BigInteger.ZERO;
        for (var item : items) {
            if (!item.selected || get(item, "운임구분").equals("착불") || !issues(item).isEmpty() || !eligible.test(item)) continue;
            var fare = fares(item);
            if (fare.total().isEmpty()) continue;
            orders++;
            boxes += Integer.parseInt(get(item, "박스 수량"));
            amount = amount.add(new java.math.BigInteger(fare.total()));
        }
        return new Prepaid(orders, boxes, amount.toString());
    }
}
