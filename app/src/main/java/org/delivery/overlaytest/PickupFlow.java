package org.delivery.overlaytest;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.delivery.overlaytest.PickupInputTest.Node;
import static android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.*;

final class PickupFlow {
    record Draft(String[] people, String senderBase, String senderDetail, String recipientBase,
                 String recipientDetail, String item, String amount, String request, String quantity, String size,
                 boolean fresh, boolean special, boolean cash, String fare) {}
    private enum Phase { NAVIGATION, ADDRESS, CARGO, OPTIONS, FARE }
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable RUN = PickupFlow::step;
    private static final String[] ROUTE = {"접수/출력", "택배/반품접수", "개인택배접수"};
    private static Phase phase;
    private static Draft draft;
    private static boolean paused, launchPending, detailsOnly, fareCleared, optionIssued, queued;
    private static int navigationStep, optionStep, completed;
    private static long deadline, nextAction;
    private static String[] addresses;
    private static String priorFare;
    private static boolean fareFocusIssued, fareEraseIssued, fareWriteIssued, fareBlurIssued, farePopupConfirmed;
    private static String status = "통합 자동 입력을 시작하지 않았습니다.";
    private static final String[] TIMING_STAGES = {"화면 이동", "송하인 확인", "송하인 입력", "수하인 입력",
            "화물정보", "수량·운임구분", "운임계산"};
    private static final long[] elapsed = new long[TIMING_STAGES.length];
    private static final String[] outcomes = new String[TIMING_STAGES.length];
    private static long segmentAt;
    private static boolean history;

    static boolean addressPhase() { return phase == Phase.ADDRESS; }
    static boolean cargoPhase() { return phase == Phase.CARGO; }
    static boolean active() { return phase != null; }
    static String status() { return status; }
    static int completed() { return completed; }
    static boolean paused() { return paused; }
    static boolean hasWork() { return active() || history; }
    static String stageLabel() {
        return completed < TIMING_STAGES.length ? TIMING_STAGES[completed] : "완료";
    }

    static String timings() {
        if (!hasWork()) return "";
        var result = new StringBuilder("\n\n단계별 처리 시간");
        for (int i = 0; i < elapsed.length; i++) {
            long time = elapsed[i] + (segmentAt != 0 && i == completed ? SystemClock.elapsedRealtime() - segmentAt : 0);
            if (time <= 0 && outcomes[i] == null) continue;
            result.append('\n').append(TIMING_STAGES[i]).append(" · ").append(time).append(" ms");
            if (outcomes[i] != null) result.append(" · ").append(outcomes[i]);
        }
        return result.toString();
    }

    private static void closeSegment(String outcome) {
        if (segmentAt == 0 || completed >= elapsed.length) return;
        elapsed[completed] += SystemClock.elapsedRealtime() - segmentAt;
        outcomes[completed] = outcome;
        segmentAt = 0;
    }

    static boolean start(Activity activity, Draft input, boolean optionsOnly) {
        return !PickupBatchFlow.active() && startInternal(activity, input, optionsOnly);
    }

    static boolean startBatch(Activity activity, Draft input) {
        return PickupBatchFlow.active() && startInternal(activity, input, false);
    }

