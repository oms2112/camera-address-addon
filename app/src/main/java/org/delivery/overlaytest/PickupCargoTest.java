package org.delivery.overlaytest;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.delivery.overlaytest.PickupInputTest.Node;
import static android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.*;

final class PickupCargoTest {
    static final String SIZE = "5kg 110cm 이하";
    static final String[] SIZES = {SIZE, "15kg 130cm 이하", "25kg 160cm 이하"};
    static final String DEFAULT_AMOUNT = "400000";
    static final String DEFAULT_REQUEST = "배송 전 연락바랍니다.";
    static final String OTHER = "기타";
    static final int REQUEST_MAX_LENGTH = 20;
    static final String[] REQUEST_OPTIONS = {
        "없음", DEFAULT_REQUEST, "집 앞에 놔주세요", "부재시 집 앞에 놔주세요.",
        "경비실에 맡겨주세요.", "부재시 경비실에 맡겨주세요.", "택배함에 놔주세요"
    };
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable RUN = PickupCargoTest::step;
    private enum Stage {
        OPEN, CATEGORY, CATEGORY_CONFIRM, DIRECT, DIRECT_CONFIRM, RETURN, SIZE_OPTION, VERIFY,
        AMOUNT, REQUEST_OPEN, REQUEST_SELECT, REQUEST_CONFIRM, REQUEST_DIRECT, REQUEST_VERIFY, DONE
    }
    private static Stage stage;
    private static long deadline;
    private static long settleUntil;
    private static String item, amount, request, packageSize;
    private static String status = "아직 상품명·규격 테스트를 하지 않았습니다.";

    static String status() { return status; }

    static void freeze() { MAIN.removeCallbacks(RUN); }

    static void wake() {
        if (!PickupFlow.paused() && stage != null && SystemClock.uptimeMillis() >= settleUntil) {
            MAIN.removeCallbacks(RUN);
            settleUntil = SystemClock.uptimeMillis() + 160;
            MAIN.postAtTime(RUN, settleUntil);
        }
    }

    static void continueIntegrated() {
        if (stage == null) return;
        deadline = SystemClock.uptimeMillis() + 12000;
        MAIN.removeCallbacks(RUN);
        MAIN.post(RUN);
    }

    static String requestOption(String input) {
        String key = requestKey(input);
        if (key.equals("배송전연락주세요")) return DEFAULT_REQUEST;
        for (String option : REQUEST_OPTIONS) {
            if (requestKey(option).equals(key)) return option;
        }
        var rules = PickupRuleStore.rules();
        return rules == null ? null : rules.context.requestAliases().get(PickupRules.requestKey(input));
    }

    private static String requestKey(String value) {
        return PickupAddress.compact(value).replaceFirst("[.!]$", "");
    }

    static void start(String name, String value, String deliveryRequest) {
        start(name, value, deliveryRequest, SIZE);
    }

    static void start(String name, String value, String deliveryRequest, String size) {
        stop();
        PickupInputDiagnostic.stop();
        PickupAddressTest.stop();
        item = name;
        amount = value;
        request = deliveryRequest;
        packageSize = size;
        stage = Stage.OPEN;
        status = "스마일 마스터 화물정보 화면에서 대기 중입니다.";
        if (PickupFlow.cargoPhase()) {
            continueIntegrated();
            return;
        }
        long start = SystemClock.uptimeMillis() + PickupNodeProbe.WAIT_MS;
        deadline = start + 12_000;
        PickupNodeProbe.showCountdown(RUN, "화물 테스트 시작", start);
        MAIN.postAtTime(RUN, start);
    }

    static void stop() {
        if (stage != null) finish("화물 테스트를 중단했습니다.");
    }

    private static void finish(String message) {
        if (PickupFlow.cargoPhase()) {
            PickupFlow.pause(message);
            return;
        }
        MAIN.removeCallbacks(RUN);
        PickupNodeProbe.hideCountdown(RUN);
        stage = null;
        item = amount = request = null;
        status = message;
    }

