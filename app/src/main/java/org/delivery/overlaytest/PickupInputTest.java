package org.delivery.overlaytest;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;

final class PickupInputTest {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String[] LABELS = {"이름", "전화번호1", "전화번호2"};
    private static final String[] TEST = {"테스트송신", "01000000001", "01000000002",
            "테스트수신", "01000000003", "01000000004"};
    private static String status = "아직 입력 테스트를 하지 않았습니다.";
    private static boolean active;
    private static boolean needsApproval;
    private static int index;
    private static boolean firstFocus;
    private static boolean secondFocus;
    private static int[] approvedFields;
    private static int[] initialFields;
    private static final Runnable STEP = PickupInputTest::step;

    static String status() { return status; }
    static boolean needsApproval() { return needsApproval; }

    static void start(boolean overwrite) {
        PickupCargoTest.stop();
        PickupAddressTest.stop();
        stop();
        needsApproval = false;
        if (!overwrite) approvedFields = null;
        active = true;
        index = 0;
        status = "12초 안에 빈 개인택배접수 화면으로 돌아가세요.";
        long startAt = android.os.SystemClock.uptimeMillis() + PickupNodeProbe.WAIT_MS;
        PickupNodeProbe.showCountdown(STEP, "이름·전화번호 테스트 시작", startAt);
        MAIN.postAtTime(STEP, startAt);
    }

    static void stop() {
        MAIN.removeCallbacks(STEP);
        PickupNodeProbe.hideCountdown(STEP);
        if (active) status = "입력 테스트를 중단했습니다. 이미 입력된 값은 화면에서 확인하세요.";
        active = false;
    }

    private static void finish(String message) {
        stop();
        status = message;
    }

