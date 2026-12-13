package org.delivery.overlaytest;

import android.os.Handler;
import android.os.Looper;
import java.util.UUID;

/** One-use, process-local handoff. Shared customer information is never persisted. */
final class PickupImportInbox {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static String token, text;
    private static final java.util.Map<String, java.util.List<PickupPhotoImport.Photo>> photos = new java.util.LinkedHashMap<>();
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
    static String offerPhotos(java.util.List<PickupPhotoImport.Photo> value) {
        String key = UUID.randomUUID().toString();
        if (photos.size() >= 4) photos.remove(photos.keySet().iterator().next());
        photos.put(key, java.util.List.copyOf(value));
        MAIN.postDelayed(() -> photos.remove(key), 60_000);
        return key;
    }
    static java.util.List<PickupPhotoImport.Photo> takePhotos(String key) {
        var value = photos.remove(key);
        return value == null ? java.util.List.of() : value;
    }
    private PickupImportInbox() {}
}
