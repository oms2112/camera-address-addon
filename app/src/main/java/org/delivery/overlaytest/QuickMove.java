package org.delivery.overlaytest;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 바로가기 버튼: decides one move from the current Smile Master page to 배달완료 or 집하완료. It goes
 * back to the main screen and opens the menu tile there, as the driver would. No Android types, so
 * the rules are host-tested. It never asks for Back on the main screen (Smile Master answers that
 * with "앱을 종료하시겠습니까?"), never twice on one page, and never opens a tile twice.
 */
final class QuickMove {
    static final String DELIVERY = "배달완료", PICKUP = "집하완료";

    enum Kind {
        HOME,
        /** A menu page that Back leaves without losing anything. */
        PAGE,
        /** Any other page (사진촬영 / 서명, 접수 ...): the driver finishes it themself. */
        GUARDED,
        /** A confirm box or another small window over the page. */
        DIALOG,
        /** "전송완료가 안된 스캔데이터가 있습니다. 이동 하시겠습니까?": 예 leaves the page and sends nothing. */
        LEAVE_QUESTION,
        UNREADABLE
    }

    record View(Kind kind, String title) {
        static final View UNREADABLE = new View(Kind.UNREADABLE, ""), DIALOG = new View(Kind.DIALOG, ""),
                LEAVE_QUESTION = new View(Kind.LEAVE_QUESTION, "");
    }

    enum Act { WAIT, BACK, ANSWER_LEAVE, OPEN_TILE, ARRIVED, STOP_DIALOG, STOP_GUARDED, STOP_STUCK }

    /** Titles of Smile Master 1.6.3 menu pages, without spaces. */
    private static final Set<String> PAGES = Set.of("집배달예정", "집배달출발", PICKUP, DELIVERY, "집배달현황",
            "분류코드검색", "화물추적", "재해예방");
    private static final String HOME_TITLE = "롯데택배";
    private static final long SETTLE_MS = 100, HOME_SETTLE_MS = 150, BLOCKED_MS = 800, STEP_MS = 3_000,
            OPEN_MS = 5_000, TOTAL_MS = 12_000;
    private static final int MAX_BACKS = 3;

    /** A text on screen, in tree order. */
    record Label(String text, int left, int top, int right, int bottom) {
        int centerY() { return (top + bottom) / 2; }
    }

    /**
     * The page on top. Smile Master keeps older pages in the tree, still reported visible, so the
     * last title drawn over the header row is the one shown. An unknown title is a guarded page.
     */
    static View view(List<Label> labels, int left, int top, int right, int bottom) {
        int limit = top + (bottom - top) / 8, middle = (left + right) / 2, slack = (right - left) / 8;
        Label title = null;
        for (Label label : labels) {
            String text = clean(label.text());
            if (text.isEmpty() || label.right() <= label.left() || label.bottom() <= label.top()
                    || label.centerY() >= limit || label.bottom() <= top) continue;
            if (Math.abs((label.left() + label.right()) / 2 - middle) > slack
                    && !text.equals(HOME_TITLE) && !PAGES.contains(text)) continue;
            if (title == null || label.bottom() <= title.top()
                    || label.top() < title.bottom() && label.bottom() > title.top()) title = label;
        }
        if (title == null) return View.UNREADABLE;
        String text = clean(title.text());
        if (text.equals(HOME_TITLE)) return new View(Kind.HOME, text);
        return new View(PAGES.contains(text) ? Kind.PAGE : Kind.GUARDED, text);
    }

    /** The page the button goes to from this one, or null where there is no button. */
    static String other(String page) {
        return DELIVERY.equals(page) ? PICKUP : PICKUP.equals(page) ? DELIVERY : null;
    }

    /**
     * Whether the visible texts are Smile Master's question about leaving unsent scans. Version 1.6.3
     * asked "전송 하시겠습니까?" under the same title, where the positive button starts a send, so any
     * wording that offers to send is refused.
     */
    static boolean leaveQuestion(List<String> texts) {
        boolean title = false, leave = false, yes = false, no = false;
        for (String raw : texts) {
            String text = clean(raw);
            if (text.contains("전송하시겠습니까") || text.contains("전송후") || text.contains("전송합니다")) return false;
            title |= text.contains("미전송스캔데이터확인");
            leave |= text.contains("이동하시겠습니까");
            yes |= text.equals("예");
            no |= text.equals("아니오");
        }
        return title && leave && yes && no;
    }

    static String clean(String text) {
        return text == null ? "" : text.replaceAll("[\\s\\p{Z}]+", "");
    }

    private final String target;
    private final long startedAt;
    private final Set<String> left = new HashSet<>();
    private View last;
    private long since, backAt, homeAt, openedAt = -1, answeredAt = -1;
    private boolean homeSeen;

    QuickMove(String target, long now) {
        this.target = target;
        startedAt = now;
    }

    String target() { return target; }

    /** How long the parts of the move took, for the settings page: no page content. */
    String timing(long now) {
        if (openedAt < 0) return seconds(now - startedAt);
        return seconds(now - startedAt) + " (메인까지 " + seconds(homeAt - startedAt) + " · 메인에서 " + seconds(openedAt - homeAt)
                + " · 열기 " + seconds(now - openedAt) + ")";
    }

    private static String seconds(long ms) { return String.format(java.util.Locale.ROOT, "%.1f초", ms / 1000.0); }

    /** Whether this move left unsent scans behind. */
    boolean answered() { return answeredAt >= 0; }

    /** What to do for this read of the screen. BACK and OPEN_TILE are to be done once, right now. */
    Act next(View view, long now) {
        if (!view.equals(last)) {
            last = view;
            since = now;
        }
        long steady = now - since;
        if (view.kind() == Kind.PAGE && view.title().equals(target)) return Act.ARRIVED;
        if (view.kind() == Kind.LEAVE_QUESTION) {
            // Only the question this move's own Back brought up, and only once.
            if (answeredAt >= 0) return now - answeredAt >= STEP_MS ? Act.STOP_DIALOG : Act.WAIT;
            if (left.isEmpty() || homeSeen) return steady >= BLOCKED_MS ? Act.STOP_DIALOG : Act.WAIT;
            if (steady < SETTLE_MS) return Act.WAIT;
            answeredAt = now;
            return Act.ANSWER_LEAVE;
        }
        if (view.kind() == Kind.DIALOG && steady >= BLOCKED_MS) return Act.STOP_DIALOG;
        if (view.kind() == Kind.GUARDED && steady >= BLOCKED_MS) return Act.STOP_GUARDED;
        if (now - startedAt >= TOTAL_MS) return Act.STOP_STUCK;
        if (openedAt >= 0) return now - openedAt >= OPEN_MS ? Act.STOP_STUCK : Act.WAIT;
        if (view.kind() == Kind.HOME) {
            if (!homeSeen) homeAt = now;
            homeSeen = true;
            if (steady < HOME_SETTLE_MS) return Act.WAIT;
            openedAt = now;
            return Act.OPEN_TILE;
        }
        if (view.kind() != Kind.PAGE) return Act.WAIT;
        if (homeSeen || left.contains(view.title()) || left.size() >= MAX_BACKS)
            return now - Math.max(backAt, since) >= STEP_MS ? Act.STOP_STUCK : Act.WAIT;
        // The page the button was pressed on has been on screen all along; only later ones settle.
        if (!left.isEmpty() && steady < SETTLE_MS) return Act.WAIT;
        left.add(view.title());
        backAt = now;
        return Act.BACK;
    }
}
