package org.delivery.overlaytest;

import java.util.regex.Pattern;

/** Normalize imported text only; the review UI retains the original recognition. */
final class PickupImportText {
    private static final Pattern ROLE = Pattern.compile("(?m)^\\h*([■●•*]\\h*)?(보내는\\h*(?:분|사람)|받는\\h*(?:분|사람)|발송인|발송자|송하인|수령인|수취인|수하인)(?:을?님)?(?=\\h|[:：=]|$)\\h*[:：=]?\\h*");
    private static final Pattern DATE_OR_NOTE = Pattern.compile(
            "(?m)^\\h*[*★•-]*\\h*(?:(?:[0-9]{2,4}[./-])?[0-9]{1,2}[./월-]\\h*[0-9]{1,2}(?:일)?(?:\\h*\\([^\\n)]{1,8}\\))?(?:\\h*(?:오전|오후)?\\h*[0-9]{1,2}:[0-9]{2})?|[0-9]{1,2}:[0-9]{2}|택배\\h*(?:접수|발송|메모|부탁드립니다)|배송\\h*메모)\\h*$");
    private static final Pattern CHAT = Pattern.compile(
            "(?m)^\\h*\\[[^\\]\\r\\n]{1,60}\\]\\h*\\[(?:(?:오전|오후)\\h*)?[0-9]{1,2}:[0-9]{2}\\]\\h*");
    private static final Pattern CHAT_NOTE = Pattern.compile(
            "(?m)^\\h*(?:사진(?:\\h*[0-9]+장)?|이모티콘|동영상|삭제된 메시지입니다\\.?|(?:다음|마지막)\\h*주소(?:입니다|예요|이에요)[.!。]?|기사님\\h*잠시만요[~!.]*|(?:[-─]{3,}\\h*)?[0-9]{4}년\\h*[0-9]{1,2}월\\h*[0-9]{1,2}일(?:\\h*[월화수목금토일]요일)?(?:\\h*[-─]{3,})?)\\h*$");
    private static final String TAIL = "(?:\\h*[-./])?\\h*";
    // Entire digit-group lines only. No matching across a label, address, blank line or another chat event.
    private static final Pattern WRAPPED = Pattern.compile(
            "(?m)^\\h*(?:(?:전화번호[12]?|연락처|휴대폰|안심번호)\\h*[:=]?\\h*)?"
                    + "(010|02|0[3-6][1-5]|070|050[1-8])(?:"
                    + "\\h*[-. ]\\h*([0-9]{3,4})" + TAIL + "\\R\\h*([0-9]{4})"
                    + "|" + TAIL + "\\R\\h*([0-9]{3,4})(?:\\h*[-.]\\h*|"
                    + TAIL + "\\R\\h*)([0-9]{4}))\\h*$");
    static final Pattern OCR_PHONE = Pattern.compile(
            "(?<![\\p{L}0-9])(?:[0Oo]1[0Oo]|[0Oo]5[0Oo][1-8])[-. ]?[0-9Oo]{3,4}[-. ]?[0-9Oo]{4}(?![\\p{L}0-9])");
    private static final Pattern STREET_LINE = Pattern.compile(
            "^[가-힣0-9·. -]{1,55}?(?:대로|번길|로|길|읍|면|리|동|가)\\h*(?:산\\h*)?[0-9]{1,6}(?:\\h*[-]\\h*[0-9]{1,6})?(?:번지)?(?=\\h|[(/,]|$).*");
    private static final Pattern INPUT_LINE = Pattern.compile("(?m)^[^\\r\\n\\u0085\\u2028\\u2029]+");

    static String normalized(String raw) {
        char[] chars = raw.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            char ch = chars[i];
            if (ch >= '０' && ch <= '９' || "－：，（）．／＋".indexOf(ch) >= 0)
                chars[i] = (char)(ch - 0xFEE0);
            if ("−–‐‑".indexOf(ch) >= 0) chars[i] = '-';
        }
        var wrapped = WRAPPED.matcher(new String(chars));
        while (wrapped.find()) {
            int middle = wrapped.start(2) >= 0 ? 2 : 4;
            int end = middle + 1;
            if (PickupText.normalizedPhone(wrapped.group(1) + wrapped.group(middle) + wrapped.group(end)).isEmpty()) continue;
            java.util.Arrays.fill(chars, wrapped.end(1), wrapped.start(middle), ' ');
            java.util.Arrays.fill(chars, wrapped.end(middle), wrapped.start(end), ' ');
        }
        mask(CHAT, chars);
        mask(CHAT_NOTE, chars);
        mask(DATE_OR_NOTE, chars);
        mergeAddressLines(chars);
        var roles = ROLE.matcher(new String(chars));
        while (roles.find()) {
            if (roles.end(2) < roles.end() && roles.group().substring(roles.end(2)-roles.start()).matches(".*(?:님|[:=]).*")) {
                java.util.Arrays.fill(chars, roles.end(2), roles.end(), ' ');
                chars[roles.end(2)] = ':';
            }
        }
        return new String(chars);
    }

    private static void mask(Pattern pattern, char[] chars) {
        var match = pattern.matcher(new String(chars));
        while (match.find()) java.util.Arrays.fill(chars, match.start(), match.end(), ' ');
    }

    static String phoneCandidate(String raw) { return raw.replace('O','0').replace('o','0'); }

    private static void mergeAddressLines(char[] chars) {
        var lines = new java.util.ArrayList<int[]>();
        var line = INPUT_LINE.matcher(new String(chars));
        while (line.find()) lines.add(new int[]{line.start(), line.end()});
        for (int i = 0; i < lines.size(); i++) {
            int[] first = lines.get(i);
            String heading = new String(chars, first[0], first[1] - first[0]).strip().replaceFirst("\\h*/$", "").strip();
            if (!addressHeading(heading)) continue;
            for (int j = i + 1; j < lines.size() && j <= i + 3; j++) {
                int[] before = lines.get(j - 1), next = lines.get(j);
                if (next[0] - before[1] > 2) break;
                String body = new String(chars, next[0], next[1] - next[0]).strip().replaceFirst("\\h*/$", "").strip();
                if (body.matches("[가-힣]{1,12}[시군구]") && PickupRegions.locality(body)) {
                    continue;
                }
                if (STREET_LINE.matcher(body).matches()) {
                    // Remove presentation-only separators at the end of jurisdiction lines.
                    for (int k = i; k < j; k++) {
                        int[] left = lines.get(k), right = lines.get(k + 1);
                        int last = left[1] - 1;
                        while (last >= left[0] && Character.isWhitespace(chars[last])) last--;
                        if (last >= left[0] && chars[last] == '/') chars[last] = ' ';
                        java.util.Arrays.fill(chars, left[1], right[0], ' ');
                    }
                    i = j;
                }
                break;
            }
        }
    }

    private static boolean addressHeading(String text) {
        String[] tokens = text.split(" +");
        if (tokens.length == 0 || tokens.length > 3) return false;
        if (PickupAddress.provinceName(tokens[0]).isEmpty() && !PickupRegions.locality(tokens[0])) return false;
        for (int i = 1; i < tokens.length; i++) if (!PickupRegions.locality(tokens[i])) return false;
        return true;
    }

    private PickupImportText() {}
}
