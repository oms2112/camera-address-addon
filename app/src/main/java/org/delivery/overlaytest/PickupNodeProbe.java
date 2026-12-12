package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** One user-triggered, read-only snapshot kept in memory for the diagnostic build. */
final class PickupNodeProbe {
    static final int WAIT_MS = 12_000;
    private static final int MAX_NODES = 300;
    private static final int MAX_DEPTH = 28;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> LABELS = new HashSet<>(Arrays.asList(
            "롯데택배", "접수/출력", "택배/반품접수", "개인택배접수", "거래처택배접수", "반품접수",
            "보내는 사람", "받는 사람", "화물정보 입력", "이름", "전화번호1", "전화번호2",
            "주소", "상세주소", "주소검색", "주소 검색", "검색", "조회", "선택", "닫기", "확인",
            "주소 확인", "예", "아니오", "선택하신 주소가 맞습니까?",
            "도로명", "도로명주소", "지번", "지번주소", "고정송수하주", "보내는 사람 정보 저장",
            "받는 사람 정보 저장", "보내는 사람 정보와 동일", "이름을 입력해주세요.",
            "전화번호를 입력해주세요.", "주소를 검색주세요.", "주소를 검색해주세요.",
            "상세주소를 입력해주세요.", "상품명", "상품 분류", "상품 분류를 선택해주세요.",
            "신선식품", "화물가액", "원 단위로 입력해주세요.", "박스및규격", "박스 및 규격",
            "특화구분", "일반", "특화", "운임구분", "현불", "선불", "착불", "운임", "운임계산",
            "배송요청사항", "요청사항을 선택해주세요.", "개인정보활용 동의", "동의", "접수"));
    private static final Set<String> WEB = new HashSet<>(Arrays.asList(
            "android.webkit.WebView", "android.webkit.WebViewClassic"));
    private static String latest = "";
    private static final Runnable CAPTURE = PickupNodeProbe::capture;
    private static final Runnable TICK = PickupNodeProbe::updateCountdown;
    private static WindowManager countdownWindow;
    private static TextView countdownView;
    private static long captureAt;
    private static Object countdownOwner;
    private static String countdownLabel;

