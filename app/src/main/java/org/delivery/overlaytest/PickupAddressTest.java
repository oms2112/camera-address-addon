package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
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

final class PickupAddressTest {
    private enum Stage {
        OPEN, PROVINCE, PROVINCE_OPTION, DISTRICT, DISTRICT_OPTION,
        QUERY, SEARCH, RESULTS, CONFIRM, MERGE, VERIFY, BLUR, FINAL
    }
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable RUN = PickupAddressTest::step;
    private static long settleUntil;
    private static Stage stage;
    private static PickupAddress.Key expected;
    private static PickupAddress.Key selectedParcel;
    private static boolean roadTabTried;
    private static PickupAddress.Key recipient;
    private static String recipientDetail, senderBase, senderDetail;
    private static boolean receiving;
    private static String query, detail, written;
    private static long deadline;
    private static boolean running;
    private static int stableCount;
    private static int stableSignature;
    private static int previousResults;
    private static boolean retryResultSearch;
    private static final int MAX_REGION_SWIPES = 16;
    private static int regionSwipes;
    private static String previousRegionViewport;
    private static boolean lastRegionScrollWasGesture;
    private static long regionGestureReadyAt;
    private static String status = "아직 송하인 주소 테스트를 하지 않았습니다.";

    static String status() { return status; }
    static boolean resumable() { return stage != null && !running; }

    static void freeze() {
        MAIN.removeCallbacks(RUN);
        running = false;
    }

    static void wake() {
        if (running && stage != null && SystemClock.uptimeMillis() >= settleUntil
                && stage != Stage.RESULTS && stage != Stage.DISTRICT_OPTION && stage != Stage.PROVINCE_OPTION) {
            MAIN.removeCallbacks(RUN);
            settleUntil = SystemClock.uptimeMillis() + 160;
            MAIN.postAtTime(RUN, settleUntil);
        }
    }

    static void continueIntegrated() {
        if (stage == null) return;
        running = true;
        retryResultSearch = stage == Stage.RESULTS;
        resetRegionScan();
        deadline = SystemClock.uptimeMillis() + 12000;
        MAIN.removeCallbacks(RUN);
        MAIN.post(RUN);
    }

    static boolean start(String base, String suffix, String receivingBase, String receivingDetail, boolean both) {
        return start(base, suffix, receivingBase, receivingDetail, both, null);
    }

    static boolean start(String base, String suffix, String receivingBase, String receivingDetail,
                         boolean both, String[] retained) {
        PickupAddress.Key key = PickupAddress.parse(base);
        if (key == null || key.province().isEmpty()) return false;
        PickupAddress.Key next = both ? PickupAddress.parse(receivingBase) : null;
        if (both && (next == null || next.province().isEmpty())) return false;
        PickupCargoTest.stop();
        stop();
        PickupInputDiagnostic.stop();
        recipient = next;
        recipientDetail = receivingDetail;
        if (retained == null) prepareAddress(key, suffix);
        else {
            senderBase = retained[0];
            senderDetail = retained[1];
            receiving = true;
            prepareAddress(recipient, recipientDetail);
        }
        stage = Stage.OPEN;
        resume();
        return true;
    }

    private static void prepareAddress(PickupAddress.Key key, String suffix) {
        expected = key;
        selectedParcel = null;
        roadTabTried = false;
        query = key.street() + " " + key.number();
        detail = suffix;
        written = null;
    }

    private static String partyName() { return receiving ? "수하인" : "송하인"; }

    static void resume() {
        if (stage == null || running) return;
        PickupCargoTest.stop();
        PickupInputDiagnostic.stop();
        if (PickupFlow.addressPhase()) {
            continueIntegrated();
            return;
        }
        running = true;
        stableCount = 0;
        retryResultSearch = stage == Stage.RESULTS;
        resetRegionScan();
        status = partyName() + " 주소 테스트 대기 · 12초 안에 스마일 마스터로 돌아가세요.";
        long startAt = SystemClock.uptimeMillis() + PickupNodeProbe.WAIT_MS;
        deadline = startAt + 12_000;
        PickupNodeProbe.showCountdown(RUN, partyName() + " 주소 테스트 시작", startAt);
        MAIN.postAtTime(RUN, startAt);
    }

    static void stop() {
        if (stage != null) status = "송하인 주소 테스트를 중단했습니다.";
        clear();
    }

    private static void clear() {
        MAIN.removeCallbacks(RUN);
        PickupNodeProbe.hideCountdown(RUN);
        stage = null;
        expected = null;
        selectedParcel = null;
        recipient = null;
        recipientDetail = senderBase = senderDetail = null;
        receiving = false;
        query = detail = written = null;
        running = false;
    }