    private static void next(Stage value, String message) {
        stage = value;
        settleUntil = SystemClock.uptimeMillis() + 180;
        status = message;
        if (PickupFlow.cargoPhase()) PickupFlow.progress(4, message);
        deadline = SystemClock.uptimeMillis() + 12_000;
        MAIN.postDelayed(RUN, 550);
    }

    private static void retry(String message) {
        if (SystemClock.uptimeMillis() >= deadline) finish(message);
        else MAIN.postDelayed(RUN, 450);
    }

    private static void step() {
        PickupNodeProbe.hideCountdown(RUN);
        if (stage == null) return;
        var service = DeliveryService.current;
        if (service == null || !service.isRunning() || (PickupFlow.cargoPhase() && !Activation.active(service))) {
            finish("접근성 서비스 연결 상태를 확인하세요.");
            return;
        }
        var root = service.getRootInActiveWindow();
        if (root == null) {
            retry("스마일 마스터 화면을 읽을 수 없습니다.");
            return;
        }
        var acquired = new ArrayList<AccessibilityNodeInfo>();
        try {
            if (root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                finish("스마일 마스터를 벗어나 테스트를 중단했습니다.");
                return;
            }
            run(PickupInputTest.read(root, acquired, 0));
        } catch (RuntimeException failure) {
            finish("화물정보 화면이 바뀌었거나 입력 액션이 실패했습니다.");
        } finally {
            for (var node : acquired) node.recycle();
            root.recycle();
        }
    }

