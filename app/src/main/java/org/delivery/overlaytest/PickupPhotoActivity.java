package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.content.FileProvider;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Photo editor and offline recognition, with no access to orders or automation. */
public final class PickupPhotoActivity extends Activity {
    private static final int CAMERA = 841, PICK = 842;
    private static final int LIMIT_BYTES = 16 * 1024 * 1024, PREVIEW_SIDE = 1600, OCR_SIDE = 4096;
    private static final int OCR_PIXELS = 7_000_000;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final ArrayDeque<Uri> queue = new ArrayDeque<>();
    private final ArrayList<String> results = new ArrayList<>();
    private DashboardUi ui;
    private LinearLayout body, controls;
    private ScrollView photoScreen;
    private TextView status;
    private TextView externalStatus;
    private CropView preview;
    private EditText review;
    private Bitmap image;
    private Uri current;
    private File cameraFile;
    private boolean destroyed, busy, offeringReview;
    private boolean external, resumed;
    private String clipboardAtEntry;
    private AlertDialog clipboardDialog;
    private final java.util.Set<String> usedClipboard = new java.util.HashSet<>();
    private int total, position, failed, generation;
    private int quarterTurns;
    private final java.util.EnumMap<PickupOcrPreprocess.Mode, String> variants =
            new java.util.EnumMap<>(PickupOcrPreprocess.Mode.class);
    private final java.util.EnumMap<PickupOcrPreprocess.Mode, Long> durations =
            new java.util.EnumMap<>(PickupOcrPreprocess.Mode.class);
    private PickupOcrPreprocess.Mode displayed;

