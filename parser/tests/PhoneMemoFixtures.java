package org.delivery.overlaytest;

import java.util.List;
import java.util.Set;

public final class PhoneMemoFixtures {
    private static int checks;

    public static void main(String[] args) {
        // The photo screen gives label and number as one button text or as two nodes.
        tails(Set.of("0001"), "송장번호 1234-5678-9012", "전화번호 010-0000-0001");
        tails(Set.of("0001"), "송장번호", "1234-5678-9012", "전화번호", "010-0000-0001");
        tails(Set.of("0001", "0002"), "전화번호 010-0000-0001", "전화번호 010-0000-0002", "전화번호 010-0000-0001");
        tails(Set.of("0003"), "01000000003");
        tails(Set.of("0004"), "031-000-0004");
        tails(Set.of("0005"), "02) 000-0005");
        tails(Set.of("0006"), "0504-0000-0006");
        tails(Set.of("0007"), "010-****-0007");
        tails(Set.of("0008"), "전화번호 010 - 0000 - 0008");
        tails(Set.of("0001", "0002"), "010-0000-0001 / 010-0000-0002");
        // Nothing else on that screen is a phone number.
        tails(Set.of(), "1234-5678-9012", "송장번호 123456789012", "1200-0567-8901", "2026-12-29 10:00", "전화번호 입력해주세요",
                "가상로 10 101동 1201호", "010-0000-****", "010-0000-00012", "12,000원");
        tails(Set.of());

        var today = "2026-12-29";
        var door = new PhoneMemo("0001", "문 앞", today);
        var guard = new PhoneMemo("0002", "경비실", today);
        var old = new PhoneMemo("0001", "어제 메모", "2026-12-28");
        var memos = PhoneMemo.ofDay(List.of(door, old, guard, new PhoneMemo("12", "짧은 번호", today), new PhoneMemo("0009", " ", today)), today);
        equal(List.of(door, guard), memos, "only today's complete notes are left");
        equal(List.of("뒷번호 0001 · 문 앞"), PhoneMemo.bannerLines(memos, Set.of("0001"), false), "the caller's parcel");
        equal(List.of("선택한 건 중 뒷번호 0001 · 문 앞", "선택한 건 중 뒷번호 0002 · 경비실"),
                PhoneMemo.bannerLines(memos, Set.of("0001", "0002"), true), "several addresses at once");
        equal(List.of(), PhoneMemo.bannerLines(memos, Set.of("0008"), false), "another customer");
        equal(List.of(PhoneMemo.UNREAD), PhoneMemo.bannerLines(memos, Set.of(), false), "an unread number is said, not hidden");
        equal(List.of(), PhoneMemo.bannerLines(List.of(), Set.of(), false), "without notes the banner stays as it was");
        equal(false, PhoneMemo.validTail("123") || PhoneMemo.validTail("12345") || PhoneMemo.validTail("12a4"), "four digits");
        System.out.println(checks + " phone memo checks passed");
    }

    private static void tails(Set<String> expected, String... fields) {
        equal(expected, PhoneMemo.tails(List.of(fields)), String.join(" | ", fields));
    }

    private static void equal(Object expected, Object actual, String what) {
        checks++;
        if (!expected.equals(actual)) throw new AssertionError(what + ": expected " + expected + ", got " + actual);
    }
}
