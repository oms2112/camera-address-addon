package org.delivery.overlaytest;

/**
 * 인터넷 다시 연결: the steps of switching 비행기 모드 on and off again through the quick settings panel.
 * No Android types, so the rules are host-tested. The airplane state always comes from the phone,
 * never from the presses made, so a slow switch is not pressed twice and "off" is only claimed when
 * the phone says so.
 */
final class Reconnect {
    enum Act {
        WAIT, OPEN_PANEL,
        /** The tile's own click action. */
        PRESS,
        /** A touch on the tile, for a phone that took the click and did nothing. */
        TAP,
        DONE,
        /** 비행기 모드 was on before the driver asked. */
        ALREADY_ON,
        /** Nothing was changed. */
        NO_TILE, NOT_SWITCHED,
        /** 비행기 모드 could not be switched off again: the driver has to be told at once. */
        STILL_ON
    }

    static final long HOLD_MS = 5_000;
    private static final long FIND_MS = 5_000, SWITCH_MS = 3_500, REOPEN_MS = 1_200, OFF_LIMIT_MS = 20_000;

    private static final int ON_TRIES = 2;

    private long openedAt = -1, pressedAt = -1, onAt = -1, offPressedAt = -1;
    private int onTries, offTries;

    /** Whether this run switched 비행기 모드 on and has not seen it off again. */
    boolean on() { return onAt >= 0; }

    /** The phone answered the touch, not the click, when switching on. */
    boolean touchWorked() { return onAt >= 0 && onTries > 1; }

    /** tile: the tile is on screen and has stopped moving with the opening panel. */
    Act next(boolean airplane, boolean tile, long now) {
        if (openedAt < 0) {
            if (airplane) return Act.ALREADY_ON;
            openedAt = now;
            return Act.OPEN_PANEL;
        }
        if (onAt < 0) {
            if (airplane) {
                onAt = now;
                return Act.WAIT;
            }
            if (pressedAt >= 0 && now - pressedAt < SWITCH_MS) return Act.WAIT;
            if (onTries >= ON_TRIES) return Act.NOT_SWITCHED;
            if (tile) {
                pressedAt = now;
                return onTries++ == 0 ? Act.PRESS : Act.TAP;
            }
            if (onTries > 0) return now - pressedAt >= SWITCH_MS + FIND_MS ? Act.NOT_SWITCHED : Act.WAIT;
            return now - openedAt >= FIND_MS ? Act.NO_TILE : Act.WAIT;
        }
        if (!airplane) return Act.DONE;
        long held = now - onAt;
        if (held < HOLD_MS) return Act.WAIT;
        if (held >= HOLD_MS + OFF_LIMIT_MS) return Act.STILL_ON;
        if (offPressedAt >= 0 && now - offPressedAt < SWITCH_MS) return Act.WAIT;
        if (tile) {
            offPressedAt = now;
            // Start with the way that worked for on, then alternate.
            return (offTries++ % 2 == 0) == touchWorked() ? Act.TAP : Act.PRESS;
        }
        if (now - openedAt < REOPEN_MS) return Act.WAIT;
        openedAt = now;
        return Act.OPEN_PANEL;
    }

    /** The quick settings tile's own name; a notification that merely mentions it does not start with it. */
    static boolean tileName(CharSequence value) {
        if (value == null) return false;
        String text = value.toString().replaceAll("[\\s\\p{Z}]+", "").toLowerCase(java.util.Locale.ROOT);
        return text.length() <= 40 && (text.startsWith("비행기탑승모드") || text.startsWith("비행기모드")
                || text.startsWith("에어플레인모드") || text.startsWith("airplanemode") || text.startsWith("flightmode"));
    }

    /** A pressed Smile Master button that may have started a send. */
    static boolean sends(String label) {
        String text = QuickMove.clean(label);
        return text.length() <= 12 && (text.contains("전송") || text.contains("저장") || text.contains("확정")
                || text.equals("예") || text.equals("확인"));
    }
}