    private static boolean startInternal(Activity activity, Draft input, boolean optionsOnly) {
        if (active() || !PickupFare.validDeclaredValue(input.amount())
                || !optionsOnly && PickupFare.issue(input.fare(), input.size()) != null
                || DeliveryService.current == null || !DeliveryService.current.isRunning()) return false;
        var launch = activity == null ? null : activity.getPackageManager().getLaunchIntentForPackage(DeliveryService.MALPS);
        if (activity != null && !optionsOnly && launch == null) return false;
        PickupSingleReceipt.clear();
        PickupInputDiagnostic.stop();
        PickupAddressTest.stop();
        PickupCargoTest.stop();
        if (!PickupBatchFlow.active() || activity != null) DeliveryService.current.dismissAllBanners();
        draft = input;
        detailsOnly = optionsOnly;
        addresses = null;
        priorFare = "";
        fareCleared = false;
        fareFocusIssued = fareEraseIssued = fareWriteIssued = fareBlurIssued = farePopupConfirmed = false;
        optionIssued = false;
        paused = false;
        launchPending = true;
        navigationStep = optionStep = completed = 0;
        history = true;
        java.util.Arrays.fill(elapsed, 0);
        java.util.Arrays.fill(outcomes, null);
        segmentAt = SystemClock.elapsedRealtime();
        phase = optionsOnly ? Phase.OPTIONS : Phase.NAVIGATION;
        long start = SystemClock.uptimeMillis() + (optionsOnly ? PickupNodeProbe.WAIT_MS : 450);
        nextAction = start;
        deadline = start + 20_000;
        progress(0, optionsOnly ? "화물 옵션 진단 대기" : "스마일 마스터 접수 화면 준비 중");
        if (!PickupFlowOverlay.show()) {
            end("진행 배너를 표시하지 못했습니다.");
            return false;
        }
        try {
            if (!optionsOnly && activity != null) activity.startActivity(launch);
        } catch (RuntimeException unavailable) {
            stop();
            return false;
        }
        if (optionsOnly) PickupNodeProbe.showCountdown(RUN, "접수 자동 입력 시작", start);
        queued = true;
        MAIN.postAtTime(RUN, start);
        return true;
    }

