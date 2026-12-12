package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import org.delivery.overlaytest.PickupInputTest.Node;
import static android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.*;

final class PickupBatchFlow {
    record Entry(String id, PickupFlow.Draft draft) {}
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable POLL = PickupBatchFlow::poll;
    private static List<Entry> entries = List.of();
    private static PickupBatchRunState run;
    private static PickupBatchJournal journal;
    private static final HashSet<String> completedIds = new HashSet<>();
    private static final java.util.Map<String, PickupBatchRunState.Stage> seen = new java.util.HashMap<>();
    private static String[] retained, submittedSender;
    private static boolean stoppedForReview, popupAcknowledged, journalFailed;
    private static String reason = "";
    private static long deadline, armedAt;
    private static boolean manualSubmitSeen, automatic, automaticSubmitIssued;
    private static String[] verifiedAddresses;
    private static String verifiedFare;
    private enum SubmitStep { INPUT_COMPLETE, FIND_CONTROLS, ACCESSIBILITY_SCROLL, SWIPE, BUTTON_FOUND,
        FINAL_VERIFY, CONSENT_CHECK, CONSENT_CLICK, PREPARE, CLICK_COMMAND, WAIT_RESULT, SUCCESS, PRE_SUBMIT_ERROR, UNCERTAIN }
    private static SubmitStep submitStep;
    private static long consentDeadline;
    private static boolean uncorrelatedResult;

    // Only fixed codes and booleans: no address, contact, fare, node text or IDs.
    private static void trace(SubmitStep step, String detail) {
        if (step != submitStep || !detail.isEmpty())
            android.util.Log.i("PickupSubmit", step.name() + (detail.isEmpty() ? "" : " " + detail));
        submitStep = step;
    }
    private static boolean searching() { return active() && run.stage() == PickupBatchRunState.Stage.SEARCHING; }
    static boolean awaitingUserOrResult() { return searching() || waiting(); }
    static String submitLabel() {
        if (review()) return searching() && !uncorrelatedResult ? "접수 전 오류 · 미접수" : "접수 여부 확인 필요";
        if (searching()) return switch (submitStep == null ? SubmitStep.INPUT_COMPLETE : submitStep) {
            case ACCESSIBILITY_SCROLL, SWIPE -> "접수 양식 자동 스크롤";
            case FINAL_VERIFY, CONSENT_CHECK, CONSENT_CLICK -> "접수 전 최종 검증";
            default -> "접수 버튼 탐색 중";
        };
        return automaticSubmitIssued || manualSubmitSeen ? "접수 결과 대기" : "입력 완료 · 접수 대기";
    }
    private static final int MAX_SUBMIT_SCROLLS = 10;
    private static final long SUBMIT_SCROLL_TIMEOUT = 12_000;
    private static int submitScrolls, submitScrollEpoch;
    private static long submitScrollStarted, submitScrollReady;
    private static String previousSubmitViewport;
    private static boolean lastSubmitSwipe;

    static boolean active() { return run != null; }
    static boolean review() { return stoppedForReview; }
    static boolean waiting() { return active() && run.stage() == PickupBatchRunState.Stage.WAITING; }
    static boolean succeeded() { return active() && run.stage() == PickupBatchRunState.Stage.SUCCESS; }
    static String reason() { return reason; }

    static String status(String id) {
        var state = seen.get(id);
        if (state == null) return "";
        return switch (state) {
            case PENDING -> "미처리";
            case INPUT -> "입력 중";
            case READY -> "입력 완료";
            case SEARCHING -> "접수 전 확인";
            case WAITING -> "접수 대기";
            case SUCCESS -> "접수 성공";
            case ERROR -> "건너뜀";
            case UNCERTAIN -> "접수 확인 필요";
            case STOPPED -> "중단";
        };
    }
    static int percent() { return run == null ? 0 : run.count(PickupBatchRunState.Stage.SUCCESS) * 100 / run.total(); }
    static String banner() {
        int success = run.count(PickupBatchRunState.Stage.SUCCESS);
        int errors = run.count(PickupBatchRunState.Stage.ERROR) + (stoppedForReview || PickupFlow.paused() ? 1 : 0);
        return "다건 " + (run.index() + 1) + "/" + run.total() + " · 전체 " + percent() + "%\n성공 " + success
                + " · 오류/확인 " + errors + " · 미처리 " + run.count(PickupBatchRunState.Stage.PENDING);
    }

