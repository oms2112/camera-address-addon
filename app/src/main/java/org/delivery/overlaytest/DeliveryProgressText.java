package org.delivery.overlaytest;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.time.LocalDate;
import java.util.regex.Pattern;

/** Shared copy for the Android banner and the host-side preview. */
final class DeliveryProgressText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(DeliveryProgress.ZONE);
    private static final DateTimeFormatter NEXT = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.ROOT).withZone(DeliveryProgress.ZONE);
    static final String TITLE = "배송 현황";
    static final String WAITING = "배송 감지 대기";
    static final String FIRST_DELIVERY_HINT = "첫 배송이 확인되면 기록을 시작해요";
    static final String VOICE_QUESTION_HELP = "남은 건수, 끝나는 시간 중에 물어봐 주세요.";
    private static final Pattern OTHER_REQUEST = Pattern.compile(
            "주소|고객|이름|전화|송장|내일|어제|전송|스캔|취소|삭제|정지|완료(?:해|처리)|돈|금액"
                    + "|자동차|운전|인터넷|다운로드|업로드|바꿔|변경|높여|낮춰|속도제한|알려주지마|말하지마|읽지마"
                    + "|(?:최근|지난)(?:한|1)시간");
    private static final Pattern QUANTITY = Pattern.compile("몇(?:건|개)|건수");
    private static final Pattern REMAINING = Pattern.compile("남은|남았|남아|잔여");
    private static final Pattern COUNT_OR_REQUEST = Pattern.compile("몇(?:건|개)|얼마|건수|알려|말해|읽어");
    private static final Pattern SHORT_REMAINING = Pattern.compile(
            "(?:(?:오늘|지금|현재)(?:기준)?)?(?:남은(?:배송|배달|택배|물건|물량)|잔여(?:량|물량))");
    private static final Pattern COMPLETED = Pattern.compile("완료|(?:배송|배달|처리)한|했(?:어|니|냐|나|지|는데|습니까|는지)");
    private static final Pattern END_TIME = Pattern.compile(
            "예상(?:배송)?(?:완료|마감)|(?:언제|몇시|얼마나걸).*(?:끝나|끝날|끝낼|마쳐|마칠|완료|걸려|걸릴)"
                    + "|(?:끝나|끝날|끝낼|마쳐|마칠|완료).*(?:언제|몇시)|(?:끝나는|끝낼)시간");
    private static final Pattern SPEED = Pattern.compile("속도|페이스");
    private static final Pattern HOURLY_DELIVERIES = Pattern.compile(
            "(?:시간당|(?:한|1)시간(?:에|당))(?:(?:평균|배송|배달|처리|완료)(?:이|가|을|를)?)*"
                    + "(?:몇(?:건|개)|건수|배송량|처리량|물량|평균)");
    private static final Pattern CLOCK = Pattern.compile("시간|몇시|언제");
    enum VoiceQuestion { REMAINING, FINISH_TIME, COMPLETED, SPEED, UNKNOWN }
    enum State { WAITING, ACTIVE, PAUSED, COMPLETE }
    static final int DEFAULT_TRANSPARENCY = 15, MAX_TRANSPARENCY = 75;
    static int transparency(int requested) {
        return Math.max(0,Math.min(MAX_TRANSPARENCY,requested));
    }
    static int bannerBackground(int requested) {
        return Math.round(255*(100-transparency(requested))/100f)<<24 | 0x25272B;
    }

    record ZoneRow(String key,String name,int remaining,boolean selected,boolean lastKnown,boolean canConfirm,
                   boolean driverConfirmed,boolean serverConfirmed,boolean reviewDeferred,Integer routeTotal,long completed,
                   boolean routeDone,int additionalReview,boolean singleParcelReview) {
        int reviewCount() { return additionalReview > 0 ? additionalReview : remaining; }
        boolean hasReviewAction() { return canConfirm || singleParcelReview; }

        String status() {
            if (driverConfirmed) return "완료 · 기사 확인";
            if (serverConfirmed) return "완료 · 서버 전송 확인";
            return (lastKnown ? "마지막 확인 " : "남은 ") + orders(remaining)
                    + (reviewDeferred ? "\n구역 판독 대기" : "");
        }
        String progressStatus() {
            if (additionalReview > 0) return status() + " · 배송/취소 확인 필요";
            if (routeTotal == null || remaining > routeTotal || completed > routeTotal)
                return completed > 0 ? orders(completed) + " 완료 기록 · " + status() : status();
            String progress = completionCount(completed,routeTotal);
            if (driverConfirmed) return progress + " · 기사 확인";
            if (serverConfirmed) return progress + " · 서버 전송 확인";
            if (lastKnown && !routeDone) progress += " · 마지막 확인";
            if (routeTotal-remaining != completed) progress += " · 잔여 감소 " + orders(routeTotal-remaining);
            return reviewDeferred ? progress + "\n구역 판독 대기" : progress;
        }
        boolean finished() { return routeDone || driverConfirmed || serverConfirmed; }
        boolean started() { return !finished() && remaining > 0 && completed > 0; }
        /** Banner row: what is left comes first. A zone off screen is dimmed instead of labelled 마지막 확인. */
        String rowStatus() {
            if (additionalReview > 0) return "남은 " + orders(remaining) + " · 배송/취소 확인 필요";
            boolean counted = routeTotal != null && remaining <= routeTotal && completed <= routeTotal;
            if (finished()) return "완료" + (counted ? " · " + completionCount(completed,routeTotal) : "")
                    + (driverConfirmed ? " · 기사 확인" : serverConfirmed ? " · 서버 전송 확인" : "");
            String text = "남은 " + orders(remaining);
            if (counted) {
                text += " · " + completionCount(completed,routeTotal);
                if (routeTotal-remaining != completed) text += " · 잔여 감소 " + orders(routeTotal-remaining);
            } else if (completed > 0) text += " · " + orders(completed) + " 완료 기록";
            return reviewDeferred ? text + "\n구역 판독 대기" : text;
        }
    }

    /** The zone being worked: the first one already started, otherwise the first one left, in card order.
     * Zones on screen come first: a zone whose card left the screen awaits its own check, not the driver's next stop. */
    static String currentZone(List<ZoneRow> rows) {
        boolean anyVisible = rows.stream().anyMatch(row -> !row.lastKnown() && !row.finished() && row.remaining() > 0);
        for (var row : rows) if (row.started() && (!anyVisible || !row.lastKnown())) return row.key();
        for (var row : rows) if (!row.finished() && row.remaining() > 0 && (!anyVisible || !row.lastKnown())) return row.key();
        return null;
    }

    /** Banner order: the current zone, the other zones left in card order, then finished zones. */
    static List<ZoneRow> bannerRows(List<ZoneRow> rows) {
        String current = currentZone(rows);
        var ordered = new ArrayList<ZoneRow>(rows.size());
        for (var row : rows) if (row.key().equals(current)) ordered.add(row);
        for (var row : rows) if (!row.key().equals(current) && !row.finished()) ordered.add(row);
        for (var row : rows) if (!row.key().equals(current) && row.finished()) ordered.add(row);
        return ordered;
    }
    record Panel(String percent,Double fraction,String headline,String speed,String detail,String scope,boolean complete) {}
    record Overview(LocalDate date,String amount,String coverage,String stats,String eta,List<ZoneRow> rows,Panel panel,
                    VoiceEstimate voiceEstimate) {}
    record VoiceEstimate(LocalDate date,long remaining,boolean entire,long lastCompleted,long asOf,long finish) {}

    record ReviewScope(boolean wholeRow,Set<String> confirmedAbsent) {
        static final ReviewScope NONE = new ReviewScope(false,Set.of());
        boolean confirmsAbsence(String key) { return wholeRow || confirmedAbsent.contains(key); }
    }

    static Overview overview(DeliveryProgress.Day day,Map<String,DeliveryProgress.Zone> counted,
                             boolean entire,boolean current,Map<String,DeliveryProgress.Zone> observed,
                             boolean readable,String selected,long now) {
        return overview(day,counted,entire,current,observed,readable,selected,Set.of(),ReviewScope.NONE,now);
    }

    static Overview overview(DeliveryProgress.Day day,Map<String,DeliveryProgress.Zone> counted,
                             boolean entire,boolean current,Map<String,DeliveryProgress.Zone> observed,
                             boolean readable,String selected,Set<String> clippedKeys,ReviewScope reviewScope,long now) {
        return overview(day,counted,entire,current,observed,readable,selected,clippedKeys,reviewScope,now,false);
    }

    static Overview lastConfirmedOverview(DeliveryProgress.Day day,long now) {
        if (!day.additional().isEmpty()) return additionalOverview(day,Map.of(),false,null,Set.of(),ReviewScope.NONE,now);
        var counted = day.lastBannerZones();
        var sweep = day.sweepSnapshot();
        return overview(day,counted,sweep != null && sweep.entire(),false,counted,true,null,Set.of(),ReviewScope.NONE,now,true);
    }

    static VoiceQuestion voiceQuestion(List<String> candidates) {
        if (candidates == null) return VoiceQuestion.UNKNOWN;
        var matched = java.util.EnumSet.noneOf(VoiceQuestion.class);
        for (String spoken : candidates) {
            if (spoken == null || spoken.length() > 200) continue;
            String question = spoken.replaceAll("[\\s\\p{Z}]+", "").replaceFirst("[.!?。！？]+$", "");
            if (OTHER_REQUEST.matcher(question).find()) continue;
            var hourlyPhrase = HOURLY_DELIVERIES.matcher(question);
            boolean hourly = hourlyPhrase.find();
            // A quantity attached to an hourly phrase is a rate, even when followed by "했어".
            String other = hourly ? hourlyPhrase.replaceAll("") : question;
            var intents = java.util.EnumSet.noneOf(VoiceQuestion.class);
            if (END_TIME.matcher(question).find()) intents.add(VoiceQuestion.FINISH_TIME);
            if (hourly || SPEED.matcher(question).find()) intents.add(VoiceQuestion.SPEED);
            if (COMPLETED.matcher(other).find() && QUANTITY.matcher(other).find() && !other.contains("예상"))
                intents.add(VoiceQuestion.COMPLETED);
            if (SHORT_REMAINING.matcher(question).matches()
                    || REMAINING.matcher(question).find() && COUNT_OR_REQUEST.matcher(question).find()
                    && !CLOCK.matcher(question).find()) intents.add(VoiceQuestion.REMAINING);
            if (intents.size() > 1) return VoiceQuestion.UNKNOWN;
            matched.addAll(intents);
        }
        return matched.size() == 1 ? matched.iterator().next() : VoiceQuestion.UNKNOWN;
    }

    static String voiceAnswer(VoiceQuestion question,DeliveryProgress.Day day,long now,VoiceEstimate estimate) {
        if (question == VoiceQuestion.UNKNOWN) return VOICE_QUESTION_HELP;
        if (!day.date.equals(DeliveryProgress.date(now))) return "아직 확인된 기록이 없어요.";
        if (question == VoiceQuestion.REMAINING) return remainingVoiceAnswer(day,now);
        var metrics = day.metrics(now,false);
        boolean finished = day.savedCompletion(now) != null;
        String last = metrics.last() > 0 && now-metrics.last() >= 10*60_000
                ? " 마지막 완료 확인은 " + (now-metrics.last())/60_000 + "분 전이에요." : "";
        if (question == VoiceQuestion.COMPLETED) {
            if (!day.hasFirstDelivery()) return day.paused() ? "배송을 일시정지했어요. 아직 완료가 확인된 기록은 없어요."
                    : "아직 완료가 확인된 기록은 없어요.";
            return (finished ? "오늘 배송은 모두 끝났어요. " : day.paused() ? "배송을 일시정지했어요. " : "")
                    + (day.partial() ? "오늘 확인한 완료는 " : "오늘 배송 완료는 ") + orders(metrics.completed()) + "입니다." + last;
        }
        if (question == VoiceQuestion.SPEED) {
            String state = finished ? "오늘 배송은 모두 끝났어요. " : day.paused() ? "배송을 일시정지했어요. "
                    : !day.hasFirstDelivery() ? "첫 배송 확인을 기다리고 있어요. " : "";
            return state + (day.speedReady(metrics.last()) ? measuredSpeed(day,metrics,metrics.last()) + "을 배송했어요."
                    : "아직 시간당 평균 배송 건수를 확인할 기록이 부족해요.") + last;
        }
        if (finished) return "오늘 배송은 모두 끝났어요." + last;
        if (day.paused()) return "배송을 일시정지했어요. 재개한 뒤 예상 완료 시각을 확인할 수 있어요." + last;
        if (!day.hasFirstDelivery()) return "첫 배송 확인을 기다리고 있어요. 아직 예상 완료 시각은 없어요.";
        if (!day.speedReady(now)) return "아직 배송 속도를 측정할 기록이 부족해요. 예상 완료 시각은 확인 전이에요." + last;
        Long remaining = day.lastBannerRemaining();
        var route = day.routeProgress(day.lastBannerZones());
        if (day.additional().isEmpty()) remaining = bannerRemaining(remaining,route);
        if (estimate == null || !estimate.date().equals(day.date) || estimate.asOf() > now
                || estimate.lastCompleted() != metrics.last() || remaining == null || remaining != estimate.remaining()
                || estimate.entire() != route.entire() || !day.additional().isEmpty())
            return "예상 완료 시각을 아직 확인할 수 없어요." + last;
        var age = day.voiceCountAge(remaining,now);
        long minutes = (now-estimate.asOf())/60_000;
        String ageNotice = age == null ? " 잔여 수량의 확인 시각은 알 수 없어요."
                : now-age.oldest() >= 10*60_000 ? " 가장 오래된 구역은 " + (now-age.oldest())/60_000 + "분 전에 확인했어요." : "";
        String projectionAge = minutes >= 10 ? " " + minutes + "분 전 예상이에요." : "";
        if (estimate.finish() <= now) return "마지막 예상 완료 시각이 지났어요. 새 예상 시각은 확인 전이에요."
                + projectionAge + ageNotice;
        var finish = Instant.ofEpochMilli(estimate.finish()).atZone(DeliveryProgress.ZONE);
        String when = (day.date.equals(finish.toLocalDate()) ? "" : finish.getMonthValue() + "월 " + finish.getDayOfMonth() + "일 ")
                + finish.getHour() + "시" + (finish.getMinute() == 0 ? "" : " " + finish.getMinute() + "분");
        return (estimate.entire() ? "" : "확인한 구역 기준, ") + "지금 속도면 " + when + "쯤 끝날 것으로 예상돼요."
                + projectionAge + ageNotice;
    }

    static String remainingVoiceAnswer(DeliveryProgress.Day day,long now) {
        String unknown = "아직 확인된 기록이 없어요.";
        if (!day.date.equals(DeliveryProgress.date(now))) return unknown;
        if (day.savedCompletion(now) != null) {
            long last = day.metrics(now,false).last();
            long minutes = last > 0 ? (now-last)/60_000 : 0;
            return (minutes >= 10 ? minutes + "분 전 완료 확인 기준, " : "")
                    + "오늘 배송은 모두 끝났어요. 남은 배송은 0건입니다.";
        }
        if (!day.additional().isEmpty()) {
            long remaining = day.additionalRemaining();
            return remaining > 0 ? remainingVoiceAmount(day,remaining,now,"확인한 추가 구역 기준, ","남은 추가 배송은 ")
                    : "추가 배송은 처리 확인을 기다리고 있어요.";
        }
        var route = day.routeProgress(day.lastBannerZones());
        Long remaining = bannerRemaining(day.lastBannerRemaining(),route);
        if (remaining == null || remaining <= 0) return unknown;
        var sweep = day.currentSweep(day.sweepSnapshot());
        String scope = route.entire() || sweep != null && sweep.entire() ? "" : "확인한 구역 기준, ";
        return remainingVoiceAmount(day,remaining,now,scope,"남은 배송은 ");
    }

    private static String remainingVoiceAmount(DeliveryProgress.Day day,long remaining,long now,String scope,String label) {
        var age = day.voiceCountAge(remaining,now);
        String amount = label + orders(remaining) + "입니다.";
        String latest = (scope.isEmpty() ? "마지막 확인 기준, " : "마지막으로 " + scope) + amount;
        if (age == null) return latest + " 확인 시각은 알 수 없어요.";
        long minutes = (now-age.oldest())/60_000;
        if (minutes < 10) return latest;
        if (age.oldest() == age.newest())
            return minutes + "분 전 " + (scope.isEmpty() ? "확인 기준, " : scope) + amount;
        return scope + amount + " 가장 오래된 구역은 " + minutes + "분 전에 확인했어요.";
    }

    private static Overview overview(DeliveryProgress.Day day,Map<String,DeliveryProgress.Zone> counted,
                                     boolean entire,boolean current,Map<String,DeliveryProgress.Zone> observed,
                                     boolean readable,String selected,Set<String> clippedKeys,ReviewScope reviewScope,
                                     long now,boolean snapshotOnly) {
        if (!day.additional().isEmpty()) return additionalOverview(day,observed,readable,selected,clippedKeys,reviewScope,now);
        var order = new LinkedHashSet<>(counted.keySet());
        order.addAll(day.zoneNames().keySet());
        order.addAll(observed.keySet());
        var rows = new ArrayList<ZoneRow>();
        var completedByZone = day.completedByZone();
        for (String key : order) {
            if (day.discardedLast(key)) continue;
            var name = day.zoneNames().get(key);
            var zone = day.zone(key);
            if (name == null || zone == null) continue;
            if (zone.remaining() == 0 && name.strip().equals("기타")) continue;
            boolean visible = observed.containsKey(key);
            boolean missing = !visible && !clippedKeys.contains(key) && day.canConfirmLast(key);
            boolean missingForReview = missing && reviewScope.confirmsAbsence(key);
            var initial = day.routeStart(key);
            var compared = day.comparedZone(key);
            long completed = completedByZone.getOrDefault(key,0L);
            // A driver can explicitly verify the last parcel of a zone already worked on,
            // even when the remaining card strip is wider than the screen.
            boolean singleParcelReview = !snapshotOnly && readable && missing && !missingForReview
                    && zone.remaining() == 1 && compared != null && compared.remaining() == 1
                    && completed > 0 && initial != null && initial.count() == completed + 1;
            rows.add(new ZoneRow(key,name,zone.remaining(),key.equals(selected) && readable && visible,
                    !visible || !readable || observed.get(key).remaining() != zone.remaining(),
                    !snapshotOnly && readable && missingForReview,day.driverConfirmed(key),day.serverConfirmed(key),
                    !snapshotOnly && !readable && missingForReview,initial == null ? null : initial.count(),
                    completed,zone.remaining() == 0 && compared != null && compared.remaining() == 0,0,singleParcelReview));
        }
        Long countedRemaining = counted.isEmpty() ? day.lastBannerRemaining()
                : Long.valueOf(counted.values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum());
        var progress = day.routeProgress(counted);
        var done = savedCompletionPanel(day,now);
        if (counted.isEmpty() && rows.isEmpty() && countedRemaining == null && done == null) return null;
        String amount = countedRemaining == null ? "잔여 수량 갱신 대기" : "남은 " + orders(countedRemaining);
        String coverage = counted.isEmpty() ? (countedRemaining == null ? "" : "마지막 확인") : !current ? (entire ? "마지막 확인" : "마지막 확인 · 확인한 구역 기준")
                : entire ? "전체 구역" : "확인한 구역 기준";
        var metrics = day.metrics(now,!snapshotOnly);
        String stats = day.paused() ? "일시정지" : "";
        if (day.hasFirstDelivery()) {
            String measured = (day.speedReady(snapshotOnly ? metrics.last() : now)
                    ? "시간당 평균 " + rate(metrics.rate()) : "속도 측정 중")
                    + " · 첫 확인 " + time(metrics.first());
            stats = stats.isEmpty() ? measured : stats + " · " + measured;
        } else if (stats.isEmpty()) stats = (day.beganAfterDeletion() ? "초기화 후 첫 완료 확인 대기" : "첫 배송 대기 중")
                + " · 속도 측정 전";
        boolean latest = current && (!progress.entire() || day.allPositiveRouteVisible(observed));
        Long remaining = bannerRemaining(countedRemaining,progress);
        boolean awaitingLast = observed.values().stream().noneMatch(zone -> zone.remaining() > 0)
                && rows.stream().anyMatch(row -> row.canConfirm() || row.reviewDeferred());
        Long finish = snapshotOnly || done != null || remaining == null || awaitingLast
                ? null : day.estimatedFinish(remaining,now,metrics);
        String etaLine = finish == null ? "" : (!latest ? "마지막 확인 기준 " : progress.entire() ? "" : "확인 구역 ")
                + "예상 배송 완료 " + (DeliveryProgress.date(now).equals(DeliveryProgress.date(finish))
                        ? time(finish) : NEXT.format(Instant.ofEpochMilli(finish)));
        return new Overview(day.date,amount,coverage,stats,etaLine,List.copyOf(rows),
                done != null ? done : makePanel(day,progress,amount,latest,etaLine,metrics,snapshotOnly ? metrics.last() : now),
                finish == null ? null : new VoiceEstimate(day.date,remaining,progress.entire(),metrics.last(),now,finish));
    }

    private static Long bannerRemaining(Long counted,DeliveryProgress.RouteProgress progress) {
        return progress.total() > 0 ? Long.valueOf(progress.remaining()) : counted;
    }

    private static Overview additionalOverview(DeliveryProgress.Day day,Map<String,DeliveryProgress.Zone> observed,
                                                boolean readable,String selected,Set<String> clippedKeys,
                                                ReviewScope reviewScope,long now) {
        var rows = new ArrayList<ZoneRow>();
        for (var entry : day.additional().entrySet()) {
            String key = entry.getKey();
            var load = entry.getValue();
            var card = observed.get(key);
            boolean visible = card != null && card.remaining() == load.remaining();
            boolean missing = card == null && reviewScope.confirmsAbsence(key);
            int review = readable && !clippedKeys.contains(key) && (missing || visible) ? load.toReview(missing) : 0;
            rows.add(new ZoneRow(key,day.zoneNames().getOrDefault(key,"추가 구역"),load.remaining(),
                    readable && visible && key.equals(selected),!readable || !visible,review > 0,false,false,false,null,0,false,review,false));
        }
        String amount = "남은 " + orders(day.additionalRemaining());
        String scope = (rows.stream().anyMatch(ZoneRow::lastKnown) ? "마지막 확인 · " : "") + "확인한 추가 구역 기준";
        var metric = day.metrics(now,false);
        String status = day.paused() ? "일시정지" : "배송 중";
        boolean reviewing = rows.stream().anyMatch(row -> row.additionalReview() > 0);
        if (reviewing || day.additionalRemaining() == 0)
            status = "배송/취소 확인 대기";
        String headline = reviewing && rows.stream().allMatch(ZoneRow::lastKnown)
                ? "처리 확인 대기 · 마지막 확인 " + orders(day.additionalRemaining()) : status+" · "+amount;
        return new Overview(day.date,amount,scope,"","",List.copyOf(rows),
                new Panel("–",null,headline,measuredSpeed(day,metric,metric.last()),
                        "오늘 완료 " + orders(metric.completed()),scope,false),null);
    }

    static String panelPercent(DeliveryProgress.RouteProgress progress) {
        var fraction = panelFraction(progress);
        if (fraction == null) return "–";
        if (fraction == 1.0) return "100%";
        double percent = 100.0*progress.completed()/progress.total();
        int tenths = (int)Math.floor(10*percent);
        String amount = percent < 10 && tenths % 10 != 0 ? tenths/10 + "." + tenths%10
                : String.valueOf(Math.min(99,tenths/10));
        return amount + "%";
    }

    static Double panelFraction(DeliveryProgress.RouteProgress progress) {
        var raw = progress.fraction();
        if (raw == null) return null;
        // The checked scope can be fully delivered before the whole route is verified.
        boolean scopeComplete = progress.remaining() == 0 && progress.completed() == progress.total();
        return progress.complete() || scopeComplete ? 1.0 : Math.min(0.99,raw);
    }

    private static Panel makePanel(DeliveryProgress.Day day,DeliveryProgress.RouteProgress progress,String amount,
                                   boolean latest,String etaLine,DeliveryProgress.Metrics metrics,long asOf) {
        String speed = measuredSpeed(day,metrics,asOf);
        String scope = !latest ? "마지막 확인" : "";
        if (!progress.entire()) scope += (scope.isEmpty() ? "" : " · ") + "확인한 구역 기준";
        if (progress.referenceOnly()) scope += (scope.isEmpty() ? "" : " · ") + "최초 확인 기준";
        String headline = progress.total() == 0 ? amount : progress.completed() > progress.total()
                ? orders(progress.completed()) + " 완료 기록" : completionCount(progress.completed(),progress.total());
        String remaining = progress.total() == 0 ? amount : "남은 " + orders(progress.remaining());
        if (!etaLine.isEmpty()) remaining += " · " + etaLine;
        if (progress.total() > 0 && progress.remainingDecrease() != progress.completed())
            remaining += "\n잔여 감소 " + orders(progress.remainingDecrease()) + " · 완료 기록 " + orders(progress.completed());
        return new Panel(panelPercent(progress),panelFraction(progress),headline,
                day.paused() ? "일시정지 · " + speed : speed,remaining,scope,false);
    }

    static Panel savedCompletionPanel(DeliveryProgress.Day day,long now) {
        var done = day.savedCompletion(now);
        if (done == null) return null;
        var metrics = day.metrics(now,false);
        return new Panel("100%",1.0,"배송 종료 · " + orders(done.count())
                + (done.referenceOnly() ? " (최초 확인 기준)" : ""),measuredSpeed(day,metrics,metrics.last()),
                time(metrics.first()) + " ~ " + time(metrics.last()),"",true);
    }

    static boolean hideCompletedBanner(boolean requested,DeliveryProgress.Day day,long now) {
        return requested && day.savedCompletion(now) != null;
    }

    private static String measuredSpeed(DeliveryProgress.Day day,DeliveryProgress.Metrics metrics,long asOf) {
        return day.speedReady(asOf) ? "시간당 평균 " + String.format(Locale.KOREA,"%,.1f건",metrics.rate())
                : "시간당 평균 측정 전";
    }

    record Banner(State state, String compact, List<String> details, Double gauge, String zoneLine, String schedule,
                  String progressLabel, Double zoneProgress, boolean needsRefresh) {
        String expandedTitle() { return TITLE; }
        boolean showTopAction(boolean outside,boolean manualBrowsing) {
            return !outside && (manualBrowsing || needsRefresh);
        }
        List<String> expandedDetails() {
            if (state != State.PAUSED && state != State.COMPLETE) return details;
            var lines = new ArrayList<String>(details.size() + 1);
            lines.add(compact);
            lines.addAll(details);
            return List.copyOf(lines);
        }
    }

    private static Banner waiting() {
        return new Banner(State.WAITING, WAITING, List.of(FIRST_DELIVERY_HINT), null, "", "", "", null,true);
    }

    static Banner outside(Long remaining) {
        String compact = remaining == null ? "수량 확인 전" : "마지막 확인 " + orders(remaining);
        return new Banner(State.WAITING,compact,List.of(),null,"","","",null,false);
    }

    static Banner unreadable(boolean paused) {
        return new Banner(paused ? State.PAUSED : State.ACTIVE, paused ? "일시정지 · 갱신 대기" : "갱신 대기",
                List.of("배달완료 화면 확인 · 구역 카드 읽기 대기", "구역 목록이 바뀌면 다시 확인해요."),
                null, "", "", "", null,true);
    }

    static Banner refreshing(int count) {
        String title = "구역 확인 중 · " + count + "개 확인";
        return new Banner(State.WAITING, title, List.of(title, "화면을 터치하면 갱신을 멈춰요."),
                null, "", "", "", null,false);
    }

    static Banner manualBrowsing(DeliveryZoneSweep.Result result) {
        String progress = result.zones().isEmpty() ? "구역 읽기 대기"
                : "확인한 구역 기준 · " + result.zones().size() + "구역 · 남은 " + orders(result.remaining());
        String compact = result.zones().isEmpty() ? "수동 훑기 · 읽기 대기"
                : result.zones().size() + "개 구역 · 남은 " + orders(result.remaining());
        return new Banner(State.WAITING,compact,List.of(progress,"위의 카드 줄을 손으로 밀고, 숫자가 바뀔 때까지 잠깐 멈춰 주세요."),
                null,"","","",null,false);
    }

    static Banner manualFinished(DeliveryZoneSweep.Result result, DeliveryProgress.Day day, long now) {
        return manualFinished(result,day,now,true);
    }

    static Banner manualFinished(DeliveryZoneSweep.Result result, DeliveryProgress.Day day, long now, boolean current) {
        result = day.currentSweep(result);
        var original = refreshed(result,day,now,current);
        if (result.zones().isEmpty()) return original;
        var details = new ArrayList<>(original.details());
        if (current && !result.entire()) details.set(0,(day.paused() ? "일시정지 · " : "")
                + "확인한 구역 기준 · 남은 " + orders(result.remaining()));
        details.set(1,"수동 훑기 · " + result.zones().size() + "개 구역 확인"
                + (!current && !result.entire() ? " · 확인한 구역 기준" : ""));
        return new Banner(original.state(),current ? details.get(0) : original.compact(),List.copyOf(details),null,"","","",null,
                original.needsRefresh());
    }

    static Banner refreshed(DeliveryZoneSweep.Result result, DeliveryProgress.Day day, long now) {
        return refreshed(result,day,now,true);
    }

    static boolean sweepCountIsCurrent(DeliveryZoneSweep.Result saved, DeliveryProgress.Observation live) {
        if (saved.zones().isEmpty() || !live.stable()) return false;
        if (saved.entire() && live.sample().zones().entrySet().stream()
                .anyMatch(entry -> entry.getValue().remaining() > 0 && !saved.zones().containsKey(entry.getKey()))) return false;
        for (var entry : saved.zones().entrySet()) {
            var visible = live.sample().zones().get(entry.getKey());
            // A previously verified zero does not inflate the saved aggregate if its card leaves.
            if (visible == null ? entry.getValue().remaining() != 0
                    : visible.remaining() != entry.getValue().remaining()) return false;
        }
        return true;
    }

    static Banner refreshed(DeliveryZoneSweep.Result result, DeliveryProgress.Day day, long now, boolean current) {
        result = day.currentSweep(result);
        if (result.zones().isEmpty()) {
            String title = "구역을 읽지 못했어요 · 다시 갱신";
            return new Banner(State.WAITING, title, List.of(title, "배달완료 화면 확인 · 읽은 구역 0개"),
                    null, "", "", "", null,true);
        }
        String orders = orders(result.remaining());
        String title = !result.entire() ? "일부 구역 · 남은 " + orders
                : waitingCount(day,true,result.remaining());
        if (day.paused()) title = "일시정지 · " + title;
        var details = new ArrayList<String>();
        if (!current) title = (day.paused() ? "일시정지 · " : "") + "마지막 확인 " + orders;
        details.add(current ? title : (day.paused() ? "일시정지 · " : "") + "마지막 확인 수량 · 남은 " + orders);
        details.add("갱신 기준 · " + result.zones().size() + "개 구역 확인");
        if (!day.hasFirstDelivery()) {
            details.add("배송 속도 · 측정 전");
            if (!day.paused()) details.add(current ? "예상 마감 · 측정 전" : "예상 마감 · 갱신 대기");
        } else {
            details.add(day.speedReady(now) ? "시간당 평균 " + rate(day.metrics(now,true).rate()) : "배송 속도 · 측정 전");
            details.add(firstDeliveryLabel(day) + " " + time(day.metrics(now,true).first()));
            if (!day.paused() && !current) details.add("예상 마감 · 갱신 대기");
            else if (!day.paused()) {
                Long eta = day.eta(new DeliveryProgress.Sample(result.zones(),result.entire(),false),now);
                details.add(eta == null ? "예상 마감 · 측정 전" : (result.entire() ? "예상 마감 " : "확인 구역 예상 마감 ")
                        + (DeliveryProgress.date(now).equals(DeliveryProgress.date(eta)) ? time(eta) : NEXT.format(Instant.ofEpochMilli(eta))));
            }
        }
        return new Banner(State.ACTIVE, title, List.copyOf(details), null, "", "", "", null,!current);
    }

    static Banner checking(DeliveryProgress.Day day, DeliveryProgress.Sample sample, long now) {
        if (!day.paused() && !day.hasFirstDelivery() && !day.hasKnownRemaining()
                && sample.zones().values().stream().noneMatch(zone -> zone.remaining() > 0)) return waiting();
        if (!day.paused() && day.hasFirstDelivery() && day.finished()
                && sample.zones().values().stream().noneMatch(zone -> zone.remaining() > 0)) {
            return banner(day, sample, null, "", "", now);
        }
        if (!day.hasFirstDelivery() && !sample.zones().isEmpty()) {
            // Display the current readable snapshot without registering a completion or
            // changing the persisted baseline before the watcher confirms it.
            long remaining = sample.zones().values().stream().mapToLong(DeliveryProgress.Zone::remaining).sum();
            String compact = waitingCount(day,sample.allZones(),remaining);
            var details = new ArrayList<String>();
            details.add(coverageLabel(sample.allZones(), sample.zones().size(), remaining));
            details.add("배송 속도 · 측정 전");
            if (!day.paused()) details.add("예상 마감 · 측정 전");
            return new Banner(day.paused() ? State.PAUSED : State.ACTIVE,
                    day.paused() ? "일시정지 · " + compact : compact, List.copyOf(details), null, "", "", "", null,true);
        }
        Long previous = day.lastConfirmedRemaining(sample);
        String compact = previous == null ? "수량 확인 중" : "마지막 확인 " + orders(previous);
        return new Banner(day.paused() ? State.PAUSED : State.ACTIVE,
                day.paused() ? "일시정지 · " + compact : compact,
                List.of("구역 카드의 남은 수량을 확인하고 있어요."), null, "", "", "", null,true);
    }

    static Banner banner(DeliveryProgress.Day day, DeliveryProgress.Sample sample,
                         DeliveryProgress.Zone selected, String name, String schedule, long now) {
        var scope = day.scope(sample);
        if (!day.paused() && !day.hasFirstDelivery() && scope.remaining() == 0) return waiting();
        var metrics = day.metrics(now, true);
        State state = day.paused() ? State.PAUSED
                : day.finished() && day.hasFirstDelivery() && scope.remaining() == 0 ? State.COMPLETE : State.ACTIVE;
        boolean allCounts = sample.allZones();
        String count = waitingCount(day,allCounts,scope.remaining());
        String compact = day.paused() ? "일시정지 · " + (allCounts ? count : "남은 " + orders(scope.remaining()) + " (확인)")
                : state == State.COMPLETE ? "배송 완료" : count;
        var details = new ArrayList<String>();
        Double gauge = null;
        Double zoneProgress = null;
        String zoneLine = "", progressLabel = "";
        if (selected != null) {
            zoneLine = name + " · 남은 " + orders(selected.remaining());
            if (selected.initial() != null && selected.initial() > 0) {
                int completed = selected.initial() - selected.remaining();
                double fraction = (double)completed / selected.initial();
                progressLabel = completed + " / " + orders(selected.initial()) + " 완료 · " + Math.round(100 * fraction) + "%";
                zoneProgress = fraction;
                gauge = fraction;
            } else details.add("현재 구역 초기 수량 확인 불가");
        } else details.add("선택 구역 확인 불가");
        if (scope.entire()) {
            long initial = scope.initial();
            String percent = initial > 0 ? " · " + Math.round(100.0 * (initial - scope.remaining()) / initial) + "%" : "";
            details.add("전체 남은 " + orders(scope.remaining()) + percent);
            if (gauge == null && initial > 0) gauge = (double)(initial - scope.remaining()) / initial;
        } else details.add(coverageLabel(allCounts, scope.areaCount(), scope.remaining()));
        if (!day.hasFirstDelivery()) {
            details.add("배송 속도 · 측정 전");
            if (!day.paused()) details.add("예상 마감 · 측정 전");
        } else {
            details.add(day.speedReady(now) ? "시간당 평균 " + rate(metrics.rate()) : "속도 측정 중");
            details.add("최근 60분 완료 " + orders(day.recent(now)));
            details.add(firstDeliveryLabel(day) + " " + time(metrics.first()));
        }
        if (!day.paused() && day.hasFirstDelivery()) {
            Long eta = day.eta(sample, now);
            if (eta != null) details.add((scope.entire() ? "전체 예상 마감 " : "확인 구역 예상 마감 ")
                    + (DeliveryProgress.date(now).equals(DeliveryProgress.date(eta)) ? time(eta) : NEXT.format(Instant.ofEpochMilli(eta))));
            else if (!day.finished()) details.add("마감 계산 대기");
        }
        return new Banner(state, compact, List.copyOf(details), gauge, zoneLine, selected == null ? "" : schedule,
                progressLabel, zoneProgress, state != State.COMPLETE && sample.zones().isEmpty());
    }

    private static String countLabel(boolean all, long remaining) {
        return (all ? "남은 " : "확인 ") + orders(remaining);
    }

    private static String waitingCount(DeliveryProgress.Day day,boolean all,long remaining) {
        if (!day.hasFirstDelivery() && day.departure().source() == DeliveryProgress.DepartureSource.INITIAL_SWEEP)
            return "첫 배송 대기 중 · " + (all ? "남은 " : "확인한 구역 · 남은 ") + orders(remaining);
        return countLabel(all,remaining);
    }

    static String firstDeliveryLabel(DeliveryProgress.Day day) {
        return day.missedStart() ? "첫 확인 배송 시각" : "첫 배송 시각";
    }

    private static String coverageLabel(boolean all, int zones, long remaining) {
        return (all ? "전체" : "확인된 " + zones + "개 구역") + " · 남은 " + orders(remaining);
    }

    static List<String> comparison(DeliveryProgress.Day day) {
        var status = day.comparison();
        String departed = departureLabel(day.departure());
        String completed = "배송완료 " + orders(status.completed()) + (day.missedStart() ? " (확인분)" : "");
        String line = departed + " · " + completed;
        if (status.difference() != null) {
            long difference = status.difference();
            line += " · 차이 " + (difference > 0 ? "+" : difference < 0 ? "−" : "") + orders(Math.abs(difference));
        }
        var result = new ArrayList<String>();
        result.add(line);
        if (status.withoutDeparture() != null)
            result.add("배송출발 미전송 상태로 완료 " + orders(status.withoutDeparture()));
        else if (status.difference() != null && status.difference() != 0)
            result.add("수량 차이 " + orders(Math.abs(status.difference())) + " · 원인 미확인");
        else if (day.finished() && status.departed() != null && day.missedStart())
            result.add("SM비서가 켜지기 전 배송분이 빠져 있어 전체 수량 차이를 확정할 수 없어요.");
        return List.copyOf(result);
    }

    static String departureLabel(DeliveryProgress.Departure value) {
        if (value.count() == null) return "출발 건수 확인 불가";
        return "배송출발 " + orders(value.count()) + switch (value.source()) {
            case DIRECT -> " (직접 입력)";
            case INITIAL_SWEEP -> " · 최초 집계 기준";
            case UNKNOWN -> "";
        };
    }

    static String speedBasis(DeliveryProgress.Day day,long now) {
        var metrics = day.metrics(now,true);
        return "평균 속도 기준 · 완료 " + orders(metrics.workingCompleted()) + " · 휴식 제외 "
                + String.format(Locale.ROOT,"%.3f초",metrics.workMs()/1_000.0)
                + (day.speedReady(now) ? " · " + rate(metrics.rate()) : " · 측정 전");
    }

    static String time(long timestamp) { return timestamp == 0 ? "확인 전" : TIME.format(Instant.ofEpochMilli(timestamp)); }
    static String orders(long n) { return String.format(Locale.KOREA, "%,d건", n); }
    private static String completionCount(long completed,long total) {
        return completed + " / " + orders(total) + " 완료";
    }
    static String rate(double n) { return String.format(Locale.KOREA, "%,.1f건/시간", n); }
    static String duration(long ms) {
        if (ms > 0 && ms < 60_000) return "1분 미만";
        long minutes = ms / 60_000;
        return minutes / 60 + "시간 " + minutes % 60 + "분";
    }

    private DeliveryProgressText() {}
}
