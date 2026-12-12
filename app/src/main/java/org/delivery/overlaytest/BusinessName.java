package org.delivery.overlaytest;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BusinessName {
    private static final Pattern NAME = Pattern.compile(
            "(?:\\(주\\)\\s*|㈜\\s*)?[가-힣A-Za-z][가-힣A-Za-z0-9 &·'.-]{0,32}"
                    + "(?:카페|까페|커피|식당|음식점|편의점|마트|약국|의원|병원|미용실|헤어|학원|어린이집|유치원|꽃집|베이커리|제과점|문구|슈퍼|세탁소|공방|치킨|피자|부동산|매장|정육점|수산|푸드|공인중개사(?:사무소)?|[가-힣]+지점)");
    private static final Pattern LABEL = Pattern.compile("(?:^|\\s)(?:상호명|상호)\\s*[:：]?\\s*(.+)$");
    private static final Pattern UNIT = Pattern.compile("(?<![\\d-])\\d{1,6}\\s*호(?=\\s|[\\[(]|$)");
    private static final Pattern BRACKETED = Pattern.compile("^[\\[(]([^()\\[\\]]{2,37})[)\\]](?:\\s*(?:\\([^()]*\\))?)$");
    private static final Pattern NAME_TEXT = Pattern.compile("[가-힣A-Za-z][가-힣A-Za-z0-9 &·'.-]{1,36}");
    private static final Pattern LOCATION = Pattern.compile(
            "^(?:[가-힣]+[동리가]\\s*\\d{1,6}(?:-\\d{1,6})?|\\S{1,50}(?:대로|번길|로|길)\\s*\\d{1,6}(?:-\\d{1,6})?)\\s*");

    static String fromRecipient(String field) {
        String value = field.trim();
        if (value.equalsIgnoreCase("CU") || value.equals("씨유")) return value;
        return NAME.matcher(value).matches() && validName(value) ? value : null;
    }

    static String fromAddress(String field) {
        Matcher label = LABEL.matcher(field);
        if (label.find()) {
            String value = label.group(1).trim();
            return validName(value) ? value : null;
        }
        String direct = fromRecipient(field);
        if (direct != null && !UNIT.matcher(field).find() && !OcrAddress.startsAddress(field)) return direct;

        Matcher unit = UNIT.matcher(field);
        if (unit.find()) {
            String after = trailingName(field.substring(unit.end()), true);
            if (after != null) return after;
            String before = field.substring(0, unit.start()).trim();
            return fromRecipient(LOCATION.matcher(before).replaceFirst(""));
        }
        return trailingName(LOCATION.matcher(field).replaceFirst(""), false);
    }

    private static String trailingName(String text, boolean afterRoom) {
        String value = text.trim();
        Matcher bracket = BRACKETED.matcher(value);
        if (bracket.matches()) {
            String name = bracket.group(1).trim();
            return validName(name) ? name : null;
        }
        String known = fromRecipient(value);
        if (known != null) return known;
        return afterRoom && validName(value) && value.matches(".*[가-힣].*")
                && !value.matches("[가-힣]{2,3}") ? value : null;
    }

    private static boolean validName(String value) {
        return NAME_TEXT.matcher(value).matches() && !value.matches(".*\\d{5,}.*")
                && !value.matches(".*(?:[0-9]\\s*[동호층]|(?:전화|연락처|공동현관|배송메모)).*")
                && !value.matches("[가-힣]{1,8}[시도군구읍면동리]")
                && !value.matches(".*(?:아파트|오피스텔|빌라|타워|빌딩)$");
    }

    static String stripTrailingName(String field, String name) {
        Matcher label = LABEL.matcher(field);
        if (label.find()) return field.substring(0, label.start()).trim();
        return field.endsWith(name) ? field.substring(0, field.length() - name.length()).trim() : field;
    }

    private BusinessName() {}
}
