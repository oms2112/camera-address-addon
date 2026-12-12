package org.delivery.overlaytest;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;

/** Bounded, optional image variants. Never modifies the image used for the original pass. */
final class PickupOcrPreprocess {
    enum Mode { ORIGINAL, CONTRAST, BINARY }
    private static final int PREPROCESS_SIDE = 3200;
    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);

    static Bitmap apply(Bitmap input, Mode mode, boolean manualCrop) {
        if (mode == Mode.ORIGINAL) return input;
        Bitmap working = input;
        try {
            // Work on a small grayscale grid for geometry; never downsample the source to this grid.
            var probe = sample(working, 225);
            float[] page = manualCrop ? null : quadrilateral(probe);
            if (page != null) working = retain(input, working, rectify(working, page));
            probe = sample(working, 225);
            float angle = skew(probe);
            if (Math.abs(angle) >= 1) {
                int w = working.getWidth(), h = working.getHeight();
                // Allow both axes to grow so deskew does not cut off writing at the edges.
                double rad = Math.toRadians(Math.abs(angle));
                int ow = (int)Math.ceil(w * Math.cos(rad) + h * Math.sin(rad));
                int oh = (int)Math.ceil(h * Math.cos(rad) + w * Math.sin(rad));
                float fit = Math.min(1f, (float)PREPROCESS_SIDE / Math.max(ow, oh));
                Bitmap rotated = Bitmap.createBitmap(Math.max(1, (int)(ow * fit)), Math.max(1, (int)(oh * fit)), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(rotated);
                canvas.drawColor(Color.WHITE);
                canvas.translate(rotated.getWidth() / 2f, rotated.getHeight() / 2f);
                canvas.rotate(angle);
                canvas.scale(fit, fit);
                canvas.drawBitmap(working, -w / 2f, -h / 2f, FILTER);
                working = retain(input, working, rotated);
            }
            int w = working.getWidth(), h = working.getHeight();
            float scale = Math.min(1.4f, (float) PREPROCESS_SIDE / Math.max(w, h));
            if (Math.abs(scale - 1) > .04f) {
                working = retain(input, working, Bitmap.createScaledBitmap(working,
                        Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true));
            }
            return tone(working, mode == Mode.BINARY);
        } finally {
            if (working != input) working.recycle();
        }
    }

    private static Bitmap retain(Bitmap original, Bitmap current, Bitmap next) {
        if (current != original && current != next) current.recycle();
        return next;
    }

    private record Grid(int width, int height, int[] gray) {
        int at(int x, int y) { return gray[y * width + x]; }
    }
    private static Grid sample(Bitmap image, int limit) {
        double f = Math.min(1d, (double)limit / Math.max(image.getWidth(), image.getHeight()));
        int w = Math.max(1, (int)(image.getWidth() * f)), h = Math.max(1, (int)(image.getHeight() * f));
        int[] values = new int[w * h];
        Bitmap thumbnail = Bitmap.createScaledBitmap(image, w, h, true);
        thumbnail.getPixels(values, 0, w, 0, 0, w, h);
        if (thumbnail != image) thumbnail.recycle();
        for (int i = 0; i < values.length; i++) values[i] = luma(values[i]);
        return new Grid(w, h, values);
    }

    private static int luma(int pixel) {
        int a = pixel >>> 24;
        int y = ((pixel >> 16 & 255) * 77 + (pixel >> 8 & 255) * 150 + (pixel & 255) * 29) >> 8;
        return (y * a + 255 * (255 - a)) / 255;
    }

    /** A bright sheet on a visibly darker surround, otherwise keep the original framing. */
    private static float[] quadrilateral(Grid g) {
        int w = g.width, h = g.height;
        if (w < 40 || h < 40) return null;
        int surround = (g.at(1, 1) + g.at(w - 2, 1) + g.at(1, h - 2) + g.at(w - 2, h - 2)) / 4;
        if (g.at(w / 2, h / 2) - surround < 55 || surround > 155) return null;
        int threshold = Math.max(154, surround + 42);
        int x0 = w / 4, x1 = w * 3 / 4, y0 = h / 4, y1 = h * 3 / 4;
        int l0 = edge(g, y0, true, false, threshold), l1 = edge(g, y1, true, false, threshold);
        int r0 = edge(g, y0, true, true, threshold), r1 = edge(g, y1, true, true, threshold);
        int t0 = edge(g, x0, false, false, threshold), t1 = edge(g, x1, false, false, threshold);
        int b0 = edge(g, x0, false, true, threshold), b1 = edge(g, x1, false, true, threshold);
        if (l0 < 2 || l1 < 2 || t0 < 2 || t1 < 2 || r0 >= w - 2 || r1 >= w - 2 || b0 >= h - 2 || b1 >= h - 2
                || r0 - l0 < w * .55f || r1 - l1 < w * .55f || b0 - t0 < h * .55f || b1 - t1 < h * .55f) return null;
        // Intersect the two fitted side pairs. Geometry must be supported by all four edges.
        float lm = (float)(l1 - l0) / (y1 - y0), rm = (float)(r1 - r0) / (y1 - y0);
        float tm = (float)(t1 - t0) / (x1 - x0), bm = (float)(b1 - b0) / (x1 - x0);
        if (Math.max(Math.max(Math.abs(lm), Math.abs(rm)), Math.max(Math.abs(tm), Math.abs(bm))) > .38f) return null;
        float[] p = new float[8];
        corner(p, 0, lm, l0 - lm * y0, tm, t0 - tm * x0, w, h);
        corner(p, 2, rm, r0 - rm * y0, tm, t0 - tm * x0, w, h);
        corner(p, 4, rm, r0 - rm * y0, bm, b0 - bm * x0, w, h);
        corner(p, 6, lm, l0 - lm * y0, bm, b0 - bm * x0, w, h);
        for (float v : p) if (v < 0 || v > 1) return null;
        return p;
    }

    private static void corner(float[] p, int i, float verticalSlope, float verticalOffset, float horizontalSlope,
                               float horizontalOffset, int w, int h) {
        float x = (verticalSlope * horizontalOffset + verticalOffset) / (1 - verticalSlope * horizontalSlope);
        p[i] = x / w;
        p[i + 1] = (horizontalSlope * x + horizontalOffset) / h;
    }

    private static int edge(Grid g, int fixed, boolean row, boolean reverse, int threshold) {
        int len = row ? g.width : g.height;
        for (int i = 2; i < len - 4; i++) {
            int a = reverse ? len - 1 - i : i, b = a + (reverse ? -3 : 3);
            if ((row ? Math.min(g.at(a, fixed), g.at(b, fixed)) : Math.min(g.at(fixed, a), g.at(fixed, b))) >= threshold)
                return a;
        }
        return reverse ? len : -1;
    }

    private static Bitmap rectify(Bitmap input, float[] corners) {
        int sw = input.getWidth(), sh = input.getHeight();
        float[] src = corners.clone();
        for (int i = 0; i < 8; i++) src[i] *= i % 2 == 0 ? sw : sh;
        int w = Math.min(PREPROCESS_SIDE, Math.round(Math.max(distance(src, 0, 2), distance(src, 4, 6))));
        int h = Math.min(PREPROCESS_SIDE, Math.round(Math.max(distance(src, 0, 6), distance(src, 2, 4))));
        Matrix matrix = new Matrix();
        if (w < 16 || h < 16 || !matrix.setPolyToPoly(src, 0, new float[]{0, 0, w, 0, w, h, 0, h}, 0, 4)) return input;
        Bitmap output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(input, matrix, FILTER);
        return output;
    }

    private static float distance(float[] points, int a, int b) {
        return (float)Math.hypot(points[a] - points[b], points[a + 1] - points[b + 1]);
    }

    private static float skew(Grid g) {
        if (g.width < 48 || g.height < 36) return 0;
        int ink = 0;
        double best = 0, straight = 0;
        int angle = 0;
        for (int y = 4; y < g.height - 4; y++) for (int x = 4; x < g.width - 4; x++)
            if (g.at(x, y) < 122) ink++;
        if (ink < 60 || ink > g.gray.length / 4) return 0;
        for (int a = -8; a <= 8; a++) {
            int[] rows = new int[g.height + 52];
            double tangent = Math.tan(Math.toRadians(a));
            for (int y = 4; y < g.height - 4; y++) for (int x = 4; x < g.width - 4; x++)
                if (g.at(x, y) < 122) rows[25 + y + (int)Math.round((x - g.width / 2f) * tangent)]++;
            double score = 0;
            for (int row : rows) score += (double)row * row;
            if (score > best) { best = score; angle = a; }
            if (a == 0) straight = score;
        }
        return best > straight * 1.16 ? angle : 0;
    }

    private static Bitmap tone(Bitmap photo, boolean binary) {
        int w = photo.getWidth(), h = photo.getHeight();
        Grid sample = sample(photo, 208);
        int[] histogram = new int[256];
        for (int value : sample.gray) histogram[value]++;
        int dark = percentile(histogram, sample.gray.length / 50);
        int light = percentile(histogram, sample.gray.length * 96 / 100);
        dark = Math.min(dark, light - 40);
        int[] row = new int[w];
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < h; y++) {
            int sy = Math.min(sample.height - 1, y * sample.height / h);
            photo.getPixels(row, 0, w, 0, y, w, 1);
            int previous = 255;
            for (int x = 0; x < w; x++) {
                int value = luma(row[x]);
                int sx = Math.min(sample.width - 1, x * sample.width / w);
                int west = sample.at(Math.max(0, sx - 5), sy), east = sample.at(Math.min(sample.width - 1, sx + 5), sy);
                int north = sample.at(sx, Math.max(0, sy - 5)), south = sample.at(sx, Math.min(sample.height - 1, sy + 5));
                int local = (west + east + north + south) / 4;
                // Suppress only an isolated dark pixel with bright neighbors at original scale.
                int original = value;
                if (x > 0 && x + 1 < w && value + 40 < Math.min(luma(row[x + 1]), previous)
                        && Math.min(north, south) > value + 70) value = (value * 3 + local) / 4;
                previous = original;
                int v = binary ? (value < Math.min(light - 9, local - 13) ? 0 : 255)
                        : Math.max(0, Math.min(255, (value - dark) * 255 / (light - dark) + (light - local) / 5));
                row[x] = 0xff000000 | v << 16 | v << 8 | v;
            }
            out.setPixels(row, 0, w, 0, y, w, 1);
        }
        return out;
    }

    private static int percentile(int[] histogram, int target) {
        int count = 0;
        for (int i = 0; i < histogram.length; i++) if ((count += histogram[i]) > target) return i;
        return 255;
    }
    private PickupOcrPreprocess() {}
}