    private static void run(Node tree) {
        Node form = web(tree, "화물정보 입력");
        Node category = web(tree, "상품분류");
        Node direct = web(tree, "직접입력");
        switch (stage) {
            case OPEN: {
                Node row = row(form, "상품명");
                Node open = unique(row, n -> type(n, "Button") && clickReady(n));
                if (open == null) {
                    Node pickup = web(tree, "개인택배접수");
                    if (SystemClock.uptimeMillis() < deadline && (pickup != null || form != null)) {
                        Node hiddenButton = unique(row, n -> type(n, "Button")
                                && n.info.getActionList().contains(ACTION_CLICK));
                        if (hiddenButton == null || !perform(hiddenButton, ACTION_SHOW_ON_SCREEN)) {
                            Node scroll = pickup != null ? pickup : form;
                            if (scroll != null) PickupScroll.forward(scroll);
                        }
                    }
                    retry("화물정보까지 자동으로 이동하지 못했습니다. 상품명 항목을 화면에 띄운 뒤 다시 시작하세요.");
                } else if (click(open)) next(Stage.CATEGORY, "상품분류에서 기타를 찾는 중입니다.");
                else finish("상품분류를 열지 못했습니다.");
                break;
            }
            case CATEGORY: {
                Node radio = otherRadio(category);
                if (radio == null) retry("상품분류에서 기타 항목을 확인할 수 없습니다.");
                else if (radio.info.isChecked() || click(radio)) next(Stage.CATEGORY_CONFIRM, "기타 선택을 확인하는 중입니다.");
                else finish("기타를 선택하지 못했습니다.");
                break;
            }
            case CATEGORY_CONFIRM: {
                if (direct != null) {
                    next(Stage.DIRECT, "직접입력 창을 확인했습니다.");
                    break;
                }
                Node radio = otherRadio(category);
                if (radio == null || !radio.info.isChecked()) retry("기타가 선택됐는지 확인할 수 없습니다.");
                else if (click(confirm(category))) next(Stage.DIRECT, "직접입력 창을 기다리는 중입니다.");
                else finish("상품분류 확인 버튼을 누르지 못했습니다.");
                break;
            }
            case DIRECT: {
                Node edit = unique(direct, n -> n.info.isEditable() && n.info.isVisibleToUser()
                        && n.info.isEnabled() && n.info.getActionList().contains(ACTION_SET_TEXT));
                if (edit == null) {
                    retry("직접입력 상품명 칸을 확인할 수 없습니다.");
                    break;
                }
                if (!edit.value().isEmpty() && !edit.info.isShowingHintText() && !item.equals(edit.value())) {
                    finish("기존 상품명이 있어 입력을 중단했습니다. 빈 상품명 칸에서 다시 테스트하세요.");
                    break;
                }
                if (item.equals(edit.value()) || performText(edit, item)) {
                    next(Stage.DIRECT_CONFIRM, "입력된 상품명을 다시 읽는 중입니다.");
                } else finish("상품명을 입력하지 못했습니다.");
                break;
            }
            case DIRECT_CONFIRM: {
                Node edit = unique(direct, n -> n.info.isEditable() && n.info.isVisibleToUser());
                if (edit == null || !item.equals(edit.value())) retry("입력된 상품명이 예상값과 일치하지 않습니다.");
                else if (click(confirm(direct))) next(Stage.RETURN, "접수 화면에 상품명이 반영되었는지 확인합니다.");
                else finish("직접입력 확인 버튼을 누르지 못했습니다.");
                break;
            }
            case RETURN: {
                if (category != null) {
                    Node radio = otherRadio(category);
                    if (radio != null && radio.info.isChecked() && click(confirm(category))) {
                        next(Stage.RETURN, "상품분류 확정 후 접수 화면을 확인합니다.");
                    } else retry("기타 분류가 확정됐는지 확인할 수 없습니다.");
                    break;
                }
                Node box = row(form, "박스및규격");
                if (!contains(row(form, "상품명"), item) || box == null) {
                    retry("접수 화면에서 상품명과 박스 규격을 확인할 수 없습니다.");
                    break;
                }
                if (contains(box, packageSize)) {
                    next(Stage.AMOUNT, "상품명과 규격을 확인했습니다. 화물가액을 입력합니다.");
                    break;
                }
                Node picker = unique(box, n -> clickReady(n)
                        && n.value().replaceAll("\\s", "").matches("(?:5kg110cm|15kg130cm|25kg160cm)이하"));
                if (click(picker)) next(Stage.SIZE_OPTION, "박스 규격 목록을 확인하는 중입니다.");
                else retry("박스 규격 선택기를 확인할 수 없습니다.");
                break;
            }
            case SIZE_OPTION: {
                Node size = unique(tree, n -> type(n, "CheckedTextView") && clickReady(n) && same(n.value(), packageSize));
                if (click(size)) next(Stage.VERIFY, "박스 규격이 반영되었는지 확인합니다.");
                else retry("목록에서 5kg 110cm 이하 항목을 찾지 못했습니다.");
                break;
            }
            case VERIFY:
                if (contains(row(form, "상품명"), item) && contains(row(form, "박스및규격"), packageSize)) {
                    next(Stage.AMOUNT, "상품명과 규격을 확인했습니다. 화물가액을 입력합니다.");
                } else retry("화물정보에 최종 입력값이 반영됐는지 확인할 수 없습니다.");
                break;
            case AMOUNT: {
                Node field = amountField(form);
                if (field == null || !field.info.isVisibleToUser() || !field.info.isEnabled()) {
                    retry("화물가액 입력칸을 확인하지 못했습니다.");
                    break;
                }
                String current = amountValue(field);
                if (amount.equals(current)) {
                    next(Stage.REQUEST_OPEN, "화물가액을 확인했습니다. 배송요청사항으로 이동합니다.");
                } else if (!current.isEmpty()) {
                    finish("스마일 마스터의 기존 화물가액이 달라 중단했습니다. 값을 확인한 뒤 빈 칸에서 다시 테스트하세요.");
                } else if (performText(field, amount)) {
                    next(Stage.REQUEST_OPEN, "입력한 화물가액을 확인하는 중입니다.");
                } else finish("화물가액을 입력하지 못했습니다.");
                break;
            }
            case REQUEST_OPEN: {
                Node field = amountField(form);
                if (field == null || !amount.equals(amountValue(field))) {
                    retry("입력한 화물가액이 반영되었는지 확인할 수 없습니다.");
                    break;
                }
                Node requestRow = row(form, "배송요청사항");
                if (requestMatches(form, request)) {
                    next(Stage.DONE, "배송요청사항과 화물정보를 다시 확인합니다.");
                    break;
                }
                Node open = unique(requestRow, n -> type(n, "Button") && clickReady(n));
                if (click(open)) {
                    next(Stage.REQUEST_SELECT, "배송요청사항 목록을 확인합니다.");
                } else {
                    if (SystemClock.uptimeMillis() < deadline) {
                        Node hiddenButton = unique(requestRow, n -> type(n, "Button")
                                && n.info.getActionList().contains(ACTION_CLICK));
                        if (!perform(hiddenButton, ACTION_SHOW_ON_SCREEN)) perform(form, ACTION_SCROLL_FORWARD);
                    }
                    retry("배송요청사항 선택 버튼이 화면에 보이도록 내려주세요.");
                }
                break;
            }
            case REQUEST_SELECT: {
                Node radio = labeledRadio(web(tree, "배송요청사항"), requestChoice());
                if (radio == null) retry("배송요청사항에서 일치하는 항목을 찾지 못했습니다.");
                else if (radio.info.isChecked() || click(radio)) next(Stage.REQUEST_CONFIRM, "요청사항 선택을 확인합니다.");
                else finish("배송요청사항을 선택할 수 없습니다.");
                break;
            }
            case REQUEST_CONFIRM: {
                Node dialog = web(tree, "배송요청사항");
                boolean custom = OTHER.equals(requestChoice());
                if (custom && form == null && direct != null) {
                    next(Stage.REQUEST_DIRECT, "요청사항 직접입력 창을 확인했습니다.");
                    break;
                }
                Node radio = labeledRadio(dialog, requestChoice());
                if (radio == null || !radio.info.isChecked()) retry("배송요청사항 선택 상태를 확인할 수 없습니다.");
                else if (click(confirm(dialog))) next(custom ? Stage.REQUEST_DIRECT : Stage.DONE, "요청사항 반영을 확인합니다.");
                else finish("배송요청사항 확인 버튼을 누르지 못했습니다.");
                break;
            }
            case REQUEST_DIRECT:
            case REQUEST_VERIFY: {
                Node edit = form == null ? unique(direct, n -> n.info.isEditable() && n.info.isVisibleToUser()
                        && n.info.isEnabled() && n.info.getActionList().contains(ACTION_SET_TEXT)) : null;
                if (edit == null) {
                    retry("배송요청사항 직접입력 칸을 찾지 못했습니다. 스마일 마스터에서 직접 확인해 주세요.");
                } else if (stage == Stage.REQUEST_DIRECT) {
                    int limit = edit.info.getMaxTextLength();
                    if (limit <= 0) limit = REQUEST_MAX_LENGTH;
                    if (request.length() > limit) finish("배송요청사항 입력 한도는 " + limit + "자입니다. 원문을 확인하고 직접 수정해 주세요.");
                    else if (request.equals(edit.value()) || performText(edit, request))
                        next(Stage.REQUEST_VERIFY, "입력한 배송요청사항을 원문과 비교합니다.");
                    else finish("배송요청사항을 입력하지 못했습니다.");
                } else if (!request.equals(edit.value())) {
                    retry("배송요청사항 입력값이 원문과 다릅니다. 글자 수 제한을 확인해 주세요.");
                } else if (click(confirm(direct))) {
                    next(Stage.DONE, "접수 화면에서 배송요청사항 반영을 확인합니다.");
                } else finish("배송요청사항 직접입력 확인 버튼을 누르지 못했습니다.");
                break;
            }
            case DONE: {
                Node dialog = form == null && OTHER.equals(requestChoice()) ? web(tree, "배송요청사항") : null;
                if (dialog != null) {
                    Node radio = labeledRadio(dialog, OTHER);
                    if (radio != null && radio.info.isChecked() && click(confirm(dialog))) {
                        next(Stage.DONE, "기타 요청사항 확정 후 접수 화면을 확인합니다.");
                    } else retry("기타 요청사항이 확정됐는지 확인할 수 없습니다.");
                    break;
                }
                Node field = amountField(form);
                if (field != null && amount.equals(amountValue(field)) && contains(row(form, "상품명"), item)
                        && contains(row(form, "박스및규격"), packageSize) && requestMatches(form, request)) {
                    if (PickupFlow.cargoPhase()) PickupFlow.cargoDone();
                    else finish("상품명, " + packageSize + " 규격, 화물가액, 배송요청사항 반영을 확인했습니다.");
                } else retry("접수 화면에서 상품명·규격·화물가액·배송요청사항을 모두 확인하지 못했습니다.");
                break;
            }
        }
    }

