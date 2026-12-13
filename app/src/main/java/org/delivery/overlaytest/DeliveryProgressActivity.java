package org.delivery.overlaytest;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;

/** Today controls and a day-by-day history of numeric delivery observations. */
public final class DeliveryProgressActivity extends Activity {
    static final String HISTORY = "delivery.progress.history";
    private DashboardUi ui;
    private DeliveryProgressStore store;
    private boolean history;
    private LocalDate selected;
    private YearMonth month;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        store = DeliveryProgressStore.get(this);
        history = state == null ? getIntent().getBooleanExtra(HISTORY, false) : state.getBoolean(HISTORY);
        LocalDate today = DeliveryProgress.date(System.currentTimeMillis());
        selected = state == null ? today : LocalDate.parse(state.getString("selected", today.toString()));
        month = YearMonth.from(selected);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(HISTORY, history);
        state.putString("selected", selected.toString());
    }

    private void render() {
        long now = System.currentTimeMillis();
        LocalDate today = DeliveryProgress.date(now);
        store.today(now);
        var root = column();
        root.setBackgroundColor(ui.background);
        root.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        var header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header);
        button(header, "뒤로", ui.tonal, ui.ink, this::finish);
        TextView title = text(header, history ? "배송 기록" : "오늘 배송", 22, ui.ink);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(ui.dp(12), 0, 0, 0);
        var modes = new LinearLayout(this);
        root.addView(modes);
        var todayButton = button(modes, "오늘 배송", history ? ui.tonal : DashboardUi.NAVY,
                history ? ui.ink : android.graphics.Color.WHITE, () -> { history = false; render(); });
        var historyButton = button(modes, "배송 기록", history ? DashboardUi.NAVY : ui.tonal,
                history ? android.graphics.Color.WHITE : ui.ink, () -> { history = true; render(); });
        for (Button button : java.util.List.of(todayButton, historyButton)) {
            var slot = new LinearLayout.LayoutParams(0, -2, 1);
            slot.setMargins(ui.dp(3), ui.dp(8), ui.dp(3), ui.dp(8));
            button.setLayoutParams(slot);
        }
        var scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var page = column();
        page.setPadding(0, 0, 0, ui.dp(16));
        scroll.addView(page);
        setContentView(root);
        if (history) {
            periods(page, now, today);
            calendar(page, today, now);
            summary(page, store.day(selected), now, selected.equals(today));
        } else {
            var day = store.today(now);
            var box = card(page);
            boolean enabled = AddonState.preferences(this).getBoolean(DeliveryProgressStore.ENABLED, false);
            bold(box, day.paused() ? "일시정지 중" : enabled ? "배송 진행 관측" : "배송 진행 배너 꺼짐", 17);
            text(box, day.paused() ? "쉬는 중 확인된 완료 건수는 기록하되 평균 속도에는 넣지 않아요."
                    : "배달완료 화면에서 확인한 남은 수량 감소를 배송 기록에 남겨요.", 13, ui.muted);
            var actions = new LinearLayout(this);
            box.addView(actions);
            Button pause = button(actions, "일시정지", ui.tonal, ui.ink, () -> changePause(true));
            Button resume = button(actions, "재개", DashboardUi.NAVY, android.graphics.Color.WHITE, () -> changePause(false));
            pause.setEnabled(enabled && !day.paused() && !day.finished());
            resume.setEnabled(day.paused());
            summary(page, day, now, true);
        }
        if (store.saveError()) text(page, "기기 배송 기록을 읽거나 저장하지 못했습니다.", 13, ui.warning);
    }

    private void changePause(boolean pause) {
        long now = System.currentTimeMillis();
        var day = store.today(now);
        if (pause ? day.pause(now) : day.resume(now)) store.save(day);
        render();
    }

    private void periods(LinearLayout page, long now, LocalDate today) {
        var box = card(page);
        bold(box, "이번 주 · 이번 달", 17);
        period(box, "이번 주", DeliveryProgress.aggregate(store.range(DeliveryProgress.firstOfWeek(today), today), now));
        period(box, "이번 달", DeliveryProgress.aggregate(store.range(today.withDayOfMonth(1), today), now));
        text(box, "합계와 속도는 확인된 기록 기준이에요.", 12, ui.muted);
    }

    private void period(LinearLayout box, String name, DeliveryProgress.Period values) {
        text(box, name + "  " + DeliveryProgressText.orders(values.completed()) + " · 평균 "
                + (values.workMs() == 0 || values.workingCompleted() == 0 ? "측정 전" : DeliveryProgressText.rate(values.rate())),
                14, ui.ink);
    }

    private void calendar(LinearLayout page, LocalDate today, long now) {
        var box = card(page);
        var bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(bar);
        var previous = button(bar, "〈", ui.tonal, ui.ink, () -> goMonth(-1, today));
        previous.setContentDescription("이전 달");
        previous.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView date = text(bar, month.getYear() + "년 " + month.getMonthValue() + "월", 17, ui.ink);
        date.setGravity(Gravity.CENTER);
        date.setTypeface(null, android.graphics.Typeface.BOLD);
        date.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        var next = button(bar, "〉", ui.tonal, ui.ink, () -> goMonth(1, today));
        next.setContentDescription("다음 달");
        next.setEnabled(month.isBefore(YearMonth.from(today)));
        next.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        var markers = new LinkedHashMap<LocalDate, Boolean>();
        for (var day : store.range(month.atDay(1), month.atEndOfMonth()))
            if (day.metrics(now, false).completed() > 0) markers.put(day.date, day.partial());
        var weekdays = new LinearLayout(this);
        box.addView(weekdays);
        for (String label : new String[]{"일", "월", "화", "수", "목", "금", "토"}) {
            TextView day = text(weekdays, label, 12, ui.muted);
            day.setGravity(Gravity.CENTER);
            day.setLayoutParams(new LinearLayout.LayoutParams(0, ui.dp(26), 1));
        }
        int offset = month.atDay(1).getDayOfWeek().getValue() % 7;
        LinearLayout row = null;
        for (int i = 0; i < (offset + month.lengthOfMonth() + 6) / 7 * 7; i++) {
            if (i % 7 == 0) { row = new LinearLayout(this); box.addView(row); }
            int number = i - offset + 1;
            var slot = new LinearLayout.LayoutParams(0, ui.dp(48), 1);
            if (number < 1 || number > month.lengthOfMonth()) {
                row.addView(new android.view.View(this), slot);
                continue;
            }
            LocalDate day = month.atDay(number);
            boolean done = markers.containsKey(day), partial = Boolean.TRUE.equals(markers.get(day)), active = selected.equals(day);
            int color = active ? android.graphics.Color.WHITE : done ? ui.info : ui.ink;
            var pick = button(row, number + (done ? partial ? "\n◐" : "\n●" : ""), active ? DashboardUi.NAVY : ui.surface, color,
                    () -> { selected = day; render(); });
            pick.setTextSize(12);
            pick.setPadding(0, 0, 0, 0);
            pick.setMinWidth(0);
            pick.setLayoutParams(slot);
            pick.setContentDescription(day + (done ? partial ? " 부분 기록" : " 배송 기록 있음" : " 배송 기록 없음")
                    + (active ? " 선택됨" : ""));
            pick.setEnabled(!day.isAfter(today));
        }
        text(box, "● 배송 기록   ◐ 부분 기록", 12, ui.muted);
    }

    private void goMonth(int delta, LocalDate today) {
        month = month.plusMonths(delta);
        selected = month.equals(YearMonth.from(today)) ? today : month.atDay(1);
        render();
    }

    private void summary(LinearLayout page, DeliveryProgress.Day day, long now, boolean live) {
        var box = card(page);
        bold(box, day.date.toString() + (day.partial() ? " · 부분 기록" : ""), 17);
        var data = day.metrics(now, live);
        if (data.completed() == 0) text(box, "확인된 배송완료 기록이 없습니다.", 14, ui.muted);
        text(box, "첫 배송 시각  " + DeliveryProgressText.time(data.first()), 14, ui.ink);
        text(box, "마지막 배송 시각  " + DeliveryProgressText.time(data.last()), 14, ui.ink);
        text(box, "완료 건수  " + DeliveryProgressText.orders(data.completed()), 14, ui.ink);
        text(box, "실제 배송 시간  " + DeliveryProgressText.duration(data.workMs()), 14, ui.ink);
        text(box, "휴식 시간  " + DeliveryProgressText.duration(data.breakMs()), 14, ui.ink);
        text(box, "시간당 평균  " + (data.workMs() == 0 || data.workingCompleted() == 0
                ? "측정 전" : DeliveryProgressText.rate(data.rate())), 14, ui.ink);
        if (history) for (String line : DeliveryProgressText.comparison(day)) text(box, line, 13, ui.muted);
    }

    private LinearLayout card(LinearLayout parent) {
        var view = column();
        view.setBackground(ui.shape(ui.surface, 16, true));
        view.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        var slot = new LinearLayout.LayoutParams(-1, -2);
        slot.bottomMargin = ui.dp(10);
        parent.addView(view, slot);
        return view;
    }

    private TextView text(LinearLayout parent, String value, int size, int color) {
        var text = new TextView(this);
        text.setText(value);
        text.setTextColor(color);
        text.setTextSize(size);
        text.setPadding(0, ui.dp(4), 0, ui.dp(4));
        parent.addView(text, new LinearLayout.LayoutParams(-2, -2));
        return text;
    }

    private void bold(LinearLayout parent, String value, int size) {
        text(parent, value, size, ui.ink).setTypeface(null, android.graphics.Typeface.BOLD);
    }

    private Button button(LinearLayout parent, String value, int fill, int ink, Runnable action) {
        var button = new Button(this);
        button.setText(value);
        ui.action(button, ink, fill, true);
        button.setOnClickListener(v -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(-2, -2));
        return button;
    }

    private LinearLayout column() {
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
}