    static Entry entry(PickupBatch batch, PickupBatchItem item) {
        String[] people = new String[6];
        for (int i = 0; i < 6; i++) {
            String key = (i < 3 ? "s" : "r") + (i % 3 == 0 ? "이름" : "전화번호" + i % 3);
            String value = batch.get(item, key);
            people[i] = i % 3 == 0 ? value : PickupText.normalizedPhone(value);
        }
        var draft = new PickupFlow.Draft(people, batch.get(item, "s기본주소"), batch.get(item, "s상세주소"),
                batch.get(item, "r기본주소"), batch.get(item, "r상세주소"), batch.get(item, "상품명"),
                batch.get(item, "화물가액").replace(",", ""), batch.get(item, "배송요청사항"),
                batch.get(item, "박스 수량"), batch.get(item, "박스 규격"),
                batch.get(item, "신선식품").equals("예"), batch.get(item, "배송 유형").equals("특화"),
                batch.get(item, "운임구분").equals("착불"), PickupFare.digits(batch.get(item, PickupFare.FIELD)));
        return new Entry(item.id, draft);
    }

    static boolean eligible(Entry entry) {
        var draft = entry.draft();
        return !completedIds.contains(entry.id()) && Arrays.asList(PickupCargoTest.SIZES).contains(draft.size())
                && (PickupCargoTest.requestOption(draft.request()) != null || draft.request().length() <= PickupCargoTest.REQUEST_MAX_LENGTH);
    }

    static void start(Activity activity, List<Entry> selected, boolean automaticMode, Runnable changed) {
        if (active() || PickupFlow.active() || selected.isEmpty() || selected.size() > 20
                || selected.stream().anyMatch(entry -> !eligible(entry))) return;
        var storage = new PickupBatchJournal(activity);
        if (storage.exists()) {
            String report;
            try {
                String saved = storage.read();
                report = "이전 작업에서 확인한 성공 " + Arrays.stream(saved.split("\n")).filter(line -> line.endsWith(" SUCCESS")).count() + "건. "
                        + "접수 여부가 불확실한 건은 스마일 마스터에서 먼저 확인하세요.";
            } catch (Exception invalid) {
                report = "이전 작업의 상태를 읽을 수 없습니다. 스마일 마스터에서 접수 내역을 먼저 확인하세요.";
            }
            new AlertDialog.Builder(activity).setTitle("이전 작업 확인 필요")
                    .setMessage(report + "\n확인 후 이전 실행을 종료할 수 있습니다. 이전 실행은 자동 재시도하지 않습니다.")
                    .setNegativeButton("닫기", null).setPositiveButton("확인 완료 · 이전 실행 종료", (box, which) -> {
                        try {
                            Arrays.stream(storage.read().split("\n")).filter(line -> line.endsWith(" SUCCESS") || line.endsWith(" UNCERTAIN")
                                    || line.endsWith(" WAITING")).forEach(line -> completedIds.add(line.substring(0, line.indexOf(' '))));
                        } catch (Exception ignored) { /* The driver explicitly resolved the previous run. */ }
                        storage.clear();
                        changed.run();
                    }).show();
            return;
        }
        entries = List.copyOf(selected);
        automatic = automaticMode;
        run = new PickupBatchRunState(entries.size());
        journal = storage;
        retained = submittedSender = null;
        stoppedForReview = popupAcknowledged = journalFailed = false;
        run.input();
        if (!save() || !PickupFlow.startBatch(activity, current().draft())) {
            if (active() && !stoppedForReview) stop();
        }
        changed.run();
    }

    private static Entry current() { return entries.get(run.index()); }

    private static PickupBatchRunState.Sender sender(Entry entry) {
        var draft = entry.draft();
        return new PickupBatchRunState.Sender(draft.people()[0], draft.people()[1], draft.people()[2],
                draft.senderBase(), draft.senderDetail());
    }

    private static boolean sameSender(Entry first, Entry second) {
        return sender(first).equals(sender(second));
    }

    private static boolean keepSender() {
        return run.index() + 1 < run.total() && sameSender(current(), entries.get(run.index() + 1));
    }

    /** Called on the current form before the single-order flow writes anything. */
    static int prepare(Node form) {
        if (PickupBatchForm.successButton(form) != null) return -1;
        var snapshot = PickupBatchForm.read(form);
        if (snapshot == null || !snapshot.emptyPartiesAndCargo(retained)) return -1;
        return snapshot.ensureSenderSave(keepSender(), form);
    }

