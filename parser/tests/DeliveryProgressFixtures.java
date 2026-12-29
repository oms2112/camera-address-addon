package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.delivery.overlaytest.DeliveryProgress.ServerDeliveryWatch;
import org.json.JSONObject;

public final class DeliveryProgressFixtures {
    private static final String A = "a".repeat(64), B = "b".repeat(64), C = "c".repeat(64);
    private static final long START = Instant.parse("2026-12-13T03:00:00Z").toEpochMilli(), M = 60_000;
    private static final DeliveryProgressReader.Box VIEW = box(0,20,410,800);
    private static final DeliveryProgressText.ReviewScope FULL_STRIP = new DeliveryProgressText.ReviewScope(true,Set.of());
    private static int checks;

    public static void main(String[] args) throws Exception {
        extraction();
        numberNames();
        bannerRowsLeadWithTheCurrentZone();
        lastStillReadingLinksAPhotoOpenedLater();
        crowdedDeliveryScreen();
        clippedSiblingCardDoesNotDropVisibleCards();
        flatCardBandAndLoading();
        cardDiagnostic();
        cardsBesideTheScreenAreCounted();
        cardRowsAreComparedWithoutNames();
        completionLogKeepsDecisionsPastRoutineReads();
        oneTapSweep();
        safeSweepFallback();
        delayedRereadAfterCardSwipe();
        sweepIdentityAndQuantitiesAreIndependent();
        swipeGeometryIndependentOfEvents();
        freshWindowStagesDistinguishFilterFromProvider();
        passiveAfterSweepComparison();
        manualBrowseKeepsOnlyVerifiedZones();
        driverCanConfirmEntireManualBrowse();
        ordinaryDaysStayComplete();
        namedCardDiagnosticUsesOnlyAcceptedUpperCards();
        firstCompletionReachesTodayAndCalendar();
        consecutiveDeliveriesAndVanishingLastCard();
        footerFallbackAndLastConfirmedRemaining();
        refreshButtonOnlyWhenRemainingNeedsConfirmation();
        stagedProgressDesignUsesActualZoneStarts();
        completedKnownScopeShowsUnprefixedOneHundred();
        progressSurvivesClippedCardsAndPartialRepeatScans();
        expandedRowsStayInOrderAcrossCardScrolling();
        expandedBannerEstimatesFinishWithOffscreenCards();
        batchDeliveryFromAnOffscreenSweepZone();
        displayedProgressUsesRecordedCompletions();
        resumesCompletionAfterReadingTheWholeFilter();
        missedParcelKeepsOneZoneWithoutComparingSchedules();
        savedTodayCompletionRestoresWithoutAnotherRead();
        completionBannerPreferenceDoesNotChangeTheJournal();
        followupScanCancellationDoesNotInventDelivery();
        followupReceiptsResolveOnlyTheirOwnZone();
        followupScanKeepsOneParcelWhenTheZoneChanges();
        missingMultiParcelScanCanBeCancelled();
        oldPendingLastCardCanBeDiscardedWithoutACompletion();
        confirmedExtraDeliveryKeepsOriginalDeparture();
        secondRoundIsAddedToTheSameDay();
        secondRoundWaitsForProof();
        timeBetweenRoundsIsABreak();
        scansReopenAFinishedZone();
        scansAfterTheFinishJoinTheDay();
        everyScanOfABatchRaisesItsZone();
        wholeRowIsReadWithoutSwiping();
        sameZoneWithAnotherTimeSharesARow();
        lastParcelBesideTheScreenCompletesItself();
        temporaryScanCardIsNotCountedTwice();
        outsideBannerShowsSavedProgressWithoutPolling();
        outsideBannerExpansionFollowsScreenChangesOnly();
        bannerSettingsKeepBackgroundAndAnchorsSeparate();
        departureReportAndDirectEntryStaySeparate();
        initialLoadAndFirstCompletionAreIndependent();
        ongoingCardDecreasesSurviveChangingViewport();
        driverConfirmsDisappearingLastZoneOnce();
        lastParcelReviewWithWiderCardStrip();
        driverCanConfirmSeveralParcelsFromTheLastHouse();
        serverToastClosesOnlyTheSelectedDisappearingZone();
        serverReceiptClosesLeadingCardOnWideStrip();
        serverReceiptClosesLeadingCardWithFourRemaining();
        unselectedLastFrontCardClosesAfterPhoto();
        photoScreenReceiptSurvivesDeliveryListReturn();
        scanCancelledToastChangesOnlyRemaining();
        serverResultsCanUseACompleteRowWithoutSelection();
        durableSameZoneCompletionAcrossScreenVisits();
        visibleActionForTheLastOfSixteen();
        recordedThroughInterruptedProvider();
        deletedDayStartsAsPartial();
        firstDeliveryImmediatelyAfterSweep();
        firstDeliveryWithUnsettledNeighbors();
        freeBannerPlacement();
        tracking();
        briefWindowTransitions();
        pauseAndHistory();
        deliveryEndsAForgottenPause();
        reconciliation();
        staleDeliveryPageUnderAnotherTitle();
        preview(args);
        System.out.println(checks + " delivery progress checks passed");
    }

    private static void delayedRereadAfterCardSwipe() {
        var a = new DeliveryZoneSweep.Entry(A,z(4,null),0);
        var b = new DeliveryZoneSweep.Entry(B,z(5,null),1);
        var c = new DeliveryZoneSweep.Entry(C,z(1,null),2);
        var d = new DeliveryZoneSweep.Entry("d".repeat(64),z(11,null),3);
        var e = new DeliveryZoneSweep.Entry("e".repeat(64),z(5,null),4);
        var f = new DeliveryZoneSweep.Entry("f".repeat(64),z(10,null),5);
        var g = new DeliveryZoneSweep.Entry("1".repeat(64),z(4,null),6);
        var left = sweepFrame(true,false,7,a,b,c,d);
        var middle = sweepFrame(false,false,7,c,d,e,f);
        var right = sweepFrame(false,true,7,d,e,f,g);
        var sweep = new DeliveryZoneSweep();
        var trace = new DeliveryZoneSweep.MotionTrace();
        trace.initial(left);
        check(sweep.accept(left) == DeliveryZoneSweep.Move.RIGHT && sweep.count() == 4 && sweep.remaining() == 21,
                "initial viewport has four zones and 21 remaining");
        var step = trace.start(DeliveryZoneSweep.Move.RIGHT,"가로 스와이프",left);
        step.request = "입력 전달 완료";
        check(DeliveryZoneSweep.afterMove(true,100,0,100,left.keys(),null) == DeliveryZoneSweep.ReadDecision.WAIT,
                "an empty tree just after input delivery is transient");
        check(DeliveryZoneSweep.afterMove(true,1800,1000,800,left.keys(),left) == DeliveryZoneSweep.ReadDecision.WAIT,
                "the same stable card list still allows a later fresh tree");
        check(DeliveryZoneSweep.afterMove(true,2100,0,100,left.keys(),middle) == DeliveryZoneSweep.ReadDecision.WAIT,
                "a new tree during an animation is not accepted");
        check(DeliveryZoneSweep.afterMove(true,2500,400,200,left.keys(),middle) == DeliveryZoneSweep.ReadDecision.WAIT,
                "a recent strip movement delays even a repeated new tree");
        check(DeliveryZoneSweep.afterMove(true,2800,700,500,left.keys(),middle) == DeliveryZoneSweep.ReadDecision.CHANGED,
                "the delayed settled frame is accepted before requesting another swipe");
        int added = sweep.newCards(middle);
        check(sweep.accept(middle) == DeliveryZoneSweep.Move.RIGHT && added == 2 && sweep.count() == 6 && sweep.remaining() == 36,
                "same quantity in different zones stays distinct and overlapping zones are counted once");
        step.observed(middle,added,sweep.count(),sweep.remaining(),"새 카드 판독");
        var lastStep = trace.start(DeliveryZoneSweep.Move.RIGHT,"가로 스와이프",middle);
        check(DeliveryZoneSweep.afterMove(true,800,500,500,middle.keys(),right) == DeliveryZoneSweep.ReadDecision.CHANGED,
                "right endpoint includes the newly stable last zone");
        added = sweep.newCards(right);
        check(sweep.accept(right) == DeliveryZoneSweep.Move.LEFT && added == 1 && sweep.count() == 7 && sweep.remaining() == 40,
                "confirmed right edge still merges the last four parcels before restoring");
        lastStep.observed(right,added,sweep.count(),sweep.remaining(),"새 카드 판독");
        check(sweep.newCards(left) == 0 && sweep.accept(left) == DeliveryZoneSweep.Move.NONE && sweep.restored(),
                "restore is not a second merge");
        trace.end("전체 집계 완료 · 원위치 확인",sweep.result());
        check(sweep.result().entire() && sweep.result().visibleUpdate(
                Map.of(A,z(4,null),B,z(5,null),C,z(1,null),"d".repeat(64),z(11,null))).remaining() == 40,
                "restored viewport does not overwrite the full total");
        check(DeliveryZoneSweep.afterMove(true,3200,3000,3000,left.keys(),left) == DeliveryZoneSweep.ReadDecision.SAME
                && DeliveryZoneSweep.afterMove(true,3200,0,3000,left.keys(),null) == DeliveryZoneSweep.ReadDecision.EMPTY,
                "a stale list and an unreadable source at the deadline are distinct");
        check(DeliveryZoneSweep.afterMove(false,800,500,500,left.keys(),middle) == DeliveryZoneSweep.ReadDecision.UNEXPECTED,
                "movement without an accepted request is not attributed to the sweep");
        String diagnostic = trace.summary();
        check(diagnostic.contains("첫 화면 4구역·21건")
                && diagnostic.contains("보이는 4개·21건 → 4개·27건 · 추가 2개 · 누적 6개·36건")
                && diagnostic.contains("보이는 4개·27건 → 4개·30건 · 추가 1개 · 누적 7개·40건")
                && diagnostic.contains("종료 · 전체 집계 완료 · 원위치 확인")
                && !diagnostic.contains(A), "step-by-step diagnostics have counts but no card identities");
    }

    private static void sweepIdentityAndQuantitiesAreIndependent() {
        var a = new DeliveryZoneSweep.Entry(A,z(4,null),0);
        var b = new DeliveryZoneSweep.Entry(B,z(5,null),1);
        var c = new DeliveryZoneSweep.Entry(C,z(1,null),2);
        var d = new DeliveryZoneSweep.Entry("private-test-zone-d",z(11,null),3);
        var e = new DeliveryZoneSweep.Entry("private-test-zone-e",z(3,null),4);
        var f = new DeliveryZoneSweep.Entry("private-test-zone-f",z(6,null),5);
        var left = sweepFrame(true,false,6,a,b,c,d);
        var right = sweepFrame(false,true,6,c,d,e,f);
        var trace = new DeliveryZoneSweep.MotionTrace();
        var sweep = new DeliveryZoneSweep();
        trace.initial(left);
        check(sweep.accept(left) == DeliveryZoneSweep.Move.RIGHT && sweep.remaining() == 21,
                "first viewport is four zones totaling 21");
        var step = trace.start(DeliveryZoneSweep.Move.RIGHT,"가로 스와이프",left);
        check(DeliveryZoneSweep.afterMove(true,800,500,500,left.keys(),right) == DeliveryZoneSweep.ReadDecision.CHANGED,
                "four zones totaling 21 can still be a new page with two different identities");
        var reordered = sweepFrame(true,false,6,a,c,b,d);
        check(DeliveryZoneSweep.actuallyMoved(left.keys(),reordered) && sweep.newCards(reordered) == 0,
                "a changed left-to-right order is distinguishable from addition");
        int added = sweep.newCards(right);
        check(sweep.accept(right) == DeliveryZoneSweep.Move.LEFT && added == 2 && sweep.count() == 6
                && sweep.remaining() == 30 && sweep.result().entire(),"overlapping identities count once, even with equal page totals");
        step.observed(right,added,sweep.count(),sweep.remaining(),"구역 순서 변경");
        step.path(box(0,80,410,157),320,100,115,true);
        var corrected = sweepFrame(true,false,6,new DeliveryZoneSweep.Entry(A,z(2,null),0),b,c,d);
        check(corrected.samePlacement(left) && !DeliveryZoneSweep.actuallyMoved(left.keys(),corrected),
                "quantity-only changes do not reset stability or signal movement");
        check(sweep.accept(corrected) == DeliveryZoneSweep.Move.NONE && sweep.restored() && sweep.count() == 6
                && sweep.result().entire() && sweep.result().remaining() == 28,
                "revisited identities update quantities without duplicating rows or invalidating coverage");
        check(trace.summary().contains("A·B·C·D → C·D·E·F · 새 구역 2개")
                && trace.summary().contains("스와이프 px (320,115) → (100,115)")
                && !trace.summary().contains("private-test-zone"),"trace uses session-local aliases and numeric coordinates");

        var stale = new DeliveryZoneSweep();
        stale.accept(left);
        check(stale.blocked(corrected) == DeliveryZoneSweep.Move.NONE && !stale.restored()
                && !stale.result().entire() && stale.result().remaining() == 19,
                "same IDs give updated quantities, but delivery alone is neither edge nor restore evidence");
        var updated = stale.result().visibleUpdate(Map.of(A,z(1,null)));
        check(updated.zones().size() == 4 && !updated.entire() && updated.remaining() == 18,
                "a known partial page updates by ID without inflating or claiming full coverage");
    }

    private static void swipeGeometryIndependentOfEvents() {
        var band = box(0,70,410,155);
        var source = box(0,72,410,152);
        var parent = box(0,20,410,720);
        check(DeliverySwipeProbe.source(band,null,false) == DeliverySwipeProbe.Source.MISSING
                && DeliverySwipeProbe.source(band,source,true) == DeliverySwipeProbe.Source.STRIP
                && DeliverySwipeProbe.source(band,parent,true) == DeliverySwipeProbe.Source.CONTAINER
                && DeliverySwipeProbe.source(band,box(0,200,410,700),true) == DeliverySwipeProbe.Source.OTHER
                && DeliverySwipeProbe.source(band,source,false) == DeliverySwipeProbe.Source.OTHER_OWNER,
                "only a bounded strip source is trusted for a reported edge");
        var absent = new DeliverySwipeProbe.Event(DeliverySwipeProbe.Source.MISSING,null,0,0,-1,null);
        var zero = new DeliverySwipeProbe.Event(DeliverySwipeProbe.Source.STRIP,source,0,500,0,0);
        var horizontal = new DeliverySwipeProbe.Event(DeliverySwipeProbe.Source.CONTAINER,parent,195,500,40,0);
        check(absent.format().contains("x 미제공 / 최대 x 미제공 / Δx 미제공")
                && zero.format().contains("x 0 / 최대 x 500 / Δx 0px")
                && horizontal.format().contains("Δx 40px"),"unreported horizontal fields are not rendered as zero");
        var before = new DeliverySwipeProbe.Snapshot(band,List.of(
                new DeliverySwipeProbe.Spot(A,box(40,77,118,148)),
                new DeliverySwipeProbe.Spot(B,box(137,77,215,148)),
                new DeliverySwipeProbe.Spot(C,box(234,77,312,148))));
        var moved = new DeliverySwipeProbe.Snapshot(band,List.of(
                new DeliverySwipeProbe.Spot(A,box(12,77,90,148)),
                new DeliverySwipeProbe.Spot(B,box(109,77,187,148)),
                new DeliverySwipeProbe.Spot(C,box(206,77,284,148))));
        var relayout = new DeliverySwipeProbe.Snapshot(band,List.of(
                new DeliverySwipeProbe.Spot(A,box(12,83,90,154)),
                new DeliverySwipeProbe.Spot(B,box(109,83,187,154)),
                new DeliverySwipeProbe.Spot(C,box(206,83,284,154))));
        check(before.keys().equals(moved.keys()) && DeliverySwipeProbe.shift(before,moved,4) == -28
                && DeliverySwipeProbe.movedInDirection(before,moved,DeliveryZoneSweep.Move.RIGHT,4)
                && !DeliverySwipeProbe.movedInDirection(before,moved,DeliveryZoneSweep.Move.LEFT,4),
                "the same IDs can translate together in the intended direction without a strip event");
        check(!DeliverySwipeProbe.movedInDirection(before,before,DeliveryZoneSweep.Move.RIGHT,4)
                && DeliverySwipeProbe.shift(before,relayout,4) == null
                && DeliverySwipeProbe.shift(before,new DeliverySwipeProbe.Snapshot(band,moved.spots().subList(0,1)),4) == null,
                "stationary cards, layout changes and a single matching card cannot trigger a retry");
        var trial = new DeliverySwipeProbe.Trial(before);
        var trace = new DeliveryZoneSweep.MotionTrace();
        trial.event(horizontal);
        trial.event(absent);
        trial.observe(moved);
        String evidence = trial.format(trace::aliasFor,4);
        check(evidence.contains("A[40,77–118,148]") && evidence.contains("A[12,77–90,148]")
                && evidence.contains("가로 이동 -28px · 이벤트 2회") && evidence.contains("카드 줄을 포함한 큰 영역")
                && !evidence.contains(A), "manual and automatic trial output uses only repeatable aliases, coordinates and event fields");
    }

    private static void freshWindowStagesDistinguishFilterFromProvider() {
        var band = box(0,56,410,159);
        var a = new DeliverySwipeProbe.Spot(A,box(9,75,98,150));
        var b = new DeliverySwipeProbe.Spot(B,box(108,75,197,150));
        var c = new DeliverySwipeProbe.Spot(C,box(206,75,295,150));
        var d = new DeliverySwipeProbe.Spot("private-d",box(304,75,393,150));
        var e = new DeliverySwipeProbe.Spot("private-e",box(401,75,485,150));
        var f = new DeliverySwipeProbe.Spot("private-f",box(298,75,387,150));
        var first = new DeliverySwipeProbe.Snapshot(band,List.of(a,b,c,d));
        var newRaw = new DeliverySwipeProbe.Snapshot(band,List.of(a,b,c,d,e));
        var moved = new DeliverySwipeProbe.Snapshot(band,List.of(c,d,e,f));
        String source = "지정 창 새 루트 · 캐시·선조회 끔";
        var before = new DeliveryWindowReadAudit.Frame("이동 전 활성 루트",17,null,null,40,first,first,first,"형제");
        var unchanged = new DeliveryWindowReadAudit.Frame(source,17,true,true,40,first,first,first,"형제");
        var range = new DeliveryWindowReadAudit.Frame(source,17,true,true,43,newRaw,first,first,"형제");
        var filter = new DeliveryWindowReadAudit.Frame(source,17,true,true,43,newRaw,newRaw,first,"형제");
        var accepted = new DeliveryWindowReadAudit.Frame(source,17,true,true,41,moved,moved,moved,"형제");
        check(DeliveryWindowReadAudit.outcome(before,unchanged).contains("후보와 채택 순서·좌표 동일")
                && DeliveryWindowReadAudit.outcome(before,range).contains("범위 적용 전 후보가 바뀌었으나")
                && DeliveryWindowReadAudit.outcome(before,filter).contains("카드 필터 전 후보가 바뀌었으나")
                && DeliveryWindowReadAudit.outcome(before,accepted).contains("최종 판독 구역 순서 변경"),
                "new root versus same candidates, viewport drop, filter drop and accepted IDs are separate");
        var compare = new DeliveryWindowReadAudit.Comparison(before);
        compare.failure("창 ID 미확인");
        compare.add(unchanged);
        compare.add(unchanged);
        compare.add(range);
        compare.add(filter);
        compare.add(accepted);
        var trace = new DeliveryZoneSweep.MotionTrace();
        String report = compare.report(trace::aliasFor);
        check(report.contains("활성 미확인 / 포커스 미확인") && report.contains("캐시·선조회 끔 · 창 17")
                && report.contains("동일 조회 1회") && report.contains("창 ID 미확인")
                && report.contains("범위 적용 전") && report.contains("카드 필터 전") && report.contains("채택")
                && !report.contains("private-") && !report.contains(A), "fresh window diagnostics are bounded, anonymous and explicit");
        var raw = root(group(0,65,410,180,text("가상 구역 외부, 09~11시, 10",401,77,487,151)));
        check(DeliveryProgressReader.diagnosticRawCards(raw,band).stream().anyMatch(card -> card.remaining() == 10)
                && DeliveryProgressReader.read(raw,VIEW).cards().isEmpty(),
                "a real range-excluded candidate is observable without admitting it into pickup counts");
    }