    private static void pause(String reason) { pause(reason, true); }

    private static void pause(String reason, boolean error) {
        MAIN.removeCallbacks(RUN);
        running = false;
        status = reason;
        if (PickupFlow.addressPhase()) PickupFlow.pause(reason, error);
    }

    private static void next(Stage next, String progress) {
        stage = next;
        if (next == Stage.PROVINCE_OPTION || next == Stage.DISTRICT_OPTION) resetRegionScan();
        stableCount = 0;
        deadline = SystemClock.uptimeMillis() + 12_000;
        status = progress;
        settleUntil = SystemClock.uptimeMillis() + 180;
        if (PickupFlow.addressPhase()) PickupFlow.progress(receiving ? 3 : 2, progress);
        MAIN.postDelayed(RUN, 500);
    }

    private static void waitFor(String message) {
        if (SystemClock.uptimeMillis() >= deadline) pause(message);
        else MAIN.postDelayed(RUN, 450);
    }

    private static void step() {
        PickupNodeProbe.hideCountdown(RUN);
        if (!running || stage == null) return;
        if ((stage == Stage.PROVINCE_OPTION || stage == Stage.DISTRICT_OPTION)
                && SystemClock.uptimeMillis() < regionGestureReadyAt) {
            MAIN.postAtTime(RUN, regionGestureReadyAt);
            return;
        }
        var service = DeliveryService.current;
        if (service == null || !service.isRunning() || (PickupFlow.addressPhase() && !Activation.active(service))) {
            pause("접근성 서비스가 연결되어 있지 않습니다.");
            return;
        }
        var root = service.getRootInActiveWindow();
        if (root == null) {
            waitFor("활성 창을 읽을 수 없습니다. 스마일 마스터에서 재시도하세요.");
            return;
        }
        var acquired = new ArrayList<AccessibilityNodeInfo>();
        try {
            if (root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                pause("스마일 마스터 화면을 벗어났습니다. 해당 화면에서 이어서 시도하세요.");
                return;
            }
            Node tree = PickupInputTest.read(root, acquired, 0);
            runStage(tree);
        } catch (RuntimeException changed) {
            pause("화면 확인 또는 접근성 동작에 실패했습니다. 현재 단계에서 다시 시도하세요.");
        } finally {
            for (var node : acquired) node.recycle();
            root.recycle();
        }
    }

