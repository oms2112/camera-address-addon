package org.delivery.overlaytest;

import java.util.regex.Pattern;

/** Normalize imported text only; the review UI retains the original recognition. */
final class PickupImportText {
    private static final Pattern ROLE = Pattern.compile("(?m)^\\h*([■●•*]\\h*)?(보내는\\h*(?:분|사람)|받는\\h*(?:분|사람)|발송인|발송자|송하인|수령인|수취인|수하인)(?:을?님)?(?=\\h|[:：=]|$)\\h*[:：=]?\\h*");
    private static final Pattern DATE_OR_NOTE = Pattern.compile(
            "(?m)^\\h*[*★•-]*\\h*(?:(?:[0-9]{2,4}[./-])?[0-9]{1,2}[./월-]\\h*[0-9]{1,2}(?:일)?(?:\\h*\\([^\\n)]{1,8}\\))?(?:\\h*(?:오전|오후)?\\h*[0-9]{1,2}:[0-9]{2})?|[0-9]{1,2}:[0-9]{2}|택배\\h*(?:접수|발송|메모|부탁드립니다)|배송\\h*메모)\\h*$");

    static String normalized(String raw) {
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        text = ROLE.matcher(text).replaceAll("$2: ");
        return DATE_OR_NOTE.matcher(text).replaceAll("").strip();
    }

    private PickupImportText() {}
}