    static String[] retainedAddress() {
        return retained == null ? null : new String[]{retained[3], retained[4]};
    }

    static void inputComplete(Node form, String[] addresses, String fare) {
        if (!active() || run.stage() != PickupBatchRunState.Stage.INPUT) return;
        var snapshot = PickupBatchForm.read(form);
        if (snapshot == null || snapshot.senderSave().info.isChecked() != keepSender()
                || !snapshot.controlsReady() || snapshot.consent().info.isChecked()) {
            PickupFlow.pause("정보 저장 및 개인정보 활용 동의 상태를 확인해 주세요.");
            return;
        }
        if (addresses == null || fare.isEmpty()) {
            PickupFlow.pause("주소나 양식 운임을 확인하지 못했습니다.");
            return;
        }
        run.ready();
        submittedSender = snapshot.sender();
        verifiedAddresses = addresses.clone();
        verifiedFare = fare;
        automaticSubmitIssued = false;
        resetSubmitScroll();
        popupAcknowledged = false;
        manualSubmitSeen = false;
        armedAt = SystemClock.uptimeMillis();
        consentDeadline = 0;
        uncorrelatedResult = false;
        submitStep = null;
        trace(SubmitStep.INPUT_COMPLETE, "");
        run.arm(automatic);
        if (automatic) submitScrollStarted = SystemClock.uptimeMillis();
        if (!save()) return;
        PickupFlow.endBatchInput();
        reason = automatic
                ? "입력 완료 100% · 승인된 발송 요청과 입력값을 확인하고 자동 접수합니다."
                : "입력 완료 100% · 개인정보 동의 및 접수는 직접 진행해 주세요.";
        deadline = SystemClock.uptimeMillis() + 180_000;
        PickupFlowOverlay.update();
        schedule();
    }

    static void onEvent(AccessibilityEvent event) {
        if (!awaitingUserOrResult() || event.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED
                || event.getEventTime() < armedAt || event.getPackageName() == null
                || !DeliveryService.MALPS.contentEquals(event.getPackageName())) return;
        var source = event.getSource();
        try {
            if (source != null && source.getWindowId() == event.getWindowId()
                    && source.isVisibleToUser() && source.isClickable()
                    && "android.widget.Button".equals(String.valueOf(source.getClassName()))
                    && "접수".equals(String.valueOf(source.getText()).trim())) {
                manualSubmitSeen = run.observeManualClick();
                if (manualSubmitSeen && !automaticSubmitIssued) {
                    trace(SubmitStep.WAIT_RESULT, "manual_click_event");
                    deadline = SystemClock.uptimeMillis() + 20_000;
                    save();
                }
            }
        } finally {
            if (source != null) source.recycle();
        }
    }