    private static void runStage(Node tree) {
        Node search = webFor(tree, "주소검색");
        Node form = webFor(tree, "개인택배접수");
        Node popup = search == null ? null : confirmation(search);

        switch (stage) {
            case OPEN: {
                Node group = party(form, receiving);
                if (PickupFlow.addressPhase() && form != null) {
                    int contact = PickupFlow.enterParty(form, receiving);
                    if (contact < 0) {
                        pause("이름·전화번호가 가려졌거나 기존 값이 다릅니다. 입력칸을 확인한 뒤 재개하세요.");
                        return;
                    }
                    if (contact == 0) {
                        waitFor("이름·전화번호 입력값을 확인하지 못했습니다.");
                        return;
                    }
                }
                Node addressRow = row(group, "주소");
                Node button = unique(addressRow, node -> classIs(node, "android.widget.Button")
                        && "검색".equals(node.value()));
                Node base = unique(addressRow, PickupAddressTest::addressField);
                Node detailInput = detailField(group);
                if (button == null || base == null || detailInput == null) {
                    pause(partyName() + " 주소 영역을 구분할 수 없습니다. 개인택배접수 상단을 열어주세요.");
                } else if (!value(base).isEmpty() || !value(detailInput).isEmpty()) {
                    pause(partyName() + " 주소가 이미 입력되어 있습니다. 빈 주소 칸에서 다시 시도하세요.");
                } else if (receiving && !button.info.isVisibleToUser()) {
                    perform(form, ACTION_SCROLL_FORWARD);
                    waitFor("수하인 주소 검색 버튼이 보이도록 화면을 내려주세요.");
                } else if (click(button)) next(Stage.PROVINCE, "주소 검색창과 시·도 선택 메뉴를 확인하는 중입니다.");
                else pause(partyName() + " 주소 검색 버튼을 열 수 없습니다.");
                break;
            }
            case PROVINCE: {
                RegionControls controls = regionControls(search);
                if (controls == null) {
                    waitFor("시·도 선택 메뉴를 확인하지 못했습니다. 지역을 직접 선택한 뒤 재개하세요.");
                } else if (PickupAddress.provinceLabel(expected, controls.province().value())) {
                    next(Stage.DISTRICT, "시·도 선택을 확인했습니다.");
                } else if (click(controls.province())) {
                    next(Stage.PROVINCE_OPTION, "주소와 일치하는 시·도를 찾는 중입니다.");
                } else pause("시·도 선택 메뉴를 열 수 없습니다.");
                break;
            }
            case PROVINCE_OPTION: {
                RegionControls controls = regionControls(search);
                if (controls != null && PickupAddress.provinceLabel(expected, controls.province().value())) {
                    next(Stage.DISTRICT, "시·도 선택을 확인했습니다.");
                } else {
                    Node option = regionOption(tree, controls, label -> PickupAddress.provinceLabel(expected, label));
                    if (option != null && click(option)) next(Stage.DISTRICT, "선택한 시·도를 다시 확인하는 중입니다.");
                    else findMoreRegions(tree, true, option == null);
                }
                break;
            }
            case DISTRICT: {
                RegionControls controls = regionControls(search);
                if (controls == null || !PickupAddress.provinceLabel(expected, controls.province().value())) {
                    waitFor("선택한 시·도가 주소와 일치하는지 확인할 수 없습니다.");
                } else if (districtMatches(controls.district().value())) {
                    next(Stage.QUERY, "시·군·구를 확인했습니다. 검색어를 입력합니다.");
                } else if (click(controls.district())) {
                    next(Stage.DISTRICT_OPTION, "주소와 일치하는 시·군·구를 찾는 중입니다.");
                } else pause("시·군·구 선택 메뉴를 열 수 없습니다.");
                break;
            }
            case DISTRICT_OPTION: {
                RegionControls controls = regionControls(search);
                if (controls != null && regionSelected(search)) {
                    next(Stage.QUERY, "시·군·구를 확인했습니다. 검색어를 입력합니다.");
                } else {
                    Node option = regionOption(tree, controls, PickupAddressTest::districtMatches);
                    if (option != null && click(option)) next(Stage.DISTRICT, "선택한 시·군·구를 다시 확인하는 중입니다.");
                    else findMoreRegions(tree, false, option == null);
                }
                break;
            }
            case QUERY: {
                Node input = unique(search, PickupAddressTest::editor);
                if (input == null || popup != null) waitFor("주소 검색창을 열거나 다시 검색을 시도하세요.");
                else if (set(input, query)) next(Stage.SEARCH, "검색어 입력을 확인하는 중입니다.");
                else pause("주소 검색어 입력에 실패했습니다.");
                break;
            }
            case SEARCH: {
                if (popup != null) {
                    next(Stage.CONFIRM, "직접 고른 주소를 확인하는 중입니다.");
                    return;
                }
                if (form != null && search == null) {
                    next(Stage.MERGE, "접수 화면에 반영된 주소를 검증하는 중입니다.");
                    return;
                }
                Node input = unique(search, PickupAddressTest::editor);
                Node button = unique(search, node -> button(node, "검색"));
                if (input == null || button == null) {
                    waitFor("주소 검색창 또는 검색 버튼을 확인할 수 없습니다.");
                } else if (!regionSelected(search)) {
                    pause("선택된 지역을 다시 확인할 수 없어 검색을 멈췄습니다. 지역을 확인한 뒤 재개하세요.");
                } else if (!PickupAddress.compact(value(input)).equals(PickupAddress.compact(query))) {
                    next(Stage.QUERY, "지역 선택 후 검색어를 다시 입력하는 중입니다.");
                } else {
                    previousResults = resultSignature(search);
                    if (click(button)) next(Stage.RESULTS, "주소 검색 결과를 기다리는 중입니다.");
                    else pause("검색 버튼을 누를 수 없습니다.");
                }
                break;
            }
            case RESULTS: {
                if (popup != null) {
                    next(Stage.CONFIRM, "주소 확인 팝업을 검증하는 중입니다.");
                    return;
                }
                if (form != null && search == null) {
                    next(Stage.MERGE, "접수 화면에 반영된 주소를 검증하는 중입니다.");
                    return;
                }
                var results = find(search, node -> classIs(node, "android.widget.RadioButton") && node.info.isCheckable());
                var matches = new ArrayList<Node>();
                for (var radio : results) {
                    if (!actionable(radio, ACTION_CLICK)) continue;
                    if (candidateMatches(radio, search)) matches.add(radio);
                }
                PickupAddress.Key parcel = null;
                if (matches.isEmpty() && expected.road() && results.size() == 1
                        && actionable(results.get(0), ACTION_CLICK)) {
                    parcel = singleParcelResult(results.get(0), search);
                    if (parcel != null) matches.add(results.get(0));
                }
                if (matches.isEmpty() && retryResultSearch && search != null && results.isEmpty()) {
                    retryResultSearch = false;
                    Node input = unique(search, PickupAddressTest::editor);
                    Node button = unique(search, node -> button(node, "검색"));
                    if (input != null && button != null && regionSelected(search)
                            && PickupAddress.compact(value(input)).equals(PickupAddress.compact(query))) {
                        previousResults = resultSignature(search);
                        if (click(button)) {
                            next(Stage.RESULTS, "주소 검색을 다시 요청했습니다.");
                            return;
                        }
                    }
                }
                if (matches.isEmpty() && expected.road() && !roadTabTried && search != null
                        && resultSignature(search) != previousResults) {
                    roadTabTried = true;
                    Node roadTab = unique(search, node -> button(node, "도로명주소"));
                    if (click(roadTab)) {
                        next(Stage.RESULTS, "도로명주소 탭의 결과를 확인하는 중입니다.");
                        return;
                    }
                }
                int signature = resultSignature(search);
                if (signature != stableSignature) {
                    stableSignature = signature;
                    stableCount = 0;
                }
                if (matches.size() > 1) {
                    pause("일치하는 주소가 여러 건입니다. 스마일 마스터에서 직접 선택 후 재개하세요.");
                } else if (matches.size() == 1 && previousResults != signature && ++stableCount >= 3) {
                    String confirmedDetail = pairedRoadDetail(matches.get(0), search);
                    if (click(matches.get(0))) {
                        detail = confirmedDetail;
                        selectedParcel = parcel;
                        next(Stage.CONFIRM, "주소 확인 팝업을 기다리는 중입니다.");
                    } else pause("주소 결과 선택에 실패했습니다. 직접 선택 후 재개할 수 있습니다.");
                } else {
                    if (matches.isEmpty()) stableCount = 0;
                    waitFor("자동 선택할 주소가 없거나 검색 응답이 없습니다. 스마일 마스터의 검색 결과를 확인하세요.");
                }
                break;
            }
            case CONFIRM:
                if (form != null && search == null) {
                    next(Stage.MERGE, "접수 화면에 반영된 주소를 검증하는 중입니다.");
                } else if (popup == null) {
                    waitFor("주소 확인 팝업이 보이지 않습니다. 해당 결과를 다시 선택한 뒤 재개하세요.");
                } else if (!containsConfirmAddress(popup)) {
                    pause("팝업 주소가 예상 주소와 일치하지 않습니다. 직접 확인 후 재개하세요.");
                } else if (click(unique(popup, node -> button(node, "예")))) {
                    next(Stage.MERGE, "접수 화면으로 돌아오기를 기다리는 중입니다.");
                } else pause("주소 확인 버튼을 누를 수 없습니다. 직접 확인 후 재개할 수 있습니다.");
                break;
            case MERGE: {
                Node group = party(form, receiving);
                Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
                Node input = detailField(group);
                if (search != null || base == null || input == null || value(base).isEmpty()) {
                    waitFor(partyName() + " 주소 반영을 확인하지 못했습니다. 확인 팝업과 접수 화면을 확인하세요.");
                    return;
                }
                if (PickupAddress.hasAlternateRoad(expected, detail)) {
                    pause("지번과 함께 적힌 도로명주소가 같은 곳인지 확인할 수 없습니다. 원문을 확인하고 접수 정보에서 주소를 정리해 주세요.", false);
                    return;
                }
                written = mergeAddress(value(base), value(input), detail);
                if (written == null) {
                    pause("입력된 주소가 다르거나 상세주소 병합이 불명확합니다. 해당 주소를 직접 확인하세요.");
                } else if (written.equals(value(input)) || set(input, written)) {
                    next(Stage.VERIFY, "상세주소 입력값을 다시 읽는 중입니다.");
                } else pause("상세주소 쓰기에 실패했습니다.");
                break;
            }
            case VERIFY: {
                Node group = party(form, receiving);
                Node input = detailField(group);
                if (!addressStillMatches(group, input)) {
                    waitFor("입력 직후 상세주소가 일치하지 않습니다. 해당 주소를 확인하세요.");
                } else if (input.info.isFocused() || perform(input, ACTION_FOCUS)) {
                    next(Stage.BLUR, "상세주소 포커스와 저장값을 확인 중입니다.");
                } else pause("상세주소 포커스를 확인할 수 없습니다.");
                break;
            }
            case BLUR: {
                Node group = party(form, receiving);
                Node input = detailField(group);
                Node other = unique(row(group, "전화번호1"), PickupAddressTest::editor);
                if (!addressStillMatches(group, input) || !input.info.isFocused() || other == null) {
                    waitFor("상세주소의 포커스 또는 표시값을 확인하지 못했습니다.");
                } else if (perform(other, ACTION_FOCUS)) {
                    next(Stage.FINAL, "포커스 이동 후 송하인 주소를 확인 중입니다.");
                } else pause("다른 입력칸으로 포커스를 옮길 수 없습니다.");
                break;
            }
            case FINAL: {
                Node group = party(form, receiving);
                Node input = detailField(group);
                Node other = unique(row(group, "전화번호1"), PickupAddressTest::editor);
                if (addressStillMatches(group, input) && other != null && other.info.isFocused()) {
                    if (!receiving && recipient != null) {
                        senderBase = value(unique(row(group, "주소"), PickupAddressTest::addressField));
                        senderDetail = value(input);
                        receiving = true;
                        prepareAddress(recipient, recipientDetail);
                        next(Stage.OPEN, "송하인 검증 완료 · 수하인 주소 입력을 시작합니다.");
                    } else if (receiving && !senderUnchanged(form)) {
                        waitFor("수하인 주소를 확인했지만 송하인 주소가 그대로인지 확인하지 못했습니다.");
                    } else {
                        if (receiving && PickupFlow.addressPhase()) {
                            Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
                            PickupFlow.addressesDone(senderBase, senderDetail, value(base), value(input));
                        }
                        status = receiving ? "두 주소 입력 성공 · 수하인 입력 후에도 송하인 주소가 그대로 유지됐습니다."
                                : "송하인 주소 테스트 성공 · 상세주소가 포커스 이동 후에도 유지됐습니다.";
                        clear();
                    }
                } else waitFor("포커스 이동 후 " + partyName() + " 주소가 유지됐는지 확인하지 못했습니다.");
                break;
            }
        }
    }