    private static Node otherRadio(Node category) {
        return labeledRadio(category, "기타");
    }

    private static Node labeledRadio(Node popup, String title) {
        Node label = unique(popup, node -> node.info.isVisibleToUser() && same(node.value(), title));
        return label == null ? null : unique(label.parent, n -> type(n, "RadioButton") && clickReady(n));
    }

    private static Node amountField(Node form) {
        return unique(row(form, "화물가액"), n -> n.info.isEditable());
    }

    private static String amountValue(Node field) {
        return field.info.isShowingHintText() || field.value().equals("원 단위로 입력해주세요.")
                ? "" : field.value().replace(",", "").replaceFirst("원$", "").trim();
    }

    private static boolean performText(Node node, String value) {
        if (!node.info.getActionList().contains(ACTION_SET_TEXT)) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        return node.info.performAction(ACTION_SET_TEXT.getId(), args);
    }

    private static Node confirm(Node popup) {
        return unique(popup, n -> type(n, "Button") && same(n.value(), "확인") && clickReady(n));
    }

    private static Node web(Node tree, String title) {
        Node header = unique(tree, n -> !n.info.isEditable() && same(n.value(), title));
        return header == null ? null : PickupInputTest.enclosingWebView(header);
    }

    private static String requestChoice() {
        String option = requestOption(request);
        return option == null ? OTHER : option;
    }

