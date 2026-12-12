package org.delivery.overlaytest;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class LocalOcr {
    interface Result {
        void complete(List<Address> addresses);
    }

    static void recognize(Bitmap bitmap, AddressAliases aliases, Result result) {
        final TextRecognizer recognizer;
        try {
            recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
        } catch (RuntimeException failure) {
            bitmap.recycle();
            result.complete(null);
            return;
        }
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener(task -> {
                List<Address> addresses = null;
                try {
                    if (task.isSuccessful()) addresses = extract(task.getResult(), aliases);
                } finally {
                    recognizer.close();
                    bitmap.recycle();
                    result.complete(addresses);
                }
            });
        } catch (RuntimeException failure) {
            recognizer.close();
            bitmap.recycle();
            result.complete(null);
        }
    }

    private static List<Address> extract(Text text, AddressAliases aliases) {
        List<Text.Line> lines = new ArrayList<>();
        for (Text.TextBlock block : text.getTextBlocks()) lines.addAll(block.getLines());
        lines.sort(Comparator.comparingInt((Text.Line line) -> {
            Rect bounds = line.getBoundingBox();
            return bounds == null ? Integer.MAX_VALUE : bounds.centerY();
        }));

        List<String> fields = new ArrayList<>();
        List<Text.Line> row = new ArrayList<>();
        Rect anchor = null;
        for (Text.Line line : lines) {
            Rect bounds = line.getBoundingBox();
            if (bounds == null || (anchor != null && !sameBaseline(anchor, bounds))) {
                appendRow(fields, row);
                row.clear();
                anchor = null;
            }
            if (bounds == null) {
                fields.add(line.getText());
                continue;
            }
            if (anchor == null) anchor = bounds;
            row.add(line);
        }
        appendRow(fields, row);
        return SelectedAddresses.read(fields, aliases);
    }

    private static boolean sameBaseline(Rect first, Rect other) {
        int tolerance = Math.max(2, Math.min(first.height(), other.height()) / 3);
        return Math.abs(first.centerY() - other.centerY()) <= tolerance;
    }

    private static void appendRow(List<String> fields, List<Text.Line> row) {
        if (row.isEmpty()) return;
        row.sort(Comparator.comparingInt(line -> line.getBoundingBox().left));
        List<String> parts = new ArrayList<>();
        for (Text.Line line : row) parts.add(line.getText());
        fields.add(String.join(" ", parts));
    }
}
