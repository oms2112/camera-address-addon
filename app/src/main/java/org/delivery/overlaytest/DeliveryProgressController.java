package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.graphics.Path;
import android.os.Build;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only adapter for Smiles Master's already active accessibility window. */
final class DeliveryProgressController {
    private final DeliveryService service;
    private final DeliveryProgressBanner banner;
    private final DeliveryProgressStore store;
    private final DeliveryProgress.Watch watch = new DeliveryProgress.Watch();
    private final DeliveryProgress.ServerDeliveryWatch serverWatch = new DeliveryProgress.ServerDeliveryWatch();
    private boolean serverWatchFollowup;
    private final DeliveryProgress.PhotoCompletionWatch photoCompletion = new DeliveryProgress.PhotoCompletionWatch();
    private final Runnable serverResultRead = this::resampleServerResult;
    private final DeliveryProgress.AddedParcelWatch addedParcelWatch = new DeliveryProgress.AddedParcelWatch();
    private final DeliveryProgress.FollowupScanWatch followupScanWatch = new DeliveryProgress.FollowupScanWatch();
    private final DeliveryProgress.ScanLoadWatch scanLoadWatch = new DeliveryProgress.ScanLoadWatch();
    private long lastScanAt;
    private long lastServerToastEvent = -1;
    private boolean awaitingDefaultFilter;
    private long filterChangedAt = -1;
    private boolean pendingLedgerSave;
    private final DeliveryCardDiagnostic.CompletionLog completionDiagnostics = new DeliveryCardDiagnostic.CompletionLog();
    private DeliveryProgressReader.Box ordinaryCardBand;
    private int ordinaryHeaderBottom = -1;
    private DeliveryProgressReader.FilterControl ordinaryFilter;
    private LocalDate date;
    private int currentWindow = -1;
    private long sampledAt = -1;
    private boolean deliveryPage;
    private boolean administratorForeground;
    private final DeliveryProgressReader.ReportWatch reportWatch = new DeliveryProgressReader.ReportWatch();
    private DeliveryZoneSweep sweep;
    private DeliveryZoneSweep.Result lastRefresh;
    private boolean lastRefreshManual;
    private final Map<String,DeliveryCardDiagnostic.ZoneLabel> manualLabels = new LinkedHashMap<>();
    /** Every label read today in this process, so a kept manual result still names its zones. */
    private final Map<String,DeliveryCardDiagnostic.ZoneLabel> seenLabels = new LinkedHashMap<>();
    private final Map<String,String> sweepNames = new LinkedHashMap<>();
    private java.util.Set<String> lastVisibleZoneKeys = java.util.Set.of();
    private Map<String,DeliveryProgressText.ZoneRow> lastReviewRows = Map.of();
    private final Set<String> manualVerifiedAbsent = new HashSet<>();
    private String lastFrontDiagnostic = "";
    private boolean lastReviewAllowed;
    private Map<String,DeliveryCardDiagnostic.ZoneLabel> finishedManualLabels = Map.of();
    private DeliveryZoneSweep.Result finishedManualDiagnostic;
    private DeliveryManualZoneScan manualScan;
    private LocalDate manualDay;
    private long manualStartUntil;
    private boolean manualEndRequested, manualEntireRequested;
    private final Runnable manualTimeout = this::finishManualScan;
    private DeliveryZoneSweep.Frame pendingFrame;
    private DeliverySwipeProbe.Snapshot pendingGeometry;
    private long pendingGeometrySince;
    private long pendingSince, nextFrameAt, deadline, requestedUntil, lastStripMotionAt;
    private int diagnosticWindow = -1;
    private long diagnosticUntil;
    private boolean detailedDiagnostic;
    private final ArrayList<View> touchGuards = new ArrayList<>();
    private DeliveryZoneSweep.MotionTrace motionTrace;
    private PendingMove pendingMove;
    private boolean gesturePending;
    /** Set once a quick flick moved this sweep's strip, so later moves skip the slow drag that did not. */
    private boolean sweepFling;
    /** Finger travel of the last card swipe, to tell a strip that stopped at its end from a free one. */
    private int lastSwipeTravel;
    private int scrollX = -1, maxScrollX = -1;
    private DeliveryProgressReader.Box scrollBand;
    private final java.util.Set<GeometryAttempt> geometryRetries = new java.util.HashSet<>();
    private record GeometryAttempt(DeliveryZoneSweep.Move direction, List<String> order) {}
    private DeliverySwipeProbe.Trial manualProbe;
    private DeliveryWindowReadAudit.Frame lastWindowRead;
    private DeliveryWindowReadAudit.PassiveComparison.Read lastAutomaticRead;
    private DeliveryWindowReadAudit.PassiveComparison passiveComparison;
    private final Runnable endPassiveComparison = () -> {
        if (passiveComparison != null) passiveComparison.finish();
    };
    private long manualPrepareUntil, manualCaptureUntil, manualLastEvent, manualStableSince;
    private DeliverySwipeProbe.Snapshot manualLastFrame;
    private record PendingMove(DeliveryZoneSweep.Move direction, List<String> before, boolean swipe, boolean requested,
                               DeliveryZoneSweep.MotionTrace.Step step, boolean fling) {}
    private static final long SWEEP_LIMIT_MS = 32_000, EMPTY_LIMIT_MS = 2_800;
    /** The drag moves about 1 px/ms; the flick crosses the row several times faster than paging needs. */
    private static final long DRAG_MS = 390, FLING_MS = 180;
    /** A strip that stopped short with its end in view needs no full POST_MOVE_LIMIT_MS wait. */
    private static final long SHORT_END_MS = 1_400;
    /** Remembered across 갱신: this phone's card strip moves only on a flick, not a slow drag. */
    private static final String SWEEP_FLING = "delivery_sweep_fling";
    private boolean flingRemembered;
    /** Reads the whole card row in place at the start of a sweep; null once the sweep has to swipe. */
    private DeliveryCardRow wholeRow;
    private final DeliveryCardRow.Vanish rowVanish = new DeliveryCardRow.Vanish();
    /** Zones left in the last whole-row reading, those beside the screen included. */
    private Set<String> rowKeys = Set.of();
    private final Runnable expireSweep = () -> finishSweep(true,"전체 갱신 제한 시간");

    DeliveryProgressController(DeliveryService service) {
        this.service = service;
        store = DeliveryProgressStore.get(service);
        banner = new DeliveryProgressBanner(service, this::requestRefresh, this::userInteracted,
                () -> requestCardDiagnostic(false), () -> requestCardDiagnostic(true),
                this::prepareManualProbe, this::manualAction, this::resolveReview, this::hideCompletedBanner,
                this::pauseState, this::togglePause);
    }

    /** 일시정지 lives in the banner menu: breaks are left out of the average speed. */
    private DeliveryProgressDashboard.Action pauseState() {
        return DeliveryProgressDashboard.today(true,store.today(System.currentTimeMillis())).action();
    }

