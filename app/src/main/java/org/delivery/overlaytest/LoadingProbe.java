package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/**
 * Staging-only, read-only recorder for Smile Master's long loading spinners. It never acts on a node.
 * Per spinner it keeps the window shape (class names and counts), whether the page behind already
 * showed content, how long it lasted, and the names Smile Master looked up meanwhile (from the font
 * block). Node text is never kept except a fixed list of screen labels.
 */
final class LoadingProbe {
    static final boolean ENABLED = "parser-staging".equals(BuildConfig.PARSER_RULES_REF);
    private static final String[] LABELS = {"배송완료", "배달완료", "집하완료", "집하", "사진촬영", "서명", "인수자", "전송"};
    private static final long POLL_MS = 400, KEEP_MS = 1_500;
    private static final int EPISODES = 8, NODES = 2_500;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> episodes = new ArrayDeque<>();
    /** Every window change, whatever the loader looks like: time, app windows and the top class. */
    private static final ArrayDeque<String> timeline = new ArrayDeque<>();
    private static String lastWindows = "";
    /** Shape of Smile Master's top window, sampled for a while after each screen change. */
    private static final ArrayDeque<String> structure = new ArrayDeque<>();
    private static String lastStructure = "";
    private static long watchUntil, watchStart;
    private static final Runnable SAMPLE = LoadingProbe::sample;
    private static AccessibilityService service;
    private static String activity = "";
    private static final Runnable CHECK = LoadingProbe::check;
    private static long lastContentCheck;

    // The spinner being watched.
    private static long started = -1, contentAt = -1, wallStarted;
    private static String shape, labels, startActivity;
    private static int contentPeak;

