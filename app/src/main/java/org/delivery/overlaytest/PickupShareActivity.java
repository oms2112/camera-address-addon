package org.delivery.overlaytest;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;

/** Validates shared data and forwards it to the same review flow as an in-app import. */
public final class PickupShareActivity extends Activity {
    static final int REQUEST_PHOTO = 840;
    static final String RESULT_TEXT = "pickup.import.text";
    static final String RESULT_TOKEN = "pickup.import.token";
    static final String IMAGES = "pickup.import.images";
    static final String SHARED_PHOTOS = "pickup.import.shared.photos";
    static final String RESULT_PHOTOS = "pickup.import.photo.result";
    static final int MAX_TEXT = 120_000;
    static final int MAX_IMAGES = 20;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) { finish(); return; }
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent incoming) {
        super.onNewIntent(incoming);
        handle(incoming);
    }

    private void handle(Intent incoming) {
        try {
            if (incoming == null) { reject(); return; }
            if (!Intent.ACTION_SEND.equals(incoming.getAction()) && !Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())) {
                reject(); return;
            }
            String mime = incoming.getType();
            if (mime != null && mime.startsWith("image/")) {
                ArrayList<Uri> uris = images(incoming);
                if (uris.isEmpty()) { reject(); return; }
                open(withImages(screen(), uris).putExtra(SHARED_PHOTOS, true));
            } else if ("text/plain".equals(mime)) {
                var incomingText = new LinkedHashSet<String>();
                Object supplied = incoming.getExtras() == null ? null : incoming.getExtras().get(Intent.EXTRA_TEXT);
                if (supplied instanceof CharSequence text) append(incomingText, text);
                else if (supplied instanceof ArrayList<?> list && Intent.ACTION_SEND_MULTIPLE.equals(incoming.getAction())) {
                    if (list.size() > MAX_IMAGES) { reject(); return; }
                    for (Object value : list) {
                        if (!(value instanceof CharSequence text)) { reject(); return; }
                        append(incomingText, text);
                    }
                } else if (supplied != null) { reject(); return; }
                var clip = incoming.getClipData();
                if (clip != null) {
                    if (clip.getItemCount() > MAX_IMAGES) { reject(); return; }
                    for (int i = 0; i < clip.getItemCount(); i++) append(incomingText, clip.getItemAt(i).getText());
                }
                String text = String.join("\n---\n", incomingText);
                if (text.isBlank() || text.length() > MAX_TEXT) reject();
                else open(screen().putExtra(RESULT_TOKEN, PickupImportInbox.offer(text)));
            } else reject();
        } catch (RuntimeException malformed) { reject(); }
    }

    private static void append(LinkedHashSet<String> values, CharSequence value) {
        if (value == null || value.length() == 0) return;
        if (value.length() > MAX_TEXT || values.stream().mapToInt(String::length).sum() + value.length() > MAX_TEXT)
            throw new IllegalArgumentException("share length");
        values.add(value.toString());
    }

    @SuppressWarnings("deprecation")
    static ArrayList<Uri> images(Intent incoming) {
        var set = new LinkedHashSet<Uri>();
        var clip = incoming.getClipData();
        if (clip != null) {
            if (clip.getItemCount() > MAX_IMAGES) throw new IllegalArgumentException("too many images");
            for (int i = 0; i < clip.getItemCount(); i++) addUri(set, clip.getItemAt(i).getUri());
        }
        addUri(set, incoming.getData());
        Object stream = incoming.getExtras() == null ? null : incoming.getExtras().get(Intent.EXTRA_STREAM);
        if (stream instanceof Uri uri) addUri(set, uri);
        else if (stream instanceof ArrayList<?> many) {
            if (many.size() > MAX_IMAGES) throw new IllegalArgumentException("too many images");
            for (Object item : many) {
                if (!(item instanceof Uri uri)) throw new IllegalArgumentException("invalid image item");
                addUri(set, uri);
            }
        } else if (stream != null) throw new IllegalArgumentException("invalid image stream");
        if (set.size() > MAX_IMAGES) throw new IllegalArgumentException("too many images");
        return new ArrayList<>(set);
    }

    private static void addUri(LinkedHashSet<Uri> uris, Uri uri) {
        if (uri == null) return;
        if (!"content".equals(uri.getScheme()) || uri.getAuthority() == null
                || uri.getAuthority().equals("org.delivery.overlaytest.pickup.photo"))
            throw new IllegalArgumentException("invalid image URI");
        uris.add(uri);
    }

    static Intent withImages(Intent intent, java.util.List<Uri> uris) {
        var grants = ClipData.newRawUri("pickup photos", uris.get(0));
        for (int i = 1; i < uris.size(); i++) grants.addItem(new ClipData.Item(uris.get(i)));
        intent.setClipData(grants);
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private Intent screen() {
        return new Intent(this, BatchPickupActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private void open(Intent intent) {
        startActivity(intent);
        finish();
    }

    private void reject() {
        Toast.makeText(this, "공유받은 내용을 열 수 없습니다. 텍스트 또는 사진 20장 이하를 선택하세요.", Toast.LENGTH_LONG).show();
        finish();
    }
}