    private void togglePause() {
        long now = System.currentTimeMillis();
        var day = store.today(now);
        var action = DeliveryProgressDashboard.today(true,day).action();
        if (action == DeliveryProgressDashboard.Action.PAUSE && day.pause(now)
                || action == DeliveryProgressDashboard.Action.RESUME && day.resume(now)) {
            store.save(day);
            android.widget.Toast.makeText(service,day.paused() ? "휴식 시작 · 평균 속도에서 빼요" : "배송 재개",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void announceAutoResume() {
        completionDiagnostic("일시정지 중 배송 확인 · 자동 재개");
        Toast.makeText(service,"배송이 확인돼 자동으로 재개했어요",Toast.LENGTH_SHORT).show();
    }

    private boolean hideCompletedBanner() {
        boolean requested = DeliveryProgressStore.hideCompletedBanner(AddonState.preferences(service));
        if (!requested) return false;
        long now = System.currentTimeMillis();
        return DeliveryProgressText.hideCompletedBanner(requested,store.today(now),now);
    }

    private void resolveReview(LocalDate offeredDate,String key,int count,boolean additional,boolean delivered) {
        long now = System.currentTimeMillis();
        boolean missing = !lastVisibleZoneKeys.contains(key);
        var offered = lastReviewRows.get(key);
        if (!deliveryPage || !lastReviewAllowed || offered == null || offered.reviewCount() != count
                || (offered.additionalReview() > 0) != additional || !delivered && !offered.canConfirm()
                || sweep != null || manualScan != null || requestedUntil != 0
                || manualStartUntil != 0 || !additional && !missing || !DeliveryProgress.date(now).equals(offeredDate)) {
            Toast.makeText(service,"구역 상태가 바뀌었어요. 목록을 다시 확인해 주세요.",Toast.LENGTH_SHORT).show();
            service.requestDeliveryRead();
            return;
        }
        var before = store.today(now).metrics(now,false);
        boolean stored = additional ? store.resolveAdditional(offeredDate,key,count,missing,delivered,now)
                : store.resolveLastZone(offeredDate,key,count,delivered,now);
        if (!stored) {
            Toast.makeText(service,store.saveError() ? "저장하지 못했어요. 다시 시도해 주세요."
                    : "이미 처리했거나 수량이 바뀌었어요.",Toast.LENGTH_SHORT).show();
            return;
        }
        var saved = store.today(now);
        var after = saved.metrics(now,false);
        lastReviewAllowed = false;
        completionDiagnostic((delivered ? "기사 확인 · 배송 완료 " + DeliveryProgressText.orders(count) : "기사 확인 · 오스캔·취소 · 잔여만 제거")
                + " · 누계 " + before.completed() + "→" + after.completed() + "건"
                + " · 마지막 " + DeliveryProgressText.time(before.last()) + "→" + DeliveryProgressText.time(after.last()));
        lastRefresh = additional ? null : saved.currentSweep(saved.sweepSnapshot());
        if (!additional && delivered && lastRefreshManual) finishedManualDiagnostic = lastRefresh;
        if (additional) {
            resetServerWatch();
            clearPhotoCompletion("기사 확인 저장");
        }
        if (delivered) Toast.makeText(service,"기사 확인으로 완료 " + DeliveryProgressText.orders(count) + "을 기록했어요.",Toast.LENGTH_SHORT).show();
        sampledAt = -1;
        service.requestDeliveryRead();
    }

    private void showTracked(DeliveryProgressText.Banner text,DeliveryProgress.Day day,
                             DeliveryProgressReader.Reading reading,DeliveryProgressReader.Box viewport,
                             Map<String,DeliveryProgress.Zone> counted,boolean entire,boolean current,
                             Map<String,DeliveryProgress.Zone> observed,boolean readable,String selected,long now) {
        showTracked(text,day,reading,viewport,counted,entire,current,observed,readable,selected,false,now);
    }

    private void showTracked(DeliveryProgressText.Banner text,DeliveryProgress.Day day,
                             DeliveryProgressReader.Reading reading,DeliveryProgressReader.Box viewport,
                             Map<String,DeliveryProgress.Zone> counted,boolean entire,boolean current,
                             Map<String,DeliveryProgress.Zone> observed,boolean readable,String selected,
                             boolean wholeRowForReview,long now) {
        lastReviewAllowed = readable;
        var clippedKeys = new java.util.HashSet<String>();
        for (var card : reading.clippedCards()) {
            String key = store.token(day.date,card.name(),card.schedule());
            if (key != null) {
                clippedKeys.add(key);
                clippedKeys.add(day.canonicalZoneKey(key));
            }
        }
        // A card read beside the screen is still listed: its last parcel is not missing.
        clippedKeys.addAll(rowKeys);
        var present = new java.util.HashSet<>(observed.keySet());
        present.addAll(clippedKeys);
        lastVisibleZoneKeys = java.util.Set.copyOf(present);
        manualVerifiedAbsent.removeAll(present);
        var scope = new DeliveryProgressText.ReviewScope(wholeRowForReview,manualVerifiedAbsent);
        var overview = DeliveryProgressText.overview(day,counted,entire,current,observed,readable,selected,clippedKeys,scope,now);
        var reviewRows = new LinkedHashMap<String,DeliveryProgressText.ZoneRow>();
        if (overview != null) for (var row : overview.rows()) if (row.hasReviewAction()) reviewRows.put(row.key(),row);
        lastReviewRows = reviewRows;
        banner.show(text,viewport,reading.headerBottom(),reading.controlsTop(),overview);
        deliveryShownAt = SystemClock.elapsedRealtime();
    }

    void requestRefresh() {
        if (sweep != null || manualScan != null || manualStartUntil != 0) return;
        manualVerifiedAbsent.clear();
        clearPhotoCompletion("수동 갱신 시작");
        followupScanWatch.reset();
        resetServerWatch();


        requestedUntil = SystemClock.elapsedRealtime() + 5_000;
        service.requestDeliveryRead();
    }

    void cancelRequestedRefresh() { requestedUntil = manualStartUntil = 0; }

    private void manualAction(boolean confirmEntire) {
        if (!deliveryPage || sweep != null) return;
        resetServerWatch();
        clearPhotoCompletion("수동 훑기 조작");
        followupScanWatch.reset();


        if (manualScan != null) {
            if (manualEndRequested) return;
            manualEndRequested = true;
            manualEntireRequested = confirmEntire;
            service.cancelDeliveryTimeout(manualTimeout);
            service.postDeliveryTimeout(manualTimeout,1_500);
        } else {
            manualVerifiedAbsent.clear();
            requestedUntil = 0;
            manualStartUntil = SystemClock.elapsedRealtime()+3_000;
        }
        service.requestDeliveryRead();
    }

    private void finishManualScan() {
        finishManualScan(false,false);
    }

    private void finishManualScan(boolean settled,boolean defaultFilter) {
        if (manualScan == null) return;
        var result = manualScan.result();
        var sourceDay = manualDay;
        boolean requestedEntire = manualEntireRequested;
        manualScan = null;
        manualDay = null;
        manualEndRequested = false;
        manualEntireRequested = false;
        manualStartUntil = 0;
        service.cancelDeliveryTimeout(manualTimeout);
        banner.setManualBrowsing(false);
        watch.suspend();
        if (!result.zones().isEmpty() && sourceDay != null) {
            long now = System.currentTimeMillis();
            var day = store.today(now);
            if (sourceDay.equals(day.date)) {
                var names = new LinkedHashMap<String,String>();
                manualLabels.forEach((key,label) -> names.put(key,label.name()));
                boolean confirmed = requestedEntire && settled && deliveryPage && !awaitingDefaultFilter
                        && store.confirmManualCoverage(day,result,names,now);
                if (confirmed) {
                    var saved = store.today(now);
                    lastRefresh = saved.currentSweep(saved.sweepSnapshot());
                    completionDiagnostic("기사 확인 · 전체 구역 확정 · 배송 완료 건수 변경 없음");
                } else {
                    lastRefresh = result;
                    saveSweep(day,result,true,names,now);
                }
                if (defaultFilter && settled && !awaitingDefaultFilter && (confirmed || result.entire())) {
                    manualVerifiedAbsent.clear();
                    manualVerifiedAbsent.addAll(day.zoneNames().keySet());
                    manualVerifiedAbsent.removeAll(result.zones().keySet());
                }
                lastRefreshManual = true;
                if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                    finishedManualDiagnostic = confirmed ? lastRefresh : result;
                    var labels = new LinkedHashMap<>(finishedManualLabels);
                    labels.putAll(manualLabels);
                    labels.keySet().retainAll(finishedManualDiagnostic.zones().keySet());
                    finishedManualLabels = Map.copyOf(labels);
                }
                if (requestedEntire && !confirmed && !result.entire() && deliveryPage) {
                    completionDiagnostic("기사 확인 · 전체 확정 보류 · 읽은 구역 저장");
                    Toast.makeText(service,"전체 구역을 확정하지 못해 읽은 구역만 저장했어요.",Toast.LENGTH_SHORT).show();
                }
            }
        }
        manualLabels.clear();
        service.requestDeliveryRead();
    }

    void userInteracted() {
        finishSweep(false,"사용자 터치로 중단");
    }

    void onDeliveryClick(AccessibilityEvent event) {
        if (event.getWindowId() == currentWindow) {
            if (event.getText().stream().anyMatch(DeliveryProgress.ServerDeliveryWatch::backControl)
                    || DeliveryProgress.ServerDeliveryWatch.backControl(event.getContentDescription())) {
                if (!serverWatchFollowup) resetServerWatch();
                clearPhotoCompletion("뒤로가기 조작");
            }
            else if (event.getText().stream().anyMatch(DeliveryProgress.ServerDeliveryWatch::cancellationControl)
                    || DeliveryProgress.ServerDeliveryWatch.cancellationControl(event.getContentDescription())) {
                serverWatch.clearNotice();
                clearPhotoCompletion("취소 또는 삭제 조작");
            }
        }
        if (event.getWindowId() == currentWindow && isDeliveryFilterEvent(event)) {
            lastReviewAllowed = false;
            manualVerifiedAbsent.clear();
            clearPhotoCompletion("필터 조작");
            followupScanWatch.reset();
            awaitingDefaultFilter = true;
            filterChangedAt = SystemClock.elapsedRealtime();
            watch.interruptLastCard(true);
            resetServerWatch();
        }
        if (ordinaryCardBand != null && event.getWindowId() == currentWindow) {
            var bounds = eventSourceBounds(event);
            if (DeliverySwipeProbe.source(ordinaryCardBand,bounds,bounds != null) == DeliverySwipeProbe.Source.STRIP) {
                resetServerWatch();
                clearPhotoCompletion("구역 카드 선택");
                followupScanWatch.reset();
            }
        }
        manualStartUntil = 0;
        finishManualScan();
        if (passiveComparison != null) passiveComparison.interrupt("기사앱 클릭 감지",SystemClock.elapsedRealtime());
        finishSweep(false,"기사앱 클릭 이벤트로 중단 · 입력 주체 미확인");
    }

    void onDeliverySelection(AccessibilityEvent event) {
        if (event.getWindowId() == currentWindow && isDeliveryFilterEvent(event)) {
            lastReviewAllowed = false;
            manualVerifiedAbsent.clear();
            clearPhotoCompletion("필터 선택");
            followupScanWatch.reset();
            awaitingDefaultFilter = true;
            filterChangedAt = SystemClock.elapsedRealtime();
            watch.interruptLastCard(true);
            resetServerWatch();
        }
    }

    void onServerToast(AccessibilityEvent event) {
        CharSequence source = event.getClassName();
        long eventTime = event.getEventTime();
        if (eventTime <= lastServerToastEvent
                || SystemClock.uptimeMillis()-eventTime > 3_000 || source == null || !"android.widget.Toast".contentEquals(source)) return;
        var notice = DeliveryProgress.ServerDeliveryWatch.notice(event.getText());
        if (notice == null) {
            long now = System.currentTimeMillis();
            if (!DeliveryProgress.FollowupScanWatch.scanSucceeded(event.getText())
                    || !DeliveryProgress.date(now).equals(date) || awaitingDefaultFilter
                    || sweep != null || manualScan != null) return;
            lastServerToastEvent = eventTime;
            if (store.today(now).followupMode()) followupScanWatch.scanned(SystemClock.elapsedRealtime());
            scanLoadWatch.scanned(SystemClock.elapsedRealtime());
            lastScanAt = now;
            completionDiagnostic("스캔 성공 알림 수신 · 새 물량 확인 대기");
            service.requestDeliveryRead();
            return;
        }
        lastServerToastEvent = eventTime;
        followupScanWatch.reset();
        if (notice == DeliveryProgress.ServerDeliveryWatch.Notice.SCAN_CANCELLED) lastScanAt = 0;
        if (notice == DeliveryProgress.ServerDeliveryWatch.Notice.SENT) rowVanish.sent(SystemClock.elapsedRealtime());
        else rowVanish.reset();
        String diagnostic = notice == DeliveryProgress.ServerDeliveryWatch.Notice.SCAN_CANCELLED
                ? "스마일마스터 스캔정보 취소 알림 수신" : "스마일마스터 서버 전송 성공 알림 수신";
        if (DeliveryProgress.date(System.currentTimeMillis()).equals(date)
                && photoCompletion.received(notice,SystemClock.elapsedRealtime())) {
            completionDiagnostic(diagnostic + " · 사진/서명 전 구역과 연결 · 목록 복귀 확인 대기");
            if (deliveryPage) {
                sampledAt = -1;
                service.requestDeliveryRead();
            }
            return;
        }
        boolean followupCancellation = serverWatchFollowup && DeliveryProgress.date(System.currentTimeMillis()).equals(date)
                && notice == DeliveryProgress.ServerDeliveryWatch.Notice.SCAN_CANCELLED;
        if ((!deliveryPage && !followupCancellation) || awaitingDefaultFilter || sweep != null || manualScan != null) {
            completionDiagnostic(diagnostic + " · 배달완료 화면 또는 필터 상태 미확인");
            return;
        }
        boolean linked = serverWatch.received(notice,SystemClock.elapsedRealtime());
        completionDiagnostic(diagnostic + (linked ? " · 이전 카드 판독에 연결" : " · 이전 카드 판독에 연결 못함"));
        if (linked) {
            sampledAt = -1;
            scheduleServerRead(DeliveryProgress.ServerDeliveryWatch.RESULT_SETTLE_MS);
        }
        service.requestDeliveryRead();
    }

    private boolean photoKeptAway;

    void onPhotoSignScreen() {
        photoKeptAway = false;
        if (awaitingDefaultFilter || sweep != null || manualScan != null
                || !DeliveryProgress.date(System.currentTimeMillis()).equals(date)) return;
        followupScanWatch.reset();
        long uptime = SystemClock.elapsedRealtime();
        String baseline = photoCompletion.baselineStatus(uptime);
        if (photoCompletion.photoOpened(uptime)) {
            completionDiagnostic("사진/서명 열림 · 이전 구역 판독 유지");
        } else if (!photoCompletion.active(uptime)) {
            completionDiagnostic("사진/서명 열림 · 직전의 안정된 구역 판독 미확인 · " + baseline);
        }
    }

    void clearPhotoCompletion(String reason) {
        if (photoCompletion.active(SystemClock.elapsedRealtime()))
            completionDiagnostic("사진/서명 연결 해제 · " + reason);
        photoCompletion.reset();
    }

    /** Camera, gallery or navigation apps can come between 사진/서명 and the list. The server watch stops,
     * but a photo submission keeps its baseline until its own time limits; only its card vanishing can count. */
    void otherAppForeground() {
        long uptime = SystemClock.elapsedRealtime();
        if (!photoCompletion.active(uptime)) {
            stopResultTracking("다른 앱의 화면 확인");
            return;
        }
        resetServerWatch();
        followupScanWatch.reset();
        if (!photoKeptAway) completionDiagnostic("다른 앱 화면 · 사진/서명 " + (photoCompletion.awaitingReturn(uptime)
                ? "전송 확인 유지 · 목록 복귀 시 카드 확인" : "판독 유지"));
        photoKeptAway = true;
    }

    void stopResultTracking(String reason) {
        resetServerWatch();
        clearPhotoCompletion(reason);
        followupScanWatch.reset();
    }

    private void resetServerWatch() {
        serverWatch.reset();
        serverWatchFollowup = false;
    }

    private void scheduleServerRead(long delay) {
        service.cancelDeliveryTimeout(serverResultRead);
        service.postDeliveryTimeout(serverResultRead,Math.max(300,delay)+40);
    }

    private void resampleServerResult() {
        if (!deliveryPage || sweep != null || manualScan != null || awaitingDefaultFilter) return;
        sampledAt = -1;
        service.requestDeliveryRead();
    }

    private boolean isDeliveryFilterEvent(AccessibilityEvent event) {
        if (ordinaryFilter != null) return ordinaryFilter.containsEvent(eventSourceBounds(event));
        if (ordinaryCardBand == null || ordinaryHeaderBottom < 0) return false;
        var bounds = eventSourceBounds(event);
        return bounds != null && bounds.height() > 0
                && bounds.top() >= ordinaryCardBand.bottom() && bounds.top() < ordinaryHeaderBottom
                && bounds.left()+bounds.width()/2 < ordinaryCardBand.left()+ordinaryCardBand.width()/2
                && bounds.bottom() <= ordinaryHeaderBottom + Math.max(8,bounds.height()/3);
    }

    private DeliveryProgressReader.Box eventSourceBounds(AccessibilityEvent event) {
        AccessibilityNodeInfo source = null;
        try {
            source = event.getSource();
            if (source == null) return null;
            if (source.getWindowId() != currentWindow || source.getPackageName() == null
                    || !DeliveryService.MALPS.contentEquals(source.getPackageName())) return null;
            var rect = new Rect();
            source.getBoundsInScreen(rect);
            return new DeliveryProgressReader.Box(rect.left,rect.top,rect.right,rect.bottom);
        } catch (RuntimeException unavailable) {
            return null;
        } finally { if (source != null) source.recycle(); }
    }

    private void requestCardDiagnostic(boolean includeMotionTrace) {
        if (!"parser-staging".equals(BuildConfig.PARSER_RULES_REF) || !deliveryPage || sweep != null) return;
        diagnosticWindow = currentWindow;
        diagnosticUntil = SystemClock.elapsedRealtime() + 4_000;
        detailedDiagnostic = includeMotionTrace;
        service.requestDeliveryRead();
    }

    private void prepareManualProbe() {
        if (!"parser-staging".equals(BuildConfig.PARSER_RULES_REF) || !deliveryPage || sweep != null || manualScan != null) return;
        manualPrepareUntil = SystemClock.elapsedRealtime()+2_500;
        manualCaptureUntil = 0;
        manualProbe = null;
        service.requestDeliveryRead();
    }

    private int geometryTolerance() {
        return Math.max(4,Math.round(service.getResources().getDisplayMetrics().density*3));
    }

    private static DeliverySwipeProbe.Snapshot geometry(DeliveryProgressReader.Box band,
            List<DeliveryProgressReader.Card> cards, java.util.Collection<String> keys) {
        var spots = new ArrayList<DeliverySwipeProbe.Spot>();
        var ids = keys.iterator();
        for (var card : cards) if (ids.hasNext()) spots.add(new DeliverySwipeProbe.Spot(ids.next(),card.box()));
        return new DeliverySwipeProbe.Snapshot(band,spots);
    }

    private void observeManualProbe(DeliverySwipeProbe.Snapshot frame,long uptime) {
        if (manualCaptureUntil != 0 && uptime > manualCaptureUntil) manualCaptureUntil = 0;
        if (manualPrepareUntil != 0 && uptime > manualPrepareUntil) {
            manualPrepareUntil = 0;
            Toast.makeText(service,"비교할 상단 카드 줄을 읽지 못했어요.",Toast.LENGTH_SHORT).show();
        }
        if (frame.band() == null || frame.spots().isEmpty()) return;
        if (manualPrepareUntil != 0) {
            manualPrepareUntil = 0;
            manualProbe = new DeliverySwipeProbe.Trial(frame);
            manualCaptureUntil = uptime+15_000;
            manualLastEvent = uptime;
            manualStableSince = uptime;
            manualLastFrame = frame;
            Toast.makeText(service,"상단 카드 줄을 손으로 한 번 밀어 주세요.",Toast.LENGTH_SHORT).show();
            return;
        }
        if (manualProbe == null || manualCaptureUntil == 0) return;
        if (!DeliverySwipeProbe.sameGeometry(manualLastFrame,frame,2)) {
            manualStableSince = uptime;
            manualLastFrame = frame;
        }
        manualProbe.observe(frame);
        Integer dx = DeliverySwipeProbe.shift(manualProbe.before(),frame,geometryTolerance());
        if ((!manualProbe.before().keys().equals(frame.keys()) || dx != null && Math.abs(dx) >= geometryTolerance()*2)
                && uptime-Math.max(manualStableSince,manualLastEvent) >= DeliveryZoneSweep.QUIET_MS)
            manualCaptureUntil = 0;
    }

    void leave(int windowId) {
        deliveryHidden(windowId);
        currentWindow = -1;
        sampledAt = -1;
        reportWatch.reset();
    }

    void disable() {


        clearVisit();
        resetServerWatch();
        followupScanWatch.reset();
        photoCompletion.reset();
        currentWindow = -1;
        sampledAt = -1;
        reportWatch.reset();
        banner.leaveScreen();
    }

    void historyDeleted() {
        // Do not finish an in-flight scan with observations taken before the deletion.
        manualScan = null;
        manualDay = null;
        manualLabels.clear();
        manualEndRequested = false;
        manualEntireRequested = false;
        service.cancelDeliveryTimeout(manualTimeout);
        banner.setManualBrowsing(false);
        lastRefresh = null;
        lastRefreshManual = false;
        finishedManualDiagnostic = null;
        finishedManualLabels = Map.of();
        sweepNames.clear();
        completionDiagnostics.clear();
        disable();
        service.requestDeliveryRead();
    }

    void rootUnavailable() {
        if (deliveryPage) {
            if (sweep != null) finishSweep(false,"배달완료 창 임시 미확인");
            if (manualScan != null) finishManualScan();
            lastReviewAllowed = false;
            watch.rootUnavailable(SystemClock.elapsedRealtime());
            completionDiagnostic("배달완료 창 일시 미확인 · 저장된 같은 구역 기준 유지");
        }
        showOutside();
    }

    /** A read of the same driver window that misses the 배달완료 heading, as while its list scrolls.
     * Keep the banner in place briefly; switch to the outside banner only if the screen is not confirmed again. */
    private void deliveryHidden() {
        boolean shown = banner.showsDelivery();
        clearVisit();
        // Every later read of the other page lands here again (the home refreshes several times a
        // second): keep the grace already running, or it restarts forever and the banner never hides.
        // If the timer was dropped, a read past the grace hides the banner itself.
        long uptime = SystemClock.elapsedRealtime();
        if (outsideSince >= 0) {
            if (uptime - outsideSince >= OUTSIDE_GRACE_MS) confirmOutside();
            return;
        }
        if (shown) {
            outsideSince = uptime;
            service.postDeliveryTimeout(confirmOutside,OUTSIDE_GRACE_MS);
        } else showOutside(currentWindow);
    }

    private long outsideSince = -1;

    private static final long OUTSIDE_GRACE_MS = 1_200;
    private long deliveryShownAt = Long.MIN_VALUE / 2;
    private long headingSeenAt = Long.MIN_VALUE / 2;
    private final Runnable recheck = this::requestRead;

    private void requestRead() { service.requestDeliveryRead(); }

    private void scheduleRecheck(long delay) {
        service.cancelDeliveryTimeout(recheck);
        service.postDeliveryTimeout(recheck,Math.max(20,delay));
    }
    private final Runnable confirmOutside = this::confirmOutside;

    private void confirmOutside() {
        service.cancelDeliveryTimeout(confirmOutside);
        outsideSince = -1;
        PickupCompletionProbe.note("배송 배너 · 유예 끝 " + (deliveryPage ? "배달완료 재확인 · 유지" : "숨김 처리"));
        if (!deliveryPage) showOutside(currentWindow);
    }

    private void deliveryHidden(int windowId) {
        service.cancelDeliveryTimeout(confirmOutside);
        outsideSince = -1;
        clearVisit();
        showOutside(windowId);
    }

    private void showOutside() {
        showOutside(-1);
    }

    private void showOutside(int windowId) {
        if (administratorForeground) return;
        if (DeliveryProgressStore.deliveryScreenOnly(AddonState.preferences(service))) {
            PickupCompletionProbe.note("배송 배너 · 배달완료 화면 밖 · 숨김");
            banner.leaveScreen();
            return;
        }
        long now = System.currentTimeMillis();
        var day = store.today(now);
        banner.showOutside(day.lastBannerRemaining(),DeliveryProgressText.lastConfirmedOverview(day,now),viewport(),windowId);
    }

    void setAdministratorForeground(boolean foreground) {
        if (administratorForeground == foreground) return;
        administratorForeground = foreground;
        if (foreground) banner.leaveScreen();
    }

    boolean isAdministratorForeground() { return administratorForeground; }

    void updateBannerAppearance() {
        if (banner.isOutside() && DeliveryProgressStore.deliveryScreenOnly(AddonState.preferences(service))) banner.leaveScreen();
        else banner.updateAppearance();
    }

    private void clearVisit() {
        // Reads stop while the list sits still, so the last stable reading may be older than the photo handoff window.
        // Hand it over as the screen is left, before the server watch is cleared: opening 사진/서명 next can link to it.
        if (deliveryPage) {
            long uptime = SystemClock.elapsedRealtime();
            if (photoCompletion.awaitingReturn(uptime)) {
                completionDiagnostic("사진/서명 전송 후 목록 이탈 · " + photoCompletion.returnStatus() + " · 다음 목록에서 다시 확인");
                photoCompletion.left(uptime);
            }
            photoKeptAway = false;
            photoCompletion.remember(serverWatch.lastSettled(),uptime);
        }
        if (!serverWatchFollowup) resetServerWatch();
        service.cancelDeliveryTimeout(serverResultRead);
        addedParcelWatch.reset();
        lastReviewAllowed = false;
        lastReviewRows = Map.of();
        manualVerifiedAbsent.clear();
        lastFrontDiagnostic = "";
        lastVisibleZoneKeys = java.util.Set.of();
        if (watch.hasBaseline()) completionDiagnostic("배달완료 화면 밖 · 수량 판독만 중지 · 저장된 구역 기준 유지");
        ordinaryCardBand = null;
        ordinaryHeaderBottom = -1;
        ordinaryFilter = null;
        manualStartUntil = 0;
        finishManualScan();
        if (passiveComparison != null) passiveComparison.interrupt("배달완료 화면 이탈",SystemClock.elapsedRealtime());
        manualPrepareUntil = manualCaptureUntil = 0;
        lastWindowRead = null;
        diagnosticWindow = -1;
        finishSweep(false,"배달완료 화면 이탈로 중단");
        watch.suspend();
        if (deliveryPage) banner.collapse();
        deliveryPage = false;
    }

    void checkWindowCoverage() {
        if (deliveryPage && coveredByActiveWindow()) leave(-1);
    }

    /** A system shade can take focus before Android switches the reported active root.
     * Read window geometry and focus only, never the covering window's accessibility content. */
    private boolean coveredByActiveWindow() {
        var windows = service.getWindows();
        try {
            AccessibilityWindowInfo route = null;
            for (var window : windows) {
                if (window.getId() == currentWindow) { route = window; break; }
            }
            // The active delivery root can be available while the window list is between updates.
            // Absence from that list alone does not establish that something is covering it.
            if (route == null) return false;
            var bounds = windowBounds(route);
            for (var window : windows) {
                if (window.getLayer() <= route.getLayer()) continue;
                int type = window.getType();
                // A full-size inactive system window can exist behind a collapsed shade.
                // Require a foreground signal as well as overlap before hiding the banner.
                if ((type == AccessibilityWindowInfo.TYPE_SYSTEM || type == AccessibilityWindowInfo.TYPE_APPLICATION)
                        && DeliveryProgressPlacement.isForegroundCover(bounds, windowBounds(window),
                        window.isActive(), window.isFocused())) return true;
            }
            return false;
        } finally {
            for (var window : windows) window.recycle();
        }
    }

    private static DeliveryProgressReader.Box windowBounds(AccessibilityWindowInfo window) {
        var bounds = new Rect();
        window.getBoundsInScreen(bounds);
        return new DeliveryProgressReader.Box(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    private record WindowRoot(AccessibilityNodeInfo node,String source,Boolean focused,Boolean active) {}

    /** Reacquire the exact delivery application's window. Never use the caller's earlier root after movement. */
    private WindowRoot deliveryWindowRoot() {
        var windows = service.getWindows();
        try {
            for (var window : windows) {
                if (window.getId() != currentWindow || window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                var node = Build.VERSION.SDK_INT >= 33 ? window.getRoot(0) : window.getRoot();
                if (node != null) return new WindowRoot(node,"스마일마스터 지정 창 새 루트",window.isFocused(),window.isActive());
                break;
            }
        } finally {
            for (var window : windows) window.recycle();
        }
        var node = Build.VERSION.SDK_INT >= 33 ? service.getRootInActiveWindow(0) : service.getRootInActiveWindow();
        return new WindowRoot(node,"활성 창 새 루트 · 창 ID·앱 대조",null,node == null ? null : Boolean.TRUE);
    }

    void observe(AccessibilityNodeInfo root, boolean definitelyNotDelivery) {
        long uptime = SystemClock.elapsedRealtime(), now = System.currentTimeMillis();
        LocalDate today = DeliveryProgress.date(now);
        if (root.getWindowId() != currentWindow || !today.equals(date)) {
            clearVisit();
            sampledAt = -1;
            reportWatch.reset();
            currentWindow = root.getWindowId();
            if (!today.equals(date)) {
                resetServerWatch();
                followupScanWatch.reset();
                scanLoadWatch.reset();
                photoCompletion.reset();
                rowVanish.reset();
                rowKeys = Set.of();
                awaitingDefaultFilter = false;
                pendingLedgerSave = false;


                var saved = store.today(now);
                lastRefresh = saved.sweepSnapshot();
                lastRefreshManual = saved.manualSweepSnapshot();
                finishedManualLabels = Map.of();
                finishedManualDiagnostic = null;
                seenLabels.clear();
                completionDiagnostics.clear();
            }
            date = today;
        }
        if (deliveryPage && definitelyNotDelivery && pendingMove == null) {
            PickupCompletionProbe.note("배송 배너 · 배달완료 글자 없는 화면 · 숨김 유예");
            deliveryHidden();
        }
        if (sampledAt >= 0 && uptime - sampledAt < 300) {
            // The last event of a burst (a page that finished changing) must still be read.
            scheduleRecheck(300 - (uptime - sampledAt) + 20);
            return;
        }
        sampledAt = uptime;
        AccessibilityNodeInfo acquiredRoot = null;
        boolean cacheDisabled = false;
        try {
            if (coveredByActiveWindow()) { PickupCompletionProbe.note("배송 배너 · 다른 창이 덮음 · 숨김"); leave(-1); return; }
            var viewport = viewport();
            boolean diagnosing = diagnosticWindow == currentWindow && uptime <= diagnosticUntil;
            boolean auditWindow = "parser-staging".equals(BuildConfig.PARSER_RULES_REF)
                    && (sweep != null || requestedUntil != 0);
            String source = "이동 전 활성 루트";
            Boolean active = null, focused = null;
            if (sweep != null && pendingMove != null) {
                // A gesture callback confirms input delivery, not a fresh accessibility tree.
                if (gesturePending || uptime < nextFrameAt) return;
                if (Build.VERSION.SDK_INT >= 33) {
                    cacheDisabled = service.setCacheEnabled(false);
                    if (!cacheDisabled) {
                        rejectFreshWindow(uptime,"이동 후 캐시 우회 요청 실패");
                        return;
                    }
                }
                var fresh = deliveryWindowRoot();
                acquiredRoot = fresh.node();
                if (acquiredRoot == null || acquiredRoot.getWindowId() != currentWindow
                        || acquiredRoot.getPackageName() == null
                        || !DeliveryService.MALPS.contentEquals(acquiredRoot.getPackageName())) {
                    rejectFreshWindow(uptime,"이동 후 같은 스마일마스터 창을 재확인하지 못함");
                    return;
                }
                if (!cacheDisabled && !acquiredRoot.refresh()) {
                    rejectFreshWindow(uptime,"이동 후 구형 Android 새 루트 새로고침 실패");
                    return;
                }
                root = acquiredRoot;
                source = fresh.source() + (cacheDisabled ? " · 캐시·선조회 끔" : " · 구형 Android 루트 갱신");
                active = fresh.active();
                focused = fresh.focused();
                motionTrace.refreshedTrees++;
                pendingMove.step().freshReads++;
            }
            var reader = new Tree(viewport,diagnosing,cacheDisabled);
            var tree = reader.read(root, 0);
            var day = store.today(now);
            // A verified departure results screen need not be the "배달완료" screen.
            // Read its own explicit cumulative fields, without ever activating its controls.
            if (tree != null && !reader.missingNodes && sweep == null && manualScan == null && manualStartUntil == 0) {
                if (reportWatch.observe(day,DeliveryProgressReader.reconciliation(tree),uptime)) store.save(day);
            } else reportWatch.reset();
            if (tree == null || !hasDeliveryHeading(tree, viewport)) {
                if (pendingMove != null) {
                    PickupCompletionProbe.note("배송 배너 · 제목 없음 · 자동 갱신 이동 중 · 유지");
                    if (pendingMove.step().windowRead != null)
                        pendingMove.step().windowRead.failure(source + " · 배달완료 제목 미확인");
                    awaitMissingMoveFrame(uptime,"이동 후 배달완료 화면 노드 미확인");
                    return;
                }
                // While the driver scrolls by hand the heading can be missing for a moment; past the
                // grace the page is another one (the home also carries a 배달완료 menu tile).
                if (manualScan != null && !definitelyNotDelivery && uptime - headingSeenAt <= OUTSIDE_GRACE_MS) {
                    PickupCompletionProbe.note("배송 배너 · 제목 없음 · 수동 훑기 유예 · 유지");
                    manualScan.observe(emptyManualFrame(),uptime);
                    scheduleRecheck(400);
                    return;
                }
                if (deliveryPage && !definitelyNotDelivery && reader.missingNodes
                        && uptime - headingSeenAt <= OUTSIDE_GRACE_MS) {
                    // Only a temporary incomplete read of the same active app window. An
                    // actual window change still goes through leave() and clears continuity.
                    // Another page of the same window (its home) also reads as incomplete:
                    // read again, and leave once the heading stays missing past the grace.
                    PickupCompletionProbe.note("배송 배너 · 제목 없음 · 노드 일부 미확인 유예 · 유지");
                    scheduleRecheck(400);
                    watch.loading(uptime);
                    lastReviewAllowed = false;
                    readDiagnostic("같은 창 노드 일부 미확인 · 재조회 대기 · 완료 추가 없음");
                    return;
                }
                PickupCompletionProbe.note("배송 배너 · 제목 없음" + (manualScan != null ? " · 수동 훑기 종료" : "")
                        + (deliveryPage ? " · 숨김 유예 시작" : " · 화면 밖"));
                deliveryHidden();
                return;
            }
            if (definitelyNotDelivery && pendingMove == null) {
                PickupCompletionProbe.note("배송 배너 · 배달완료 글자 없는 화면 · 숨김 유예");
                deliveryHidden();
                return;
            }
            PickupCompletionProbe.note("배송 배너 · 배달완료 제목 확인 · 표시");
            deliveryPage = true;
            headingSeenAt = uptime;
            var trace = diagnosing || auditWindow ? new DeliveryProgressReader.Trace() : null;
            var reading = DeliveryProgressReader.read(tree, viewport, trace);
            var band = DeliveryProgressReader.diagnosticBand(tree,viewport);
            var filter = DeliveryProgressReader.deliveryFilter(tree,viewport,reading,band);
            boolean defaultFilter = filter != null && filter.all();
            if (!defaultFilter) manualVerifiedAbsent.clear();
            if (filter != null && !filter.all()) stopResultTracking("전체 외 필터 확인");
            var rawCardKeys = new LinkedHashMap<DeliveryProgressReader.Card,String>();
            reading.cards().forEach(card -> rawCardKeys.put(card,store.token(today,card.name(),card.schedule())));
            var scannedKeys = new java.util.HashSet<>(rawCardKeys.values());
            if (observeMissedParcel(day,reading,rawCardKeys,tree,viewport,defaultFilter,reader.missingNodes,now,uptime)) return;
            var keys = new LinkedHashMap<String, DeliveryProgress.Zone>();
            var listed = new LinkedHashMap<String, DeliveryProgress.Zone>();
            // A sweep must see what a finished zone really lists: it may hold the next round's load.
            boolean sweeping = sweep != null || manualScan != null || requestedUntil != 0 || manualStartUntil != 0;
            String selectedKey = null, selectedName = "", schedule = "";
            int selections = 0;
            boolean followup = day.followupMode();
            for (var card : reading.cards()) {
                String scanned = rawCardKeys.get(card);
                String key = scanned == null ? null : day.canonicalZoneKey(scanned);
                // If both named time windows are present, keep their cards separate.
                if (scannedKeys.contains(key)) key = scanned;
                var quantity = new DeliveryProgress.Zone(card.remaining(), card.initial());
                if (key != null) listed.put(key,quantity);
                if (key == null || keys.put(key, followup || sweeping ? quantity : day.applyDriverConfirmation(key,quantity)) != null) {
                    if (diagnosing) copyCardDiagnostic(root,reader,tree,viewport,trace,reading,Map.of(),
                            key == null ? "구역 식별 키 사용 불가" : "동일 구역 키 충돌");
                    if (pendingMove != null) {
                        awaitMissingMoveFrame(uptime,key == null ? "이동 후 구역 키 확인 실패" : "이동 후 동일 구역 키 충돌");
                        return;
                    }
                    if (manualScan != null) {
                        manualScan.observe(emptyManualFrame(),uptime);
                        banner.show(DeliveryProgressText.manualBrowsing(manualScan.result()),viewport,
                                reading.headerBottom(),reading.controlsTop());
                        return;
                    }
                    deliveryHidden();
                    return;
                }
                if (card.selected()) { selections++; selectedKey = key; selectedName = card.name(); schedule = card.schedule(); }
            }
            var sample = new DeliveryProgress.Sample(keys, reading.allZones() && !reader.missingNodes, reading.explicitZero());
            // Cards clipped at a side of the row, parsed in full: ledger evidence for sweeps only.
            var edges = new ArrayList<DeliveryZoneSweep.Entry>();
            var edgeLabels = new LinkedHashMap<String,DeliveryCardDiagnostic.ZoneLabel>();
            for (var card : reading.clippedCards()) {
                String scanned = store.token(today,card.name(),card.schedule());
                String key = scanned == null ? null : day.canonicalZoneKey(scanned);
                if (key == null || keys.containsKey(key) || edgeLabels.containsKey(key)) continue;
                var label = DeliveryCardDiagnostic.ZoneLabel.fromText(card);
                if (label == null) continue;
                var quantity = new DeliveryProgress.Zone(card.remaining(), card.initial());
                edges.add(new DeliveryZoneSweep.Entry(key,followup || sweeping ? quantity : day.applyDriverConfirmation(key,quantity),card.column()));
                edgeLabels.put(key,label);
            }
            boolean comparePassive = sweep == null && passiveComparison != null && passiveComparison.capturing(uptime);
            boolean needGeometry = sweep != null || requestedUntil != 0 || manualPrepareUntil != 0 || manualCaptureUntil != 0
                    || comparePassive || manualScan != null || manualStartUntil != 0;
            var labels = cardLabels(reading,keys,band);
            var names = new LinkedHashMap<String,String>();
            labels.forEach((key,label) -> names.put(key,label.name()));
            var reachLabels = new LinkedHashMap<>(labels);
            edgeLabels.forEach(reachLabels::putIfAbsent);
            if (seenLabels.size() < 200) seenLabels.putAll(reachLabels);
            var geometry = needGeometry ? geometry(band,reading.cards(),keys.keySet()) : null;
            if (auditWindow) {
                var checkBand = band == null ? scrollBand : band;
                var header = new RawHeader(checkBand,cacheDisabled);
                DeliveryProgressReader.Node raw = null;
                try { raw = header.read(root,0); }
                catch (RuntimeException unavailable) { header.limited = true; }
                var rawCards = DeliveryProgressReader.diagnosticRawCards(raw,checkBand);
                lastWindowRead = new DeliveryWindowReadAudit.Frame(source,currentWindow,focused,active,reader.nodes,
                        auditGeometry(rawCards,checkBand,today),auditGeometry(trace.beforeFilters,checkBand,today),
                        geometry,trace.path + " · 잘림(가로/형제) " + trace.horizontalClipped + "/" + trace.siblingClipped
                                + " · 행 제외 " + trace.siblingMisaligned + " · 상단 조건 제외 " + trace.siblingFilterRejected
                                + " · 중복 제외 " + trace.siblingDuplicate
                                + (header.limited ? " · 범위 전 검사 미완료" : ""));
                if (pendingMove != null && pendingMove.step().windowRead != null)
                    pendingMove.step().windowRead.add(lastWindowRead);
            }
            if (manualPrepareUntil != 0 || manualCaptureUntil != 0) observeManualProbe(geometry,uptime);
            if (diagnosing) {
                manualCaptureUntil = 0;
                copyCardDiagnostic(root,reader,tree,viewport,trace,reading,keys,
                        keys.isEmpty() ? "묶인 카드 없음" : "현재 화면 집계 입력 통과");
            }
            if (sweep == null && manualStartUntil != 0) {
                if (uptime > manualStartUntil) manualStartUntil = 0;
                else if (reading.headerBottom() >= 0) {
                    manualStartUntil = 0;
                    manualScan = new DeliveryManualZoneScan();
                    manualLabels.clear();
                    manualDay = today;
                    manualEndRequested = false;
                    manualEntireRequested = false;
                    manualPrepareUntil = manualCaptureUntil = 0;
                    watch.suspend();
                    completionDiagnostic("수동 훑기 시작 · 완료 비교 기준 해제");
                    banner.setManualBrowsing(true);
                    service.postDeliveryTimeout(manualTimeout,120_000);
                }
            }
            if (manualScan != null) {
                boolean settled = manualScan.observe(manualFrame(root,reading,viewport,sample,band).withEdges(edges),uptime);
                var result = manualScan.result();
                if (settled)
                    reachLabels.forEach((key,label) -> {
                        if (result.zones().containsKey(key)) manualLabels.put(key,label);
                    });
                if (manualEndRequested && settled && !DeliveryProgressReader.reloadVisible(tree,viewport)) {
                    finishManualScan(true,defaultFilter && !reader.missingNodes);
                    var saved = store.today(now);
                    seedFinishedViewport(saved,sample);
                    var kept = saved.currentSweep(lastRefresh == null ? result : lastRefresh);
                    boolean current = sample.zones().entrySet().containsAll(kept.zones().entrySet());
                    showTracked(DeliveryProgressText.manualFinished(kept,saved,now,current),saved,reading,viewport,
                            kept.zones(),kept.entire(),current,keys,false,null,now);
                } else banner.show(DeliveryProgressText.manualBrowsing(result),viewport,reading.headerBottom(),reading.controlsTop());
                return;
            }
            if (sweep == null && requestedUntil != 0) {
                boolean requested = uptime <= requestedUntil;
                requestedUntil = 0;
                if (requested && reading.headerBottom() >= 0) {
                    if (guardTouches(viewport)) {
                        sweep = new DeliveryZoneSweep();
                        wholeRow = new DeliveryCardRow(uptime);
                        sweepFling = flingRemembered = AddonState.preferences(service).getBoolean(SWEEP_FLING,false);
                        sweepNames.clear();
                        lastRefresh = null;
                        lastRefreshManual = false;
                        pendingFrame = null;
                        pendingGeometry = null;
                        geometryRetries.clear();
                        manualPrepareUntil = manualCaptureUntil = 0;
                        manualProbe = null;
                        lastAutomaticRead = null;
                        passiveComparison = null;
                        service.cancelDeliveryTimeout(endPassiveComparison);
                        motionTrace = new DeliveryZoneSweep.MotionTrace();
                        scrollX = maxScrollX = -1;
                        lastStripMotionAt = -1;
                        scrollBand = null;
                        pendingMove = null;
                        nextFrameAt = uptime;
                        deadline = uptime + SWEEP_LIMIT_MS;
                        watch.suspend();
                        completionDiagnostic("자동 갱신 시작 · 완료 비교 기준 해제");
                        banner.setRefreshing(true);
                        service.postDeliveryTimeout(expireSweep, SWEEP_LIMIT_MS);
                    } else {
                        lastRefresh = day.sweepSnapshot() != null ? day.sweepSnapshot() : new DeliveryZoneSweep.Result(keys,false);
                        lastRefreshManual = day.manualSweepSnapshot();
                    }
                }
            }
            if (sweep != null) {
                // Never send sweep observations into the completion watcher.
                // A recycled card's selected flag is not evidence of a tap. Guard and click events cancel the sweep.
                if (sweepNames.size() < 200) {
                    sweepNames.putAll(names);
                    edgeLabels.forEach((key,label) -> sweepNames.putIfAbsent(key,label.name()));
                }
                if (!readWholeRow(root,day,reading,sample,defaultFilter,DeliveryProgressReader.reloadVisible(tree,viewport),uptime))
                    advanceSweep(root, reading, viewport, sample, geometry,edges,uptime);
                if (sweep == null) {
                    var saved = store.today(now);
                    var kept = saved.currentSweep(lastRefresh);
                    if (kept == null) showWhileLoading(saved,reading,viewport,now);
                    else showTracked(DeliveryProgressText.refreshed(kept,saved,now,false),saved,reading,viewport,
                                kept.zones(),kept.entire(),false,keys,false,null,now);
                } else banner.show(DeliveryProgressText.refreshing(sweep.count()),viewport,reading.headerBottom(),reading.controlsTop());
                return;
            }
            ordinaryCardBand = band;
            ordinaryHeaderBottom = reading.headerBottom();
            ordinaryFilter = filter;
            lastReviewAllowed = false;
            boolean isLoading = DeliveryProgressReader.reloadVisible(tree,viewport);
            boolean canReviewLast = DeliveryProgressReader.allowsLastReview(reading,reader.missingNodes,isLoading);
            if (awaitingDefaultFilter && uptime-filterChangedAt >= 400 && defaultFilter) {
                awaitingDefaultFilter = false;
                completionDiagnostic("구분 전체 확인 · 저장된 구역별 완료 비교 재개");
            }
            boolean compareSameZone = !awaitingDefaultFilter && !isLoading && reading.headerBottom() >= 0;
            canReviewLast &= defaultFilter && !awaitingDefaultFilter;
            boolean wholeRowForReview = canReviewLast && !reader.missingNodes
                    && (!reading.cards().isEmpty() || reading.explicitZero())
                    && (DeliveryProgressReader.wholeCardRowVisible(tree,viewport,reading)
                    || reading.headerBottom() >= 0 && DeliveryProgressPlacement.knownRowInView(reading.cards(),
                    reading.clippedCards(),viewport,day.positiveKeysFromEntireSweep(),keys.keySet(),
                    Math.round(14*service.getResources().getDisplayMetrics().density)));
            if (sample.zones().isEmpty() && !sample.explicitZero() && reading.headerBottom() >= 0
                    && (reader.missingNodes || isLoading)) {
                // This is still the verified delivery page in the same window, not a
                // manual/automatic sweep or a foreign screen. Only a new stable count can count.
                watch.loading(uptime);
                readDiagnostic("배달완료 화면 일시 재조회 · 카드 없음 · 완료 추가 없음");
                showWhileLoading(day,reading,viewport,now);
                return;
            }
            if (isLoading) {
                watch.loading(uptime);
                showWhileLoading(day,reading,viewport,now);
                return;
            }
            if (compareSameZone && defaultFilter && !reader.missingNodes
                    && observeScanLoad(day,listed,names,DeliveryProgressReader.wholeCardRowVisible(tree,viewport,reading),now,uptime)) return;
            rowKeys = Set.of();
            if (compareSameZone && defaultFilter && !followup && !reader.missingNodes) {
                var rowNames = new LinkedHashMap<String,String>();
                var row = wholeRowZones(root,day,reading,listed,rowNames);
                if (row != null) {
                    var left = new java.util.HashSet<String>();
                    row.forEach((key,zone) -> { if (zone.remaining() > 0) left.add(key); });
                    rowKeys = Set.copyOf(left);
                }
                var gone = rowVanish.observe(row,uptime);
                if (rowVanish.unexplained) completionDiagnostic("전체 카드 줄에서 구역 사라짐 · 서버 전송 알림 없음 · 완료 추가 없음");
                if (rowVanish.settling()) scheduleServerRead(DeliveryCardRow.Vanish.SETTLE_MS);
                if (gone != null && store.applyServerResult(day,new DeliveryProgress.ServerDeliveryWatch.Result(gone.key(),
                        gone.count(),0,DeliveryProgress.ServerDeliveryWatch.Notice.SENT),now)) {
                    resetServerWatch();
                    photoCompletion.reset();
                    scanLoadWatch.reset();
                    service.cancelDeliveryTimeout(serverResultRead);
                    watch.suspend();
                    var saved = store.today(now);
                    lastRefresh = saved.currentSweep(saved.sweepSnapshot());
                    completionDiagnostic("서버 전송 뒤 전체 카드 줄에서 구역 사라짐 확인 · 다른 구역 그대로 · 완료 +"
                            + DeliveryProgressText.orders(gone.count()));
                    if (day.paused() && !saved.paused()) announceAutoResume();
                    service.requestDeliveryRead();
                    return;
                }
            } else rowVanish.observe(null,uptime);
            var currentCards = new LinkedHashMap<>(keys);
            if (followup) currentCards.entrySet().removeIf(e -> e.getValue().remaining() == 0
                    && "기타".equals(names.get(e.getKey())));
            boolean emptyFollowup = followup && canReviewLast && !reader.missingNodes
                    && DeliveryProgressReader.emptyDeliveryList(tree,viewport,reading);
            if (emptyFollowup) currentCards.clear();
            var rowFront = !followup && compareSameZone && defaultFilter ? readRowFront(day,reading,viewport,keys) : null;
            boolean knownFourCards = rowFront != null && rowFront.fourOfFiveKnown();
            var knownRemaining = followup ? Set.<String>of() : day.positiveKeysFromEntireSweep();
            boolean knownWholeRow = !knownRemaining.isEmpty() && knownRemaining.equals(keys.keySet())
                    && reading.clippedCards().isEmpty();
            boolean completeRow = followup && currentCards.isEmpty() ? emptyFollowup
                    : !reader.missingNodes && (knownWholeRow || DeliveryProgressReader.wholeCardRowVisible(tree,viewport,reading));
            if (followup && defaultFilter && completeRow
                    && reconcileFollowupScan(day,currentCards,names,now,uptime)) return;
            if (compareSameZone && defaultFilter && (!reader.missingNodes || knownFourCards) && (!followup || completeRow)) {
                if (serverWatchFollowup != followup) resetServerWatch();
                serverWatchFollowup = followup;
                var frame = new DeliveryProgress.ServerDeliveryWatch.Frame(currentCards,
                        selections == 1 && currentCards.containsKey(selectedKey) ? selectedKey : null,completeRow,
                        reading.clippedCards().isEmpty(),rowFront);
                var serverResult = serverWatch.observe(frame,uptime);
                var resultAfterPhoto = photoCompletion.observe(frame,uptime);
                photoCompletion.remember(serverWatch.settledFrame(uptime),uptime);
                if (serverResult == null) serverResult = resultAfterPhoto;
                long serverReread = serverWatch.rereadDelay(uptime);
                if (serverReread > 0) scheduleServerRead(serverReread);
                boolean cancelled = serverResult != null
                        && serverResult.notice() == DeliveryProgress.ServerDeliveryWatch.Notice.SCAN_CANCELLED;
                if (serverResult != null && (!cancelled || !reader.missingNodes)) {
                    if (store.applyServerResult(day,serverResult,now)) {
                        resetServerWatch();
                        photoCompletion.reset();
                        scanLoadWatch.reset();
                        service.cancelDeliveryTimeout(serverResultRead);
                        watch.suspend();
                        var saved = store.today(now);
                        lastRefresh = saved.currentSweep(saved.sweepSnapshot());
                        if (cancelled) {
                            completionDiagnostic("스캔 취소 확인 · " + serverResult.before() + "→" + serverResult.remaining()
                                    + "건 · 완료 추가 없음");
                        } else completionDiagnostic((resultAfterPhoto == null ? "서버 전송 및 구역 카드 사라짐 확인"
                                : "사진/서명 전송과 복귀 후 구역 카드 사라짐 확인") + " · 완료 +"
                                + DeliveryProgressText.orders(serverResult.before()));
                        if (day.paused() && !saved.paused()) announceAutoResume();
                        service.requestDeliveryRead();
                        return;
                    }
                    // A matched cancellation must reach the store before the normal decrease can be counted.
                    if (store.saveError() || cancelled) return;
                }
                if (knownFourCards) {
                    String status = "앞 카드 확인 · 현재 4개 / 마지막 확인 5개 · " + serverWatch.completionStatus();
                    if (!status.equals(lastFrontDiagnostic)) readDiagnostic(status);
                    lastFrontDiagnostic = status;
                } else lastFrontDiagnostic = "";
                if (serverWatch.settling(uptime)) return;
            } else if (!serverWatchFollowup) resetServerWatch();
            if (!followup && "parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                String before = watch.precheck(day,sample);
                if (!before.isEmpty())
                    readDiagnostic("접근성 판독 · " + before
                            + (awaitingDefaultFilter ? " · 구분 전체 확인 전 · 완료 비교 보류" : ""));
            }
            var result = watch.observe(day,followup ? new DeliveryProgress.Sample(currentCards,sample.allZones(),false) : sample,
                    now,uptime,compareSameZone);
            boolean autoResumed = result.completed() > 0 && day.resumeAfterDelivery();
            wholeRowForReview = emptyFollowup || wholeRowForReview && result.stable();
            if (comparePassive && passiveComparison != null) {
                // This is the ordinary service read, before an older sweep result can mask
                // what is displayed on the banner. Never feed it back into the closed sweep.
                passiveComparison.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(
                        currentWindow,uptime,geometry,sample.zones()),result.stable());
            }
            var verifiedNames = new LinkedHashMap<String,String>();
            names.forEach((key,name) -> {
                if (result.stable() || result.recordedKeys().contains(key) || day.additional().containsKey(key) && result.changed())
                    verifiedNames.put(key,name);
            });
            boolean stored = day.rememberNames(verifiedNames) | result.changed();
            if (result.stable()) stored |= day.rememberVisibleRemaining(result.sample());
            if (stored || pendingLedgerSave) {
                store.save(day);
                pendingLedgerSave = store.saveError();
            }
            if (autoResumed) announceAutoResume();
            if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                if (result.lastCardEvidence() == DeliveryProgress.LastCardEvidence.DISAPPEARED_UNVERIFIED)
                    completionDiagnostic("카드 사라짐 · 해당 구역 직접 판독 없음 · 완료 제외");
                if (result.decreased() > 0) {
                    var reductions = result.reductions().stream().map(change -> change.before() + "→" + change.after()
                            + "건" + (change.recorded() ? "(완료)" : "(완료 아님)")).toList();
                    var metric = day.metrics(now,true);
                    completionDiagnostic("구역 수량 " + String.join(" · ",reductions) + " · 완료 +" + result.completed()
                            + "건 · " + (!result.changed() ? "저장 대상 없음" : store.saveError() ? "기기 저장 실패" : "기기 저장 확인")
                            + " · 기록 누계 " + metric.completed() + "건 · 첫 " + DeliveryProgressText.time(metric.first())
                            + " / 마지막 " + DeliveryProgressText.time(metric.last())
                            + (!result.stable() && result.completed() > 0 ? " · 구역별 안정값" : ""));
                } else if (result.stable() && result.changed()) {
                    readDiagnostic("판독 기준 확인 · " + result.sample().zones().size() + "개 구역 · 완료 추가 없음");
                } else if (sample.zones().isEmpty()) {
                    readDiagnostic("구역 미판독 · 완료 추가 없음");
                }
            }
            if (day.followupMode()) {
                var text = DeliveryProgressText.outside(day.lastBannerRemaining());
                if (reading.headerBottom() < 0) showOutside();
                else showTracked(text,day,reading,viewport,Map.of(),false,false,currentCards,
                        canReviewLast,selections == 1 ? selectedKey : null,wholeRowForReview,now);
                return;
            }
            lastRefresh = day.currentSweep(lastRefresh);
            if (lastRefresh != null) {
                if (result.stable() || !result.recordedKeys().isEmpty()) {
                    var confirmed = result.sample().zones();
                    if (!result.stable()) {
                        var recorded = new LinkedHashMap<String,DeliveryProgress.Zone>();
                        for (String key : result.recordedKeys()) {
                            if (lastRefresh.zones().containsKey(key) && day.zone(key) != null) recorded.put(key,day.zone(key));
                        }
                        confirmed = recorded;
                    }
                    var updated = DeliveryManualZoneScan.refreshKnown(lastRefresh,confirmed);
                    if (updated != null && updated != lastRefresh && day.setSweepSnapshot(updated,lastRefreshManual))
                        store.save(day);
                    // A different viewport may introduce unknown keys without invalidating a saved sweep.
                    if (updated != null) lastRefresh = updated;
                    if (lastRefreshManual && "parser-staging".equals(BuildConfig.PARSER_RULES_REF))
                        finishedManualDiagnostic = updated;
                }
                if (!lastRefresh.zones().isEmpty() && reading.headerBottom() >= 0) {
                    boolean current = DeliveryProgressText.sweepCountIsCurrent(lastRefresh,result);
                    showTracked(lastRefreshManual ? DeliveryProgressText.manualFinished(lastRefresh,day,now,current)
                                    : DeliveryProgressText.refreshed(lastRefresh,day,now,current),day,reading,viewport,
                            lastRefresh.zones(),lastRefresh.entire(),current,keys,canReviewLast,
                            selections == 1 ? selectedKey : null,wholeRowForReview,now);
                    return;
                }
            }
            if (!result.stable()) {
                if (reading.cards().isEmpty()) {
                    // A banner kept through the grace is confirmed by a later read even if no event follows.
                    if (reading.headerBottom() < 0 && banner.showsDelivery() && uptime - deliveryShownAt < OUTSIDE_GRACE_MS)
                        scheduleRecheck(OUTSIDE_GRACE_MS - (uptime - deliveryShownAt) + 50);
                    if (reading.headerBottom() < 0 && day.savedCompletion(now) != null) showOutside();
                    // A single unreadable frame (as while the list scrolls) keeps a delivery banner shown moments ago.
                    else if (reading.headerBottom() < 0 && !(banner.showsDelivery() && uptime - deliveryShownAt < OUTSIDE_GRACE_MS))
                        banner.hide();
                    else showTracked(DeliveryProgressText.unreadable(day.paused()),day,reading,viewport,
                            Map.of(),false,false,keys,canReviewLast,null,wholeRowForReview,now);
                }
                else {
                    var previous = new LinkedHashMap<String,DeliveryProgress.Zone>();
                    keys.keySet().forEach(key -> { if (day.zone(key) != null) previous.put(key,day.zone(key)); });
                    showTracked(DeliveryProgressText.checking(day,sample,now),day,reading,viewport,previous,false,false,keys,
                            canReviewLast,selections == 1 ? selectedKey : null,wholeRowForReview,now);
                }
                return;
            }
            var data = DeliveryProgressText.banner(day, result.sample(), selections == 1 ? day.zone(selectedKey) : null,
                    selectedName, schedule, now);
            showTracked(data,day,reading,viewport,result.sample().zones(),result.sample().allZones(),true,keys,
                    canReviewLast,selections == 1 ? selectedKey : null,wholeRowForReview,now);
        } catch (RuntimeException unavailable) {
            // A display-only feature must not interrupt the existing delivery/scan flow.
            finishSweep(false,"접근성 조회 예외로 중단");
            deliveryHidden();
            reportWatch.reset();
        } finally {
            try { if (acquiredRoot != null) acquiredRoot.recycle(); }
            finally { if (cacheDisabled) service.setCacheEnabled(true); }
        }
    }

    private static DeliveryZoneSweep.Frame emptyManualFrame() {
        return new DeliveryZoneSweep.Frame(List.of(),false,false,-1);
    }

    private static DeliveryProgress.ServerDeliveryWatch.RowFront readRowFront(DeliveryProgress.Day day,
            DeliveryProgressReader.Reading reading,DeliveryProgressReader.Box viewport,Map<String,DeliveryProgress.Zone> keys) {
        var cards = reading.cards();
        if (cards.size() < 3 || cards.size() != keys.size() || !DeliveryProgressPlacement.rowHasNoHole(cards)
                || keys.values().stream().anyMatch(zone -> zone.remaining() <= 0)) return null;
        var first = cards.get(0);
        int offset = first.box().left()-viewport.left();
        if (offset < 0 || offset > first.box().width()/4
                || reading.clippedCards().stream().anyMatch(card -> card.box().left() <= first.box().left())) return null;
        var order = List.copyOf(keys.keySet());
        String last = order.get(order.size()-1);
        var known = day.sweepSnapshot();
        var lastZone = day.zone(last);
        boolean lastAlreadyKnown = known != null && known.entire() && known.zones().containsKey(last)
                && lastZone != null && lastZone.remaining() == keys.get(last).remaining();
        return new DeliveryProgress.ServerDeliveryWatch.RowFront(order,first.column() == 0,lastAlreadyKnown,
                day.positiveKeysFromEntireSweep());
    }

    private boolean reconcileFollowupScan(DeliveryProgress.Day day,Map<String,DeliveryProgress.Zone> cards,
                                          Map<String,String> names,long now,long uptime) {
        if (!names.keySet().containsAll(cards.keySet())) return false;
        String other = cards.keySet().stream().filter(key -> "기타".equals(names.get(key))).findFirst().orElse(null);
        var reading = followupScanWatch.observe(cards,other,day.additional().keySet(),uptime);
        if (reading.waiting()) return true;
        var assignment = reading.assignment();
        if (assignment == null || !day.additional().containsKey(assignment.temporary())) return false;
        if (!store.reassignAdditionalScan(day,assignment,names.get(assignment.assigned()),now))
            return store.saveError();
        resetServerWatch();
        watch.suspend();
        completionDiagnostic("추가 스캔 구역 배정 확인 · 기타 1건을 새 구역으로 이동 · 완료 기록 유지");
        service.requestDeliveryRead();
        return true;
    }

    /** Before the departure is sent, parcels are scanned, delivered and scanned again in the same zones. */
    private boolean observeScanLoad(DeliveryProgress.Day day,Map<String,DeliveryProgress.Zone> listed,
                                    Map<String,String> names,boolean wholeRow,long now,long uptime) {
        String other = listed.keySet().stream().filter(key -> "기타".equals(names.get(key))).findFirst().orElse(null);
        var read = scanLoadWatch.observe(listed,other,wholeRow,uptime);
        boolean changed = false;
        if (read.moved() != null && store.releaseTemporary(day,read.moved(),now)) {
            completionDiagnostic("기타 카드가 원래 구역으로 이동 · 물량 중복 제외 · 완료 추가 없음");
            changed = true;
        }
        var current = store.today(now);
        boolean ended = day.followupMode();
        boolean wanted = (read.scans() > 0 || lastScanAt > 0) && current.mayAddScans(listed);
        int added = read.settled() && wanted
                ? store.addScans(current,listed,names,read.scans(),lastScanAt,now) : 0;
        if (added > 0) {
            boolean rested = store.today(now).restEndsAt(now);
            scanLoadWatch.used(added);
            completionDiagnostic((ended ? "배송 종료 뒤" : "같은 구역에") + " 새 스캔 " + DeliveryProgressText.orders(added)
                    + " 확인 · 물량에 추가 · 완료 추가 없음" + (rested ? " · 자동 휴식" : ""));
            if (ended || rested) Toast.makeText(service,"새 물량 " + DeliveryProgressText.orders(added) + "을 오늘 물량에 더했어요."
                    + (rested ? "\n쉬는 시간은 휴식으로 뺐어요." : ""),Toast.LENGTH_LONG).show();
            changed = true;
        }
        if (!changed) {
            if (scanLoadWatch.waiting(uptime)) scheduleRecheck(DeliveryProgress.ScanLoadWatch.SETTLE_MS+100);
            else if (wanted && now-lastScanAt < 60_000 && current.scanGuardLeft(now) > 0)
                scheduleRecheck(current.scanGuardLeft(now)+100);
            return false;
        }
        watch.suspend();
        resetServerWatch();
        var saved = store.today(now);
        lastRefresh = saved.currentSweep(saved.sweepSnapshot());
        service.requestDeliveryRead();
        return true;
    }

    private boolean observeMissedParcel(DeliveryProgress.Day day,DeliveryProgressReader.Reading reading,
            Map<DeliveryProgressReader.Card,String> rawCardKeys,DeliveryProgressReader.Node tree,
            DeliveryProgressReader.Box viewport,boolean defaultFilter,boolean missingNodes,long now,long uptime) {
        if (!missingNodes && !awaitingDefaultFilter && sweep == null && manualScan == null
                && requestedUntil == 0 && manualStartUntil == 0 && !rawCardKeys.containsValue(null)
                && defaultFilter
                && !DeliveryProgressReader.reloadVisible(tree,viewport)) {
            // A row longer than the screen (a clipped card at its edge) is common once zones remain. The
            // widened card itself must be whole, and no clipped card may carry the same name.
            boolean wholeRow = DeliveryProgressReader.wholeCardRowVisible(tree,viewport,reading);
            for (var entry : rawCardKeys.entrySet()) {
                var card = entry.getKey();
                if (reading.cards().stream().filter(other -> other.name().equals(card.name())).count() != 1) continue;
                if (!wholeRow && reading.clippedCards().stream().anyMatch(other -> other.name().equals(card.name()))) continue;
                var addition = day.missedParcelReading(entry.getValue(),card.name(),card.remaining());
                if (addition == null) continue;
                if (!addedParcelWatch.confirmed(addition,uptime)) return true;
                if (store.addMissedParcel(day,addition,now)) {
                    addedParcelWatch.reset();
                    watch.suspend();
                    resetServerWatch();
                    var saved = store.today(now);
                    lastRefresh = saved.currentSweep(saved.sweepSnapshot());
                    completionDiagnostic("같은 구역 잔여 " + (addition.remaining()-1) + "→" + addition.remaining()
                            + "건 확인 · 구역 물량에 1건 추가 · 완료 기록 유지");
                    service.requestDeliveryRead();
                    return true;
                }
                // Keep the known zone visible while the matching update has not been written.
                if (store.saveError()) return true;
            }
        }
        addedParcelWatch.reset();
        return false;
    }

    private static DeliveryZoneSweep.Frame manualFrame(AccessibilityNodeInfo root, DeliveryProgressReader.Reading reading,
            DeliveryProgressReader.Box viewport,DeliveryProgress.Sample sample,DeliveryProgressReader.Box band) {
        if (sample.zones().isEmpty() || reading.headerBottom() < 0) return emptyManualFrame();
        var entries = new ArrayList<DeliveryZoneSweep.Entry>();
        var keys = sample.zones().keySet().iterator();
        for (var card : reading.cards()) if (keys.hasNext()) {
            String key = keys.next();
            entries.add(new DeliveryZoneSweep.Entry(key,sample.zones().get(key),card.column()));
        }
        if (sample.allZones()) return new DeliveryZoneSweep.Frame(entries,true,true,entries.size());
        // Only metadata is read; a manual session never calls performAction or dispatchGesture.
        var target = band == null ? null : findTarget(root,reading,viewport,band,0);
        if (target == null) return new DeliveryZoneSweep.Frame(entries,false,false,-1);
        try {
            return new DeliveryZoneSweep.Frame(entries,target.leftEdge(reading.cards()),target.rightEdge(reading.cards()),target.columns());
        } finally { target.node().recycle(); }
    }

    private DeliverySwipeProbe.Snapshot auditGeometry(List<DeliveryProgressReader.Card> cards,
            DeliveryProgressReader.Box band,LocalDate today) {
        var spots = new ArrayList<DeliverySwipeProbe.Spot>();
        cards.stream().sorted(java.util.Comparator.comparingInt(card -> card.box().left())).forEach(card -> {
            String token = store.token(today,card.name(),card.schedule());
            if (token != null) {
                var spot = new DeliverySwipeProbe.Spot(token,card.box());
                if (!spots.contains(spot)) spots.add(spot);
            }
        });
        return new DeliverySwipeProbe.Snapshot(band,spots);
    }

    private static Map<String,DeliveryCardDiagnostic.ZoneLabel> cardLabels(DeliveryProgressReader.Reading reading,
            Map<String,DeliveryProgress.Zone> zones, DeliveryProgressReader.Box band) {
        var result = new LinkedHashMap<String,DeliveryCardDiagnostic.ZoneLabel>();
        if (zones.size() != reading.cards().size()) return result;
        var keys = zones.keySet().iterator();
        for (var card : reading.cards()) {
            String key = keys.next();
            var label = DeliveryCardDiagnostic.ZoneLabel.fromCard(card,band);
            if (label != null) result.put(key,label);
        }
        return result;
    }

    private void completionDiagnostic(String line) {
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) completionDiagnostics.decision(line);
    }

    /** A read that neither records nor excludes a completion. */
    private void readDiagnostic(String line) {
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) completionDiagnostics.read(line);
    }

    private void copyCardDiagnostic(AccessibilityNodeInfo root, Tree reader, DeliveryProgressReader.Node tree,
                                    DeliveryProgressReader.Box viewport, DeliveryProgressReader.Trace trace,
                                    DeliveryProgressReader.Reading reading, Map<String,DeliveryProgress.Zone> current, String state) {
        diagnosticWindow = -1;
        var band = DeliveryProgressReader.diagnosticBand(tree,viewport);
        try {
            var audit = reader.audit(band);
            String commit = BuildConfig.SOURCE_COMMIT;
            String build = BuildConfig.VERSION_NAME + " · " + commit.substring(0,Math.min(7,commit.length()));
            if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                String builtAt = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
                        .withZone(ZoneId.systemDefault()).format(java.time.Instant.parse(BuildConfig.BUILD_TIME_UTC));
                build += " · 스테이징 " + builtAt;
            }
            long sum = current.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum();
            var report = audit.report(build,band != null,trace,reading,sum,current.size(),state);
            var manualResult = manualScan != null ? manualScan.result() : finishedManualDiagnostic;
            var kept = new LinkedHashMap<>(manualScan != null ? manualLabels : finishedManualLabels);
            seenLabels.forEach(kept::putIfAbsent);
            if (manualResult != null) {
                var stored = store.today(System.currentTimeMillis()).zoneNames();
                for (String key : manualResult.zones().keySet())
                    if (!kept.containsKey(key) && stored.containsKey(key))
                        kept.put(key,new DeliveryCardDiagnostic.ZoneLabel(stored.get(key),"예정시간 확인 불가"));
            }
            report += DeliveryCardDiagnostic.zoneLists(current,cardLabels(reading,current,band),manualResult,kept);
            if (band != null && "parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                var row = new DeliveryCardDiagnostic.RowCards();
                readRow(root,band,row,new int[1],0);
                report += row.report();
            }
            if (CardRowLog.available()) {
                String rows = CardRowLog.text(AddonState.preferences(service));
                report += "\n\n카드 줄 기록 (구역은 글자로 표시)\n" + (rows.isEmpty() ? "아직 없음" : rows);
            }
            if (!completionDiagnostics.isEmpty()) {
                long now = System.currentTimeMillis();
                report += "\n\n배송완료 기록 진단\n" + String.join("\n",completionDiagnostics.lines())
                        + "\n" + DeliveryProgressText.speedBasis(store.today(now),now);
            }
            // The existing long press on Refresh is for technical traces. The named card copy
            // does not mix those aliases with the verified rows.
            if (detailedDiagnostic) {
                String placement = banner.placementDiagnostic();
                if (!placement.isEmpty()) report += "\n\n배너 배치 진단\n" + placement;
                if (motionTrace != null) report += "\n\n" + motionTrace.summary();
                if (passiveComparison != null && motionTrace != null)
                    report += "\n\n" + passiveComparison.report(motionTrace::aliasFor);
                if (manualProbe != null) {
                    var aliases = motionTrace == null ? new DeliveryZoneSweep.MotionTrace() : motionTrace;
                    report += "\n\n수동 스와이프 비교" + manualProbe.format(aliases::aliasFor,geometryTolerance());
                }
            }
            var clip = ClipData.newPlainText("배송 카드 진단 요약",report);
            var metadata = new PersistableBundle();
            metadata.putBoolean("android.content.extra.IS_SENSITIVE",true);
            clip.getDescription().setExtras(metadata);
            service.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            Toast.makeText(service,"상단 구역 카드 진단을 복사했어요.",Toast.LENGTH_SHORT).show();
        } catch (RuntimeException unavailable) {
            Toast.makeText(service,"카드 진단을 복사하지 못했어요. 다시 시도해 주세요.",Toast.LENGTH_SHORT).show();
        }
    }