    private static void passiveAfterSweepComparison() {
        var band = box(0,56,410,159);
        var left = new DeliverySwipeProbe.Snapshot(band,List.of(
                new DeliverySwipeProbe.Spot(A,box(8,75,96,150)), new DeliverySwipeProbe.Spot(B,box(107,75,195,150)),
                new DeliverySwipeProbe.Spot(C,box(205,75,293,150)), new DeliverySwipeProbe.Spot("d",box(303,75,391,150))));
        var middle = new DeliverySwipeProbe.Snapshot(band,List.of(
                new DeliverySwipeProbe.Spot(C,box(8,75,96,150)), new DeliverySwipeProbe.Spot("d",box(107,75,195,150)),
                new DeliverySwipeProbe.Spot("e",box(205,75,293,150)), new DeliverySwipeProbe.Spot("f",box(303,75,391,150))));
        var startZones = Map.of(A,z(4,null),B,z(5,null),C,z(1,null),"d",z(11,null));
        var visibleAfter = Map.of(C,z(1,null),"d",z(11,null),"e",z(5,null),"f",z(10,null));
        var automatic = new DeliveryWindowReadAudit.PassiveComparison.Read(17,950,left,startZones);
        var trial = new DeliveryWindowReadAudit.PassiveComparison(1_000,17,automatic,startZones);
        var trace = new DeliveryZoneSweep.MotionTrace();
        trial.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,1_200,left,startZones),false);
        trial.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,1_550,middle,visibleAfter),false);
        trial.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,2_150,middle,visibleAfter),true);
        trial.finish();
        String report = trial.report(trace::aliasFor);
        check(report.contains("자동 마지막 판독 · 창 17 · 종료 50ms 전 · 4구역·21건")
                && report.contains("평소 판독 첫 조회 · 창 17 · 종료 +200ms · 4구역·21건")
                && report.contains("평소 판독 안정값 · 창 17 · 종료 +1150ms · 4구역·27건")
                && report.contains("C=1·D=11·E=5·F=10") && !report.contains(A),
                "the first and stable ordinary reads are kept separately from the final automatic read");
        check(report.contains("평소 판독과 자동 누적의 구역별 합산 예시(미적용) · 6구역·36건")
                && startZones.size() == 4 && !startZones.containsKey("e"),
                "hypothetical six-zone union does not alter the automatic result");
        trial.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,2_400,left,startZones),true);
        check(trial.report(trace::aliasFor).equals(report),"more navigation after capture cannot overwrite the trial");

        var same = new DeliveryWindowReadAudit.PassiveComparison(1_000,17,automatic,startZones);
        same.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,1_900,left,startZones),true);
        same.finish();
        check(same.report(trace::aliasFor).contains("두 판독의 구역 순서·수량·좌표가 같음"),
                "ordinary read still stale is distinct from a newer ordinary viewport");
        var wrongWindow = new DeliveryWindowReadAudit.PassiveComparison(1_000,17,automatic,startZones);
        wrongWindow.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(42,1_900,middle,visibleAfter),true);
        var interrupted = new DeliveryWindowReadAudit.PassiveComparison(1_000,17,automatic,startZones);
        interrupted.interrupt("기사앱 클릭 감지",1_500);
        interrupted.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,1_900,middle,visibleAfter),true);
        var unstable = new DeliveryWindowReadAudit.PassiveComparison(1_000,17,automatic,startZones);
        unstable.observe(new DeliveryWindowReadAudit.PassiveComparison.Read(17,1_900,middle,visibleAfter),false);
        unstable.finish();
        check(wrongWindow.report(trace::aliasFor).contains("비교 중단 · 스마일마스터 창 변경")
                && interrupted.report(trace::aliasFor).contains("비교 중단 · 기사앱 클릭 감지")
                && unstable.report(trace::aliasFor).contains("비교 미확정")
                && !unstable.report(trace::aliasFor).contains("6구역·36건"),
                "wrong-window, interrupted and unsettled reads are not compared as confirmed data");
    }

    private static void manualBrowseKeepsOnlyVerifiedZones() {
        var a = new DeliveryZoneSweep.Entry(A,z(4,null),0);
        var b = new DeliveryZoneSweep.Entry(B,z(5,null),1);
        var c = new DeliveryZoneSweep.Entry(C,z(1,null),2);
        var d = new DeliveryZoneSweep.Entry("d".repeat(64),z(11,null),3);
        var e = new DeliveryZoneSweep.Entry("e".repeat(64),z(5,null),4);
        var f = new DeliveryZoneSweep.Entry("f".repeat(64),z(10,null),5);
        var g = new DeliveryZoneSweep.Entry("1".repeat(64),z(4,null),6);
        var left = sweepFrame(false,false,-1,a,b,c,d);
        var right = sweepFrame(false,false,-1,d,e,f,g);
        var manual = new DeliveryManualZoneScan();
        check(!manual.observe(left,100) && manual.result().zones().isEmpty(),
                "starting manual browse does not commit a single transient frame");
        check(manual.observe(left,500) && manual.result().zones().size() == 4 && manual.result().remaining() == 21,
                "settled left viewport has four zones and 21 parcels");
        check(!manual.observe(right,600) && manual.result().remaining() == 21
                && !manual.observe(sweepFrame(false,false,-1),640) && manual.result().remaining() == 21,
                "a moving or unreadable viewport leaves the confirmed count unchanged");
        check(!manual.observe(right,750) && manual.observe(right,1_100)
                && manual.result().zones().size() == 7 && manual.result().remaining() == 40 && !manual.result().entire(),
                "21 plus 30 minus the overlapping 11 gives seven distinct zones and 40 parcels, not proven entire");
        check(!manual.observe(left,1_200) && manual.observe(left,1_600) && manual.result().remaining() == 40,
                "a manual return neither duplicates left cards nor discards the right cards");
        var changed = sweepFrame(false,false,-1,new DeliveryZoneSweep.Entry(A,z(3,null),0),b,c,d);
        check(!manual.observe(changed,1_700) && manual.observe(changed,2_100) && manual.result().remaining() == 39
                && manual.result().zones().size() == 7, "a revisited identity replaces its quantity only");
        var invalid = sweepFrame(false,false,-1,a,a);
        check(!manual.observe(invalid,2_200) && !manual.observe(invalid,2_650) && manual.result().remaining() == 39,
                "two visible cards with the same identity do not add counts");
        var indexed = new DeliveryManualZoneScan();
        var provedLeft = sweepFrame(true,false,7,a,b,c,d);
        var provedRight = sweepFrame(false,true,7,d,e,f,g);
        indexed.observe(provedRight,10); indexed.observe(provedRight,450);
        check(!indexed.result().entire(), "one edge cannot stand for all zones");
        indexed.observe(provedLeft,550); indexed.observe(provedLeft,900);
        check(indexed.result().entire() && indexed.result().remaining() == 40,
                "both independently found indexed edges and each slot prove the entire strip in either order");
        var missing = new DeliveryManualZoneScan();
        var gap = sweepFrame(true,false,7,a,b,d);
        missing.observe(gap,10); missing.observe(gap,450);
        missing.observe(provedRight,550); missing.observe(provedRight,900);
        check(!missing.result().entire() && missing.result().zones().size() == 6,
                "even two edges are only partial when an intervening card was never confirmed");
        var result = DeliveryManualZoneScan.refreshKnown(indexed.result(),Map.of(A,z(2,null),"2".repeat(64),z(100,null)));
        check(!result.entire() && result.remaining() == 38 && result.zones().size() == 7,
                "a closed manual scan can update known quantities but never quietly add a new card");
        check(DeliveryProgressText.manualFinished(manual.result(),day(),START).compact().contains("확인한 구역 기준")
                && DeliveryProgressText.manualBrowsing(new DeliveryManualZoneScan().result()).compact().contains("읽기 대기")
                && !DeliveryProgressText.manualBrowsing(new DeliveryManualZoneScan().result()).compact().contains("0건"),
                "the banner distinguishes unverified coverage and unavailable counts");
        var deliveryDay = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,deliveryDay,route(30,30),0);
        stable(watch,deliveryDay,route(26,30),1);
        deliveryDay.pause(START+2*M);
        var metrics = deliveryDay.metrics(START+4*M,true);
        watch.suspend();
        deliveryDay.refreshRemaining(manual.result().zones());
        check(deliveryDay.metrics(START+4*M,true).equals(metrics) && deliveryDay.paused(),
                "manual totals update remaining only, without adding deliveries or resuming a pause");
    }

    private static void driverCanConfirmEntireManualBrowse() throws Exception {
        var manual = new DeliveryManualZoneScan();
        var a = new DeliveryZoneSweep.Entry(A,z(4,null),-1);
        var b = new DeliveryZoneSweep.Entry(B,z(11,null),-1);
        var c = new DeliveryZoneSweep.Entry(C,z(25,null),-1);
        var left = sweepFrame(false,false,-1,a,b);
        var right = sweepFrame(false,false,-1,b,c);
        manual.observe(left,0);
        manual.observe(left,400);
        manual.observe(right,500);
        manual.observe(right,900);
        var reviewed = manual.result();
        check(!reviewed.entire() && reviewed.zones().size() == 3 && reviewed.remaining() == 40
                && DeliveryProgressText.manualBrowsing(reviewed).compact().equals("3개 구역 · 남은 40건"),
                "the manual menu displays the stable counts even without card positions or end metadata");
        var day = day();
        day.refreshRemaining(reviewed.zones());
        day.rememberSweepStarts(reviewed);
        day.setSweepSnapshot(reviewed,true);
        check(!day.sweepSnapshot().entire() && !day.routeProgress(Map.of()).entire(),
                "saving a manual browse without the driver's whole-route choice still preserves partial scope");
        check(day.confirmManualCoverage(reviewed,Map.of(A,"가상 A",B,"가상 B",C,"가상 C"),START),
                "the driver's explicit confirmation can establish the whole route independently of index metadata");
        var stored = DeliveryProgress.Day.read(day.date,day.json());
        check(stored.sweepSnapshot().entire() && stored.manualSweepSnapshot() && stored.routeProgress(Map.of()).entire()
                && stored.sweepSnapshot().remaining() == 40 && stored.metrics(START+M,false).completed() == 0
                && stored.departure().count() == 40 && stored.initialOffer() == null
                && stored.departure().source() == DeliveryProgress.DepartureSource.INITIAL_SWEEP,
                "the confirmed scope survives restart and records the untouched whole route as the departure load");

        var incomplete = day();
        incomplete.refreshRemaining(reviewed.zones());
        incomplete.rememberSweepStarts(reviewed);
        var leftOnly = new DeliveryZoneSweep.Result(Map.of(A,z(4,null),B,z(11,null)),false);
        check(!incomplete.confirmManualCoverage(leftOnly,Map.of(),START) && !incomplete.routeProgress(Map.of()).entire(),
                "an earlier positive card missing from the browse is not silently removed by confirmation");
        var genericZero = new DeliveryZoneSweep.Result(Map.of(C,z(0,null)),false);
        var empty = day();
        check(!empty.confirmManualCoverage(genericZero,Map.of(C,"기타"),START)
                && empty.savedCompletion(START) == null,
                "a user confirmation of a generic placeholder without a route cannot create deliveries or a completed day");

        var closing = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,closing,sample(false,Map.of(A,z(13,null),B,z(314,null))),0);
        closing.rememberNames(Map.of(A,"가상 A",B,"가상 B"));
        check(closing.confirmLast(A,START+M) && closing.confirmLast(B,START+2*M)
                && closing.savedCompletion(START+2*M) == null,
                "known zones can all be closed while the whole route is still unverified");
        var before = closing.metrics(START+3*M,false);
        check(closing.confirmManualCoverage(genericZero,Map.of(C,"기타"),START+3*M),
                "the driver's manual confirmation may establish coverage of an already recorded route after its closed cards disappear");
        var ended = DeliveryProgress.Day.read(closing.date,closing.json());
        check(ended.savedCompletion(START+3*M).count() == 327
                && DeliveryProgressText.hideCompletedBanner(true,ended,START+3*M)
                && ended.metrics(START+3*M,false).equals(before),
                "whole route completion respects the banner switch without adding deliveries or altering confirmation times");

        // Field banner 11:32: after finished zones left the strip, a complete sweep of the rest
        // shrank the route from 169 to 109 and kept it "확인한 구역 기준".
        var later = day();
        watch = new DeliveryProgress.Watch();
        stable(watch,later,sample(false,Map.of(A,z(13,null),B,z(314,null))),0);
        later.rememberNames(Map.of(A,"가상 A",B,"가상 B"));
        check(later.confirmLast(A,START+M) && !later.routeProgress(Map.of()).entire(),
                "a closed zone alone does not prove the whole route");
        var rest = new DeliveryZoneSweep.Result(Map.of(B,z(314,null)),true);
        later.rememberSweepStarts(rest);
        var whole = later.routeProgress(rest.zones());
        check(whole.entire() && whole.total() == 327 && whole.remaining() == 314 && whole.completed() == 13,
                "a complete sweep of the remaining zones keeps finished zones in the route total");
        var stillOpen = day();
        watch = new DeliveryProgress.Watch();
        stable(watch,stillOpen,sample(false,Map.of(A,z(13,null),B,z(314,null))),0);
        stillOpen.rememberSweepStarts(rest);
        check(!stillOpen.routeProgress(rest.zones()).entire() && stillOpen.routeProgress(rest.zones()).total() == 314,
                "an open zone the complete sweep did not see still keeps the route partial");

        var unconfirmed = day();
        watch = new DeliveryProgress.Watch();
        stable(watch,unconfirmed,sample(false,Map.of(A,z(3,null),B,z(1,null))),0);
        unconfirmed.rememberNames(Map.of(A,"가상 A",B,"가상 B"));
        unconfirmed.confirmLast(A,START+M);
        var zero = sample(false,Map.of(B,z(0,null)));
        watch.observe(unconfirmed,zero,START+2*M,0,false);
        watch.observe(unconfirmed,zero,START+2*M,400,false);
        check(unconfirmed.confirmManualCoverage(new DeliveryZoneSweep.Result(zero.zones(),false),Map.of(),START+3*M)
                && unconfirmed.savedCompletion(START+3*M) == null
                && unconfirmed.metrics(START+3*M,false).completed() == 3,
                "a scope confirmation never converts a zero without independent completion evidence into a delivered parcel");
    }

    private static void namedCardDiagnosticUsesOnlyAcceptedUpperCards() {
        var row = box(0,100,410,220);
        var upper = box(10,110,106,210);
        var before = new java.util.LinkedHashMap<String,DeliveryProgress.Zone>();
        before.put("left-1",z(1,null));
        before.put("left-2",z(5,null));
        before.put("left-3",z(1,null));
        var current = new java.util.LinkedHashMap<String,DeliveryProgress.Zone>();
        current.put("overlap",z(11,null));
        current.put("right-1",z(5,null));
        current.put("right-2",z(10,null));
        current.put("right-3",z(4,null));
        before.putAll(current);
        var names = new java.util.LinkedHashMap<String,DeliveryCardDiagnostic.ZoneLabel>();
        for (String key : before.keySet()) {
            String name = key.equals("overlap") ? "가상 아파트(1)" : "시험 구역 " + key;
            // Deliberately give the label source a different quantity. Report quantities are from the ledger.
            var card = new DeliveryProgressReader.Card(name,"9시~11시",99,null,false,upper,-1);
            names.put(key,DeliveryCardDiagnostic.ZoneLabel.fromCard(card,row));
        }
        String report = DeliveryCardDiagnostic.zoneLists(current,names,new DeliveryZoneSweep.Result(before,false),names);
        check(report.contains("현재 화면에서 읽은 카드 · 4개 구역 · 남은 30건")
                && report.contains("수동 훑기로 누적한 카드 · 7개 구역 · 남은 37건 · 확인한 구역 기준")
                && report.contains("가상 아파트(1) / 09~11시 / 남은 11건") && !report.contains("남은 99건"),
                "current and manual diagnostic lines use real card labels but quantities from their respective ledgers");
        var sections = report.strip().split("\n\n");
        check(sections.length == 2 && sections[0].lines().count() == 5 && sections[1].lines().count() == 8
                && sections[1].lines().filter(line -> line.startsWith("가상 아파트(1) / ")).count() == 1,
                "one line per zone, including a single overlapping zone in the manual list");
        var body = new DeliveryProgressReader.Card("가상 고객 민수 시청로 20","9시~11시",4,null,false,
                box(10,270,106,330),-1);
        var identifier = new DeliveryProgressReader.Card("010-0000-0000","9시~11시",4,null,false,upper,-1);
        var tracking = new DeliveryProgressReader.Card("1234-0000-0000","9시~11시",4,null,false,upper,-1);
        check(DeliveryCardDiagnostic.ZoneLabel.fromCard(body,row) == null
                && DeliveryCardDiagnostic.ZoneLabel.fromCard(identifier,row) == null
                && DeliveryCardDiagnostic.ZoneLabel.fromCard(tracking,row) == null
                && DeliveryCardDiagnostic.ZoneLabel.fromCard(body,null) == null,
                "delivery-list text and identifier-shaped labels are not exported");
        String unknown = DeliveryCardDiagnostic.zoneLists(Map.of("x",z(4,null)),Map.of(),null,Map.of());
        check(unknown.contains("구역명 확인 불가 / 예정시간 확인 불가 / 남은 4건")
                && unknown.contains("수동 훑기로 누적한 카드\n확인된 구역 없음"),
                "an unverified label never falls back to raw node text");
        var minutes = new DeliveryProgressReader.Card("가상 구역","9:30~11:15",4,null,false,upper,-1);
        check(DeliveryCardDiagnostic.ZoneLabel.fromCard(minutes,row).schedule().equals("09:30~11:15"),
                "explicit minutes are kept in the output");
    }

    private static void firstCompletionReachesTodayAndCalendar() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var before = sample(false,Map.of(A,z(2,null),B,z(1,null)));
        var after = sample(false,Map.of(A,z(1,null)));
        stableAt(watch,day,before,START);
        long change = START+M;
        var firstParsed = watch.observe(day,after,change,change);
        check(firstParsed.sample().zones().get(A).remaining() == 1 && !firstParsed.stable()
                && firstParsed.completed() == 0 && !day.hasFirstDelivery(), "the first lower reading is not a completion");
        long confirmedAt = change+400;
        var confirmed = watch.observe(day,after,confirmedAt,confirmedAt);
        check(confirmed.stable() && confirmed.changed() && confirmed.decreased() == 1 && confirmed.completed() == 1
                && confirmed.reductions().equals(List.of(new DeliveryProgress.Reduction(2,1,true))),
                "a continuously observed zone still records its 2 to 1 decrease when another card disappears");
        var restored = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        var metrics = restored.metrics(confirmedAt+10_000,false);
        check(metrics.completed() == 1 && metrics.first() == confirmedAt && metrics.last() == confirmedAt,
                "the save payload round-trips the first completion count and confirmation time");
        var today = DeliveryProgressDashboard.today(true,restored);
        var detail = DeliveryProgressDashboard.summary(restored,confirmedAt+10_000,false);
        check(!today.waiting() && DeliveryProgressDashboard.hasDisplayRecord(restored) && restored.partial()
                && detail.values().get(0).equals("1건")
                && detail.times().get(0).equals(DeliveryProgressText.time(confirmedAt))
                && detail.times().get(1).equals(DeliveryProgressText.time(confirmedAt)),
                "Today and the selected calendar day both show 1 and matching first/last even with partial coverage");
        check(detail.values().get(2).equals(DeliveryProgressDashboard.INSUFFICIENT)
                && DeliveryProgressDashboard.period(List.of(restored),confirmedAt+2*M).rate().isEmpty()
                && restored.eta(after,confirmedAt+2*M) == null,
                "the first completion is visible before enough observations exist to show speed or ETA");
        check(watch.observe(day,after,confirmedAt+500,confirmedAt+500).completed() == 0
                && day.metrics(confirmedAt+500,true).completed() == 1, "a repeated frame does not record twice");

        var loading = day();
        var loadingWatch = new DeliveryProgress.Watch();
        stableAt(loadingWatch,loading,before,START);
        var headerDuringReload = root(text("배달완료",105,24,280,62),text("불러오는 중입니다.",110,250,290,285));
        check(DeliveryProgressReader.reloadVisible(headerDuringReload,VIEW)
                && !DeliveryProgressReader.reloadVisible(root(text("전송",5,300,150,350)),VIEW),
                "reload evidence is separate from a generic transmission label");
        loadingWatch.loading(change);
        check(!loading.hasFirstDelivery(),"a brief verified reload is not a completion on its own");
        stableAt(loadingWatch,loading,after,change+660);
        check(loading.metrics(change+1100,true).completed() == 1,
                "a brief verified reload on the same screen keeps the comparable baseline until the next stable reading");
        var prolonged = day();
        var prolongedWatch = new DeliveryProgress.Watch();
        stableAt(prolongedWatch,prolonged,before,START);
        prolongedWatch.loading(change);
        stableAt(prolongedWatch,prolonged,after,change+3000);
        check(prolonged.metrics(change+4000,false).completed() == 1, "proven same-zone decrease is retained even across a long unreadable window");

        var hidden = day();
        var hiddenWatch = new DeliveryProgress.Watch();
        stableAt(hiddenWatch,hidden,before,START);
        stableAt(hiddenWatch,hidden,sample(false,Map.of(B,z(1,null))),change);
        check(!hidden.hasFirstDelivery(), "a different visible zone and the hidden card are not completions");
        stableAt(hiddenWatch,hidden,after,change+1000);
        check(hidden.metrics(change+1400,false).completed() == 1, "the same zone returning with a verified lower count is recorded once");
        var manual = day();
        var manualWatch = new DeliveryProgress.Watch();
        stableAt(manualWatch,manual,before,START);
        manualWatch.suspend();
        manual.refreshRemaining(after.zones());
        check(!manual.hasFirstDelivery() && manual.zone(A).remaining() == 1,
                "a reduction in a manual browse snapshot is only a remaining-count update");
        stableAt(manualWatch,manual,after,change+1000);
        check(manual.metrics(change+1400,false).completed() == 1,
                "an independently verified ordinary same-zone decrease is not lost to the browse display update");
    }

    private static void consecutiveDeliveriesAndVanishingLastCard() throws Exception {
        var visible = day();
        var visibleWatch = new DeliveryProgress.Watch();
        stable(visibleWatch,visible,route(3,3),0);
        stable(visibleWatch,visible,route(2,3),1);
        stable(visibleWatch,visible,route(1,3),2);
        var visibleMetrics = visible.metrics(START+2*M,false);
        check(visibleMetrics.completed() == 2 && visibleMetrics.first() == START+M
                && visibleMetrics.last() == START+2*M, "3 to 2 to 1 records two deliveries while the card stays visible");
        var fast = day();
        var fastWatch = new DeliveryProgress.Watch();
        stable(fastWatch,fast,route(3,3),0);
        fastWatch.observe(fast,route(2,3),START+M,START+M);
        stable(fastWatch,fast,route(1,3),2);
        check(fast.metrics(START+2*M,false).completed() == 2,
                "a briefly missed intermediate count does not drop a stable decrease of two from the same card");

        var before = sample(false,Map.of(A,z(2,null),B,z(7,null)));
        var first = sample(false,Map.of(A,z(1,null),B,z(7,null)));
        var explicitZoneZero = sample(false,Map.of(A,z(0,null),B,z(7,null)));
        var absent = sample(false,Map.of(B,z(7,null)));
        long finish = START+2*M;
        var zone = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,zone,before,0);
        stable(watch,zone,first,1);
        check(!watch.observe(zone,explicitZoneZero,finish,finish).stable()
                && zone.metrics(finish,false).completed() == 1, "a brief zero read is held while the screen settles");
        watch.observe(zone,absent,finish+200,finish+200);
        var done = watch.observe(zone,absent,finish+650,finish+650);
        check(done.completed() == 0 && zone.zone(A).remaining() == 1
                && zone.metrics(finish+1000,false).completed() == 1,
                "a transient zero followed by disappearance is not a confirmed zero for the last card");
        watch.observe(zone,explicitZoneZero,finish+1_000,finish+1_000);
        var zero = watch.observe(zone,explicitZoneZero,finish+1_450,finish+1_450);
        var persisted = DeliveryProgress.Day.read(zone.date,new JSONObject(zone.json().toString()));
        var metrics = persisted.metrics(finish+2_000,false);
        check(zero.completed() == 1 && metrics.completed() == 2 && metrics.first() == START+M
                && metrics.last() == finish+1_450 && persisted.zone(A).remaining() == 0 && !persisted.finished(),
                "only a stable, directly visible zero of the same card records its final delivery");
        stableAt(watch,zone,absent,finish+2_000);
        check(zone.metrics(finish+3_000,false).completed() == 2, "subsequent absence cannot duplicate the final parcel");

        var finalDay = day();
        var finalWatch = new DeliveryProgress.Watch();
        stable(finalWatch,finalDay,route(2,2),0);
        stable(finalWatch,finalDay,route(1,2),1);
        var empty = sample(false,Map.of());
        check(finalWatch.observe(finalDay,empty,finish,finish).completed() == 0,"an empty screen is not a completion");
        var official = new DeliveryProgress.Sample(Map.of(),false,true);
        stableAt(finalWatch,finalDay,official,finish+220);
        check(finalDay.metrics(finish+650,false).completed() == 1 && !finalDay.finished(),
                "a whole-day zero label without a directly observed zone is not completion evidence");

        var scrolled = day();
        var scrollWatch = new DeliveryProgress.Watch();
        stable(scrollWatch,scrolled,before,0);
        stable(scrollWatch,scrolled,first,1);
        var unverified = scrollWatch.observe(scrolled,absent,finish,finish);
        stableAt(scrollWatch,scrolled,absent,finish+500);
        check(unverified.lastCardEvidence() == DeliveryProgress.LastCardEvidence.DISAPPEARED_UNVERIFIED
                && scrolled.metrics(finish+500,false).completed() == 1,
                "a card that just disappears while another remains is not a confirmed final delivery");
        for (boolean navigation : new boolean[]{true,false}) {
            var interrupted = day();
            var guardedWatch = new DeliveryProgress.Watch();
            stable(guardedWatch,interrupted,before,0);
            stable(guardedWatch,interrupted,first,1);
            guardedWatch.observe(interrupted,explicitZoneZero,finish,finish);
            guardedWatch.interruptLastCard(navigation);
            stableAt(guardedWatch,interrupted,absent,finish+500);
            check(interrupted.metrics(finish+500,false).completed() == 1,
                    "scroll or filter interaction invalidates a pending disappearing-card comparison");
        }
        var shifted = day();
        var shiftedWatch = new DeliveryProgress.Watch();
        stable(shiftedWatch,shifted,before,0);
        stable(shiftedWatch,shifted,first,1);
        shiftedWatch.observe(shifted,explicitZoneZero,finish,finish);
        stableAt(shiftedWatch,shifted,sample(false,Map.of(B,z(7,null),C,z(3,null))),finish+500);
        check(shifted.metrics(finish+500,false).completed() == 1,
                "a changed set of neighbors cannot be used to corroborate the transient zero");
        var dayScroll = day();
        var dayScrollWatch = new DeliveryProgress.Watch();
        stable(dayScrollWatch,dayScroll,route(2,2),0);
        stable(dayScrollWatch,dayScroll,route(1,2),1);
        dayScrollWatch.interruptLastCard(true);
        stableAt(dayScrollWatch,dayScroll,official,finish);
        check(dayScroll.metrics(finish,false).completed() == 1 && !dayScroll.finished(),
                "a day-zero label after confirmed navigation is not tied to the previously visible card");
        var delayed = day();
        var delayedWatch = new DeliveryProgress.Watch();
        stable(delayedWatch,delayed,route(2,2),0);
        stable(delayedWatch,delayed,route(1,2),1);
        delayedWatch.observe(delayed,empty,finish,finish);
        stableAt(delayedWatch,delayed,official,finish+3_000);
        check(delayed.metrics(finish+3_000,false).completed() == 1,
                "a later stale day-zero message is not backfilled across the disappearance gap");
    }

    private static void footerFallbackAndLastConfirmedRemaining() {
        var screen = box(0,0,410,880);
        var noFooter = DeliveryProgressPlacement.bannerBounds(screen,258,-1,6);
        var footer = DeliveryProgressPlacement.bannerBounds(screen,258,800,6);
        check(noFooter != null && noFooter.bottom() < screen.height()/2
                && DeliveryProgressPlacement.canExpand(noFooter,48,30),
                "an unreadable footer still permits expansion strictly above the screen midpoint when space is available");
        check(footer != null && footer.bottom() < 800 && DeliveryProgressPlacement.canExpand(footer,48,30)
                && DeliveryProgressPlacement.bannerBounds(screen,445,-1,6) == null,
                "verified footer is protected and an unverified unsafe band does not get an overlay");
        var narrow = box(0,260,130,321);
        check(!DeliveryProgressPlacement.canExpand(narrow,48,30)
                && DeliveryProgressPlacement.reserveRefreshWidth(130,105,48,76) == 54,
                "compact-only follows actual space and the enlarged button still leaves room for the chevron");
        var clamped = DeliveryProgressPlacement.place(noFooter,280,130,500,850);
        check(clamped != null && clamped.right() == noFooter.right() && clamped.bottom() == noFooter.bottom(),
                "an out-of-range saved overlay position is clamped instead of losing its right edge");

        var previous = new DeliveryZoneSweep.Result(Map.of(A,z(1,null),B,z(7,null)),false);
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var baseline = sample(false,previous.zones());
        watch.observe(day,baseline,START,START);
        var current = watch.observe(day,baseline,START+400,START+400);
        check(DeliveryProgressText.sweepCountIsCurrent(previous,current), "the stable viewport can validate the known aggregate");
        var visibleOther = sample(false,Map.of(B,z(7,null)));
        watch.observe(day,visibleOther,START+M,START+M);
        var disappeared = watch.observe(day,visibleOther,START+M+400,START+M+400);
        var kept = DeliveryManualZoneScan.refreshKnown(previous,disappeared.sample().zones());
        var stale = DeliveryProgressText.manualFinished(kept,day,START+M,false);
        check(!DeliveryProgressText.sweepCountIsCurrent(kept,disappeared) && kept.remaining() == 8
                && !day.hasFirstDelivery() && stale.compact().equals("마지막 확인 8건")
                && stale.details().get(0).contains("마지막 확인 수량")
                && stale.details().get(1).contains("확인한 구역 기준")
                && stale.details().contains("예상 마감 · 확인 대기"),
                "an unverified disappearance neither updates the total nor presents the manual snapshot as fresh");

        var confirmedDay = day();
        var confirmedWatch = new DeliveryProgress.Watch();
        stable(confirmedWatch,confirmedDay,baseline,0);
        var confirmedZero = sample(false,Map.of(A,z(0,null),B,z(7,null)));
        confirmedWatch.observe(confirmedDay,confirmedZero,START+M,START+M);
        var verified = confirmedWatch.observe(confirmedDay,confirmedZero,START+M+650,START+M+650);
        var updated = DeliveryManualZoneScan.refreshKnown(previous,verified.sample().zones());
        check(verified.completed() == 1 && confirmedDay.metrics(START+2*M,false).completed() == 1
                && updated.remaining() == 7 && DeliveryProgressText.sweepCountIsCurrent(updated,verified),
                "a confirmed 1 to 0 lowers the cached manual remaining amount and adds exactly one completion");
        confirmedWatch.observe(confirmedDay,visibleOther,START+2*M,START+2*M);
        var next = confirmedWatch.observe(confirmedDay,visibleOther,START+2*M+400,START+2*M+400);
        check(DeliveryProgressText.sweepCountIsCurrent(updated,next)
                && confirmedDay.metrics(START+2*M,false).completed() == 1,
                "the already confirmed absent zero is not an unseen positive or a second completion");
    }

    private static void refreshButtonOnlyWhenRemainingNeedsConfirmation() {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var zones = Map.of(A,z(5,null),B,z(5,null));
        var partial = sample(false,zones);
        stable(watch,day,partial,0);
        var live = DeliveryProgressText.banner(day,partial,null,"","",START);
        var expanded = DeliveryProgressText.overview(day,zones,false,true,zones,true,null,START);
        check(!day.hasFirstDelivery() && expanded.amount().equals("남은 10건")
                && expanded.coverage().equals("확인한 구역 기준") && !live.showTopAction(false,false),
                "two confirmed but partial zones hide refresh regardless of whether a first delivery has been recorded");
        var sweep = new DeliveryZoneSweep.Result(zones,false);
        check(!DeliveryProgressText.refreshed(sweep,day,START,true).showTopAction(false,false)
                && !DeliveryProgressText.manualFinished(sweep,day,START,true).showTopAction(false,false),
                "a current partial automatic or manual total does not need another refresh");
        var stale = DeliveryProgressText.refreshed(sweep,day,START,false);
        check(stale.compact().equals("마지막 확인 10건") && stale.showTopAction(false,false)
                && DeliveryProgressText.manualFinished(sweep,day,START,false).showTopAction(false,false)
                && DeliveryProgressText.unreadable(false).showTopAction(false,false)
                && DeliveryProgressText.refreshed(new DeliveryZoneSweep.Result(Map.of(),false),day,START,false)
                        .showTopAction(false,false),
                "stale results, unknown quantities and failures make refresh visible again");
        check(!DeliveryProgressText.refreshing(2).showTopAction(false,false)
                && DeliveryProgressText.manualBrowsing(sweep).showTopAction(false,true)
                && !stale.showTopAction(true,false),
                "no duplicate refresh during one already running, manual finish remains available and outside remains quiet");
    }

    private static void stagedProgressDesignUsesActualZoneStarts() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var start = Map.of(A,z(15,null),B,z(17,null),C,z(8,null));
        var fullScan = new DeliveryZoneSweep.Result(start,true);
        day.refreshRemaining(start);
        day.rememberNames(Map.of(A,"가상 구역(1)",B,"가상 구역(2)",C,"가상 구역(3)"));
        check(day.rememberSweepStarts(fullScan) && day.offerInitialSweep(fullScan,START)
                && day.departure().count() == 40 && day.metrics(START+M,true).first() == 0,
                "the first complete scan freezes zone initials but does not start delivery time");
        stable(watch,day,sample(true,start),0);
        var moving = Map.of(A,z(8,null),B,z(8,null),C,z(0,null));
        stable(watch,day,sample(true,moving),1);
        day.rememberSweepStarts(new DeliveryZoneSweep.Result(moving,true));
        var active = DeliveryProgressText.overview(day,moving,true,true,moving,true,A,START+M);
        check(active.panel().percent().equals("60%") && active.panel().headline().equals("24 / 40건 완료")
                && active.panel().detail().contains("남은 16건") && !active.panel().complete()
                && day.metrics(START+M,true).first() == START+M,
                "percent, completion total and remaining come from the frozen first scan, not from mockup constants");
        check(active.rows().stream().anyMatch(row -> row.key().equals(A) && row.selected()
                && row.progressStatus().equals("7 / 15건 완료"))
                && active.rows().stream().anyMatch(row -> row.key().equals(C) && row.routeDone())
                && day.routeStart(B).count() == 17,
                "current row and completed row status are derived from independently identified zones");
        var onlyGeneric = Map.of("d".repeat(64),z(0,null));
        stable(watch,day,sample(true,onlyGeneric),2);
        check(!day.routeProgress(Map.of()).complete(),"an empty or generic-zero view cannot finish a known positive route");
        var zero = Map.of(A,z(0,null),B,z(0,null),C,z(0,null));
        stable(watch,day,sample(true,zero),3);
        day.rememberNames(Map.of("d".repeat(64),"기타"));
        var stored = DeliveryProgress.Day.read(day.date,day.json());
        var done = DeliveryProgressText.overview(stored,onlyGeneric,false,true,onlyGeneric,true,null,START+4*M);
        check(done.panel().complete() && done.panel().percent().equals("100%") && done.panel().fraction() == 1.0
                && done.panel().headline().equals("배송 종료 · 40건") && done.rows().stream().noneMatch(row -> row.name().equals("기타"))
                && stored.metrics(START+4*M,false).completed() == 40 && stored.routeStart(A).count() == 15,
                "true zero for the known zones survives reload as a short complete state and excludes the generic row");

        var partial = day();
        watch = new DeliveryProgress.Watch();
        stable(watch,partial,sample(false,Map.of(A,z(10,null))),0);
        stable(watch,partial,sample(false,Map.of(A,z(8,null))),1);
        stable(watch,partial,sample(false,Map.of(A,z(8,null),B,z(6,null))),2);
        var partialFrame = Map.of(A,z(8,null),B,z(6,null));
        var incomplete = DeliveryProgressText.overview(partial,partialFrame,false,true,partialFrame,true,null,START+2*M);
        check(partial.routeStart(A).count() == 10 && partial.routeStart(B).count() == 6
                && partial.routeStart(B).capturedAfterFirst() && incomplete.panel().percent().equals("12%")
                && incomplete.panel().scope().contains("확인한 구역 기준") && incomplete.panel().scope().contains("최초 확인 기준"),
                "late first readings display a percentage marked as applying to the confirmed zones");
        stable(watch,partial,sample(false,Map.of(A,z(8,null),B,z(7,null))),3);
        stable(watch,partial,sample(false,Map.of(A,z(8,null),B,z(6,null))),4);
        check(partial.routeStart(B).count() == 7 && partial.metrics(START+4*M,false).completed() == 3,
                "an unscanned zone adopts the stable quantity immediately before its own first delivery");
        var gap = DeliveryProgressPlacement.bannerBounds(VIEW,230,720,4);
        check(DeliveryProgressPlacement.place(gap,260,165,-100,999).bottom() < 720
                && DeliveryProgressPlacement.place(gap,58,58,null,null).top() > 230,
                "both badge and expanded card stay below the original filters and above the original footer");
    }

    private static void completedKnownScopeShowsUnprefixedOneHundred() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64), other = "1".repeat(64);
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var opening = Map.of(A,z(57,null),B,z(52,null),C,z(8,null),d,z(80,null),e,z(63,null),f,z(67,null));
        stable(watch,day,sample(false,opening),0);
        day.rememberNames(Map.of(A,"가상1",B,"가상2",C,"가상3",d,"가상4",e,"가상5",f,"가상6"));
        day.setSweepSnapshot(new DeliveryZoneSweep.Result(opening,false),true);
        for (String key : opening.keySet()) check(day.confirmLast(key,START+M),"the driver independently confirms a known zone");
        var genericZero = sample(false,Map.of(other,z(0,null)));
        stable(watch,day,genericZero,2);
        var restored = DeliveryProgress.Day.read(day.date,day.json());
        var panel = DeliveryProgressText.overview(restored,restored.lastBannerZones(),false,true,genericZero.zones(),
                true,null,START+3*M).panel();
        check(panel.percent().equals("100%") && panel.fraction() == 1.0 && panel.headline().equals("327 / 327건 완료")
                && panel.detail().equals("남은 0건") && panel.scope().contains("확인한 구역 기준"),
                "every parcel in the checked scope can show 100% even when the entire route was not verified");
        check(!panel.complete() && restored.savedCompletion(START+3*M) == null
                && !DeliveryProgressText.hideCompletedBanner(true,restored,START+3*M)
                && restored.metrics(START+3*M,false).completed() == 327,
                "the scoped display does not set the entire route to finished, hide the banner or change the journal");
        var stillRemaining = new DeliveryProgress.RouteProgress(327,1,327,false,true,false);
        var unknown = new DeliveryProgress.RouteProgress(0,0,0,false,true,false);
        check(DeliveryProgressText.panelPercent(stillRemaining).equals("99%")
                && DeliveryProgressText.panelFraction(stillRemaining) == 0.99
                && DeliveryProgressText.panelPercent(unknown).equals("–"),
                "a count mismatch or generic empty scope cannot display full progress");
    }

    private static void progressSurvivesClippedCardsAndPartialRepeatScans() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64), other = "1".repeat(64);
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var opening = Map.of(A,z(57,null),B,z(52,null),C,z(8,null),d,z(80,null),e,z(63,null),f,z(67,null));
        var visible = Map.of(A,z(53,null),B,z(52,null),C,z(8,null),d,z(80,null));
        stable(watch,day,sample(false,opening),0);
        day.rememberNames(Map.of(e,"가상 다섯째 구역",f,"가상 여섯째 구역"));
        stable(watch,day,sample(false,visible),1);
        var partial = DeliveryManualZoneScan.refreshKnown(new DeliveryZoneSweep.Result(opening,false),visible);
        var view = DeliveryProgressText.overview(day,partial.zones(),false,false,visible,true,A,START+M);
        check(view.panel().percent().equals("1.2%") && view.panel().headline().equals("4 / 327건 완료")
                && view.panel().detail().equals("남은 323건") && view.panel().scope().contains("확인한 구역 기준"),
                "the screenshot's totals produce a percentage with a visible scope label when the edges are unavailable");
        check(view.rows().stream().anyMatch(row -> row.key().equals(e) && row.progressStatus().equals("0 / 63건 완료 · 마지막 확인"))
                && view.rows().stream().anyMatch(row -> row.key().equals(f) && row.progressStatus().equals("0 / 67건 완료 · 마지막 확인")),
                "off-screen rows keep the same completed/total format and include freshness");

        var verified = new DeliveryZoneSweep.Result(partial.zones(),true);
        day.rememberSweepStarts(verified);
        day.acceptSweepSnapshot(verified,true);
        day.acceptSweepSnapshot(new DeliveryZoneSweep.Result(partial.zones(),false),true);
        day.acceptSweepSnapshot(new DeliveryZoneSweep.Result(Map.of(A,z(53,null),other,z(0,null)),false),true);
        var stored = DeliveryProgress.Day.read(day.date,day.json());
        view = DeliveryProgressText.overview(stored,visible,false,false,visible,true,A,START+2*M);
        check(stored.sweepSnapshot().entire() && stored.sweepSnapshot().zones().size() == 6
                && view.panel().percent().equals("1.2%") && view.panel().headline().equals("4 / 327건 완료")
                && view.panel().scope().contains("마지막 확인") && stored.metrics(START+2*M,false).completed() == 4,
                "verified coverage survives an incomplete repeat, a new zero and four visible cards after restart");
        check(!DeliveryManualZoneScan.refreshKnown(verified,Map.of(other,z(2,null))).entire(),
                "a new positive zone requires complete coverage to be verified again");
    }

    private static void expandedBannerEstimatesFinishWithOffscreenCards() {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var opening = Map.of(A,z(57,null),B,z(270,null));
        stable(watch,day,sample(true,opening),0);
        var first = Map.of(A,z(56,null));
        stable(watch,day,sample(false,first),2);
        check(DeliveryProgressText.overview(day,first,false,true,first,true,A,START+3*M).eta().isEmpty(),
                "one delivery observation does not produce an estimated finish");
        var visible = Map.of(A,z(53,null));
        stable(watch,day,sample(false,visible),7);
        var saved = Map.of(A,z(53,null),B,z(270,null));
        day.setSweepSnapshot(new DeliveryZoneSweep.Result(saved,true),true);
        long now = START+7*M;
        var clipped = DeliveryProgressText.overview(day,visible,false,true,visible,true,A,now);
        check(clipped.panel().speed().equals("시간당 평균 48.0건")
                && clipped.eta().equals("마지막 확인 기준 예상 배송 완료 18:50")
                && clipped.panel().detail().equals("남은 323건 · 마지막 확인 기준 예상 배송 완료 18:50"),
                "the forecast uses the displayed 323 remaining and 48 per working hour while a verified card is offscreen");
        var full = DeliveryProgressText.overview(day,saved,true,true,saved,true,A,now);
        check(full.eta().equals("예상 배송 완료 18:50"),"the same projection uses the current-count label when every card is visible");
        check(DeliveryProgressText.lastConfirmedOverview(day,now).eta().isEmpty(),
                "an outside snapshot does not present a forecast recalculated from the current clock");
        check(day.pause(now+M) && DeliveryProgressText.overview(day,visible,false,false,visible,true,A,now+2*M).eta().isEmpty(),
                "a paused delivery hides the forecast even when its remaining count and prior pace are known");
    }

    private static void batchDeliveryFromAnOffscreenSweepZone() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var opening = Map.of(A,z(57,null),B,z(52,null));
        var sweep = new DeliveryZoneSweep.Result(opening,true);
        day.refreshRemaining(opening);
        day.rememberSweepStarts(sweep);
        day.setSweepSnapshot(sweep,true);
        watch.seedVerifiedViewport(day,sample(false,Map.of(B,z(52,null))));
        check(day.metrics(START,false).completed() == 0 && day.comparedZone(A).remaining() == 57,
                "the settled offscreen card is a baseline while the sweep itself creates no completions");

        var first = sample(false,Map.of(A,z(47,null)));
        stable(watch,day,first,1);
        check(day.metrics(START+M,false).completed() == 10,
                "the first ten-parcel drop is recorded from the offscreen sweep baseline");
        var restored = DeliveryProgress.Day.read(day.date,day.json());
        watch = new DeliveryProgress.Watch();
        var second = sample(false,Map.of(A,z(38,null)));
        stable(watch,restored,second,3);
        stable(watch,restored,first,4);
        stable(watch,restored,second,5);
        check(restored.metrics(START+5*M,false).completed() == 19 && restored.comparedZone(A).remaining() == 38,
                "another nine parcels after restart raise the ledger to nineteen once, including after a stale redraw");
    }

    private static void displayedProgressUsesRecordedCompletions() {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        var opening = Map.of(A,z(57,null),B,z(52,null),C,z(8,null),d,z(80,null),e,z(63,null),f,z(67,null));
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,opening),0);
        day.rememberNames(Map.of(A,"가상 구역"));
        stable(watch,day,sample(false,Map.of(A,z(25,null))),1);
        var later = sample(false,Map.of(A,z(5,null)));
        long now = START+2*M;
        watch.observe(day,later,now,now,false);
        watch.observe(day,later,now+500,now+500,false);
        var counted = DeliveryManualZoneScan.refreshKnown(new DeliveryZoneSweep.Result(opening,false),later.zones()).zones();
        var panel = DeliveryProgressText.overview(day,counted,false,false,later.zones(),true,A,now+500);
        check(panel.panel().headline().equals("32 / 327건 완료") && panel.panel().percent().equals("9.7%")
                && panel.panel().detail().contains("남은 275건")
                && panel.panel().detail().contains("잔여 감소 52건 · 완료 기록 32건")
                && panel.rows().get(0).progressStatus().contains("32 / 57건 완료 · 잔여 감소 52건")
                && day.metrics(now+500,false).completed() == 32,
                "the banner, row and ledger agree on confirmed completions even when the residual fell by fifty-two");
    }

    private static void resumesCompletionAfterReadingTheWholeFilter() throws Exception {
        var card = new DeliveryProgressReader.Card("가상 구역", "17시~19시",20,null,true,box(8,113,120,196),0);
        var reading = new DeliveryProgressReader.Reading(List.of(card),false,false,268,720);
        var band = box(0,90,410,210);
        var label = text("구분",12,207,54,232);
        var dropdown = text("전체 ▼",62,198,221,240);
        var switchZone = text("구역",8,243,51,267);
        var filter = DeliveryProgressReader.deliveryFilter(root(label,dropdown,switchZone),VIEW,reading,band);
        check(filter != null && filter.all() && filter.containsEvent(dropdown.box()) && !filter.containsEvent(switchZone.box()),
                "the wide dropdown overlapping the card band can confirm the default without mistaking a zone control for the filter");
        var combined = text("구분 전체",8,207,183,232);
        check(DeliveryProgressReader.defaultFilterVisible(root(combined,switchZone),VIEW,reading,null),
                "a verified upper card can anchor a single combined filter node");
        check(!DeliveryProgressReader.defaultFilterVisible(root(label,text("미완료",62,198,221,240),
                        switchZone,text("전체",64,300,221,335)),VIEW,reading,band),
                "a filtered view cannot use an unrelated whole label from the delivery list");

        var day = day();
        var watcher = new DeliveryProgress.Watch();
        var opening = Map.of(A,z(67,null),B,z(260,null));
        stable(watcher,day,sample(false,opening),0);
        day.rememberNames(Map.of(A,"가상 구역",B,"다른 구역"));
        stable(watcher,day,sample(false,Map.of(A,z(38,null),B,z(0,null))),1);
        var remaining = sample(false,Map.of(A,z(20,null),B,z(0,null)));
        long now = START+2*M;
        watcher.observe(day,remaining,now,now,false);
        watcher.observe(day,remaining,now+500,now+500,false);
        var overview = DeliveryProgressText.overview(day,remaining.zones(),false,true,remaining.zones(),false,A,now+500);
        check(overview.panel().headline().equals("289 / 327건 완료")
                && overview.panel().detail().contains("남은 20건")
                && overview.panel().detail().contains("잔여 감소 307건 · 완료 기록 289건")
                && overview.rows().stream().anyMatch(row -> row.key().equals(A)
                && row.progressStatus().contains("29 / 67건 완료 · 마지막 확인"))
                && day.comparedZone(A).remaining() == 38,
                "a held filter reproduces the reported screen while keeping the last eligible same-zone baseline");
        day = DeliveryProgress.Day.read(day.date,day.json());
        watcher.observe(day,remaining,now+1_000,now+1_000,filter.all());
        var confirmed = watcher.observe(day,remaining,now+1_500,now+1_500,filter.all());
        check(confirmed.completed() == 18 && day.metrics(now+1_500,false).completed() == 307
                && day.comparedZone(A).remaining() == 20,
                "the clearly unfiltered live card resumes comparison and records its verified decrease");
        stableAt(watcher,day,remaining,now+2_000);
        check(day.metrics(now+2_500,false).completed() == 307,"the next read cannot add the same eighteen parcels again");
    }

    private static void savedTodayCompletionRestoresWithoutAnotherRead() throws Exception {
        var day = day();
        day.setManualDeparture(10);
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,route(10,10),0);
        stable(watch,day,route(4,10),1);
        var active = DeliveryProgress.Day.read(day.date,day.json());
        check(DeliveryProgressText.savedCompletionPanel(active,START+2*M) == null
                && active.metrics(START+2*M,false).completed() == 6,
                "restarting a partially completed delivery remains in progress");
        active.setManualDeparture(6);
        check(DeliveryProgressText.savedCompletionPanel(active,START+2*M) == null,
                "an equal direct-entry count cannot override positive known remaining stock");
        stable(watch,day,route(0,10),3);
        var old = day.json();
        old.remove("routeStarts");
        old.remove("coveredRoute");
        var historyOnly = DeliveryProgress.Day.read(day.date,old);
        var before = historyOnly.json().toString();
        var saved = DeliveryProgressText.savedCompletionPanel(historyOnly,START+5*M);
        check(saved.complete() && saved.percent().equals("100%") && saved.headline().equals("배송 종료 · 10건")
                && before.equals(historyOnly.json().toString()) && historyOnly.metrics(START+5*M,false).completed() == 10,
                "finished legacy history restores the mint compact card without a read, write or extra completion");
        old.put("finished",false);
        var equal = DeliveryProgress.Day.read(day.date,old);
        check(DeliveryProgressText.savedCompletionPanel(equal,START+5*M).headline().equals("배송 종료 · 10건")
                && !equal.finished() && equal.metrics(START+5*M,false).completed() == 10,
                "matching verified same-session departure and completion also restore 100% without changing the history");
        stable(new DeliveryProgress.Watch(),equal,sample(true,Map.of(B,z(0,null))),5);
        check(!equal.partial() && DeliveryProgressText.savedCompletionPanel(equal,START+5*M) != null,
                "a late generic zero card also cannot invalidate a separately verified finished day");
        old.put("partial",true);
        var partial = DeliveryProgress.Day.read(day.date,old);
        check(DeliveryProgressText.savedCompletionPanel(partial,START+5*M) == null,
                "partial scope cannot use the arithmetic fallback even with an equal number");
        old.put("partial",false);
        old.remove("manualDeparted");
        var noTotal = DeliveryProgress.Day.read(day.date,old);
        check(DeliveryProgressText.savedCompletionPanel(noTotal,START+5*M) == null
                && DeliveryProgressText.savedCompletionPanel(historyOnly,START+24*60*M) == null,
                "unknown original load or a previous date never fills in a completed banner");
        var generic = day();
        watch = new DeliveryProgress.Watch();
        stable(watch,generic,route(0,0),0);
        stable(watch,generic,new DeliveryProgress.Sample(Map.of(),false,true),1);
        check(DeliveryProgressText.savedCompletionPanel(generic,START+2*M) == null && !generic.hasFirstDelivery(),
                "a generic zero card or empty list never manufactures finished state");
    }

    private static void completionBannerPreferenceDoesNotChangeTheJournal() throws Exception {
        var watch = new DeliveryProgress.Watch();
        var day = day();
        stable(watch,day,route(10,10),0);
        stable(watch,day,route(2,10),1);
        check(!DeliveryProgressText.hideCompletedBanner(true,day,START+2*M),
                "the completion preference does not hide an active delivery banner");
        stable(watch,day,route(0,10),3);
        var reopened = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        String journal = reopened.json().toString();
        check(DeliveryProgressText.hideCompletedBanner(true,day,START+4*M)
                && DeliveryProgressText.hideCompletedBanner(true,reopened,START+5*M),
                "confirmed completion suppresses the banner both live and after restart");
        check(!DeliveryProgressText.hideCompletedBanner(false,reopened,START+5*M)
                && DeliveryProgressText.lastConfirmedOverview(reopened,START+5*M).panel().percent().equals("100%")
                && journal.equals(reopened.json().toString()) && reopened.metrics(START+5*M,false).completed() == 10,
                "turning off suppression restores the summary without changing the journal or statistics");
        var placeholder = day();
        stable(new DeliveryProgress.Watch(),placeholder,route(0,0),0);
        check(!DeliveryProgressText.hideCompletedBanner(true,placeholder,START+5*M)
                && !DeliveryProgressText.hideCompletedBanner(true,reopened,START+24*60*M),
                "a standalone zero or completion from a previous date cannot trigger suppression");
    }

    private static void followupScanCancellationDoesNotInventDelivery() throws Exception {
        var watch = new DeliveryProgress.Watch();
        var day = day();
        day.setManualDeparture(11);
        stable(watch,day,route(11,11),0);
        stable(watch,day,route(4,11),1);
        stable(watch,day,route(0,11),2);
        var baseline = day.metrics(START+3*M,false);
        var historical = new DeliveryZoneSweep.Result(Map.of(B,z(1,null)),false);
        day.refreshRemaining(historical.zones());
        day.setSweepSnapshot(historical,true);
        check(baseline.completed() == 11 && day.savedCompletion(START+3*M).count() == 11
                && day.lastBannerRemaining() == 0 && day.sweepSnapshot().remaining() == 1,
                "historical sweep counts are not the current remaining load after a confirmed finish");

        var newScan = sample(false,Map.of(B,z(1,null)));
        stable(watch,day,newScan,3);
        day.rememberNames(Map.of(B,"가상 봉신리"));
        var reopened = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        var active = DeliveryProgressText.lastConfirmedOverview(reopened,START+4*M);
        check(reopened.savedCompletion(START+4*M) == null && reopened.lastBannerRemaining() == 1
                && !DeliveryProgressText.hideCompletedBanner(true,reopened,START+4*M)
                && active.panel().headline().equals("배송 중 · 남은 1건") && active.rows().get(0).name().equals("가상 봉신리")
                && reopened.metrics(START+4*M,false).equals(baseline),
                "the scan reopens the banner after restart but adds nothing to the journal");

        watch = new DeliveryProgress.Watch();
        var generic = sample(false,Map.of(C,z(0,null)));
        stable(watch,reopened,generic,4);
        check(reopened.additional().get(B).remaining() == 1 && reopened.metrics(START+5*M,false).equals(baseline)
                && reopened.savedCompletion(START+5*M) == null,
                "a generic zero and a missing card are not proof of delivery or cancellation");
        var sameCardZero = sample(false,Map.of(B,z(0,null)));
        stable(watch,reopened,sameCardZero,5);
        check(reopened.additional().get(B).remaining() == 0 && reopened.metrics(START+5*M,false).equals(baseline)
                && reopened.savedCompletion(START+5*M) == null,
                "the same directly read 1-to-0 is ambiguous too and must not modify completion timestamps");
        check(reopened.resolveAdditional(B,1,false,false,START+6*M)
                && !reopened.resolveAdditional(B,1,false,false,START+6*M), "a confirmed cancellation removes only the pending load once");
        var after = DeliveryProgress.Day.read(day.date,new JSONObject(reopened.json().toString()));
        check(after.metrics(START+6*M,false).equals(baseline) && after.departure().count() == 11
                && after.savedCompletion(START+6*M).count() == 11 && after.lastBannerRemaining() == 0
                && DeliveryProgressText.hideCompletedBanner(true,after,START+6*M) && after.sweepSnapshot().remaining() == 1,
                "cancel restores the previous complete state with identical count and first/last times even after restart");
        watch = new DeliveryProgress.Watch();
        stable(watch,after,newScan,7);
        stable(watch,after,generic,8);
        check(after.resolveAdditional(B,1,true,false,START+9*M)
                && after.metrics(START+9*M,false).equals(baseline) && after.savedCompletion(START+9*M).count() == 11,
                "backing out and deleting a scan without a visible same-card zero can be explicitly cancelled too");
    }

    private static void followupReceiptsResolveOnlyTheirOwnZone() throws Exception {
        String newScan = "d".repeat(64);
        var day = day();
        var watch = new DeliveryProgress.Watch();
        day.setManualDeparture(145);
        stable(watch,day,route(145,145),0);
        stable(watch,day,route(0,145),1);
        day.observeAdditional(Map.of(A,z(1,null)),false);
        check(day.resolveAdditional(A,1,true,true,START+2*M),"one extra was already confirmed by the driver");
        var baseline = day.metrics(START+2*M,false);
        day.observeAdditional(Map.of(B,z(1,null),C,z(1,null),newScan,z(1,null)),false);
        day.rememberNames(Map.of(B,"기타",C,"가상 현대",newScan,"가상 C"));
        var emptyTree = root(strip(1,card("기타","18~20시","0",true,0,8)),
                text("구분",8,215,53,235),text("전체",63,215,130,235),text("구역",8,244,51,265),
                text("조회된 결과가 없습니다.",95,459,300,484));
        var zeroOnlyTree = root(strip(1,card("기타","18~20시","0",true,0,8)),
                text("구분",8,215,53,235),text("전체",63,215,130,235),text("구역",8,244,51,265));
        check(DeliveryProgressReader.emptyDeliveryList(emptyTree,VIEW,DeliveryProgressReader.read(emptyTree,VIEW))
                        && !DeliveryProgressReader.emptyDeliveryList(zeroOnlyTree,VIEW,DeliveryProgressReader.read(zeroOnlyTree,VIEW)),
                "the placeholder alone does not show that the visible delivery list is empty");

        var previous = new ServerDeliveryWatch.Frame(Map.of(newScan,z(1,null)),newScan,true);
        var cleared = new ServerDeliveryWatch.Frame(Map.of(),null,true);
        var receipt = new ServerDeliveryWatch();
        receipt.observe(previous,0);
        receipt.observe(previous,500);
        receipt.observe(cleared,800);
        check(receipt.observe(cleared,1_300) == null && day.additionalRemaining() == 3,
                "a scan that disappears during loading is still pending without the matching cancellation");
        check(receipt.received(ServerDeliveryWatch.Notice.SCAN_CANCELLED,1_350),
                "the cancellation can reach the earlier row while the window loads");
        var cancelled = receipt.observe(cleared,1_800);
        check(new ServerDeliveryWatch.Result(newScan,1,0,ServerDeliveryWatch.Notice.SCAN_CANCELLED).equals(cancelled)
                        && day.cancelScans(cancelled.key(),cancelled.before(),cancelled.remaining(),START+3*M)
                        && !day.cancelScans(newScan,1,0,START+3*M),"only the newly cancelled C scan is removed");
        var saved = DeliveryProgress.Day.read(day.date,day.json());
        var pending = DeliveryProgressText.overview(saved,Map.of(),false,false,Map.of(),true,null,Set.of(),FULL_STRIP,START+3*M);
        check(saved.metrics(START+3*M,false).equals(baseline) && baseline.completed() == 146
                        && saved.additionalRemaining() == 2 && pending.rows().stream().allMatch(row -> row.additionalReview() == 1),
                "older unconfirmed rows stay reviewable even on the empty screen and their counts are not inferred");

        saved.observeAdditional(Map.of(newScan,z(1,null)),false);
        var photo = new DeliveryProgress.PhotoCompletionWatch();
        photo.remember(previous,2_000);
        photo.photoOpened(2_400);
        check(photo.received(ServerDeliveryWatch.Notice.SENT,4_300),"the new extra scan has a verified photo receipt");
        photo.observe(cleared,4_500);
        photo.observe(cleared,4_900);
        var delivered = photo.observe(cleared,5_300);
        check(delivered != null && saved.confirmServerAdditional(delivered.key(),delivered.before(),START+4*M)
                        && !saved.confirmServerAdditional(newScan,1,START+4*M)
                        && saved.additionalRemaining() == 2 && saved.metrics(START+4*M,false).completed() == 147,
                "a delivered extra is saved once and leaves different unresolved rows alone");
        check(saved.resolveAdditional(B,1,true,false,START+5*M)
                        && saved.resolveAdditional(C,1,true,false,START+5*M),"the other two entries can be individually dismissed as confirmed cancellations");
        var reopened = DeliveryProgress.Day.read(saved.date,saved.json());
        check(reopened.departure().count() == 145 && reopened.lastBannerRemaining() == 0
                        && reopened.savedCompletion(START+5*M).count() == 147
                        && DeliveryProgressText.hideCompletedBanner(true,reopened,START+5*M),
                "completion and its banner preference restore without changing the original departure count");
    }

    private static void followupScanKeepsOneParcelWhenTheZoneChanges() throws Exception {
        var watch = new DeliveryProgress.FollowupScanWatch();
        var day = day();
        day.setManualDeparture(146);
        var direct = new DeliveryProgress.Watch();
        stable(direct,day,route(146,146),0);
        stable(direct,day,route(0,146),1);
        var baseline = day.metrics(START+M,false);
        var temporary = Map.of(B,z(1,null));
        var assigned = Map.of(C,z(1,null));
        var both = Map.of(B,z(1,null),C,z(1,null));
        check(DeliveryProgress.FollowupScanWatch.scanSucceeded(List.of("스캔 성공."))
                        && !DeliveryProgress.FollowupScanWatch.scanSucceeded(List.of("스캔정보가 취소되었습니다.")),
                "only the scan-success message starts the reassignment window");
        watch.observe(Map.of(),null,Set.of(),100);
        watch.observe(temporary,B,Set.of(),400);
        watch.scanned(500);
        day.observeAdditional(temporary,false);
        day.rememberNames(Map.of(B,"기타"));
        check(watch.observe(both,B,Set.of(B),700).waiting() && day.additionalRemaining() == 1,
                "an overlapping newly assigned card during one scan does not add another parcel immediately");
        check(watch.observe(assigned,null,Set.of(B),900).waiting(),"a replacement must settle before moving the entry");
        var assignment = watch.observe(assigned,null,Set.of(B),1_300).assignment();
        check(assignment != null && day.reassignAdditionalScan(assignment,"가상 C")
                        && !day.reassignAdditionalScan(assignment,"가상 C"),
                "the replacement moves the tracked parcel without creating a second entry");
        var saved = DeliveryProgress.Day.read(day.date,day.json());
        check(saved.additional().keySet().equals(Set.of(C)) && saved.additionalRemaining() == 1
                        && saved.metrics(START+2*M,false).equals(baseline),
                "reopening preserves only the assigned parcel and the delivery history");
        check(saved.cancelScans(C,1,0,START+3*M) && saved.additionalRemaining() == 0
                        && saved.savedCompletion(START+3*M).count() == 146
                        && saved.metrics(START+3*M,false).equals(baseline),"the confirmed cancel leaves no temporary row behind");

        watch.observe(Map.of(),null,Set.of(),5_000);
        watch.scanned(5_100);
        watch.observe(temporary,B,Set.of(),5_300);
        check(watch.observe(both,B,Set.of(B),5_600).waiting()
                        && !watch.observe(both,B,Set.of(B),9_200).waiting(),
                "two cards that persist beyond the reassignment window remain independent");
        watch.observe(Map.of(),null,Set.of(B),10_000);
        watch.scanned(10_100);
        watch.observe(temporary,B,Set.of(B),10_200);
        check(watch.observe(assigned,null,Set.of(B),10_600).assignment() == null,
                "an older unresolved extra is never transferred to a new scan");
        watch.observe(Map.of(),null,Set.of(),11_000);
        watch.scanned(11_100);
        watch.observe(temporary,B,Set.of(),11_200);
        watch.scanned(11_400);
        check(!watch.observe(both,B,Set.of(B),11_600).waiting(),
                "separate scan confirmations must be allowed to contribute independent counts");
    }

    private static void missingMultiParcelScanCanBeCancelled() throws Exception {
        var watch = new DeliveryProgress.Watch();
        var day = day();
        day.setManualDeparture(12);
        stable(watch,day,route(12,12),0);
        stable(watch,day,route(5,12),1);
        stable(watch,day,route(0,12),2);
        var baseline = day.metrics(START+2*M,false);
        var scanned = sample(false,Map.of(B,z(2,null)));
        stable(watch,day,scanned,3);
        day.rememberNames(Map.of(B,"EE"));
        var present = DeliveryProgressText.overview(day,Map.of(),false,false,scanned.zones(),true,null,START+3*M);
        check(present.panel().headline().equals("배송 중 · 남은 2건") && !present.rows().get(0).canConfirm(),
                "the visible unchanged extra is not offered as a delivery or cancellation");
        var generic = sample(false,Map.of(C,z(0,null)));
        stable(watch,day,generic,4);
        var reopened = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        var unverified = DeliveryProgressText.overview(reopened,Map.of(),false,false,generic.zones(),true,null,START+4*M);
        check(!unverified.rows().get(0).canConfirm(),"a generic zero and missing extra card need verified row coverage");
        var missing = DeliveryProgressText.overview(reopened,Map.of(),false,false,generic.zones(),true,null,
                Set.of(),FULL_STRIP,START+4*M);
        check(missing.panel().headline().equals("처리 확인 대기 · 마지막 확인 2건")
                && missing.rows().get(0).name().equals("EE") && missing.rows().get(0).additionalReview() == 2
                && reopened.metrics(START+4*M,false).equals(baseline),
                "a generic zero plus two missing parcels offers a decision but does not change the journal");
        check(!reopened.resolveAdditional(B,2,false,false,START+4*M),"a stale two-parcel action cannot apply if the unchanged card returns");
        check(reopened.resolveAdditional(B,2,true,false,START+5*M)
                && !reopened.resolveAdditional(B,2,true,false,START+5*M),"explicit cancellation removes the last known two once");
        var after = DeliveryProgress.Day.read(day.date,new JSONObject(reopened.json().toString()));
        check(after.metrics(START+5*M,false).equals(baseline) && after.departure().count() == 12
                && after.lastBannerRemaining() == 0 && after.savedCompletion(START+5*M).count() == 12
                && DeliveryProgressText.hideCompletedBanner(true,after,START+5*M),
                "after relaunch 12 completions, first/last confirmation and the hidden completed banner are preserved");
    }

    private static void oldPendingLastCardCanBeDiscardedWithoutACompletion() throws Exception {
        var watch = new DeliveryProgress.Watch();
        var day = day();
        day.setManualDeparture(2);
        stable(watch,day,route(2,2),0);
        stable(watch,day,route(1,2),1);
        var seeded = sample(true,Map.of(A,z(1,2),B,z(1,1)));
        stable(watch,day,seeded,2);
        var left = sample(true,Map.of(A,z(0,2),B,z(1,1)));
        stable(watch,day,left,3);
        day.rememberVisibleRemaining(left);
        day.rememberNames(Map.of(A,"가상 기존",B,"가상 오스캔"));
        var historic = new DeliveryZoneSweep.Result(left.zones(),true);
        day.setSweepSnapshot(historic,true);
        var empty = sample(false,Map.of(C,z(0,null)));
        stable(watch,day,empty,4);
        var before = day.metrics(START+4*M,false);
        var banner = DeliveryProgressText.overview(day,historic.zones(),true,false,empty.zones(),true,null,Set.of(),FULL_STRIP,START+4*M);
        check(banner.panel().percent().equals("66%") && banner.panel().detail().equals("남은 1건")
                && banner.rows().stream().anyMatch(row -> row.key().equals(B) && row.canConfirm())
                && before.completed() == 2 && day.savedCompletion(START+4*M) == null,
                "legacy saved row reproduces 2 of 3 despite the generic zero and is offered for manual review only");
        check(day.discardLast(B,START+5*M) && !day.confirmLast(B,START+5*M) && !day.discardLast(B,START+5*M),
                "explicit scan cancellation invalidates both repeated review and any later legacy completion attempt");
        var restored = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        var after = DeliveryProgressText.lastConfirmedOverview(restored,START+5*M);
        check(restored.metrics(START+5*M,false).equals(before) && restored.departure().count() == 2
                && restored.lastBannerRemaining() == 0 && restored.sweepSnapshot().remaining() == 1
                && restored.currentSweep(historic).remaining() == 0 && after.panel().complete()
                && after.panel().headline().equals("배송 종료 · 2건") && after.rows().stream().noneMatch(row -> row.key().equals(B))
                && DeliveryProgressText.hideCompletedBanner(true,restored,START+5*M),
                "after restart the removed scan is not a live residual or completion, while old sweep and all timestamps remain intact");
    }

    private static void confirmedExtraDeliveryKeepsOriginalDeparture() throws Exception {
        var watch = new DeliveryProgress.Watch();
        var day = day();
        day.setManualDeparture(11);
        stable(watch,day,route(11,11),0);
        stable(watch,day,route(1,11),1);
        day.rememberNames(Map.of(A,"가상 첫 구역"));
        check(day.confirmLast(A,START+2*M),"first session is closed by an existing driver confirmation");
        var baseline = day.metrics(START+2*M,false);
        stable(watch,day,route(1,11),3); // Even the same zone can receive additional work.
        check(day.additional().get(A).remaining() == 1 && day.metrics(START+3*M,false).equals(baseline),
                "a previously closed zone can be reopened without undoing its driver confirmation");
        var gone = sample(false,Map.of(C,z(0,null)));
        stable(watch,day,gone,4);
        var review = DeliveryProgressText.overview(day,Map.of(),false,false,gone.zones(),true,null,Set.of(),FULL_STRIP,START+4*M);
        check(review.rows().size() == 1 && review.rows().get(0).additionalReview() == 1
                && day.metrics(START+4*M,false).equals(baseline), "card loss offers review only, not automatic completion");
        check(day.resolveAdditional(A,1,true,true,START+5*M)
                && !day.resolveAdditional(A,1,true,true,START+5*M), "confirmed actual delivery is idempotent");
        var after = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        stable(new DeliveryProgress.Watch(),after,gone,6);
        var result = after.metrics(START+6*M,false);
        check(result.completed() == 12 && result.first() == baseline.first() && result.last() == START+5*M
                && after.departure().count() == 11 && after.savedCompletion(START+6*M).count() == 12
                && after.lastBannerRemaining() == 0 && DeliveryProgressText.hideCompletedBanner(true,after,START+6*M),
                "verified additional delivery retains departure, advances the journal once, and restores completion");
    }

    private static DeliveryProgress.Day firstRound(DeliveryProgress.Watch watch,boolean swept) {
        var day = day();
        var load = sample(false,Map.of(A,z(5,null)));
        stable(watch,day,load,0);
        if (swept) {
            var sweep = new DeliveryZoneSweep.Result(load.zones(),true);
            day.offerInitialSweep(sweep,START);
            day.rememberSweepStarts(sweep);
            day.setSweepSnapshot(sweep,false);
        }
        day.rememberNames(Map.of(A,"가상 1"));
        check(day.confirmServerFinal(A,5,START+M),"the first round is delivered with a photo receipt");
        return day;
    }

    private static void secondRoundIsAddedToTheSameDay() throws Exception {
        for (boolean swept : new boolean[]{false,true}) for (boolean sameZone : new boolean[]{false,true}) {
            String where = " (swept "+swept+", same zone "+sameZone+")";
            var watch = new DeliveryProgress.Watch();
            var day = firstRound(watch,swept);
            var first = day.metrics(START+M,false);
            check(day.followupMode() == swept,"a swept first round looks like a finished day"+where);
            String again = sameZone ? A : C;
            var load = Map.of(again,z(30,null),B,z(20,null));
            stable(watch,day,sample(false,load),60);
            int added = day.startRound(new DeliveryZoneSweep.Result(load,true),Map.of(again,"가상 1",B,"가상 2"),START+61*M);
            check(added == 50 && !day.followupMode() && day.additional().isEmpty() && !day.finished(),
                    "the refreshed second load joins the day"+where);
            check(day.metrics(START+61*M,false).equals(first),"adding load never adds a completion"+where);
            check(day.startRound(new DeliveryZoneSweep.Result(load,true),Map.of(),START+62*M) == 0,
                    "refreshing again does not add the same load twice"+where);
            var route = day.routeProgress(Map.of());
            check(route.total() == 55 && route.remaining() == 50 && route.completed() == 5 && route.entire()
                    && day.departure().count() == 55 && day.lastBannerRemaining() == 50,"both rounds share one total"+where);
            var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
            var after = new DeliveryProgress.Watch();
            stable(after,saved,sample(false,load),63);
            stable(after,saved,sample(false,Map.of(again,z(10,null),B,z(20,null))),70);
            check(saved.metrics(START+70*M,false).completed() == 25 && saved.routeProgress(Map.of()).remaining() == 30,
                    "second-round decreases count after a restart too"+where);
            check(saved.confirmServerFinal(again,10,START+80*M) && saved.confirmServerFinal(B,20,START+90*M),
                    "both zones can finish again"+where);
            var end = DeliveryProgress.Day.read(saved.date,saved.json());
            check(end.savedCompletion(START+90*M).count() == 55 && end.comparison().difference() == 0,
                    "the whole day ends at the sum of both rounds"+where);
        }
    }

    private static void secondRoundWaitsForProof() throws Exception {
        var load = new DeliveryZoneSweep.Result(Map.of(A,z(5,null),B,z(20,null)),true);
        for (boolean swept : new boolean[]{false,true}) {
            var day = firstRound(new DeliveryProgress.Watch(),swept);
            String before = day.json().toString();
            var old = new DeliveryZoneSweep.Result(Map.of(A,z(5,null)),true);
            check(day.startRound(old,Map.of(),START+M+30_000) == 0 && before.equals(day.json().toString()),
                    "the old count listed right after a completion is not a new round");
            check(day.startRound(new DeliveryZoneSweep.Result(load.zones(),false),Map.of(),START+60*M) == 0,
                    "a list that was not read to both ends adds nothing");
        }
        var early = firstRound(new DeliveryProgress.Watch(),false);
        check(early.startRound(load,Map.of(),START+M+30_000) == 20 && early.zone(A).remaining() == 0
                && early.zone(B).remaining() == 20 && early.metrics(START+2*M,false).completed() == 5,
                "only the other zone joins while the finished card may still be old");
        var day = firstRound(new DeliveryProgress.Watch(),true);
        check(day.startRound(new DeliveryZoneSweep.Result(Map.of(B,z(1,null)),true),Map.of(),START+60*M) == 0,
                "one extra scan after the finish keeps its own confirmation");
        day.observeAdditional(Map.of(A,z(9,null)),false);
        day.observeAdditional(Map.of(A,z(5,null)),false);
        check(day.startRound(load,Map.of(),START+60*M) == 0 && day.additional().get(A).toReview(false) == 4,
                "parcels that already left the extra load are asked about, not dropped");
        var plain = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,plain,route(10,10),0);
        stable(watch,plain,route(6,10),1);
        check(plain.startRound(new DeliveryZoneSweep.Result(Map.of(A,z(6,10)),true),Map.of(),START+60*M) == 0
                && plain.metrics(START+60*M,false).completed() == 4,"an ordinary refresh in a single round changes nothing");
    }

    private static void timeBetweenRoundsIsABreak() throws Exception {
        var load = new DeliveryZoneSweep.Result(Map.of(A,z(30,null),B,z(20,null)),true);
        for (boolean swept : new boolean[]{false,true}) {
            var day = firstRound(new DeliveryProgress.Watch(),swept);
            check(day.startRound(load,Map.of(),START+61*M) == 50 && day.restEndsAt(START+61*M),"the wait for the second round is a break");
            var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
            check(saved.confirmServerFinal(A,30,START+71*M),"the second round goes on after a restart");
            var metric = saved.metrics(START+71*M,false);
            check(metric.workMs() == 10*M && metric.breakMs() == 60*M && metric.completed() == 35,
                    "only the delivery time counts for the average speed");
        }
        var soon = firstRound(new DeliveryProgress.Watch(),true);
        check(soon.startRound(load,Map.of(),START+6*M) == 50 && !soon.restEndsAt(START+6*M),"a short gap is ordinary work");
        var taken = firstRound(new DeliveryProgress.Watch(),true);
        check(taken.pause(START+11*M) && taken.resume(START+41*M) && taken.startRound(load,Map.of(),START+61*M) == 50,"the driver took a break");
        var reopened = DeliveryProgress.Day.read(taken.date,taken.json());
        check(reopened.confirmServerFinal(A,30,START+71*M) && reopened.metrics(START+71*M,false).breakMs() == 50*M,
                "a break taken by the driver is never counted twice");
        var paused = firstRound(new DeliveryProgress.Watch(),true);
        check(paused.pause(START+21*M) && paused.startRound(load,Map.of(),START+61*M) == 50 && paused.paused(),
                "a running break stays under the driver's control");
        var resumed = DeliveryProgress.Day.read(paused.date,paused.json());
        check(resumed.resume(START+61*M) && resumed.confirmServerFinal(A,30,START+71*M)
                && resumed.metrics(START+71*M,false).workMs() == 10*M,"the wait before it is a break as well");
    }

    private static void scansReopenAFinishedZone() throws Exception {
        var day = firstRound(new DeliveryProgress.Watch(),false);
        var cards = Map.of(A,z(3,null));
        long at = START+2*M;
        check(day.addScans(cards,Map.of(),0,0,at) == 0 && day.addScans(cards,Map.of(),2,0,at) == 0
                && day.addScans(cards,Map.of(),0,START+M/2,at) == 0 && day.zone(A).remaining() == 0,
                "an old list without a later or matching scan stays finished");
        var later = DeliveryProgress.Day.read(day.date,day.json());
        check(later.addScans(cards,Map.of(),1,START+M+5_000,START+M+10_000) == 0
                && later.addScans(cards,Map.of(),0,START+M+5_000,START+M+40_000) == 3,
                "a scan after the finish proves the card once the list had time to reload");
        check(day.addScans(cards,Map.of(),3,0,at) == 3 && day.addScans(cards,Map.of(),3,0,at) == 0,"three new scans are added once");
        var saved = DeliveryProgress.Day.read(day.date,day.json());
        check(saved.zone(A).remaining() == 3 && saved.metrics(START+2*M,false).completed() == 5,"the reopened zone survives a restart");
        check(saved.confirmServerFinal(A,3,START+3*M) && saved.metrics(START+3*M,false).completed() == 8
                && saved.routeProgress(Map.of()).total() == 8,"the next batch in the same zone is counted as well");
    }

    private static void scansAfterTheFinishJoinTheDay() throws Exception {
        for (boolean sameZone : new boolean[]{true,false}) for (boolean observed : new boolean[]{true,false}) {
            String where = " (same zone "+sameZone+", listed first "+observed+")";
            var day = firstRound(new DeliveryProgress.Watch(),true);
            String key = sameZone ? A : B;
            var cards = Map.of(key,z(11,null));
            if (observed) {
                stable(new DeliveryProgress.Watch(),day,sample(false,cards),3);
                check(day.additional().get(key).remaining() == 11,"the finished day first shows extra parcels"+where);
            }
            check(day.followupMode() && day.mayAddScans(cards),"the first batch looks like a finished day"+where);
            var first = day.metrics(START+4*M,false);
            check(day.addScans(cards,Map.of(key,"가상 1"),0,0,START+4*M) == 0,"no scan message adds nothing"+where);
            check(day.addScans(cards,Map.of(key,"가상 1"),1,START+3*M,START+4*M) == 11 && !day.followupMode()
                    && !day.finished() && day.additional().isEmpty(),"the next batch joins without a refresh"+where);
            check(day.metrics(START+4*M,false).equals(first) && !day.restEndsAt(START+4*M),"no completion and no break is made up"+where);
            var route = day.routeProgress(Map.of());
            check(route.total() == 16 && route.remaining() == 11 && route.completed() == 5 && route.entire()
                    && day.lastBannerRemaining() == 11 && day.departure().count() == 16,"both batches share one total"+where);
            var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
            var watch = new DeliveryProgress.Watch();
            stable(watch,saved,sample(false,cards),5);
            stable(watch,saved,sample(false,Map.of(key,z(10,null))),6);
            check(saved.metrics(START+6*M,false).completed() == 6 && saved.additional().isEmpty(),
                    "a delivery counts by itself instead of asking"+where);
            check(saved.confirmServerFinal(key,10,START+7*M) && saved.savedCompletion(START+7*M).count() == 16
                    && saved.comparison().difference() == 0,"the day can finish again"+where);
            check(saved.addScans(Map.of(C,z(1,null)),Map.of(C,"가상 3"),1,START+8*M,START+9*M) == 1
                    && saved.routeProgress(Map.of()).total() == 17,"a third batch of one parcel joins as well"+where);
        }
        var open = firstRound(new DeliveryProgress.Watch(),true);
        var watch = new DeliveryProgress.Watch();
        stable(watch,open,sample(false,Map.of(A,z(11,null))),3);
        stable(watch,open,sample(false,Map.of(A,z(10,null))),4);
        check(open.addScans(Map.of(A,z(10,null)),Map.of(),1,START+3*M,START+5*M) == 0,"an open question is answered first");
        check(open.resolveAdditional(A,1,false,true,START+5*M)
                && open.addScans(Map.of(A,z(12,null)),Map.of(),2,START+6*M,START+7*M) == 12
                && open.routeProgress(Map.of()).total() == 18 && open.metrics(START+7*M,false).completed() == 6,
                "after the answer the next scan joins the rest");
        var temporary = firstRound(new DeliveryProgress.Watch(),true);
        check(temporary.addScans(Map.of(C,z(1,null)),Map.of(C,"기타"),1,START+3*M,START+4*M) == 1
                && temporary.releaseTemporary(C) && temporary.addScans(Map.of(A,z(1,null)),Map.of(),0,START+3*M,START+4*M) == 1
                && temporary.routeProgress(Map.of()).total() == 6,"a temporary card that joined moves as one parcel");
        var extra = firstRound(new DeliveryProgress.Watch(),true);
        stable(new DeliveryProgress.Watch(),extra,sample(false,Map.of(C,z(1,null))),3);
        extra.rememberNames(Map.of(C,"기타"));
        check(extra.releaseTemporary(C) && extra.addScans(Map.of(A,z(1,null)),Map.of(),1,START+3*M,START+4*M) == 1
                && extra.routeProgress(Map.of()).total() == 6,"an extra temporary card moves as one parcel");
        var rested = firstRound(new DeliveryProgress.Watch(),true);
        check(rested.addScans(Map.of(A,z(9,null)),Map.of(),1,START+60*M,START+61*M) == 9 && rested.restEndsAt(START+61*M),
                "a long wait before the next scan is a break");
    }

    private static DeliveryProgressText.ZoneRow timed(String key,String name,int remaining,Integer total,long completed,
                                                      boolean canConfirm,boolean server) {
        return new DeliveryProgressText.ZoneRow(key,name,remaining,false,remaining == 0,canConfirm,false,server,false,total,
                completed,remaining == 0,0,false);
    }

    private static DeliveryCardRow.Vanish.Gone hold(DeliveryCardRow.Vanish watch,Map<String,DeliveryProgress.Zone> row,
                                                    long from,long to) {
        DeliveryCardRow.Vanish.Gone found = null;
        for (long at = from; at <= to; at += 300) {
            var gone = watch.observe(row,at);
            if (gone != null) { check(found == null,"a vanished zone is reported once"); found = gone; }
        }
        return found;
    }

    private static void lastParcelBesideTheScreenCompletesItself() throws Exception {
        var before = Map.of(A,z(1,null),B,z(27,null),C,z(65,null));
        var after = Map.of(B,z(27,null),C,z(65,null));
        var one = new DeliveryCardRow.Vanish.Gone(A,1);

        var watch = new DeliveryCardRow.Vanish();
        check(hold(watch,before,0,1_500) == null,"a first row is only a starting point");
        watch.sent(10_000);
        check(hold(watch,before,60_000,61_800) == null && one.equals(hold(watch,after,62_100,64_000)),
                "a sent last parcel completes after the photo screen even if the old row shows first");
        check(hold(watch,after,64_300,75_000) == null,"it is not completed twice");

        watch = new DeliveryCardRow.Vanish();
        hold(watch,before,0,1_500);
        check(hold(watch,after,2_000,4_000) == null,"a vanished card waits for a notice");
        watch.sent(4_100);
        check(one.equals(hold(watch,after,4_300,6_000)),"a notice shortly after the card left still counts");

        watch = new DeliveryCardRow.Vanish();
        hold(watch,before,0,1_500);
        check(hold(watch,after,2_000,30_000) == null,"no notice, no completion");
        watch.sent(30_100);
        check(hold(watch,after,30_300,45_000) == null,"a later notice does not claim an old vanish");

        watch = new DeliveryCardRow.Vanish();
        hold(watch,before,0,1_500);
        watch.sent(1_600);
        watch.reset();
        check(hold(watch,after,2_000,12_000) == null,"a cancelled scan never completes");

        for (var other : List.of(Map.of(B,z(26,null),C,z(65,null)),Map.of(B,z(28,null),C,z(65,null)),Map.of(C,z(65,null)),
                Map.of(B,z(27,null),C,z(65,null),"d".repeat(64),z(1,null)))) {
            watch = new DeliveryCardRow.Vanish();
            hold(watch,before,0,1_500);
            watch.sent(1_600);
            check(hold(watch,other,2_000,12_000) == null,"any other change in the row leaves the card for the driver");
        }

        watch = new DeliveryCardRow.Vanish();
        hold(watch,Map.of(A,z(2,null),B,z(27,null),C,z(65,null)),0,1_500);
        watch.sent(1_600);
        check(hold(watch,before,2_000,5_000) == null && hold(watch,after,5_300,20_000) == null,
                "the notice of an ordinary decrease is used up by it");

        watch = new DeliveryCardRow.Vanish();
        hold(watch,before,0,1_500);
        watch.sent(1_600);
        check(hold(watch,before,1_800,12_000) == null && hold(watch,after,12_300,25_000) == null,
                "a notice that changed nothing is dropped");
        watch = new DeliveryCardRow.Vanish();
        hold(watch,before,0,1_500);
        watch.sent(1_600);
        watch.observe(after,2_000);
        check(watch.observe(null,2_300) == null && watch.observe(after,2_600) == null && watch.settling(),
                "an unreadable moment starts the wait again");
    }

    private static void sameZoneWithAnotherTimeSharesARow() {
        var first = timed("a1","가상 1",0,19,19,false,true);
        var other = timed("b","가상 2",46,46,0,false,false);
        var second = timed("a2","가상 1",27,27,0,false,false);
        var shown = DeliveryProgressText.bannerRows(List.of(other,second,first));
        check(shown.size() == 2 && shown.get(0).equals(other) && shown.get(1).key().equals("a2")
                && shown.get(1).rowStatus().equals("남은 27건 · 19 / 46건 완료") && !shown.get(1).finished(),
                "two times of one zone share a row, and an earlier round does not make it the current zone");
        check(DeliveryProgressText.bannerRows(List.of(first,second)).get(0).rowStatus().equals("남은 27건 · 19 / 46건 완료"),
                "the finished card listed first joins the one being worked");
        var both = DeliveryProgressText.bannerRows(List.of(first,timed("a2","가상 1",0,27,27,false,true)));
        check(both.size() == 1 && both.get(0).finished()
                && both.get(0).rowStatus().equals("완료 · 46 / 46건 완료 · 서버 전송 확인"),"both done read as one finished zone");
        var listed = DeliveryProgressText.bannerRows(List.of(timed("a1","가상 1",5,9,4,false,false),second));
        check(listed.size() == 1 && listed.get(0).remaining() == 32 && listed.get(0).rowStatus().equals("남은 32건 · 4 / 36건 완료"),
                "two cards on the list at once are added up");
        var asked = timed("a1","가상 1",1,19,18,true,false);
        check(DeliveryProgressText.bannerRows(List.of(second,asked)).contains(asked)
                && DeliveryProgressText.bannerRows(List.of(second,asked)).size() == 2,"a card awaiting an answer keeps its own row");
        check(DeliveryProgressText.bannerRows(List.of(timed("a1","가상 1",0,null,3,false,false),second)).get(0).rowStatus()
                .equals("남은 27건 · 3건 완료 기록"),"an unknown start is not guessed");
    }

    private static void wholeRowIsReadWithoutSwiping() throws Exception {
        var row = List.of(List.of("가상 1","14~16시","46"),List.of("가상 1","16~18시","27"),List.of("3-1","15~17시","6"),
                List.of("가상 4","15~17시","65"));
        var seen = List.of(DeliveryProgressReader.rowCard(row.get(0)),DeliveryProgressReader.rowCard(row.get(1)));
        var cards = DeliveryCardRow.cards(row,seen);
        check(cards != null && cards.size() == 4 && cards.stream().mapToInt(DeliveryProgressReader.Card::remaining).sum() == 144
                && cards.get(2).name().equals("3-1"),"cards beside the screen are read with those on it");
        check(DeliveryCardRow.cards(row,List.of()) == null,"a row nothing on screen vouches for is not used");
        check(DeliveryCardRow.cards(row,List.of(DeliveryProgressReader.rowCard(List.of("가상 1","14~16시","45")))) == null,
                "a row that disagrees with the screen is not used");
        check(DeliveryCardRow.cards(row,List.of(DeliveryProgressReader.rowCard(List.of("가상 9","14~16시","46")))) == null,
                "a card on screen missing from the row stops it");
        check(DeliveryCardRow.cards(List.of(row.get(0),List.of("가상 2","14~16시")),List.of(seen.get(0))) == null
                && DeliveryCardRow.cards(List.of(row.get(0),List.of()),List.of(seen.get(0))) == null,
                "one unreadable card makes the whole row unusable");
        check(DeliveryCardRow.cards(List.of(row.get(0),row.get(0)),List.of(seen.get(0))) == null,"a card listed twice is not used");

        var two = List.of(cards.get(0),cards.get(3));
        var zones = DeliveryCardRow.zones(two,List.of(A,B),key -> key);
        check(zones.equals(Map.of(A,z(46,null),B,z(65,null))),"each card keeps its own count");
        check(DeliveryCardRow.zones(two,List.of(A,B),key -> C) == null,"two cards never share one saved zone");
        check(DeliveryCardRow.zones(two,List.of(A,B),key -> A).keySet().equals(java.util.Set.of(A,B)),
                "two listed time windows stay separate");
        check(DeliveryCardRow.zones(two,java.util.Arrays.asList(A,null),key -> key) == null,"a card without a key stops the row");

        var watch = new DeliveryCardRow(1_000);
        check(!watch.settled(zones,1_000) && !watch.settled(zones,1_300) && watch.settled(zones,1_400),"the row must hold for a moment");
        check(!watch.settled(Map.of(A,z(45,null),B,z(65,null)),1_500) && !watch.settled(null,1_700) && !watch.settled(zones,2_200),
                "a changed or failed read starts the wait again");
        check(!watch.expired(2_500) && watch.expired(2_600),"an unreadable row hands over to swiping");

        var sweep = new DeliveryZoneSweep();
        sweep.acceptWholeRow(zones);
        check(sweep.done() && sweep.result().entire() && sweep.remaining() == 111,"a whole row counts as a full check");
        var before = firstRound(new DeliveryProgress.Watch(),true);
        long done = before.metrics(START+60*M,false).completed();
        check(before.startRound(sweep.result(),Map.of(A,"가상 1",B,"가상 4"),START+60*M) == 111
                && before.metrics(START+60*M,false).completed() == done,"a second load is joined and no delivery is added");
    }

    private static void everyScanOfABatchRaisesItsZone() throws Exception {
        for (boolean sameZone : new boolean[]{true,false}) for (boolean toasts : new boolean[]{true,false}) {
            String where = " (same zone "+sameZone+", every scan message "+toasts+")";
            var day = firstRound(new DeliveryProgress.Watch(),true);
            String key = sameZone ? A : B;
            var names = Map.of(key,"가상 2");
            var watch = new DeliveryProgress.Watch();
            long at = START+3*M;
            check(day.addScans(Map.of(key,z(1,null)),names,1,at-1_000,at) == 1,"the first scan joins at once"+where);
            for (int count=2;count<=4;count++) {
                at += 5_000;
                // The ordinary reading can see the raised card first and must not swallow the scan.
                stable(watch,day,sample(false,Map.of(key,z(count,null))),3);
                if (toasts || count == 4) check(day.addScans(Map.of(key,z(count,null)),names,1,at-1_000,at) == (toasts ? 1 : 3),
                        "later scans raise the open zone"+where);
            }
            check(day.addScans(Map.of(key,z(4,null)),names,1,at-1_000,at) == 0,"the same card is not added twice"+where);
            check(day.routeProgress(Map.of()).total() == 9 && day.routeProgress(Map.of()).remaining() == 4
                    && day.departure().count() == 9,"all four parcels are in the total"+where);
            for (int left=3;left>=1;left--) stable(watch,day,sample(false,Map.of(key,z(left,null))),8-left);
            check(day.metrics(START+8*M,false).completed() == 8,"three deliveries are counted"+where);
            check(day.addScans(Map.of(key,z(2,null)),names,0,at,START+8*M) == 0,"an old scan does not undo a delivery"+where);
            var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
            check(saved.confirmServerFinal(key,1,START+9*M) && saved.savedCompletion(START+9*M).count() == 9
                    && saved.comparison().difference() == 0,"four of four are counted"+where);
        }
        var fresh = day();
        var load = new DeliveryZoneSweep.Result(Map.of(A,z(1,null)),true);
        stable(new DeliveryProgress.Watch(),fresh,sample(false,load.zones()),0);
        fresh.offerInitialSweep(load,START);
        fresh.rememberSweepStarts(load);
        fresh.setSweepSnapshot(load,false);
        check(fresh.addScans(Map.of(A,z(4,null)),Map.of(),3,START+M,START+M) == 3
                && fresh.routeProgress(Map.of()).total() == 4,"scans after an early refresh count before the first delivery too");
        var stale = firstRound(new DeliveryProgress.Watch(),false);
        var watch = new DeliveryProgress.Watch();
        stable(watch,stale,sample(false,Map.of(B,z(5,null))),3);
        stable(watch,stale,sample(false,Map.of(B,z(4,null))),4);
        check(stale.addScans(Map.of(B,z(5,null)),Map.of(),0,START+4*M+1_000,START+4*M+5_000) == 0,
                "a count from before a delivery is not raised right after it");
    }

    private static void temporaryScanCardIsNotCountedTwice() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var scans = new DeliveryProgress.ScanLoadWatch();
        scans.scanned(0);
        var other = Map.of(C,z(1,null));
        stable(watch,day,sample(false,other),0);
        day.rememberNames(Map.of(C,"기타"));
        scans.observe(other,C,true,100);
        var moved = Map.of(A,z(1,null));
        check(scans.observe(moved,null,true,600).moved() == null,"a list that is still changing decides nothing");
        stable(watch,day,sample(false,moved),1);
        check(C.equals(scans.observe(moved,null,true,1_700).moved()) && day.releaseTemporary(C) && !day.releaseTemporary(C),
                "the parcel that moved to its own zone leaves the temporary card");
        check(day.routeProgress(Map.of()).remaining() == 1 && day.metrics(START+M,false).completed() == 0
                && DeliveryProgress.Day.read(day.date,day.json()).zone(C) == null,"one scan stays one parcel");
        var gone = new DeliveryProgress.ScanLoadWatch();
        gone.observe(other,C,true,0);
        gone.observe(Map.of(),null,true,500);
        check(gone.observe(Map.of(),null,true,1_600).moved() == null,"a temporary card that only vanished was not moved");
        var idle = new DeliveryProgress.ScanLoadWatch();
        idle.scanned(0);
        idle.observe(moved,null,true,100);
        check(idle.observe(moved,null,true,1_200).scans() == 1 && idle.observe(moved,null,true,12_000).scans() == 0,
                "a scan that added nothing expires");
    }

    private static void outsideBannerShowsSavedProgressWithoutPolling() throws Exception {
        var watch = new DeliveryProgress.Watch();
        var day = day();
        stable(watch,day,route(10,10),0);
        var scoped = route(8,10);
        stable(watch,day,scoped,1);
        day.rememberVisibleRemaining(scoped);
        day.rememberNames(Map.of(A,"가상 구역"));
        var reopened = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        String before = reopened.json().toString();
        var saved = DeliveryProgressText.lastConfirmedOverview(reopened,START+30*M);
        check(saved.panel().percent().equals("20%") && saved.panel().headline().equals("2 / 10건 완료")
                && saved.panel().detail().equals("남은 8건") && saved.panel().scope().contains("마지막 확인")
                && saved.eta().isEmpty() && saved.rows().size() == 1 && saved.rows().get(0).name().equals("가상 구역")
                && saved.rows().get(0).remaining() == 8 && !saved.rows().get(0).selected(),
                "outside overview restores progress, total, and zone data without presenting it as live");
        check(before.equals(reopened.json().toString()) && reopened.metrics(START+30*M,false).completed() == 2
                && saved.equals(DeliveryProgressText.lastConfirmedOverview(reopened,START+60*M)),
                "reopening the saved snapshot does not record completion or compute a changing rate while away");

        var partial = day();
        watch = new DeliveryProgress.Watch();
        var two = sample(false,Map.of(A,z(3,4),B,z(1,1)));
        stable(watch,partial,two,0);
        partial.rememberNames(Map.of(A,"가상 1",B,"가상 2"));
        check(partial.canConfirmLast(B),"fixture includes a last package that can be confirmed on the delivery screen");
        var one = sample(false,Map.of(A,z(3,4)));
        stable(watch,partial,one,1);
        partial.rememberVisibleRemaining(one);
        var only = DeliveryProgressText.lastConfirmedOverview(partial,START+10*M);
        check(only.panel().percent().equals("0%") && only.panel().detail().equals("남은 3건")
                && only.panel().scope().startsWith("마지막 확인 · 확인한 구역 기준") && only.rows().size() == 2
                && only.rows().stream().noneMatch(row -> row.canConfirm() || row.reviewDeferred()),
                "outside partial snapshot keeps previous rows, identifies its scope, and exposes no completion actions");
        partial.acceptSweepSnapshot(new DeliveryZoneSweep.Result(two.zones(),false),true);
        var swept = DeliveryProgressText.lastConfirmedOverview(partial,START+10*M);
        check(swept.panel().detail().equals("남은 4건") && swept.rows().size() == 2,
                "the saved sweep remains the last confirmed aggregate after leaving its screen");

        stable(new DeliveryProgress.Watch(),reopened,route(0,10),31);
        var complete = DeliveryProgressText.lastConfirmedOverview(
                DeliveryProgress.Day.read(day.date,reopened.json()),START+45*M);
        check(complete.panel().complete() && complete.panel().percent().equals("100%")
                && complete.panel().headline().equals("배송 종료 · 10건"),
                "the non-delivery path restores the saved completion summary after a restart");
        check(DeliveryProgressText.lastConfirmedOverview(day(),START) == null,
                "a day without observations does not invent a last confirmed snapshot");
    }

    private static void outsideBannerExpansionFollowsScreenChangesOnly() {
        var state = new DeliveryProgressPlacement.Expansion();
        state.toggle();
        check(state.showOutside(10) && !state.shownExpanded(),"leaving the delivery screen collapses the card");
        state.toggle();
        check(!state.showOutside(10) && !state.showOutside(-1) && state.shownExpanded(),
                "tapping the dot works outside and repeated reads or a missing root cannot close it");
        check(state.showOutside(11) && !state.shownExpanded(),"a different foreground window collapses the card once");
        state.toggle();
        check(state.showDelivery() && !state.shownExpanded(),"returning to the delivery screen does not auto-open it");
        state.reset();
        state.showOutside(12);
        state.present(true);
        check(state.shownExpanded(),"startup with completed history opens the mint summary without a delivery visit");
        state.toggle();
        state.present(true);
        check(!state.shownExpanded(),"an unchanged completion summary stays collapsed after a tap");
    }

    private static void bannerSettingsKeepBackgroundAndAnchorsSeparate() {
        var screen = DeliveryProgressPlacement.screenBounds(VIEW,4);
        var gap = DeliveryProgressPlacement.bannerBounds(VIEW,235,714,4);
        var first = DeliveryProgressPlacement.movementBounds(screen,gap,false,false,false);
        var moved = DeliveryProgressPlacement.movementBounds(screen,gap,true,false,false);
        var away = DeliveryProgressPlacement.movementBounds(screen,gap,true,true,false);
        var scan = DeliveryProgressPlacement.movementBounds(screen,gap,true,false,true);
        check(DeliveryProgressPlacement.place(scan,60,60,180,30).top() > 235
                && DeliveryProgressPlacement.place(moved,60,60,180,30).top() == 30,
                "scan temporarily clears the cards even when the saved banner anchor is above the filters");
        var defaultDot = DeliveryProgressPlacement.place(first,60,60,null,null);
        check(defaultDot.top() > 235 && defaultDot.bottom() < 714 && first.equals(gap),
                "a never-moved banner still starts below the filter and above the app footer");
        var opening = DeliveryProgressPlacement.movementBounds(screen,null,false,false,false);
        var outside = DeliveryProgressPlacement.movementBounds(screen,gap,false,true,false);
        check(opening.equals(screen)
                        && DeliveryProgressPlacement.anchored(outside,gap,60,60,null,null).equals(defaultDot),
                "an unrecognized delivery layout keeps a safe overlay, and a known default keeps its anchor outside");
        var savedDuringOpening = DeliveryProgressPlacement.movementBounds(screen,null,true,false,false);
        check(DeliveryProgressPlacement.anchored(savedDuringOpening,null,60,60,180,30)
                        .equals(DeliveryProgressPlacement.anchored(moved,gap,60,60,180,30))
                        && DeliveryProgressPlacement.movementBounds(screen,null,true,false,true) == null,
                "a saved user anchor survives a missing delivery layout while scanning still requires a safe gap");
        var top = DeliveryProgressPlacement.place(moved,60,60,-25,-120);
        var bottom = DeliveryProgressPlacement.place(away,60,60,350,820);
        check(top.top() == screen.top() && top.top() < gap.top()
                && bottom.bottom() == screen.bottom() && bottom.bottom() > gap.bottom(),
                "drag may leave the list but must stop at the system safe limits");
        var expanded = DeliveryProgressPlacement.place(moved,310,180,bottom.left(),bottom.top());
        check(expanded.bottom() == screen.bottom()
                && DeliveryProgressPlacement.place(moved,60,60,bottom.left(),bottom.top()).equals(bottom),
                "expanding may clamp the larger rectangle without losing the draggable compact anchor");
        int defaultColor = DeliveryProgressText.bannerBackground(DeliveryProgressText.DEFAULT_TRANSPARENCY);
        int faint = DeliveryProgressText.bannerBackground(1000);
        check((defaultColor >>> 24) == 217 && (faint >>> 24) == 64
                && (defaultColor & 0xFFFFFF) == (faint & 0xFFFFFF)
                && DeliveryProgressText.bannerBackground(-20) >>> 24 == 255,
                "the persisted slider only changes the background alpha across supported bounds");
    }

    private static void departureReportAndDirectEntryStaySeparate() throws Exception {
        var day = day();
        var proof = new DeliveryProgressReader.ReportWatch();
        var ordinary = root(text("배달완료",110,28,290,57),
                text("남은 120건",10,85,245,105),text("전송 120건",10,116,245,139));
        var scheduled = root(text("배송출발",110,30,290,55),text("등록 120건",10,85,240,112));
        var perPress = root(text("배송출발 전송 결과",10,27,265,54),text("전송 완료 120건",10,72,265,102));
        for (var view : List.of(ordinary,scheduled,perPress)) {
            var parsed = DeliveryProgressReader.reconciliation(view);
            proof.observe(day,parsed,100); proof.observe(day,parsed,600);
        }
        day.refreshRemaining(Map.of(A,z(120,null)));
        check(day.departure().source() == DeliveryProgress.DepartureSource.UNKNOWN && day.departure().count() == null
                && DeliveryProgressText.departureLabel(day.departure()).equals("출발 건수 확인 불가"),
                "remaining, scheduled and per-press results cannot stand for the day's departed total");
        check(day.setManualDeparture(0) && day.departure().count() == 0
                && day.departure().source() == DeliveryProgress.DepartureSource.DIRECT,
                "a direct zero is different from no departed count");
        check(day.setManualDeparture(128) && day.manualDeparture() == 128 && !day.hasFirstDelivery(),
                "manual count can be edited without creating delivery completions");
        var reloaded = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        check(reloaded.departure().count() == 128
                && DeliveryProgressText.comparison(reloaded).get(0).contains("배송출발 128건 (직접 입력)"),
                "manual source survives the day-file round trip and appears on the calendar");
        check(reloaded.setManualDeparture(null) && reloaded.departure().source() == DeliveryProgress.DepartureSource.UNKNOWN,
                "clearing the direct value restores unknown instead of recording zero");
        var resultScreen = root(text("배송출발 전송 결과",10,24,265,54),
                text("금일 배송출발 전송 완료 누계: 120건",10,80,360,110));
        var report = DeliveryProgressReader.reconciliation(resultScreen);
        check(report.departed() == 120 && !proof.observe(day,report,900) && day.departure().count() == 128,
                "a separate results screen exposes a candidate only after its own verified title and total");
        check(proof.observe(day,report,1300) && day.departureTransmissions() == 120
                && day.departure().source() == DeliveryProgress.DepartureSource.DIRECT
                && !proof.observe(day,report,1800) && day.manualDeparture() == 128,
                "stable transmission count stays independent of direct departure load");
        var sameDay = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        check(sameDay.departure().equals(day.departure()) && sameDay.manualDeparture() == 128
                && sameDay.departureTransmissions() == 120
                && DeliveryProgressText.departureLabel(sameDay.departure()).equals("배송출발 128건 (직접 입력)"),
                "transmission and direct fields serialize independently");
        var legacy = day();
        legacy.reconcile(120,null);
        var old = DeliveryProgress.Day.read(legacy.date,legacy.json());
        check(old.departureTransmissions() == 120 && old.departure().count() == null,
                "legacy transmission totals are not retroactively relabeled as initial loads");
        var ambiguous = root(text("배송출발 전송 내역",10,24,265,54),
                text("금일 배송출발 전송 누계 120건",10,80,360,110),
                text("금일 배송출발 전송 누계 131건",10,115,360,141));
        var oversized = root(text("배송출발 전송 결과",10,24,265,54),
                text("금일 배송출발 전송 완료 누계 1,000,000건",10,80,360,110));
        check(DeliveryProgressReader.reconciliation(ambiguous).departed() == null
                && DeliveryProgressReader.reconciliation(oversized).departed() == null,
                "conflicting totals and out-of-range values are not automatically stored");
    }

    private static void ordinaryDaysStayComplete() throws Exception {
        // A long route: the first screen shows only some cards, the 갱신 sweep then reads all of them.
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,Map.of(A,z(20,20),B,z(20,20))),0);
        check(day.partial() && day.partialReason().equals("첫 확인 때 일부 구역만 보임"),
                "a scrolled first screen is partial for now, with its reason");
        var entire = new DeliveryZoneSweep.Result(Map.of(A,z(20,20),B,z(20,20),C,z(10,10)),true);
        day.offerInitialSweep(entire,START+M);
        day.refreshRemaining(entire.zones());
        check(!day.partial() && day.partialReason().isEmpty() && day.departure().count() == 50,
                "an untouched entire sweep before the first completion makes the day complete and sets departure");
        watch.suspend();
        stable(watch,day,sample(false,Map.of(A,z(20,20),B,z(20,20))),2);
        stable(watch,day,sample(false,Map.of(A,z(18,20),B,z(20,20))),3);
        check(!day.partial() && day.metrics(START+3*M,true).completed() == 2, "list deliveries keep it complete");
        day.refreshRemaining(Map.of(A,z(16,20),B,z(20,20),C,z(10,10)));
        check(!day.partial(), "a 갱신 lower count the list ledger still holds does not make the day partial");
        watch.suspend();
        stable(watch,day,sample(false,Map.of(A,z(16,20),B,z(20,20))),6);
        check(day.metrics(START+6*M,true).completed() == 4 && !day.partial(),
                "the next list view still counts the deliveries the sweep saw first");
        var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        check(!saved.partial() && saved.departure().count() == 50, "the complete day survives restart");

        var late = day();
        var lateWatch = new DeliveryProgress.Watch();
        stable(lateWatch,late,sample(true,Map.of(A,z(5,5))),0);
        stable(lateWatch,late,sample(false,Map.of(A,z(5,5),B,z(7,7))),1);
        check(!late.partial(), "a card first seen before any completion is still the starting load");
        stable(lateWatch,late,sample(false,Map.of(A,z(4,5),B,z(7,7))),2);
        stable(lateWatch,late,sample(false,Map.of(A,z(4,5),C,z(3,3))),3);
        var restored = DeliveryProgress.Day.read(late.date,new JSONObject(late.json().toString()));
        check(restored.partial() && restored.partialReason().equals("배송 중 새 구역이 보임"),
                "a card that only appears mid-route is partial and keeps its reason after restart");
        // The 갱신 sweep ran before the first list look, which showed only some cards.
        var swept = day();
        var sweptWatch = new DeliveryProgress.Watch();
        var all = new DeliveryZoneSweep.Result(Map.of(A,z(20,20),B,z(20,20),C,z(10,10)),true);
        swept.offerInitialSweep(all,START);
        swept.refreshRemaining(all.zones());
        stable(sweptWatch,swept,sample(false,Map.of(A,z(20,20),B,z(20,20))),1);
        check(swept.partial() && swept.departure().count() == 50, "a scrolled first look after the sweep is partial for now");
        stable(sweptWatch,swept,sample(false,Map.of(A,z(18,20),B,z(20,20))),2);
        sweptWatch.suspend();
        stable(sweptWatch,swept,sample(false,Map.of(B,z(20,20),C,z(10,10))),3);
        stable(sweptWatch,swept,sample(false,Map.of(B,z(20,20),C,z(9,10))),4);
        check(swept.partial(), "a scrolled list alone cannot prove the ledger covers every card");
        var later = new DeliveryZoneSweep.Result(Map.of(A,z(18,20),B,z(20,20),C,z(9,10)),true);
        swept.offerInitialSweep(later,START+5*M);
        swept.refreshRemaining(later.zones());
        check(!swept.partial() && swept.partialReason().isEmpty() && swept.metrics(START+5*M,true).completed() == 3,
                "an entire sweep whose 초기-남은 drop matches the ledger on every card makes the day complete");

        var missed = day();
        var missedWatch = new DeliveryProgress.Watch();
        stable(missedWatch,missed,sample(false,Map.of(A,z(20,20))),0);
        stable(missedWatch,missed,sample(false,Map.of(A,z(19,20))),1);
        var gap = new DeliveryZoneSweep.Result(Map.of(A,z(19,20),B,z(8,10)),true);
        missed.offerInitialSweep(gap,START+2*M);
        missed.refreshRemaining(gap.zones());
        check(missed.partial() && missed.partialReason().equals("첫 확인 때 일부 구역만 보임"),
                "a card delivered before it was ever seen keeps the day partial");
        var missedSaved = DeliveryProgress.Day.read(missed.date,new JSONObject(missed.json().toString()));
        check(missedSaved.coverageCheck().equals("전체 2구역 중 기록 안 된 완료 있음 1구역 · 차이 2건"),
                "the day says, in counts only, why the entire view could not lift it, after restart too");

        var started = day();
        stable(new DeliveryProgress.Watch(),started,sample(true,Map.of(A,z(9,10))),0);
        check(started.partial() && started.partialReason().equals("첫 확인 전에 배송한 건 있음"),
                "a first look after a delivery stays partial");
        check(started.missedStart() && DeliveryProgressText.firstDeliveryLabel(started).equals("첫 확인 배송 시각"),
                "only a day whose deliveries began before the watch is still shown as incomplete");
    }

    private static void initialLoadAndFirstCompletionAreIndependent() throws Exception {
        var partial = new DeliveryZoneSweep.Result(Map.of(A,z(37,null)),false);
        var full = new DeliveryZoneSweep.Result(Map.of(A,z(40,null)),true);
        var day = day();
        check(!day.offerInitialSweep(partial,START) && day.departure().count() == null,
                "only a positively complete scan can provide the departure load");
        check(day.offerInitialSweep(full,START) && day.departure().count() == 40
                && day.departure().source() == DeliveryProgress.DepartureSource.INITIAL_SWEEP,
                "the first entire scan before any completion records the departure load automatically");
        check(!day.offerInitialSweep(new DeliveryZoneSweep.Result(Map.of(A,z(36,null)),true),START+M)
                && day.departure().count() == 40, "later refreshes cannot overwrite the departure load");
        var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        check(saved.departure().source() == DeliveryProgress.DepartureSource.INITIAL_SWEEP
                && DeliveryProgressText.departureLabel(saved.departure()).equals("배송출발 40건 · 최초 집계 기준"),
                "the automatic departure load survives restart with its source");
        saved.refreshRemaining(Map.of(A,z(39,null)));
        saved.reconcile(70,null);
        var waiting = DeliveryProgressText.refreshed(new DeliveryZoneSweep.Result(Map.of(A,z(39,null)),true),saved,START+M);
        check(!saved.setManualDeparture(30) && saved.departure().count() == 40
                && !saved.hasFirstDelivery() && saved.metrics(START+M,true).workMs() == 0
                && waiting.compact().equals("첫 배송 대기 중 · 남은 39건")
                && waiting.details().contains("배송 속도 · 측정 전"),
                "sweep, direct edit and transmission report cannot overwrite locked departure or start the clock");
        var watch = new DeliveryProgress.Watch();
        stable(watch,saved,sample(true,Map.of(A,z(39,null))),1);
        stable(watch,saved,sample(true,Map.of(A,z(38,null))),2);
        var first = DeliveryProgress.Day.read(saved.date,new JSONObject(saved.json().toString()));
        var measured = first.metrics(START+2*M,true);
        check(first.departure().count() == 40 && measured.completed() == 1
                && measured.first() == START+2*M && measured.last() == measured.first() && measured.workMs() == 0
                && !first.speedReady(START+2*M),
                "one positive, persisted decrease records both first and last without premature speed");
        check(!first.offerInitialSweep(full,START+3*M), "a known active delivery day cannot offer an initial baseline");
        var late = day();
        var lateWatch = new DeliveryProgress.Watch();
        stable(lateWatch,late,sample(true,Map.of(A,z(40,null))),0);
        stable(lateWatch,late,sample(true,Map.of(A,z(39,null))),1);
        check(late.hasFirstDelivery() && !late.offerInitialSweep(new DeliveryZoneSweep.Result(Map.of(A,z(39,null)),true),START+2*M)
                && late.departure().count() == null,
                "after a completion, a scan without 초기 수량 cannot guess the departure load");
        check(late.offerInitialSweep(new DeliveryZoneSweep.Result(Map.of(A,z(39,40)),true),START+3*M)
                && late.departure().count() == 40,
                "every card's 초기 수량 gives the departure load even mid-route");
    }

    private static void ongoingCardDecreasesSurviveChangingViewport() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,Map.of(A,z(5,null),B,z(27,null))),0);
        stable(watch,day,sample(false,Map.of(A,z(4,null),B,z(27,null))),1);
        stable(watch,day,sample(false,Map.of(A,z(3,null),B,z(27,null))),2);
        long now = START+M+2_322_000;
        check(day.metrics(now,true).completed() == 2
                && DeliveryProgressText.speedBasis(day,now).contains("완료 2건 · 휴식 제외 2322.000초 · 3.1건/시간"),
                "rate diagnostic agrees with exact numerator and work seconds, not the minute display");
        watch.observe(day,sample(false,Map.of(A,z(2,null),B,z(28,null))),now,100_000);
        var first = watch.observe(day,sample(false,Map.of(A,z(2,null),B,z(29,null))),now,100_400);
        check(!first.stable() && first.changed() && first.completed() == 1 && first.recordedKeys().equals(java.util.Set.of(A))
                && day.zone(A).remaining() + day.zone(B).remaining() == 29,
                "same card 3 to 2 records even though a neighbor prevents whole-frame stabilization");
        now += M;
        watch.observe(day,sample(false,Map.of(A,z(1,null),B,z(28,null))),now,160_000);
        var next = watch.observe(day,sample(false,Map.of(A,z(1,null),B,z(29,null))),now,160_400);
        check(!next.stable() && next.changed() && next.completed() == 1 && next.recordedKeys().equals(java.util.Set.of(A))
                && day.zone(A).remaining() + day.zone(B).remaining() == 28,
                "same card 2 to 1 adds exactly a second confirmed completion");
        stableAt(watch,day,sample(false,Map.of(A,z(1,null),B,z(27,null))),now+M);
        watch.suspend();
        stableAt(watch,day,sample(false,Map.of(A,z(1,null),B,z(27,null))),now+2*M);
        var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        check(saved.metrics(now+2*M,true).completed() == 4 && saved.metrics(now+2*M,true).last() == now
                && DeliveryProgressDashboard.summary(saved,now+2*M,true).values().get(0).equals("4건")
                && DeliveryProgressDashboard.summary(saved,now+2*M,false).values().get(0).equals("4건")
                && saved.partial() && !saved.missedStart() && DeliveryProgressText.firstDeliveryLabel(saved).equals("첫 배송 시각"),
                "saved totals and timestamps reach Today and Calendar without repeat counting on stable refresh or reentry");
        saved.refreshRemaining(Map.of(A,z(0,null)));
        check(saved.metrics(now+2*M,true).completed() == 4,
                "sweep changes the remaining count, not the completion journal");
        var rest = day();
        var rested = new DeliveryProgress.Watch();
        stable(rested,rest,route(3,3),0);
        stable(rested,rest,route(2,3),1);
        rest.pause(START+2*M);
        rest.resume(START+4*M);
        stable(rested,rest,route(1,3),5);
        check(rest.metrics(START+6*M,true).workingCompleted() == 2
                && rest.metrics(START+6*M,true).workMs() == 180_000
                && DeliveryProgressText.speedBasis(rest,START+6*M).contains("휴식 제외 180.000초"),
                "diagnostic denominator excludes actual saved rest");
    }

    private static void driverConfirmsDisappearingLastZoneOnce() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64);
        var day = day();
        var scanned = Map.of(A,z(1,null),B,z(1,null),C,z(11,null),d,z(5,null),e,z(10,null));
        var remaining = Map.of(C,z(11,null),d,z(5,null),e,z(10,null));
        var names = Map.of(A,"가상 구역 A",B,"가상 구역 B",C,"가상 구역 C",d,"가상 구역 D",e,"가상 구역 E");
        day.refreshRemaining(scanned);
        day.rememberNames(names);
        day.setSweepSnapshot(new DeliveryZoneSweep.Result(scanned,false),true);
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,scanned),0);
        stable(watch,day,sample(false,remaining),1);
        check(!day.acceptSweepSnapshot(new DeliveryZoneSweep.Result(remaining,false),false)
                && day.sweepSnapshot().remaining() == 28 && day.manualSweepSnapshot(),
                "a subsequent incomplete scan does not replace the previous wider snapshot");
        var before = DeliveryProgressText.overview(day,day.sweepSnapshot().zones(),false,false,remaining,true,C,
                Set.of(),FULL_STRIP,START+M);
        check(!day.hasFirstDelivery() && before.amount().equals("남은 28건")
                && before.coverage().equals("마지막 확인 · 확인한 구역 기준")
                && before.eta().isEmpty() && before.rows().stream().anyMatch(row -> row.key().equals(C) && row.selected())
                && before.rows().stream().anyMatch(row -> row.key().equals(A) && row.canConfirm() && row.remaining() == 1),
                "disappearance keeps the prior 28 and offers manual review without generating a completion");
        var inaccessible = DeliveryProgressText.overview(day,day.sweepSnapshot().zones(),false,false,
                remaining,false,C,START+M);
        check(inaccessible.rows().stream().noneMatch(row -> row.canConfirm() || row.selected()),
                "an unreadable or loading view does not offer review or selected highlighting");
        var visible = DeliveryProgressText.overview(day,day.sweepSnapshot().zones(),false,true,scanned,true,null,START);
        check(visible.rows().stream().noneMatch(row -> row.canConfirm() || row.selected()),
                "visible parcels and unverified selection are not presented as disappeared");
        check(!day.confirmLast("f".repeat(64),START+M) && !day.confirmLast(A,START+24*60*M)
                && day.confirmLast(A,START+2*M), "only this day's named last parcel can be confirmed");
        var after = DeliveryProgressText.overview(day,day.sweepSnapshot().zones(),false,false,remaining,true,null,START+2*M);
        check(after.amount().equals("남은 27건") && after.coverage().contains("마지막 확인")
                && after.rows().stream().anyMatch(row -> row.key().equals(A) && row.driverConfirmed()
                        && !row.canConfirm() && row.remaining() == 0)
                && day.lastDriverConfirmation() == START+2*M && day.metrics(START+2*M,false).completed() == 1,
                "confirmation subtracts only its included parcel, saves the confirmation time and disables the row");
        var reloaded = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        stable(watch = new DeliveryProgress.Watch(),reloaded,sample(false,scanned),4);
        stable(watch,reloaded,sample(false,Map.of(A,z(0,null),C,z(11,null))),5);
        reloaded.refreshRemaining(scanned);
        reloaded.setSweepSnapshot(new DeliveryZoneSweep.Result(scanned,false),true);
        check(!reloaded.confirmLast(A,START+6*M) && reloaded.zone(A).remaining() == 0
                && reloaded.sweepSnapshot().remaining() == 27 && reloaded.manualSweepSnapshot()
                && reloaded.driverConfirmedCount() == 1 && reloaded.metrics(START+6*M,false).completed() == 1
                && reloaded.zoneNames().get(A).equals(names.get(A)),
                "restart, duplicate tap, stale positive reading and a later auto zero cannot restore or count it twice");
        var noOverlap = day();
        noOverlap.refreshRemaining(scanned);
        noOverlap.rememberNames(names);
        noOverlap.setSweepSnapshot(new DeliveryZoneSweep.Result(remaining,false),false);
        noOverlap.pause(START+M);
        check(noOverlap.confirmLast(A,START+2*M) && noOverlap.sweepSnapshot().remaining() == 26
                && noOverlap.metrics(START+3*M,true).completed() == 1
                && noOverlap.metrics(START+3*M,true).workingCompleted() == 0,
                "confirming a zone outside the counted scope cannot subtract from it, and paused confirmations remain outside speed");
        var visibleOnly = day();
        visibleOnly.refreshRemaining(scanned);
        visibleOnly.rememberNames(names);
        visibleOnly.rememberVisibleRemaining(sample(false,scanned));
        var restored = DeliveryProgress.Day.read(visibleOnly.date,visibleOnly.json());
        check(restored.confirmLast(A,START+M) && !restored.confirmLast(A,START+2*M)
                && restored.lastBannerRemaining() == 27 && restored.metrics(START+2*M,false).completed() == 1,
                "the last directly verified count also drops once when its member is confirmed after restart");
    }

    private static void lastParcelReviewWithWiderCardStrip() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        var all = Map.of(A,z(8,null),B,z(30,null),C,z(6,null),d,z(51,null),e,z(24,null),f,z(26,null));
        var day = day();
        var watch = new DeliveryProgress.Watch();
        day.setManualDeparture(145);
        stable(watch,day,sample(false,all),0);
        day.rememberNames(Map.of(A,"가상 구역 A",B,"가상 구역 B",C,"가상 구역 C",d,"가상 구역 D",e,"가상 구역 E",f,"가상 구역 F"));
        var sweep = new DeliveryZoneSweep.Result(all,true);
        day.rememberSweepStarts(sweep);
        day.setSweepSnapshot(sweep,true);
        stable(watch,day,sample(false,Map.of(A,z(1,null),B,all.get(B),C,all.get(C),d,all.get(d))),1);
        day.setSweepSnapshot(DeliveryManualZoneScan.refreshKnown(sweep,Map.of(A,z(1,null))),true);
        var current = day.sweepSnapshot().zones();
        var left = Map.of(B,all.get(B),C,all.get(C),d,all.get(d),e,all.get(e));
        var right = Map.of(d,all.get(d),e,all.get(e),f,all.get(f));
        for (var visible : List.of(left,right)) {
            var shown = DeliveryProgressText.overview(day,current,true,false,visible,true,null,START+2*M);
            var offered = shown.rows().stream().filter(DeliveryProgressText.ZoneRow::hasReviewAction).toList();
            check(shown.panel().headline().equals("7 / 145건 완료") && shown.amount().equals("남은 138건")
                    && offered.size() == 1 && offered.get(0).key().equals(A) && offered.get(0).singleParcelReview()
                    && !offered.get(0).canConfirm() && offered.get(0).reviewCount() == 1,
                    "a wide strip keeps 7/145 and offers only the worked zone's last parcel for explicit confirmation");
        }
        var returning = new java.util.HashMap<>(left);
        returning.put(A,z(1,null));
        var returned = DeliveryProgressText.overview(day,current,true,false,returning,true,null,START+2*M);
        var clipped = DeliveryProgressText.overview(day,current,true,false,right,true,null,
                Set.of(A),DeliveryProgressText.ReviewScope.NONE,START+2*M);
        check(returned.rows().stream().noneMatch(DeliveryProgressText.ZoneRow::hasReviewAction)
                && clipped.rows().stream().noneMatch(DeliveryProgressText.ZoneRow::hasReviewAction),
                "a visible or clipped one-parcel card is still present and cannot be reviewed as vanished");
        check(day.metrics(START+2*M,false).completed() == 7 && day.confirmLast(A,START+2*M),
                "browsing changes nothing until the driver confirms the one delivered parcel");
        var saved = DeliveryProgress.Day.read(day.date,day.json());
        var after = DeliveryProgressText.overview(saved,saved.sweepSnapshot().zones(),true,false,right,true,null,START+3*M);
        check(after.panel().headline().equals("8 / 145건 완료") && after.amount().equals("남은 137건")
                && after.rows().stream().noneMatch(DeliveryProgressText.ZoneRow::hasReviewAction)
                && !saved.confirmLast(A,START+3*M),"the last confirmation subtracts one remaining, adds one completion and stays idempotent");
    }

    private static void driverCanConfirmSeveralParcelsFromTheLastHouse() throws Exception {
        for (int last : new int[]{2,9,10}) {
            var day = day();
            var watch = new DeliveryProgress.Watch();
            var opening = Map.of(A,z(80,80),B,z(63,63),C,z(67,67));
            stable(watch,day,sample(true,opening),0);
            day.rememberNames(Map.of(A,"가상 마지막 집 구역",B,"가상 다음 구역",C,"가상 다른 구역"));
            var lastSeen = Map.of(A,z(last,80),B,z(63,63),C,z(67,67));
            stable(watch,day,sample(true,lastSeen),1);
            day.setSweepSnapshot(new DeliveryZoneSweep.Result(lastSeen,true),true);
            var otherCards = Map.of(B,z(63,63),C,z(67,67));
            stable(watch,day,sample(false,otherCards),2);
            var maybeGone = DeliveryProgressText.overview(day,lastSeen,true,false,otherCards,true,B,
                    Set.of(),FULL_STRIP,START+2*M);
            check(maybeGone.rows().stream().anyMatch(row -> row.key().equals(A) && row.canConfirm() && row.reviewCount() == last)
                    && day.metrics(START+2*M,false).completed() == 80-last,
                    "absence offers a review for the full last household count without automatically recording it");
            var clipped = DeliveryProgressText.overview(day,lastSeen,true,false,otherCards,true,B,
                    Set.of(A),FULL_STRIP,START+2*M);
            check(clipped.rows().stream().noneMatch(row -> row.key().equals(A) && row.canConfirm()),
                    "a known clipped card cannot offer final confirmation");

            var cancelled = DeliveryProgress.Day.read(day.date,day.json());
            check(cancelled.discardLast(A,START+3*M) && cancelled.lastBannerRemaining() == 130
                    && cancelled.metrics(START+3*M,false).completed() == 80-last,
                    "cancelling the exact last group removes it without recording delivery");
            var direct = DeliveryProgress.Day.read(day.date,day.json());
            stable(new DeliveryProgress.Watch(),direct,sample(true,Map.of(A,z(0,80),B,z(63,63),C,z(67,67))),3);
            check(direct.metrics(START+3*M,false).completed() == 80 && direct.driverConfirmedCount() == 0,
                    "a directly observed stable zero of the same card records all remaining parcels automatically");
            check(day.confirmLast(A,START+3*M) && day.sweepSnapshot().remaining() == 130,
                    "one explicit action records all the last parcels and subtracts them from the ongoing route");
            var restored = DeliveryProgress.Day.read(day.date,day.json());
            stable(new DeliveryProgress.Watch(),restored,sample(true,lastSeen),4);
            check(!restored.confirmLast(A,START+5*M) && restored.zone(A).remaining() == 0
                    && restored.driverConfirmedCount() == last && restored.metrics(START+5*M,false).completed() == 80,
                    "the last group is not counted twice when the app restarts or an old card reappears");
        }
    }

    private static void serverToastClosesOnlyTheSelectedDisappearingZone() throws Exception {
        String receipt = "송장번호와 사진을 서버로 전송했습니다.";
        check(DeliveryProgress.ServerDeliveryWatch.notice(List.of(receipt)) == DeliveryProgress.ServerDeliveryWatch.Notice.SENT
                && DeliveryProgress.ServerDeliveryWatch.notice(List.of("송장번호와 사진을\n서버로 전송했습니다.")) == DeliveryProgress.ServerDeliveryWatch.Notice.SENT
                && DeliveryProgress.ServerDeliveryWatch.notice(List.of("전송 실패", "전송 완료", "안내: " + receipt)) == null,
                "only the observed server receipt is accepted, including display line breaks");
        check(DeliveryProgress.ServerDeliveryWatch.cancellationControl("스캔 취소")
                && !DeliveryProgress.ServerDeliveryWatch.cancellationControl(receipt),
                "an explicit cancellation clears the armed receipt without matching success text");
        var before = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(2,80),B,z(63,63),C,z(67,67)),A,false);
        var after = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(63,63),C,z(67,67)),B,true);
        var clipped = new DeliveryProgress.ServerDeliveryWatch.Frame(after.cards(),B,false);
        var displaced = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(63,63),C,z(67,67),"d".repeat(64),z(9,9)),B,true);
        var watcher = new DeliveryProgress.ServerDeliveryWatch();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,500);
        check(watcher.observe(after,700) == null && watcher.observe(after,1_100).equals(new DeliveryProgress.ServerDeliveryWatch.Result(A,2,0,DeliveryProgress.ServerDeliveryWatch.Notice.SENT)),
                "server success plus one stable selected-card disappearance records both parcels");
        watcher.reset(); // The controller clears the result after the ledger write succeeds.
        watcher.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,1_200);
        check(watcher.observe(after,1_300) == null && watcher.observe(after,1_700) == null,
                "a repeated toast does not close the next selected card");

        watcher.reset();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.observe(after,500);
        check(watcher.observe(after,900) == null,"disappearance alone is consistent with cancellation");
        watcher.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,950);
        check(watcher.observe(after,1_000).equals(new DeliveryProgress.ServerDeliveryWatch.Result(A,2,0,DeliveryProgress.ServerDeliveryWatch.Notice.SENT)),
                "a receipt may arrive shortly after the confirmed card disappearance");
        for (var view : List.of(clipped,displaced)) {
            watcher.reset();
            watcher.observe(before,0);
            watcher.observe(before,400);
            watcher.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,500);
            watcher.observe(view,700);
            check(watcher.observe(view,1_100) == null,"a clipped strip or new neighboring card rules out automatic completion");
        }
        watcher.reset();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,500);
        watcher.reset();
        watcher.observe(after,700);
        check(watcher.observe(after,1_100) == null,"a navigation interruption clears the receipt and baseline");

        var day = day();
        var direct = new DeliveryProgress.Watch();
        stable(direct,day,sample(true,Map.of(A,z(80,80),B,z(63,63),C,z(67,67))),0);
        stable(direct,day,sample(true,before.cards()),1);
        day.rememberNames(Map.of(A,"가상 전송 구역"));
        check(!day.confirmServerFinal(A,1,START+2*M) && day.confirmServerFinal(A,2,START+2*M),
                "persistence reconfirms the exact last count before recording the server event");
        day = DeliveryProgress.Day.read(day.date,day.json());
        stable(direct,day,sample(true,before.cards()),3);
        check(day.serverConfirmed(A) && day.driverConfirmedCount() == 0 && day.metrics(START+3*M,false).completed() == 80
                && day.zone(A).remaining() == 0 && !day.confirmServerFinal(A,2,START+4*M),
                "the server completion survives restart and is counted exactly once despite a stale card navigation");
    }

    private static void serverReceiptClosesLeadingCardOnWideStrip() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        var beforeCards = Map.of(A,z(1,null),B,z(30,null),C,z(6,null),d,z(51,null));
        var afterCards = Map.of(B,z(30,null),C,z(6,null),d,z(51,null),e,z(24,null));
        var before = new ServerDeliveryWatch.Frame(beforeCards,A,false,false,
                new ServerDeliveryWatch.RowFront(List.of(A,B,C,d),false,true));
        var after = new ServerDeliveryWatch.Frame(afterCards,B,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e),false,true));
        var watch = new ServerDeliveryWatch();
        watch.observe(before,0);
        watch.observe(before,400);
        watch.received(ServerDeliveryWatch.Notice.SENT,500);
        watch.observe(after,700);
        check(watch.observe(after,1_100) == null && watch.rereadDelay(1_100) == 800,
                "a wide-strip completion waits for the settled redraw and schedules a fresh read");
        var result = watch.observe(after,1_900);
        check(result.equals(new ServerDeliveryWatch.Result(A,1,0,ServerDeliveryWatch.Notice.SENT)),
                "the selected leftmost parcel can close after a success notice and the known neighbors shift left in order");

        watch.reset();
        watch.observe(before,0);
        watch.observe(before,400);
        watch.observe(after,700);
        check(watch.observe(after,1_900) == null && watch.rereadDelay(1_900) == 0,
                "the same front disappearance without a success notice cannot record delivery");
        watch.received(ServerDeliveryWatch.Notice.SENT,1_950);
        check(watch.observe(after,2_000).equals(result),"a late linked server notice can still confirm a stable front removal");

        watch.reset();
        watch.observe(before,0);
        watch.observe(before,400);
        watch.received(ServerDeliveryWatch.Notice.SENT,500);
        watch.observe(after,700);
        watch.received(ServerDeliveryWatch.Notice.SCAN_CANCELLED,1_000);
        check(!watch.received(ServerDeliveryWatch.Notice.SENT,1_200) && watch.observe(after,1_900) == null,
                "an explicit cancellation cannot be reclassified as a front delivery by a later toast");
        var wrongSelection = new ServerDeliveryWatch.Frame(afterCards,null,false,false,after.front());
        var wrongOrder = new ServerDeliveryWatch.Frame(afterCards,B,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,d,C,e),false,true));
        var newNeighbor = new ServerDeliveryWatch.Frame(afterCards,B,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e),false,false));
        var changedNeighbor = new ServerDeliveryWatch.Frame(Map.of(B,z(29,null),C,z(6,null),d,z(51,null),e,z(24,null)),
                B,false,false,after.front());
        for (var frame : List.of(wrongSelection,wrongOrder,newNeighbor,changedNeighbor)) {
            watch.reset();
            watch.observe(before,0);
            watch.observe(before,400);
            watch.received(ServerDeliveryWatch.Notice.SENT,500);
            watch.observe(frame,700);
            check(watch.observe(frame,1_900) == null,"a shifted viewport without the same known neighbors cannot close a zone");
        }
        watch.reset();
        watch.observe(before,0);
        watch.observe(before,400);
        watch.received(ServerDeliveryWatch.Notice.SENT,500);
        watch.reset(); // An observed strip swipe discards the previous snapshot and receipt.
        watch.observe(after,700);
        check(watch.observe(after,1_900) == null,"scrolling never records a front parcel even if a prior toast was armed");

        var all = Map.of(A,z(8,null),B,z(30,null),C,z(6,null),d,z(51,null),e,z(24,null),f,z(26,null));
        var day = day();
        var regular = new DeliveryProgress.Watch();
        stable(regular,day,sample(false,all),0);
        day.rememberNames(Map.of(A,"가상 선두 구역"));
        var sweep = new DeliveryZoneSweep.Result(all,true);
        day.rememberSweepStarts(sweep);
        day.setSweepSnapshot(sweep,true);
        stable(regular,day,sample(false,beforeCards),1);
        day.setSweepSnapshot(DeliveryManualZoneScan.refreshKnown(sweep,beforeCards),true);
        check(day.metrics(START+2*M,false).completed() == 7 && day.sweepSnapshot().remaining() == 138
                && day.confirmServerFinal(result.key(),result.before(),START+2*M),"the saved last count must still match before the automatic write");
        var saved = DeliveryProgress.Day.read(day.date,day.json());
        check(saved.serverConfirmed(A) && saved.metrics(START+3*M,false).completed() == 8
                && saved.sweepSnapshot().remaining() == 137 && !saved.confirmLast(A,START+3*M),
                "the recovered route shows 8 completed and 137 remaining and rejects a second confirmation");
    }

    private static void serverReceiptClosesLeadingCardWithFourRemaining() {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        var remaining = Map.of(C,z(6,null),d,z(51,null),e,z(24,null),f,z(26,null));
        var five = new java.util.LinkedHashMap<>(remaining);
        five.put(B,z(1,null));
        var day = day();
        day.refreshRemaining(five);
        check(day.positiveKeysFromEntireSweep().isEmpty(),"five remembered cards alone are not verified full coverage");
        day.setSweepSnapshot(new DeliveryZoneSweep.Result(five,true),true);
        var known = day.positiveKeysFromEntireSweep();
        var four = new ServerDeliveryWatch.RowFront(List.of(C,d,e,f),false,true,known);
        check(four.fourOfFiveKnown() && four.showsAllExcept(B),"four matching cards can account for every other zone in the saved full route");
        var beforeFive = new ServerDeliveryWatch.Frame(five,B,false,true,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e,f),false,true,known));
        var beforeFour = new ServerDeliveryWatch.Frame(Map.of(B,z(1,null),C,z(6,null),d,z(51,null),e,z(24,null)),B,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e),false,true,known));
        var after = new ServerDeliveryWatch.Frame(remaining,C,false,true,four);
        for (var before : List.of(beforeFour,beforeFive)) {
            var watch = new ServerDeliveryWatch();
            watch.observe(before,0);
            watch.observe(before,400);
            watch.observe(after,700);
            check(watch.observe(after,1_100) == null && watch.completionStatus().equals("서버 전송 성공 안내 미연결"),
                    "a filled four-card viewport waits for explicit delivery evidence even when all other zones match");
            watch.received(ServerDeliveryWatch.Notice.SENT,1_150);
            check(new ServerDeliveryWatch.Result(B,1,0,ServerDeliveryWatch.Notice.SENT).equals(watch.observe(after,1_900)),
                    "four surviving cards can close the verified front after a server receipt with no spare right-side gap");
        }
        var unseen = new ServerDeliveryWatch.RowFront(List.of(C,d,e,f),false,true,Set.of(A,B,C,d,e,f));
        check(!unseen.showsAllExcept(B) && !unseen.fourOfFiveKnown(),"an additional hidden zone rules out the exact four-card proof");
        day.refreshRemaining(Map.of(A,z(1,null)));
        check(day.positiveKeysFromEntireSweep().isEmpty(),"a new unknown zone invalidates the saved set for exact coverage checks");
    }

    private static void photoScreenReceiptSurvivesDeliveryListReturn() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        var before = new ServerDeliveryWatch.Frame(Map.of(C,z(1,null),d,z(51,null),e,z(24,null),f,z(26,null)),null,true);
        var after = new ServerDeliveryWatch.Frame(Map.of(d,z(51,null),e,z(24,null),f,z(26,null)),d,true);
        var photo = new DeliveryProgress.PhotoCompletionWatch();
        photo.remember(before,3_000);
        check(photo.photoOpened(4_000) && photo.received(ServerDeliveryWatch.Notice.SENT,8_300),
                "success on photo/sign is retained with the already-confirmed pre-photo cards");
        check(photo.observe(after,8_800) == null && photo.observe(after,9_300) == null,
                "the return is read again before using the server acknowledgement");
        var result = photo.observe(after,9_800);
        check(new ServerDeliveryWatch.Result(C,1,0,ServerDeliveryWatch.Notice.SENT).equals(result),
                "photo receipt followed by three unchanged surviving cards closes one parcel");

        var all = Map.of(A,z(8,null),B,z(30,null),C,z(6,null),d,z(51,null),e,z(24,null),f,z(26,null));
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,all),0);
        day.rememberNames(Map.of(A,"가상 구역 A",B,"가상 구역 B",C,"가상 구역 C",d,"가상 구역 D"));
        var sweep = new DeliveryZoneSweep.Result(all,true);
        day.rememberSweepStarts(sweep);
        day.setSweepSnapshot(sweep,true);
        var partial = Map.of(A,z(1,null),B,z(1,null),C,z(1,null));
        stable(watch,day,sample(false,partial),1);
        day.setSweepSnapshot(DeliveryManualZoneScan.refreshKnown(sweep,partial),true);
        check(day.confirmLast(A,START+2*M) && day.confirmLast(B,START+2*M)
                && day.metrics(START+2*M,false).completed() == 43 && day.sweepSnapshot().remaining() == 102,
                "the replay starts the final photo at 43 delivered and 102 remaining");
        check(day.confirmServerFinal(result.key(),result.before(),START+3*M),"the saved count is still exactly one");
        var restored = DeliveryProgress.Day.read(day.date,day.json());
        check(restored.metrics(START+4*M,false).completed() == 44 && restored.sweepSnapshot().remaining() == 101
                && !restored.confirmLast(C,START+4*M),"a photo result is saved once even after reload");

        var reordered = new ServerDeliveryWatch.Frame(Map.of(d,z(50,null),e,z(24,null),f,z(26,null)),d,true);
        for (var notice : List.of(ServerDeliveryWatch.Notice.SENT,ServerDeliveryWatch.Notice.SCAN_CANCELLED)) {
            photo.reset();
            photo.remember(before,100);
            photo.photoOpened(150);
            photo.received(notice,800);
            var view = notice == ServerDeliveryWatch.Notice.SENT ? reordered : after;
            photo.observe(view,1_100);
            photo.observe(view,1_600);
            check(photo.observe(view,2_100) == null,"cancellation and unrelated card changes never create a photo completion");
        }
        photo.reset();
        photo.remember(before,1_000);
        photo.photoOpened(2_000);
        photo.observe(after,6_000);
        check(photo.observe(after,6_500) == null && photo.received(ServerDeliveryWatch.Notice.SENT,6_700),
                "a receipt just after returning can still be tied to the photo visit");
        photo.observe(after,7_000);
        check(result.equals(photo.observe(after,7_500)),"late photo acknowledgement confirms only the same removed card");
        var lastFullRow = new ServerDeliveryWatch.Frame(Map.of(d,z(1,null),e,z(24,null),f,z(26,null)),d,true);
        var twoSurvivors = new ServerDeliveryWatch.Frame(Map.of(e,z(24,null),f,z(26,null)),e,true);
        photo.reset();
        photo.remember(lastFullRow,2_500);
        check(photo.photoOpened(3_750)
                && photo.received(ServerDeliveryWatch.Notice.SENT,8_750),
                "the 12:28 replay receives the server acknowledgement while the delivery list is loading");
        check(photo.observe(twoSurvivors,9_100) == null && !photo.photoOpened(9_200),
                "a briefly reappearing photo heading during return preserves the confirmed submission");
        check(photo.observe(twoSurvivors,9_500) == null && new ServerDeliveryWatch.Result(d,1,0,
                ServerDeliveryWatch.Notice.SENT).equals(photo.observe(twoSurvivors,10_000)),
                "the 51-to-50 replay confirms the one removed zone only after the other two cards settle");
        var resumed = DeliveryProgress.Day.read(day.date,day.json());
        stable(watch,resumed,sample(false,Map.of(d,z(1,null))),5);
        var prior = resumed.sweepSnapshot();
        resumed.setSweepSnapshot(DeliveryManualZoneScan.refreshKnown(prior,Map.of(d,z(1,null))),true);
        check(resumed.metrics(START+6*M,false).completed() == 94
                && resumed.sweepSnapshot().remaining() == 51,"the 12:28 ledger starts at 94 delivered and 51 remaining");
        check(resumed.confirmServerFinal(d,1,START+7*M),"the 12:28 successful submission is saved");
        long completed = resumed.metrics(START+7*M,false).completed();
        long remaining = resumed.sweepSnapshot().remaining();
        check(completed == 95,"the 12:28 completed total was " + completed);
        check(remaining == 50,"the 12:28 remaining total was " + remaining);
        check(!resumed.confirmServerFinal(d,1,START+8*M),"the 12:28 success is recorded once");

        var lastTwoCards = new ServerDeliveryWatch.Frame(Map.of(e,z(1,null),f,z(26,null)),e,true);
        var finalSurvivor = new ServerDeliveryWatch.Frame(Map.of(f,z(26,null)),f,true);
        photo.reset();
        photo.remember(lastTwoCards,2_000);
        check(photo.photoOpened(3_000),"the 13:23 replay pins the card before the camera opens");
        check(photo.observe(lastTwoCards,6_800) == null && !photo.photoOpened(7_500)
                        && photo.active(7_500),
                "a transient delivery-list read before the photo dialog returns cannot erase the pre-photo card");
        check(photo.received(ServerDeliveryWatch.Notice.SENT,9_000),"the return still links the verified receipt");
        photo.observe(finalSurvivor,9_500);
        photo.observe(finalSurvivor,10_000);
        var lastTwoResult = photo.observe(finalSurvivor,10_500);
        check(new ServerDeliveryWatch.Result(e,1,0,ServerDeliveryWatch.Notice.SENT).equals(lastTwoResult),
                "the 13:23 replay confirms one disappearance and keeps the other zone at 26");
        resumed.rememberNames(Map.of(e,"가상 구역 E"));
        var oneLeft = Map.of(e,z(1,null));
        stable(watch,resumed,sample(false,oneLeft),9);
        resumed.setSweepSnapshot(DeliveryManualZoneScan.refreshKnown(resumed.sweepSnapshot(),oneLeft),true);
        check(resumed.metrics(START+9*M,false).completed() == 118 && resumed.sweepSnapshot().remaining() == 27,
                "the 13:23 replay starts at 118 completed and 27 remaining");
        check(resumed.confirmServerFinal(lastTwoResult.key(),lastTwoResult.before(),START+10*M)
                        && resumed.metrics(START+10*M,false).completed() == 119
                        && resumed.sweepSnapshot().remaining() == 26,
                "the 13:23 replay saves 119 completed and 26 remaining");
        var afterRestart = DeliveryProgress.Day.read(resumed.date,resumed.json());
        check(!afterRestart.confirmServerFinal(e,1,START+11*M),"the 13:23 receipt cannot be counted again after reload");

        photo.reset();
        check(!photo.received(ServerDeliveryWatch.Notice.SENT,8_000),"unrelated successful notices do not arm the photo path");
        photo.remember(before,9_000);
        photo.photoOpened(9_200);
        photo.received(ServerDeliveryWatch.Notice.SENT,10_000);
        check(photo.observe(after,18_001) == null,"an old receipt cannot reopen a later visit");
    }

    private static void scanCancelledToastChangesOnlyRemaining() throws Exception {
        var cancelled = DeliveryProgress.ServerDeliveryWatch.Notice.SCAN_CANCELLED;
        var sent = DeliveryProgress.ServerDeliveryWatch.Notice.SENT;
        check(DeliveryProgress.ServerDeliveryWatch.notice(List.of("스캔정보가 취소되었습니다.")) == cancelled
                && DeliveryProgress.ServerDeliveryWatch.notice(List.of("스캔정보가\n취소되었습니다")) == cancelled
                && DeliveryProgress.ServerDeliveryWatch.notice(List.of("스캔 취소", "안내: 스캔정보가 취소되었습니다.")) == null,
                "only the observed scan cancellation receipt identifies a cancellation");
        var before = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(64,65),B,z(67,67)),A,true);
        var retained = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(63,65),B,z(67,67)),A,true);
        var missing = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(67,67)),B,true);
        var watcher = new DeliveryProgress.ServerDeliveryWatch();
        for (var next : List.of(retained,missing)) {
            for (boolean toastFirst : List.of(true,false)) {
                watcher.reset();
                watcher.observe(before,0);
                watcher.observe(before,400);
                watcher.received(sent,450);
                watcher.clearNotice(); // Clicking a delete control invalidates the earlier server receipt.
                if (toastFirst) watcher.received(cancelled,500);
                check(watcher.observe(next,600) == null && watcher.settling(600),"wait for the new card reading to settle");
                if (!toastFirst) {
                    check(watcher.observe(next,1_000) == null,"the card change alone is not proof of cancellation");
                    watcher.received(cancelled,1_050);
                }
                watcher.received(sent,1_075);
                check(watcher.observe(next,1_100).equals(new DeliveryProgress.ServerDeliveryWatch.Result(
                        A,64,next == retained ? 63 : 0,cancelled)),
                        "a cancellation toast can arrive on either side of a retained or missing card");
            }
        }
        watcher.reset();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.received(cancelled,500);
        check(watcher.observe(before,900) == null && !watcher.settling(900),
                "a cancellation with a card still present at the same quantity leaves it open");
        var moved = new DeliveryProgress.ServerDeliveryWatch.Frame(missing.cards(),B,false);
        watcher.observe(moved,1_000);
        check(watcher.observe(moved,1_400) == null,"a clipped row cannot establish that a card was removed");
        watcher.reset();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.observe(retained,500);
        check(watcher.observe(retained,900) == null && watcher.settling(900)
                && watcher.observe(retained,1_700) == null && !watcher.settling(1_700),
                "an ordinary decrease waits briefly for a result toast and can then be recorded as before");

        var active = day();
        var ordinary = new DeliveryProgress.Watch();
        stable(ordinary,active,sample(true,Map.of(A,z(65,65),B,z(67,67))),0);
        stable(ordinary,active,sample(true,before.cards()),1);
        active.rememberNames(Map.of(A,"가상 구역"));
        active.setSweepSnapshot(new DeliveryZoneSweep.Result(before.cards(),true),true);
        var metrics = active.metrics(START+2*M,false);
        check(active.cancelScans(A,64,63,START+2*M) && !active.cancelScans(A,64,63,START+2*M)
                && active.zone(A).remaining() == 63 && !active.discardedLast(A)
                && active.zone(B).remaining() == 67 && active.lastBannerRemaining() == 130
                && active.metrics(START+2*M,false).equals(metrics),
                "cancel changes remaining in the still-open zone and its sweep, but never increments the journal");
        active = DeliveryProgress.Day.read(active.date,active.json());
        stable(ordinary,active,sample(true,retained.cards()),3);
        check(active.metrics(START+3*M,false).equals(metrics),"reloading the cancellation reading cannot count it as a delivery");
        stable(ordinary,active,sample(true,Map.of(A,z(62,65),B,z(67,67))),4);
        check(active.metrics(START+4*M,false).completed() == metrics.completed()+1,
                "the next real decrease in the retained zone is still counted");
        var actual = active.metrics(START+4*M,false);
        check(active.cancelScans(A,62,0,START+5*M) && active.discardedLast(A) && active.lastBannerRemaining() == 67
                && active.metrics(START+5*M,false).equals(actual),"a confirmed missing scan removes only that zone's remaining load");

        var completed = day();
        var direct = new DeliveryProgress.Watch();
        completed.setManualDeparture(1);
        stable(direct,completed,route(1,1),0);
        stable(direct,completed,route(0,1),1);
        var original = completed.metrics(START+2*M,false);
        completed.observeAdditional(Map.of(B,z(3,null)),false);
        check(completed.cancelScans(B,3,2,START+3*M) && completed.additionalRemaining() == 2
                && completed.savedCompletion(START+3*M) == null && completed.metrics(START+3*M,false).equals(original),
                "partially cancelling post-delivery scans keeps the other scans open");
        completed = DeliveryProgress.Day.read(completed.date,completed.json());
        check(completed.cancelScans(B,2,0,START+4*M) && !completed.cancelScans(B,2,0,START+4*M)
                && completed.metrics(START+4*M,false).equals(original) && completed.lastBannerRemaining() == 0
                && DeliveryProgressText.hideCompletedBanner(true,completed,START+4*M),
                "cancelling the final temporary scan restores the saved completion and banner preference");
    }

    private static void missedParcelKeepsOneZoneWithoutComparingSchedules() throws Exception {
        var latch = new DeliveryProgress.AddedParcelWatch();
        var addedScanTree = root(strip(1,card("가상 아파트(3)","18~20시","60",true,0,8)),
                text("구분",8,215,53,235),text("전체",63,215,130,235),text("구역",8,244,51,265));
        var scan = DeliveryProgressReader.read(addedScanTree,VIEW).cards().get(0);
        check(scan.schedule().equals("18시~20시") && scan.remaining() == 60,
                "the replacement card is read at the fixed missed-scan window");
        var extra = new DeliveryProgress.AddedParcel(A,B,scan.name(),scan.remaining());
        check(!latch.confirmed(extra,0) && !latch.confirmed(extra,200) && latch.confirmed(extra,400),
                "the same card revision must be read repeatedly before joining");
        latch.reset();
        check(!latch.confirmed(extra,500),"a screen or filter interruption clears a pending revision");

        for (boolean hadDuplicate : List.of(false,true)) {
            var day = day();
            var direct = new DeliveryProgress.Watch();
            var loaded = Map.of(A,z(67,null),C,z(260,null));
            var sweep = new DeliveryZoneSweep.Result(loaded,true);
            day.refreshRemaining(loaded);
            day.rememberNames(Map.of(A,extra.name(),C,"가상 다른 구역"));
            day.rememberSweepStarts(sweep);
            day.setSweepSnapshot(sweep,true);
            day.offerInitialSweep(sweep,START);
            stable(direct,day,sample(true,Map.of(A,z(59,null),C,z(0,null))),1);
            day.setSweepSnapshot(new DeliveryZoneSweep.Result(Map.of(A,z(59,null),C,z(0,null)),true),true);
            day.rememberVisibleRemaining(sample(false,Map.of(A,z(59,null))));
            var metrics = day.metrics(START+2*M,false);
            if (hadDuplicate) {
                stable(direct,day,sample(false,Map.of(B,z(60,null))),2);
                day.rememberNames(Map.of(B,extra.name()));
                day.rememberVisibleRemaining(sample(false,Map.of(B,z(60,null))));
                day = DeliveryProgress.Day.read(day.date,day.json());
                var before = DeliveryProgressText.overview(day,day.lastBannerZones(),true,false,
                        Map.of(B,z(60,null)),true,B,START+2*M);
                check(before.rows().stream().anyMatch(row -> row.key().equals(B) && row.completed() == 0 && row.routeTotal() == 60)
                        && before.rows().stream().anyMatch(row -> row.key().equals(A) && !row.canConfirm() && row.routeTotal() == 67),
                        "the old persisted split shows 0/60, while a missing viewport card remains ineligible for review");
            }
            check(metrics.completed() == 268 && extra.equals(day.missedParcelReading(B,scan.name(),scan.remaining()))
                    && day.missedParcelReading(B,extra.name(),61) == null
                    && day.missedParcelReading(B,"다른 구역",60) == null,
                    "the original zone must account for the prior load, and the added quantity must be exactly one");
            check(day.addMissedParcel(extra) && !day.addMissedParcel(extra),"the added load is recorded only once");
            var updated = DeliveryProgress.Day.read(day.date,day.json());
            var panel = DeliveryProgressText.overview(updated,updated.lastBannerZones(),true,true,
                    Map.of(A,z(60,null)),true,A,START+3*M);
            var rows = panel.rows().stream().filter(row -> row.name().equals(extra.name())).toList();
            check(rows.size() == 1 && rows.get(0).remaining() == 60 && rows.get(0).routeTotal() == 68
                    && rows.get(0).completed() == 8 && !rows.get(0).canConfirm(),
                    "8/67 and 0/60 become one current 8/68 row with no false processing confirmation");
            check(updated.canonicalZoneKey(B).equals(A) && updated.lastBannerRemaining() == 60
                    && updated.routeProgress(Map.of()).total() == 328
                    && updated.departure().count() == 327 && updated.metrics(START+3*M,false).equals(metrics),
                    "both the persisted startup scope and revised total include the new parcel without changing departure or completion times");
            stable(new DeliveryProgress.Watch(),updated,sample(false,Map.of(A,z(59,null))),4);
            check(updated.metrics(START+4*M,false).completed() == 269 && updated.routeStart(A).count() == 68,
                    "the next confirmed decrease is recorded from the updated 60-parcel baseline");
        }
        var separate = day();
        var direct = new DeliveryProgress.Watch();
        stable(direct,separate,sample(true,Map.of(A,z(67,null),B,z(60,null))),0);
        stable(direct,separate,sample(true,Map.of(A,z(59,null),B,z(60,null))),1);
        separate.rememberNames(Map.of(A,extra.name(),B,extra.name()));
        separate.rememberVisibleRemaining(sample(true,Map.of(A,z(59,null),B,z(60,null))));
        check(separate.missedParcelReading(B,extra.name(),60) == null,"two time windows observed together stay independent");
        var competing = day();
        stable(direct,competing,sample(true,Map.of(A,z(67,null),C,z(14,null))),0);
        stable(direct,competing,sample(false,Map.of(A,z(59,null))),1);
        competing.rememberNames(Map.of(A,extra.name(),C,extra.name()));
        check(competing.missedParcelReading(B,extra.name(),60) == null,
                "the new card must have one previously active zone with its name");
    }

    private static void serverResultsCanUseACompleteRowWithoutSelection() {
        var sent = DeliveryProgress.ServerDeliveryWatch.Notice.SENT;
        var cancelled = DeliveryProgress.ServerDeliveryWatch.Notice.SCAN_CANCELLED;
        var before = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(2,null),B,z(10,null)),null,true);
        var missing = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(10,null)),null,true);
        var retained = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(1,null),B,z(10,null)),null,true);
        var watcher = new DeliveryProgress.ServerDeliveryWatch();
        watcher.observe(before,0);
        watcher.observe(before,400);
        check(watcher.received(sent,500),"a verified whole card row can anchor a receipt without a selected flag");
        watcher.observe(missing,600);
        check(new DeliveryProgress.ServerDeliveryWatch.Result(A,2,0,sent).equals(watcher.observe(missing,1_000)),
                "a transmission receipt and one vanished card identify the final delivery even without a selected flag");

        watcher.reset();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.observe(retained,600);
        check(watcher.observe(retained,1_000) == null && watcher.settling(1_000),
                "a retained card holds its new count briefly for the cancellation toast");
        watcher.received(cancelled,1_050);
        check(new DeliveryProgress.ServerDeliveryWatch.Result(A,2,1,cancelled).equals(watcher.observe(retained,1_100)),
                "the matching cancellation reduces only the confirmed zone without depending on selection");

        var twoChanges = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(9,null)),null,true);
        var newZone = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(10,null),C,z(2,null)),null,true);
        var partial = new DeliveryProgress.ServerDeliveryWatch.Frame(missing.cards(),null,false);
        for (var next : List.of(twoChanges,newZone,partial,before)) {
            watcher.reset();
            watcher.observe(before,0);
            watcher.observe(before,400);
            watcher.received(sent,500);
            watcher.observe(next,600);
            check(watcher.observe(next,1_000) == null,
                    "without selection, changed neighbors, clipping or unchanged cards do not identify a completed zone");
        }
        watcher.reset();
        var partialBefore = new DeliveryProgress.ServerDeliveryWatch.Frame(before.cards(),null,false);
        watcher.observe(partialBefore,0);
        watcher.observe(partialBefore,400);
        check(!watcher.received(cancelled,500),"an incomplete starting row without selection cannot anchor the cancellation");
        watcher.observe(missing,600);
        check(watcher.observe(missing,1_000) == null,"a complete end row cannot compensate for the missing baseline");
        watcher.reset();
        watcher.observe(before,0);
        watcher.observe(before,400);
        watcher.observe(missing,600);
        check(watcher.observe(missing,1_000) == null,"a disappearance still requires an explicit result");
    }

    private static void recordedThroughInterruptedProvider() throws Exception {
        var day = day();
        day.setManualDeparture(40);
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,Map.of(A,z(13,null),B,z(5,null),C,z(10,null))),0);
        var baseline = sample(false,Map.of(A,z(11,null),B,z(5,null),C,z(10,null)));
        stable(watch,day,baseline,1);
        check(day.metrics(START+M,false).completed() == 2,"confirmed existing completions precede the interruption");
        long now = START+2*M, up = 2*M;
        watch.rootUnavailable(up);
        var partial = sample(false,Map.of(A,z(9,null),B,z(5,null)));
        check(watch.precheck(day,partial).contains("11→9건")
                && watch.observeRetainedCards(day,partial,now+4_000,up+4_000).completed() == 0,
                "a root gap and a single incomplete sample never record a delivery");
        var verified = watch.observeRetainedCards(day,partial,now+4_500,up+4_500);
        check(verified.completed() == 2 && verified.recordedKeys().equals(java.util.Set.of(A))
                && day.metrics(now+4_500,false).last() == now+4_500,
                "same verified window and independently stable zone record 11 to 9 despite missing neighbors");
        var full = sample(false,Map.of(A,z(9,null),B,z(5,null),C,z(10,null)));
        watch.observe(day,full,now+5_000,up+5_000);
        watch.observe(day,full,now+5_450,up+5_450);
        day.rememberVisibleRemaining(full);
        var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        watch.suspend();
        stableAt(watch,saved,full,now+8_000);
        check(saved.metrics(now+8_000,false).completed() == 4 && saved.departure().count() == 40
                && saved.lastBannerRemaining() == 24
                && DeliveryProgressDashboard.summary(saved,now+8_000,true).values().get(0).equals("4건")
                && DeliveryProgressDashboard.summary(saved,now+8_000,false).values().get(0).equals("4건"),
                "persisted Today and history read four, not the departure minus partial remaining; no repeat");
        for (boolean expired : new boolean[]{true,false}) {
            var stopped = day();
            var pausedWatch = new DeliveryProgress.Watch();
            stable(pausedWatch,stopped,baseline,0);
            pausedWatch.rootUnavailable(up);
            if (!expired) pausedWatch.suspend();
            long delay = expired ? 6_001 : 4_500;
            pausedWatch.observe(stopped,full,now+delay,up+delay);
            pausedWatch.observe(stopped,full,now+delay+500,up+delay+500);
            check(stopped.metrics(now+delay+500,false).completed() == 2,
                    "the same zone establishes a verified decrease regardless of how long the screen was away");
        }
    }

    private static void deletedDayStartsAsPartial() throws Exception {
        var erased = DeliveryProgress.Day.afterDeletion(DeliveryProgress.date(START));
        var afterRestart = DeliveryProgress.Day.read(erased.date,new JSONObject(erased.json().toString()));
        check(!afterRestart.detected() && !afterRestart.paused() && afterRestart.lastBannerRemaining() == null
                && !DeliveryProgressDashboard.hasDisplayRecord(afterRestart)
                && !DeliveryProgressDashboard.period(List.of(afterRestart),START).hasRecord(),
                "the day's atomic replacement has no records, calendar marker, banner count or period sample after restart");
        var watch = new DeliveryProgress.Watch();
        stable(watch,afterRestart,route(9,9),0);
        check(afterRestart.partial() && !afterRestart.hasFirstDelivery()
                && !afterRestart.offerInitialSweep(new DeliveryZoneSweep.Result(Map.of(A,z(9,9)),true),START),
                "a restarted full-looking viewport is a new partial baseline, not a departure or previous completion");
        stable(watch,afterRestart,route(8,9),1);
        check(afterRestart.metrics(START+M,false).completed() == 1
                && afterRestart.metrics(START+M,false).first() == START+M && afterRestart.partial(),
                "only a new observable delivery after deletion enters the fresh partial record");
    }

    private static void visibleActionForTheLastOfSixteen() throws Exception {
        var day = day();
        var lastSeen = Map.of(A,z(1,null),B,z(5,null),C,z(10,null));
        var visible = Map.of(B,z(5,null),C,z(10,null));
        day.refreshRemaining(lastSeen);
        day.rememberNames(Map.of(A,"가상 구역(1)",B,"가상 구역(2)",C,"가상 구역(3)"));
        day.setSweepSnapshot(new DeliveryZoneSweep.Result(lastSeen,false),false);
        var upper = new DeliveryProgressReader.Reading(List.of(
                new DeliveryProgressReader.Card("가상 구역(2)","09시~11시",5,null,false,box(10,110,190,160),0),
                new DeliveryProgressReader.Card("가상 구역(3)","09시~11시",10,null,false,box(200,110,390,160),1)),
                false,false,231,729);
        var empty = new DeliveryProgressReader.Reading(List.of(),false,false,231,729);
        check(DeliveryProgressReader.allowsLastReview(upper,true,false)
                && !DeliveryProgressReader.allowsLastReview(empty,true,false)
                && !DeliveryProgressReader.allowsLastReview(upper,false,true),
                "staging allows review with good upper cards despite lower missing nodes but not while actively loading");
        var shown = DeliveryProgressText.overview(day,day.sweepSnapshot().zones(),false,false,visible,
                DeliveryProgressReader.allowsLastReview(upper,true,false),null,Set.of(),FULL_STRIP,START);
        var row = shown.rows().stream().filter(it -> it.key().equals(A)).findFirst().orElseThrow();
        check(shown.amount().equals("남은 16건") && row.status().equals("마지막 확인 1건") && row.canConfirm()
                && !day.hasFirstDelivery(),"16 includes the retained last parcel and displays a confirmation action, not an invented completion");
        var deferred = DeliveryProgressText.overview(day,lastSeen,false,false,visible,false,null,Set.of(),FULL_STRIP,START);
        check(deferred.rows().stream().anyMatch(it -> it.key().equals(A) && !it.canConfirm()
                && it.status().equals("마지막 확인 1건\n구역 판독 대기")),
                "a temporarily unavailable action leaves readable quantity and reason");
        check(DeliveryProgressPlacement.zoneRowLayout(282,76,96,75,6) == DeliveryProgressPlacement.ZoneRowLayout.INLINE
                && DeliveryProgressPlacement.zoneRowLayout(235,76,96,75,6) == DeliveryProgressPlacement.ZoneRowLayout.ACTION_BELOW
                && DeliveryProgressPlacement.zoneRowLayout(180,120,140,108,6) == DeliveryProgressPlacement.ZoneRowLayout.STACKED,
                "width-aware layouts make room for the complete label, quantity and action");
        check(day.confirmLast(A,START+M) && day.sweepSnapshot().remaining() == 15
                && day.metrics(START+M,false).completed() == 1,
                "explicit driver confirmation changes 16 to 15 and records exactly one completion");
        var saved = DeliveryProgress.Day.read(day.date,day.json());
        var watcher = new DeliveryProgress.Watch();
        stable(watcher,saved,sample(false,lastSeen),2);
        stable(watcher,saved,sample(false,Map.of(A,z(0,null),B,z(5,null),C,z(10,null))),3);
        var done = DeliveryProgressText.overview(saved,saved.sweepSnapshot().zones(),false,true,visible,true,null,START+3*M);
        check(done.rows().stream().anyMatch(it -> it.key().equals(A) && it.driverConfirmed()
                && !it.canConfirm() && it.status().equals("완료 · 기사 확인"))
                && !saved.confirmLast(A,START+4*M) && saved.metrics(START+4*M,false).completed() == 1,
                "the completed status and ineligible button survive reopen and a late zero signal");
    }

    private static void firstDeliveryImmediatelyAfterSweep() throws Exception {
        var start = sample(false,Map.of(A,z(6,null),B,z(5,null),C,z(10,null)));
        var next = sample(false,Map.of(A,z(5,null),B,z(5,null),C,z(10,null)));
        var day = DeliveryProgress.Day.afterDeletion(DeliveryProgress.date(START));
        day.setManualDeparture(21);
        day.refreshRemaining(start.zones());
        day.setSweepSnapshot(new DeliveryZoneSweep.Result(start.zones(),false),true);
        var baselineOnly = DeliveryProgress.Day.read(day.date,day.json());
        stable(new DeliveryProgress.Watch(),baselineOnly,next,1);
        check(baselineOnly.zone(A).remaining() == 5 && !baselineOnly.hasFirstDelivery(),
                "a changed first passive read after a sweep without a live anchor reproduces the old omission");
        var watch = new DeliveryProgress.Watch();
        watch.seedVerifiedViewport(day,start);
        check(day.metrics(START,false).completed() == 0 && !day.hasFirstDelivery()
                && DeliveryProgressText.overview(day,start.zones(),false,true,start.zones(),true,null,START)
                        .stats().startsWith("초기화 후 첫 완료 확인 대기"),
                "a settled scan establishes a live baseline without counting or starting the clock");
        watch.observe(day,next,START+M,1_000);
        check(!day.hasFirstDelivery(),"a single lower reading is not first completion");
        var outcome = watch.observe(day,next,START+M+400,1_400);
        day.setSweepSnapshot(day.sweepSnapshot().visibleUpdate(outcome.sample().zones()),true);
        var stored = DeliveryProgress.Day.read(day.date,day.json());
        check(outcome.completed() == 1 && stored.metrics(START+2*M,false).completed() == 1
                && stored.metrics(START+2*M,false).first() == START+M+400
                && stored.sweepSnapshot().remaining() == 20
                && stored.partial() && stored.departure().count() == 21
                && stored.departure().source() == DeliveryProgress.DepartureSource.DIRECT,
                "the first new delivery persists independently of the direct departure figure and partial scope");
        watch.suspend();
        stable(watch,stored,next,3);
        check(stored.metrics(START+3*M,false).completed() == 1
                && !stored.offerInitialSweep(new DeliveryZoneSweep.Result(start.zones(),true),START+3*M),
                "no repeat count after reentry and no guessed departure after a reset");
        var offscreen = DeliveryProgress.Day.afterDeletion(day.date);
        offscreen.refreshRemaining(start.zones());
        watch = new DeliveryProgress.Watch();
        watch.seedVerifiedViewport(offscreen,sample(false,Map.of(B,z(5,null),C,z(10,null))));
        stable(watch,offscreen,next,1);
        check(!offscreen.hasFirstDelivery(),"rows only in the previous aggregate are not a live completion baseline");
    }

    private static void firstDeliveryWithUnsettledNeighbors() {
        var day = DeliveryProgress.Day.afterDeletion(DeliveryProgress.date(START));
        var watch = new DeliveryProgress.Watch();
        watch.observe(day,sample(false,Map.of(A,z(6,null),B,z(5,null))),START,1_000);
        watch.observe(day,sample(false,Map.of(A,z(6,null),B,z(6,null))),START+400,1_400);
        check(day.zone(A).remaining() == 6 && !day.hasFirstDelivery(),"one stable zone establishes the first baseline while a neighbor changes");
        watch.observe(day,sample(false,Map.of(A,z(5,null),B,z(7,null))),START+M,2_000);
        var confirmed = watch.observe(day,sample(false,Map.of(A,z(5,null),B,z(8,null))),START+M+400,2_400);
        check(confirmed.completed() == 1 && day.metrics(START+2*M,false).first() == START+M+400,
                "one same-zone decrease records first delivery without waiting for other zone counts");
    }

    private static void durableSameZoneCompletionAcrossScreenVisits() throws Exception {
        var day = DeliveryProgress.Day.afterDeletion(DeliveryProgress.date(START));
        var watch = new DeliveryProgress.Watch();
        var atEight = sample(false,Map.of(A,z(5,null),B,z(8,null)));
        stable(watch,day,atEight,0);
        long initial = 0;
        for (int remaining=7;remaining>=5;remaining--) {
            long now = START+(8-remaining)*M;
            watch.suspend();
            day = DeliveryProgress.Day.read(day.date,day.json());
            var narrowed = sample(false,Map.of(A,z(5,null)));
            stableAt(watch,day,narrowed,now);
            check(day.metrics(now,false).completed() == 7-remaining,"scrolling out of view does not complete the hidden zone");
            var returned = sample(false,Map.of(A,z(5,null),B,z(remaining,null)));
            day.refreshRemaining(returned.zones()); // A sweep can change the display before passive re-read.
            check(day.metrics(now,false).completed() == 7-remaining,"a sweep is not a completion");
            stableAt(watch,day,returned,now+1_000);
            var metrics = day.metrics(now+1_000,false);
            if (initial == 0) initial = now+1_000;
            check(metrics.completed() == 8-remaining && metrics.first() == initial && metrics.last() == now+1_000,
                    "the returning stable same-zone count records one with preserved first/last timestamps");
            stableAt(watch,day,returned,now+2_000);
            check(day.metrics(now+2_000,false).completed() == metrics.completed(),"same frame is not applied twice");
        }
        check(DeliveryProgressDashboard.summary(day,START+4*M,true).values().get(0).equals("3건")
                && DeliveryProgressDashboard.summary(day,START+4*M,false).values().get(0).equals("3건"),
                "the persisted session has the same 3 completions in Today and Calendar");
        var stale = sample(false,Map.of(A,z(5,null),B,z(6,null)));
        var five = sample(false,Map.of(A,z(5,null),B,z(5,null)));
        stable(watch,day,stale,5);
        stable(watch,day,five,6);
        check(day.metrics(START+6*M,false).completed() == 3,"a stale higher refresh never raises the same-session count floor");
        var previousFormat = day.json();
        previousFormat.remove("comparedZones");
        var migrated = DeliveryProgress.Day.read(day.date,previousFormat);
        var migratedWatch = new DeliveryProgress.Watch();
        stable(migratedWatch,migrated,stale,5);
        stable(migratedWatch,migrated,five,6);
        check(migrated.metrics(START+6*M,false).completed() == 3,
                "updating an older stored day does not recount a previously completed zone decrease");
        var filtered = sample(false,Map.of(A,z(5,null),B,z(2,null)));
        watch.observe(day,filtered,START+7*M,7*M,false);
        watch.observe(day,filtered,START+7*M,7*M+400,false);
        stable(watch,day,five,8);
        check(day.metrics(START+8*M,false).completed() == 3 && day.comparedZone(B).remaining() == 5,
                "a filtered revision does not count or replace the all-scope baseline");
        var upper = new DeliveryProgressReader.Reading(List.of(),false,false,250,729);
        var band = box(0,80,410,200);
        var filter = text("구분",30,208,55,236);
        check(DeliveryProgressReader.defaultFilterVisible(root(filter,text("전체",78,208,120,236)),VIEW,upper,band)
                && !DeliveryProgressReader.defaultFilterVisible(root(filter,text("전체",78,430,120,456)),VIEW,upper,band),
                "only the matching header filter, not unrelated text in the delivery list, re-enables comparisons");

        var last = day();
        var lastWatch = new DeliveryProgress.Watch();
        stable(lastWatch,last,sample(false,Map.of(B,z(1,null))),0);
        last.rememberNames(Map.of(B,"가상 구역"));
        lastWatch.suspend();
        stable(lastWatch,last,new DeliveryProgress.Sample(Map.of(),false,true),1);
        check(last.zone(B).remaining() == 1 && !last.hasFirstDelivery() && last.canConfirmLast(B),
                "a missing card with a global zero still leaves the last parcel for driver confirmation");
        check(last.confirmLast(B,START+2*M),"driver confirms the actual last parcel");
        stable(lastWatch,last,sample(true,Map.of(B,z(0,null))),3);
        check(last.metrics(START+3*M,false).completed() == 1,"a later direct zero does not overlap driver confirmation");
    }

    private static void expandedRowsStayInOrderAcrossCardScrolling() {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        List<String> order = List.of(A,B,C,d,e,f);
        int[] loads = {7,30,6,51,24,26};
        var all = new java.util.LinkedHashMap<String,DeliveryProgress.Zone>();
        var names = new java.util.LinkedHashMap<String,String>();
        for (int index = 0; index < order.size(); index++) {
            all.put(order.get(index),z(loads[index],null));
            names.put(order.get(index),"가상 구역 " + (index+1));
        }
        var day = day();
        var read = new DeliveryZoneSweep.Result(all,true);
        day.refreshRemaining(all);
        day.rememberNames(names);
        day.rememberSweepStarts(read);
        day.setSweepSnapshot(read,true);
        var left = Map.of(A,all.get(A),B,all.get(B),C,all.get(C),d,all.get(d));
        var right = Map.of(C,all.get(C),d,all.get(d),e,all.get(e),f,all.get(f));
        var visible = new java.util.ArrayList<DeliveryProgressReader.Card>();
        for (int index = 0; index < 4; index++) {
            int x = 8 + 98*index;
            visible.add(new DeliveryProgressReader.Card(names.get(order.get(index)),"10시~12시",loads[index],null,
                    index == 0,box(x,100,x+90,167),index));
        }
        var root = new DeliveryProgressReader.Node("",VIEW,false,false,0,-1,List.of());
        check(!DeliveryProgressReader.wholeCardRowVisible(root,VIEW,new DeliveryProgressReader.Reading(visible,false,false,196,729)),
                "four nearly full-width cards without endpoint proof cannot verify absence on either side");
        check(DeliveryProgressReader.wholeCardRowVisible(root,VIEW,
                        new DeliveryProgressReader.Reading(visible.subList(0,3),false,false,196,729)),
                "an anchored, unclipped short strip can verify the visible end");
        for (var viewport : List.of(left,Map.<String,DeliveryProgress.Zone>of(),right,left)) {
            var banner = DeliveryProgressText.overview(day,read.zones(),true,false,viewport,
                    !viewport.isEmpty(),null,START);
            check(banner.amount().equals("남은 144건") && banner.panel().percent().equals("0%")
                    && banner.rows().stream().map(DeliveryProgressText.ZoneRow::key).toList().equals(order),
                    "moving across both ends and a transient unreadable frame keeps all six saved rows in order");
            check(banner.rows().stream().noneMatch(DeliveryProgressText.ZoneRow::canConfirm),
                    "partial visibility and unreadable frames never offer batch completion or cancellation");
        }
        var verifiedSweep = new DeliveryProgressText.ReviewScope(false,Set.of(f));
        var reviewed = DeliveryProgressText.overview(day,read.zones(),true,false,left,true,A,
                Set.of(),verifiedSweep,START);
        check(reviewed.rows().stream().filter(DeliveryProgressText.ZoneRow::canConfirm)
                        .map(DeliveryProgressText.ZoneRow::key).toList().equals(List.of(f)),
                "a fresh full scan may offer review only for the specific confirmed missing card");
        var reappeared = DeliveryProgressText.overview(day,read.zones(),true,false,right,true,C,
                Set.of(),verifiedSweep,START);
        check(reappeared.rows().stream().noneMatch(DeliveryProgressText.ZoneRow::canConfirm),
                "a visible card cannot receive or retain the missing-card action");
        check(day.metrics(START,false).completed() == 0,"card strip movement does not create deliveries");
    }

    private static void freeBannerPlacement() {
        var screen = DeliveryProgressPlacement.screenBounds(VIEW,6);
        var initial = DeliveryProgressPlacement.bannerBounds(VIEW,196,729,6);
        var upper = DeliveryProgressPlacement.anchored(screen,initial,150,48,1,30);
        check(upper.left() == 6 && upper.top() == 30 && upper.top() < initial.top(),
                "the saved anchor can reach the safe area above the delivery list");
        var compact = DeliveryProgressPlacement.anchored(screen,initial,150,48,246,740);
        var expanded = DeliveryProgressPlacement.anchored(screen,initial,326,360,246,740);
        check(expanded.top() < compact.top() && expanded.right() <= screen.right()
                && expanded.bottom() <= screen.bottom()
                && DeliveryProgressPlacement.anchored(screen,initial,150,48,246,740).equals(compact),
                "expansion clamps inward without moving the compact anchor");
        check(DeliveryProgressPlacement.listViewport(440,165,8,720) == 267
                && DeliveryProgressPlacement.listViewport(440,165,8,144) == 144
                && DeliveryProgressText.outside(24L).compact().equals("마지막 확인 24건")
                && DeliveryProgressText.outside(null).expandedDetails().isEmpty(),
                "only the rows are capped and outside mode never invents a remaining count");
        check(DeliveryProgressPlacement.isInsetDialog(VIEW,box(40,260,360,520))
                && !DeliveryProgressPlacement.isInsetDialog(VIEW,VIEW),
                "inset dialogs are distinguishable from a full-screen window replacement");
        check(DeliveryProgressPlacement.expandedBody(440,173,720,36)
                        .equals(new DeliveryProgressPlacement.ExpandedBody(440,267,false))
                && DeliveryProgressPlacement.expandedBody(440,173,144,36)
                        .equals(new DeliveryProgressPlacement.ExpandedBody(317,144,false)),
                "a banner resize reserves list space before laying out the overlay");
        check(DeliveryProgressPlacement.expandedBody(145,130,240,36)
                        .equals(new DeliveryProgressPlacement.ExpandedBody(145,240,true))
                && DeliveryProgressPlacement.expandedBody(120,146,0,36)
                        .equals(new DeliveryProgressPlacement.ExpandedBody(120,0,true)),
                "short windows keep all rows and the summary reachable with the outer scroll");
    }

    private static void safeSweepFallback() {
        String d="d".repeat(64), e="e".repeat(64), f="f".repeat(64), g="1".repeat(64);
        var a = new DeliveryZoneSweep.Entry(A,z(4,null),-1);
        var b = new DeliveryZoneSweep.Entry(B,z(5,null),-1);
        var c = new DeliveryZoneSweep.Entry(C,z(1,null),-1);
        var p = new DeliveryZoneSweep.Entry(d,z(11,null),-1);
        var q = new DeliveryZoneSweep.Entry(e,z(5,null),-1);
        var r = new DeliveryZoneSweep.Entry(f,z(10,null),-1);
        var s = new DeliveryZoneSweep.Entry(g,z(4,null),-1);
        var atUnknownLeft = new DeliveryZoneSweep.Frame(List.of(a,b,c,p),false,false,-1,true,true,false);
        var middle = new DeliveryZoneSweep.Frame(List.of(c,p,q,r),false,false,-1,true,false,false);
        var provedRight = new DeliveryZoneSweep.Frame(List.of(p,q,r,s),false,true,-1,true,false,true);
        var provedLeft = new DeliveryZoneSweep.Frame(List.of(a,b,c,p),true,false,-1,true,true,false);
        var sweep = new DeliveryZoneSweep();
        check(sweep.accept(atUnknownLeft) == DeliveryZoneSweep.Move.LEFT
                && !DeliveryZoneSweep.actuallyMoved(atUnknownLeft.keys(),atUnknownLeft),
                "a successful request with unchanged cards is not motion");
        check(!DeliveryZoneSweep.actuallyMoved(atUnknownLeft.keys(),new DeliveryZoneSweep.Frame(
                List.of(new DeliveryZoneSweep.Entry(A,z(3,null),-1),b,c,p),false,false,-1))
                && DeliveryZoneSweep.actuallyMoved(atUnknownLeft.keys(),middle),
                "a quantity difference alone is not motion but different card keys are");
        check(sweep.blocked(atUnknownLeft) == DeliveryZoneSweep.Move.RIGHT && sweep.count() == 4,
                "blocked left probe can safely search right without calling the failure an edge");
        check(sweep.accept(middle) == DeliveryZoneSweep.Move.RIGHT && sweep.count() == 6,
                "fallback reads newly visible cards once");
        check(sweep.accept(provedRight) == DeliveryZoneSweep.Move.LEFT && !sweep.result().entire()
                && sweep.result().remaining() == 40, "one proved edge alone is still a partial 7-card result");
        check(sweep.accept(provedLeft) == DeliveryZoneSweep.Move.NONE && sweep.restored()
                && sweep.result().entire() && sweep.result().zones().size() == 7 && sweep.result().remaining() == 40,
                "independently proved left edge during restore can validate the complete sweep");
        var fromRight = new DeliveryZoneSweep();
        check(fromRight.accept(provedRight) == DeliveryZoneSweep.Move.LEFT
                && fromRight.accept(provedLeft) == DeliveryZoneSweep.Move.RIGHT
                && fromRight.accept(middle) == DeliveryZoneSweep.Move.RIGHT
                && fromRight.accept(provedRight) == DeliveryZoneSweep.Move.NONE
                && fromRight.restored() && fromRight.result().entire(), "right-start finds the left then returns to its original cards");

        var stops = new DeliveryZoneSweep();
        stops.accept(atUnknownLeft);
        stops.blocked(atUnknownLeft);
        check(stops.blocked(atUnknownLeft) == DeliveryZoneSweep.Move.NONE && stops.done()
                && !stops.result().entire() && stops.result().remaining() == 21, "two failed directions preserve only the partial count");
        var total = sweep.result();
        check(total.visibleUpdate(Map.of(A,z(4,null),B,z(5,null),C,z(1,null),d,z(11,null))).remaining() == 40
                && total.visibleUpdate(Map.of(d,z(11,null),e,z(5,null),f,z(10,null),g,z(4,null))).remaining() == 40,
                "passive snapshots after returning to either end do not replace the complete result with 21 or 30");
        check(total.visibleUpdate(Map.of(A,z(3,null))).remaining() == 39
                && total.visibleUpdate(Map.of("2".repeat(64),z(3,null))) == null,
                "genuine count update merges, an unknown route key invalidates old complete coverage");
        var band = box(0,75,410,153);
        var cards = List.of(new DeliveryProgressReader.Card("가상 A","",4,null,false,box(8,74,98,149),-1),
                new DeliveryProgressReader.Card("가상 B","",5,null,false,box(106,76,196,150),-1),
                new DeliveryProgressReader.Card("가상 C","",1,null,false,box(204,76,294,150),-1));
        var gesture = DeliveryProgressPlacement.cardSwipe(band,cards,9,44);
        check(gesture != null && DeliveryProgressPlacement.swipeInsideRow(gesture,band,gesture.passage())
                && !DeliveryProgressPlacement.swipeInsideRow(gesture,box(0,155,410,225),gesture.passage())
                && !DeliveryProgressPlacement.swipeInsideRow(gesture,band,box(gesture.leftX()+1,75,410,153)),
                "recheck both endpoints inside the live header band and abort when a coordinate falls outside");
        check(gesture != null && gesture.y() > band.top() && gesture.y() < band.bottom()
                && gesture.rightX()-gesture.leftX() >= 44 && gesture.leftX() > gesture.passage().left()
                && gesture.rightX() < gesture.passage().right(), "only a horizontal card-row-length stroke may be dispatched");
        var shields = DeliveryProgressPlacement.touchGuardPieces(VIEW,gesture.passage());
        check(shields.size() == 4 && shields.stream().noneMatch(guard -> guard.visibleIn(gesture.passage()))
                && shields.stream().anyMatch(guard -> guard.visibleIn(box(320,741,402,787))),
                "the touch corridor excludes the delivery rows and the transmission footer");
        check(DeliveryProgressPlacement.cardSwipe(null,cards,9,44) == null
                && DeliveryProgressPlacement.cardSwipe(band,cards.subList(0,1),9,44) == null
                && !DeliveryProgressPlacement.rowHasNoHole(List.of(cards.get(0),cards.get(2))),
                "unsafe or gapped rows cannot prove full coverage or authorize swipes without anchors");
        // Field geometry from a pre-delivery sweep where two 397 px drags left the strip at 0 px.
        var fieldBand = box(0,222,1080,520);
        var fieldCards = List.of(new DeliveryProgressReader.Card("가상 A","",23,null,false,box(0,261,261,495),-1),
                new DeliveryProgressReader.Card("가상 B","",31,null,false,box(255,261,520,495),-1),
                new DeliveryProgressReader.Card("가상 C","",6,null,false,box(514,261,779,495),-1),
                new DeliveryProgressReader.Card("가상 D","",53,null,false,box(773,261,1035,495),-1));
        var drag = DeliveryProgressPlacement.cardSwipe(fieldBand,fieldCards,24,116);
        var flick = DeliveryProgressPlacement.flingSwipe(drag);
        check(drag != null && drag.leftX() == 319 && drag.rightX() == 716,
                "the field drag of 397 px is reproduced from the card coordinates");
        check(flick != null && flick.y() == drag.y() && flick.passage().equals(drag.passage())
                && flick.rightX()-flick.leftX() > fieldBand.width()/2
                && DeliveryProgressPlacement.swipeInsideRow(flick,fieldBand,drag.passage())
                && DeliveryProgressPlacement.touchGuardPieces(box(0,96,1080,2205),flick.passage()).size() == 4
                && DeliveryProgressPlacement.touchGuardPieces(box(0,96,1080,2205),flick.passage()).stream().noneMatch(guard -> guard.visibleIn(flick.passage())),
                "the retry flick crosses more than half the row inside the same guarded corridor");
        var narrow = new DeliveryProgressPlacement.Swipe(box(100,300,200,348),124,176,324);
        check(DeliveryProgressPlacement.flingSwipe(narrow) == null && DeliveryProgressPlacement.flingSwipe(null) == null,
                "no flick is offered when it would not travel farther than the drag");
        // Field 12-19: flicks started at x=50 and x=985/1030; with gesture navigation an edge stroke is "back".
        int edge = 154;
        var safe = DeliveryProgressPlacement.flingSwipe(drag,edge,1080-edge);
        check(safe != null && safe.leftX() >= edge && safe.rightX() <= 1080-edge
                && safe.rightX()-safe.leftX() > drag.rightX()-drag.leftX()
                && DeliveryProgressPlacement.swipeInsideRow(safe,fieldBand,drag.passage()),
                "the flick keeps clear of both screen edges and still travels farther than the drag");
        check(DeliveryProgressPlacement.flingSwipe(drag,400,700) == null,
                "no flick is offered when the safe zone leaves it no longer than the drag");
        stoppedShortProvesEnds();
        clippedMiddleCardJoinsLongRow();
    }

    /** Field sweep of 2026-12-18: four zones, a 397 px drag moved the strip 212 px each way. */
    private static void stoppedShortProvesEnds() {
        var band = box(0,222,1080,520);
        String d = "private-test-zone-d";
        var start = new DeliverySwipeProbe.Snapshot(band,List.of(new DeliverySwipeProbe.Spot(A,box(0,261,261,495)),
                new DeliverySwipeProbe.Spot(B,box(255,261,520,495)),new DeliverySwipeProbe.Spot(C,box(514,261,779,495)),
                new DeliverySwipeProbe.Spot(d,box(773,261,1035,495))));
        var end = new DeliverySwipeProbe.Snapshot(band,List.of(new DeliverySwipeProbe.Spot(B,box(45,261,306,495)),
                new DeliverySwipeProbe.Spot(C,box(300,261,565,495)),new DeliverySwipeProbe.Spot(d,box(559,261,824,495))));
        var free = new DeliverySwipeProbe.Snapshot(band,List.of(new DeliverySwipeProbe.Spot(B,box(-160,261,105,495)),
                new DeliverySwipeProbe.Spot(C,box(95,261,360,495)),new DeliverySwipeProbe.Spot(d,box(354,261,619,495))));
        var snapped = new DeliverySwipeProbe.Snapshot(band,List.of(new DeliverySwipeProbe.Spot(B,box(-4,261,261,495)),
                new DeliverySwipeProbe.Spot(C,box(255,261,520,495)),new DeliverySwipeProbe.Spot(d,box(514,261,779,495))));
        var right = DeliveryZoneSweep.Move.RIGHT;
        var left = DeliveryZoneSweep.Move.LEFT;
        check(DeliverySwipeProbe.stoppedShort(start,end,right,397,259,8)
                && DeliverySwipeProbe.stoppedShort(end,start,left,397,259,8),
                "a 212 px move under a 397 px drag stops at the strip end in both directions");
        check(!DeliverySwipeProbe.stoppedShort(start,free,right,397,259,8)
                && !DeliverySwipeProbe.stoppedShort(start,snapped,right,397,259,8)
                && !DeliverySwipeProbe.stoppedShort(start,start,right,397,259,8)
                && !DeliverySwipeProbe.stoppedShort(start,end,left,397,259,8),
                "a full-length move, a one-card snap, no move or the wrong direction proves no end");
        var rested = List.of(card(A,0,261),card(B,255,520),card(C,514,779),card(d,773,1035));
        var scrolled = List.of(card(B,45,306),card(C,300,565),card(d,559,824));
        var peeking = List.of(card(A,0,45));
        check(DeliveryProgressPlacement.cardPitch(rested) == 259
                && DeliveryProgressPlacement.endInView(scrolled,peeking,band,right,8)
                && DeliveryProgressPlacement.endInView(rested,List.of(),band,left,8)
                && !DeliveryProgressPlacement.endInView(rested,List.of(),band,right,8)
                && !DeliveryProgressPlacement.endInView(scrolled,peeking,band,left,8)
                && !DeliveryProgressPlacement.endInView(rested,List.of(card("private-test-zone-e",1035,1080)),band,right,8),
                "the end side must show an empty tail or the first card at the edge, with no clipped card beyond");
        var sweep = new DeliveryZoneSweep();
        var a0 = new DeliveryZoneSweep.Entry(A,z(3,null),-1);
        var b0 = new DeliveryZoneSweep.Entry(B,z(53,null),-1);
        var c0 = new DeliveryZoneSweep.Entry(C,z(26,null),-1);
        var d0 = new DeliveryZoneSweep.Entry(d,z(30,null),-1);
        var first = new DeliveryZoneSweep.Frame(List.of(a0,b0,c0,d0),false,false,-1,true,true,true);
        check(sweep.accept(first) == left && sweep.blocked(first) == right,
                "an unproven left side moves on to the right as a partial search");
        var tail = new DeliveryZoneSweep.Frame(List.of(b0,c0,d0),false,true,-1,true,false,true);
        check(sweep.accept(tail) == left && !sweep.result().entire(),"the stopped right end turns back to the start");
        var back = new DeliveryZoneSweep.Frame(List.of(a0,b0,c0,d0),true,false,-1,true,true,true);
        check(sweep.accept(back) == DeliveryZoneSweep.Move.NONE && sweep.result().entire()
                && sweep.result().remaining() == 112 && sweep.restored(),
                "both stopped ends with the same start row make the four zones a complete list of 112");
        var known = java.util.Set.of(A,B,C,d);
        var view = box(0,96,1080,2205);
        check(DeliveryProgressPlacement.knownRowInView(rested,List.of(),view,known,List.of(A,B,C,d),38)
                && DeliveryProgressPlacement.knownRowInView(scrolled,List.of(),view,known,List.of(B,C,d),38)
                && !DeliveryProgressPlacement.knownRowInView(rested,List.of(),view,java.util.Set.of(),List.of(A,B,C,d),38)
                && !DeliveryProgressPlacement.knownRowInView(rested,List.of(),view,java.util.Set.of(A,B,C),List.of(A,B,C,d),38)
                && !DeliveryProgressPlacement.knownRowInView(rested,List.of(),view,known,List.of(A,B,C,d),60)
                && !DeliveryProgressPlacement.knownRowInView(rested,peeking,view,known,List.of(A,B,C,d),38),
                "a just-fitting row is whole only with a complete known list, no clipped card and a real tail");
        // Field sweep 11:16: three zones with a 301 px tail were swiped six times and stayed partial.
        var three = List.of(card(A,0,261),card(B,255,520),card(C,514,779));
        var pushed = List.of(card(A,337,599),card(B,596,857),card(C,855,1080));
        check(DeliveryProgressPlacement.wholeRowInView(three,List.of(),band)
                && !DeliveryProgressPlacement.wholeRowInView(rested,List.of(),band)
                && !DeliveryProgressPlacement.wholeRowInView(scrolled,peeking,band)
                && !DeliveryProgressPlacement.wholeRowInView(pushed,List.of(),band)
                && !DeliveryProgressPlacement.wholeRowInView(three,List.of(card(d,1050,1080)),band),
                "only a row starting at the edge with a half-card tail and nothing clipped is whole without a swipe");
        var single = new DeliveryZoneSweep();
        var whole = new DeliveryZoneSweep.Frame(List.of(b0,c0,d0),true,true,-1,true,true,true);
        check(single.accept(whole) == DeliveryZoneSweep.Move.NONE && single.result().entire()
                && single.result().remaining() == 109 && single.restored(),
                "a whole visible row completes the sweep without moving the strip");

        // Field sweep 12-19: six zones. Slow drags never moved; a flick that left everything in place
        // showed the first card flush left, and later the last card flush right. Both stayed unproven.
        String e = "private-test-zone-e", f = "private-test-zone-f";
        var restCards = List.of(card(A,0,261),card(B,255,520),card(C,514,779),card(d,773,1035));
        var restClip = List.of(card(e,1035,1080));
        var endCards = List.of(card(C,45,306),card(d,300,565),card(e,559,824),card(f,818,1080));
        var endClip = List.of(card(B,0,45));
        check(DeliveryProgressPlacement.flushEnd(restCards,restClip,band,left,8)
                && !DeliveryProgressPlacement.flushEnd(restCards,restClip,band,right,8)
                && DeliveryProgressPlacement.flushEnd(endCards,endClip,band,right,8)
                && !DeliveryProgressPlacement.flushEnd(endCards,endClip,band,left,8)
                && !DeliveryProgressPlacement.flushEnd(List.of(card(C,45,306),card(d,300,565),card(e,559,824),card(f,818,1072)),
                        endClip,band,right,2),
                "a still flick proves only the side whose outer card is flush with no clipped card beyond");
        var six = new DeliveryZoneSweep();
        var ra = new DeliveryZoneSweep.Entry(A,z(17,null),-1);
        var rb = new DeliveryZoneSweep.Entry(B,z(24,null),-1);
        var rc = new DeliveryZoneSweep.Entry(C,z(6,null),-1);
        var rd = new DeliveryZoneSweep.Entry(d,z(34,null),-1);
        var re = new DeliveryZoneSweep.Entry(e,z(27,null),-1);
        var rf = new DeliveryZoneSweep.Entry(f,z(23,null),-1);
        var opening = new DeliveryZoneSweep.Frame(List.of(ra,rb,rc,rd),false,false,-1,true,true,true);
        check(six.accept(opening) == left,"the sweep first looks for the left end");
        var leftProven = new DeliveryZoneSweep.Frame(List.of(ra,rb,rc,rd),true,false,-1,true,true,true);
        check(six.accept(leftProven) == right,"the still flick at the flush first card proves the left end");
        var farRight = new DeliveryZoneSweep.Frame(List.of(rc,rd,re,rf),false,false,-1,true,false,true);
        check(six.accept(farRight) == right,"the flick that moved the row reveals two new zones");
        var rightProven = new DeliveryZoneSweep.Frame(List.of(rc,rd,re,rf),false,true,-1,true,false,true);
        check(six.accept(rightProven) == left,"the still flick at the flush last card proves the right end");
        var home = new DeliveryZoneSweep.Frame(List.of(ra,rb,rc,rd),true,false,-1,true,true,true);
        check(six.accept(home) == DeliveryZoneSweep.Move.NONE && six.result().entire()
                && six.result().remaining() == 131 && six.result().zones().size() == 6 && six.restored(),
                "the field row of six zones becomes a complete list of 131");
    }

    private static DeliveryProgressReader.Card card(String key,int left,int right) {
        return new DeliveryProgressReader.Card(key,"",1,null,false,box(left,261,right,495),-1);
    }

    private static void clippedSiblingCardDoesNotDropVisibleCards() {
        var title = text("배달완료",108,25,294,57);
        var filter = text("구분",8,151,53,174);
        var zone = text("구역",8,204,53,228);
        var sort = text("일반정렬",318,203,398,231);
        var bottom = text("지도 문자 사진/서명 스캔 전송",0,722,410,794);
        var row = group(0,71,410,182,
                text("가상 A, 08~10시, 4",8,75,97,155),
                text("가상 B, 08~10시, 5",105,75,196,155),
                text("가상 C, 08~10시, 1",203,75,294,155),
                text("가상 D, 09~11시, 11",301,75,394,155),
                text("가상 E, 09~11시, 8",400,77,410,181));
        var trace = new DeliveryProgressReader.Trace();
        var result = DeliveryProgressReader.read(root(title,row,filter,zone,sort,bottom),VIEW,trace);
        check(trace.siblingCandidates == 5 && trace.siblingVisible == 4 && trace.siblingClipped == 1,
                "fifth clipped sibling is kept in diagnostics but excluded from the four visible cards");
        check(trace.beforeFilters.size() == 5 && trace.beforeFilters.stream().anyMatch(card -> card.name().equals("가상 E")),
                "filter trace shows the excluded identity without changing final parsing");
        check(result.cards().stream().map(DeliveryProgressReader.Card::remaining).toList().equals(List.of(4,5,1,11))
                && result.cards().stream().mapToInt(DeliveryProgressReader.Card::remaining).sum() == 21,
                "known complete visible siblings yield 4 cards / 21 without scrolling");
        check(!result.allZones() && result.headerBottom() == 231 && result.controlsTop() == 722,
                "clipped layout stays partial and the overlay still avoids filter and footer controls");
        check(result.clippedCards().size() == 1 && result.clippedCards().get(0).name().equals("가상 E"),
                "the identity of the clipped fifth card remains available to suppress premature review");
        check(DeliveryProgressReader.read(root(row,filter,zone,sort,bottom),VIEW).cards().isEmpty(),
                "virtual overlap fallback requires a verified delivery heading");
        var audit = new DeliveryCardDiagnostic().report("test",true,trace,result,21,4,"현재 화면 집계 입력 통과");
        check(audit.contains("화면 안 4 / 잘린 후보 1") && audit.contains("보이는 4개 구역 · 남은 21건")
                && !audit.contains("가상 A"), "audit reports parser-confirmed fields even if raw counters are empty");
    }

    private static void cardRowsAreComparedWithoutNames() {
        var log = new CardRowCheck();
        var delivery = log.line(List.of(
                new CardRowCheck.Raw(List.of("가상 가","10~12시","12"),0,260,true),
                new CardRowCheck.Raw(List.of("가상 나","12~14시","5"),900,1160,true),
                new CardRowCheck.Raw(List.of("101","14~16시","7"),1080,1080,false)),0,1080);
        check("3개 · 배송 24 | 화면 안 A=12 | 걸침 B=5 | 화면 밖 C=7 | 못 읽음 0 · 크기 없음 1 · 비표시 1".equals(delivery),
                "the delivery row line: " + delivery);
        var map = log.line(List.of(
                new CardRowCheck.Raw(List.of("가상 나","12~14시","집 2 / 배5"),0,260,true),
                new CardRowCheck.Raw(List.of("가상 라","9~11시","집 1 / 배"),1100,1360,true),
                new CardRowCheck.Raw(List.of(),260,520,true)),0,1080);
        check("2개 · 배송 5 · 집하 3 | 화면 안 B=집2배5 | 화면 밖 D=집1배0 | 못 읽음 1 · 크기 없음 0 · 비표시 0".equals(map),
                "the map keeps the zone's letter: " + map);
        check(!CardRowCheck.whole(List.of("101")) && !CardRowCheck.whole(List.of("101","14~16시"))
                && CardRowCheck.whole(List.of("101","14~16시","7"))
                && CardRowCheck.whole(List.of("가상 나","12~14시","집 2 / 배5")),"a zone named with digits is not a count");
        check(log.line(List.of(new CardRowCheck.Raw(List.of("기타","18~20시","0"),0,260,true)),0,1080) == null,
                "an empty day leaves no line");
        var tabs = List.of("집배달 예정","(집하 /배달)","집배달 출발","집배달 완료","2026.12.29","0/16","1/13","0 / 4","100m");
        check(CardRowCheck.mapTab(tabs).equals("예정") && "핀 3개 · 배송 33 · 집하 1".equals(CardRowCheck.pins(tabs)),
                "the main map's pins are added up");
        check(CardRowCheck.mapTab(List.of("집배달 예정","집배달 출발 (집하 /배달)","집배달 완료")).equals("출발")
                && CardRowCheck.pins(List.of("2026.12.29")) == null, "the open tab is told from its label");
        List<String> lines = List.of();
        for (int i = 0; i < 100; i++) lines = CardRowCheck.keep(lines,"줄" + i);
        check(lines.size() == 60 && lines.get(0).equals("줄0") && lines.get(59).equals("줄99"),
                "the morning and the latest lines both stay");
    }

    private static void cardsBesideTheScreenAreCounted() {
        var band = new DeliveryProgressReader.Box(0,260,1080,560);
        var row = new DeliveryCardDiagnostic.RowCards();
        int[] lefts = {20, 280, 540, 800, 1000, 1080}, widths = {240, 240, 240, 180, 240, 0};
        for (int i = 0; i < lefts.length; i++) {
            int right = lefts[i]+widths[i];
            row.text("가상 " + (char) ('A'+i),new DeliveryProgressReader.Box(lefts[i],280,right,340),band,i < 5);
            row.text("10~12시",new DeliveryProgressReader.Box(lefts[i],340,right,400),band,i < 5);
            row.text(String.valueOf(i+3),new DeliveryProgressReader.Box(lefts[i],400,right,460),band,i < 5);
        }
        row.text("구분",new DeliveryProgressReader.Box(20,480,120,540),band,true);
        row.text("7",new DeliveryProgressReader.Box(20,480,120,540),band,true);
        String report = row.report();
        check(report.contains("화면 안 · 4개 · 건수 3, 4, 5, 6") && report.contains("끝에 걸침 · 1개 · 건수 7")
                && report.contains("화면 밖 · 1개 · 건수 8") && report.contains("합계 · 6개 · 33건"),
                "cards beside the screen are told apart from the ones on it");
        check(report.contains("이름 없음 0") && report.contains("화면 밖 크기 없음 1 · 화면 밖 비표시 1"),
                "how the page describes a card beside the screen is reported");
        check(!report.contains("가상"), "zone names stay out of the row report");
        check(new DeliveryCardDiagnostic.RowCards().report().contains("읽힌 카드 없음"), "an empty row says so");
    }

    private static void completionLogKeepsDecisionsPastRoutineReads() {
        var log = new DeliveryCardDiagnostic.CompletionLog();
        log.read("판독 기준 확인 · 4개 구역 · 완료 추가 없음");
        log.decision("사진/서명 열림 · 이전 구역 판독 유지");
        log.decision("사진/서명 전송과 복귀 후 구역 카드 사라짐 확인 · 완료 +1건");
        for (int i = 0; i < 40; i++) log.read("접근성 판독 · 구역 " + (i % 5) + "개 · 완료 비교 보류");
        var lines = log.lines();
        check(lines.contains("사진/서명 전송과 복귀 후 구역 카드 사라짐 확인 · 완료 +1건")
                && lines.contains("사진/서명 열림 · 이전 구역 판독 유지"),
                "a long run of routine reads cannot push the last-card decision out of the copied diagnostic");
        check(lines.size() == 2 + DeliveryCardDiagnostic.CompletionLog.READS
                && !lines.contains("판독 기준 확인 · 4개 구역 · 완료 추가 없음")
                && lines.get(0).startsWith("사진/서명 열림") && lines.get(1).contains("완료 +1건")
                && lines.get(lines.size()-1).startsWith("접근성 판독"),
                "only the oldest routine reads are dropped and the copy stays in time order");
        log.decision("구역 수량 3→2건(완료) · 완료 +1건");
        log.decision("구역 수량 3→2건(완료) · 완료 +1건");
        check(log.lines().stream().filter(l -> l.startsWith("구역 수량")).count() == 1,
                "an immediately repeated line is listed once");
        for (int i = 0; i < 30; i++) log.decision("기사 확인 · 배송 완료 " + i + "건");
        check(log.lines().stream().filter(l -> !l.startsWith("접근성 판독")).count()
                == DeliveryCardDiagnostic.CompletionLog.DECISIONS && log.lines().contains("기사 확인 · 배송 완료 29건")
                && log.lines().stream().filter(l -> l.startsWith("접근성 판독")).count()
                == DeliveryCardDiagnostic.CompletionLog.READS,
                "decisions are capped separately and never evict routine reads");
        log.clear();
        check(log.isEmpty(),"a new day starts with an empty diagnostic");
    }

    private static void cardDiagnostic() {
        var heading = text("배달완료",110,28,290,57);
        var filter = text("구분",8,158,54,177);
        var kind = text("구역",8,204,53,228);
        var sort = text("일반정렬",318,203,398,231);
        var source = root(heading,filter,kind,sort);
        var band = DeliveryProgressReader.diagnosticBand(source,VIEW);
        check(band != null && band.equals(box(0,57,410,158)), "diagnostic band stops before filters and customer rows");
        check(DeliveryProgressReader.diagnosticBand(root(heading,kind,sort),VIEW) == null,
                "without a verified lower boundary no raw field scan is allowed");
        var trace = new DeliveryProgressReader.Trace();
        var read = DeliveryProgressReader.read(source,VIEW,trace);
        var audit = new DeliveryCardDiagnostic();
        audit.node("가상 구역 A",null,true);
        audit.node("08~10시",null,true);
        audit.node("읽기용 안내","4",true);
        audit.node(null,"가상 구역 B, 09~11시, 5",true);
        audit.node(null,"11",false);
        audit.node("가상고객 010-0000-0000 시험로 12",null,true);
        audit.node("010-0000-0000","송장 1234-0000-0000",true);
        var report = audit.report("test",true,trace,read,0,0,"묶인 카드 없음");
        check(report.contains("텍스트 · 이름 후보 2 / 예정시간 1 / 수량 0")
                && report.contains("내용 설명 · 이름 후보 1 / 예정시간 1 / 수량 3")
                && report.contains("파서 입력 후보 · 이름 후보 3 / 예정시간 2 / 수량 1")
                && report.contains("비가시 노드 후보 · 이름 후보 0 / 예정시간 0 / 수량 1"),
                "report separates text, ignored descriptions and non-visible nodes");
        check(report.contains("카드 묶기 미통과") && report.contains("읽은 수량 미확인")
                && !report.contains("가상고객") && !report.contains("시험로") && !report.contains("010-")
                && !report.contains("1234-") && !report.contains("가상 구역 A") && !report.contains("09~11시"),
                "report distinguishes parsing failure without revealing any raw strings");
        var known = root(heading,group(0,71,410,149,
                narrowCard("진단 A",4,0,8),narrowCard("진단 B",5,1,106),
                narrowCard("진단 C",1,2,204),narrowCard("진단 D",11,3,302)),filter,kind,sort);
        trace = new DeliveryProgressReader.Trace();
        read = DeliveryProgressReader.read(known,VIEW,trace);
        report = audit.report("test",true,trace,read,read.cards().stream().mapToLong(DeliveryProgressReader.Card::remaining).sum(),
                read.cards().size(),"현재 화면 집계 입력 통과");
        check(report.contains("헤더 형제 카드 · 4개") && report.contains("보이는 4개 구역 · 남은 21건")
                && !report.contains("진단 A"), "visible-only successful card and total counts are independently reported");
    }

    private static void oneTapSweep() {
        String d="d".repeat(64), e="e".repeat(64), f="f".repeat(64), g="1".repeat(64);
        var a = new DeliveryZoneSweep.Entry(A,z(4,null),0);
        var b = new DeliveryZoneSweep.Entry(B,z(5,null),1);
        var c = new DeliveryZoneSweep.Entry(C,z(1,null),2);
        var p = new DeliveryZoneSweep.Entry(d,z(11,null),3);
        var q = new DeliveryZoneSweep.Entry(e,z(5,null),4);
        var r = new DeliveryZoneSweep.Entry(f,z(10,null),5);
        var s = new DeliveryZoneSweep.Entry(g,z(4,null),6);
        var left = sweepFrame(true,false,7,a,b,c,p);
        var middle = sweepFrame(false,false,7,c,p,q,r);
        var right = sweepFrame(false,true,7,p,q,r,s);
        var sweep = new DeliveryZoneSweep();
        check(sweep.accept(middle) == DeliveryZoneSweep.Move.LEFT && sweep.count() == 4,
                "one requested scan seeks the left edge first");
        check(sweep.accept(left) == DeliveryZoneSweep.Move.RIGHT && sweep.count() == 6,
                "the left-edge read keeps already observed zones while full coverage is independently verified");
        check(sweep.accept(middle) == DeliveryZoneSweep.Move.RIGHT && sweep.count() == 6,
                "overlapping cards are counted once");
        check(sweep.accept(right) == DeliveryZoneSweep.Move.LEFT && sweep.result().entire()
                && sweep.result().remaining() == 40 && sweep.result().zones().size() == 7,
                "indexed pages cover both edges and the confirmed total matches independently");
        check(sweep.accept(middle) == DeliveryZoneSweep.Move.NONE && sweep.done(),
                "the original display is restored by scrolling only");
        check(sweep.accept(left) == DeliveryZoneSweep.Move.NONE && sweep.result().remaining() == 40,
                "results are frozen after automatic finish");

        var noChange = new DeliveryZoneSweep();
        noChange.accept(left);
        check(noChange.accept(left) == DeliveryZoneSweep.Move.NONE && noChange.done()
                && !noChange.result().entire() && noChange.result().remaining() == 21,
                "a scroll acknowledgement without new card data cannot pass");
        var missing = new DeliveryZoneSweep();
        missing.accept(sweepFrame(true,false,7,a,b,p));
        missing.accept(right);
        check(missing.result() != null && !missing.result().entire() && missing.result().zones().size() == 6,
                "both edges do not hide an unread middle column");
        var ambiguous = new DeliveryZoneSweep();
        ambiguous.accept(sweepFrame(true,false,-1,a,b,c,p));
        ambiguous.accept(sweepFrame(false,true,-1,p,q,r,s));
        check(!ambiguous.result().entire(), "undocumented column count cannot assert completeness");
        var stopped = new DeliveryZoneSweep();
        stopped.accept(sweepFrame(false,false,7,c,p,q,r));
        stopped.stop();
        check(stopped.done() && stopped.accept(right) == DeliveryZoneSweep.Move.NONE
                && !stopped.result().entire(), "cancellation stops before any further scroll");
        var noCards = new DeliveryZoneSweep();
        check(noCards.accept(sweepFrame(false,false,-1)) == DeliveryZoneSweep.Move.NONE,
                "a loading or unreadable screen never requests scrolling by itself");
        noCards.stop();
        var day = day();
        check(DeliveryProgressText.refreshed(noCards.result(),day,START).compact().equals("구역을 읽지 못했어요 · 다시 확인"),
                "empty sweep is not represented as zero deliveries");
        check(DeliveryProgressText.refreshed(sweep.result(),day,START).compact().equals("남은 40건")
                && DeliveryProgressText.refreshed(noChange.result(),day,START).compact().equals("일부 구역 · 남은 21건")
                && DeliveryProgressText.refreshing(4).compact().equals("구역 확인 중 · 4개 확인"),
                "refresh states distinguish full, partial, failure and active traversal");
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,route(30,30),0);
        stable(watch,day,route(26,30),1);
        day.pause(START+2*M);
        var before = day.metrics(START+4*M,true);
        watch.suspend();
        check(day.refreshRemaining(Map.of(A,z(16,null))) && day.zone(A).remaining() == 16
                && day.paused() && day.metrics(START+4*M,true).equals(before), "sweep updates remaining only");
        stable(watch,day,route(16,30),4);
        check(day.metrics(START+4*M,true).completed() == before.completed()+10,
                "normal same-zone read after sweep records the verified decrease that the aggregate did not record");
        stable(watch,day,route(15,30),5);
        check(day.metrics(START+5*M,true).completed() == before.completed()+11
                && day.metrics(START+5*M,true).workingCompleted() == before.workingCompleted(),
                "a later separately observed completion resumes normal rest accounting");
    }

    private static DeliveryZoneSweep.Frame sweepFrame(boolean left,boolean right,int total,DeliveryZoneSweep.Entry... entries) {
        return new DeliveryZoneSweep.Frame(List.of(entries),left,right,total);
    }

    private static void flatCardBandAndLoading() {
        var heading = text("배달완료",110,28,290,57);
        var filter = text("구분",8,158,54,177);
        var zone = text("구역",8,204,53,228);
        var sort = text("일반정렬 ▼",318,203,398,231);
        var footer = text("지도 문자 사진/서명 스캔 전송",0,722,410,794);
        var names = group(0,78,410,100, text("가상 구역 A",10,80,90,99),
                text("가상 구역 B",107,80,187,99),text("가상 구역 C",207,80,287,99),
                text("가상 구역 D",306,80,386,99),text("오른쪽 잘림",400,80,470,99));
        var times = group(0,105,410,125, text("０８～１０시",12,107,88,124),
                text("08~10시",109,107,185,124),text("08~10시",209,107,285,124),
                text("09~11시",308,107,384,124));
        var counts = group(0,128,410,151, text("4",29,130,71,148),
                text("5",127,130,169,148),text("1",226,130,268,148),text("11",323,130,369,148));
        var loading = DeliveryProgressReader.read(root(heading,names,times,filter,zone,sort,
                text("로딩",170,387,240,410),footer),VIEW);
        check(loading.cards().isEmpty() && loading.headerBottom() >= 228,
                "loading yields no accepted quantity but keeps delivery header");
        var ready = root(heading,names,times,counts,filter,zone,sort,
                text("가상 배송 목록",0,250,410,680),footer);
        var parsed = DeliveryProgressReader.read(ready,VIEW);
        check(parsed.cards().stream().map(DeliveryProgressReader.Card::name).toList()
                .equals(List.of("가상 구역 A","가상 구역 B","가상 구역 C","가상 구역 D")),
                "colocated card fields are read out of flat, row-grouped nodes");
        check(parsed.cards().stream().map(DeliveryProgressReader.Card::schedule).toList()
                .equals(List.of("8시~10시","8시~10시","8시~10시","9시~11시"))
                && parsed.cards().stream().map(DeliveryProgressReader.Card::remaining).toList().equals(List.of(4,5,1,11)),
                "each spatial name gets only its own time and count");
        check(!parsed.allZones() && parsed.headerBottom() == 231 && parsed.controlsTop() == 722,
                "visible cards do not claim unseen zones or change the protected overlay limits");
        check(DeliveryProgressReader.read(root(names,times,counts,filter,zone,sort,footer),VIEW).cards().isEmpty(),
                "no spatial extraction on a screen without the delivery heading");
        var ambiguous = group(0,128,410,151,text("4",29,130,71,148),text("44",32,132,72,149),
                text("5",127,130,169,148),text("1",226,130,268,148),text("11",323,130,369,148));
        var isolated = DeliveryProgressReader.read(root(heading,names,times,ambiguous,filter,zone,sort,footer),VIEW);
        check(isolated.cards().stream().map(DeliveryProgressReader.Card::remaining).toList().equals(List.of(5,1,11)),
                "competing quantities exclude only their column");
        var day = day();
        var watch = new DeliveryProgress.Watch();
        watch.observe(day,sample(false,Map.of()),START,1);
        var fresh = sample(false,Map.of(A,z(4,null),B,z(5,null),C,z(1,null),"d".repeat(64),z(11,null)));
        check(!watch.observe(day,fresh,START+1,2).stable(), "first frame does not persist a change");
        var immediate = DeliveryProgressText.checking(day,fresh,START+1);
        check(immediate.compact().equals("확인 21건")
                && immediate.details().equals(List.of("확인된 4개 구역 · 남은 21건","배송 속도 · 측정 전","예상 마감 · 측정 전"))
                && !day.hasFirstDelivery(), "first readable snapshot replaces loading before the first delivery");
        var result = watch.observe(day,fresh,START+1,403);
        var confirmed = DeliveryProgressText.banner(day,result.sample(),day.zone(B),"가상 구역 B","8시~10시",START+1);
        check(result.stable() && confirmed.compact().equals("확인 21건")
                && confirmed.zoneLine().equals("가상 구역 B · 남은 5건") && confirmed.schedule().equals("8시~10시")
                && day.metrics(START+1,true).completed() == 0,
                "fresh nodes after loading reach the banner without inventing a completion");
        check(DeliveryProgressText.checking(day,sample(true,Map.of(A,z(4,null))),START+2).compact().equals("남은 4건"),
                "count coverage does not depend on the initial daily total");
    }

    private static DeliveryProgressReader.Node group(int a,int b,int c,int d,DeliveryProgressReader.Node... children) {
        return new DeliveryProgressReader.Node("",box(a,b,c,d),false,false,-1,-1,List.of(children));
    }

    private static void crowdedDeliveryScreen() {
        var route = box(0,0,410,800);
        check(!DeliveryProgressPlacement.isForegroundCover(route,route,false,false),
                "full-size inactive system window does not hide the delivery banner");
        check(DeliveryProgressPlacement.isForegroundCover(route,box(0,0,410,600),false,true)
                && DeliveryProgressPlacement.isForegroundCover(route,box(0,0,410,600),true,false),
                "a focused or active notification shade still hides the banner");
        check(!DeliveryProgressPlacement.isForegroundCover(route,box(0,0,410,25),true,true),
                "a small active status bar does not hide the banner");
        var cards = new DeliveryProgressReader.Node("",box(0,72,410,151),false,true,6,-1,List.of(
                narrowCard("가상 구역 A",4,0,8), narrowCard("가상 구역 B",5,1,106),
                narrowCard("가상 구역 C",1,2,204), narrowCard("가상 구역 D",11,3,302),
                text("다음",404,85,414,101)));
        var kind = text("구분",8,158,54,177);
        var zone = text("구역",8,204,53,228);
        var sort = text("일반정렬 ▼",318,203,398,231);
        var row = text("가상 배송 목록",0,244,400,680);
        var headerOnly = DeliveryProgressReader.read(root(cards,kind,zone,sort,row), VIEW);
        check(headerOnly.cards().size() == 4 && !headerOnly.allZones()
                && headerOnly.cards().stream().mapToInt(DeliveryProgressReader.Card::remaining).sum() == 21,
                "four readable cards and clipped fifth remain a partial scope");
        check(headerOnly.headerBottom() == 231 && headerOnly.controlsTop() == -1,
                "footer not named in the tree is not manufactured");
        int bottom = DeliveryProgressPlacement.compactFallbackBottom(VIEW,headerOnly.headerBottom());
        var safe = DeliveryProgressPlacement.safe(VIEW,headerOnly.headerBottom(),bottom,6);
        check(DeliveryProgressPlacement.place(safe,146,48,null,null).equals(box(258,237,404,285))
                && safe.bottom() < 420, "compact fallback stays below cards and away from the footer");
        check(DeliveryProgressPlacement.compactFallbackBottom(VIEW,420) == -1
                && DeliveryProgressPlacement.compactFallbackBottom(VIEW,-1) == -1,
                "no compact fallback without a protected middle gap and verified header");
        var merged = text("지도 문자 사진/서명 스캔 전송",0,722,410,794);
        check(DeliveryProgressReader.read(root(cards,kind,zone,sort,row,merged), VIEW).controlsTop() == 722,
                "merged footer accessibility description protects the buttons and allows expansion");
        var missingCards = DeliveryProgressReader.read(root(kind,zone,sort,row), VIEW);
        check(missingCards.cards().isEmpty() && missingCards.headerBottom() == 231
                && DeliveryProgressText.unreadable(false).compact().equals("확인 대기")
                && DeliveryProgressText.unreadable(false).gauge() == null,
                "known delivery header with unreadable quantities yields a status-only banner");
        check(DeliveryProgressReader.read(root(zone,row), VIEW).headerBottom() == -1,
                "an unrelated zone label is not proof of a delivery header");
    }

    private static DeliveryProgressReader.Node narrowCard(String name,int remaining,int column,int x) {
        return new DeliveryProgressReader.Node("",box(x,75,x+90,148),column==0,false,-1,column,List.of(
                text(name,x+2,80,x+86,99),text("08~10시",x+2,107,x+86,125),
                text(Integer.toString(remaining),x+2,130,x+86,145)));
    }

    private static void briefWindowTransitions() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var banner = new DeliveryProgressPlacement.Expansion();
        stable(watch,day,route(30,30),0);
        stable(watch,day,route(26,30),1);
        var first = day.metrics(START+M,true).first();
        check(first == START+M && day.zone(A).remaining() == 26, "route already in progress");
        int remaining = 26;
        int minute = 2;
        for (String surface : List.of("home", "KakaoTalk", "notification shade")) {
            banner.toggle();
            check(banner.shownExpanded(), "expanded before " + surface);
            String saved = day.json().toString();
            var before = day.metrics(START+minute*M,true);
            watch.suspend();
            banner.leaveScreen();
            check(saved.equals(day.json().toString()) && day.zone(A).remaining() == remaining
                    && !day.paused() && !banner.shownExpanded(), "hide changes only observation and presentation: " + surface);

            long back = START + (minute+1)*M;
            var visible = route(remaining-1,30);
            var transientReturn = watch.observe(day,visible,back,back);
            check(!transientReturn.stable() && day.zone(A).remaining() == remaining
                    && DeliveryProgressText.checking(day,visible,back).compact().equals("마지막 확인 " + remaining + "건"),
                    "retains confirmed remaining while return sample settles: " + surface);
            var accepted = watch.observe(day,visible,back,back+400);
            var after = day.metrics(back,true);
            remaining--;
            check(accepted.stable() && day.zone(A).remaining() == remaining && !banner.shownExpanded()
                    && after.first() == first && after.last() == back && after.completed() == before.completed()+1,
                    "stable return to the same zone updates the existing session once: " + surface);
            check(after.breakMs() == 0 && after.workMs()-before.workMs() == M,
                    "elapsed time away is not a manual break: " + surface);
            minute += 2;
        }
        stable(watch,day,route(--remaining,30),minute);
        check(day.metrics(START+minute*M,true).completed() == 8 && day.metrics(START+minute*M,true).first() == first,
                "only the next observed decrease is added");

        long pause = START + (++minute)*M;
        check(day.pause(pause), "explicit pause starts the break");
        watch.suspend();
        banner.leaveScreen();
        var restored = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        stable(watch,restored,route(--remaining,30),minute+2);
        var resting = restored.metrics(pause+2*M,true);
        check(restored.paused() && resting.breakMs() == 2*M && resting.completed() == 9
                && resting.first() == first && restored.zone(A).remaining() == remaining, "manual pause and counters survive leaving and restoring");
        stable(watch,restored,route(--remaining,30),minute+3);
        var pausedDelivery = restored.metrics(pause+3*M,true);
        check(pausedDelivery.completed() == 10 && pausedDelivery.workingCompleted() == 8
                && pausedDelivery.breakMs() == 3*M, "confirmed completions during explicit rest still exclude speed");
        check(restored.resume(pause+4*M) && restored.metrics(pause+5*M,true).breakMs() == 4*M,
                "only explicit resume closes the manual break");

        check(DeliveryProgressPlacement.coversDelivery(VIEW,box(0,20,410,800)), "full launcher or chat covers the route");
        check(DeliveryProgressPlacement.coversDelivery(VIEW,box(0,0,410,610)), "expanded notification shade covers route despite old root");
        check(!DeliveryProgressPlacement.coversDelivery(VIEW,box(0,0,410,55))
                && !DeliveryProgressPlacement.coversDelivery(VIEW,box(250,355,409,490)),
                "status strip and small floating panel do not cover the route");
    }

    private static void extraction() {
        var c1 = card("가상 2단지(1)", "12~14시", "1", true, 0, 15);
        var c2 = card("가상 2단지(2)", "13~15시", "24", false, 1, 145);
        var c3 = card("가상 2단지(3)", "14~16시", "26", false, 2, 275);
        var footer1 = text("사진/서명", 8,730,132,784);
        var footer2 = text("스캔", 145,729,266,783);
        var footer3 = text("전송 99건", 280,734,400,784);
        var read = DeliveryProgressReader.read(root(strip(5,c1,c2,c3), text("37건",60,345,210,380),
                footer1, footer2, footer3), VIEW);
        check(read.cards().size() == 3 && !read.allZones(), "three of five visible");
        check(read.cards().stream().mapToInt(DeliveryProgressReader.Card::remaining).sum() == 51, "only header cards count");
        var first = read.cards().get(0);
        check(first.name().equals("가상 2단지(1)") && first.schedule().equals("12시~14시")
                && first.selected() && !read.cards().get(1).selected(), "name, schedule and selected flag");
        check(first.initial() == null, "one remaining does not establish an initial of 26");
        check(read.headerBottom() == 196 && read.controlsTop() == 729, "protected regions");
        var anonymousStrip = new DeliveryProgressReader.Node("", box(5,110,398,208), false,false,-1,-1,List.of(c1,c2,c3));
        var matchingHeader = root(anonymousStrip,text("구분",10,215,65,237),text("전체",75,215,155,241),
                text("구역",10,259,60,287),text("2026.11.19",160,262,252,288),text("일반정렬 ▼",308,254,395,293),
                text("수동",12,401,90,443),footer1,footer2,footer3);
        var visuallyAligned = DeliveryProgressReader.read(matchingHeader, VIEW);
        check(visuallyAligned.cards().size() == 3 && !visuallyAligned.allZones(), "same-row cards with verified controls are only partial");
        check(visuallyAligned.headerBottom() == 293 && visuallyAligned.controlsTop() == 729, "filter, date, sort rows protected, list excluded");
        var iconsAndLabels = new DeliveryProgressReader.Node("", box(3,708,407,787), false,false,-1,-1,List.of(
                text("사진/서명",20,763,133,780),text("스캔",154,763,260,780),text("전송",286,763,398,780)));
        check(DeliveryProgressReader.read(root(strip(3,c1,c2,c3),iconsAndLabels), VIEW).controlsTop() == 708,
                "drag protects the full icon toolbar, not just its captions");
        check(DeliveryProgressReader.read(root(strip(3,c1,c2,c3), footer1,footer2), VIEW).allZones(), "all distinct indexed columns");
        var duplicateIndex = card("가상 2단지(3)", "14~16시", "26건", false, 1, 275);
        check(!DeliveryProgressReader.read(root(strip(3,c1,c2,duplicateIndex)), VIEW).allZones(), "duplicate index is partial");
        check(DeliveryProgressReader.read(root(c1,c2,c3,footer1,footer2,footer3), VIEW).cards().isEmpty(),
                "matching content outside the card strip ignored");
        var merged = new DeliveryProgressReader.Node("가상 4단지(1) / 12~14시 / 초기 26건 / 1",
                box(15,113,127,196), true,false,-1,0,List.of());
        var one = DeliveryProgressReader.read(root(strip(1,merged),footer1), VIEW);
        check(one.cards().get(0).initial() == 26, "explicit initial from merged card");
        var parentDescription = new DeliveryProgressReader.Node("가상 구역 X, 08~10시, 4",
                box(15,113,127,196),true,false,-1,0,List.of(text("아이콘",20,118,40,137)));
        var parentCard = DeliveryProgressReader.read(root(strip(1,parentDescription),footer1),VIEW).cards().get(0);
        check(parentCard.name().equals("가상 구역 X") && parentCard.schedule().equals("8시~10시")
                && parentCard.remaining() == 4, "comma-separated parent descriptions can supply all card fields");
        check(one.controlsTop() < 0, "unidentified footer does not establish a verified boundary");
        check(!DeliveryProgressReader.read(root(text("전송 완료",5,300,150,350)), VIEW).explicitZero(), "send not final proof");
        check(DeliveryProgressReader.read(root(text("금일 전체 배송 완료 · 남은 0건",5,208,250,242)), VIEW).explicitZero(),
                "strict final proof");
        check(DeliveryProgressReader.reconciliation(root(text("출발확정 120건",10,50,155,80),
                text("120건 전송 완료",10,85,155,105))).departed() == null, "scan and send badges don't establish departures");
        check(DeliveryProgressReader.reconciliation(root(text("금일 배송출발 전송 누계 120건",10,50,250,80))).departed() == null,
                "a day-total phrase outside a dedicated report does not prove transmission");
        var e = DeliveryProgressReader.reconciliation(root(text("배송출발 전송 결과",10,25,240,45),
                text("금일 배송출발 전송 누계 120건",10,50,250,80),
                text("금일 건별 확인 · 배송출발 미전송 상태로 완료 2건",12,100,300,135)));
        check(e.departed() == 120 && e.matchedWithoutDeparture() == 2, "strict day-total and verified item aggregate");
    }

    private static DeliveryProgressText.ZoneRow bannerRow(String key,int remaining,boolean lastKnown,Integer total,
                                                         long completed,boolean done,boolean driver) {
        return new DeliveryProgressText.ZoneRow(key,key,remaining,false,lastKnown,false,driver,false,false,total,completed,
                done,0,false);
    }

    private static void bannerRowsLeadWithTheCurrentZone() {
        var finished = bannerRow("a",0,false,33,33,true,false);
        var untouched = bannerRow("b",27,false,27,0,false,false);
        var started = bannerRow("c",10,false,12,2,false,false);
        var later = bannerRow("d",36,true,36,0,false,false);
        var rows = java.util.List.of(finished,untouched,started,later);
        check("c".equals(DeliveryProgressText.currentZone(rows))
                && DeliveryProgressText.bannerRows(rows).equals(java.util.List.of(started,untouched,later,finished)),
                "banner puts the started zone first, the zones left next and finished zones last");
        var fresh = java.util.List.of(finished,untouched,later);
        check("b".equals(DeliveryProgressText.currentZone(fresh))
                && DeliveryProgressText.bannerRows(fresh).equals(java.util.List.of(untouched,later,finished)),
                "before any delivery the first zone left in card order is current");
        check(DeliveryProgressText.currentZone(java.util.List.of(finished)) == null, "no current zone once all are finished");
        var vanished = bannerRow("g",1,true,33,32,false,false);
        check("b".equals(DeliveryProgressText.currentZone(java.util.List.of(vanished,untouched,later))),
                "a started zone whose last card left the screen does not stay current");
        check(untouched.rowStatus().equals("남은 27건 · 0 / 27건 완료")
                && started.rowStatus().equals("남은 10건 · 2 / 12건 완료")
                && !started.rowStatus().contains("마지막 확인")
                && finished.rowStatus().equals("완료 · 33 / 33건 완료")
                && bannerRow("e",0,false,36,36,false,true).rowStatus().equals("완료 · 36 / 36건 완료 · 기사 확인")
                && bannerRow("f",8,true,null,0,false,false).rowStatus().equals("남은 8건"),
                "banner rows lead with what is left and leave 마지막 확인 to dimming");
    }

    /** Reads stop while the list sits still: the reading kept when the screen is left links the photo that follows. */
    private static void lastStillReadingLinksAPhotoOpenedLater() {
        var server = new DeliveryProgress.ServerDeliveryWatch();
        var before = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(1,33),B,z(27,27)),A,false);
        var after = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(27,27)),B,true);
        server.observe(before,1_000);
        var stale = new DeliveryProgress.PhotoCompletionWatch();
        stale.remember(server.settledFrame(1_000),1_000);
        check(!stale.photoOpened(61_000),"a reading taken a minute before the photo is not linked by itself");
        server.observe(before,1_400);
        // The photo dialog opening over the list yields one partial frame just before the screen is left.
        server.observe(new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(27,27)),null,false),60_700);
        check(server.settledFrame(60_800) == null,"the partial frame is too new to be stable by itself");
        var photo = new DeliveryProgress.PhotoCompletionWatch();
        var kept = server.lastSettled();
        photo.remember(kept,60_800);
        check(kept != null && photo.photoOpened(61_000),"the last still reading, handed over as the screen is left, links the photo");
        check(photo.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,70_000),"the server notice on the photo screen joins it");
        photo.observe(after,72_000);
        photo.observe(after,72_400);
        var delivered = photo.observe(after,72_800);
        check(delivered != null && delivered.key().equals(A) && delivered.before() == 1,
                "the vanished last card is confirmed once from the photo, notice and return");
        var changed = new DeliveryProgress.ServerDeliveryWatch();
        changed.observe(before,1_000);
        changed.observe(before,1_400);
        changed.observe(new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(1,33),B,z(26,27)),A,false),60_700);
        check(changed.lastSettled() == null,"a frame with a different count drops the kept reading");

        // Field 12-18: three whole cards, no selection. After the send the list showed briefly,
        // then another app came forward; the last card's vanish was never linked.
        var row = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(1,null),B,z(26,null),C,z(30,null)),null,true);
        var rest = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(26,null),C,z(30,null)),null,true);
        var away = new DeliveryProgress.PhotoCompletionWatch();
        away.remember(row,1_000);
        check(away.photoOpened(1_200) && away.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000),
                "the whole-row baseline and the receipt are linked");
        check(away.observe(rest,21_000) == null && away.returnStatus().contains("앞 3구역(전체 줄) → 지금 2구역(전체 줄)"),
                "a single return frame proves nothing and its status holds counts only");
        away.left(21_300);
        check(away.awaitingReturn(200_000),"another app between the send and the list keeps the receipt");
        away.observe(rest,320_000);
        away.observe(rest,320_400);
        var late = away.observe(rest,320_800);
        check(late != null && late.key().equals(A) && late.before() == 1 && late.remaining() == 0,
                "the vanished last card is confirmed once the list is seen again");
        // Field 12-19: the returned list was read still once with the last card gone, then left.
        var brief = new DeliveryProgress.PhotoCompletionWatch();
        brief.remember(row,1_000);
        brief.photoOpened(1_200);
        brief.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000);
        check(brief.observe(rest,21_000) == null && brief.observe(rest,21_200) == null,
                "a vanished card seen for less than the stable time counts nothing");
        check(brief.observe(rest,21_400) == null && brief.returnStatus().contains("전송과 카드 변화 연결 · 새 판독 대기"),
                "the still list ties the card to the receipt but is read once more before counting");
        brief.left(21_500);
        check(brief.awaitingReturn(300_000),"leaving before that last reading keeps the receipt");
        brief.observe(rest,300_000);
        brief.observe(rest,300_500);
        var kept2 = brief.observe(rest,301_000);
        check(kept2 != null && kept2.key().equals(A) && kept2.before() == 1 && kept2.remaining() == 0,
                "the card is counted once on the next visit");
        // The front of a longer list needs the longer settle: leaving before it keeps the receipt.
        var longRow = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(1,null),B,z(26,null),C,z(30,null)),A,false,true,
                new DeliveryProgress.ServerDeliveryWatch.RowFront(java.util.List.of(A,B,C),true,false,java.util.Set.of(A,B,C)));
        var longRest = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(B,z(26,null),C,z(30,null)),B,false,true,
                new DeliveryProgress.ServerDeliveryWatch.RowFront(java.util.List.of(B,C),true,false,java.util.Set.of(A,B,C)));
        var unsettled = new DeliveryProgress.PhotoCompletionWatch();
        unsettled.remember(longRow,1_000);
        unsettled.photoOpened(1_200);
        unsettled.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000);
        unsettled.observe(longRest,21_000);
        check(unsettled.observe(longRest,21_400) == null && unsettled.returnStatus().contains("전송과 카드 변화 연결"),
                "a front card gone is linked but not settled yet");
        unsettled.left(21_500);
        check(unsettled.awaitingReturn(60_000),"leaving the list keeps a vanished card already tied to its receipt");
        unsettled.observe(longRest,60_000);
        check(unsettled.observe(longRest,60_400) == null,"the next visit is judged afresh");
        var next = unsettled.observe(longRest,61_700);
        check(next != null && next.key().equals(A) && next.before() == 1,"the kept vanish is counted on the next visit");
        var handover = new DeliveryProgress.PhotoCompletionWatch();
        handover.remember(longRow,1_000);
        handover.photoOpened(1_200);
        handover.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000);
        handover.observe(longRest,21_000);
        handover.observe(longRest,21_400);
        handover.left(21_500);
        handover.remember(longRest,21_500);
        check(handover.photoOpened(21_700) && handover.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,30_000),
                "the next parcel's photo still links to the newer list");
        var expired = new DeliveryProgress.PhotoCompletionWatch();
        expired.remember(row,1_000);
        expired.photoOpened(1_200);
        expired.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000);
        check(!expired.awaitingReturn(20_000+DeliveryProgress.PhotoCompletionWatch.RECEIPT_MS+1),
                "the kept receipt still expires");
        var twice = new DeliveryProgress.PhotoCompletionWatch();
        twice.remember(row,1_000);
        twice.photoOpened(1_200);
        twice.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000);
        check(!twice.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,40_000) && !twice.active(40_000)
                && twice.observe(rest,41_000) == null && twice.observe(rest,41_400) == null && twice.observe(rest,41_800) == null,
                "a second receipt before the list is seen leaves two deliveries on one baseline and counts nothing");
        var decreased = new DeliveryProgress.ServerDeliveryWatch.Frame(Map.of(A,z(1,null),B,z(25,null),C,z(30,null)),null,true);
        var ordinary = new DeliveryProgress.PhotoCompletionWatch();
        ordinary.remember(row,1_000);
        ordinary.photoOpened(1_200);
        ordinary.received(DeliveryProgress.ServerDeliveryWatch.Notice.SENT,20_000);
        ordinary.observe(decreased,21_000);
        ordinary.observe(decreased,21_400);
        check(ordinary.observe(decreased,21_800) == null,"an ordinary decrease is left to the visible watch");
        ordinary.left(22_000);
        ordinary.remember(decreased,22_000);
        check(!ordinary.active(22_000) && ordinary.photoOpened(22_100),
                "a list that already changed releases the receipt so the next photo links to a new baseline");
    }

    private static void tracking() {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        var base = full(26,26);
        check(!watch.observe(day, base, START, 1).stable(), "one observation ignored");
        check(watch.observe(day, base, START,401).stable() && !day.partial() && day.scope(base).entire(), "full initial scope is known");
        check(day.metrics(START+M,true).first() == 0, "viewing and checking aren't completions");
        check(!watch.observe(day,full(21,26),START+M,600).stable() && day.metrics(START+M,true).completed() == 0,
                "transient decrease is not counted");
        watch.observe(day,base,START+M,800);
        check(day.metrics(START+M,true).completed() == 0, "transient change reverted");
        stable(watch,day,full(21,26),2);
        check(day.metrics(START+2*M,true).completed() == 5 && day.metrics(START+2*M,true).first() == START+2*M, "first confirmed batch of 5");
        stable(watch,day,full(21,26),3);
        check(day.metrics(START+3*M,true).completed() == 5, "same observation not counted twice");
        var subset = sample(false,Map.of(B,z(24,24),C,z(26,26)));
        stable(watch,day,subset,4);
        check(!day.scope(subset).entire() && day.scope(subset).remaining() == 50 && day.metrics(START+4*M,true).completed() == 5, "scroll and zone changes don't complete hidden cards");
        stable(watch,day,full(19,26),5);
        check(day.metrics(START+5*M,true).completed() == 7, "same zone's stable smaller count is confirmed after reentry");
        stable(watch,day,full(17,26),6);
        check(day.metrics(START+6*M,true).completed() == 9, "continues after stable return");
        watch.suspend();
        stable(watch,day,full(16,26),8);
        check(day.metrics(START+8*M,true).completed() == 10, "same stable zone after another screen departure continues the ledger");
        var middle = day();
        var current = sample(false,Map.of(A,z(1,null),B,z(24,null),C,z(26,null)));
        stable(new DeliveryProgress.Watch(),middle,current,0);
        var view = DeliveryProgressText.banner(middle,current,middle.zone(A),"가상 2단지(1)","12시~14시",START);
        check(middle.partial() && view.compact().equals("확인 51건") && view.gauge() == null
                && view.zoneProgress() == null && view.progressLabel().isEmpty()
                && view.details().contains("확인된 3개 구역 · 남은 51건"), "mid-route scope, no invented progress");
        check(view.details().contains("배송 속도 · 측정 전") && view.details().contains("예상 마감 · 측정 전"), "unmeasured speed and ETA");
    }

    private static void deliveryEndsAForgottenPause() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,route(30,30),0);
        stable(watch,day,route(29,30),2);
        check(!day.resumeAfterDelivery(),"nothing to resume without a pause");
        check(day.pause(START+5*M) && !day.resumeAfterDelivery() && day.paused(),"a delivery before the pause does not end it");
        stable(watch,day,route(28,30),6);
        check(!day.resumeAfterDelivery() && day.paused(),"a parcel confirmed right after pausing was sent before it");
        stable(watch,day,route(28,30),15);
        check(!day.resumeAfterDelivery() && day.paused(),"looking at the list without a delivery keeps the pause");
        stable(watch,day,route(26,30),20);
        check(day.resumeAfterDelivery() && !day.paused() && !day.resumeAfterDelivery(),"a seen delivery ends the pause once");
        var saved = DeliveryProgress.Day.read(day.date,new JSONObject(day.json().toString()));
        stable(watch,saved,route(24,30),22);
        var metric = saved.metrics(START+22*M,true);
        check(!saved.paused() && metric.completed() == 6 && metric.workingCompleted() == 3
                && metric.breakMs() == 15*M && metric.workMs() == 5*M,"the break ends at that delivery and the speed goes on from there");

        for (boolean server : new boolean[]{true,false}) {
            var last = day();
            last.refreshRemaining(Map.of(A,z(1,null),B,z(9,null)));
            last.rememberNames(Map.of(A,"가상 구역 A",B,"가상 구역 B"));
            last.pause(START+M);
            check(server ? last.confirmServerFinal(A,1,START+10*M) : last.confirmLast(A,START+10*M),"last parcel recorded");
            check(last.resumeAfterDelivery() == server && last.paused() != server,
                    "the server's confirmation ends a pause, the driver's late confirmation does not");
        }
        var cancelled = day();
        cancelled.refreshRemaining(Map.of(A,z(3,null),B,z(9,null)));
        cancelled.pause(START+M);
        cancelled.cancelScans(A,3,2,START+10*M);
        check(!cancelled.resumeAfterDelivery() && cancelled.paused(),"a cancelled scan is not a delivery");
    }

    private static void pauseAndHistory() throws Exception {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,route(30,30),0);
        stable(watch,day,route(29,30),2);
        check(day.pause(START+5*M), "manual pause");
        var resting = route(26,30);
        stable(watch,day,resting,6);
        var view = DeliveryProgressText.banner(day,resting,day.zone(A),"가상 구역","12시~14시",START+8*M);
        check(view.compact().equals("일시정지 · 남은 26건") && view.details().stream().noneMatch(s -> s.contains("마감")), "pause hides ETA");
        var before = day.metrics(START+8*M,true);
        check(before.completed() == 4 && before.workingCompleted() == 1
                && before.workMs() == 3*M && before.breakMs() == 3*M, "rest counts excluded from speed numerator and time");
        check(day.recent(START+8*M) == 4 && day.recent(START+70*M) == 0, "recent 60 minutes is independent");
        String json = day.json().toString();
        check(!json.contains("가상") && !json.contains("주소") && !json.contains("전화"), "numeric records and opaque keys only");
        var restored = DeliveryProgress.Day.read(day.date,new JSONObject(json));
        check(restored.paused() && restored.metrics(START+8*M,true).equals(before), "restart keeps pause and ledger");
        check(restored.resume(START+10*M), "resume closes rest interval");
        var after = new DeliveryProgress.Watch();
        stable(after,restored,resting,10);
        var resumed = route(24,30);
        stable(after,restored,resumed,12);
        var metrics = restored.metrics(START+12*M,true);
        check(metrics.completed() == 6 && metrics.workingCompleted() == 3 && metrics.workMs() == 5*M
                && metrics.breakMs() == 5*M && Math.abs(metrics.rate()-36) < .001, "resume rate");
        check(restored.eta(resumed,START+12*M) == START+52*M, "resume ETA");
        long previousDay = START - 24 * 60 * M;
        var other = new DeliveryProgress.Day(DeliveryProgress.date(previousDay));
        watch = new DeliveryProgress.Watch();
        stableAt(watch,other,route(100,100),previousDay);
        stableAt(watch,other,route(99,100),previousDay+2*M);
        stableAt(watch,other,route(90,100),previousDay+22*M);
        var period = DeliveryProgress.aggregate(List.of(restored,other),START+22*M);
        check(period.completed() == 16 && period.workingCompleted() == 13 && period.workMs() == 35*M
                && Math.abs(period.rate()-13*60.0/35) < .001, "period rates weighted by measured working time");
        check(DeliveryProgress.firstOfWeek(day.date).getDayOfWeek() == java.time.DayOfWeek.MONDAY, "weekly range");
    }

    private static void reconciliation() {
        var day = day();
        var watch = new DeliveryProgress.Watch();
        day.offerInitialSweep(new DeliveryZoneSweep.Result(Map.of(A,z(120,null)),true),START);
        stable(watch,day,route(122,122),0);
        day.reconcile(120,null);
        stable(watch,day,route(1,122),5);
        check(day.comparison().difference() == null, "no discrepancy during open deliveries");
        stable(watch,day,sample(false,Map.of()),6);
        check(!day.finished() && day.comparison().completed() == 121, "vanished last card isn't itself zero");
        stable(watch,day,route(1,122),7);
        stable(watch,day,route(0,122),8);
        check(day.finished() && day.comparison().completed() == 122 && day.comparison().difference() == 2, "verified final zero counts one");
        check(DeliveryProgressText.comparison(day).equals(List.of("배송출발 120건 · 최초 집계 기준 · 배송완료 122건 · 차이 +2건",
                "수량 차이 2건 · 원인 미확인")), "comparison without invented cause");
        day.reconcile(null,2);
        check(DeliveryProgressText.comparison(day).contains("배송출발 미전송 상태로 완료 2건"), "separate confirmed cause");
        check(day.metrics(START+9*M,false).workingCompleted() == 122, "comparison never changes delivery rate");
        var notRead = day();
        watch = new DeliveryProgress.Watch();
        stable(watch,notRead,route(1,1),0);
        stable(watch,notRead,route(0,1),1);
        check(notRead.finished() && notRead.comparison().departed() == null
                && DeliveryProgressText.comparison(notRead).get(0).startsWith("출발 건수 확인 불가"), "missing departure remains unknown");
        var afterLeave = day();
        stable(watch = new DeliveryProgress.Watch(),afterLeave,route(1,1),0);
        watch.suspend();
        stable(watch,afterLeave,new DeliveryProgress.Sample(Map.of(),false,true),1);
        check(!afterLeave.finished() && afterLeave.comparison().completed() == 0, "final proof cannot fill a disconnected reading gap");
    }

    private static void preview(String[] args) throws Exception {
        var safe = DeliveryProgressPlacement.safe(VIEW,196,729,6);
        check(DeliveryProgressPlacement.place(safe,146,48,null,null).equals(box(258,202,404,250)), "collapsed default at upper right");
        check(DeliveryProgressPlacement.place(safe,326,230,null,null).equals(box(78,202,404,432)), "expanded stays clear of controls");
        check(DeliveryProgressPlacement.place(safe,146,48,-500,900).equals(box(6,675,152,723)), "drag is clamped to the protected gap");
        check(DeliveryProgressPlacement.place(DeliveryProgressPlacement.safe(VIEW,702,729,6),146,48,null,null) == null, "hide if no safe gap");
        var day = day();
        var watch = new DeliveryProgress.Watch();
        stable(watch,day,sample(false,Map.of(A,z(26,26),B,z(24,null),C,z(26,null))),0);
        stable(watch,day,sample(false,Map.of(A,z(21,26),B,z(24,null),C,z(26,null))),5);
        var latest = sample(false,Map.of(A,z(1,26),B,z(24,null),C,z(26,null)));
        stable(watch,day,latest,44);
        var text = DeliveryProgressText.banner(day,latest,day.zone(A),"가상 2단지(1)","12시~14시",START+55*M);
        check(text.zoneLine().equals("가상 2단지(1) · 남은 1건") && text.progressLabel().equals("25 / 26건 완료 · 96%")
                && Math.abs(text.zoneProgress() - 25.0/26) < .0001, "confirmed zone gets the expanded progress bar");
        if (args.length == 0) return;
        Files.writeString(Path.of(args[0]), new JSONObject().put("compact",text.compact())
                .put("details",text.details()).put("gauge",text.gauge()).put("zoneLine",text.zoneLine())
                .put("schedule",text.schedule()).put("progressLabel",text.progressLabel()).put("zoneProgress",text.zoneProgress()).toString());
    }

    private static DeliveryProgress.Day day() { return new DeliveryProgress.Day(DeliveryProgress.date(START)); }
    private static DeliveryProgress.Zone z(int left,Integer initial) { return new DeliveryProgress.Zone(left,initial); }
    private static DeliveryProgress.Sample route(int left,int initial) { return sample(true,Map.of(A,z(left,initial))); }
    private static DeliveryProgress.Sample full(int left,int initial) { return sample(true,Map.of(A,z(left,initial),B,z(24,24),C,z(26,26))); }
    private static DeliveryProgress.Sample sample(boolean all,Map<String,DeliveryProgress.Zone> zones) {
        return new DeliveryProgress.Sample(zones,all,false);
    }
    private static void stable(DeliveryProgress.Watch watch,DeliveryProgress.Day day,DeliveryProgress.Sample sample,long minutes) {
        stableAt(watch,day,sample,START+minutes*M);
    }
    private static void stableAt(DeliveryProgress.Watch watch,DeliveryProgress.Day day,DeliveryProgress.Sample sample,long now) {
        watch.observe(day,sample,now,now);
        watch.observe(day,sample,now,now+400);
    }

    private static void numberNames() {
        var digits = card("101", "12~14시", "7", false, 0, 15);
        var timeLike = card("1-2", "13~15시", "24", false, 1, 145);
        var mixed = card("3-1(2)", "14~16시", "26건", false, 2, 275);
        var read = DeliveryProgressReader.read(root(strip(3,digits,timeLike,mixed),
                text("사진/서명",8,730,132,784)), VIEW);
        check(read.cards().stream().map(DeliveryProgressReader.Card::name).toList().equals(List.of("101","1-2","3-1(2)")),
                "zones named only with digits are read from the card's name position");
        check(read.cards().stream().map(DeliveryProgressReader.Card::schedule).toList()
                        .equals(List.of("12시~14시","13시~15시","14시~16시"))
                && read.cards().stream().map(DeliveryProgressReader.Card::remaining).toList().equals(List.of(7,24,26)),
                "a digit-only name never becomes the card's time or count");
        var named = card("가상 2단지(1)", "12~14시", "7", false, 0, 15);
        check(DeliveryProgressReader.read(root(strip(1,named),text("사진/서명",8,730,132,784)),VIEW).cards().get(0).name()
                .equals("가상 2단지(1)"), "ordinary names are unchanged");
        var countFirst = new DeliveryProgressReader.Node("",box(15,113,127,196),false,false,-1,0,
                List.of(text("101",18,118,125,138),text("7",18,142,119,160),text("12~14시",18,165,115,190)));
        check(DeliveryProgressReader.read(root(strip(1,countFirst),text("사진/서명",8,730,132,784)),VIEW).cards().isEmpty(),
                "a digit-only name needs the time before the count");
        var merged = new DeliveryProgressReader.Node("101 12~14시 7",box(15,113,127,196),false,false,-1,0,List.of());
        var one = DeliveryProgressReader.read(root(strip(1,merged),text("사진/서명",8,730,132,784)),VIEW).cards().get(0);
        check(one.name().equals("101") && one.remaining() == 7, "one-line card with a digit-only name");

        var heading = text("배달완료",110,28,290,57);
        var filter = text("구분",8,158,54,177);
        var zone = text("구역",8,204,53,228);
        var sort = text("일반정렬 ▼",318,203,398,231);
        var footer = text("지도 문자 사진/서명 스캔 전송",0,722,410,794);
        var names = group(0,78,410,100, text("101",10,80,90,99),text("1-2",107,80,187,99),text("가상 구역 C",207,80,287,99));
        var times = group(0,105,410,125, text("08~10시",12,107,88,124),text("09~11시",109,107,185,124),
                text("10~12시",209,107,285,124));
        var counts = group(0,128,410,151, text("4",29,130,71,148),text("5",127,130,169,148),text("1",226,130,268,148));
        var flat = DeliveryProgressReader.read(root(heading,names,times,counts,filter,zone,sort,
                text("가상 배송 목록",0,250,410,680),footer),VIEW);
        check(flat.cards().stream().map(DeliveryProgressReader.Card::name).toList().equals(List.of("101","1-2","가상 구역 C"))
                && flat.cards().stream().map(DeliveryProgressReader.Card::schedule).toList()
                        .equals(List.of("8시~10시","9시~11시","10시~12시"))
                && flat.cards().stream().map(DeliveryProgressReader.Card::remaining).toList().equals(List.of(4,5,1)),
                "flat card rows keep digit-only names above their own time and count");
    }
    private static DeliveryProgressReader.Box box(int a,int b,int c,int d) { return new DeliveryProgressReader.Box(a,b,c,d); }
    private static DeliveryProgressReader.Node text(String text,int a,int b,int c,int d) {
        return new DeliveryProgressReader.Node(text,box(a,b,c,d),false,false,-1,-1,List.of());
    }
    private static DeliveryProgressReader.Node strip(int count, DeliveryProgressReader.Node... nodes) {
        return new DeliveryProgressReader.Node("",box(5,110,398,208),false,true,count,-1,List.of(nodes));
    }
    private static DeliveryProgressReader.Node card(String name,String time,String count,boolean selected,int column,int x) {
        return new DeliveryProgressReader.Node("",box(x,113,x+112,196),selected,false,-1,column,
                List.of(text(name,x+3,118,x+110,138),text(time,x+3,142,x+104,160),text(count,x+3,165,x+100,190)));
    }
    private static DeliveryProgressReader.Node root(DeliveryProgressReader.Node... nodes) {
        return new DeliveryProgressReader.Node("",VIEW,false,false,-1,-1,List.of(nodes));
    }
    private static void staleDeliveryPageUnderAnotherTitle() {
        var heading = text("배달완료",5,40,405,70);
        var back = text("뒤로",5,40,40,70);
        var search = text("검색",370,40,405,70);
        var deliveryPage = group(0,20,410,800,back,heading,search,
                strip(1,card("C","14~16시","1",false,0,5)),text("전체",60,150,360,170));
        check(DeliveryProgressReader.deliveryHeading(root(deliveryPage),VIEW),"the delivery page keeps its heading");
        // Back on the driver app's home, the old page stays in the tree under the home header.
        check(!DeliveryProgressReader.deliveryHeading(root(deliveryPage,text("롯데택배",5,40,405,72)),VIEW),
                "a later home title over the header row hides a stale delivery heading");
        check(!DeliveryProgressReader.deliveryHeading(root(deliveryPage,text("집하완료",5,40,405,70)),VIEW),
                "another menu page over the header row is not 배달완료");
        // A stale page left earlier in the tree does not hide the delivery page drawn over it.
        check(DeliveryProgressReader.deliveryHeading(root(text("롯데택배",5,40,405,72),deliveryPage),VIEW),
                "the delivery page drawn last keeps its heading");
        // The home menu tile further down is not a heading.
        check(!DeliveryProgressReader.deliveryHeading(root(text("롯데택배",5,40,405,72),text("배달완료",210,600,400,640)),VIEW),
                "a 배달완료 menu tile is not the heading");
    }

    private static void check(boolean success,String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }
    /** Field sweep of 2026-12-19: nine zones; the fifth was clipped at the right, then at the left, never whole. */
    private static void clippedMiddleCardJoinsLongRow() {
        int[] counts = {14,11,13,5,41,22,21,6,36};
        var cards = new java.util.ArrayList<DeliveryZoneSweep.Entry>();
        for (int i=0;i<counts.length;i++)
            cards.add(new DeliveryZoneSweep.Entry(Integer.toString(i+1).repeat(64),z(counts[i],null),-1));
        var middle = List.of(cards.get(4));
        var start = new DeliveryZoneSweep.Frame(cards.subList(0,4),true,false,-1,true,true,false,middle);
        var end = new DeliveryZoneSweep.Frame(cards.subList(5,9),false,true,-1,true,false,true,middle);
        var sweep = new DeliveryZoneSweep();
        check(start.keys().size() == 4 && sweep.accept(start) == DeliveryZoneSweep.Move.RIGHT
                        && sweep.accept(end) == DeliveryZoneSweep.Move.LEFT
                        && sweep.accept(start) == DeliveryZoneSweep.Move.NONE
                        && sweep.result().entire() && sweep.result().zones().size() == 9 && sweep.result().remaining() == 169,
                "a card clipped at both ends of a one-flick row joins the frames and the sweep is entire 9 zones 169");
        var blind = new DeliveryZoneSweep();
        blind.accept(new DeliveryZoneSweep.Frame(cards.subList(0,4),true,false,-1,true,true,false));
        blind.accept(new DeliveryZoneSweep.Frame(cards.subList(5,9),false,true,-1,true,false,true));
        check(!blind.result().entire() && blind.result().zones().size() == 8,
                "without the clipped reading the disjoint frames stay partial");
        var duplicate = new DeliveryZoneSweep.Frame(cards.subList(0,4),true,false,-1,true,true,false,List.of(cards.get(3)));
        check(duplicate.reach().size() == 4,
                "a clipped reading of a visible card is not counted twice");
        var manual = new DeliveryManualZoneScan();
        manual.observe(start,0); manual.observe(start,400);
        manual.observe(end,500); manual.observe(end,900);
        check(manual.result().zones().size() == 9 && manual.result().remaining() == 169,
                "a manual browse collects the clipped middle card");
    }
    /**
     * Field 2026-12-19 10:57: five zones left, the fifth clipped, no card read as selected. The front
     * zone's last parcel went out by photo/sign and its card vanished; the clipped fifth slid into view.
     */
    private static void unselectedLastFrontCardClosesAfterPhoto() throws Exception {
        String d = "d".repeat(64), e = "e".repeat(64), f = "f".repeat(64);
        var known = Set.of(B,C,d,e,f);
        var before = new ServerDeliveryWatch.Frame(Map.of(B,z(1,null),C,z(6,null),d,z(34,null),e,z(27,null)),null,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e),false,true,known));
        var after = new ServerDeliveryWatch.Frame(Map.of(C,z(6,null),d,z(34,null),e,z(27,null),f,z(23,null)),null,false,true,
                new ServerDeliveryWatch.RowFront(List.of(C,d,e,f),false,true,known));
        var server = new ServerDeliveryWatch();
        server.observe(before,0);
        check(server.settledFrame(400) == before,
                "an unselected four-card front of a five-zone full sweep, front card at its last parcel, is a usable baseline");
        var photo = new DeliveryProgress.PhotoCompletionWatch();
        photo.remember(server.settledFrame(400),400);
        check(photo.photoOpened(2_000) && photo.received(ServerDeliveryWatch.Notice.SENT,9_000),
                "opening photo/sign links to that baseline and keeps the receipt");
        ServerDeliveryWatch.Result closed = null;
        for (long t = 9_500; t <= 14_000 && closed == null; t += 500) closed = photo.observe(after,t);
        check(new ServerDeliveryWatch.Result(B,1,0,ServerDeliveryWatch.Notice.SENT).equals(closed),
                "the vanished front card closes its last parcel once the four survivors are unchanged");

        var blind = new ServerDeliveryWatch();
        blind.observe(before,0);
        blind.observe(before,400);
        blind.observe(after,700);
        check(blind.observe(after,2_000) == null,"without a success notice the vanished card records nothing");

        var many = new ServerDeliveryWatch.Frame(Map.of(B,z(2,null),C,z(6,null),d,z(34,null),e,z(27,null)),null,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e),false,true,known));
        var three = new DeliveryProgress.PhotoCompletionWatch();
        var two = new ServerDeliveryWatch();
        two.observe(many,0);
        three.remember(two.settledFrame(400),400);
        check(three.photoOpened(2_000) && three.received(ServerDeliveryWatch.Notice.SENT,9_000),
                "a front card with several parcels left is also a baseline");
        closed = null;
        for (long t = 9_500; t <= 14_000 && closed == null; t += 500) closed = three.observe(after,t);
        check(new ServerDeliveryWatch.Result(B,2,0,ServerDeliveryWatch.Notice.SENT).equals(closed),
                "parcels sent together on one photo close the vanished front card with all of them");
        var partly = new ServerDeliveryWatch.Frame(Map.of(B,z(1,null),C,z(6,null),d,z(34,null),e,z(27,null)),null,false,false,
                new ServerDeliveryWatch.RowFront(List.of(B,C,d,e),false,true,known));
        var some = new ServerDeliveryWatch();
        some.observe(many,0);
        some.observe(many,400);
        some.received(ServerDeliveryWatch.Notice.SENT,500);
        some.observe(partly,700);
        check(some.observe(partly,2_000) == null,"an unselected partial decrease of a still visible card is left to the visible watch");

        var changed = new ServerDeliveryWatch.Frame(Map.of(C,z(5,null),d,z(34,null),e,z(27,null),f,z(23,null)),null,false,true,
                new ServerDeliveryWatch.RowFront(List.of(C,d,e,f),false,true,known));
        var other = new ServerDeliveryWatch();
        other.observe(before,0);
        other.observe(before,400);
        other.received(ServerDeliveryWatch.Notice.SENT,500);
        other.observe(changed,700);
        check(other.observe(changed,2_000) == null,"another zone changing at the same time blocks the record");
    }
}