    static Intent intent(Context context, boolean camera) {
        return new Intent(context, PickupPhotoActivity.class).putExtra("pickup.camera", camera);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new DashboardUi(this);
        photoScreen = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(16));
        photoScreen.addView(body);
        setContentView(photoScreen);
        TextView heading = new TextView(this);
        heading.setText("사진에서 접수 정보 가져오기");
        heading.setTextSize(22);
        heading.setTextColor(ui.ink);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        body.addView(heading);
        status = new TextView(this);
        status.setTextColor(ui.ink);
        status.setPadding(0, ui.dp(8), 0, ui.dp(8));
        body.addView(status);
        preview = new CropView(this);
        body.addView(preview, new LinearLayout.LayoutParams(-1, ui.dp(320)));
        preview.setVisibility(View.GONE);
        review = new EditText(this);
        review.setSaveEnabled(false);
        review.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        review.setMinLines(3);
        review.setMaxLines(7);
        ui.input(review);
        body.addView(review, new LinearLayout.LayoutParams(-1, -2));
        review.setVisibility(View.GONE);
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        body.addView(controls);
        cleanStale(this);
        if (saved != null) {
            String pending = saved.getString("camera");
            if (pending != null && pending.matches("scan-[a-zA-Z0-9-]+\\.jpg"))
                cameraFile = new File(cameraDir(this), pending);
            idle("이전 사진을 다시 선택할 수 있습니다.");
            return;
        }
        try {
            var supplied = sharedImages(getIntent());
            getIntent().removeExtra(PickupShareActivity.IMAGES);
            if (!supplied.isEmpty()) enqueue(supplied);
            else if (getIntent().getBooleanExtra("pickup.camera", false)) camera();
            else pick();
        } catch (RuntimeException invalid) { idle("사진을 열 수 없습니다. 다른 파일을 선택하세요."); }
    }

    @SuppressWarnings("deprecation")
    private static ArrayList<Uri> sharedImages(Intent source) {
        var data = source.getParcelableArrayListExtra(PickupShareActivity.IMAGES);
        ArrayList<Uri> out = new ArrayList<>();
        if (data == null) return out;
        if (data.size() > PickupShareActivity.MAX_IMAGES) throw new IllegalArgumentException();
        for (Object item : data) {
            if (!(item instanceof Uri uri) || !"content".equals(uri.getScheme())) throw new IllegalArgumentException();
            out.add(uri);
        }
        return out;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (cameraFile != null) state.putString("camera", cameraFile.getName());
    }

    private void button(String text, boolean primary, Runnable click) {
        var button = new Button(this);
        button.setMinHeight(ui.dp(48));
        button.setText(text);
        ui.action(button, primary ? Color.WHITE : ui.info, primary ? ui.info : ui.tonal, false);
        var lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = ui.dp(8);
        controls.addView(button, lp);
        button.setOnClickListener(v -> click.run());
    }

    private String step(String message) {
        return total == 0 ? message : "사진 " + position + "/" + total + " · " + message;
    }

    private void idle(String message) {
        status.setText(message);
        controls.removeAllViews();
        button("사진 촬영", false, this::camera);
        button("사진 불러오기", false, this::pick);
        if (!results.isEmpty()) button("인식한 문자 사용", true, this::finishText);
        button("취소", false, this::finish);
    }

    private void pick() {
        if (busy) return;
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(pick, PICK); }
        catch (RuntimeException unavailable) { idle("사진을 선택할 앱을 열 수 없습니다."); }
    }

    private void camera() {
        if (busy) return;
        cleanCamera();
        try {
            File dir = cameraDir(this);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException();
            cameraFile = File.createTempFile("scan-", ".jpg", dir);
            Uri uri = cameraUri();
            int grant = Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION;
            Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri).addFlags(grant);
            camera.setClipData(ClipData.newRawUri("photo", uri));
            startActivityForResult(camera, CAMERA);
        } catch (IOException | RuntimeException unavailable) {
            cleanCamera();
            idle("카메라를 열 수 없습니다. 사진을 불러오세요.");
        }
    }

    private Uri cameraUri() {
        return FileProvider.getUriForFile(this, getPackageName() + ".pickup.photo", cameraFile);
    }

    @Override protected void onActivityResult(int request, int outcome, Intent data) {
        super.onActivityResult(request, outcome, data);
        if (outcome != RESULT_OK) {
            if (request == CAMERA) cleanCamera();
            if (current == null && !queue.isEmpty()) next();
            else if (current == null) idle("사진 가져오기를 취소했습니다.");
            else showPreview("사진 가져오기를 취소했습니다.");
            return;
        }
        try {
            if (request == CAMERA && cameraFile != null) enqueue(java.util.List.of(cameraUri()));
            else if (request == PICK && data != null) enqueue(PickupShareActivity.images(data));
        } catch (RuntimeException invalid) { idle("사진 20장 이하를 선택하세요. 이전 인식 결과는 유지됩니다."); }
    }

    private void enqueue(java.util.List<Uri> incoming) {
        if (incoming.isEmpty() || total + incoming.size() > PickupShareActivity.MAX_IMAGES) {
            idle("한 번에 사진 20장까지 분석할 수 있습니다. 인식한 결과는 유지됩니다.");
            return;
        }
        total += incoming.size();
        queue.addAll(incoming);
        next();
    }

    private void next() {
        clearPreview();
        current = queue.poll();
        if (current == null) {
            idle(results.isEmpty() ? "인식한 문자가 없습니다. 다시 촬영하거나 사진을 선택하세요."
                    : "분석 완료 · 사진 " + results.size() + "장" + (failed == 0 ? "" : " · 확인 필요 " + failed + "장"));
            return;
        }
        position++;
        load();
    }

    private void load() {
        if (current == null) return;
        setBusy("사진 불러오는 중");
        Uri uri = current;
        int id = ++generation;
        WORKER.execute(() -> {
            Bitmap decoded;
            try { decoded = decode(uri, PREVIEW_SIDE, PREVIEW_SIDE * PREVIEW_SIDE); }
            catch (IOException | RuntimeException failure) { decoded = null; }
            Bitmap ready = decoded;
            runOnUiThread(() -> {
                if (destroyed || id != generation) { if (ready != null) ready.recycle(); return; }
                busy = false;
                image = ready;
                showPreview(ready == null ? "분석 실패 · 지원되는 이미지 또는 16MB 이하인지 확인하세요."
                        : "인쇄물·캡처는 자체 인식, 손글씨는 외부 문자 인식을 선택하세요.");
            });
        });
    }

    private Bitmap decode(Uri uri, int maxSide, int maxPixels) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException();
        var resolver = getContentResolver();
        String type = resolver.getType(uri);
        if (type != null && !type.startsWith("image/")) throw new IOException();
        byte[] bytes;
        try (var input = resolver.openInputStream(uri); var buffer = new ByteArrayOutputStream()) {
            if (input == null) throw new IOException();
            byte[] chunk = new byte[16_384];
            int count;
            while ((count = input.read(chunk)) != -1) {
                if (buffer.size() + count > LIMIT_BYTES) throw new IOException();
                buffer.write(chunk, 0, count);
            }
            bytes = buffer.toByteArray();
        }
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), (decoder, info, source) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                if (w < 1 || h < 1 || w > 30_000 || h > 30_000) throw new IllegalArgumentException();
                double factor = Math.min(1d, Math.min((double)maxSide / Math.max(w, h),
                        Math.sqrt((double)maxPixels / ((long)w * h))));
                decoder.setTargetSize(Math.max(1, (int)(w * factor)), Math.max(1, (int)(h * factor)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }
        var bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth < 1 || bounds.outHeight < 1 || bounds.outWidth > 30_000 || bounds.outHeight > 30_000)
            throw new IOException();
        var options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > maxSide
                || (long)(bounds.outWidth / options.inSampleSize) * (bounds.outHeight / options.inSampleSize) > maxPixels)
            options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException();
        try {
            int exif = new ExifInterface(new ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            Matrix transform = new Matrix();
            switch (exif) {
                case 2 -> transform.setScale(-1, 1);
                case 3 -> transform.setRotate(180);
                case 4 -> transform.setScale(1, -1);
                case 5 -> { transform.setRotate(90); transform.postScale(-1, 1); }
                case 6 -> transform.setRotate(90);
                case 7 -> { transform.setRotate(-90); transform.postScale(-1, 1); }
                case 8 -> transform.setRotate(-90);
                default -> {}
            }
            if (!transform.isIdentity()) {
                Bitmap corrected = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true);
                if (corrected != bitmap) bitmap.recycle();
                return corrected;
            }
        } catch (IOException ignored) { /* Some supported formats do not carry EXIF. */ }
        return bitmap;
    }

    private void showPreview(String message) {
        status.setText(step(message));
        controls.removeAllViews();
        offeringReview = false;
        review.setText("");
        review.setVisibility(View.GONE);
        preview.setVisibility(image == null ? View.GONE : View.VISIBLE);
        preview.invalidate();
        if (image != null) {
            button("손글씨 인식 · 외부 OCR", true, this::showExternal);
            button("인쇄물 인식 · 원본·보정 비교", false, () -> recognize(PickupOcrPreprocess.Mode.CONTRAST));
            button("원본 인식", false, () -> recognize(PickupOcrPreprocess.Mode.ORIGINAL));
            button("흑백 보정 인식", false, () -> recognize(PickupOcrPreprocess.Mode.BINARY));
            button("사진 확대", false, () -> preview.zoom(1.35f));
            button("사진 축소", false, () -> preview.zoom(1 / 1.35f));
            button("사진 이동 모드", false, () -> {
                preview.panMode = true;
                status.setText(step("이동 모드 · 사진을 드래그하세요."));
            });
            button("영역 선택 모드", false, () -> {
                preview.panMode = false;
                status.setText(step("영역 선택 모드 · 인식할 글씨를 드래그하세요."));
            });
            button("오른쪽으로 회전", false, () -> {
                Matrix rotation = new Matrix();
                rotation.setRotate(90);
                Bitmap original = image;
                image = Bitmap.createBitmap(original, 0, 0, original.getWidth(), original.getHeight(), rotation, true);
                if (image != original) original.recycle();
                quarterTurns = (quarterTurns + 1) % 4;
                preview.reset();
            });
            button("잘라낼 영역 초기화", false, preview::reset);
        } else button("다시 열기", false, this::load);
        button("이 사진 건너뛰기", false, () -> { failed++; next(); });
        button("다시 촬영", false, () -> replaceCurrent(true));
        button("사진 다시 선택", false, () -> replaceCurrent(false));
        button("분석 취소", false, this::finish);
    }

    private void replaceCurrent(boolean capture) {
        clearPreview();
        current = null;
        position--;
        total--;
        if (capture) camera(); else pick();
    }

    private void recognize(PickupOcrPreprocess.Mode selected) {
        if (busy || image == null || current == null) return;
        variants.clear();
        durations.clear();
        displayed = null;
        RectF crop = new RectF(preview.selection);
        if (crop.width() * image.getWidth() < 12 || crop.height() * image.getHeight() < 12) {
            status.setText(step("인식할 영역을 더 넓게 선택하세요."));
            return;
        }
        readVariant(++generation, current, quarterTurns, crop, PickupOcrPreprocess.Mode.ORIGINAL, selected);
    }

    private void readVariant(int id, Uri uri, int turn, RectF crop, PickupOcrPreprocess.Mode mode,
                             PickupOcrPreprocess.Mode selected) {
        setBusy(mode == PickupOcrPreprocess.Mode.ORIGINAL ? "원본 문자 인식 중" : "사진 보정 및 문자 인식 중");
        long started = android.os.SystemClock.elapsedRealtime();
        WORKER.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = decode(uri, OCR_SIDE, OCR_PIXELS);
                android.graphics.Matrix rotation = new Matrix();
                rotation.setRotate(turn * 90f);
                bitmap = own(bitmap, turn == 0 ? bitmap :
                        Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), rotation, true));
                int w = bitmap.getWidth(), h = bitmap.getHeight();
                int x = Math.min(w - 1, (int)(crop.left * w)), y = Math.min(h - 1, (int)(crop.top * h));
                int width = Math.min(w - x, (int)Math.ceil(crop.width() * w));
                int height = Math.min(h - y, (int)Math.ceil(crop.height() * h));
                if (width < 16 || height < 16) throw new IOException();
                bitmap = own(bitmap, Bitmap.createBitmap(bitmap, x, y, width, height));
                bitmap = own(bitmap, PickupOcrPreprocess.apply(bitmap, mode, crop.width() < .995 || crop.height() < .995));
            } catch (IOException | RuntimeException failure) {
                if (bitmap != null) bitmap.recycle();
                bitmap = null;
            }
            Bitmap toRead = bitmap;
            runOnUiThread(() -> {
                if (destroyed || id != generation) { if (toRead != null) toRead.recycle(); return; }
                java.util.function.Consumer<String> done = raw -> {
                    if (destroyed || id != generation) return;
                    durations.put(mode, android.os.SystemClock.elapsedRealtime() - started);
                    if (raw != null && !raw.isBlank()) variants.put(mode, raw);
                    if (mode == PickupOcrPreprocess.Mode.ORIGINAL && selected != mode) {
                        readVariant(id, uri, turn, crop, selected, selected);
                    } else {
                        busy = false;
                        if (variants.isEmpty()) showPreview("분석 실패 · 영역을 좁혀 다시 시도하거나 외부 OCR의 문자 공유·복사를 이용하세요.");
                        else review(variants.containsKey(PickupOcrPreprocess.Mode.ORIGINAL) ? PickupOcrPreprocess.Mode.ORIGINAL : mode);
                    }
                };
                if (toRead == null) done.accept(null);
                else runOcr(toRead, done);
            });
        });
    }

    private static Bitmap own(Bitmap old, Bitmap next) {
        if (old != next) old.recycle();
        return next;
    }

    private static void runOcr(Bitmap input, java.util.function.Consumer<String> done) {
        try {
            var recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            try {
                recognizer.process(InputImage.fromBitmap(input, 0)).addOnCompleteListener(task -> {
                    recognizer.close();
                    input.recycle();
                    done.accept(task.isSuccessful() ? task.getResult().getText() : null);
                });
                return;
            } catch (RuntimeException failure) { recognizer.close(); }
        } catch (RuntimeException ignored) {}
        input.recycle();
        done.accept(null);
    }

    private void review(PickupOcrPreprocess.Mode mode) {
        offeringReview = true;
        if (displayed != null) variants.put(displayed, review.getText().toString());
        displayed = mode;
        String type = mode == PickupOcrPreprocess.Mode.ORIGINAL ? "원본" : mode == PickupOcrPreprocess.Mode.BINARY ? "흑백" : "보정";
        status.setText(step(type + " 인식 결과 · " + durations.getOrDefault(mode, 0L)
                + "ms\n이름·전화번호·주소를 사진과 대조하세요."));
        review.setText(variants.get(mode));
        review.setVisibility(View.VISIBLE);
        controls.removeAllViews();
        for (var alternative : PickupOcrPreprocess.Mode.values()) {
            if (alternative != mode && variants.containsKey(alternative)) button(
                    alternative == PickupOcrPreprocess.Mode.ORIGINAL ? "원본 결과 보기"
                            : alternative == PickupOcrPreprocess.Mode.BINARY ? "흑백 결과 보기" : "보정 결과 보기",
                    false, () -> review(alternative));
        }
        button(queue.isEmpty() ? "이 문자 확인" : "확인하고 다음 사진", true, () -> {
            if (!addRecognizedText(review.getText().toString())) {
                status.setText(step("문자가 비었거나 최대 길이를 넘었습니다. 필요한 부분만 남겨 주세요."));
            } else next();
        });
        button("외부 문자 인식으로 전환", false, this::showExternal);
        button("복사한 문자 가져오기", false, () -> { showExternal(); offerClipboard(); });
        button("다시 인식", false, () -> showPreview("미리보기 · 영역을 다시 선택하세요."));
        button("이 사진 건너뛰기", false, () -> { failed++; next(); });
        button("분석 취소", false, this::finish);
    }

    private boolean addRecognizedText(String raw) {
        String value = PickupImportText.normalized(raw);
        int length = results.stream().mapToInt(String::length).sum() + value.length() + results.size() * 5;
        if (value.isBlank() || length > PickupShareActivity.MAX_TEXT) return false;
        results.add(value);
        return true;
    }

    private void showExternal() {
        if (external || image == null || busy) return;
        clipboardAtEntry = clipboardKey(readClipboard());
        external = true;
        var screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        var title = new TextView(this);
        title.setText("손글씨 인식 · 외부 OCR");
        title.setTextSize(20);
        title.setTextColor(ui.ink);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        screen.addView(title);
        var instructions = new TextView(this);
        instructions.setText("홈 버튼 또는 탐색 핸들을 길게 눌러 서클 투 서치를 여세요. 글자를 선택해 복사한 뒤 돌아오세요.");
        instructions.setTextColor(ui.ink);
        instructions.setPadding(0, ui.dp(4), 0, ui.dp(4));
        screen.addView(instructions);
        var photo = new CropView(this, true);
        screen.addView(photo, new LinearLayout.LayoutParams(-1, 0, 1f));
        var privacy = new TextView(this);
        privacy.setText("확대는 두 손가락, 이동은 드래그로 조작합니다. 외부 OCR에는 해당 서비스의 개인정보 처리 방식이 적용됩니다.");
        privacy.setTextSize(12);
        privacy.setTextColor(ui.muted);
        screen.addView(privacy);
        externalStatus = new TextView(this);
        externalStatus.setTextColor(ui.info);
        externalStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        externalStatus.setText("문자를 복사한 뒤 가져오세요.");
        screen.addView(externalStatus);
        var actions = new LinearLayout(this);
        screen.addView(actions);
        externalButton(actions, "돌아가기", false, this::leaveExternal);
        externalButton(actions, "복사한 문자 가져오기", true, this::offerClipboard);
        setContentView(screen);
    }

    private void externalButton(LinearLayout row, String text, boolean primary, Runnable action) {
        var button = new Button(this);
        button.setMinHeight(ui.dp(48));
        button.setText(text);
        ui.action(button, primary ? Color.WHITE : ui.info, primary ? ui.info : ui.tonal, false);
        var lp = new LinearLayout.LayoutParams(0, -2, primary ? 2f : 1f);
        if (primary) lp.leftMargin = ui.dp(8);
        row.addView(button, lp);
        button.setOnClickListener(v -> action.run());
    }

    private void leaveExternal() {
        if (!external) return;
        external = false;
        externalStatus = null;
        clipboardAtEntry = null;
        setContentView(photoScreen);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refreshClipboardOffer();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refreshClipboardOffer();
    }

    @Override public void onBackPressed() {
        if (external) leaveExternal();
        else super.onBackPressed();
    }

    // There are no clipboard listeners. Only the resumed, focused external screen reads it.
    private String readClipboard() {
        if (!resumed || !hasWindowFocus()) return null;
        try {
            var clipboard = getSystemService(ClipboardManager.class);
            var clip = clipboard == null ? null : clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() != 1) return null;
            CharSequence text = clip.getItemAt(0).getText();
            return text == null || text.length() > PickupShareActivity.MAX_TEXT || text.toString().isBlank()
                    ? null : text.toString();
        } catch (RuntimeException unavailable) { return null; }
    }

    private static String clipboardKey(String text) {
        if (text == null) return null;
        try {
            return android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)), android.util.Base64.NO_WRAP);
        } catch (java.security.NoSuchAlgorithmException unavailable) { return null; }
    }

    private void refreshClipboardOffer() {
        if (!external || externalStatus == null || !resumed || !hasWindowFocus() || clipboardDialog != null) return;
        String key = clipboardKey(readClipboard());
        externalStatus.setText(key != null && !key.equals(clipboardAtEntry) && !usedClipboard.contains(key)
                ? "새로 복사한 문자가 있습니다. 가져와서 검토하세요."
                : "문자를 복사한 뒤 가져오세요.");
    }

    private void offerClipboard() {
        if (!external || externalStatus == null || clipboardDialog != null) return;
        String copied = readClipboard();
        String key = clipboardKey(copied);
        if (key == null || usedClipboard.contains(key)) {
            externalStatus.setText(key == null ? "가져올 문자가 없습니다. 외부 OCR에서 문자를 복사하세요."
                    : "이 사진 작업에서 이미 가져온 문자입니다.");
            return;
        }
        boolean replacing = offeringReview && review.length() > 0;
        var field = new EditText(this);
        field.setSaveEnabled(false);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setMinLines(3);
        field.setMaxLines(8);
        field.setText(copied);
        ui.input(field);
        var dialog = new AlertDialog.Builder(this).setTitle("복사한 접수 문자 검토")
                .setMessage(replacing ? "기존 인식 문자를 유지하거나 이 문자로 바꿀 수 있습니다. 접수 정보는 분석 후 확인하세요."
                        : "이름·연락처·주소를 대조해 주세요. 이 화면에서 실제 접수를 시작하지 않습니다.")
                .setView(ui.dialogField(field))
                .setNegativeButton(replacing ? "기존 문자 유지" : "취소", null)
                .setPositiveButton(queue.isEmpty() ? "접수 정보 분석" : "이 문자 사용 · 다음 사진", null)
                .create();
        clipboardDialog = dialog;
        dialog.setOnDismissListener(d -> { clipboardDialog = null; refreshClipboardOffer(); });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!addRecognizedText(field.getText().toString())) {
                field.setError("문자가 비었거나 최대 길이를 넘었습니다.");
                return;
            }
            usedClipboard.add(key);
            leaveExternal();
            dialog.dismiss();
            if (queue.isEmpty()) finishText();
            else next();
        });
    }

    private void finishText() {
        status.setText("접수 정보 분석 준비 중");
        setResult(RESULT_OK, new Intent().putExtra(PickupShareActivity.RESULT_TEXT, String.join("\n---\n", results)));
        finish();
    }

    private void setBusy(String message) {
        busy = true;
        status.setText(step(message));
        controls.removeAllViews();
        button("분석 취소", false, this::finish);
    }

    private void clearPreview() {
        if (image != null) { image.recycle(); image = null; }
        if (cameraFile != null && current != null && current.equals(cameraUri())) cleanCamera();
        preview.reset();
        quarterTurns = 0;
        variants.clear();
        durations.clear();
        displayed = null;
        preview.setVisibility(View.GONE);
        review.setText("");
        review.setVisibility(View.GONE);
        offeringReview = false;
    }

    private void cleanCamera() {
        if (cameraFile == null) return;
        try { revokeUriPermission(cameraUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
        catch (RuntimeException ignored) {}
        cameraFile.delete();
        cameraFile = null;
    }

    static void cleanStale(Context context) {
        File[] files = cameraDir(context).listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - 60 * 60 * 1000L;
        for (File file : files) if (file.isFile() && file.getName().startsWith("scan-") && file.lastModified() < cutoff) file.delete();
    }

    private static File cameraDir(Context context) { return new File(context.getCacheDir(), "pickup-camera"); }

    @Override protected void onDestroy() {
        destroyed = true;
        generation++;
        if (image != null) image.recycle();
        if (!isChangingConfigurations()) cleanCamera();
        results.clear();
        queue.clear();
        super.onDestroy();
    }

    private final class CropView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF display = new RectF();
        final RectF selection = new RectF(0, 0, 1, 1);
        private float ax, ay, zoom = 1f, dx, dy;
        private boolean panMode;
        private final boolean reading;
        private final ScaleGestureDetector pinch;
        CropView(Context context) { this(context, false); }
        CropView(Context context, boolean reading) {
            super(context);
            this.reading = reading;
            panMode = reading;
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector event) {
                    zoom(event.getScaleFactor());
                    return true;
                }
            });
            setBackgroundColor(0xFFE2E8F0);
            setContentDescription(reading ? "손글씨 사진 전체 미리보기" : "사진 미리보기 및 인식 영역 선택");
        }
        void reset() {
            selection.set(0, 0, 1, 1);
            zoom = 1; dx = dy = 0; panMode = false;
            invalidate();
        }
        void zoom(float factor) {
            zoom = Math.max(1, Math.min(4, zoom * factor));
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (image == null || image.isRecycled()) return;
            float scale = zoom * Math.min((float)getWidth() / image.getWidth(), (float)getHeight() / image.getHeight());
            float w = image.getWidth() * scale, h = image.getHeight() * scale;
            float maxX = Math.max(0, (w - getWidth()) / 2), maxY = Math.max(0, (h - getHeight()) / 2);
            dx = Math.max(-maxX, Math.min(maxX, dx)); dy = Math.max(-maxY, Math.min(maxY, dy));
            float x = (getWidth() - w) / 2 + dx, y = (getHeight() - h) / 2 + dy;
            display.set(x, y, x + w, y + h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawBitmap(image, null, display, paint);
            if (reading) return;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ui.dp(2));
            paint.setColor(ui.info);
            canvas.drawRect(x + w * selection.left, y + h * selection.top,
                    x + w * selection.right, y + h * selection.bottom, paint);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (busy || (!reading && offeringReview) || image == null || display.isEmpty()) return false;
            if (reading) {
                pinch.onTouchEvent(event);
                if (pinch.isInProgress() || event.getPointerCount() > 1) {
                    int remaining = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == 0 ? 1 : 0;
                    ax = event.getX(remaining); ay = event.getY(remaining);
                    return true;
                }
            }
            float x = Math.max(0, Math.min(1, (event.getX() - display.left) / display.width()));
            float y = Math.max(0, Math.min(1, (event.getY() - display.top) / display.height()));
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!display.contains(event.getX(), event.getY())) return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    ax = panMode ? event.getX() : x; ay = panMode ? event.getY() : y; return true;
                case MotionEvent.ACTION_MOVE:
                    if (panMode) {
                        dx += event.getX() - ax; dy += event.getY() - ay;
                        ax = event.getX(); ay = event.getY();
                    } else selection.set(Math.min(ax, x), Math.min(ay, y), Math.max(ax, x), Math.max(ay, y));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if (!panMode && (Math.abs(ax - x) < .015f || Math.abs(ay - y) < .015f)) {
                        selection.set(0, 0, 1, 1);
                        invalidate();
                    }
                    performClick();
                    return true;
                default: return true;
            }
        }
        @Override public boolean performClick() { return super.performClick(); }
    }
}
