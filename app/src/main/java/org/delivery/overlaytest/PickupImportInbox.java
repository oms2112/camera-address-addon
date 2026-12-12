package org.delivery.overlaytest;

import android.os.Handler;
import android.os.Looper;
import java.util.UUID;

/** One-use, process-local handoff. Shared customer information is never persisted. */
final class PickupImportInbox {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static String token, text;
    static String offer(String value) {
        String next = UUID.randomUUID().toString();
        token = next;
        text = value;
        MAIN.postDelayed(() -> take(next), 30_000);
        return next;
    }
    static String take(String key) {
        if (key == null || !key.equals(token)) return null;
        String value = text;
        token = text = null;
        return value;
    }
    private PickupImportInbox() {}
}