    static void onEvent(AccessibilityEvent event) {
        if (!active() || paused || launchPending) return;
        CharSequence owner = event.getPackageName();
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && owner != null
                && !DeliveryService.MALPS.contentEquals(owner)
                && !DeliveryService.current.getPackageName().contentEquals(owner)) {
            // Only the active root can distinguish a real app switch from a keyboard event.
            MAIN.post(PickupFlow::checkForeground);
        }
        if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return;
        if (addressPhase()) PickupAddressTest.wake();
        else if (cargoPhase()) PickupCargoTest.wake();
        else schedule();
    }

    private static void checkForeground() {
        var service = DeliveryService.current;
        if (!active() || paused || service == null) return;
        var root = service.getRootInActiveWindow();
        if (root == null) return;
        try {
            if (root.getPackageName() != null && !DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                pause("스마일 마스터를 벗어났습니다. 같은 접수 화면에서 재개하세요.");
            }
        } finally { root.recycle(); }
    }

    static void progress(int count, String message) {
        if (count > completed) {
            closeSegment("성공");
            segmentAt = count < elapsed.length ? SystemClock.elapsedRealtime() : 0;
        }
        completed = Math.max(completed, count);
        status = message;
        PickupFlowOverlay.update();
    }

    static void pause(String reason) { pause(reason, true); }

    static void pause(String reason, boolean error) {
        if (!active()) return;
        paused = true;
        PickupFlowOverlay.setPauseError(error);
        closeSegment("일시정지");
        MAIN.removeCallbacks(RUN);
        queued = false;
        PickupNodeProbe.hideCountdown(RUN);
        PickupAddressTest.freeze();
        PickupCargoTest.freeze();
        progress(completed, reason);
    }

    static void resume() {
        if (!active() || !paused) return;
        var service = DeliveryService.current;
        if (service == null || !Activation.active(service)) return;
        paused = false;
        segmentAt = SystemClock.elapsedRealtime();
        if (phase == Phase.OPTIONS) optionIssued = false;
        progress(completed, "현재 단계부터 다시 확인합니다.");
        if (addressPhase()) PickupAddressTest.continueIntegrated();
        else if (cargoPhase()) PickupCargoTest.continueIntegrated();
        else {
            deadline = SystemClock.uptimeMillis() + 15_000;
            nextAction = 0;
            schedule();
        }
    }

    static void stop() {
        if (PickupBatchFlow.active()) PickupBatchFlow.stop();
        else end("자동 입력 중단 · 실제 접수는 진행되지 않았습니다.");
    }

    static void endBatchInput() { end("건별 자동 입력 종료"); }

    private static void end(String message) { end(message, false); }

    private static void end(String message, boolean completedInput) {
        closeSegment("종료");
        phase = null;
        PickupRuleStore.onPickupIdle();
        paused = false;
        MAIN.removeCallbacks(RUN);
        queued = false;
        PickupNodeProbe.hideCountdown(RUN);
        PickupAddressTest.stop();
        PickupCargoTest.stop();
        draft = null;
        addresses = null;
        priorFare = "";
        status = message;
        if (PickupBatchFlow.active()) return;
        if (completedInput) PickupFlowOverlay.complete();
        else PickupFlowOverlay.hide();
        var service = DeliveryService.current;
        if (service != null) android.widget.Toast.makeText(service, message, android.widget.Toast.LENGTH_LONG).show();
    }

    static int enterParty(Node form, boolean recipient) {
        int offset = recipient ? 3 : 0;
        Node[] fields = new Node[6];
        if (!PickupInputTest.party(form, recipient ? "받는 사람" : "보내는 사람",
                recipient ? "보내는 사람" : "받는 사람", fields, offset)) return -1;
        int nameLimit = fields[offset].info.getMaxTextLength();
        if (nameLimit > 0 && draft.people()[offset].length() > nameLimit) return -2;
        for (int i = offset; i < offset + 3; i++) {
            String current = contact(fields[i], i);
            if (!current.isEmpty() && !draft.people()[i].equals(current)) return -1;
        }
        for (int i = offset; i < offset + 3; i++) {
            if (draft.people()[i].equals(contact(fields[i], i))) continue;
            if (!fields[i].info.isVisibleToUser()) {
                if (!act(fields[i], ACTION_SHOW_ON_SCREEN)) act(form, recipient ? ACTION_SCROLL_FORWARD : ACTION_SCROLL_BACKWARD);
                return 0;
            }
            if (!set(fields[i], draft.people()[i])) return -1;
            progress(recipient ? 3 : 2, (recipient ? "수하인" : "송하인") + " 이름·전화번호 입력 확인 중");
            return 0;
        }
        return 1;
    }

    static void addressesDone(String sender, String senderExtra, String receiver, String receiverExtra) {
        addresses = new String[]{sender, senderExtra, receiver, receiverExtra};
        MAIN.post(() -> {
            if (!addressPhase() || paused) return;
            phase = Phase.CARGO;
            progress(4, "양쪽 주소 확인 · 화물정보 입력");
            PickupCargoTest.start(draft.item(), draft.amount(), draft.request(), draft.size());
        });
    }

    static void cargoDone() {
        phase = Phase.OPTIONS;
        PickupCargoTest.stop();
        progress(5, "상품명·규격·가액·배송요청 확인 · 수량과 운임구분 입력");
        deadline = SystemClock.uptimeMillis() + 15_000;
        nextAction = SystemClock.uptimeMillis() + 400;
        schedule();
    }

    private static void schedule() {
        if (!active() || paused || queued) return;
        queued = true;
        MAIN.postAtTime(RUN, Math.max(SystemClock.uptimeMillis() + 100, nextAction));
    }

    private static void step() {
        queued = false;
        PickupNodeProbe.hideCountdown(RUN);
        if (!active() || paused || addressPhase() || cargoPhase()) return;
        launchPending = false;
        var service = DeliveryService.current;
        if (service == null || !service.isRunning() || !Activation.active(service)) {
            pause("애드온 서비스 연결과 사용 기간을 확인하세요.");
            return;
        }
        var root = service.getRootInActiveWindow();
        if (root == null) {
            waitFor("활성 창을 확인할 수 없습니다.");
            return;
        }
        var nodes = new ArrayList<AccessibilityNodeInfo>();
        try {
            if (root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                if (launchPending && !detailsOnly) waitFor("스마일 마스터가 실행되지 않았습니다. 앱을 연 뒤 재개하세요.");
                else pause("스마일 마스터의 접수 화면으로 돌아간 뒤 재개하세요.");
                return;
            }
            launchPending = false;
            Node tree = PickupInputTest.read(root, nodes, 0);
            Node form = personalForm(tree);
            switch (phase) {
                case NAVIGATION: navigate(tree, form); break;
                case OPTIONS: options(form); break;
                case FARE:
                    if (PickupBatchFlow.active() && PickupBatchForm.successButton(tree) != null) {
                        pause("현재 접수 대기 전에 성공 팝업이 표시됐습니다. 이전 접수인지 확인해 주세요.");
                    } else readFare(tree, form);
                    break;
                default: break;
            }
        } catch (RuntimeException failure) {
            pause("접수 화면을 확인하거나 입력하는 중 문제가 발생했습니다.");
        } finally {
            for (var node : nodes) node.recycle();
            root.recycle();
        }
    }

    static Node personalForm(Node tree) {
        var tabs = new ArrayList<Node>();
        PickupInputTest.collect(tree, "개인택배접수", tabs);
        Node web = tabs.size() == 1 ? PickupInputTest.enclosingWebView(tabs.get(0)) : null;
        return web != null && count(web, n -> label(n, "보내는 사람")) == 1
                && count(web, n -> label(n, "받는 사람")) == 1 ? web : null;
    }

    private static void navigate(Node tree, Node form) {
        if (form != null) {
            if (PickupBatchFlow.active()) {
                int preparation = PickupBatchFlow.prepare(form);
                if (preparation < 0) {
                    pause("이전 정보가 남았거나 양식과 정보 저장 상태를 확인하지 못했습니다.");
                    return;
                }
                if (preparation == 0) {
                    waitFor("송하인 저장 상태를 다시 확인하지 못했습니다.");
                    return;
                }
            }
            phase = Phase.ADDRESS;
            progress(1, "개인택배접수 확인 · 송하인 정보 입력");
            if (!PickupAddressTest.start(draft.senderBase(), draft.senderDetail(),
                    draft.recipientBase(), draft.recipientDetail(), true, PickupBatchFlow.retainedAddress())) pause("주소 형식을 확인하세요.");
            return;
        }
        if (navigationStep < ROUTE.length) {
            int next = navigationStep;
            if (next < 2 && count(tree, n -> label(n, "개인택배접수")) == 1) next = 2;
            else if (next == 0 && count(tree, n -> label(n, "택배/반품접수")) == 1) next = 1;
            Node action = menu(tree, ROUTE[next]);
            if (click(action)) {
                navigationStep = next + 1;
                progress(0, ROUTE[next] + " 화면 이동 확인 중");
                deadline = SystemClock.uptimeMillis() + 20_000;
                coast();
                return;
            }
            if (next == 0) {
                Node scroll = unique(tree, n -> className(n).equals("android.webkit.WebView")
                        && n.info.getActionList().contains(ACTION_SCROLL_FORWARD));
                if (scroll != null) PickupScroll.forward(scroll);
            }
        }
        waitFor("개인택배접수 화면으로 이동하지 못했습니다. 화면을 직접 열고 재개하세요.");
    }

    private static void options(Node form) {
        if (form == null) {
            waitFor("개인택배접수 화면으로 돌아간 뒤 재개하세요.");
            return;
        }
        String[] labels = {"신선식품", "박스및규격", "특화구분", "운임구분"};
        if (optionStep < labels.length) {
            String label = labels[optionStep];
            Node row = PickupCargoTest.row(form, label);
            Node field = optionField(row, optionStep);
            if (field == null || !field.info.isVisibleToUser()) {
                if (!act(field, ACTION_SHOW_ON_SCREEN)) act(form, ACTION_SCROLL_FORWARD);
                waitFor(label + " 입력 노드를 확인할 수 없습니다.");
                return;
            }
            if (optionMatches(field, optionStep)) {
                optionStep++;
                optionIssued = false;
                deadline = SystemClock.uptimeMillis() + 15_000;
                coast();
            } else if (optionIssued) {
                waitFor(label + " 값이 반영됐는지 확인하지 못했습니다.");
            } else if ((optionStep == 1 ? set(field, draft.quantity()) : click(field))) {
                optionIssued = true;
                progress(5, label + " 반영 확인 중");
                coast();
            } else pause(label + " 값을 입력하지 못했습니다.");
            return;
        }
        if (!verify(form)) {
            pause("양쪽 주소 또는 화물정보 검증에 실패해 운임계산을 멈췄습니다.");
            return;
        }
        Node row = PickupCargoTest.row(form, "운임");
        Node value = unique(row, n -> className(n).equals("android.widget.EditText"));
        Node calculate = unique(row, n -> label(n, "운임계산") && clickable(n));
        if (calculate == null || value == null) {
            act(form, ACTION_SCROLL_FORWARD);
            waitFor("운임계산 버튼 또는 결과 칸을 확인하지 못했습니다.");
            return;
        }
        priorFare = number(value.value());
        fareCleared = priorFare.isEmpty();
        if (click(calculate)) {
            phase = Phase.FARE;
            deadline = SystemClock.uptimeMillis() + 20_000;
            progress(6, "운임계산 요청 · 새 결과를 기다리는 중");
            coast();
        } else pause("운임계산 버튼을 누르지 못했습니다.");
    }

    private static void readFare(Node tree, Node form) {
        if (readFarePopup(tree)) return;
        Node row = PickupCargoTest.row(form, "운임");
        Node value = unique(row, n -> className(n).equals("android.widget.EditText"));
        if (value != null) {
            String fare = PickupFare.displayedDigits(value.value());
            if (fare.isEmpty()) fareCleared = true;
            if (!fare.isEmpty() && (farePopupConfirmed || fareCleared || !fare.equals(priorFare))) {
                String requested = PickupFare.digits(draft.fare());
                if (!farePopupConfirmed && !fare.equals(requested)) {
                    pause("설정 운임 " + PickupFare.display(requested)
                            + "과 화면 운임이 다릅니다. 운임을 직접 수정한 뒤 재개하세요.", false);
                    return;
                }
                if (!verify(form)) {
                    pause("운임 표시 후 입력값이 변경됐습니다. 접수 화면을 확인하세요.");
                    return;
                }
                if (PickupBatchFlow.active()) {
                    PickupBatchFlow.inputComplete(form, addresses, fare);
                    return;
                }
                if (!detailsOnly) PickupSingleReceipt.arm(form, draft, addresses);
                progress(7, "자동 입력 완료");
                var service = DeliveryService.current;
                var vibrator = service == null ? null : service.getSystemService(android.os.Vibrator.class);
                if (vibrator != null && vibrator.hasVibrator()) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(100, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                }
                String formatted = PickupFare.display(fare);
                String fareStatus = farePopupConfirmed && !fare.equals(requested)
                        ? "최종기본운임 " + PickupFare.display(requested) + " · 양식 운임 " + formatted : formatted;
                end("자동 입력 완료 · " + fareStatus + " · "
                        + (draft.cash() ? "착불" : "선불") + " · " + draft.quantity()
                        + "박스\n금액을 확인하거나 수정한 뒤 직접 접수하세요.", true);
                return;
            }
        }
        waitFor("새 운임을 확인하지 못했습니다. 스마일 마스터의 오류 또는 기존 금액을 확인하세요.");
    }

    private static boolean readFarePopup(Node tree) {
        Node title = unique(tree, n -> label(n, "운임계산")
                && !className(n).equals("android.widget.Button"));
        if (title == null) return false;
        for (Node scope = title.parent; scope != null; scope = scope.parent) {
            Node confirm = unique(scope, n -> label(n, "확인")
                    && className(n).equals("android.widget.Button"));
            Node base = fareField(scope, "최종기본운임");
            if (confirm == null || base == null) continue;
            if (count(scope, n -> label(n, "접수") && className(n).equals("android.widget.Button")) != 0) break;
            String requested = PickupFare.digits(draft.fare());
            String baseValue = PickupFare.displayedDigits(base.value());
            if (requested.isEmpty() || (!fareEraseIssued && baseValue.isEmpty())) {
                waitFor("운임계산 팝업에 새 운임이 표시되기를 기다리는 중입니다.");
                return true;
            }
            if (requested.equals(baseValue)) {
                if (farePopupConfirmed) waitFor("운임 확인 후 접수 양식으로 돌아오지 못했습니다.");
                else if (click(confirm)) {
                    farePopupConfirmed = true;
                    coast();
                } else if (base.info.isFocused() && !fareBlurIssued) {
                    fareBlurIssued = true;
                    if (act(base, ACTION_CLEAR_FOCUS)) coast();
                    else pause("최종기본운임을 확인했습니다. 키패드를 닫고 운임 팝업에서 확인을 누르세요.", false);
                } else pause("최종기본운임을 확인했습니다. 운임 팝업에서 확인을 직접 누른 뒤 재개하세요.", false);
            } else if (!base.info.isFocused() && !fareFocusIssued) {
                fareFocusIssued = true;
                if (click(base)) coast();
                else pause("최종기본운임 칸을 직접 눌러 설정액을 입력하세요.", false);
            } else if (!base.info.isFocused() || fareWriteIssued) {
                waitFor("입력한 최종기본운임이 설정 금액과 일치하지 않습니다.");
            } else if (!fareEraseIssued) {
                if (PickupFareKeyboard.erase(DeliveryService.current, base)) {
                    fareEraseIssued = true;
                    coast();
                } else waitFor("최종기본운임 칸의 기존 금액을 지우지 못했습니다.");
            } else if (PickupFare.cleared(base.value())) {
                if (PickupFareKeyboard.type(DeliveryService.current, base, requested)) {
                    fareWriteIssued = true;
                    coast();
                } else waitFor("최종기본운임 칸에 설정한 금액을 입력하지 못했습니다.");
            } else {
                waitFor("기존 최종기본운임이 지워졌는지 확인하지 못했습니다.");
            }
            return true;
        }
        waitFor("운임계산 팝업의 최종기본운임과 확인 버튼을 구분하지 못했습니다.");
        return true;
    }

    private static Node fareField(Node scope, String text) {
        Node label = unique(scope, n -> !className(n).equals("android.widget.EditText")
                && PickupAddress.compact(n.value()).equals(text));
        if (label == null) return null;
        for (Node row = label; row != null && row != scope && row.parent != null; row = row.parent) {
            var siblings = row.parent.children;
            int after = siblings.indexOf(row) + 1;
            if (after >= siblings.size()) continue;
            Node field = unique(siblings.get(after), n -> className(n).equals("android.widget.EditText"));
            if (field != null) return field;
        }
        return null;
    }

    private static Node optionField(Node row, int index) { return optionField(row, index, draft); }

    private static Node optionField(Node row, int index, Draft draft) {
        if (index == 0) return unique(row, n -> className(n).equals("android.widget.CheckBox") && n.info.isCheckable());
        if (index == 1) return unique(row, n -> n.info.isEditable() && n.info.getActionList().contains(ACTION_SET_TEXT));
        String wanted = index == 2 ? (draft.special() ? "특화" : "일반") : (draft.cash() ? "착불" : "현불");
        Node label = unique(row, n -> label(n, wanted) || (index == 3 && !draft.cash() && label(n, "선불")));
        if (label == null || label.parent == null) return null;
        List<Node> siblings = label.parent.children;
        int at = siblings.indexOf(label);
        if (at < 1) return null;
        Node radio = siblings.get(at - 1);
        return className(radio).equals("android.widget.RadioButton") && radio.info.isCheckable() ? radio : null;
    }

    private static boolean optionMatches(Node node, int index) { return optionMatches(node, index, draft); }

    private static boolean optionMatches(Node node, int index, Draft draft) {
        if (index == 0) return node.info.isChecked() == draft.fresh();
        if (index == 1) return number(node.value()).equals(draft.quantity());
        return node.info.isChecked();
    }

    private static boolean verify(Node form) { return verify(form, draft, addresses, detailsOnly); }

    static boolean verify(Node form, Draft draft, String[] addresses, boolean detailsOnly) {
        if (form == null || !PickupAddressTest.addressesMatch(form, addresses)
                || !PickupCargoTest.verifies(form, draft.item(), draft.amount(), draft.request(), draft.size())) return false;
        if (!detailsOnly) {
            Node[] fields = new Node[6];
            if (!PickupInputTest.party(form, "보내는 사람", "받는 사람", fields, 0)
                    || !PickupInputTest.party(form, "받는 사람", "보내는 사람", fields, 3)) return false;
            for (int i = 0; i < fields.length; i++) if (!draft.people()[i].equals(contact(fields[i], i))) return false;
        }
        String[] labels = {"신선식품", "박스및규격", "특화구분", "운임구분"};
        for (int i = 0; i < labels.length; i++) {
            Node field = optionField(PickupCargoTest.row(form, labels[i]), i, draft);
            if (field == null || !optionMatches(field, i, draft)) return false;
        }
        return true;
    }

    static String contact(Node node, int index) {
        if (node.info.isShowingHintText()) return "";
        String raw = node.value();
        if (raw.isEmpty() || raw.matches("(이름을|전화번호를) 입력해주세요\\.?")) return "";
        if (index % 3 == 0) return raw;
        String normalized = PickupText.normalizedPhone(raw);
        return normalized.isEmpty() ? raw : normalized;
    }

    private static String number(String value) {
        String normalized = value.replace(",", "").replaceFirst("원$", "").trim();
        return normalized.matches("[0-9]{1,9}") ? normalized : "";
    }

    private static Node menu(Node tree, String title) {
        Node label = unique(tree, n -> label(n, title) && n.info.isVisibleToUser());
        if (label == null) return null;
        for (Node candidate = label; candidate != null; candidate = candidate.parent) {
            if (clickable(candidate)) return candidate;
            if (candidate != label && candidate != label.parent) break;
        }
        return null;
    }

    private static boolean label(Node node, String value) {
        CharSequence desc = node.info.getContentDescription();
        return value.equals(node.value()) || (desc != null && value.contentEquals(desc));
    }

    private static String className(Node node) { return String.valueOf(node.info.getClassName()); }

    private static boolean clickable(Node node) {
        return node.info.isVisibleToUser() && node.info.isEnabled() && node.info.getActionList().contains(ACTION_CLICK);
    }

    private static boolean act(Node node, AccessibilityNodeInfo.AccessibilityAction action) {
        return node != null && node.info.isEnabled() && node.info.getActionList().contains(action)
                && node.info.performAction(action.getId());
    }

    private static boolean click(Node node) { return node != null && clickable(node) && act(node, ACTION_CLICK); }

    private static boolean set(Node node, String value) {
        if (!node.info.isVisibleToUser() || !node.info.isEnabled()
                || !node.info.getActionList().contains(ACTION_SET_TEXT)) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        return node.info.performAction(ACTION_SET_TEXT.getId(), args);
    }

    private static void coast() {
        nextAction = SystemClock.uptimeMillis() + 400;
        schedule();
    }

    private static void waitFor(String failure) {
        if (SystemClock.uptimeMillis() >= deadline) pause(failure);
        else coast();
    }

    private static Node unique(Node root, Predicate<Node> filter) {
        var found = new ArrayList<Node>();
        search(root, filter, found);
        return found.size() == 1 ? found.get(0) : null;
    }

    private static int count(Node root, Predicate<Node> filter) {
        var found = new ArrayList<Node>();
        search(root, filter, found);
        return found.size();
    }

    private static void search(Node node, Predicate<Node> filter, List<Node> found) {
        if (node == null) return;
        if (filter.test(node)) found.add(node);
        for (Node child : node.children) search(child, filter, found);
    }

    private PickupFlow() {}
}
