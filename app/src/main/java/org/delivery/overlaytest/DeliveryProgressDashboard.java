package org.delivery.overlaytest;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;

final class DeliveryProgressDashboard {
    static final int WEEKDAY_DAYS = 28;
    static final String INSUFFICIENT = "기록 부족", UNKNOWN = "확인 전";
    static final String NO_RECORD = "이 날짜에는 배송 기록이 없어요";
    static final String NO_PERIOD_RECORD = "아직 배송 기록이 없어요";
    enum Action { NONE, PAUSE, RESUME }
    record Today(String status, Action action, boolean waiting) {}
    record Summary(List<String> values, List<String> times) {}
    record PeriodSummary(boolean hasRecord, String completed, String rate) {}
    record Weekday(DayOfWeek day, long volume, int volumeDays, long speedCount, long speedMs, int speedDays,
                   int partialDays, int partialSpeedDays) {
        String title() { return day.getDisplayName(java.time.format.TextStyle.FULL, Locale.KOREA); }
        String volumeLine() {
            return "하루 평균 " + (volumeDays == 0 ? INSUFFICIENT : number((double) volume / volumeDays) + "건");
        }
        String speedLine() {
            return "시간당 " + (speedDays == 0 ? INSUFFICIENT : number(speedCount * 3_600_000.0 / speedMs) + "건");
        }
        String basisLine() {
            return "물량 " + volumeDays + "일 · 속도 " + speedDays + "일 기준";
        }
        String partialLine() {
            if (partialDays == 0) return "";
            if (partialSpeedDays == 0) return "도중부터 기록한 날 " + partialDays + "일 · 물량·속도 미포함";
            return "도중부터 기록한 날 " + partialDays + "일 · 그중 " + partialSpeedDays + "일의 유효 구간만 속도에 포함";
        }
    }

    static Today today(boolean enabled, DeliveryProgress.Day day) {
        String banner = enabled ? "배너 켜짐" : "배너 꺼짐";
        boolean waiting = !day.hasFirstDelivery();
        if (day.paused() && day.detected()) return new Today(banner + " · 휴식 중", Action.RESUME, waiting);
        if (waiting) return new Today(enabled ? banner + " · " + DeliveryProgressText.WAITING : banner,
                enabled && day.hasKnownRemaining() && !day.finished() ? Action.PAUSE : Action.NONE, true);
        if (day.finished()) return new Today(banner + " · 배송 완료", Action.NONE, false);
        return new Today(banner + " · " + (enabled ? "배송 중" : "배송 기록 있음"),
                enabled ? Action.PAUSE : Action.NONE, false);
    }

    static boolean hasDisplayRecord(DeliveryProgress.Day day) {
        // A zero-only placeholder may already be saved. It is not a measured delivery day.
        return day.hasKnownRemaining() || day.hasFirstDelivery() || day.hasReconciliation();
    }

    static PeriodSummary period(List<DeliveryProgress.Day> days, long now) {
        boolean hasRecord = days.stream().anyMatch(DeliveryProgressDashboard::hasDisplayRecord);
        if (!hasRecord) return new PeriodSummary(false, "기록 없음", "");
        var data = DeliveryProgress.aggregate(days, now);
        String completed = data.completed() > 0 ? DeliveryProgressText.orders(data.completed()) : "완료 확인 전";
        long measured = 0, duration = 0;
        LocalDate today = DeliveryProgress.date(now);
        for (var day : days) {
            boolean live = today.equals(day.date);
            var value = day.metrics(now,live);
            if (!day.speedReady(live ? now : value.last())) continue;
            measured += value.workingCompleted();
            duration += value.workMs();
        }
        return new PeriodSummary(true, completed, duration > 0 && measured > 0
                ? "평균 " + DeliveryProgressText.rate(measured * 3_600_000.0 / duration) : "");
    }

    static Summary summary(DeliveryProgress.Day day, long now, boolean live) {
        var data = day.metrics(now, live);
        String completed = data.completed() > 0 || day.detected() && !day.missedStart()
                ? DeliveryProgressText.orders(data.completed()) : UNKNOWN;
        boolean measured = data.first() != 0;
        String duration = measured ? compactDuration(data.workMs()) : UNKNOWN;
        String speed = day.speedReady(live ? now : data.last())
                ? DeliveryProgressText.rate(data.rate()).replace("/시간", "") : INSUFFICIENT;
        return new Summary(List.of(completed, duration, speed),
                List.of(DeliveryProgressText.time(data.first()), DeliveryProgressText.time(data.last()),
                        measured ? compactDuration(data.breakMs()) : UNKNOWN));
    }

    static List<Weekday> weekdays(List<DeliveryProgress.Day> days, long now) {
        LocalDate today = DeliveryProgress.date(now), from = today.minusDays(WEEKDAY_DAYS - 1L);
        var values = new EnumMap<DayOfWeek, long[]>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) values.put(day, new long[7]);
        var seen = new java.util.HashSet<LocalDate>();
        for (DeliveryProgress.Day day : days) {
            if (day.date.isBefore(from) || day.date.isAfter(today) || !seen.add(day.date) || !day.detected()) continue;
            var counters = values.get(day.date.getDayOfWeek());
            long completed = day.metrics(now, false).completed();
            if (day.missedStart()) counters[5]++;
            else if (day.finished() && completed > 0) { counters[0] += completed; counters[1]++; }
            var speed = day.verifiedWeekdaySpeed(now);
            if (speed.workMs() <= 0) continue;
            counters[2] += speed.completed();
            counters[3] += speed.workMs();
            counters[4]++;
            if (day.missedStart()) counters[6]++;
        }
        var result = new ArrayList<Weekday>(7);
        for (DayOfWeek day : DayOfWeek.values()) {
            long[] a = values.get(day);
            result.add(new Weekday(day, a[0], (int)a[1], a[2], a[3], (int)a[4], (int)a[5], (int)a[6]));
        }
        return List.copyOf(result);
    }

    private static String compactDuration(long ms) {
        if (ms >= 3_600_000) return ms / 60_000 % 60 == 0 ? (ms / 3_600_000) + "시간" : DeliveryProgressText.duration(ms);
        if (ms > 0 && ms < 60_000) return "1분 미만";
        return (ms / 60_000) + "분";
    }

    private static String number(double value) {
        return String.format(Locale.KOREA, "%,.1f", value).replaceFirst("\\.0$", "");
    }

    private DeliveryProgressDashboard() {}
}
