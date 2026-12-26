package org.delivery.overlaytest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DeliveryProgressDashboardFixtures {
    private static final long H = 3_600_000;
    private static final LocalDate TODAY = LocalDate.of(2026,12,13);
    private static final String A = "a".repeat(64);
    private static int checks;

    public static void main(String[] args) throws Exception {
        long now = start(TODAY) + 6*H;
        var empty = new DeliveryProgress.Day(TODAY);
        check(DeliveryProgressDashboard.today(true,empty).status().equals("배너 켜짐 · 배송 감지 대기"), "configured wait is distinct from disabled");
        check(DeliveryProgressDashboard.today(true,empty).action() == DeliveryProgressDashboard.Action.NONE
                && DeliveryProgressDashboard.today(false,empty).status().equals("배너 꺼짐"), "no controls before detection");
        JSONObject waiting = today(empty,now);
        check(waiting.getBoolean("waiting"), "standby card replaces unmeasured fields");
        check(!empty.hasDeliveryRecord(), "empty date shows only empty state");
        check(empty.setManualDeparture(120) && empty.hasDeliveryRecord()
                && DeliveryProgressDashboard.summary(empty,now,true).values().get(0).equals("확인 전"),
                "departure-only is not a verified zero completion count");
        check(DeliveryProgressDashboard.today(true,empty).action() == DeliveryProgressDashboard.Action.NONE,
                "departure confirmation alone does not start the delivery UI");
        check(DeliveryProgressDashboard.period(List.of(empty),now).rate().isEmpty(),
                "departure-only period does not repeat missing averages");

        var placeholder = new DeliveryProgress.Day(TODAY);
        var placeholderWatch = new DeliveryProgress.Watch();
        observe(placeholder,placeholderWatch,0,null,now,false);
        var zero = new DeliveryProgress.Sample(Map.of(A,new DeliveryProgress.Zone(0,null)),false,false);
        var zeroBanner = DeliveryProgressText.banner(placeholder,zero,null,"","",now);
        check(zeroBanner.state() == DeliveryProgressText.State.WAITING
                && zeroBanner.compact().equals("배송 감지 대기") && zeroBanner.expandedTitle().equals("배송 현황")
                && zeroBanner.expandedDetails().equals(List.of("첫 배송이 확인되면 기록을 시작해요")) && zeroBanner.zoneLine().isEmpty(),
                "generic zero card shows only standby and a single expanded hint");
        check(DeliveryProgressText.checking(new DeliveryProgress.Day(TODAY),zero,now).equals(zeroBanner),
                "zero-only transient samples do not flash count or checking labels");
        check(DeliveryProgressDashboard.today(true,placeholder).waiting()
                && DeliveryProgressDashboard.today(true,placeholder).action() == DeliveryProgressDashboard.Action.NONE,
                "observed empty zone is not a route and has no pause controls");
        check(!DeliveryProgressDashboard.hasDisplayRecord(placeholder)
                && !DeliveryProgressDashboard.period(List.of(placeholder),now).hasRecord(),
                "empty placeholder alone is not a history marker or a measured period");
        check(DeliveryProgress.Day.read(TODAY,placeholder.json()).json().toString().equals(placeholder.json().toString()),
                "standby presentation leaves the stored empty observation unchanged");
        var reconciliationOnly = new DeliveryProgress.Day(TODAY);
        reconciliationOnly.reconcile(null, 2);
        check(DeliveryProgressDashboard.hasDisplayRecord(reconciliationOnly),
                "existing reconciliation-only days remain accessible in history");

        var active = new DeliveryProgress.Day(TODAY);
        var watcher = new DeliveryProgress.Watch();
        observe(active,watcher,198,198,start(TODAY),true);
        check(DeliveryProgressDashboard.summary(active,now,true).values().get(0).equals("0건"), "real recorded zero differs from unknown");
        check(DeliveryProgressDashboard.today(true,active).waiting()
                && DeliveryProgressDashboard.today(true,active).action() == DeliveryProgressDashboard.Action.PAUSE,
                "known route preserves pause while waiting for first completed delivery");
        observe(active,watcher,158,198,start(TODAY)+H/2,true);
        check(!DeliveryProgressDashboard.today(true,active).waiting(),
                "show summary once the first reduction is recorded");
        observe(active,watcher,113,198,start(TODAY)+3*H,true);
        check(DeliveryProgressDashboard.today(true,active).action() == DeliveryProgressDashboard.Action.PAUSE, "only pause while delivering");
        check(DeliveryProgressDashboard.today(false,active).action() == DeliveryProgressDashboard.Action.NONE, "disabled hides pause");
        JSONObject delivering = today(active,now);
        active.pause(now-H);
        check(DeliveryProgressDashboard.today(true,active).action() == DeliveryProgressDashboard.Action.RESUME, "only resume while resting");
        check(DeliveryProgressDashboard.today(false,active).action() == DeliveryProgressDashboard.Action.RESUME, "persisted active rest can be ended with banner off");
        JSONObject resting = today(active,now);
        var restSample = new DeliveryProgress.Sample(Map.of(A,new DeliveryProgress.Zone(113,198)),true,false);
        var restBanner = DeliveryProgressText.banner(active,restSample,active.zone(A),"가상 구역(1)","12~14시",now);
        check(restBanner.state() == DeliveryProgressText.State.PAUSED && restBanner.compact().startsWith("일시정지")
                && restBanner.expandedTitle().equals("배송 현황") && restBanner.expandedDetails().get(0).equals(restBanner.compact())
                && restBanner.details().stream().noneMatch(it -> it.contains("마감")), "pause stays distinct and no ETA during rest");
        var movingBanner = DeliveryProgressText.banner(activeCopy(active, now),restSample,active.zone(A),"가상 구역(1)","12~14시",now);
        check(movingBanner.state() == DeliveryProgressText.State.ACTIVE && movingBanner.gauge() > 0
                && movingBanner.compact().equals("남은 113건") && movingBanner.expandedTitle().equals("배송 현황"),
                "active route keeps its compact count and shares the expanded title");

        var finished = completed(TODAY.minusDays(1), 122, 45, 4*H);
        finished.setManualDeparture(120);
        check(DeliveryProgressDashboard.today(true,finished).action() == DeliveryProgressDashboard.Action.NONE, "finished day has no pause controls");
        var completeSample = new DeliveryProgress.Sample(Map.of(A,new DeliveryProgress.Zone(0,122)),true,false);
        var completeBanner = DeliveryProgressText.banner(finished,completeSample,finished.zone(A),"가상 구역(1)","12~14시",now);
        check(completeBanner.state() == DeliveryProgressText.State.COMPLETE && completeBanner.compact().equals("배송 완료")
                && completeBanner.expandedTitle().equals("배송 현황") && completeBanner.expandedDetails().get(0).equals("배송 완료")
                && completeBanner.details().contains("전체 남은 0건 · 100%"), "confirmed full zero after reductions is explicitly complete");
        var allZero = new DeliveryProgress.Day(TODAY);
        observe(allZero,new DeliveryProgress.Watch(),0,0,now,true);
        check(!allZero.finished() && !allZero.hasFirstDelivery()
                && DeliveryProgressText.banner(allZero,completeSample,null,"","",now).state() == DeliveryProgressText.State.WAITING
                && DeliveryProgressDashboard.today(true,allZero).waiting(), "all-zero initial observation is not a confirmed completion");
        check(DeliveryProgressText.comparison(finished).get(0).contains("차이 +2건")
                && DeliveryProgressText.comparison(finished).stream().noneMatch(s -> s.contains("미전송 상태")), "difference does not imply untransmitted orders");

        var first = completed(LocalDate.of(2026,12,8), 140, 40, 5*H);
        var second = completed(LocalDate.of(2026,12,1), 150, 60, 3*H);
        var partial = sampled(LocalDate.of(2026,11,24));
        var oldPartial = withoutIntervals(sampled(LocalDate.of(2026,11,17)));
        check(partial.partial() && oldPartial.partial(), "mid-route data preserves partial status after restore");
        var measured = partial.verifiedWeekdaySpeed(now);
        check(measured.completed() == 20 && measured.workMs() == 2*H, "only continuous measured partial interval weighs into speed");
        check(oldPartial.verifiedWeekdaySpeed(now).workMs() == 0
                && oldPartial.metrics(now,false).completed() > 0, "legacy partial totals preserved without inventing measured intervals");
        check(oldPartial.json().getJSONArray("changes").getJSONArray(0).length() == 4, "legacy persisted record remains backward-compatible");
        var faultyEvidence = partial.json();
        faultyEvidence.getJSONArray("changes").getJSONArray(1).put(4,-1);
        var recovered = DeliveryProgress.Day.read(partial.date,faultyEvidence);
        check(recovered.metrics(now,false).equals(partial.metrics(now,false))
                && recovered.verifiedWeekdaySpeed(now).workMs() == 0, "invalid provenance cannot discard delivery totals");
        var partialWithBreak = new DeliveryProgress.Day(TODAY);
        var breakWatcher = new DeliveryProgress.Watch();
        observe(partialWithBreak,breakWatcher,60,null,start(TODAY),false);
        observe(partialWithBreak,breakWatcher,58,null,start(TODAY)+H,false);
        partialWithBreak.pause(start(TODAY)+2*H);
        observe(partialWithBreak,breakWatcher,55,null,start(TODAY)+3*H,false);
        partialWithBreak.resume(start(TODAY)+4*H);
        observe(partialWithBreak,breakWatcher,47,null,start(TODAY)+5*H,false);
        var breakSpeed = partialWithBreak.verifiedWeekdaySpeed(now);
        check(breakSpeed.completed() == 10 && breakSpeed.workMs() == 2*H
                && partialWithBreak.metrics(now,false).completed() == 13, "partial speed excludes both break time and break completions");
        var days = List.of(first,second,partial,oldPartial,completed(TODAY.minusDays(35),1000,100,2*H),
                completed(TODAY.plusDays(2),1000,100,2*H),first);
        var week = DeliveryProgressDashboard.weekdays(days,now);
        check(week.size() == 7 && week.get(0).day() == java.time.DayOfWeek.MONDAY
                && week.get(6).day() == java.time.DayOfWeek.SUNDAY, "7 days in Monday-to-Sunday order");
        var tue = week.get(1);
        check(tue.volume() == 290 && tue.volumeDays() == 2 && tue.volumeLine().equals("하루 평균 145건"),
                "28-day weekday volume excludes partial, duplicate, future and older days");
        check(tue.speedCount() == 310 && tue.speedMs() == 10*H && tue.speedDays() == 3
                && tue.speedLine().equals("시간당 31건"), "time-weighted speed, not the mean of daily rates");
        check(tue.basisLine().equals("물량 2일 · 속도 3일 기준") && tue.partialSpeedDays() == 0 && tue.partialDays() == 0
                && tue.partialLine().isEmpty(), "a first look that showed only some cards is no longer set apart");
        check(week.get(0).volumeLine().contains("기록 부족") && week.get(0).speedLine().contains("기록 부족")
                && !week.get(0).speedLine().contains("0건"), "no weekday data is not zero speed");
        var shortDay = new DeliveryProgress.Day(TODAY);
        var shortWatch = new DeliveryProgress.Watch();
        observe(shortDay,shortWatch,10,10,start(TODAY),true);
        observe(shortDay,shortWatch,0,10,start(TODAY)+1000,true);
        check(DeliveryProgressDashboard.weekdays(List.of(shortDay),now).get(6).speedDays() == 0, "one completion moment is not a timed sample");

        if (args.length != 0) {
            var weekdayRows = new JSONArray();
            for (var item : week) weekdayRows.put(new JSONObject().put("title",item.title())
                    .put("volume",item.volumeLine()).put("speed",item.speedLine())
                    .put("basis",item.basisLine()).put("partial",item.partialLine()));
            var monthDays = List.of(first,second,active,finished);
            Files.writeString(Path.of(args[0]), new JSONObject().put("empty", DeliveryProgressDashboard.NO_RECORD)
                    .put("noPeriod",DeliveryProgressDashboard.NO_PERIOD_RECORD)
                    .put("waiting",waiting).put("periods",List.of(
                            period(DeliveryProgressDashboard.period(List.of(first,active,finished),now)),
                            period(DeliveryProgressDashboard.period(monthDays,now))))
                    .put("banners",List.of(banner(zeroBanner),banner(movingBanner),banner(restBanner),banner(completeBanner)))
                    .put("today",delivering).put("resting",resting).put("partial",summary(partial,now,false))
                    .put("finished",summary(finished,now,false))
                    .put("comparison",DeliveryProgressText.comparison(finished)).put("weekdays",weekdayRows).toString());
        }
        System.out.println(checks + " delivery dashboard and weekday checks passed");
    }

    private static JSONObject today(DeliveryProgress.Day day,long now) throws Exception {
        var state = DeliveryProgressDashboard.today(true,day);
        return summary(day,now,true).put("status",state.status())
                .put("waiting",state.waiting()).put("hint", "배너 켜짐 · " + DeliveryProgressText.FIRST_DELIVERY_HINT)
                .put("action", switch (state.action()) { case RESUME -> "재개"; case PAUSE -> "일시정지"; case NONE -> ""; });
    }

    private static DeliveryProgress.Day activeCopy(DeliveryProgress.Day source, long now) throws Exception {
        var copy = DeliveryProgress.Day.read(source.date,source.json());
        copy.resume(now);
        return copy;
    }

    private static JSONObject banner(DeliveryProgressText.Banner banner) throws Exception {
        return new JSONObject().put("state",banner.state().name()).put("title",banner.expandedTitle())
                .put("compact",banner.compact()).put("details",banner.expandedDetails())
                .put("gauge",banner.gauge()).put("zone",banner.zoneLine()).put("schedule",banner.schedule())
                .put("progress",banner.progressLabel()).put("fraction",banner.zoneProgress());
    }

    private static JSONObject period(DeliveryProgressDashboard.PeriodSummary period) throws Exception {
        return new JSONObject().put("completed",period.completed()).put("rate",period.rate());
    }

    private static JSONObject summary(DeliveryProgress.Day day,long now,boolean live) throws Exception {
        var summary = DeliveryProgressDashboard.summary(day,now,live);
        return new JSONObject().put("date",day.date.toString()).put("values",summary.values()).put("times",summary.times());
    }

    private static DeliveryProgress.Day withoutIntervals(DeliveryProgress.Day source) throws Exception {
        var json = source.json();
        JSONArray changes = json.getJSONArray("changes");
        for (int i = 0; i < changes.length(); i++) changes.getJSONArray(i).remove(4);
        return DeliveryProgress.Day.read(source.date,json);
    }

    private static DeliveryProgress.Day sampled(LocalDate date) {
        var day = new DeliveryProgress.Day(date);
        var watch = new DeliveryProgress.Watch();
        long start = start(date);
        observe(day,watch,60,null,start,false);
        observe(day,watch,55,null,start+H,false);
        observe(day,watch,40,null,start+3*H,false);
        watch.suspend();
        observe(day,watch,40,null,start+5*H,false);
        observe(day,watch,32,null,start+6*H,false);
        return day;
    }

    private static DeliveryProgress.Day completed(LocalDate date,int total,int first,long duration) {
        var day = new DeliveryProgress.Day(date);
        var watch = new DeliveryProgress.Watch();
        long start = start(date);
        observe(day,watch,total,total,start,true);
        observe(day,watch,total-first,total,start+H,true);
        observe(day,watch,0,total,start+H+duration,true);
        return day;
    }

    private static long start(LocalDate date) {
        return date.atTime(8,0).atZone(DeliveryProgress.ZONE).toInstant().toEpochMilli();
    }

    private static void observe(DeliveryProgress.Day day,DeliveryProgress.Watch watch,int remaining,Integer initial,long t,boolean all) {
        var sample = new DeliveryProgress.Sample(Map.of(A,new DeliveryProgress.Zone(remaining,initial)),all,false);
        watch.observe(day,sample,t,t);
        watch.observe(day,sample,t,t+400);
    }

    private static void check(boolean result,String message) { if (!result) throw new AssertionError(message); checks++; }
}
