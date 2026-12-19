package org.delivery.overlaytest;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Smile Master pickup-completion wording. Free text never leaves this class verbatim. */
final class PickupCompletionText {
    static final String SENT_TOAST = "집하완료를 전송하였습니다.";
    private static final Set<String> LABELS = Set.of(
            "집하완료", "일반집하", "전산집하", "서비스 구분", "일반", "해외직구", "문자", "스캔",
            "전체스캔취소", "전송", "예", "아니오", "확인", "취소", "집하완료 전송",
            "조회된 결과가 없습니다.", SENT_TOAST, "스캔성공", "스캔 성공",
            "롯데택배", "배달완료", "집배달 출발", "집배달출발", "집배달예정", "사진촬영/서명",
            "화물추적", "운송장번호", "보내는 사람", "받는사람", "전화번호1", "전화번호2", "원본", "지번", "도로",
            "상품명", "수량", "운임구분", "운임", "요청사항", "착불", "선불", "신용", "주소 번역");
    private static final Pattern CONFIRM = Pattern.compile("스캔된\\s*데이터\\s*(\\d{1,4})\\s*건");
    private static final Pattern CONFIRM_TAIL = Pattern.compile("\\s*집하완료를\\s*전송합니다\\.?\\s*");
    private static final Pattern WAYBILL = Pattern.compile("\\d{4}-?\\d{4}-?\\d{4,5}");
    private static final Pattern DATE = Pattern.compile("\\d{4}[.\\-/]\\d{1,2}[.\\-/]\\d{1,2}");
    private static final Pattern BADGE = Pattern.compile("\\d{1,4}");

    /** The count in Smile Master's own send dialog, or -1. */
    static int confirmCount(CharSequence text) {
        if (text == null) return -1;
        Matcher m = CONFIRM.matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    static boolean sentToast(CharSequence text) {
        return text != null && SENT_TOAST.equals(compact(text.toString()));
    }

    /** Fixed labels, counts and shapes only: names, addresses, phones and waybills become placeholders. */
    static String sanitize(CharSequence raw) {
        if (raw == null) return "";
        String text = compact(raw.toString());
        if (text.isEmpty()) return "";
        if (LABELS.contains(text) || BADGE.matcher(text).matches()) return text;
        Matcher confirm = CONFIRM.matcher(text);
        if (confirm.lookingAt()) {
            String rest = text.substring(confirm.end()).trim();
            String head = "스캔된 데이터 " + confirm.group(1) + "건";
            if (CONFIRM_TAIL.matcher(rest).matches()) return head + " 집하완료를 전송합니다.";
            return rest.isEmpty() ? head : head + " [이후 " + rest.length() + "자]";
        }
        if (WAYBILL.matcher(text).matches()) return "[송장]";
        if (DATE.matcher(text).matches()) return "[날짜]";
        return "[글자 " + text.length() + "자]";
    }

    /** Web view ids embed waybills and place names; keep only the ASCII scaffold. */
    static String sanitizeId(String id) {
        if (id == null) return null;
        String name = id.substring(id.indexOf('/') + 1);
        int foreign = 0;
        while (foreign < name.length() && name.charAt(foreign) < 0x80) foreign++;
        String head = name.substring(0, foreign).replaceAll("\\d{6,}", "[번호]");
        return foreign < name.length() ? head + "[글자]" : head;
    }

    private static String compact(String text) {
        return text.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    private PickupCompletionText() {}
}
