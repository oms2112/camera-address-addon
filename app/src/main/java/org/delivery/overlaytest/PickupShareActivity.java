package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;

/** The only external entry point. No parser or submission is triggered by an Intent. */
public final class PickupShareActivity extends Activity {
    static final int REQUEST_PHOTO = 840;
    static final String RESULT_TEXT = "pickup.import.text";
    static final String RESULT_TOKEN = "pickup.import.token";
    static final String IMAGES = "pickup.import.images";
    static final int MAX_TEXT = 120_000;
    static final int MAX_IMAGES = 20;
    private AlertDialog chooser;
    private boolean photoPending;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) { finish(); return; }
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent incoming) {
        super.onNewIntent(incoming);
        if (photoPending) {
            Toast.makeText(this, "열려 있는 사진 검토를 먼저 마쳐 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (chooser != null) chooser.dismiss();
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
                Intent photo = PickupPhotoActivity.intent(this, false).putParcelableArrayListExtra(IMAGES, uris);
                photoPending = true;
                startActivityForResult(photo, REQUEST_PHOTO);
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
                else choose(PickupImportText.normalized(text));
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

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        photoPending = false;
        if (request == REQUEST_PHOTO && result == RESULT_OK && data != null) choose(data.getStringExtra(RESULT_TEXT));
        else finish();
    }

    private void choose(String text) {
        if (text == null || text.isBlank() || text.length() > MAX_TEXT) { reject(); return; }
        chooser = new AlertDialog.Builder(this).setTitle("가져온 접수 정보")
                .setMessage("단건 또는 다건 접수에서 원문을 검토하세요. 기존 카드와 목록은 자동으로 바뀌지 않습니다.")
                .setNegativeButton("취소", (d, w) -> finish())
                .setNeutralButton("다건 접수", (d, w) -> open(BatchPickupActivity.class, text))
                .setPositiveButton("단건 접수", (d, w) -> {
                    if (text.length() > 8_000) {
                        Toast.makeText(this, "단건 입력 한도를 넘었습니다. 다건 접수를 선택하세요.", Toast.LENGTH_LONG).show();
                        choose(text);
                    } else open(PickupActivity.class, text);
                }).setOnCancelListener(d -> finish()).show();
    }

    private void open(Class<?> screen, String text) {
        // Pass only an in-memory token to exported PickupActivity, not caller-controlled text extras.
        String token = PickupImportInbox.offer(text);
        startActivity(new Intent(this, screen).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(RESULT_TOKEN, token));
        finish();
    }

    private void reject() {
        Toast.makeText(this, "공유받은 내용을 열 수 없습니다. 텍스트 또는 사진 20장 이하를 선택하세요.", Toast.LENGTH_LONG).show();
        finish();
    }
}
