package org.delivery.overlaytest;

import java.util.List;
import java.util.Objects;

import static org.delivery.overlaytest.PickupTally.*;

public final class PickupTallyFixtures {
    public static void main(String[] args) throws Exception {
        var a = new Business("b1", "가나상사");
        var b = new Business("b2", "다라마트");
        var c = new Business("b3", "바사몰");
        var list = List.of(a, b, c);

        // Saves add up and a finished business moves to the end in finishing order.
        var day = new Day("2026-12-19");
        equal(list, bannerOrder(list, day));
        day.add("b1", "가나상사", 1);
        equal(List.of(b, c, a), bannerOrder(list, day));
        day.markNone("b2", "다라마트");
        equal(List.of(c, a, b), bannerOrder(list, day));
        day.add("b1", "가나상사", 3);
        equal(4, day.count("b1"));
        equal(List.of(c, b, a), bannerOrder(list, day));
        day.reopen("b1");
        equal(List.of(a, c, b), bannerOrder(list, day));
        equal(4, day.count("b1"));
        day.add(RETURN, RETURN_NAME, 2);
        day.add(OTHER, OTHER_NAME, 1);
        equal(7, day.total());
        equal(List.of(a, c, b), bannerOrder(list, day));
        day.setCount("b1", "가나상사", 0);
        equal(0, day.count("b1"));
        day.add("b2", "다라마트", 2);
        equal(false, day.isNone("b2"));

        // JSON round trip.
        var back = Day.fromJson(day.date, day.toJson());
        equal(day.counts, back.counts);
        equal(day.done, back.done);
        equal(day.none, back.none);
        equal(day.names, back.names);
        equal(list, businessesFrom(businessesJson(list)));
        equal("삭제한 업체", name("b9", new Day("x"), list));

        // Pasted lists drop numbering, blanks and duplicates.
        equal(List.of("새업체", "하나상회", "둘상회"),
                parseNames("1. 새업체\n2) 가나상사\n\n 3 . 하나상회 \n- 둘상회\n새업체", list));

        // Selected business: the dialog count is saved on the success toast.
        var send = new Send();
        send.select("b1");
        send.observe(true, 3, 1_000);
        equal(false, send.asking());
        equal(new Send.Commit("b1", 3), send.sent(1_200));
        equal(null, send.selected());
        // The sent dialog lingers for a read: it must not ask about it.
        send.observe(true, 3, 1_400);
        equal(false, send.asking());
        send.observe(false, -1, 1_600);

        // No selection: ask; 반품 is saved under 반품.
        send.observe(true, 1, 5_000);
        equal(true, send.asking());
        send.choose(RETURN);
        equal(false, send.asking());
        send.observe(false, -1, 5_900);
        equal(new Send.Commit(RETURN, 1), send.sent(6_000));

        // 취소 then 예 without a business: 기타.
        send.observe(true, 2, 10_000);
        send.dismiss();
        equal(false, send.asking());
        equal(new Send.Commit(OTHER, 2), send.sent(10_500));

        // 아니오: no toast, the choice expires and the next send asks again.
        send.observe(true, 2, 20_000);
        send.choose(OTHER);
        send.observe(false, -1, 20_500);
        send.observe(false, -1, 24_000);
        equal(null, send.sent(24_100));
        send.observe(true, 2, 30_000);
        equal(true, send.asking());
        // Picking a business while asked answers the question.
        send.select("b3");
        equal(false, send.asking());
        equal(new Send.Commit("b3", 2), send.sent(30_400));

        // A toast with no dialog of ours (another screen) saves nothing.
        equal(null, new Send().sent(1_000));
        var left = new Send();
        left.observe(true, 4, 0);
        left.leave();
        equal(null, left.sent(100));
        // Week / month totals: average per checked day (pickup days + 집하없음 days).
        var d1 = new Day("2026-12-15");
        d1.add("b1", "가나상사", 4);
        d1.markNone("b2", "다라마트");
        d1.add(RETURN, RETURN_NAME, 1);
        var d2 = new Day("2026-12-16");
        d2.markNone("b1", "가나상사");
        d2.add("b2", "다라마트", 2);
        d2.add("b9", "옛업체", 3);
        var d3 = new Day("2026-12-22");
        d3.add("b1", "가나상사", 10);
        var week = period(List.of(d3, d2, d1), "2026-12-15", "2026-12-21", list);
        equal(10, week.total());
        equal(3, week.completions());
        equal(2, week.recordedDays());
        var r1 = week.rows().get(0);
        equal("가나상사", r1.name());
        equal(4, r1.count());
        equal(1, r1.doneDays());
        equal(1, r1.noneDays());
        equal(2.0, r1.average());
        equal(0, week.rows().get(2).count());
        equal(0.0, week.rows().get(2).average());
        var old = week.rows().get(3);
        equal("옛업체", old.name());
        equal(3, old.count());
        equal(RETURN_NAME, week.rows().get(4).name());
        equal(1, week.rows().get(4).count());
        equal(OTHER_NAME, week.rows().get(5).name());
        var month = period(List.of(d3, d2, d1), "2026-12-01", "2026-12-31", list);
        equal(20, month.total());
        equal(14, month.rows().get(0).count());
        // Corrections: 집하없음 → 1건 → 0건 ends 미완료, and 집하없음 drops a count.
        var fix = new Day("2026-12-19");
        fix.markNone("b1", "가나상사");
        fix.setCount("b1", "가나상사", 1);
        equal(true, fix.isDone("b1"));
        equal(false, fix.isNone("b1"));
        fix.setCount("b1", "가나상사", 0);
        equal(false, fix.isDone("b1"));
        equal(false, fix.isNone("b1"));
        equal(0, fix.count("b1"));
        fix.setCount("b1", "가나상사", 3);
        fix.setNone("b1", "가나상사");
        equal(true, fix.isNone("b1"));
        equal(0, fix.count("b1"));
        System.out.println("Pickup tally checks passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual))
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
    }
}