    private boolean guardTouches(DeliveryProgressReader.Box viewport) {
        return setTouchGuards(List.of(viewport));
    }

    private boolean setTouchGuards(List<DeliveryProgressReader.Box> areas) {
        if (areas.isEmpty()) return false;
        var added = new ArrayList<View>();
        try {
            for (var area : areas) added.add(addTouchGuard(area));
        } catch (RuntimeException failed) {
            removeGuards(added);
            return false;
        }
        removeGuards(touchGuards);
        touchGuards.clear();
        touchGuards.addAll(added);
        return true;
    }

    private View addTouchGuard(DeliveryProgressReader.Box area) {
        var manager = service.getSystemService(WindowManager.class);
        var guard = new View(service);
        guard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        guard.setOnTouchListener((view,event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                userInteracted();
                service.requestDeliveryRead();
            }
            return true;
        });
        var params = new WindowManager.LayoutParams(area.width(), area.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = area.left();
        params.y = area.top();
        if (Build.VERSION.SDK_INT >= 30) params.setFitInsetsTypes(0);
        manager.addView(guard,params);
        return guard;
    }

    private void removeGuards(List<View> guards) {
        var manager = service.getSystemService(WindowManager.class);
        for (View guard : guards) {
            guard.setVisibility(View.GONE);
            try { manager.removeViewImmediate(guard); }
            catch (RuntimeException ignored) { }
        }
    }

