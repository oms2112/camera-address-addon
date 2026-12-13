package org.delivery.overlaytest;

final class DeliveryProgressPlacement {
    /** Visibility and expansion belong to the overlay visit, not to today's delivery ledger. */
    static final class Expansion {
        private boolean expanded;
        boolean shownExpanded() { return expanded; }
        void toggle() { expanded = !expanded; }
        void leaveScreen() { expanded = false; }
    }

    static boolean coversDelivery(DeliveryProgressReader.Box delivery, DeliveryProgressReader.Box other) {
        int width = Math.min(delivery.right(), other.right()) - Math.max(delivery.left(), other.left());
        int height = Math.min(delivery.bottom(), other.bottom()) - Math.max(delivery.top(), other.top());
        return width > 0 && height > 0 && width * 2L >= delivery.width() && height * 4L >= delivery.height();
    }

    static boolean isForegroundCover(DeliveryProgressReader.Box delivery, DeliveryProgressReader.Box other,
                                     boolean active, boolean focused) {
        return (active || focused) && coversDelivery(delivery, other);
    }

    /** A verified delivery header can support a compact banner even when no footer labels are exposed. */
    static int compactFallbackBottom(DeliveryProgressReader.Box screen, int headerBottom) {
        int mid = screen.top() + screen.height() / 2;
        return headerBottom >= screen.top() && headerBottom < mid ? mid : -1;
    }

    static DeliveryProgressReader.Box safe(DeliveryProgressReader.Box screen, int cardBottom, int controlsTop, int gap) {
        if (cardBottom < 0 || controlsTop < 0) return null;
        int top = Math.max(screen.top(), cardBottom) + gap;
        int bottom = Math.min(screen.bottom(), controlsTop) - gap;
        int left = screen.left() + gap, right = screen.right() - gap;
        return right > left && bottom > top ? new DeliveryProgressReader.Box(left, top, right, bottom) : null;
    }

    static DeliveryProgressReader.Box place(DeliveryProgressReader.Box safe, int width, int height,
                                           Integer requestedX, Integer requestedY) {
        if (safe == null || width < 1 || height < 1 || width > safe.width() || height > safe.height()) return null;
        int maxX = safe.right() - width, maxY = safe.bottom() - height;
        int x = requestedX == null ? maxX : Math.max(safe.left(), Math.min(maxX, requestedX));
        int y = requestedY == null ? safe.top() : Math.max(safe.top(), Math.min(maxY, requestedY));
        return new DeliveryProgressReader.Box(x, y, x + width, y + height);
    }

    private DeliveryProgressPlacement() {}
}