    private static boolean addressStillMatches(Node group, Node input) {
        Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
        return base != null && input != null && written != null && written.equals(value(input))
                && mergeAddress(value(base), value(input), "") != null;
    }

    private static boolean matchesAddress(String address) {
        return PickupAddress.matches(expected, address)
                || (selectedParcel != null && PickupAddress.matches(selectedParcel, address));
    }

    private static String mergeAddress(String base, String existing, String suffix) {
        String result = PickupAddress.merge(expected, base, existing, suffix);
        return result != null || selectedParcel == null ? result
                : PickupAddress.merge(selectedParcel, base, existing, suffix);
    }

    private static Node webFor(Node tree, String title) {
        var labels = new ArrayList<Node>();
        PickupInputTest.collect(tree, title, labels);
        return labels.size() == 1 ? PickupInputTest.enclosingWebView(labels.get(0)) : null;
    }

    static boolean addressesMatch(Node form, String[] values) {
        for (int i = 0; i < 2; i++) {
            Node group = party(form, i == 1);
            Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
            Node detail = detailField(group);
            if (base == null || detail == null || value(base).isEmpty()
                    || (values != null && (!value(base).equals(values[i * 2])
                    || !value(detail).equals(values[i * 2 + 1])))) return false;
        }
        return true;
    }