    private static void poll() {
        if (!active() || stoppedForReview || PickupFlow.active()) return;
        var service = DeliveryService.current;
        if (service == null || !service.isRunning() || !Activation.active(service)) {
            suspend("서비스 연결이 중단됐습니다. 실제 접수 여부를 확인하세요.");
            return;
        }
        var nodes = new ArrayList<android.view.accessibility.AccessibilityNodeInfo>();
        var root = service.getRootInActiveWindow();
        try {
            if (root != null && root.getPackageName() != null
                    && !DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                suspend(succeeded() ? "스마일 마스터로 돌아와 다음 양식을 확인하세요."
                        : "스마일 마스터를 벗어났습니다. 접수 결과를 확인한 뒤 재개하세요.");
                return;
            }
            if (root != null && root.getPackageName() != null) {
                Node tree = PickupInputTest.read(root, nodes, 0);
                if (awaitingUserOrResult()) {
                    Node confirm = PickupBatchForm.successButton(tree);
                    if (confirm != null && !manualSubmitSeen && !automaticSubmitIssued) {
                        uncorrelatedResult = true;
                        run.observeManualClick(); // Persist an unknown outcome, never arm another automatic click.
                        if (!save()) return;
                        suspend("접수 버튼 조작을 확인하지 못했습니다. 성공 팝업과 실제 접수 내역을 직접 확인하세요.");
                        return;
                    }
                    if (confirm != null && run.success()) {
                        trace(SubmitStep.SUCCESS, "verified_popup");
                        completedIds.add(current().id());
                        if (!save()) return;
                        try { PickupBatchHistory.append(service, current(), verifiedFare); }
                        catch (Exception unavailable) {
                            suspend("접수 성공은 기록됐지만 내역 저장에 실패했습니다. 중복 접수하지 말고 양식을 확인하세요.");
                            return;
                        }
                        reason = "접수 성공 · 다음 양식을 확인하는 중";
                        deadline = SystemClock.uptimeMillis() + 12_000;
                        PickupFlowOverlay.update();
                    } else if (confirm == null && searching() && !uncorrelatedResult) {
                        tryAutomaticSubmit(PickupFlow.personalForm(tree));
                    }
                }
                if (succeeded()) {
                    Node confirm = PickupBatchForm.successButton(tree);
                    if (confirm != null && !popupAcknowledged) {
                        popupAcknowledged = confirm.info.performAction(ACTION_CLICK.getId());
                        if (!popupAcknowledged) {
                            suspend("접수 성공은 기록됐습니다. 성공 팝업의 확인을 직접 누른 뒤 재개하세요.");
                            return;
                        }
                    } else if (confirm == null) {
                        var snapshot = PickupBatchForm.read(PickupFlow.personalForm(tree));
                        String[] expected = keepSender() ? submittedSender : null;
                        if (snapshot != null && snapshot.clean(expected)
                                && snapshot.senderSave().info.isChecked() == keepSender()) {
                            retained = expected;
                            if (!run.advance(true)) {
                                journal.clear();
                                finish();
                                return;
                            }
                            run.input();
                            if (save() && !PickupFlow.startBatch(null, current().draft()))
                                suspend("다음 건을 시작하지 못했습니다. 화면을 확인하세요.");
                            return;
                        }
                    }
                }
            }
        } catch (RuntimeException changed) {
            suspend("스마일 마스터 화면이 변경됐습니다. 접수 상태를 확인하세요.");
            return;
        } finally {
            for (var node : nodes) node.recycle();
            if (root != null) root.recycle();
        }
        if (searching() && SystemClock.uptimeMillis() - submitScrollStarted >= SUBMIT_SCROLL_TIMEOUT) {
            suspend("접수 양식 탐색 시간이 초과됐습니다.");
        } else if (!searching() && SystemClock.uptimeMillis() >= deadline) {
            suspend(succeeded() ? "접수 성공은 기록됐습니다. 다음 양식을 확인한 뒤 재개하세요."
                    : "접수 성공 여부가 불명확합니다. 재접수하지 말고 접수 내역을 확인하세요.");
        } else schedule();
    }

    private static void resetSubmitScroll() {
        submitScrollEpoch++;
        submitScrolls = 0;
        submitScrollStarted = submitScrollReady = 0;
        previousSubmitViewport = null;
        lastSubmitSwipe = false;
    }

    private static void findSubmitControls(Node form, String missing) {
        long now = SystemClock.uptimeMillis();
        if (submitScrollStarted == 0) submitScrollStarted = now;
        if (now - submitScrollStarted >= SUBMIT_SCROLL_TIMEOUT || submitScrolls >= MAX_SUBMIT_SCROLLS) {
            suspend(missing + " 화면을 확인한 뒤 재개하세요.");
            return;
        }
        if (form == null || now < submitScrollReady) return;
        var viewport = PickupBatchForm.submitViewport(form);
        if (viewport == null) return; // Never scroll an unidentified window or nested list.
        String position = PickupBatchForm.submitViewportSignature(viewport);
        boolean unchanged = position.equals(previousSubmitViewport);
        if (unchanged && lastSubmitSwipe) {
            suspend(missing + " 양식 스크롤이 더 진행되지 않습니다.");
            return;
        }
        previousSubmitViewport = position;
        submitScrolls++;
        reason = "입력 완료 100% · 개인택배접수 양식에서 접수 버튼을 찾는 중 (" + submitScrolls + ")";
        PickupFlowOverlay.update();
        boolean accepted = !unchanged && PickupScroll.forward(viewport);
        trace(SubmitStep.ACCESSIBILITY_SCROLL, accepted ? "accepted" : unchanged ? "no_movement" : "unavailable");
        lastSubmitSwipe = !accepted;
        if (lastSubmitSwipe) trace(SubmitStep.SWIPE, "scheduled");
        submitScrollReady = now + (lastSubmitSwipe ? 850 : 700);
        int epoch = submitScrollEpoch;
        if (lastSubmitSwipe && !PickupScroll.swipeUp(PickupScroll.bounds(viewport), viewport.info.getWindowId(), MAIN,
                () -> epoch == submitScrollEpoch && searching() && automatic && !stoppedForReview
                        && !automaticSubmitIssued && !manualSubmitSeen)) {
            suspend(missing + " 양식을 안전하게 스크롤할 수 없습니다.");
        }
    }