    private static boolean requestMatches(Node form, String value) {
        Node row = row(form, "배송요청사항");
        String option = requestOption(value);
        return option == null ? unique(row, n -> value.equals(n.value())) != null : contains(row, option);
    }

    static boolean verifies(Node form, String name, String value, String deliveryRequest, String size) {
        Node field = amountField(form);
        return field != null && value.equals(amountValue(field)) && contains(row(form, "상품명"), name)
                && contains(row(form, "박스및규격"), size) && requestMatches(form, deliveryRequest);
    }

    static Node row(Node form, String title) {
        Node label = unique(form, n -> !n.info.isEditable() && same(n.value().replaceFirst("[*★]$", ""), title));
        if (label == null || label.parent == null) return null;
        List<Node> siblings = label.parent.children;
        int position = siblings.indexOf(label) + 1;
        return position < siblings.size() ? siblings.get(position) : null;
    }

    private static boolean contains(Node root, String text) {
        if (root == null) return false;
        if (same(root.value(), text)) return true;
        for (Node child : root.children) if (contains(child, text)) return true;
        return false;
    }

    private static boolean same(String a, String b) {
        return PickupAddress.compact(a).equals(PickupAddress.compact(b));
    }

    private static boolean clickReady(Node node) {
        return node.info.isVisibleToUser() && node.info.isEnabled() && node.info.getActionList().contains(ACTION_CLICK);
    }

    private static boolean click(Node node) {
        return node != null && clickReady(node) && node.info.performAction(ACTION_CLICK.getId());
    }

    private static boolean perform(Node node, AccessibilityNodeInfo.AccessibilityAction action) {
        return node != null && node.info.isEnabled() && node.info.getActionList().contains(action)
                && node.info.performAction(action.getId());
    }

    private static boolean type(Node node, String name) {
        return ("android.widget." + name).equals(String.valueOf(node.info.getClassName()));
    }

    private static Node unique(Node root, Predicate<Node> predicate) {
        var result = new ArrayList<Node>();
        collect(root, predicate, result);
        return result.size() == 1 ? result.get(0) : null;
    }

    private static void collect(Node root, Predicate<Node> predicate, List<Node> result) {
        if (root == null) return;
        if (predicate.test(root)) result.add(root);
        for (Node child : root.children) collect(child, predicate, result);
    }

    private PickupCargoTest() {}
}
