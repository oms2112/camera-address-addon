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
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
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
import com.google.mlkit.vision.text.Text;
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
    private final java.util.TreeMap<Integer, PickupPhotoImport.Photo> quickResults = new java.util.TreeMap<>();
    private final java.util.Map<Integer, Uri> retrySources = new java.util.HashMap<>();
    private final java.util.EnumMap<PickupOcrPreprocess.Mode, Text> recognition =
            new java.util.EnumMap<>(PickupOcrPreprocess.Mode.class);
    private boolean quick, retrying, manualRetry;
    private DashboardUi ui;
    private LinearLayout photoPage, body, controls;
    private Button moveTool, cropTool;
    private TextView photoCounter;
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

    static Intent quickIntent(Context context, boolean camera) {
        return intent(context, camera).putExtra("pickup.quick", true);
    }
    static Intent retryIntent(Context context, Uri source) {
        return PickupShareActivity.withImages(quickIntent(context, false), java.util.List.of(source))
                .putExtra(PickupShareActivity.SHARED_PHOTOS, true).putExtra("pickup.manualRetry", true);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        quick = getIntent().getBooleanExtra("pickup.quick", false);
        manualRetry = quick && getIntent().getBooleanExtra("pickup.manualRetry", false);
        if (quick) PickupRuleStore.initialize(this);
        ui = new DashboardUi(this);
        photoPage = column();
        photoPage.setBackgroundColor(ui.surface);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ui.dp(16), ui.dp(4), ui.dp(8), ui.dp(4));
        photoPage.addView(header, new LinearLayout.LayoutParams(-1, -2));
        TextView heading = text("사진에서 접수 정보 가져오기", 20, ui.ink);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_scan_text, ui.info, 22), null, null, null);
        heading.setCompoundDrawablePadding(ui.dp(8));
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = new Button(this);
        ui.action(close, ui.ink, ui.surface, false);
        close.setPadding(ui.dp(14), 0, 0, 0);
        close.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_close, ui.ink, 20), null, null, null);
        close.setContentDescription("사진 분석 닫기");
        close.setOnClickListener(v -> finish());
        header.addView(close, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));

        photoScreen = new ScrollView(this);
        photoScreen.setFillViewport(true);
        photoScreen.setClipToPadding(false);
        photoPage.addView(photoScreen, new LinearLayout.LayoutParams(-1, 0, 1f));
        body = column();
        body.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8));
        photoScreen.addView(body);
        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.TOP);
        meta.setPadding(0, ui.dp(2), 0, ui.dp(8));
        body.addView(meta);
        photoCounter = text("", 13, ui.muted);
        photoCounter.setTypeface(null, android.graphics.Typeface.BOLD);
        photoCounter.setVisibility(View.GONE);
        var countParams = new LinearLayout.LayoutParams(-2, -2);
        countParams.setMarginEnd(ui.dp(10));
        meta.addView(photoCounter, countParams);
        status = text("", 13, ui.muted);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        meta.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        preview = new CropView(this);
        body.addView(preview, new LinearLayout.LayoutParams(-1, previewHeight()));
        preview.setVisibility(View.GONE);
        setContentView(photoPage);
        review = new EditText(this);
        review.setSaveEnabled(false);
        review.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        review.setMinLines(3);
        review.setMaxLines(7);
        ui.input(review);
        body.addView(review, new LinearLayout.LayoutParams(-1, -2));
        review.setVisibility(View.GONE);
        controls = column();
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
            var supplied = getIntent().getBooleanExtra(PickupShareActivity.SHARED_PHOTOS, false)
                    ? PickupShareActivity.images(getIntent()) : sharedImages(getIntent());
            getIntent().removeExtra(PickupShareActivity.IMAGES);
            getIntent().removeExtra(PickupShareActivity.SHARED_PHOTOS);
            getIntent().setClipData(null);
            if (manualRetry && supplied.size() == 1) {
                current = supplied.get(0);
                position = total = 1;
                retrying = true;
                retrySources.put(1, current);
                load();
            } else if (!supplied.isEmpty()) enqueue(supplied);
            else if (getIntent().getBooleanExtra("pickup.camera", false)) camera();
            else pick();
        } catch (RuntimeException invalid) { idle("사진을 열 수 없습니다. 다른 파일을 선택하세요."); }
    }

    private int previewHeight() {
        var config = getResources().getConfiguration();
        return ui.dp(Math.max(140, Math.min(320, config.screenHeightDp - (config.fontScale > 1.2f ? 508 : 466))));
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        var params = preview.getLayoutParams();
        params.height = previewHeight();
        preview.setLayoutParams(params);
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

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private void status(String message) {
        photoCounter.setText("사진 " + position + "/" + total);
        boolean counting = current != null && total > 0;
        photoCounter.setVisibility(counting ? View.VISIBLE : View.GONE);
        status.setGravity(counting ? Gravity.END : Gravity.START);
        status.setText(message);
    }

    private void resetControls() {
        moveTool = cropTool = null;
        controls.removeAllViews();
    }

    private void cancelAction() {
        Button cancel = new Button(this);
        ui.action(cancel, ui.muted, ui.surface, false);
        cancel.setTextSize(13);
        cancel.setText("분석 취소");
        cancel.setOnClickListener(v -> finish());
        controls.addView(cancel, new LinearLayout.LayoutParams(-1, -2));
    }

    private void idle(String message) {
        status(message);
        resetControls();
        if (!results.isEmpty()) button("인식한 문자 사용", true, this::finishText);
        actions(controls, new PhotoAction("사진 촬영", R.drawable.ui_camera, this::camera),
                new PhotoAction("사진 불러오기", R.drawable.ui_photo, this::pick));
        cancelAction();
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
        if (quick && retrying) {
            retrying = false;
            current = null;
            quickReview();
            return;
        }
        current = queue.poll();
        if (current == null) {
            if (quick && !quickResults.isEmpty()) { quickReview(); return; }
            idle(results.isEmpty() ? "인식한 문자가 없습니다. 다시 촬영하거나 사진을 선택하세요."
                    : "분석 완료 · 사진 " + results.size() + "장" + (failed == 0 ? "" : " · 확인 필요 " + failed + "장"));
            return;
        }
        position++;
        if (quick) scanQuick(); else load();
    }

    private void scanQuick() {
        Uri uri = current;
        int number = position, id = ++generation;
        setBusy("사진 " + number + "/" + total + " 문자 인식 중");
        WORKER.execute(() -> {
            Bitmap decoded;
            try { decoded = decode(uri, OCR_SIDE, OCR_PIXELS); }
            catch (IOException | RuntimeException failure) { decoded = null; }
            Bitmap ready = decoded;
            runOnUiThread(() -> {
                if (destroyed || id != generation) { if (ready != null) ready.recycle(); return; }
                if (ready == null) {
                    quickDone(id, uri, PickupPhotoImport.Photo.failed(number, "이미지를 열 수 없습니다. 형식, 접근 권한 및 용량을 확인하세요."));
                    return;
                }
                runOcr(ready, result -> {
                    if (destroyed || id != generation) return;
                    var rules = PickupRuleStore.rules();
                    WORKER.execute(() -> {
                        var photo = analyzeQuick(number, result == null ? "" : result.getText(), result, rules);
                        runOnUiThread(() -> quickDone(id, uri, photo));
                    });
                });
            });
        });
    }

    private static PickupPhotoImport.Photo analyzeQuick(int number, String value, Text result, PickupRules rules) {
        try {
            return PickupPhotoImport.analyze(number, value, result == null ? java.util.List.of() : words(result), rules);
        } catch (RuntimeException failure) {
            return PickupPhotoImport.Photo.failed(number, "접수 정보 분석에 실패했습니다. 사진을 대조해 다시 인식하세요.");
        }
    }

    private static java.util.List<PickupDeliveryTable.Word> words(Text result) {
        var words = new ArrayList<PickupDeliveryTable.Word>();
        for (var block : result.getTextBlocks()) for (var line : block.getLines()) {
            for (var element : line.getElements()) {
                var box = element.getBoundingBox();
                if (box != null) words.add(new PickupDeliveryTable.Word(element.getText(), box.left, box.top, box.right, box.bottom));
            }
            if (line.getElements().isEmpty() && line.getBoundingBox() != null) {
                var box = line.getBoundingBox();
                words.add(new PickupDeliveryTable.Word(line.getText(), box.left, box.top, box.right, box.bottom));
            }
        }
        return words;
    }

    private void quickDone(int id, Uri uri, PickupPhotoImport.Photo photo) {
        if (destroyed || id != generation) return;
        busy = false;
        quickResults.put(photo.number(), photo);
        retrySources.put(photo.number(), uri);
        // An unrecognized camera image must stay available for a retry until this activity closes.
        next();
    }

    private void quickReview() {
        if (quickResults.isEmpty()) { finish(); return; }
        if (manualRetry || cameraFile == null) {
            finishText();
            return;
        }
        busy = false;
        status(quickResults.values().stream().anyMatch(PickupPhotoImport.Photo::needsRetry)
                ? "사진 분석 완료 · 확인이 필요한 사진이 있습니다." : "사진 분석 완료");
        resetControls();
        button("접수 카드 미리보기", true, this::finishText);
        for (var result : quickResults.values()) {
            if (!result.needsRetry() && cameraFile == null) continue;
            if (!result.notes().isEmpty())
                spaced(controls, text("사진 " + result.number() + " · " + String.join(" · ", result.notes()), 13, ui.warning), 8);
            Uri source = retrySources.get(result.number());
            if (source != null) button("사진 " + result.number() + " 확인 · 다시 분석", false, () -> {
                current = source;
                position = result.number();
                retrying = true;
                load();
            });
        }
        cancelAction();
        photoScreen.post(() -> photoScreen.scrollTo(0, 0));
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
                        : "두 손가락 확대 · 영역 선택 가능");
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

    private record PhotoAction(String label, int icon, Runnable run) {}

    private void spaced(LinearLayout parent, View child, int top) {
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ui.dp(top);
        parent.addView(child, params);
    }

    private Button iconAction(LinearLayout row, PhotoAction action, int fill, int margin) {
        Button view = new Button(this);
        view.setText(action.label());
        iconStyle(view, action.icon(), ui.ink, fill);
        view.setOnClickListener(v -> action.run().run());
        var params = new LinearLayout.LayoutParams(0, -2, 1f);
        if (row.getChildCount() > 0) params.setMarginStart(ui.dp(margin));
        row.addView(view, params);
        return view;
    }

    private void iconStyle(Button button, int icon, int color, int fill) {
        ui.action(button, color, fill, false);
        button.setTextSize(12);
        button.setGravity(Gravity.CENTER);
        button.setPadding(ui.dp(2), ui.dp(5), ui.dp(2), ui.dp(5));
        button.setCompoundDrawablePadding(ui.dp(3));
        button.setCompoundDrawablesRelative(null, ui.smallIcon(icon, color, 20), null, null);
    }

    private void toolbar() {
        LinearLayout panel = column();
        panel.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        panel.setBackground(ui.shape(ui.tonal, 12, false));
        spaced(controls, panel, 8);
        int[] columns = {toolColumns(ui.dp(getResources().getConfiguration().screenWidthDp - 38))};
        populateToolbar(panel, columns[0]);
        panel.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int available = right - left - panel.getPaddingLeft() - panel.getPaddingRight();
            if (available <= 0 || toolColumns(available) == columns[0]) return;
            columns[0] = toolColumns(available);
            panel.post(() -> {
                if (panel.getParent() == controls) populateToolbar(panel, columns[0]);
            });
        });
    }

    private int toolColumns(int width) {
        return width >= ui.dp(288) && getResources().getConfiguration().fontScale <= 1.25f
                ? 6 : width >= ui.dp(144) ? 3 : 2;
    }

    private void populateToolbar(LinearLayout panel, int columns) {
        panel.removeAllViews();
        PhotoAction[] tools = {
                new PhotoAction("확대", R.drawable.ui_zoom_in, () -> preview.zoom(1.35f)),
                new PhotoAction("축소", R.drawable.ui_zoom_out, () -> preview.zoom(1 / 1.35f)),
                new PhotoAction("이동", R.drawable.ui_move, () -> selectPan(true)),
                new PhotoAction("자르기", R.drawable.ui_crop, () -> selectPan(false)),
                new PhotoAction("회전", R.drawable.ui_rotate_right, this::rotatePreview),
                new PhotoAction("초기화", R.drawable.ui_reset, preview::reset)
        };
        LinearLayout row = null;
        for (int i = 0; i < tools.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                panel.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            Button tool = iconAction(row, tools[i], ui.tonal, 0);
            if (i == 2) moveTool = tool;
            if (i == 3) cropTool = tool;
            if (i == 4) tool.setContentDescription("오른쪽으로 회전");
            if (i == 5) tool.setContentDescription("편집 영역 초기화");
        }
        paintTools();
    }

    private void selectPan(boolean pan) {
        preview.panMode = pan;
        paintTools();
        status(pan ? "확대 후 드래그하여 이동" : "인식할 영역을 드래그하세요.");
    }

    private void paintTools() {
        if (moveTool == null || cropTool == null) return;
        paintTool(moveTool, R.drawable.ui_move, "사진 이동 모드", preview.panMode);
        paintTool(cropTool, R.drawable.ui_crop, "영역 선택 및 자르기 모드", !preview.panMode);
    }

    private void paintTool(Button button, int icon, String label, boolean selected) {
        iconStyle(button, icon, selected ? Color.WHITE : ui.ink, selected ? DashboardSheet.BLUE : ui.tonal);
        button.setSelected(selected);
        button.setContentDescription(label + (selected ? ", 선택됨" : ""));
    }

    private void rotatePreview() {
        Matrix rotation = new Matrix();
        rotation.setRotate(90);
        Bitmap original = image;
        image = Bitmap.createBitmap(original, 0, 0, original.getWidth(), original.getHeight(), rotation, true);
        if (image != original) original.recycle();
        quarterTurns = (quarterTurns + 1) % 4;
        preview.reset();
        status("오른쪽으로 회전했습니다.");
    }

    private void recognizeButton(String title, String subtitle, int icon, boolean primary, Runnable click) {
        Button action = new Button(this);
        int foreground = primary ? Color.WHITE : ui.info;
        int fill = primary ? DashboardSheet.BLUE : ui.surface == Color.WHITE ? 0xFFEFF6FF : ui.tonal;
        ui.action(action, foreground, fill, !primary);
        action.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        action.setPaddingRelative(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9));
        action.setCompoundDrawablePadding(ui.dp(10));
        action.setCompoundDrawablesRelative(ui.smallIcon(icon, foreground, 24), null,
                ui.smallIcon(R.drawable.ui_chevron_right, foreground, 18), null);
        String value = title + "\n" + subtitle;
        SpannableString label = new SpannableString(value);
        label.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new AbsoluteSizeSpan(16, true), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new AbsoluteSizeSpan(13, true), title.length() + 1, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(primary ? 0xFFEFF6FF : ui.muted),
                title.length() + 1, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        action.setText(label);
        action.setContentDescription(title + " · " + subtitle);
        action.setOnClickListener(v -> click.run());
        spaced(controls, action, 8);
    }

    private void advancedOptions() {
        Button toggle = new Button(this);
        ui.action(toggle, ui.ink, ui.surface, true);
        toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        toggle.setCompoundDrawablePadding(ui.dp(8));
        toggle.setText("고급 인식 옵션");
        spaced(controls, toggle, 8);
        LinearLayout details = column();
        controls.addView(details);
        details.setVisibility(View.GONE);
        advancedChoice(details, "원본 인식", PickupOcrPreprocess.Mode.ORIGINAL);
        advancedChoice(details, "원본·보정 비교", PickupOcrPreprocess.Mode.CONTRAST);
        advancedChoice(details, "흑백 보정 인식", PickupOcrPreprocess.Mode.BINARY);
        Runnable refresh = () -> {
            boolean expanded = details.getVisibility() == View.VISIBLE;
            toggle.setContentDescription("고급 인식 옵션, " + (expanded ? "펼쳐짐" : "접힘"));
            if (android.os.Build.VERSION.SDK_INT >= 30) toggle.setStateDescription(expanded ? "펼쳐짐" : "접힘");
            toggle.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_settings, ui.muted, 18), null,
                    ui.smallIcon(expanded ? R.drawable.ui_chevron_up : R.drawable.ui_chevron, ui.muted, 18), null);
        };
        toggle.setOnClickListener(v -> {
            details.setVisibility(details.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            refresh.run();
        });
        refresh.run();
    }

    private void advancedChoice(LinearLayout details, String label, PickupOcrPreprocess.Mode mode) {
        Button item = new Button(this);
        ui.action(item, ui.info, ui.tonal, false);
        item.setText(label);
        item.setOnClickListener(v -> recognize(mode));
        spaced(details, item, 8);
    }

    private void actions(LinearLayout parent, PhotoAction... actions) {
        LinearLayout row = new LinearLayout(this);
        spaced(parent, row, 8);
        for (PhotoAction item : actions) iconAction(row, item, ui.tonal, 8);
    }

    private boolean canSkip() {
        return current != null && (retrying || total > 1 || !results.isEmpty() || image == null);
    }

    private void skipPhoto() {
        failed++;
        next();
    }

    private void photoActions() {
        if (retrying) {
            button("기존 결과로 돌아가기", false, this::next);
            return;
        }
        var divider = new View(this);
        divider.setBackgroundColor(ui.outline);
        var dividerParams = new LinearLayout.LayoutParams(-1, ui.dp(1));
        dividerParams.topMargin = ui.dp(12);
        controls.addView(divider, dividerParams);
        var camera = new PhotoAction("다시 촬영", R.drawable.ui_camera, () -> replaceCurrent(true));
        var change = new PhotoAction("사진 변경", R.drawable.ui_photo, () -> replaceCurrent(false));
        if (canSkip()) actions(controls, camera, change, new PhotoAction("건너뛰기", R.drawable.ui_skip, this::skipPhoto));
        else actions(controls, camera, change);
    }

    private void showPreview(String message) {
        status(message);
        resetControls();
        offeringReview = false;
        review.setText("");
        review.setVisibility(View.GONE);
        preview.setVisibility(image == null ? View.GONE : View.VISIBLE);
        preview.invalidate();
        if (image != null) {
            toolbar();
            TextView heading = text("문자 인식 방식", 16, ui.ink);
            heading.setTypeface(null, android.graphics.Typeface.BOLD);
            if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            spaced(controls, heading, 12);
            recognizeButton("손글씨 인식", "서클 투 서치 · 외부 OCR", R.drawable.ui_scan_text, true, this::showExternal);
            recognizeButton("인쇄물 인식", "택배 라벨 · 인쇄물 · 문자 캡처", R.drawable.ui_note,
                    false, () -> recognize(PickupOcrPreprocess.Mode.CONTRAST));
            advancedOptions();
        } else button("다시 열기", false, this::load);
        photoActions();
        photoScreen.post(() -> photoScreen.scrollTo(0, 0));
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
        recognition.clear();
        durations.clear();
        displayed = null;
        RectF crop = new RectF(preview.selection);
        if (crop.width() * image.getWidth() < 12 || crop.height() * image.getHeight() < 12) {
            status("인식할 영역을 더 넓게 선택하세요.");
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
                java.util.function.Consumer<Text> done = result -> {
                    if (destroyed || id != generation) return;
                    durations.put(mode, android.os.SystemClock.elapsedRealtime() - started);
                    if (result != null && !result.getText().isBlank()) {
                        variants.put(mode, result.getText());
                        if (quick) recognition.put(mode, result);
                    }
                    if (mode == PickupOcrPreprocess.Mode.ORIGINAL && selected != mode) {
                        readVariant(id, uri, turn, crop, selected, selected);
                    } else {
                        busy = false;
                        if (variants.isEmpty()) showPreview("문자를 찾지 못했습니다. 영역을 다시 선택하거나 외부 OCR을 이용하세요.");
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

    private static void runOcr(Bitmap input, java.util.function.Consumer<Text> done) {
        try {
            var recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            try {
                recognizer.process(InputImage.fromBitmap(input, 0)).addOnCompleteListener(task -> {
                    recognizer.close();
                    input.recycle();
                    done.accept(task.isSuccessful() ? task.getResult() : null);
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
        status(type + " 결과 · " + durations.getOrDefault(mode, 0L) + "ms · 사진과 대조하세요.");
        review.setText(variants.get(mode));
        review.setVisibility(View.VISIBLE);
        resetControls();
        for (var alternative : PickupOcrPreprocess.Mode.values()) {
            if (alternative != mode && variants.containsKey(alternative)) button(
                    alternative == PickupOcrPreprocess.Mode.ORIGINAL ? "원본 결과 보기"
                            : alternative == PickupOcrPreprocess.Mode.BINARY ? "흑백 결과 보기" : "보정 결과 보기",
                    false, () -> review(alternative));
        }
        button(queue.isEmpty() ? "이 문자 확인" : "확인하고 다음 사진", true, () -> {
            acceptRecognizedText(review.getText().toString(), this::next,
                    () -> status("문자가 비었거나 최대 길이를 넘었습니다. 필요한 부분만 남겨 주세요."));
        });
        actions(controls, new PhotoAction("외부 문자 인식", R.drawable.ui_scan_text, this::showExternal),
                new PhotoAction("복사한 문자 가져오기", R.drawable.ui_clipboard_paste, () -> { showExternal(); offerClipboard(); }));
        if (canSkip()) actions(controls,
                new PhotoAction("다시 인식", R.drawable.ui_autorenew, () -> showPreview("인식할 영역을 다시 선택하세요.")),
                new PhotoAction("건너뛰기", R.drawable.ui_skip, this::skipPhoto));
        else button("다시 인식", false, () -> showPreview("인식할 영역을 다시 선택하세요."));
        cancelAction();
    }

    private void acceptRecognizedText(String raw, Runnable accepted, Runnable invalid) {
        if (quick) {
            if (busy) return;
            if (raw.isBlank() || raw.length() > PickupShareActivity.MAX_TEXT) { invalid.run(); return; }
            Text result = displayed == null ? null : recognition.get(displayed);
            int number = position, id = ++generation;
            var rules = PickupRuleStore.rules();
            setBusy("사진 접수 정보 분석 중");
            WORKER.execute(() -> {
                var corrected = analyzeQuick(number, raw, result != null && raw.equals(result.getText()) ? result : null, rules);
                runOnUiThread(() -> {
                    if (destroyed || id != generation) return;
                    busy = false;
                    var existing = quickResults.get(number);
                    if (corrected.items().isEmpty() && existing != null && !existing.items().isEmpty()) {
                        quickResults.put(number, new PickupPhotoImport.Photo(number, existing.items(), corrected.notes()));
                    } else quickResults.put(number, corrected);
                    accepted.run();
                });
            });
            return;
        }
        String value = PickupImportText.normalized(raw);
        int length = results.stream().mapToInt(String::length).sum() + value.length() + results.size() * 5;
        if (value.isBlank() || length > PickupShareActivity.MAX_TEXT) { invalid.run(); return; }
        results.add(value);
        accepted.run();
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
        setContentView(photoPage);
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
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> acceptRecognizedText(field.getText().toString(), () -> {
            usedClipboard.add(key);
            leaveExternal();
            dialog.dismiss();
            if (quick) next();
            else if (queue.isEmpty()) finishText();
            else next();
        }, () -> field.setError("문자가 비었거나 최대 길이를 넘었습니다.")));
    }

    private void finishText() {
        status("접수 정보 분석 준비 중");
        if (quick) {
            var result = new Intent().putExtra(PickupShareActivity.RESULT_PHOTOS,
                    PickupImportInbox.offerPhotos(new ArrayList<>(quickResults.values())));
            var sources = new ArrayList<Uri>();
            for (var entry : retrySources.entrySet()) {
                if (getPackageName().concat(".pickup.photo").equals(entry.getValue().getAuthority())) continue;
                result.putExtra("pickup.photo." + entry.getKey(), entry.getValue());
                sources.add(entry.getValue());
            }
            if (!sources.isEmpty()) PickupShareActivity.withImages(result, sources);
            setResult(RESULT_OK, result);
        }
        else setResult(RESULT_OK, new Intent().putExtra(PickupShareActivity.RESULT_TEXT, String.join("\n---\n", results)));
        finish();
    }

    private void setBusy(String message) {
        busy = true;
        status(message);
        resetControls();
        cancelAction();
    }

    private void clearPreview() {
        if (image != null) { image.recycle(); image = null; }
        if (!quick && cameraFile != null && current != null && current.equals(cameraUri())) cleanCamera();
        preview.reset();
        quarterTurns = 0;
        variants.clear();
        recognition.clear();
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
        quickResults.clear();
        retrySources.clear();
        queue.clear();
        super.onDestroy();
    }

    private final class CropView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF display = new RectF();
        final RectF selection = new RectF(0, 0, 1, 1);
        private final RectF beforeGesture = new RectF();
        private float ax, ay, zoom = 1f, dx, dy;
        private boolean panMode = true, pinched, canCrop, moved;
        private final boolean reading;
        private final ScaleGestureDetector pinch;

        CropView(Context context) { this(context, false); }
        CropView(Context context, boolean reading) {
            super(context);
            this.reading = reading;
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector event) {
                    zoomAt(event.getScaleFactor(), event.getFocusX(), event.getFocusY());
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
            setBackground(ui.shape(ui.tonal, 12, false));
            setClipToOutline(true);
            setContentDescription(reading ? "손글씨 사진 전체 미리보기" : "사진 미리보기 및 인식 영역 선택");
        }

        void reset() {
            selection.set(0, 0, 1, 1);
            zoom = 1; dx = dy = 0; panMode = true;
            updateDisplay();
            invalidate();
            if (!reading) paintTools();
        }

        void zoom(float factor) {
            zoomAt(factor, getWidth() / 2f, getHeight() / 2f);
        }

        private void zoomAt(float factor, float x, float y) {
            if (!Float.isFinite(factor) || factor <= 0) return;
            float next = Math.max(1, Math.min(4, zoom * factor));
            float ratio = next / zoom;
            dx = x - getWidth() / 2f - (x - getWidth() / 2f - dx) * ratio;
            dy = y - getHeight() / 2f - (y - getHeight() / 2f - dy) * ratio;
            zoom = next;
            updateDisplay();
            invalidate();
        }

        private void updateDisplay() {
            if (image == null || image.isRecycled() || getWidth() == 0 || getHeight() == 0) {
                display.setEmpty();
                return;
            }
            float scale = zoom * Math.min((float)getWidth() / image.getWidth(), (float)getHeight() / image.getHeight());
            float w = image.getWidth() * scale, h = image.getHeight() * scale;
            float maxX = Math.max(0, (w - getWidth()) / 2), maxY = Math.max(0, (h - getHeight()) / 2);
            dx = Math.max(-maxX, Math.min(maxX, dx));
            dy = Math.max(-maxY, Math.min(maxY, dy));
            float x = (getWidth() - w) / 2 + dx, y = (getHeight() - h) / 2 + dy;
            display.set(x, y, x + w, y + h);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            updateDisplay();
            if (display.isEmpty()) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawBitmap(image, null, display, paint);
            if (reading) return;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ui.dp(2));
            paint.setColor(ui.info);
            canvas.drawRect(display.left + display.width() * selection.left, display.top + display.height() * selection.top,
                    display.left + display.width() * selection.right, display.top + display.height() * selection.bottom, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (busy || (!reading && offeringReview) || image == null || display.isEmpty()) return false;
            int action = event.getActionMasked();
            float rawX = event.getX(), rawY = event.getY();
            if (action == MotionEvent.ACTION_DOWN) {
                beforeGesture.set(selection);
                pinched = moved = false;
                canCrop = !panMode && display.contains(rawX, rawY);
                if (canCrop || zoom > 1 || reading) disallowScroll(true);
                ax = rawX;
                ay = rawY;
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (!pinched && canCrop) selection.set(beforeGesture);
                pinched = true;
                disallowScroll(true);
                invalidate();
            }
            pinch.onTouchEvent(event);
            if (action == MotionEvent.ACTION_POINTER_UP) {
                int remaining = event.getActionIndex() == 0 ? 1 : 0;
                ax = event.getX(remaining);
                ay = event.getY(remaining);
            } else if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
                if (panMode || pinched) {
                    if (zoom > 1) {
                        dx += rawX - ax; dy += rawY - ay;
                        updateDisplay();
                        invalidate();
                    }
                    ax = rawX; ay = rawY;
                } else if (canCrop) {
                    float x = fraction(rawX, display.left, display.width());
                    float y = fraction(rawY, display.top, display.height());
                    float startX = fraction(ax, display.left, display.width());
                    float startY = fraction(ay, display.top, display.height());
                    if (moved || Math.abs(rawX - ax) > ui.dp(6) && Math.abs(rawY - ay) > ui.dp(6)) {
                        moved = true;
                        selection.set(Math.min(startX, x), Math.min(startY, y), Math.max(startX, x), Math.max(startY, y));
                        invalidate();
                    }
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                disallowScroll(false);
                if (canCrop && !pinched && moved && (action == MotionEvent.ACTION_CANCEL
                        || selection.width() < .015f || selection.height() < .015f)) {
                    selection.set(beforeGesture);
                    invalidate();
                }
                if (action == MotionEvent.ACTION_UP && !pinched && !moved) performClick();
            }
            return true;
        }

        private void disallowScroll(boolean disallow) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(disallow);
        }

        private float fraction(float value, float start, float length) {
            return Math.max(0, Math.min(1, (value - start) / length));
        }

        @Override public boolean performClick() { return super.performClick(); }
    }
}