    private static void tryAutomaticSubmit(Node form) {
        if (submitStep == SubmitStep.INPUT_COMPLETE || submitStep == SubmitStep.PRE_SUBMIT_ERROR)
            trace(SubmitStep.FIND_CONTROLS, "");
        if (SystemClock.uptimeMillis() - submitScrollStarted >= SUBMIT_SCROLL_TIMEOUT) {
            suspend("접수 버튼 또는 개인정보 동의 상태를 제한 시간 안에 확인하지 못했습니다.");
            return;
        }
        if (SystemClock.uptimeMillis() < submitScrollReady) return;
        var snapshot = PickupBatchForm.read(form);
        if (snapshot == null) {
            trace(SubmitStep.FIND_CONTROLS, form == null ? "personal_form_missing" : "snapshot_missing");
            findSubmitControls(form, "접수 양식 또는 동의란을 확인하지 못했습니다.");
            return;
        }
        Node submit = PickupBatchForm.finalSubmit(form);
        Node consent = snapshot.consent();
        if (submit == null || (!consent.info.isChecked() && !PickupScroll.onScreen(consent, form))) {
            trace(SubmitStep.FIND_CONTROLS, submit == null ? "submit_not_actionable" : "consent_outside_viewport");
            findSubmitControls(form, submit == null ? "화면에서 접수 버튼을 찾지 못했습니다." : "화면에서 개인정보 동의란을 찾지 못했습니다.");
            return;
        }
        trace(SubmitStep.BUTTON_FOUND, "");
        trace(SubmitStep.FINAL_VERIFY, "");
        boolean unchanged = snapshot.controlsReady() && snapshot.senderSave().info.isChecked() == keepSender()
                && PickupFlow.verify(form, current().draft(), verifiedAddresses, false)
                && verifiedFare.equals(PickupBatchForm.displayedFare(form));
        if (!unchanged) {
            suspend("자동 접수 전 입력값이 변경됐습니다. 내용을 직접 확인해 주세요.");
            return;
        }
        if (consentDeadline == 0 || consent.info.isChecked())
            trace(SubmitStep.CONSENT_CHECK, consent.info.isChecked() ? "checked" : "unchecked");
        if (!consent.info.isChecked()) {
            if (consentDeadline != 0) {
                if (SystemClock.uptimeMillis() >= consentDeadline)
                    suspend("개인정보 동의 표시가 확인되지 않았습니다. 접수는 요청하지 않았습니다.");
                return;
            }
            if (!consent.info.isEnabled() || !consent.info.getActionList().contains(ACTION_CLICK)) {
                suspend("개인정보 동의란을 조작할 수 없습니다. 화면을 확인하세요.");
                return;
            }
            if (!run.claimAutomaticConsent(unchanged)) return;
            consentDeadline = SystemClock.uptimeMillis() + 3_000;
            boolean accepted = consent.info.performAction(ACTION_CLICK.getId());
            trace(SubmitStep.CONSENT_CLICK, accepted ? "accepted" : "rejected");
            if (!accepted)
                suspend("개인정보 동의 표시를 확인하지 못했습니다. 실제 접수 전에 화면을 확인하세요.");
            // Read a fresh form before submission. A click result does not prove the field was checked.
            return;
        }
        trace(SubmitStep.PREPARE, "persist_before_click");
        if (!run.claimAutomaticClick(consent.info.isChecked(), unchanged)) return;
        if (!save()) return;
        automaticSubmitIssued = true;
        reason = "자동 접수 요청 · 실제 성공 신호를 기다리는 중";
        deadline = SystemClock.uptimeMillis() + 20_000;
        PickupFlowOverlay.update();
        trace(SubmitStep.CLICK_COMMAND, "invoke");
        boolean accepted = submit.info.performAction(ACTION_CLICK.getId());
        trace(SubmitStep.WAIT_RESULT, accepted ? "click_return_true" : "click_return_false");
        if (!accepted)
            suspend("접수 버튼 동작 결과가 불명확합니다. 접수 내역을 확인하세요.");
    }

    private static void schedule() {
        MAIN.removeCallbacks(POLL);
        MAIN.postDelayed(POLL, 350);
    }