    static String[] readPartyFields(Node form, boolean receiving) {
        Node group = party(form, receiving);
        Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
        Node detail = detailField(group);
        return base == null || detail == null ? null : new String[]{value(base), value(detail)};
    }

    static String[] readFixedPartyAddress(Node form, boolean receiving) {
        Node group = party(form, receiving);
        Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
        Node detail = detailField(group);
        if (base == null || detail == null || value(base).isEmpty()) return null;
        String address = value(base);
        String suffix = value(detail);
        if (PickupAddress.parse(address) == null) {
            var number = java.util.regex.Pattern.compile("^(?:산\\s*)?\\d{1,6}(?:\\s*-\\s*\\d{1,6})?(?=\\s|$)").matcher(suffix);
            if (!number.find()) return null;
            address += " " + number.group().trim();
            suffix = suffix.substring(number.end()).trim();
        }
        var key = PickupAddress.parse(address);
        return key != null && !key.province().isEmpty() ? new String[]{address, suffix} : null;
    }

    private static boolean senderUnchanged(Node form) {
        Node group = party(form, false);
        Node base = unique(row(group, "주소"), PickupAddressTest::addressField);
        Node detail = detailField(group);
        return base != null && detail != null && value(base).equals(senderBase) && value(detail).equals(senderDetail);
    }

