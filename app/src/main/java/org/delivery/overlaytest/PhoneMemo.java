package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** A note taken during a call, when only the caller's number is known. It is kept for its own day only. */
record PhoneMemo(String tail, String text, String date) {
    static final int TEXT_LIMIT = 100;
    static final int MAX = 100;
    static final String UNREAD = "전화번호를 읽지 못해 뒷번호 메모를 확인하지 못했어요";
    // A waybill never starts with 0, and its later parts follow a hyphen.
    private static final Pattern PHONE = Pattern.compile(
            "(?<![0-9*]|[0-9][-–])0[0-9]{1,3}\\)?\\s*[-–.]?\\s*[0-9*]{3,4}\\s*[-–.]?\\s*([0-9]{4})(?![0-9*]|\\s*[-–]\\s*[0-9])");

    static boolean validTail(String value) { return value.matches("[0-9]{4}"); }

    boolean valid() {
        return validTail(tail) && !text.isBlank() && text.length() <= TEXT_LIMIT;
    }

    /** The last four digits of every phone number on the screen. Whole numbers are never kept. */
    static Set<String> tails(List<String> fields) {
        var tails = new LinkedHashSet<String>();
        for (String field : fields) {
            var match = PHONE.matcher(field);
            while (match.find()) tails.add(match.group(1));
        }
        return Set.copyOf(tails);
    }

    static List<PhoneMemo> ofDay(List<PhoneMemo> memos, String today) {
        return memos.stream().filter(memo -> memo.valid() && memo.date.equals(today)).toList();
    }

    /** Banner lines for the selected parcels; with several addresses the number alone cannot tell which one. */
    static List<String> bannerLines(List<PhoneMemo> memos, Set<String> tails, boolean severalAddresses) {
        if (memos.isEmpty()) return List.of();
        if (tails.isEmpty()) return List.of(UNREAD);
        var lines = new ArrayList<String>();
        for (var memo : memos) if (tails.contains(memo.tail))
            lines.add((severalAddresses ? "선택한 건 중 " : "") + "뒷번호 " + memo.tail + " · " + memo.text);
        return lines;
    }
}