    static void onEvent(AccessibilityService owner, AccessibilityEvent event) {
        if (!ENABLED) return;
        service = owner;
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.getClassName() != null) {
            activity = shortName(event.getClassName());
            note("창 " + activity);
            long now = SystemClock.elapsedRealtime();
            if (now > watchUntil) { watchStart = now; lastStructure = ""; }
            watchUntil = now + 60_000;
            MAIN.removeCallbacks(SAMPLE);
            MAIN.postDelayed(SAMPLE, 100);
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            MAIN.post(LoadingProbe::noteWindows);
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // Page changes come in bursts; one look a second is enough to catch a page's own loader.
            long now = SystemClock.elapsedRealtime();
            if (started >= 0 || now - lastContentCheck < 1_000) return;
            lastContentCheck = now;
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (started < 0) {
                MAIN.removeCallbacks(CHECK);
                MAIN.postDelayed(CHECK, 150);
            }
        }
    }

    private static void note(String what) {
        timeline.addLast(String.format(Locale.KOREA, "  %tH:%<tM:%<tS.%<tL ", System.currentTimeMillis()) + what);
        while (timeline.size() > 60) timeline.removeFirst();
    }

    /** The app's windows as type and root class, noted only when they change. */
    private static void noteWindows() {
        var owner = service;
        if (owner == null) return;
        List<AccessibilityWindowInfo> windows;
        try { windows = owner.getWindows(); } catch (RuntimeException unavailable) { return; }
        var out = new StringBuilder();
        for (var window : windows) {
            AccessibilityNodeInfo root;
            try { root = window.getRoot(); } catch (RuntimeException gone) { continue; }
            if (root == null || root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) continue;
            var box = new Rect();
            window.getBoundsInScreen(box);
            out.append(out.length() > 0 ? " + " : "").append(windowType(window.getType()))
                    .append(window.isActive() ? "*" : "").append(' ')
                    .append(root.getClassName() == null ? "?" : shortName(root.getClassName()))
                    .append(' ').append(box.width()).append('×').append(box.height());
            int[] counts = new int[3];
            LoadingGuard.count(root, counts);
            out.append(" (칸 ").append(counts[0] > 20 ? "20+" : String.valueOf(counts[0])).append(" · 글자 ").append(counts[1])
                    .append(" · 누름 ").append(counts[2]).append(')');
            if (box.height() < metrics(owner) * 3 / 4) {
                var words = new StringBuilder();
                keywords(root, words, new int[1]);
                if (words.length() > 0) out.append(" 낱말[").append(words.toString().trim()).append(']');
            }
        }
        String now = out.length() == 0 ? "스마일 마스터 창 없음" : out.toString();
        if (now.equals(lastWindows)) return;
        lastWindows = now;
        note("창 목록 " + now);
    }

    /**
     * Class counts, page text count and small centered views with no text (spinner candidates) of the
     * top Smile Master window. Saved only when it changes, with the time since the screen changed.
     */
    private static void sample() {
        var owner = service;
        long now = SystemClock.elapsedRealtime();
        if (owner == null || now > watchUntil) return;
        MAIN.postDelayed(SAMPLE, 300);
        List<AccessibilityWindowInfo> windows;
        try { windows = owner.getWindows(); } catch (RuntimeException unavailable) { return; }
        AccessibilityNodeInfo top = null;
        for (var window : windows) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root;
            try { root = window.getRoot(); } catch (RuntimeException gone) { continue; }
            if (root != null && root.getPackageName() != null && DeliveryService.MALPS.contentEquals(root.getPackageName())) { top = root; break; }
        }
        if (top == null) return;
        var metrics = owner.getResources().getDisplayMetrics();
        var shape = new Shape(metrics.widthPixels / 2, metrics.heightPixels / 2);
        shapeWalk(top, shape, false);
        var counts = new StringBuilder();
        shape.classes.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(8)
                .forEach(e -> counts.append(counts.length() > 0 ? " " : "").append(e.getKey()).append(e.getValue()));
        String now2 = "칸 " + shape.nodes + (shape.nodes > 1_500 ? "+" : "") + " · 웹 글자 " + shape.webText
                + " · " + counts + (shape.candidates.length() > 0 ? "\n      가운데 작은 칸: " + shape.candidates : "")
                + (shape.covers.length() > 0 ? "\n      화면 덮는 칸: " + shape.covers : "");
        if (now2.equals(lastStructure)) return;
        lastStructure = now2;
        structure.addLast(String.format(Locale.KOREA, "  %tH:%<tM:%<tS.%<tL (+%.1f초) ", System.currentTimeMillis(),
                (now - watchStart) / 1000.0) + now2);
        while (structure.size() > 60) structure.removeFirst();
    }

    private static final class Shape {
        final int cx, cy;
        int nodes, webText;
        final java.util.HashMap<String, Integer> classes = new java.util.HashMap<>();
        final StringBuilder candidates = new StringBuilder(), covers = new StringBuilder();
        Shape(int cx, int cy) { this.cx = cx; this.cy = cy; }
    }

    private static void shapeWalk(AccessibilityNodeInfo node, Shape shape, boolean inWeb) {
        if (node == null || shape.nodes++ > 1_500) return;
        String cls = node.getClassName() == null ? "?" : shortName(node.getClassName());
        boolean visible = node.isVisibleToUser();
        if (visible) shape.classes.merge(cls, 1, Integer::sum);
        boolean web = inWeb || cls.endsWith("WebView");
        CharSequence text = node.getText(), said = node.getContentDescription();
        boolean hasText = text != null && text.toString().trim().length() > 0 || said != null && said.toString().trim().length() > 0;
        if (visible && web && hasText) shape.webText++;
        if (visible && !hasText) {
            var box = new Rect();
            node.getBoundsInScreen(box);
            int w = box.width(), h = box.height();
            if (w >= 24 && h >= 24 && w <= 420 && h <= 420 && Math.abs(box.centerX() - shape.cx) < 300
                    && Math.abs(box.centerY() - shape.cy) < 500 && shape.candidates.length() < 220)
                shape.candidates.append(shape.candidates.length() > 0 ? ", " : "").append(cls).append(web ? "(웹)" : "")
                        .append(' ').append(w).append('×').append(h).append('@').append(box.centerX()).append(',').append(box.centerY());
            if (w >= shape.cx * 2 * 9 / 10 && h >= shape.cy * 2 * 6 / 10 && !cls.endsWith("WebView") && shape.covers.length() < 160
                    && node.getParent() != null)
                shape.covers.append(shape.covers.length() > 0 ? ", " : "").append(cls).append(web ? "(웹)" : "")
                        .append(' ').append(w).append('×').append(h).append(node.isClickable() ? " 누름" : "");
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child;
            try { child = node.getChild(i); } catch (RuntimeException gone) { continue; }
            shapeWalk(child, shape, web);
        }
    }

    /** Fixed words found in a dialog's text; the text itself is never kept. */
    private static final String[] WORDS = {"위치", "GPS", "gps", "네트워크", "통신", "인터넷", "연결", "오류", "에러", "실패",
            "재시도", "다시", "서버", "시간", "초과", "권한", "저장", "전송", "완료", "로그인", "업데이트", "버전", "확인", "취소",
            "아니오", "종료", "데이터", "조회", "없습니다", "잠시"};

    private static void keywords(AccessibilityNodeInfo node, StringBuilder words, int[] seen) {
        if (node == null || seen[0]++ > 60) return;
        CharSequence text = node.getText();
        if (text != null) {
            String value = text.toString();
            for (String word : WORDS)
                if (value.contains(word) && words.indexOf(word + " ") < 0) words.append(word).append(' ');
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            try { keywords(node.getChild(i), words, seen); } catch (RuntimeException gone) { }
        }
    }

    private static int metrics(AccessibilityService owner) { return owner.getResources().getDisplayMetrics().heightPixels; }

    static String report() {
        var out = new StringBuilder("스마일 마스터 로딩 진단 · ").append(BuildConfig.VERSION_NAME).append(' ');
        String sha = BuildConfig.SOURCE_COMMIT;
        out.append(sha.matches("[0-9a-f]{40}") ? sha.substring(0, 7) : "미확인");
        out.append("\n이름·주소·전화번호·송장번호는 기록하지 않습니다. 화면 구조와 인터넷 주소 이름만 남깁니다.");
        out.append("\n글꼴 차단 ").append(FontBlockVpnService.running() ? "켜짐 (주소 조회 기록 있음)" : "꺼짐 (주소 조회 기록 없음)");
        if (started >= 0) out.append("\n\n지금 로딩 중 · ").append((SystemClock.elapsedRealtime() - started) / 100 / 10.0).append("초째");
        out.append("\n\n오래 걸린 로딩 ").append(episodes.size()).append("건 (1.5초 이상, 최근 순)");
        if (episodes.isEmpty()) out.append("\n아직 없음 · 스마일 마스터에서 로딩이 길게 뜬 뒤 다시 복사해 주세요.");
        for (String episode : episodes) out.append("\n\n").append(episode);
        out.append("\n\n").append(LoadingGuard.report());
        out.append("\n\n화면 구조 변화 (화면이 바뀐 뒤 60초 동안, 최근 ").append(structure.size()).append("건)");
        for (String line : structure) out.append('\n').append(line);
        out.append("\n\n창 변화 기록 (최근 ").append(timeline.size()).append("건)");
        for (String line : timeline) out.append('\n').append(line);
        out.append("\n\n최근 주소 조회 (마지막 40건)\n").append(FontBlockVpnService.recentLookups(40, -1, -1));
        return out.toString();
    }

    private static void check() {
        var owner = service;
        if (owner == null) return;
        List<AccessibilityWindowInfo> windows;
        try { windows = owner.getWindows(); } catch (RuntimeException unavailable) { return; }
        var scan = new Scan();
        int appWindows = 0;
        for (var window : windows) {
            AccessibilityNodeInfo root;
            try { root = window.getRoot(); } catch (RuntimeException gone) { continue; }
            if (root == null) continue;
            CharSequence pkg = root.getPackageName();
            if (pkg == null || !DeliveryService.MALPS.contentEquals(pkg)) continue;
            appWindows++;
            scan.windows.append(appWindows > 1 ? " / " : "").append(windowType(window.getType()))
                    .append(window.isActive() ? "*" : "");
            walk(root, scan, 0);
        }
        long now = SystemClock.elapsedRealtime();
        boolean loading = scan.spinners > 0;
        if (loading && started < 0) {
            started = now;
            wallStarted = System.currentTimeMillis();
            contentAt = scan.webText > 0 ? now : -1;
            contentPeak = scan.webText;
            startActivity = activity;
            shape = "창 " + appWindows + "개 (" + scan.windows + ") · 로딩 표시 " + scan.spinners + "개 ("
                    + scan.spinnerShape + ") · 웹화면 " + scan.webViews + "개";
            labels = scan.labels.toString().trim();
        } else if (loading && now - started > 60_000) {
            // A bar that never goes away is part of the screen, not a loader: record it once and stop watching.
            finish(now, scan);
        } else if (loading) {
            if (scan.webText > contentPeak) contentPeak = scan.webText;
            if (contentAt < 0 && scan.webText > 0) contentAt = now;
            if (labels.isEmpty()) labels = scan.labels.toString().trim();
        } else if (started >= 0) {
            finish(now, scan);
        }
        MAIN.removeCallbacks(CHECK);
        if (started >= 0) MAIN.postDelayed(CHECK, POLL_MS);
    }

    private static void finish(long now, Scan after) {
        long lasted = now - started;
        if (lasted >= KEEP_MS) {
            var line = new StringBuilder();
            line.append(String.format(Locale.KOREA, "%tH:%<tM:%<tS", wallStarted)).append(" · ")
                    .append(lasted / 100 / 10.0).append("초 · 화면 ").append(startActivity.isEmpty() ? "?" : startActivity)
                    .append(labels.isEmpty() ? "" : " · 글자 [" + labels + "]");
            line.append('\n').append(shape);
            line.append("\n뒤 화면 내용: ").append(contentAt < 0 ? "로딩 중에는 안 보임"
                    : "로딩 " + (contentAt - started) / 100 / 10.0 + "초 만에 보임 (글자 칸 최대 " + contentPeak + "개)");
            line.append("\n끝난 뒤: 웹화면 ").append(after.webViews).append("개 · 글자 칸 ").append(after.webText)
                    .append("개 · 화면 ").append(activity.equals(startActivity) ? "같음" : activity);
            line.append("\n그동안 주소 조회\n").append(FontBlockVpnService.recentLookups(30, started - 2_000, now));
            episodes.addFirst(line.toString());
            while (episodes.size() > EPISODES) episodes.removeLast();
        }
        started = -1;
        contentAt = -1;
    }

    private static final class Scan {
        int spinners, webViews, webText, nodes;
        final StringBuilder windows = new StringBuilder(), spinnerShape = new StringBuilder(), labels = new StringBuilder();
    }

    private static void walk(AccessibilityNodeInfo node, Scan scan, int webDepth) {
        if (node == null || scan.nodes++ > NODES) return;
        String cls = node.getClassName() == null ? "" : node.getClassName().toString();
        boolean visible = node.isVisibleToUser();
        if (visible && cls.endsWith("ProgressBar")) {
            scan.spinners++;
            if (scan.spinnerShape.length() < 120) {
                var box = new Rect();
                node.getBoundsInScreen(box);
                AccessibilityNodeInfo parent = node.getParent();
                scan.spinnerShape.append(scan.spinnerShape.length() > 0 ? ", " : "")
                        .append(box.width()).append('×').append(box.height())
                        .append(parent != null && parent.getClassName() != null ? " in " + shortName(parent.getClassName()) : "")
                        .append(webDepth > 0 ? " (웹 안)" : "");
            }
        }
        boolean web = cls.endsWith("WebView");
        if (web) scan.webViews++;
        int depth = web ? 1 : webDepth > 0 ? webDepth + 1 : 0;
        if (visible && depth > 1) {
            CharSequence text = node.getText();
            if (text != null && text.toString().trim().length() > 0) {
                scan.webText++;
                String plain = text.toString().trim();
                for (String label : LABELS)
                    if (plain.equals(label) && scan.labels.indexOf(label) < 0 && scan.labels.length() < 60)
                        scan.labels.append(label).append(' ');
            }
        }
        // A spinner drawn inside the page (an HTML loader) shows up as a view with a fixed loading label.
        if (visible && depth > 1) {
            CharSequence description = node.getContentDescription();
            String said = description == null ? (node.getText() == null ? "" : node.getText().toString()) : description.toString();
            String lower = said.toLowerCase(Locale.ROOT);
            if (lower.equals("loading") || lower.equals("loading...") || said.equals("로딩중") || said.equals("로딩 중")
                    || said.equals("처리중") || said.equals("처리 중") || said.startsWith("잠시만")) {
                scan.spinners++;
                if (scan.spinnerShape.length() < 120)
                    scan.spinnerShape.append(scan.spinnerShape.length() > 0 ? ", " : "").append("웹 로딩 글자");
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child;
            try { child = node.getChild(i); } catch (RuntimeException gone) { continue; }
            walk(child, scan, depth);
        }
    }

    private static String windowType(int type) {
        return switch (type) {
            case AccessibilityWindowInfo.TYPE_APPLICATION -> "앱";
            case AccessibilityWindowInfo.TYPE_SYSTEM -> "시스템";
            case AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "키보드";
            default -> "기타" + type;
        };
    }

    private static String shortName(CharSequence name) {
        String value = name.toString();
        int dot = value.lastIndexOf('.');
        return dot >= 0 ? value.substring(dot + 1) : value;
    }

    private LoadingProbe() {}
}