    private static Node party(Node form, boolean recipient) {
        if (form == null) return null;
        var headers = new ArrayList<Node>();
        PickupInputTest.collect(form, recipient ? "받는 사람" : "보내는 사람", headers);
        if (headers.size() != 1) return null;
        for (Node scope = headers.get(0).parent; scope != null; scope = scope.parent) {
            var other = new ArrayList<Node>();
            PickupInputTest.collect(scope, recipient ? "보내는 사람" : "받는 사람", other);
            if (!other.isEmpty()) return null;
            if (row(scope, "주소") != null && row(scope, "전화번호1") != null) return scope;
        }
        return null;
    }

    private static Node row(Node group, String label) {
        if (group == null) return null;
        var labels = new ArrayList<Node>();
        PickupInputTest.collect(group, label, labels);
        return labels.size() == 1 ? after(labels.get(0)) : null;
    }

    private static Node after(Node label) {
        if (label.parent == null) return null;
        List<Node> siblings = label.parent.children;
        int next = siblings.indexOf(label) + 1;
        return next < siblings.size() ? siblings.get(next) : null;
    }

    private static Node detailField(Node group) {
        Node address = row(group, "주소");
        if (address == null) return null;
        Node label = after(address);
        Node row = label == null ? null : after(label);
        if (label == null || label.info.isEditable() || !label.children.isEmpty() || row == null) return null;
        return unique(row, PickupAddressTest::editor);
    }

    private static Node confirmation(Node scope) {
        var titles = new ArrayList<Node>();
        PickupInputTest.collect(scope, "주소 확인", titles);
        if (titles.size() != 1) return null;
        for (Node p = titles.get(0).parent; p != null && p != scope; p = p.parent) {
            if (unique(p, node -> button(node, "예")) != null
                    && unique(p, node -> button(node, "아니오")) != null
                    && unique(p, PickupAddressTest::editor) == null) return p;
        }
        return null;
    }

    private static boolean containsConfirmAddress(Node popup) {
        for (Node node : find(popup, n -> !n.value().isEmpty())) {
            String value = node.value().replaceFirst("\\s*선택하신 주소가 맞습니까\\?\\s*$", "").trim();
            if (matchesAddress(value)) return true;
        }
        return false;
    }

    private static boolean candidateMatches(Node radio, Node scope) {
        for (Node row = radio.parent; row != null && row != scope; row = row.parent) {
            if (classIs(row, "android.widget.ListView")
                    || find(row, n -> classIs(n, "android.widget.RadioButton")).size() != 1) return false;
            for (Node item : find(row, n -> !n.value().isEmpty() && !n.info.isEditable())) {
                if (matchesAddress(item.value())) return true;
            }
        }
        return false;
    }

    private static String pairedRoadDetail(Node radio, Node scope) {
        if (!PickupAddress.hasAlternateRoad(expected, detail)) return detail;
        for (Node row = radio.parent; row != null && row != scope; row = row.parent) {
            if (classIs(row, "android.widget.ListView")
                    || find(row, n -> classIs(n, "android.widget.RadioButton")).size() != 1) break;
            var labels = find(row, n -> n.info.isVisibleToUser() && !n.info.isEditable());
            if (labels.stream().noneMatch(n -> PickupAddress.matches(expected, n.value()))) continue;
            for (Node label : labels) {
                String resolved = PickupAddress.verifiedParcelDetail(expected, detail, label.value());
                if (!resolved.equals(detail)) return resolved;
            }
        }
        return detail;
    }

    private static PickupAddress.Key singleParcelResult(Node radio, Node scope) {
        PickupAddress.Key parcel = null;
        boolean insideList = false;
        for (Node row = radio.parent; row != null && row != scope; row = row.parent) {
            if (classIs(row, "android.widget.ListView")) {
                insideList = true;
                if (row.info.isScrollable() || row.info.getActionList().contains(ACTION_SCROLL_FORWARD)
                        || row.info.getActionList().contains(ACTION_SCROLL_BACKWARD)) return null;
            } else if (!insideList) {
                for (Node item : find(row, n -> n.info.isVisibleToUser() && !n.info.isEditable())) {
                    var key = PickupAddress.sameDistrictParcel(expected, item.value());
                    if (key == null) continue;
                    if (parcel != null && !parcel.equals(key)) return null;
                    parcel = key;
                }
            }
        }
        return insideList ? parcel : null;
    }

