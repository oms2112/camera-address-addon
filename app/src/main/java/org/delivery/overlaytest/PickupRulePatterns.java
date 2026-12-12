package org.delivery.overlaytest;

import java.util.Map;

final class PickupRulePatterns {
    static final Map<String, String> TEMPLATES;

    static {
        var templates = new java.util.LinkedHashMap<String, String>();
        templates.put("SECTION", "(?<![가-힣])(?:({{sender}})|({{receiver}}))(?=\\s|[:：,=/]|$)[\\s:：=]*");
        templates.put("FIELD", "(?<![가-힣])(?:성명|이름|{{companyLabels}}|전화번호\\s*[12]?|연락처\\s*[12]?|휴대폰|기본\\s*주소|상세\\s*주소|주소|상품명|품목|화물가액|물품가액|박스\\s*수량|수량|결제\\s*방식|운임\\s*구분|박스\\s*규격|규격|배송\\s*요청사항|배송\\s*메모)(?=\\s|[:：=]|$)[ \\t:：=]*");
        templates.put("PHONE", "(?<![\\d-])0\\d{1,3}(?:{{phoneSeparators}}|\\t)?\\d{3,4}(?:{{phoneSeparators}}|\\t)?\\d{4}(?![\\d-])");
        templates.put("ADDRESS", "([가-힣0-9·. -]*?(?:{{road}}|{{parcel}})\\s*(?:산\\s*)?\\d{1,5}(?:\\s*-\\s*\\d{1,5})?)(?=$|[\\s,;(])(.*)");
        templates.put("PAYMENT", "(?<![가-힣])({{payments}})(?![가-힣])");
        templates.put("MONEY", "(?<![\\d,])([0-9][0-9,]*|[일이삼사오육칠팔구십백천]+)\\s*(만\\s*)?원");
        templates.put("CHANGE", "{{corrections}}");
        templates.put("ROOM", "(?<!\\d)(\\d{1,5}\\s*(?:{{detail}}))");
        templates.put("PAYMENT_TOKEN", "({{payments}})");
        templates.put("COUNT", "([1-9][0-9]{0,3}|{{quantityWords}})\\s*(?:{{quantityUnits}})");
        templates.put("REPLACE", "\\s*(?:이?\\s*아니고|이?\\s*아니라|\\s*말고)\\s*");
        templates.put("PERSON_NAME", "(?:[가-힣]{2,5}{{nameSuffixes}})");
        templates.put("ITEM_NAME", "[가-힣A-Za-z][가-힣A-Za-z0-9 ]{0,19}");
        templates.put("DETAIL", ".*(?:\\d\\s*(?:{{detail}})|지하|[0-9]+-[0-9]+).*");
        templates.put("DETAIL_LINE", "[가-힣A-Za-z0-9·\\s-]*(?:\\d\\s*(?:{{detail}}))\\s*");
        templates.put("PAYER_RECEIVER", ".*택배비.{0,16}받는\\s*(?:사람|분).{0,8}낼.*");
        templates.put("PAYER_SENDER", ".*제가.{0,12}택배비.{0,8}낼.*");
        TEMPLATES = java.util.Collections.unmodifiableMap(templates);
    }

    private PickupRulePatterns() {}
}
