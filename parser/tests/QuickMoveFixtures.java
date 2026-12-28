package org.delivery.overlaytest;

import java.util.List;

/** Page recognition and move rules of the 바로가기 button. */
public final class QuickMoveFixtures {
    private static int checks;
    private static final QuickMove.View HOME = new QuickMove.View(QuickMove.Kind.HOME, "롯데택배");

    public static void main(String[] args) {
        // Header on a 1080x2340 window.
        check(view(label("집하완료", 0, 90, 1080, 240)).equals(page("집하완료")), "a menu page is read from its title");
        check(view(label("집배달 출발", 400, 120, 680, 200)).equals(page("집배달출발")), "a narrow centred title counts and spaces do not matter");
        check(view(label("롯데택배", 0, 90, 1080, 240), label("집하완료", 420, 1200, 660, 1260)).equals(HOME),
                "a menu tile further down does not make the main screen a page");
        check(view(label("배달완료", 0, 90, 1080, 240), label("롯데택배", 0, 90, 1080, 240)).equals(HOME),
                "an older page left in the tree loses to the title drawn later");
        check(view(label("배달완료", 0, 90, 1080, 240), label("사진촬영 / 서명", 380, 120, 700, 200)).kind() == QuickMove.Kind.GUARDED,
                "사진촬영 / 서명 over the list is a guarded page");
        check(view(label("집하완료", 0, 90, 1080, 240), label("전산집하", 540, 240, 1080, 330)).equals(page("집하완료")),
                "the tab row under the header is not a title");
        check(view(label("시계", 40, 100, 160, 180)).kind() == QuickMove.Kind.UNREADABLE, "no title, no page");
        check(view().kind() == QuickMove.Kind.UNREADABLE, "an empty tree is unreadable");

        var move = new QuickMove("집하완료", 0);
        check(move.next(page("배달완료"), 0) == QuickMove.Act.WAIT, "the page has to hold still first");
        check(move.next(page("배달완료"), 300) == QuickMove.Act.BACK, "then Back once");
        check(move.next(page("배달완료"), 420) == QuickMove.Act.WAIT, "no second Back on the same page");
        check(move.next(HOME, 700) == QuickMove.Act.WAIT, "the main screen settles");
        check(move.next(HOME, 1_200) == QuickMove.Act.OPEN_TILE, "then the tile is opened");
        check(move.next(HOME, 1_300) == QuickMove.Act.WAIT, "the tile is never opened twice");
        check(move.next(page("배달완료"), 1_400) == QuickMove.Act.WAIT, "no Back after the main screen was seen");
        check(move.next(page("집하완료"), 1_800) == QuickMove.Act.ARRIVED, "arrived");

        move = new QuickMove("집하완료", 0);
        for (long t = 0; t < 30_000; t += 120)
            check(move.next(HOME, t) != QuickMove.Act.BACK, "Back is never asked for on the main screen");
        check(move.next(HOME, 30_000) == QuickMove.Act.STOP_STUCK, "a tile that opens nothing ends the move");

        move = new QuickMove("배달완료", 0);
        move.next(page("집하완료"), 0);
        check(move.next(page("집하완료"), 300) == QuickMove.Act.BACK, "leaves 집하완료");
        check(move.next(QuickMove.View.DIALOG, 500) == QuickMove.Act.WAIT, "a brief loading box does not stop it");
        check(move.next(QuickMove.View.DIALOG, 1_400) == QuickMove.Act.STOP_DIALOG, "the unsent-scan question stops it");

        move = new QuickMove("배달완료", 0);
        move.next(page("집하완료"), 0);
        move.next(page("집하완료"), 300);
        check(move.next(page("집하완료"), 3_000) == QuickMove.Act.WAIT, "a slow close is waited for");
        check(move.next(page("집하완료"), 3_400) == QuickMove.Act.STOP_STUCK, "a page that stays ends the move without another Back");

        move = new QuickMove("배달완료", 0);
        var photo = new QuickMove.View(QuickMove.Kind.GUARDED, "사진촬영/서명");
        check(move.next(photo, 0) == QuickMove.Act.WAIT && move.next(photo, 900) == QuickMove.Act.STOP_GUARDED,
                "사진촬영 / 서명 is never left");

        move = new QuickMove("배달완료", 0);
        int backs = 0;
        long t = 0;
        for (String title : List.of("화물추적", "집하완료", "집배달예정", "집배달출발", "집하완료", "화물추적"))
            for (int i = 0; i < 4; i++, t += 200) if (move.next(page(title), t) == QuickMove.Act.BACK) backs++;
        check(backs == 3, "at most three pages are left in one move");

        check(new QuickMove("배달완료", 0).next(page("배달완료"), 0) == QuickMove.Act.ARRIVED, "already there");
        move = new QuickMove("배달완료", 0);
        move.next(QuickMove.View.UNREADABLE, 0);
        check(move.next(QuickMove.View.UNREADABLE, 12_000) == QuickMove.Act.STOP_STUCK, "an unreadable screen gives up");
        String title = "미전송 스캔데이터 확인.", ask = "전송완료가 안된 스캔데이터가 있습니다.\n이동 하시겠습니까?";
        check(QuickMove.leaveQuestion(List.of(title, ask, "예", "아니오")), "the leave question is recognised");
        check(!QuickMove.leaveQuestion(List.of(title, "전송완료가 안된 스캔데이터가 있습니다.\n전송후 페이지 이동이 가능합니다. \n전송 하시겠습니까?", "취소", "확인"))
                && !QuickMove.leaveQuestion(List.of(title, "전송완료가 안된 스캔데이터가 있습니다. 전송 하시겠습니까?", "예", "아니오")),
                "a question that offers to send is never answered");
        check(!QuickMove.leaveQuestion(List.of("집하완료 전송", "스캔된 데이터 3건 집하완료를 전송합니다.", "아니오", "예"))
                && !QuickMove.leaveQuestion(List.of("앱을 종료하시겠습니까?", "취소", "확인"))
                && !QuickMove.leaveQuestion(List.of(title, ask, "예")), "nor any other box");
        move = new QuickMove("배달완료", 0);
        move.next(page("집하완료"), 0);
        move.next(page("집하완료"), 300);
        check(move.next(QuickMove.View.LEAVE_QUESTION, 600) == QuickMove.Act.WAIT, "the question settles");
        check(move.next(QuickMove.View.LEAVE_QUESTION, 900) == QuickMove.Act.ANSWER_LEAVE && move.answered(), "and is answered once");
        check(move.next(QuickMove.View.LEAVE_QUESTION, 1_000) == QuickMove.Act.WAIT, "not twice");
        check(move.next(page("집하완료"), 1_100) == QuickMove.Act.WAIT, "no second Back while the page closes");
        move.next(HOME, 1_300);
        check(move.next(HOME, 1_800) == QuickMove.Act.OPEN_TILE, "the move goes on from the main screen");
        move = new QuickMove("배달완료", 0);
        move.next(QuickMove.View.LEAVE_QUESTION, 0);
        check(move.next(QuickMove.View.LEAVE_QUESTION, 900) == QuickMove.Act.STOP_DIALOG, "a question the driver opened is theirs");

        check("집하완료".equals(QuickMove.other("배달완료")) && "배달완료".equals(QuickMove.other("집하완료"))
                && QuickMove.other("집배달예정") == null && QuickMove.other("롯데택배") == null,
                "each of the two pages leads to the other, and no other page has a button");
        System.out.println("Quick move checks passed: " + checks);
    }

    private static QuickMove.View page(String title) { return new QuickMove.View(QuickMove.Kind.PAGE, title); }
    private static QuickMove.Label label(String text, int l, int t, int r, int b) { return new QuickMove.Label(text, l, t, r, b); }
    private static QuickMove.View view(QuickMove.Label... labels) { return QuickMove.view(List.of(labels), 0, 0, 1080, 2340); }
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