    static void togglePause() {
        if (PickupFlow.active() && !journalFailed) {
            if (PickupFlow.paused()) PickupFlow.resume();
            else PickupFlow.pause("현재 자동 입력을 일시정지했습니다.", false);
        } else if (stoppedForReview && succeeded() && !journalFailed) {
            stoppedForReview = false;
            deadline = SystemClock.uptimeMillis() + 12_000;
            schedule();
        } else if (awaitingUserOrResult() && !stoppedForReview) {
            suspend("접수 확인을 일시정지했습니다. 접수 여부를 확인하세요.");
        } else if (stoppedForReview && awaitingUserOrResult() && !journalFailed) {
            // A pre-submit search can resume. An issued or observed submission remains observe-only.
            stoppedForReview = false;
            resetSubmitScroll();
            if (searching()) submitScrollStarted = SystemClock.uptimeMillis();
            deadline = SystemClock.uptimeMillis() + 180_000;
            schedule();
        }
        PickupFlowOverlay.update();
    }

    static void suspend(String message) {
        if (searching()) trace(SubmitStep.PRE_SUBMIT_ERROR, submitStep == null ? "unknown" : submitStep.name());
        else if (waiting()) trace(SubmitStep.UNCERTAIN, submitStep == null ? "unknown" : submitStep.name());
        stoppedForReview = true;
        submitScrollEpoch++;
        reason = searching() ? "접수 버튼을 누르지 않았습니다. " + message : message;
        MAIN.removeCallbacks(POLL);
        PickupFlowOverlay.update();
    }

    static boolean maySkip() {
        return active() && !journalFailed && PickupFlow.active() && PickupFlow.paused()
                && run.stage() == PickupBatchRunState.Stage.INPUT;
    }

    static void skip() {
        if (!maySkip()) return;
        var service = DeliveryService.current;
        if (service == null || !service.isRunning() || !Activation.active(service)) return;
        var root = service.getRootInActiveWindow();
        if (root == null) return;
        var nodes = new ArrayList<android.view.accessibility.AccessibilityNodeInfo>();
        try {
            if (root.getPackageName() == null || !DeliveryService.MALPS.contentEquals(root.getPackageName())) return;
            Node tree = PickupInputTest.read(root, nodes, 0);
            var form = PickupBatchForm.read(PickupFlow.personalForm(tree));
            if (PickupBatchForm.successButton(tree) != null || form == null || !form.clean(retained)) {
                PickupFlow.pause("입력이 시작됐거나 양식 상태를 확인할 수 없습니다. 안전하게 비운 후 다시 확인하세요.", false);
                return;
            }
            Entry skipped = current();
            boolean more = run.skipInput(true);
            PickupFlow.endBatchInput();
            if (!save()) return;
            if (!more) {
                journal.clear();
                finish();
                return;
            }
            if (!sameSender(skipped, current())) retained = null;
            run.input();
            if (save() && !PickupFlow.startBatch(null, current().draft())) suspend("다음 건 입력을 시작하지 못했습니다.");
        } catch (RuntimeException unavailable) {
            suspend("양식 상태를 읽지 못했습니다.");
        } finally {
            for (var node : nodes) node.recycle();
            root.recycle();
        }
    }

    static void stop() {
        if (!active()) return;
        run.stop();
        if (run.stage() == PickupBatchRunState.Stage.UNCERTAIN) completedIds.add(current().id());
        save();
        if (PickupFlow.active()) PickupFlow.endBatchInput();
        finish();
    }

    private static void finish() {
        int count = run.count(PickupBatchRunState.Stage.SUCCESS);
        var service = DeliveryService.current;
        if (service != null) android.widget.Toast.makeText(service, "다건 접수 성공 " + count + "건",
                android.widget.Toast.LENGTH_LONG).show();
        MAIN.removeCallbacks(POLL);
        run = null;
        entries = List.of();
        retained = submittedSender = verifiedAddresses = null;
        verifiedFare = null;
        PickupFlowOverlay.hide();
    }

    private static boolean save() {
        var data = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            String id = entries.get(i).id();
            seen.put(id, run.recorded(i));
            data.append(id).append(' ').append(run.recorded(i)).append('\n');
        }
        try {
            journal.write(data.toString());
            return true;
        } catch (Exception failure) {
            journalFailed = true;
            if (PickupFlow.active()) PickupFlow.pause("접수 상태를 저장할 수 없습니다.");
            suspend("접수 상태를 저장할 수 없습니다. 실제 접수 여부를 확인하세요.");
            return false;
        }
    }

    private PickupBatchFlow() {}
}