    private static int resultSignature(Node scope) {
        int hash = 0;
        for (Node node : find(scope, n -> !n.info.isEditable() && n.info.isVisibleToUser()
                && PickupAddress.parse(n.value()) != null)) {
            hash = 31 * hash + node.value().hashCode();
        }
        return hash;
    }

    private static boolean regionSelected(Node search) {
        RegionControls controls = regionControls(search);
        return controls != null && PickupAddress.provinceLabel(expected, controls.province().value())
                && districtMatches(controls.district().value());
    }

    private record RegionControls(Node province, Node district) {}

    private static RegionControls regionControls(Node search) {
        Node input = unique(search, PickupAddressTest::editor);
        Node searchButton = unique(search, node -> button(node, "검색"));
        if (input == null || searchButton == null) return null;
        for (Node scope = input.parent; scope != null; scope = scope.parent) {
            List<Node> candidates = find(scope, node -> classIs(node, "android.view.View")
                    && !node.value().isEmpty() && actionable(node, ACTION_CLICK));
            if (candidates.size() == 2 && find(scope, node -> node == searchButton).size() == 1) {
                var provinces = new ArrayList<Node>();
                for (Node node : candidates) {
                    if ("시/도".equals(PickupAddress.compact(node.value()))
                            || !PickupAddress.provinceName(node.value()).isEmpty()) provinces.add(node);
                }
                if (provinces.size() == 1) {
                    Node province = provinces.get(0);
                    Node district = candidates.get(0) == province ? candidates.get(1) : candidates.get(0);
                    return new RegionControls(province, district);
                }
            }
            if (scope == search) break;
        }
        return null;
    }

    private static boolean districtMatches(String label) {
        return expected.locality().equals(PickupAddress.compact(label));
    }

    private static Node regionOption(Node tree, RegionControls controls, Predicate<String> matches) {
        List<Node> options = new ArrayList<>();
        for (Node label : find(tree, node -> node.info.isVisibleToUser()
                && !node.info.isEditable() && matches.test(node.value()))) {
            for (Node hit = label; hit != null; hit = hit.parent) {
                if (controls != null && (hit == controls.province() || hit == controls.district())) break;
                if (actionable(hit, ACTION_CLICK) && (classIs(hit, "android.view.View")
                        || classIs(hit, "android.widget.Button") || classIs(hit, "android.widget.TextView")
                        || classIs(hit, "android.widget.CheckedTextView"))) {
                    if (!options.contains(hit)) options.add(hit);
                    break;
                }
                if (hit != label && hit != label.parent) break;
            }
        }
        return options.size() == 1 ? options.get(0) : null;
    }

    private static void resetRegionScan() {
        regionSwipes = 0;
        previousRegionViewport = null;
        lastRegionScrollWasGesture = false;
    }

    private static void findMoreRegions(Node tree, boolean province, boolean missing) {
        String region = province ? "시·도" : "시·군·구";
        String failure = "목록에서 일치하는 " + region + " 항목을 찾지 못했습니다. 직접 선택한 뒤 재개하세요.";
        if (SystemClock.uptimeMillis() >= deadline) {
            pause(failure, false);
            return;
        }
        if (!missing) {
            waitFor(failure);
            return;
        }

        Predicate<Node> regionRow = node -> node.info.isVisibleToUser() && node.children.isEmpty()
                && (province ? !PickupAddress.provinceName(node.value()).isEmpty()
                    : PickupAddress.compact(node.value()).matches("(?:[가-힣]+[시군구]){1,3}"));
        Node list = unique(tree, node -> node.info.isVisibleToUser()
                && (classIs(node, "android.widget.ListView") || classIs(node, "androidx.recyclerview.widget.RecyclerView")
                    || classIs(node, "android.widget.ScrollView"))
                && find(node, regionRow).size() >= 2);
        if (list == null) {
            waitFor(failure);
            return;
        }

        Rect listBounds = new Rect();
        list.info.getBoundsInScreen(listBounds);
        StringBuilder viewport = new StringBuilder();
        for (Node row : find(list, regionRow)) {
            Rect bounds = new Rect();
            row.info.getBoundsInScreen(bounds);
            if (Rect.intersects(listBounds, bounds)) viewport.append(row.value()).append('@').append(bounds.top).append('|');
        }
        String fingerprint = viewport.toString();
        boolean unchanged = fingerprint.equals(previousRegionViewport);
        if (regionSwipes >= MAX_REGION_SWIPES || (unchanged && lastRegionScrollWasGesture)) {
            resetRegionScan();
            pause("스크롤이 더 진행되지 않아 " + region + " 항목을 찾지 못했습니다. 직접 선택한 뒤 재개하세요.", false);
            return;
        }

        previousRegionViewport = fingerprint;
        regionSwipes++;
        lastRegionScrollWasGesture = unchanged || !perform(list, ACTION_SCROLL_FORWARD);
        if (lastRegionScrollWasGesture && !swipeRegionList(listBounds)) {
            resetRegionScan();
            pause(region + " 목록을 스크롤할 수 없습니다. 직접 선택한 뒤 재개하세요.", false);
            return;
        }
        MAIN.postDelayed(RUN, lastRegionScrollWasGesture ? 750 : 350);
    }