    static void show(Activity activity) {
        var dialog = new AlertDialog.Builder(activity).setTitle("택배 접수 화면 진단")
                .setMessage(latest.isEmpty()
                        ? "예약 후 12초 안에 최근 앱에서 스마일 마스터로 돌아가 확인할 화면을 띄우세요. 다시 애드온을 열면 결과를 볼 수 있습니다."
                        : latest)
                .setNegativeButton("닫기", null)
                .setPositiveButton("12초 후 캡처", (window, which) -> {
                    MAIN.removeCallbacks(CAPTURE);
                    latest = "캡처 대기 중입니다.";
                    long startAt = SystemClock.uptimeMillis() + WAIT_MS;
                    if (!showCountdown(CAPTURE, "접수 진단 캡처", startAt)) {
                        Toast.makeText(activity, "12초 안에 스마일 마스터의 확인할 화면을 띄우세요.",
                                Toast.LENGTH_LONG).show();
                    }
                    MAIN.postAtTime(CAPTURE, startAt);
                });
        if (!latest.isEmpty()) dialog.setNeutralButton("결과 복사", (window, which) -> {
            var clipboard = activity.getSystemService(ClipboardManager.class);
            var clip = ClipData.newPlainText("택배 접수 노드 진단", latest);
            if (Build.VERSION.SDK_INT >= 33) {
                var extras = new android.os.PersistableBundle();
                extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(clip);
        });
        dialog.show();
    }

    static boolean showCountdown(Object owner, String label, long startAt) {
        hideCountdown();
        var service = DeliveryService.current;
        if (service == null) return false;
        var window = service.getSystemService(WindowManager.class);
        if (window == null) return false;

        float density = service.getResources().getDisplayMetrics().density;
        var view = new TextView(service);
        view.setTextColor(Color.WHITE);
        view.setTextSize(15);
        view.setGravity(Gravity.CENTER);
        int horizontal = Math.round(density * 16);
        int vertical = Math.round(density * 10);
        view.setPadding(horizontal, vertical, horizontal, vertical);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var background = new GradientDrawable();
        background.setColor(0xFF152634);
        background.setCornerRadius(density * 16);
        view.setBackground(background);
        var params = new WindowManager.LayoutParams(-2, -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = Math.round(density * 56);
        countdownOwner = owner;
        countdownLabel = label;
        captureAt = startAt;
        view.setText(label + "까지 12초");
        try {
            window.addView(view, params);
        } catch (RuntimeException unavailable) {
            countdownOwner = null;
            countdownLabel = null;
            return false;
        }
        countdownWindow = window;
        countdownView = view;
        updateCountdown();
        return true;
    }

    private static void updateCountdown() {
        if (countdownView == null) return;
        long remaining = captureAt - SystemClock.uptimeMillis();
        if (remaining <= 0) {
            hideCountdown();
            return;
        }
        countdownView.setText(countdownLabel + "까지 " + ((remaining + 999) / 1000) + "초");
        MAIN.postDelayed(TICK, (remaining - 1) % 1000 + 1);
    }

    private static void hideCountdown() {
        MAIN.removeCallbacks(TICK);
        if (countdownView == null) return;
        try {
            countdownWindow.removeViewImmediate(countdownView);
        } catch (IllegalArgumentException alreadyDetached) {
            // Android already removed the window with the accessibility connection.
        } finally {
            countdownView = null;
            countdownWindow = null;
            countdownOwner = null;
            countdownLabel = null;
        }
    }

    static void hideCountdown(Object owner) {
        if (countdownOwner == owner) hideCountdown();
    }

    private static void capture() {
        hideCountdown(CAPTURE);
        var service = DeliveryService.current;
        if (service == null) {
            latest = "접근성 서비스가 연결되어 있지 않습니다.";
            return;
        }
        var root = service.getRootInActiveWindow();
        if (root == null) {
            latest = "활성 접근성 창을 가져오지 못했습니다.";
            return;
        }
        try {
            if (!DeliveryService.MALPS.contentEquals(safe(root.getPackageName()))) {
                latest = "캡처 시점에 스마일 마스터가 활성 창이 아니었습니다. 키보드를 닫고 다시 시도하세요.";
                return;
            }
            var report = new Report();
            walk(root, "0", 0, report);
            latest = "패키지 " + DeliveryService.MALPS + "\nWebView 노드 " + report.web
                    + " · 편집 노드 " + report.editable + " · SET_TEXT 노드 " + report.setText
                    + " · 확인 노드 " + report.count
                    + (report.limited ? " (수집 한도 도달)" : "") + "\n\n" + report.rows;
        } catch (RuntimeException changed) {
            latest = "캡처 중 화면이 바뀌었습니다. 화면이 열린 상태에서 다시 시도하세요.";
        } finally {
            root.recycle();
        }
    }

    private static void walk(AccessibilityNodeInfo node, String path, int depth, Report report) {
        if (report.count >= MAX_NODES || depth > MAX_DEPTH) {
            report.limited = true;
            return;
        }
        String owner = safe(node.getPackageName());
        if (!owner.isEmpty() && !DeliveryService.MALPS.equals(owner)) return;
        report.count++;
        String type = safe(node.getClassName());
        boolean canSetText = hasAction(node, AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT);
        if (WEB.contains(type)) report.web++;
        if (node.isEditable()) report.editable++;
        if (canSetText) report.setText++;
        String id = safe(node.getViewIdResourceName());
        report.rows.append(path).append(" class=").append(type.matches("[A-Za-z0-9_.$]{1,150}") ? type : "—")
                .append(" id=").append(id.matches("com\\.ldcc\\.lemp\\.smapp:id/[A-Za-z_][A-Za-z0-9_]{0,95}") ? id : "—")
                .append(" text=").append(label(node.getText())).append(" desc=").append(label(node.getContentDescription()));
        if (Build.VERSION.SDK_INT >= 26) report.rows.append(" hint=").append(label(node.getHintText()));
        report.rows.append(node.isVisibleToUser() ? " visible" : " hidden")
                .append(node.isEnabled() ? " enabled" : " disabled");
        if (node.isEditable()) report.rows.append(" editable");
        if (canSetText) report.rows.append(" SET_TEXT");
        if (hasAction(node, AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) report.rows.append(" CLICK");
        if (hasAction(node, AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)) report.rows.append(" SCROLL_FORWARD");
        if (node.isCheckable()) report.rows.append(node.isChecked() ? " checked" : " unchecked");
        if (node.isSelected()) report.rows.append(" selected");
        report.rows.append('\n');
        for (int i = 0; i < node.getChildCount(); i++) {
            if (report.count >= MAX_NODES) {
                report.limited = true;
                break;
            }
            var child = node.getChild(i);
            if (child == null) continue;
            try {
                walk(child, path + "." + i, depth + 1, report);
            } finally {
                child.recycle();
            }
        }
    }

    private static boolean hasAction(AccessibilityNodeInfo node, AccessibilityNodeInfo.AccessibilityAction action) {
        return node.getActionList().contains(action);
    }

    private static String safe(CharSequence value) {
        return value == null ? "" : value.toString();
    }

    private static String label(CharSequence value) {
        String text = safe(value).trim().replaceFirst("[*★]$", "").trim();
        return text.isEmpty() ? "—" : LABELS.contains(text) ? text : "[가림]";
    }

    private static final class Report {
        final StringBuilder rows = new StringBuilder();
        int count;
        int web;
        int editable;
        int setText;
        boolean limited;
    }

    private PickupNodeProbe() {}
}