    private static void step() {
        PickupNodeProbe.hideCountdown(STEP);
        var service = DeliveryService.current;
        if (!active) return;
        if (service == null || !service.isRunning()) {
            finish("서비스가 연결되어 있지 않거나 꺼져 있습니다.");
            return;
        }
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            finish("스마일 마스터 활성 화면을 찾지 못했습니다.");
            return;
        }
        var acquired = new ArrayList<AccessibilityNodeInfo>();
        try {
            if (!DeliveryService.MALPS.contentEquals(text(root.getPackageName()))) {
                finish("개인택배접수 화면을 벗어나 테스트를 중단했습니다.");
                return;
            }
            Node tree = read(root, acquired, 0);
            var tabs = new ArrayList<Node>();
            collect(tree, "개인택배접수", tabs);
            Node web = tabs.size() == 1 ? enclosingWebView(tabs.get(0)) : null;
            Node[] result = new Node[6];
            if (web == null || !party(web, "보내는 사람", "받는 사람", result, 0)
                    || !party(web, "받는 사람", "보내는 사람", result, 3)) {
                finish("개인택배접수의 두 입력 영역을 확실히 구분할 수 없어 중단했습니다.");
                return;
            }
            if (index == 0) {
                initialFields = new int[result.length];
                boolean hasValues = false;
                for (int i = 0; i < result.length; i++) {
                    initialFields[i] = currentValue(result[i]).hashCode();
                    hasValues |= !currentValue(result[i]).isEmpty();
                }
                if (hasValues && !java.util.Arrays.equals(initialFields, approvedFields)) {
                    approvedFields = initialFields;
                    needsApproval = true;
                    finish("기존 입력이 발견되어 아무 값도 변경하지 않았습니다.");
                    return;
                }
                approvedFields = null;
            }
            if (index > 0 && index <= TEST.length && !matches(result[index - 1], index - 1)) {
                finish(fieldName(index - 1) + " 입력 직후 값 확인에 실패했습니다.");
                return;
            }
            if (index < TEST.length) {
                if (!result[index].info.isVisibleToUser()) {
                    finish(fieldName(index) + " 입력칸이 화면에서 가려져 중단했습니다.");
                    return;
                }
                if (initialFields[index] != currentValue(result[index]).hashCode()) {
                    finish(fieldName(index) + " 값이 테스트 중 바뀌어 중단했습니다.");
                    return;
                }
                Bundle input = new Bundle();
                input.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, TEST[index]);
                if (!result[index].info.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, input)) {
                    finish(fieldName(index) + " 입력 액션이 거부되었습니다.");
                    return;
                }
            } else if (index == TEST.length) {
                Node last = result[TEST.length - 1];
                firstFocus = last.info.isFocused() || last.info.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            } else if (index == TEST.length + 1) {
                firstFocus &= result[TEST.length - 1].info.isFocused();
                secondFocus = result[4].info.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            } else {
                boolean focused = firstFocus && secondFocus && result[4].info.isFocused();
                StringBuilder report = new StringBuilder("가상 데이터 입력 직후 6개 필드 일치\n")
                        .append(focused ? "다른 입력창 포커스 확인\n" : "다른 입력창 포커스 이동 미확인\n");
                for (int i = 0; i < result.length; i++) {
                    report.append(fieldName(i)).append(matches(result[i], i) ? " 유지" : " 변경됨");
                    if (i % 3 != 0 && matches(result[i], i) && !TEST[i].equals(result[i].value())) {
                        report.append(" · 전화번호 표시 형식 변경");
                    }
                    report.append('\n');
                }
                finish(report.toString().trim());
                return;
            }
            index++;
            MAIN.postDelayed(STEP, 400);
        } catch (RuntimeException changed) {
            finish("접수 화면이 바뀌거나 입력 액션이 실패해 중단했습니다.");
        } finally {
            for (var node : acquired) node.recycle();
            root.recycle();
        }
    }

    private static boolean matches(Node node, int field) {
        String value = node.value();
        return TEST[field].equals(field % 3 == 0 ? value : PickupText.normalizedPhone(value));
    }

    private static String currentValue(Node field) {
        return field.info.isShowingHintText() ? "" : field.value();
    }

    private static String fieldName(int field) {
        return (field < 3 ? "보내는 사람 " : "받는 사람 ") + LABELS[field % 3];
    }

    static Node enclosingWebView(Node node) {
        for (Node parent = node.parent; parent != null; parent = parent.parent) {
            if ("android.webkit.WebView".contentEquals(text(parent.info.getClassName()))) return parent;
        }
        return null;
    }

    static boolean party(Node root, String title, String opposite, Node[] result, int offset) {
        var headers = new ArrayList<Node>();
        collect(root, title, headers);
        if (headers.size() != 1) return false;
        for (Node scope = headers.get(0).parent; scope != null; scope = scope.parent) {
            var other = new ArrayList<Node>();
            collect(scope, opposite, other);
            if (!other.isEmpty()) return false;

            boolean all = true;
            for (int i = 0; i < LABELS.length; i++) {
                var labels = new ArrayList<Node>();
                collect(scope, LABELS[i], labels);
                Node field = labels.size() == 1 ? adjacentEditor(labels.get(0)) : null;
                result[offset + i] = field;
                all &= field != null;
            }
            if (all) return true;
        }
        return false;
    }

    private static Node adjacentEditor(Node label) {
        if (label.parent == null) return null;
        List<Node> siblings = label.parent.children;
        int next = siblings.indexOf(label) + 1;
        if (next >= siblings.size()) return null;
        var fields = new ArrayList<Node>();
        collectEditors(siblings.get(next), fields);
        return fields.size() == 1 ? fields.get(0) : null;
    }

    private static void collectEditors(Node node, List<Node> found) {
        if (node.info.isEnabled() && node.info.isEditable()
                && node.info.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) {
            found.add(node);
        }
        for (Node child : node.children) collectEditors(child, found);
    }

    static void collect(Node node, String label, List<Node> found) {
        if (!node.info.isEditable()
                && (label.equals(node.value().replaceFirst("[*★]$", "").trim())
                    || label.equals(text(node.info.getContentDescription())))) found.add(node);
        for (Node child : node.children) collect(child, label, found);
    }

    static Node read(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> acquired, int depth) {
        Node result = new Node(root);
        if (depth > 28 || acquired.size() > 350) throw new IllegalStateException();
        for (int i = 0; i < root.getChildCount(); i++) {
            var child = root.getChild(i);
            if (child == null) continue;
            acquired.add(child);
            String owner = text(child.getPackageName());
            if (!owner.isEmpty() && !DeliveryService.MALPS.equals(owner)) continue;
            Node next = read(child, acquired, depth + 1);
            next.parent = result;
            result.children.add(next);
        }
        return result;
    }

    private static String text(CharSequence text) { return text == null ? "" : text.toString().trim(); }

    static final class Node {
        final AccessibilityNodeInfo info;
        final List<Node> children = new ArrayList<>();
        Node parent;
        Node(AccessibilityNodeInfo info) { this.info = info; }
        String value() { return text(info.getText()); }
    }

    private PickupInputTest() {}
}