    private static boolean swipeRegionList(Rect bounds) {
        var service = DeliveryService.current;
        if (service == null) return false;
        var metrics = service.getResources().getDisplayMetrics();
        if (!bounds.intersect(0, 0, metrics.widthPixels, metrics.heightPixels)
                || bounds.height() < 48 * metrics.density) return false;
        Path path = new Path();
        path.moveTo(bounds.centerX(), bounds.bottom - bounds.height() * 0.22f);
        path.lineTo(bounds.centerX(), bounds.top + bounds.height() * 0.22f);
        var gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 330)).build();
        // Let WindowManager apply the touch flags before injecting the swipe.
        regionGestureReadyAt = SystemClock.uptimeMillis() + 700;
        PickupFlowOverlay.passGestures(true);
        MAIN.postDelayed(() -> {
            if (!running || (stage != Stage.PROVINCE_OPTION && stage != Stage.DISTRICT_OPTION)) {
                PickupFlowOverlay.passGestures(false);
                return;
            }
            var callback = new AccessibilityService.GestureResultCallback() {
                @Override public void onCompleted(GestureDescription completed) { PickupFlowOverlay.passGestures(false); }
                @Override public void onCancelled(GestureDescription cancelled) { PickupFlowOverlay.passGestures(false); }
            };
            try {
                if (!service.dispatchGesture(gesture, callback, MAIN)) PickupFlowOverlay.passGestures(false);
            } catch (RuntimeException unavailable) {
                PickupFlowOverlay.passGestures(false);
            }
        }, 60);
        return true;
    }

    private static boolean classIs(Node node, String expectedClass) {
        return node.info.getClassName() != null && expectedClass.contentEquals(node.info.getClassName());
    }

    private static boolean addressField(Node node) { return classIs(node, "android.widget.EditText"); }

    private static boolean editor(Node node) {
        return node.info.isEditable() && node.info.isEnabled() && node.info.getActionList().contains(ACTION_SET_TEXT);
    }

    private static String value(Node node) {
        String value = node.value();
        return node.info.isShowingHintText() || value.matches("주소를 검색(?:해)?주세요\\.?|상세주소를 입력해주세요\\.?")
                ? "" : value;
    }

    private static boolean button(Node node, String label) {
        return classIs(node, "android.widget.Button") && actionable(node, ACTION_CLICK)
                && (label.equals(node.value()) || label.contentEquals(node.info.getContentDescription() == null
                    ? "" : node.info.getContentDescription()));
    }

    private static boolean actionable(Node node, AccessibilityNodeInfo.AccessibilityAction action) {
        return node.info.isVisibleToUser() && node.info.isEnabled() && node.info.getActionList().contains(action);
    }

    private static boolean perform(Node node, AccessibilityNodeInfo.AccessibilityAction action) {
        return node != null && actionable(node, action) && node.info.performAction(action.getId());
    }

    private static boolean click(Node node) { return perform(node, ACTION_CLICK); }

    private static boolean set(Node node, String value) {
        if (!actionable(node, ACTION_SET_TEXT)) return false;
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        return node.info.performAction(ACTION_SET_TEXT.getId(), args);
    }

    private static List<Node> find(Node root, Predicate<Node> predicate) {
        List<Node> found = new ArrayList<>();
        visit(root, predicate, found);
        return found;
    }

    private static void visit(Node root, Predicate<Node> predicate, List<Node> found) {
        if (root == null) return;
        if (predicate.test(root)) found.add(root);
        for (Node child : root.children) visit(child, predicate, found);
    }

    private static Node unique(Node root, Predicate<Node> predicate) {
        List<Node> found = find(root, predicate);
        return found.size() == 1 ? found.get(0) : null;
    }

    private PickupAddressTest() {}
}
