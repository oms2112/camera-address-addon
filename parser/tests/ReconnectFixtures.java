package org.delivery.overlaytest;

/** 비행기 모드 on-and-off rules. A simulated phone answers each press after a delay. */
public final class ReconnectFixtures {
    private static int checks;

    public static void main(String[] args) {
        check(run(400, 400, 0, Integer.MAX_VALUE).equals("DONE off presses=2"), "a normal run ends with airplane mode off");
        check(run(3_300, 3_300, 0, Integer.MAX_VALUE).equals("DONE off presses=2"), "a slow switch is not pressed twice");
        check(run(400, 400, 1, Integer.MAX_VALUE).equals("DONE off presses=3"), "a lost off press is repeated");
        check(run(400, 400, 99, Integer.MAX_VALUE).startsWith("STILL_ON on"), "a switch that will not go off is reported, not called done");
        check(run(-1, 400, 0, Integer.MAX_VALUE).equals("NOT_SWITCHED off presses=2"), "a tile that does nothing gets one click and one touch");
        check(run(400, 400, 0, 0).equals("NO_TILE off presses=0"), "no tile, no change");
        check(new Reconnect().next(true, true, 0) == Reconnect.Act.ALREADY_ON, "airplane mode already on is left alone");

        var closed = new Reconnect();
        closed.next(false, false, 0);
        check(closed.next(false, true, 300) == Reconnect.Act.PRESS, "pressed on");
        closed.next(true, true, 600);
        check(closed.on() && closed.next(true, false, 5_000) == Reconnect.Act.WAIT, "held on for five seconds");
        check(closed.next(true, false, 5_700) == Reconnect.Act.OPEN_PANEL, "a panel closed meanwhile is opened again");
        check(closed.next(true, true, 6_000) == Reconnect.Act.PRESS, "and pressed off");
        check(closed.next(false, false, 6_300) == Reconnect.Act.DONE, "off counts even when the panel is gone");
        var byHand = new Reconnect();
        byHand.next(false, false, 0);
        byHand.next(false, true, 300);
        byHand.next(true, true, 600);
        check(byHand.next(false, true, 2_000) == Reconnect.Act.DONE, "switched off by hand: not switched on again");

        var touch = new Reconnect();
        touch.next(false, false, 0);
        check(touch.next(false, true, 700) == Reconnect.Act.PRESS, "the click comes first");
        check(touch.next(false, true, 4_000) == Reconnect.Act.WAIT, "and gets time to work");
        check(touch.next(false, true, 4_300) == Reconnect.Act.TAP, "an ignored click is followed by a touch");
        touch.next(true, true, 4_600);
        check(touch.touchWorked() && touch.next(true, true, 9_700) == Reconnect.Act.TAP, "what worked for on is used for off");
        check(touch.next(true, true, 13_300) == Reconnect.Act.PRESS, "then the other way");
        check(touch.next(false, true, 13_600) == Reconnect.Act.DONE, "and off is off");

        check(Reconnect.tileName("비행기 탑승 모드, 꺼짐, 버튼") && Reconnect.tileName("비행기 모드")
                && Reconnect.tileName("Airplane mode"), "tile names");
        check(!Reconnect.tileName("와이파이") && !Reconnect.tileName(null) && !Reconnect.tileName("알림: 비행기 모드 안내")
                && !Reconnect.tileName("비행기 모드를 켜면 전화와 인터넷이 끊기니 주의하라는 아주 긴 알림 문장입니다 확인해 주세요 지금"),
                "other tiles and notifications are not the tile");
        check(Reconnect.sends("전송") && Reconnect.sends("예") && Reconnect.sends("출발확정") && !Reconnect.sends("문자")
                && !Reconnect.sends("예상 시간"), "send-like buttons");
        System.out.println("Reconnect checks passed: " + checks);
    }

    /** onDelay -1: never switches on. lost: how many off presses are ignored. */
    private static String run(long onDelay, long offDelay, int lost, int tileFrom) {
        var run = new Reconnect();
        boolean airplane = false;
        long flipAt = -1;
        int presses = 0;
        for (long now = 0; now < 60_000; now += 150) {
            if (flipAt >= 0 && now >= flipAt) {
                airplane = !airplane;
                flipAt = -1;
            }
            var act = run.next(airplane, tileFrom > 0 && now >= 300, now);
            switch (act) {
                case WAIT, OPEN_PANEL -> { }
                case PRESS, TAP -> {
                    presses++;
                    if (!airplane) flipAt = onDelay < 0 ? -1 : now + onDelay;
                    else if (lost-- <= 0) flipAt = now + offDelay;
                }
                default -> { return act + (airplane ? " on" : " off") + " presses=" + presses; }
            }
        }
        return "never ended";
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