    private void rejectFreshWindow(long uptime,String reason) {
        motionTrace.refreshErrors++;
        if (pendingMove.step().windowRead != null) pendingMove.step().windowRead.failure(reason);
        awaitMissingMoveFrame(uptime,reason);
    }

    private void awaitMissingMoveFrame(long uptime, String reason) {
        pendingFrame = null;
        pendingGeometry = null;
        pendingMove.step().emptyReads++;
        if (uptime - nextFrameAt >= DeliveryZoneSweep.POST_MOVE_LIMIT_MS) {
            finishSweep(true,reason);
            service.requestDeliveryRead();
        }
    }

    private void finishSweep(boolean keepResult,String reason) {
        if (sweep == null) return;
        sweep.stop();
        var result = sweep.result();
        // A remembered flick that could not finish a whole route is forgotten; the next 갱신 tries a drag first.
        if (keepResult && (sweepFling != flingRemembered || flingRemembered && !result.entire()))
            AddonState.preferences(service).edit().putBoolean(SWEEP_FLING,sweepFling && result.entire()).apply();
        if (motionTrace != null) {
            if (pendingMove != null)
                pendingMove.step().observed(pendingFrame,0,result.zones().size(),result.remaining(),reason);
            motionTrace.restored = sweep.restored();
            if (!keepResult) motionTrace.cancelled = true;
            motionTrace.end(reason,result);
        }
        sweep = null;
        wholeRow = null;
        pendingFrame = null;
        pendingGeometry = null;
        pendingMove = null;
        gesturePending = false;
        scrollBand = null;
        banner.setRefreshing(false);
        service.cancelDeliveryTimeout(expireSweep);
        removeGuards(touchGuards);
        touchGuards.clear();
        watch.suspend();
        if (!keepResult) return;
        long now = System.currentTimeMillis();
        var day = store.today(now);
        if (!day.date.equals(date)) { lastRefresh = new DeliveryZoneSweep.Result(java.util.Map.of(),false); return; }
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
            long finished = SystemClock.elapsedRealtime();
            passiveComparison = new DeliveryWindowReadAudit.PassiveComparison(
                    finished,currentWindow,lastAutomaticRead,result.zones());
            service.cancelDeliveryTimeout(endPassiveComparison);
            service.postDeliveryTimeout(endPassiveComparison,DeliveryWindowReadAudit.PassiveComparison.WINDOW_MS+100);
        }
        lastRefresh = result;
        saveSweep(day,result,false,sweepNames,now);
    }

    private void showWhileLoading(DeliveryProgress.Day day,DeliveryProgressReader.Reading reading,
                                  DeliveryProgressReader.Box viewport,long now) {
        showWhileLoading(day,reading,viewport,Map.of(),false,null,now);
    }

    private void showWhileLoading(DeliveryProgress.Day day,DeliveryProgressReader.Reading reading,
                                  DeliveryProgressReader.Box viewport,Map<String,DeliveryProgress.Zone> observed,
                                  boolean reviewable,String selected,long now) {
        lastRefresh = day.currentSweep(lastRefresh);
        if (lastRefresh != null && !lastRefresh.zones().isEmpty()) {
            showTracked(DeliveryProgressText.refreshed(lastRefresh,day,now,false),day,reading,viewport,
                    lastRefresh.zones(),lastRefresh.entire(),false,observed,reviewable,selected,now);
        } else showTracked(DeliveryProgressText.unreadable(day.paused()),day,reading,viewport,
                Map.of(),false,false,observed,reviewable,selected,now);
    }

    private void saveSweep(DeliveryProgress.Day day,DeliveryZoneSweep.Result result,boolean manual,
                           Map<String,String> names,long now) {
        int added = awaitingDefaultFilter ? 0 : store.startRound(day,result,names,now);
        if (added > 0) {
            var saved = store.today(now);
            lastRefresh = saved.currentSweep(saved.sweepSnapshot());
            lastRefreshManual = false;
            scanLoadWatch.reset();
            completionDiagnostic("갱신에서 새 물량 " + DeliveryProgressText.orders(added) + " 확인 · 다음 회전으로 합산 · 완료 추가 없음"
                    + (saved.restEndsAt(now) ? " · 회전 사이 자동 휴식" : ""));
            Toast.makeText(service,"새 물량 " + DeliveryProgressText.orders(added) + "을 오늘 물량에 더했어요."
                    + (saved.restEndsAt(now) ? "\n회전 사이 시간은 휴식으로 뺐어요." : ""),Toast.LENGTH_LONG).show();
            return;
        }
        result = day.confirmedSweep(result);
        lastRefresh = result;
        if (day.followupMode()) {
            if (day.observeAdditional(result.zones(),true) | day.rememberNames(names)) store.save(day);
            return;
        }
        boolean changed = day.offerInitialSweep(result,now);
        changed |= day.refreshRemaining(result.zones());
        var collected = new LinkedHashMap<String,String>();
        result.zones().keySet().forEach(key -> { if (names.containsKey(key)) collected.put(key,names.get(key)); });
        changed |= day.rememberNames(collected);
        if (!awaitingDefaultFilter) changed |= day.rememberSweepStarts(result);
        changed |= day.acceptSweepSnapshot(result,manual);
        if (day.sweepSnapshot() != null) {
            lastRefresh = day.sweepSnapshot();
            lastRefreshManual = day.manualSweepSnapshot();
        }
        if (changed) store.save(day);
    }

    private void seedFinishedViewport(DeliveryProgress.Day day,DeliveryProgress.Sample sample) {
        if (sample.zones().isEmpty() || sample.explicitZero()) return;
        if (awaitingDefaultFilter) return;
        boolean changed = watch.seedVerifiedViewport(day,sample);

        // Do not use earlier or off-screen sweep rows to establish continuity here.
        changed |= day.rememberVisibleRemaining(sample);
        if (changed) store.save(day);
        completionDiagnostic("훑기 종료 · 현재 화면의 안정된 " + sample.zones().size() + "개 구역을 새 판독 기준으로 연결");
    }

    /** True while the row is being read in place, or was saved that way; false hands over to the swiping sweep. */
    private boolean readWholeRow(AccessibilityNodeInfo root,DeliveryProgress.Day day,DeliveryProgressReader.Reading reading,
                                 DeliveryProgress.Sample sample,boolean defaultFilter,boolean loading,long uptime) {
        if (wholeRow == null) return false;
        int found = findCardRow(root,new ArrayList<>(),new int[1],0);
        if (found == ROW_NOT_FOUND && !loading && !sample.zones().isEmpty() || wholeRow.expired(uptime)) {
            wholeRow = null;
            nextFrameAt = uptime;
            completionDiagnostic("전체 카드 한 번에 읽기 안 됨 · 카드를 넘겨 확인");
            return false;
        }
        var names = new LinkedHashMap<String,String>();
        var zones = found == ROW_READ && defaultFilter && !awaitingDefaultFilter && !loading
                ? wholeRowZones(root,day,reading,sample.zones(),names) : null;
        if (!wholeRow.settled(zones,uptime)) { scheduleRecheck(DeliveryCardRow.STABLE_MS+20); return true; }
        wholeRow = null;
        sweepNames.putAll(names);
        sweep.acceptWholeRow(zones);
        completionDiagnostic("전체 카드 한 번에 읽음 · " + zones.size() + "개 구역 · "
                + DeliveryProgressText.orders(sweep.remaining()) + " · 화면 안 " + sample.zones().size() + "개와 일치");
        finishSweep(true,"전체 카드 한 번에 읽음");
        seedFinishedViewport(store.today(System.currentTimeMillis()),sample);
        return true;
    }

    /** Every zone card of the row, or null when the row is not fully readable or disagrees with the screen. */
    private Map<String,DeliveryProgress.Zone> wholeRowZones(AccessibilityNodeInfo root,DeliveryProgress.Day day,
            DeliveryProgressReader.Reading reading,Map<String,DeliveryProgress.Zone> onScreenZones,Map<String,String> names) {
        var texts = new ArrayList<List<String>>();
        if (findCardRow(root,texts,new int[1],0) != ROW_READ) return null;
        var onScreen = new ArrayList<>(reading.cards());
        onScreen.addAll(reading.clippedCards());
        var cards = DeliveryCardRow.cards(texts,onScreen);
        if (cards == null) return null;
        var scanned = new ArrayList<String>();
        for (var card : cards) scanned.add(store.token(day.date,card.name(),card.schedule()));
        var zones = DeliveryCardRow.zones(cards,scanned,day::canonicalZoneKey);
        if (zones == null || !zones.entrySet().containsAll(onScreenZones.entrySet())) return null;
        int index = 0;
        for (String key : zones.keySet()) names.put(key,cards.get(index++).name());
        return zones;
    }

    private static final int ROW_NOT_FOUND = 0, ROW_READ = 1, ROW_BROKEN = 2;

    /** Collects the texts of every card in 배달완료's own card list. Any missing child makes the row unusable. */
    private static int findCardRow(AccessibilityNodeInfo node,List<List<String>> cards,int[] visited,int depth) {
        if (++visited[0] > 600 || depth > 42) return ROW_NOT_FOUND;
        CharSequence owner = node.getPackageName();
        if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return ROW_NOT_FOUND;
        String id = node.getViewIdResourceName();
        if (id != null && id.substring(id.lastIndexOf('/')+1).equals("cmptTmListUl")) {
            var loose = new ArrayList<String>();
            for (int i=0;i<node.getChildCount();i++) {
                var card = node.getChild(i);
                if (card == null) return ROW_BROKEN;
                try {
                    var texts = new ArrayList<String>();
                    if (!cardTexts(card,texts,0)) return ROW_BROKEN;
                    if (card.getChildCount() == 0) {
                        // Some pages list a card's name, time and count as plain neighbours.
                        loose.addAll(texts);
                        if (!CardRowCheck.whole(loose)) continue;
                        texts = new ArrayList<>(loose);
                        loose.clear();
                    } else if (!loose.isEmpty()) return ROW_BROKEN;
                    cards.add(texts);
                } finally { card.recycle(); }
            }
            return loose.isEmpty() ? ROW_READ : ROW_BROKEN;
        }
        for (int i=0;i<node.getChildCount();i++) {
            var child = node.getChild(i);
            if (child == null) continue;
            try {
                int found = findCardRow(child,cards,visited,depth+1);
                if (found != ROW_NOT_FOUND) return found;
            } finally { child.recycle(); }
        }
        return ROW_NOT_FOUND;
    }

    private static boolean cardTexts(AccessibilityNodeInfo node,List<String> texts,int depth) {
        if (depth > 6 || texts.size() > 12) return false;
        if (node.getChildCount() == 0) {
            CharSequence text = node.getText();
            if (text == null || text.length() == 0) text = node.getContentDescription();
            if (text != null && !text.toString().isBlank()) texts.add(text.toString());
            return true;
        }
        for (int i=0;i<node.getChildCount();i++) {
            var child = node.getChild(i);
            if (child == null) return false;
            try { if (!cardTexts(child,texts,depth+1)) return false; }
            finally { child.recycle(); }
        }
        return true;
    }

    private void advanceSweep(AccessibilityNodeInfo root, DeliveryProgressReader.Reading reading,
                              DeliveryProgressReader.Box viewport, DeliveryProgress.Sample sample,
                              DeliverySwipeProbe.Snapshot geometry, List<DeliveryZoneSweep.Entry> edges, long uptime) {
        var band = geometry.band();
        if (uptime >= deadline) { finishSweep(true,"전체 갱신 제한 시간"); return; }
        if (gesturePending || uptime < nextFrameAt) return;
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF))
            lastAutomaticRead = new DeliveryWindowReadAudit.PassiveComparison.Read(currentWindow,uptime,geometry,sample.zones());
        if (sample.zones().isEmpty()) {
            if (pendingMove != null) awaitMissingMoveFrame(uptime,"이동 후 묶인 카드 없음");
            else {
                pendingFrame = null;
                if (uptime - nextFrameAt >= EMPTY_LIMIT_MS) finishSweep(true,"첫 화면 카드 판독 실패");
            }
            return;
        }
        ScrollTarget target = findTarget(root, reading, viewport, band, 0);
        try {
            boolean all = sample.allZones();
            boolean left = all || maxScrollX > 0 && scrollX == 0 || target != null && target.leftEdge(reading.cards());
            boolean right = all || maxScrollX > 0 && scrollX == maxScrollX || target != null && target.rightEdge(reading.cards());
            var railBox = target == null ? band : target.box();
            boolean wholeRow = DeliveryProgressPlacement.wholeRowInView(reading.cards(),reading.clippedCards(),railBox);
            left |= wholeRow;
            right |= wholeRow;
            boolean shortEnd = false;
            if (pendingMove != null && pendingMove.swipe() && pendingMove.requested() && !pendingMove.fling()
                    && DeliverySwipeProbe.stoppedShort(pendingMove.step().probe.before(),geometry,pendingMove.direction(),
                    lastSwipeTravel,DeliveryProgressPlacement.cardPitch(reading.cards()),geometryTolerance())
                    && DeliveryProgressPlacement.endInView(reading.cards(),reading.clippedCards(),railBox,
                    pendingMove.direction(),geometryTolerance())) {
                // The strip moved less than the finger and its end is visible: this side is the end.
                shortEnd = true;
                if (pendingMove.direction() == DeliveryZoneSweep.Move.LEFT) left = true;
                else right = true;
            }
            if (pendingMove != null && pendingMove.swipe() && pendingMove.requested() && pendingMove.fling()
                    && DeliverySwipeProbe.sameGeometry(pendingMove.step().probe.before(),geometry,geometryTolerance())
                    && DeliveryProgressPlacement.flushEnd(reading.cards(),reading.clippedCards(),railBox,
                    pendingMove.direction(),geometryTolerance())) {
                // A flick left every card in place and the outermost card is flush with the rail: this side is the end.
                shortEnd = true;
                if (pendingMove.direction() == DeliveryZoneSweep.Move.LEFT) left = true;
                else right = true;
            }
            var entries = new ArrayList<DeliveryZoneSweep.Entry>();
            var keys = new ArrayList<>(sample.zones().keySet());
            for (int i=0;i<reading.cards().size() && i<keys.size();i++) {
                String key = keys.get(i);
                entries.add(new DeliveryZoneSweep.Entry(key,sample.zones().get(key),reading.cards().get(i).column()));
            }
            int columns = all ? keys.size() : target == null ? -1 : target.columns();
            boolean coveredRow = DeliveryProgressPlacement.rowHasNoHole(reading.cards());
            var first = reading.cards().get(0).box();
            var last = reading.cards().get(reading.cards().size()-1).box();
            var rail = target == null ? band : target.box();
            boolean atLeft = rail != null && first.left()-rail.left() <= first.width()/2 || wholeRow;
            boolean atRight = rail != null && rail.right()-last.right() <= last.width()/2
                    || shortEnd && pendingMove.direction() == DeliveryZoneSweep.Move.RIGHT || wholeRow;
            var frame = new DeliveryZoneSweep.Frame(entries,left,right,columns,coveredRow,atLeft,atRight,edges);
            if (!frame.equals(pendingFrame)) pendingSince = uptime;
            if (!DeliverySwipeProbe.sameGeometry(geometry,pendingGeometry,2)) {
                pendingGeometrySince = uptime;
                pendingGeometry = geometry;
            }
            pendingFrame = frame;
            long stableFor = uptime - Math.max(pendingSince,pendingGeometrySince);
            long quietFor = uptime - Math.max(nextFrameAt,lastStripMotionAt);
            DeliveryZoneSweep.Move move;
            String endReason = "자동 순회 종료";
            if (pendingMove != null) {
                var previous = pendingMove;
                previous.step().probe.observe(geometry);
                boolean sameCards = previous.before().equals(frame.keys());
                if (sameCards) previous.step().repeatedReads++;
                if (sameCards && stableFor >= DeliveryZoneSweep.SETTLE_MS && quietFor >= DeliveryZoneSweep.QUIET_MS)
                    sweep.updateKnown(frame);
                boolean edge = previous.direction() == DeliveryZoneSweep.Move.LEFT ? left : right;
                var decision = DeliveryZoneSweep.afterMove(previous.requested(), uptime - nextFrameAt,
                        stableFor,quietFor,previous.before(),frame);
                // The strip stopped short with this side's end in view (shortEnd above): once the cards have
                // been still for a while, take the end without waiting out the whole limit.
                if (decision == DeliveryZoneSweep.ReadDecision.WAIT && shortEnd && sameCards
                        && stableFor >= DeliveryZoneSweep.SETTLE_MS && quietFor >= DeliveryZoneSweep.QUIET_MS
                        && uptime - nextFrameAt >= SHORT_END_MS)
                    decision = DeliveryZoneSweep.ReadDecision.SAME;
                if (decision == DeliveryZoneSweep.ReadDecision.WAIT
                        || !previous.requested() && (stableFor < DeliveryZoneSweep.SETTLE_MS
                        || quietFor < DeliveryZoneSweep.QUIET_MS) && uptime - nextFrameAt < DeliveryZoneSweep.POST_MOVE_LIMIT_MS)
                    return;
                if (decision == DeliveryZoneSweep.ReadDecision.EMPTY) {
                    finishSweep(true,"이동 후 카드가 제한 시간 안에 안정되지 않음");
                    return;
                }
                if (decision == DeliveryZoneSweep.ReadDecision.UNEXPECTED) {
                    finishSweep(true,"이동 요청이 거부됐으나 카드가 바뀌어 중단 · 입력 주체 미확인");
                    return;
                }
                pendingMove = null;
                boolean changed = decision == DeliveryZoneSweep.ReadDecision.CHANGED;
                if (previous.requested()) {
                    if (previous.swipe()) { if (changed) motionTrace.swipeChanged++; else motionTrace.swipeUnchanged++; }
                    else { if (changed) motionTrace.nodeChanged++; else motionTrace.nodeUnchanged++; }
                }
                if (!changed && !edge && !previous.swipe()) {
                    previous.step().observed(frame,0,sweep.count(),sweep.remaining(),"같은 카드만 조회 · 가로 스와이프 재시도");
                    beginSwipe(previous.direction(),frame,reading.cards(),viewport,geometry,uptime,sweepFling);
                    return;
                }
                if (!changed && !edge && previous.requested() && previous.swipe()
                        && uptime-pendingGeometrySince >= DeliveryZoneSweep.SETTLE_MS
                        && DeliverySwipeProbe.movedInDirection(previous.step().probe.before(),geometry,previous.direction(),geometryTolerance())
                        && geometryRetries.add(new GeometryAttempt(previous.direction(),frame.keys()))) {
                    // The row actually traveled even though no new ID is visible yet. Retry once from
                    // this position. Geometry never adds an ID or proves an endpoint.
                    previous.step().observed(frame,0,sweep.count(),sweep.remaining(),"같은 구역의 가로 좌표 이동 확인 · 한 번 더 판독 시도");
                    beginSwipe(previous.direction(),frame,reading.cards(),viewport,geometry,uptime,previous.fling());
                    return;
                }
                if (!changed && !edge && previous.requested() && previous.swipe() && !previous.fling()) {
                    // A slow drag can spring back on a paging strip. Flick once across the row before
                    // treating this direction as blocked; the flick alone never proves an end.
                    previous.step().observed(frame,0,sweep.count(),sweep.remaining(),"같은 카드만 확인 · 빠른 넘김으로 한 번 더 시도");
                    beginSwipe(previous.direction(),frame,reading.cards(),viewport,geometry,uptime,true);
                    return;
                }
                if (changed && previous.swipe() && previous.fling()) sweepFling = true;
                int added = changed ? sweep.newCards(frame) : 0;
                move = !changed && !edge ? sweep.blocked(frame) : sweep.accept(frame);
                endReason = changed ? "새 카드 판독 후 순회 종료" : edge ? "별도 근거로 끝 확인"
                        : previous.requested() ? "이동 요청 후 같은 카드만 확인" : "이동 수단 없음";
                previous.step().observed(frame,added,sweep.count(),sweep.remaining(),
                        changed ? "구역 순서 변경" : edge ? "같은 구역 순서 · 별도 끝 근거 확인"
                                : "같은 구역 순서 · 끝으로 처리하지 않음");
            } else {
                if (stableFor < DeliveryZoneSweep.SETTLE_MS) return;
                motionTrace.initial(frame);
                move = sweep.accept(frame);
            }
            motionTrace.leftConfirmed |= left;
            motionTrace.rightConfirmed |= right;
            if (sweep.done()) {
                finishSweep(true,sweep.result().entire()
                        ? sweep.restored() ? "전체 집계 완료 · 원위치 확인" : "전체 집계 완료 · 원위치 미확인 · " + endReason
                        : endReason);
                if (stableFor >= DeliveryZoneSweep.SETTLE_MS) seedFinishedViewport(store.today(System.currentTimeMillis()),sample);
                return;
            }
            if (move != DeliveryZoneSweep.Move.NONE) {
                if (target == null) motionTrace.targetMissing++;
                else motionTrace.targetFound++;
                scrollBand = band;
                scrollX = maxScrollX = -1;
                lastStripMotionAt = -1;
                boolean accepted = false;
                try { accepted = target != null && target.move(move); }
                catch (RuntimeException ignored) { }
                if (accepted) {
                    motionTrace.nodeAccepted++;
                    var step = motionTrace.start(move,"접근성",frame);
                    initProbe(step,geometry);
                    step.request = "요청 수락";
                    pendingMove = new PendingMove(move,frame.keys(),false,true,step,false);
                    pendingFrame = null;
                    pendingGeometry = null;
                    nextFrameAt = uptime + 500;
                } else {
                    if (target != null) motionTrace.nodeRejected++;
                    var step = motionTrace.start(move,"접근성",frame);
                    step.request = target != null ? "요청 거부" : "가로 대상 없음";
                    step.observed(frame,0,sweep.count(),sweep.remaining(),"가로 스와이프 재시도");
                    beginSwipe(move,frame,reading.cards(),viewport,geometry,uptime,sweepFling);
                }
            }
        } finally {
            if (target != null) target.node().recycle();
        }
    }

    void onStripScroll(AccessibilityEvent event) {
        long uptime = SystemClock.elapsedRealtime();
        if (sweep == null && manualScan == null && event.getWindowId() == currentWindow && ordinaryCardBand != null) {
            int delta = Build.VERSION.SDK_INT >= 28 ? event.getScrollDeltaX() : -1;
            var bounds = eventSourceBounds(event);
            boolean fromStrip = DeliverySwipeProbe.source(ordinaryCardBand,bounds,bounds != null)
                    == DeliverySwipeProbe.Source.STRIP;
            if ((delta != -1 && delta != 0) || fromStrip) {
                lastReviewAllowed = false;
                watch.interruptLastCard(true);
                if (!serverWatchFollowup || fromStrip) resetServerWatch();
                if (fromStrip) {
                    clearPhotoCompletion("구역 카드 줄 스크롤 확인");
                    followupScanWatch.reset();
                }
                service.cancelDeliveryTimeout(serverResultRead);
                addedParcelWatch.reset();
            }
        }
        if (sweep == null && passiveComparison != null && event.getWindowId() == currentWindow)
            passiveComparison.scroll(uptime);
        boolean automatic = sweep != null && scrollBand != null;
        boolean manual = sweep == null && manualProbe != null && manualCaptureUntil > uptime;
        if ((!automatic && !manual) || event.getWindowId() != currentWindow) return;
        if (automatic) motionTrace.windowScrollEvents++;
        var band = automatic ? scrollBand : manualProbe.before().band();
        var source = event.getSource();
        DeliveryProgressReader.Box bounds = null;
        boolean sameOwner = false;
        try {
            if (source != null) {
                var rect = new Rect();
                source.getBoundsInScreen(rect);
                bounds = new DeliveryProgressReader.Box(rect.left,rect.top,rect.right,rect.bottom);
                sameOwner = source.getWindowId() == currentWindow && source.getPackageName() != null
                        && DeliveryService.MALPS.contentEquals(source.getPackageName());
            }
            var origin = DeliverySwipeProbe.source(band,bounds,sameOwner);
            if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF)) {
                var evidence = new DeliverySwipeProbe.Event(origin,bounds,event.getScrollX(),event.getMaxScrollX(),
                        Build.VERSION.SDK_INT >= 28 ? event.getScrollDeltaX() : null,
                        Build.VERSION.SDK_INT >= 28 ? event.getScrollDeltaY() : null);
                if (manual) {
                    manualLastEvent = uptime;
                    manualProbe.event(evidence);
                } else if (pendingMove != null) pendingMove.step().probe.event(evidence);
            }
            if (automatic && origin == DeliverySwipeProbe.Source.STRIP) {
                lastStripMotionAt = uptime;
                motionTrace.scrollEvents++;
                if (event.getMaxScrollX() > 0 && event.getScrollX() >= 0 && event.getScrollX() <= event.getMaxScrollX()) {
                    scrollX = event.getScrollX();
                    maxScrollX = event.getMaxScrollX();
                } else scrollX = maxScrollX = -1;
            }
        } finally { if (source != null) source.recycle(); }
    }

    private void initProbe(DeliveryZoneSweep.MotionTrace.Step step, DeliverySwipeProbe.Snapshot geometry) {
        step.geometryTolerance = geometryTolerance();
        step.probe = new DeliverySwipeProbe.Trial(geometry);
        if ("parser-staging".equals(BuildConfig.PARSER_RULES_REF))
            step.windowRead = new DeliveryWindowReadAudit.Comparison(lastWindowRead);
    }

    private void beginSwipe(DeliveryZoneSweep.Move direction, DeliveryZoneSweep.Frame frame,
                            List<DeliveryProgressReader.Card> cards, DeliveryProgressReader.Box view,
                            DeliverySwipeProbe.Snapshot geometry, long uptime, boolean fling) {
        var band = geometry.band();
        var step = motionTrace.start(direction,fling ? "빠른 가로 넘김" : "가로 스와이프",frame);
        initProbe(step,geometry);
        pendingMove = new PendingMove(direction,frame.keys(),true,false,step,fling);
        pendingFrame = null;
        pendingGeometry = null;
        nextFrameAt = uptime + 450;
        scrollBand = band;
        scrollX = maxScrollX = -1;
        lastStripMotionAt = -1;
        float density = service.getResources().getDisplayMetrics().density;
        var drag = DeliveryProgressPlacement.cardSwipe(band,cards,Math.max(5,Math.round(9*density)),Math.round(44*density));
        int edge = gestureEdge(density), width = service.getResources().getDisplayMetrics().widthPixels;
        var swipe = fling ? DeliveryProgressPlacement.flingSwipe(drag,edge,width-edge) : drag;
        lastSwipeTravel = swipe == null ? 0 : swipe.rightX()-swipe.leftX();
        if (swipe == null || !setTouchGuards(DeliveryProgressPlacement.touchGuardPieces(view,swipe.passage()))) {
            motionTrace.swipeRejected++;
            step.request = "안전한 스와이프 영역 없음";
            return;
        }
        var current = sweep;
        int window = currentWindow;
        gesturePending = true;
        service.postDeliveryTimeout(() -> dispatchCardSwipe(swipe,direction,view,current,window,fling),55);
    }

    /** Width kept clear at each screen edge so a stroke is never read as the system back gesture. */
    private int gestureEdge(float density) {
        int edge = Math.round(56*density);
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                var insets = service.getSystemService(WindowManager.class).getCurrentWindowMetrics()
                        .getWindowInsets().getInsets(WindowInsets.Type.systemGestures());
                edge = Math.max(edge,Math.max(insets.left,insets.right)+Math.round(8*density));
            } catch (RuntimeException unavailable) { /* Keep the fixed margin. */ }
        }
        return edge;
    }

    private void dispatchCardSwipe(DeliveryProgressPlacement.Swipe swipe, DeliveryZoneSweep.Move direction,
                                   DeliveryProgressReader.Box view, DeliveryZoneSweep current, int window,
                                   boolean fling) {
        if (sweep != current || !gesturePending) return;
        int start = direction == DeliveryZoneSweep.Move.RIGHT ? swipe.rightX() : swipe.leftX();
        int end = direction == DeliveryZoneSweep.Move.RIGHT ? swipe.leftX() : swipe.rightX();
        try {
            if (!deliveryPage || currentWindow != window || !view.equals(viewport()) || coveredByActiveWindow()) {
                finishSweep(false,"스와이프 전 화면 또는 창이 바뀜");
                return;
            }
            var root = service.getRootInActiveWindow();
            if (root == null) { finishSweep(true,"스와이프 전 화면 재확인 실패"); return; }
            try {
                if (root.getWindowId() != window || root.getPackageName() == null
                        || !DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                    finishSweep(false,"스와이프 전 대상 창이 바뀜"); return;
                }
                var tree = new Tree(view,false).read(root,0);
                if (tree == null || !hasDeliveryHeading(tree,view)) {
                    finishSweep(true,"스와이프 전 배달완료 화면 재확인 실패"); return;
                }
                var row = DeliveryProgressReader.diagnosticBand(tree,view);
                var cards = DeliveryProgressReader.read(tree,view).cards();
                float density = service.getResources().getDisplayMetrics().density;
                var live = DeliveryProgressPlacement.cardSwipe(row,cards,Math.max(5,Math.round(9*density)),Math.round(44*density));
                boolean safe = DeliveryProgressPlacement.swipeInsideRow(swipe,row,live == null ? null : live.passage());
                pendingMove.step().path(row,start,end,swipe.y(),safe);
                if (!safe) {
                    motionTrace.swipeRejected++;
                    pendingMove.step().request = "카드 줄 좌표 재검증 실패";
                    finishSweep(true,"카드 줄을 벗어나거나 위치 불명확 · 스와이프 미실행");
                    return;
                }
            } finally { root.recycle(); }
            var path = new Path();
            path.moveTo(start,swipe.y());
            path.lineTo(end,swipe.y());
            var gesture = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(path,0,fling ? FLING_MS : DRAG_MS)).build();
            var callback = new AccessibilityService.GestureResultCallback() {
                @Override public void onCompleted(GestureDescription completed) {
                    if (sweep != current || pendingMove == null) return;
                    pendingMove.step().request = "입력 전달 완료";
                    swipeReturned(current,view);
                }
                @Override public void onCancelled(GestureDescription cancelled) {
                    if (sweep == current && pendingMove != null) {
                        pendingMove.step().request = "시스템 콜백 취소";
                        finishSweep(false,"스와이프 콜백 취소 · 사용자 터치 여부 미확인");
                    }
                }
            };
            if (service.dispatchGesture(gesture,callback,null)) {
                motionTrace.swipeAccepted++;
                pendingMove.step().request = "요청 수락";
                pendingMove = new PendingMove(direction,pendingMove.before(),true,true,pendingMove.step(),fling);
            }
            else {
                motionTrace.swipeRejected++;
                pendingMove.step().request = "요청 거부";
                swipeReturned(current,view);
            }
        } catch (RuntimeException unavailable) {
            if (sweep == current && pendingMove != null) {
                motionTrace.swipeRejected++;
                pendingMove.step().request = "요청 예외";
                swipeReturned(current,view);
            }
        }
    }

    private void swipeReturned(DeliveryZoneSweep current, DeliveryProgressReader.Box view) {
        if (sweep != current) return;
        gesturePending = false;
        if (!guardTouches(view)) { finishSweep(true,"스와이프 후 터치 보호 복구 실패"); return; }
        nextFrameAt = SystemClock.elapsedRealtime()+450;
        service.requestDeliveryRead();
    }

    private record ScrollTarget(AccessibilityNodeInfo node, DeliveryProgressReader.Box box, int left, int right,
                                int columns, boolean directional) {
        boolean leftEdge(List<DeliveryProgressReader.Card> cards) {
            return directional && right != 0 && left == 0 || columns > 0 && cards.stream().anyMatch(card -> card.column() == 0);
        }
        boolean rightEdge(List<DeliveryProgressReader.Card> cards) {
            return directional && left != 0 && right == 0 || columns > 0 && cards.stream().anyMatch(card -> card.column() == columns - 1);
        }
        boolean move(DeliveryZoneSweep.Move direction) {
            int action = direction == DeliveryZoneSweep.Move.LEFT ? left : right;
            return action != 0 && node.performAction(action);
        }
    }

    @SuppressWarnings("deprecation")
    private static ScrollTarget findTarget(AccessibilityNodeInfo node, DeliveryProgressReader.Reading reading,
                                           DeliveryProgressReader.Box view, DeliveryProgressReader.Box band, int depth) {
        if (depth > 30 || !node.isVisibleToUser() || !DeliveryService.MALPS.contentEquals(
                node.getPackageName() == null ? "" : node.getPackageName())) return null;
        var rect = new Rect();
        node.getBoundsInScreen(rect);
        var box = new DeliveryProgressReader.Box(rect.left,rect.top,rect.right,rect.bottom);
        if (!box.visibleIn(view) || box.top() >= reading.headerBottom()) return null;
        var list = node.getActionList();
        var collection = node.getCollectionInfo();
        int columns = collection != null && collection.getRowCount() == 1 ? collection.getColumnCount() : -1;
        CharSequence cls = node.getClassName();
        var a = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT;
        var b = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT;
        boolean directional = list.contains(a) || list.contains(b);
        boolean generic = list.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
                || list.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        boolean horizontal = columns > 1 || directional
                || cls != null && cls.toString().endsWith("HorizontalScrollView");
        boolean boundedGeneric = generic && band != null && box.top() >= band.top()
                && box.bottom() <= band.bottom() && box.width()*2L >= band.width()
                && !list.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP)
                && !list.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN);
        ScrollTarget found = null;
        if ((horizontal || boundedGeneric) && box.height() * 4L <= view.height() && box.width() * 2L >= view.width()
                && box.bottom() <= reading.headerBottom() && reading.cards().stream().allMatch(card ->
                card.box().visibleIn(box) && card.box().top() >= box.top() && card.box().bottom() <= box.bottom())) {
            int left = action(list,a,AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            int right = action(list,b,AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if (left != 0 || right != 0 || columns > 1)
                found = new ScrollTarget(AccessibilityNodeInfo.obtain(node),box,left,right,columns,directional);
        }
        for (int i=0;i<node.getChildCount();i++) {
            var child = node.getChild(i);
            if (child == null) continue;
            ScrollTarget other;
            try { other = findTarget(child,reading,view,band,depth+1); }
            finally { child.recycle(); }
            if (other == null) continue;
            if (found == null) found = other;
            else {
                // Prefer the tighter enclosing strip. Both candidates have already been constrained to the header.
                if (other.box().width() * (long) other.box().height() < found.box().width() * (long) found.box().height()) {
                    found.node().recycle();
                    found = other;
                } else other.node().recycle();
            }
        }
        return found;
    }

    private static int action(List<AccessibilityNodeInfo.AccessibilityAction> actions,
                              AccessibilityNodeInfo.AccessibilityAction directional,
                              AccessibilityNodeInfo.AccessibilityAction generic) {
        if (actions.contains(directional)) return directional.getId();
        return actions.contains(generic) ? generic.getId() : 0;
    }

    private static boolean hasDeliveryHeading(DeliveryProgressReader.Node node, DeliveryProgressReader.Box viewport) {
        return DeliveryProgressReader.deliveryHeading(node, viewport);
    }

    @SuppressWarnings("deprecation")
    private DeliveryProgressReader.Box viewport() {
        WindowManager manager = service.getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= 30) {
            var metrics = manager.getCurrentWindowMetrics();
            var bounds = metrics.getBounds();
            var insets = metrics.getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            return new DeliveryProgressReader.Box(bounds.left + insets.left, bounds.top + insets.top,
                    bounds.right - insets.right, bounds.bottom - insets.bottom);
        }
        var display = manager.getDefaultDisplay();
        var full = new android.graphics.Point();
        var usable = new android.graphics.Point();
        display.getRealSize(full);
        display.getSize(usable);
        var res = service.getResources();
        int statusId = res.getIdentifier("status_bar_height","dimen","android");
        int top = statusId == 0 ? 0 : res.getDimensionPixelSize(statusId);
        // Pre-30 display dimensions expose the horizontal exclusion but not its side.
        // Conservatively allow either side of a landscape navigation bar/cutout.
        int side = Math.max(0,full.x-usable.x);
        return new DeliveryProgressReader.Box(side,top,full.x-side,Math.min(full.y,usable.y));
    }

    /**
     * Reads the card row's texts whatever their horizontal place or size. Anything lying wholly above or below
     * the row, such as the parcel list, is skipped with its children.
     */
    private static void readRow(AccessibilityNodeInfo info,DeliveryProgressReader.Box band,
                                DeliveryCardDiagnostic.RowCards row,int[] visited,int depth) {
        if (++visited[0] > 800 || depth > 42) { row.limited(); return; }
        CharSequence owner = info.getPackageName();
        if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return;
        var rect = new Rect();
        info.getBoundsInScreen(rect);
        if (rect.bottom < band.top() || rect.top >= band.bottom()) return;
        int children = info.getChildCount();
        if (children == 0 && rect.top >= band.top() && rect.bottom <= band.bottom()
                && !info.isEditable() && !info.isPassword()) {
            var value = info.getText();
            if (value == null || value.length() == 0) value = info.getContentDescription();
            row.text(value,new DeliveryProgressReader.Box(rect.left,rect.top,rect.right,rect.bottom),band,
                    info.isVisibleToUser());
        }
        for (int i=0;i<children && visited[0] <= 800;i++) {
            var child = info.getChild(i);
            if (child == null) continue;
            try { readRow(child,band,row,visited,depth+1); }
            finally { child.recycle(); }
        }
    }

    /** A bounded diagnostic walk of the card row, including clipped/invisible provider nodes. */
    private static final class RawHeader {
        private final DeliveryProgressReader.Box band;
        private final boolean fresh;
        private int visited;
        private boolean limited;
        RawHeader(DeliveryProgressReader.Box band,boolean fresh) { this.band = band; this.fresh = fresh; }

        DeliveryProgressReader.Node read(AccessibilityNodeInfo info,int depth) {
            if (band == null) return null;
            if (++visited > 250 || depth > 24) { limited = true; return null; }
            CharSequence packageName = info.getPackageName();
            if (packageName == null || !DeliveryService.MALPS.contentEquals(packageName)) return null;
            var rect = new Rect();
            info.getBoundsInScreen(rect);
            var box = new DeliveryProgressReader.Box(rect.left,rect.top,rect.right,rect.bottom);
            if (box.height() > 0 && (box.bottom() <= band.top() || box.top() >= band.bottom())) return null;
            String text = "";
            if (box.width() > 0 && box.width()*2L <= band.width()
                    && box.top() >= band.top() && box.bottom() <= band.bottom()
                    && !info.isEditable() && !info.isPassword()) {
                var value = info.getText();
                if (value == null || value.length() == 0) value = info.getContentDescription();
                if (DeliveryProgressReader.diagnosticFields(value) != 0) text = value.toString().strip();
            }
            var children = new ArrayList<DeliveryProgressReader.Node>();
            for (int i=0;i<info.getChildCount() && !limited;i++) {
                var child = fresh && Build.VERSION.SDK_INT >= 33 ? info.getChild(i,0) : info.getChild(i);
                if (child == null) continue;
                try {
                    var value = read(child,depth+1);
                    if (value != null) children.add(value);
                } finally { child.recycle(); }
            }
            return new DeliveryProgressReader.Node(text,box,false,false,-1,-1,children);
        }
    }

    private static final class Tree {
        private final DeliveryProgressReader.Box viewport;
        private final boolean fresh;
        private final ArrayList<AuditNode> auditNodes;
        private int nodes;
        private boolean missingNodes;
        private record AuditNode(DeliveryProgressReader.Box box,int textMask,int descriptionMask,
                                 boolean visible,boolean usesDescription) {}
        Tree(DeliveryProgressReader.Box viewport, boolean diagnosing) { this(viewport,diagnosing,false); }
        Tree(DeliveryProgressReader.Box viewport, boolean diagnosing, boolean fresh) {
            this.viewport = viewport;
            this.fresh = fresh;
            auditNodes = diagnosing ? new ArrayList<>() : null;
        }

        DeliveryCardDiagnostic audit(DeliveryProgressReader.Box band) {
            var audit = new DeliveryCardDiagnostic();
            if (band == null || auditNodes == null) return audit;
            for (var node : auditNodes) {
                var box = node.box();
                int center = box.top() + box.height()/2;
                if (!box.visibleIn(band) || center < band.top() || center >= band.bottom()
                        || box.height() > band.height()) continue;
                if (box.left() < band.left() || box.right() > band.right()) audit.clipped();
                else audit.nodeMasks(node.textMask(),node.descriptionMask(),node.visible(),node.usesDescription());
            }
            if (missingNodes) audit.missingChild();
            return audit;
        }

        DeliveryProgressReader.Node read(AccessibilityNodeInfo info, int depth) {
            if (++nodes > 2000 || depth > 42) throw new IllegalStateException("Incomplete window");
            CharSequence owner = info.getPackageName();
            if (owner == null || !DeliveryService.MALPS.contentEquals(owner)) return null;
            boolean visible = info.isVisibleToUser();
            if (!visible && auditNodes == null) return null;
            var screen = new Rect();
            info.getBoundsInScreen(screen);
            var box = new DeliveryProgressReader.Box(screen.left, screen.top, screen.right, screen.bottom);
            if (depth > 0 && !box.visibleIn(viewport)) return null;
            String text = "";
            if (!info.isPassword() && !info.isEditable()) {
                CharSequence raw = info.getText();
                boolean usesDescription = raw == null || raw.length() == 0;
                boolean auditHere = auditNodes != null && box.width() > 0 && box.height() > 0
                        && box.top() >= viewport.top() && box.bottom() <= viewport.top()+viewport.height()/3;
                CharSequence description = usesDescription || auditHere ? info.getContentDescription() : null;
                if (auditHere) auditNodes.add(new AuditNode(box,DeliveryProgressReader.diagnosticFields(raw),
                        DeliveryProgressReader.diagnosticFields(description),visible,usesDescription));
                CharSequence value = usesDescription ? description : raw;
                if (value != null && value.length() <= 160) text = value.toString().strip();
            }
            if (!visible) return null;
            var collection = info.getCollectionInfo();
            int columns = collection != null && collection.getRowCount() == 1 ? collection.getColumnCount() : -1;
            var item = info.getCollectionItemInfo();
            int column = item != null && item.getRowIndex() == 0 && item.getColumnSpan() == 1 ? item.getColumnIndex() : -1;
            CharSequence name = info.getClassName();
            boolean horizontal = columns > 0 || name != null && name.toString().endsWith("HorizontalScrollView");
            if (!horizontal) {
                for (var action : info.getActionList())
                    if (action.equals(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT)
                            || action.equals(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT)) { horizontal = true; break; }
            }
            boolean selected = info.isSelected() || info.isCheckable() && info.isChecked() || item != null && item.isSelected();
            var children = new ArrayList<DeliveryProgressReader.Node>();
            for (int i = 0; i < info.getChildCount(); i++) {
                var child = fresh && Build.VERSION.SDK_INT >= 33 ? info.getChild(i,0) : info.getChild(i);
                if (child == null) { missingNodes = true; continue; }
                try {
                    var childNode = read(child, depth + 1);
                    if (childNode != null) children.add(childNode);
                } finally { child.recycle(); }
            }
            return new DeliveryProgressReader.Node(text, box, selected, horizontal, columns, column, children);
        }
    }
}
