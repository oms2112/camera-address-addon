package org.delivery.overlaytest;

final class DeliveryProgressPlacement {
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
