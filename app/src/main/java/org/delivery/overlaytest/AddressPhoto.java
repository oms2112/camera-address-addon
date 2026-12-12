package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.annotation.TargetApi;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class AddressPhoto {
    static final String KEY = "saveAddressPhoto";
    private final DeliveryService service;
    private int window = -1;
    private int generation;
    private static final String BUTTON_X = "addressPhotoButtonX";
    private static final String BUTTON_Y = "addressPhotoButtonY";
    private boolean saving;
    private boolean saved;
    private TextView confirm;
    private boolean manualSave;
    private final Rect confirmBounds = new Rect();
    private final Rect cameraConfirmBounds = new Rect();
    static final String CONFIRM_DELAY = "cameraConfirmDelayMs";
    static final int DEFAULT_CONFIRM_DELAY_MS = 180;
    static final int MAX_CONFIRM_DELAY_MS = 3000;
    static final String CONFIRM_X = "cameraConfirmX";
    static final String CONFIRM_Y = "cameraConfirmY";
    private static final String CONFIRM_FRAME = "cameraConfirmFrame";
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private TextView registration;
    private final Runnable expireRegistration = this::removeRegistration;
    private final Rect tapBounds = new Rect();
    private Rect frameBounds;
    private int controlsTop;
    private TextView banner;
    private String name;

    AddressPhoto(DeliveryService service) { this.service = service; }

    void update(AccessibilityNodeInfo root, List<Address> addresses, TextView currentBanner) {
        if (root.getWindowId() == window && saving) return;
        Review review = new Review();
        scan(root, null, 0, review);
        if (review.flags != 3 || addresses.isEmpty()
                || addresses.stream().anyMatch(a -> a.source() == Address.Source.CHECK
                || a.source() == Address.Source.RECIPIENT)) {
            hide();
            return;
        }
        int id = root.getWindowId();
        if (id != window) {
            hide();
            window = id;
        }
        if (saved || saving) return;
        Rect bounds = new Rect();
        root.getBoundsInScreen(bounds);
        if (bounds.height() <= 0 || review.bottom <= bounds.top) return;
        boolean fallback = review.confirmCount != 1 || review.target.isEmpty();
        float density = service.getResources().getDisplayMetrics().density;
        int margin = Math.round(12 * density);
        int width = Math.min(bounds.width() - 2 * margin, Math.round(160 * density));
        int height = Math.round(48 * density);
        int right = bounds.right - margin;
        int bottom = review.bottom - Math.round(6 * density);
        if (width <= 0 || bottom - height < bounds.top) return;
        Rect target = new Rect(right - width, bottom - height, right, bottom);
        var preferences = AddonState.preferences(service);
        if (preferences.contains(BUTTON_X) && preferences.contains(BUTTON_Y)) {
            target.offsetTo(bounds.left + Math.round((bounds.width() - width)
                            * preferences.getFloat(BUTTON_X, 1)),
                    bounds.top + Math.round((bounds.height() - height)
                            * preferences.getFloat(BUTTON_Y, 1)));
        }
        Address first = addresses.get(0);
        name = first.displayAddress().isEmpty() ? first.building() + " " + first.unit() : first.displayAddress();
        frameBounds = bounds;
        controlsTop = review.bottom;
        banner = currentBanner;
        if (confirm != null && confirmBounds.equals(target) && manualSave == fallback
                && cameraConfirmBounds.equals(review.target)
                && tapBounds.equals(review.safeConfirmLabel())) return;
        removeConfirm();
        if (confirm != null) return;
        TextView view = new TextView(service);
        view.setGravity(Gravity.CENTER);
        view.setText("주소 사진 저장");
        view.setTextColor(0xFFFFFFFF);
        view.setTextSize(16);
        view.setBackgroundColor(0xFFB92327);
        view.setImportantForAccessibility(TextView.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        view.setOnClickListener(ignored -> saveAndConfirm());
        var params = new WindowManager.LayoutParams(target.width(), target.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = target.left;
        params.y = target.top;
        enableDrag(view, params);
        try {
            service.getSystemService(WindowManager.class).addView(view, params);
            confirm = view;
            confirmBounds.set(target);
            cameraConfirmBounds.set(review.target);
            tapBounds.set(review.safeConfirmLabel());
            manualSave = fallback;
        } catch (RuntimeException failure) {
            Toast.makeText(service, "주소 사진 저장용 확인 버튼을 표시하지 못했습니다.", Toast.LENGTH_SHORT).show();
            saved = true;
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // Taps invoke performClick.
    private void enableDrag(TextView view, WindowManager.LayoutParams params) {
        int slop = ViewConfiguration.get(service).getScaledTouchSlop();
        view.setOnTouchListener(new android.view.View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startX;
            private int startY;
            private boolean dragging;

            @Override public boolean onTouch(android.view.View touched, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = params.x;
                        startY = params.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                    case MotionEvent.ACTION_UP:
                        if (saving || saved || frameBounds == null) return true;
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        dragging |= Math.hypot(dx, dy) > slop;
                        if (dragging) {
                            Rect frame = frameBounds;
                            int x = Math.max(frame.left, Math.min(frame.right - params.width, startX + Math.round(dx)));
                            int y = Math.max(frame.top, Math.min(frame.bottom - params.height, startY + Math.round(dy)));
                            if (params.x != x || params.y != y) {
                                params.x = x;
                                params.y = y;
                                service.getSystemService(WindowManager.class).updateViewLayout(view, params);
                                confirmBounds.offsetTo(x, y);
                            }
                            AddonState.preferences(service).edit()
                                    .putFloat(BUTTON_X, (x - frame.left) / (float) Math.max(1, frame.width() - params.width))
                                    .putFloat(BUTTON_Y, (y - frame.top) / (float) Math.max(1, frame.height() - params.height))
                                    .apply();
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            view.performClick();
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private void saveAndConfirm() {
        if (saving || saved || window < 0 || !enabled() || !sameReview(false)
                || banner == null || banner.getWidth() <= 0 || banner.getHeight() <= 0) return;
        Bitmap header = Bitmap.createBitmap(banner.getWidth(), banner.getHeight(), Bitmap.Config.ARGB_8888);
        banner.draw(new Canvas(header));
        saving = true;
        confirm.setText("저장 중…");
        capture(window, generation, header, name, frameBounds, controlsTop);
    }

    private static final class Review {
        int flags;
        int bottom = Integer.MAX_VALUE;
        int visited;
        int confirmCount;
        final Rect confirmLabel = new Rect();
        final Rect retryLabels = new Rect();
        boolean ambiguousConfirmLabel;

        Rect safeConfirmLabel() {
            if (ambiguousConfirmLabel || retryLabels.isEmpty() || Rect.intersects(confirmLabel, retryLabels)) {
                return new Rect();
            }
            return confirmLabel;
        }
        final Rect target = new Rect();
        AccessibilityNodeInfo action;
        boolean resolveAction;
    }

    private static void scan(AccessibilityNodeInfo node, AccessibilityNodeInfo parent, int depth, Review review) {
        if (depth >= 32 || ++review.visited > 500 || !node.isVisibleToUser()) return;
        int flag = label(node.getText()) | label(node.getContentDescription());
        if (flag != 0) {
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            if (!bounds.isEmpty()) {
                review.flags |= flag;
                if ((flag & 2) != 0) review.retryLabels.union(bounds);
                if (flag == 1 && node.isEnabled()) {
                    if (!review.confirmLabel.isEmpty() && !review.confirmLabel.equals(bounds)) {
                        review.ambiguousConfirmLabel = true;
                    }
                    review.confirmLabel.set(bounds);
                }
                review.bottom = Math.min(review.bottom, bounds.top);
                if ((flag & 1) != 0 && node.isEnabled()) {
                    AccessibilityNodeInfo target = (node.isClickable() || node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) ? node
                            : parent != null && parent.isClickable() && parent.isEnabled() && parent.getChildCount() == 1
                            ? parent : null;
                    if (target != null) {
                        review.confirmCount++;
                        if (review.confirmCount == 1) {
                            target.getBoundsInScreen(review.target);
                            if (!review.target.isEmpty()) review.bottom = Math.min(review.bottom, review.target.top);
                            if (review.resolveAction) review.action = AccessibilityNodeInfo.obtain(target);
                        }
                    }
                }
            }
        }
        for (int i = 0; i < node.getChildCount() && review.visited < 500; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { scan(child, node, depth + 1, review); }
            finally { child.recycle(); }
        }
    }

    private static int label(CharSequence text) {
        if (text == null || text.length() > 20) return 0;
        return switch (text.toString().replaceAll("\\s+", "").toLowerCase(Locale.ROOT)) {
            case "확인", "ok", "usephoto", "usepicture" -> 1;
            case "다시시도", "다시찍기", "다시촬영", "재촬영", "다시", "retry", "retake" -> 2;
            default -> 0;
        };
    }

    @TargetApi(34)
    private void capture(int id, int request, Bitmap header, String name, Rect bounds, int bottom) {
        try {
            service.takeScreenshotOfWindow(id, service.getMainExecutor(), new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult screenshot) {
                    Bitmap picture = null;
                    try (HardwareBuffer buffer = screenshot.getHardwareBuffer()) {
                        if (request == generation && enabled()) {
                            Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.getColorSpace());
                            if (hardware != null) {
                                try { picture = hardware.copy(Bitmap.Config.ARGB_8888, false); }
                                finally { hardware.recycle(); }
                            }
                        }
                    } catch (RuntimeException ignored) {}
                    if (picture == null) {
                        onFailure(AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR);
                        return;
                    }
                    Bitmap frame = picture;
                    new Thread(() -> {
                        boolean success;
                        try { success = write(frame, header, name, bounds, bottom); }
                        finally { frame.recycle(); header.recycle(); }
                        boolean result = success;
                        service.getMainExecutor().execute(() -> finish(request, result));
                    }, "address-photo").start();
                }

                @Override public void onFailure(int errorCode) {
                    header.recycle();
                    if (request == generation && enabled()) finish(request, false);
                }
            });
        } catch (RuntimeException unavailable) {
            header.recycle();
            finish(request, false);
        }
    }

    private boolean enabled() {
        return AddonState.preferences(service).getBoolean(KEY, false);
    }

    private boolean write(Bitmap picture, Bitmap banner, String name, Rect bounds, int controlsTop) {
        var resolver = service.getContentResolver();
        Uri item = null;
        Bitmap output = null;
        try {
            int width = picture.getWidth();
            int bottom = Math.min(picture.getHeight(),
                    (int) ((long) picture.getHeight() * (controlsTop - bounds.top) / bounds.height()));
            if (bottom <= 0) return false;
            int top = 0;
            int trim = bottom / 3;
            while (top < trim && blackRow(picture, top)) top++;
            int minimum = Math.max(top + 1, bottom - trim);
            while (bottom > minimum && blackRow(picture, bottom - 1)) bottom--;
            bottom = trimControlFragment(picture, top, bottom);
            int header = Math.max(1, Math.round((float) banner.getHeight() * width / banner.getWidth()));
            output = Bitmap.createBitmap(width, bottom - top + header, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            canvas.drawColor(0xFF152430);
            var filter = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(banner, null, new Rect(0, 0, width, header), filter);
            canvas.drawBitmap(picture, new Rect(0, top, width, bottom),
                    new Rect(0, header, width, output.getHeight()), filter);
            String firstLine = name.replaceAll("[^\\p{L}\\p{N} _-]", "").trim();
            if (firstLine.length() > 40) firstLine = firstLine.substring(0, 40);
            String date = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, firstLine + "_" + date + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/주소 사진");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            item = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (item == null) return false;
            try (var stream = resolver.openOutputStream(item)) {
                if (stream == null || !output.compress(Bitmap.CompressFormat.JPEG, 92, stream)) return false;
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(item, values, null, null) != 1) return false;
            item = null;
            return true;
        } catch (java.io.IOException | RuntimeException failure) {
            return false;
        } finally {
            if (output != null) output.recycle();
            if (item != null) {
                try { resolver.delete(item, null, null); } catch (RuntimeException ignored) {}
            }
        }
    }

    private static int trimControlFragment(Bitmap picture, int top, int bottom) {
        int width = picture.getWidth();
        int minGap = Math.max(4, width / 60);
        int maxFragment = Math.max(minGap, width / 10);
        int limit = Math.max(top + (bottom - top) * 3 / 4, bottom - maxFragment);
        for (int row = bottom - 1; row >= limit; row--) {
            if (!blackRow(picture, row)) continue;
            int gapEnd = row + 1;
            while (row >= limit && blackRow(picture, row)) row--;
            if (gapEnd - row - 1 < minGap) continue;
            while (row > top && blackRow(picture, row)) row--;
            return row + 1;
        }
        return bottom;
    }

    private static boolean blackRow(Bitmap picture, int row) {
        for (int i = 1; i <= 24; i++) {
            if ((picture.getPixel(i * picture.getWidth() / 25, row) & 0x00FFFFFF) != 0) return false;
        }
        return true;
    }

    private boolean sameReview(boolean click) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return false;
        Review review = new Review();
        review.resolveAction = click;
        try {
            if (root.getWindowId() != window || !"com.sec.android.app.camera".equals(String.valueOf(root.getPackageName()))) return false;
            scan(root, null, 0, review);
            if (manualSave) {
                if (review.flags != 3 || !review.safeConfirmLabel().equals(tapBounds)) return false;
                if (!click) return true;
                Rect tap = review.safeConfirmLabel();
                var prefs = AddonState.preferences(service);
                int x = prefs.getInt(CONFIRM_X, -1);
                int y = prefs.getInt(CONFIRM_Y, -1);
                if (!frameBounds.flattenToString().equals(prefs.getString(CONFIRM_FRAME, ""))
                        || !tap.contains(x, y)) return false;
                Rect current = new Rect();
                root.getBoundsInScreen(current);
                if (!current.equals(frameBounds)) return false;
                removeConfirm();
                return confirm == null && scheduleConfirmTap(x, y, tap, current);
            }
            if (review.flags != 3 || review.confirmCount != 1 || !review.target.equals(cameraConfirmBounds)) return false;
            return !click || (review.action != null && review.action.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        } finally {
            if (review.action != null) review.action.recycle();
            root.recycle();
        }
    }


    private boolean scheduleConfirmTap(int x, int y, Rect target, Rect frame) {
        int request = generation;
        int reviewWindow = window;
        ui.postDelayed(() -> {
            if (request != generation || !enabled() || window != reviewWindow) return;
            if (confirm != null || registration != null || !validateRegistration(target, frame)) {
                confirmStatus("확인 화면을 다시 검증하지 못했습니다.");
                return;
            }
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, y);
            var gesture = new android.accessibilityservice.GestureDescription.Builder()
                    .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 50))
                    .build();
            try {
                if (!service.dispatchGesture(gesture, new AccessibilityService.GestureResultCallback() {
                    @Override public void onCancelled(android.accessibilityservice.GestureDescription gesture) {
                        if (request == generation) confirmStatus("Android가 자동 탭을 취소했습니다.");
                    }

                    @Override public void onCompleted(android.accessibilityservice.GestureDescription gesture) {
                        ui.postDelayed(() -> {
                            if (request == generation && window == reviewWindow
                                    && validateRegistration(target, frame)) {
                                confirmStatus("자동 탭은 끝났지만 카메라 확인 화면이 그대로입니다.");
                            }
                        }, 600);
                    }
                }, ui)) confirmStatus("Android가 자동 탭 요청을 받지 않았습니다.");
            } catch (RuntimeException unavailable) {
                confirmStatus("자동 탭을 실행하지 못했습니다.");
            }
        }, AddonState.preferences(service).getInt(CONFIRM_DELAY, DEFAULT_CONFIRM_DELAY_MS));
        return true;
    }

    private void confirmStatus(String message) {
        Toast.makeText(service, message + " 카메라 확인을 직접 눌러 주세요.", Toast.LENGTH_LONG).show();
    }

    private boolean offerRegistration(Rect target) {
        if (target.isEmpty() || confirm != null || registration != null) return false;
        TextView marker = new TextView(service);
        marker.setText("확인");
        marker.setTextColor(0xFFFFFFFF);
        marker.setBackgroundColor(0xFFB92327);
        marker.setGravity(Gravity.CENTER);
        int request = generation;
        Rect frame = new Rect(frameBounds);
        marker.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() != MotionEvent.ACTION_UP) return true;
            int x = Math.round(event.getRawX());
            int y = Math.round(event.getRawY());
            removeRegistration();
            if (registration != null || request != generation || !enabled()
                    || !target.contains(x, y) || !validateRegistration(target, frame)) {
                promptManualConfirm();
                return true;
            }
            AddonState.preferences(service).edit().putInt(CONFIRM_X, x).putInt(CONFIRM_Y, y)
                    .putString(CONFIRM_FRAME, frame.flattenToString()).apply();
            scheduleConfirmTap(x, y, target, frame);
            return true;
        });
        var params = new WindowManager.LayoutParams(target.width(), target.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = target.left;
        params.y = target.top;
        try {
            service.getSystemService(WindowManager.class).addView(marker, params);
            registration = marker;
            ui.postDelayed(expireRegistration, 8000);
            Toast.makeText(service, "확인 좌표가 없습니다. 초록색 확인을 한 번 눌러 등록하세요.",
                    Toast.LENGTH_LONG).show();
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private boolean validateRegistration(Rect target, Rect frame) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return false;
        try {
            if (root.getWindowId() != window
                    || !"com.sec.android.app.camera".equals(String.valueOf(root.getPackageName()))) return false;
            Rect current = new Rect();
            root.getBoundsInScreen(current);
            if (!frame.equals(current)) return false;
            Review review = new Review();
            scan(root, null, 0, review);
            return review.flags == 3 && target.equals(review.safeConfirmLabel());
        } finally {
            root.recycle();
        }
    }

    private void removeRegistration() {
        ui.removeCallbacks(expireRegistration);
        if (registration != null) {
            registration = OverlayRemoval.hideAndRemove(service.getSystemService(WindowManager.class), registration);
        }
    }

    private void promptManualConfirm() {
        Toast.makeText(service, "주소 사진을 저장했습니다. 카메라 확인을 눌러 주세요.",
                Toast.LENGTH_SHORT).show();
    }

    private void finish(int request, boolean result) {
        if (request != generation || !enabled()) return;
        saving = false;
        if (!result) {
            if (confirm != null) confirm.setText("주소 사진 저장");
            Toast.makeText(service, "저장하지 못했습니다. 확인을 다시 눌러 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        saved = true;
        Rect registrationTarget = manualSave ? new Rect(tapBounds) : new Rect();
        boolean clicked;
        try { clicked = sameReview(true); }
        catch (RuntimeException failure) { clicked = false; }
        removeConfirm();
        if (!clicked && !offerRegistration(registrationTarget)) promptManualConfirm();
    }

    private void removeConfirm() {
        if (confirm == null) return;
        confirm = OverlayRemoval.hideAndRemove(service.getSystemService(WindowManager.class), confirm);
        if (confirm == null) {
            confirmBounds.setEmpty();
            cameraConfirmBounds.setEmpty();
            tapBounds.setEmpty();
        }
    }

    void hide() {
        removeRegistration();
        removeConfirm();
        if (window >= 0) generation++;
        window = -1;
        saving = false;
        saved = false;
        banner = null;
    }
}
