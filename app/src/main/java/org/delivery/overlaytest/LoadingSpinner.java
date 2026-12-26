package org.delivery.overlaytest;

/**
 * Recognises Smile Master's page loader: several text-less, square page elements sharing one centre in
 * the middle of the screen (concentric rings drawn by the page). Pure so host tests can check it.
 */
final class LoadingSpinner {
    /** boxes: {left, top, right, bottom} of visible, text-less nodes inside the page. */
    static boolean matches(int[][] boxes, int screenWidth, int screenHeight) {
        int count = boxes.length;
        for (int i = 0; i < count; i++) {
            if (!ring(boxes[i])) continue;
            int cx = centerX(boxes[i]), cy = centerY(boxes[i]);
            if (Math.abs(cx - screenWidth / 2) > 80 || cy < screenHeight * 3 / 10 || cy > screenHeight * 7 / 10) continue;
            int same = 0;
            for (int[] other : boxes)
                if (ring(other) && Math.abs(centerX(other) - cx) <= 12 && Math.abs(centerY(other) - cy) <= 12) same++;
            if (same >= 4) return true;
        }
        return false;
    }

    private static boolean ring(int[] box) {
        int w = box[2] - box[0], h = box[3] - box[1];
        return w >= 60 && h >= 60 && w <= 360 && h <= 360 && Math.abs(w - h) <= Math.max(8, w / 12);
    }

    private static int centerX(int[] box) { return (box[0] + box[2]) / 2; }
    private static int centerY(int[] box) { return (box[1] + box[3]) / 2; }

    private LoadingSpinner() {}
}
