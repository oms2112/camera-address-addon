package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Locale;

/** Today controls and a day-by-day view of the saved delivery ledger. */
public final class DeliveryProgressActivity extends Activity {
    private static final String[] METRICS = {"완료 건수", "실제 배송 시간", "시간당 평균"};
    // This screen uses a light palette without changing any other dashboard screen.
    private static final int BACKGROUND = 0xFFF7F8FA, SURFACE = 0xFFFFFFFF, OUTLINE = 0xFFE5E7EB,
            INK = 0xFF1F2937, MUTED = 0xFF4B5563, TONAL = 0xFFF3F4F6,
            SELECTED = 0xFFEAF1FF, RECORD = 0xFF2563EB,
            WARNING = 0xFF9A430B, SUCCESS = 0xFF166534;
    private DashboardUi ui;
    private DeliveryProgressStore store;
    private SharedPreferences settings;
    private final SharedPreferences.OnSharedPreferenceChangeListener settingsChanged = (prefs, key) -> {
        if (DeliveryProgressStore.ENABLED.equals(key) && !this.history && !this.settingsTab) render(false, true);
    };
    private boolean history, weekdayOpen, settingsTab;
    private LocalDate selected;
    private YearMonth month;
    private ScrollView pageScroll;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store = DeliveryProgressStore.get(this);
        settings = AddonState.preferences(this);
        history = state != null && state.getBoolean("history");
        settingsTab = state != null && state.getBoolean("settings");
        weekdayOpen = state != null && state.getBoolean("weekdays");
        LocalDate today = DeliveryProgress.date(System.currentTimeMillis());
        selected = state == null ? today : LocalDate.parse(state.getString("selected", today.toString()));
        month = YearMonth.from(selected);
    }

    @Override protected void onStart() {
        super.onStart();
        settings.registerOnSharedPreferenceChangeListener(settingsChanged);
    }

    @Override protected void onStop() {
        settings.unregisterOnSharedPreferenceChangeListener(settingsChanged);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        render(false, true);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("history", history);
        state.putBoolean("settings", settingsTab);
        state.putBoolean("weekdays", weekdayOpen);
        state.putString("selected", selected.toString());
    }

    private void render(boolean showDate, boolean keepScroll) {
        int scrollY = keepScroll && pageScroll != null ? pageScroll.getScrollY() : 0;
        long now = System.currentTimeMillis();
        LocalDate today = DeliveryProgress.date(now);
        var current = store.today(now);
        var root = column();
        root.setBackgroundColor(BACKGROUND);
        root.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        // Same layout as the shared sub-page header, in this page's fixed light colors.
        var header = row(root);
        var back = headerText(header, "뒤로");
        back.setContentDescription("뒤로 가기");
        back.setOnClickListener(v -> finish());
        TextView title = text(header, DeliveryProgressText.TITLE, 22, INK);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        var balance = headerText(header, "뒤로");
        balance.setVisibility(View.INVISIBLE);
        balance.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var tabs = row(root);
        tabs.setGravity(Gravity.TOP);
        tab(tabs, "오늘 배송", !history && !settingsTab, () -> { history = settingsTab = false; render(false, false); });
        tab(tabs, "배송 기록", history && !settingsTab, () -> { history = true; settingsTab = false; render(false, false); });
        tab(tabs, "설정", settingsTab, () -> { settingsTab = true; render(false, false); });
        var scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var page = column();
        page.setPadding(0, 0, 0, ui.dp(16));
        scroll.addView(page);
        pageScroll = scroll;
        setContentView(root);

        LinearLayout detail = null;
        if (settingsTab) bannerSettings(page);
        else if (history) {
            periods(page, today, now);
            calendar(page, today, now);
            var day = store.day(selected);
            detail = card(page);
            if (DeliveryProgressDashboard.hasDisplayRecord(day)) {
                summary(detail, day, now, selected.equals(today), true);
                fullAction(detail,"이날 기록 삭제",TONAL,WARNING,() -> confirmDelete(day.date));
            }
            else text(detail, DeliveryProgressDashboard.NO_RECORD, 15, MUTED);
            weekdays(page, today, now);
        } else today(page, current, now);
        if (store.saveError()) text(page, "기기 배송 기록을 읽거나 저장하지 못했습니다.", 13, WARNING);
        if (showDate && detail != null) {
            View anchor = detail;
            scroll.post(() -> scroll.smoothScrollTo(0, anchor.getTop()));
        } else if (scrollY != 0) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    /** The banner switches and background, moved here from the main screen's 기능 설정. */
    private void bannerSettings(LinearLayout page) {
        var box = card(page);
        bold(box, "배송 현황 표시", 17);
        text(box, "배송 진행률과 남은 물량을 기록하고 배너로 표시합니다. 끄면 배송 현황 추적과 배너 표시를 중지합니다.", 12, MUTED);
        setting(box, "배송 현황 사용", DeliveryProgressStore.ENABLED, DeliveryProgressStore.bannerEnabled(settings));
        setting(box, "배송 완료 시 배너 숨기기", DeliveryProgressStore.HIDE_COMPLETED_BANNER,
                DeliveryProgressStore.hideCompletedBanner(settings));
        setting(box, "배달완료 화면에서만 배너 표시", DeliveryProgressStore.DELIVERY_SCREEN_ONLY,
                DeliveryProgressStore.deliveryScreenOnly(settings));

        var look = card(page);
        String key = DeliveryProgressStore.BACKGROUND_TRANSPARENCY;
        int saved = DeliveryProgressText.transparency(settings.getInt(key, DeliveryProgressText.DEFAULT_TRANSPARENCY));
        var title = text(look, "", 17, INK);
        title.setTypeface(null, Typeface.BOLD);
        var slider = new android.widget.SeekBar(this);
        slider.setMax(DeliveryProgressText.MAX_TRANSPARENCY);
        slider.setProgress(saved);
        slider.setMinHeight(ui.dp(48));
        slider.setContentDescription("배너 배경 투명도");
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(RECORD));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(RECORD));
        look.addView(slider, new LinearLayout.LayoutParams(-1, ui.dp(48)));
        text(look, "미리보기 · 글씨와 게이지, 버튼은 그대로 보여요.", 12, MUTED);
        var plate = new LinearLayout(this);
        plate.setGravity(Gravity.CENTER_VERTICAL);
        plate.setPadding(ui.dp(9), ui.dp(8), ui.dp(9), ui.dp(8));
        plate.setBackground(ui.shape(0xFFE5E7EB, 12, false));
        var ring = new TextView(this);
        ring.setText("60%");
        ring.setTextSize(16);
        ring.setTextColor(0xFFFFD34E);
        ring.setTypeface(null, Typeface.BOLD);
        ring.setGravity(Gravity.CENTER);
        plate.addView(ring, new LinearLayout.LayoutParams(ui.dp(58), ui.dp(58)));
        var panel = column();
        panel.setPadding(ui.dp(9), ui.dp(6), ui.dp(9), ui.dp(6));
        var panelSize = new LinearLayout.LayoutParams(0, -2, 1);
        panelSize.setMarginStart(ui.dp(8));
        plate.addView(panel, panelSize);
        var sample = new TextView(this);
        sample.setText("24 / 40건 완료");
        sample.setTextSize(13);
        sample.setTextColor(0xFFF9FAFB);
        sample.setTypeface(null, Typeface.BOLD);
        panel.addView(sample, new LinearLayout.LayoutParams(-2, -2));
        var gauge = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        gauge.setIndeterminate(false);
        gauge.setMax(100);
        gauge.setProgress(60);
        gauge.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFFFD34E));
        gauge.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF66696E));
        gauge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.addView(gauge, new LinearLayout.LayoutParams(-1, ui.dp(8)));
        var action = new TextView(this);
        action.setText("완료 확인");
        action.setTextSize(12);
        action.setTextColor(0xFF232524);
        action.setTypeface(null, Typeface.BOLD);
        action.setGravity(Gravity.CENTER);
        action.setPadding(ui.dp(6), ui.dp(3), ui.dp(6), ui.dp(3));
        action.setBackground(ui.shape(0xFFFFD34E, 6, false));
        var actionSize = new LinearLayout.LayoutParams(-2, -2);
        actionSize.topMargin = ui.dp(3);
        panel.addView(action, actionSize);
        var plateSize = new LinearLayout.LayoutParams(-1, -2);
        plateSize.topMargin = ui.dp(4);
        look.addView(plate, plateSize);
        java.util.function.IntConsumer preview = value -> {
            title.setText("배너 배경 투명도 " + value + "%");
            int color = DeliveryProgressText.bannerBackground(value);
            var circle = ui.shape(color, 40, false);
            circle.setStroke(ui.dp(3), 0xFFFFD34E);
            ring.setBackground(circle);
            panel.setBackground(ui.shape(color, 10, false));
        };
        preview.accept(saved);
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int value, boolean fromUser) {
                preview.accept(value);
                if (fromUser) settings.edit().putInt(key, value).apply();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {}
        });
    }

    private void setting(LinearLayout parent, String label, String key, boolean checked) {
        var toggle = new android.widget.Switch(this);
        toggle.setText(label);
        ui.toggle(toggle);
        // This screen keeps a light palette in dark mode too.
        toggle.setTextColor(INK);
        toggle.setTextSize(16);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener((button, on) -> settings.edit().putBoolean(key, on).apply());
        parent.addView(toggle, new LinearLayout.LayoutParams(-1, ui.dp(56)));
    }

    private void confirmDelete(LocalDate date) {
        boolean today = date.equals(DeliveryProgress.date(System.currentTimeMillis()));
        new AlertDialog.Builder(this).setTitle(date + " 배송 기록을 삭제할까요?")
                .setMessage("이날 SM비서 기록만 지웁니다. 스마일마스터 내역과 다른 날짜는 그대로예요."
                        + (today ? "\n\n오늘 진행 중인 측정도 초기화돼요. 다시 측정하면 그때부터 부분 기록으로 남습니다." : ""))
                .setNegativeButton("취소",null).setPositiveButton("삭제",(dialog,which) -> {
                    long now = System.currentTimeMillis();
                    if (store.deleteDay(date,now) && date.equals(DeliveryProgress.date(now)))
                        DeliveryService.deliveryHistoryDeleted();
                    render(false,true);
                }).show();
    }

    private void today(LinearLayout page, DeliveryProgress.Day day, long now) {
        boolean enabled = DeliveryProgressStore.bannerEnabled(settings);
        var status = DeliveryProgressDashboard.today(enabled, day);
        var box = card(page);
        var refreshed = store.latestSweep(day.date);
        if (refreshed != null && status.waiting()) {
            var result = DeliveryProgressText.refreshed(refreshed,day,now,false);
            boolean initial = day.departure().source() == DeliveryProgress.DepartureSource.INITIAL_SWEEP;
            bold(box, initial ? "첫 배송 대기 중" : result.compact(), 16);
            for (int i=initial ? 0 : 1;i<result.details().size();i++) text(box,result.details().get(i),13,MUTED);
            if (day.beganAfterDeletion()) text(box,"초기화 후 첫 완료 확인 대기",13,MUTED);
        } else if (status.waiting()) {
            bold(box, day.departure().source() == DeliveryProgress.DepartureSource.INITIAL_SWEEP
                    ? "첫 배송 대기 중" : DeliveryProgressText.WAITING, 16);
            String additional = day.paused() ? "휴식 중" : enabled ? "배너 켜짐" : "배너 꺼짐";
            text(box, additional + " · " + (day.beganAfterDeletion() ? "초기화 후 첫 완료 확인 대기"
                    : DeliveryProgressText.FIRST_DELIVERY_HINT), 13, MUTED);
        } else {
            summary(box, day, now, true, false);
            var divider = new View(this);
            divider.setBackgroundColor(OUTLINE);
            box.addView(divider, new LinearLayout.LayoutParams(-1, ui.dp(1)));
            int tint = day.paused() ? WARNING : day.finished() ? SUCCESS : INK;
            text(box, status.status(), 14, tint).setTypeface(null, Typeface.BOLD);
            if (refreshed != null)
                text(box, "최근 갱신 · " + DeliveryProgressText.refreshed(refreshed,day,now).compact(),13,MUTED);
        }
        switch (status.action()) {
            case PAUSE -> fullAction(box, "일시정지", SURFACE, INK, () -> changePause(true));
            case RESUME -> {
                text(box, "휴식 중 완료 건수는 기록하고 평균 속도에서는 제외해요.", 13, MUTED);
                fullAction(box, "재개", SURFACE, RECORD, () -> changePause(false));
            }
            case NONE -> { }
        }
        fullAction(box, "갱신", SURFACE, RECORD, this::openDeliveryRefresh);
        var departure = card(page);
        bold(departure,"배송출발",16);
        var value = day.departure();
        text(departure,DeliveryProgressText.departureLabel(value),14,MUTED);
        if (value.source() != DeliveryProgress.DepartureSource.INITIAL_SWEEP) {
            if (day.initialOffer() != null)
                text(departure,"첫 전체 집계 " + DeliveryProgressText.orders(day.initialOffer().count())
                        + " · 첫 배송 전이었는지 확인해 주세요.",13,MUTED);
            else if (day.beganAfterDeletion() && value.count() == null)
                text(departure,"초기화 전 출발 물량은 추정하지 않아요. 실제로 가지고 출발한 건수를 입력해 주세요.",13,MUTED);
            fullAction(departure,"출발 건수 입력",SURFACE,RECORD,() -> reviewDeparture(day.date));
        }
    }

    private void reviewDeparture(LocalDate date) {
        var day = store.today(System.currentTimeMillis());
        if (!day.date.equals(date)) { render(false,true); return; }
        var offer = day.initialOffer();
        if (offer == null) { editDeparture(date); return; }
        new AlertDialog.Builder(this).setTitle("첫 배송 전 집계였나요?")
                .setMessage("처음 확인한 전체 물량은 " + DeliveryProgressText.orders(offer.count())
                        + "입니다. 실제 첫 배송을 하기 전에 가지고 출발한 전체 물량인 경우에만 저장해 주세요.")
                .setPositiveButton("최초 집계로 저장",(dialog,which) -> {
                    var current = store.today(System.currentTimeMillis());
                    if (current.date.equals(date) && current.confirmInitialSweep(offer)) store.save(current);
                    render(false,true);
                }).setNeutralButton("아니요 · 직접 입력",(dialog,which) -> {
                    var current = store.today(System.currentTimeMillis());
                    if (!current.date.equals(date)) { render(false,true); return; }
                    if (current.declineInitialSweep(offer)) store.save(current);
                    render(false,true);
                    editDeparture(date);
                }).setNegativeButton("나중에",null).show();
    }

    private void editDeparture(LocalDate date) {
        var body = column();
        body.setPadding(ui.dp(20),ui.dp(6),ui.dp(20),ui.dp(6));
        text(body,"첫 배송 전에 가지고 출발한 전체 물량을 입력하세요. 비워서 저장하면 확인 불가로 남아요.",14,INK);
        var input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        ui.input(input);
        input.setHint("배송출발 건수");
        input.setContentDescription("첫 배송 전 실제 출발 물량");
        var prior = store.day(date).manualDeparture();
        if (prior != null) input.setText(Integer.toString(prior));
        var field = new LinearLayout.LayoutParams(-1,-2);
        field.topMargin = ui.dp(10);
        body.addView(input,field);
        var dialog = new AlertDialog.Builder(this).setTitle("출발 건수 입력").setView(body)
                .setNegativeButton("취소",null).setPositiveButton("저장",null).create();
        dialog.setOnShowListener(view -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                var current = store.today(System.currentTimeMillis());
                if (!current.date.equals(date)) {
                    input.setError("날짜가 바뀌었어요. 오늘 배송 화면을 다시 열어 주세요.");
                    return;
                }
                String number = input.getText().toString().strip();
                if (!number.isEmpty() && !number.matches("[0-9]{1,6}")) {
                    input.setError("0~999,999 사이의 건수를 입력해 주세요.");
                    return;
                }
                if (current.setManualDeparture(number.isEmpty() ? null : Integer.valueOf(number))) store.save(current);
                dialog.dismiss();
                render(false,true);
            });
            input.requestFocus();
            if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        });
        dialog.show();
    }

    private void openDeliveryRefresh() {
        var service = DeliveryService.current;
        var launch = getPackageManager().getLaunchIntentForPackage(DeliveryService.MALPS);
        if (service == null || !service.isRunning() || !DeliveryProgressStore.bannerEnabled(settings)) {
            android.widget.Toast.makeText(this,"배송 현황 표시와 접근성 서비스를 먼저 켜 주세요.",android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (launch == null) {
            android.widget.Toast.makeText(this,"스마일마스터 배달완료 화면에서 배너의 갱신을 눌러 주세요.",android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        if (!service.requestDeliveryRefreshFromApp()) return;
        try {
            startActivity(launch);
            android.widget.Toast.makeText(this,"배달완료 화면이 열려 있으면 구역 확인을 시작해요.",android.widget.Toast.LENGTH_SHORT).show();
        } catch (RuntimeException unavailable) {
            service.cancelExternalDeliveryRefresh();
            android.widget.Toast.makeText(this,"스마일마스터를 열지 못했어요.",android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    private void changePause(boolean pause) {
        long now = System.currentTimeMillis();
        var day = store.today(now);
        var action = DeliveryProgressDashboard.today(DeliveryProgressStore.bannerEnabled(settings), day).action();
        if (pause && action == DeliveryProgressDashboard.Action.PAUSE && day.pause(now)
                || !pause && action == DeliveryProgressDashboard.Action.RESUME && day.resume(now)) store.save(day);
        render(false, true);
    }

    private void periods(LinearLayout page, LocalDate today, long now) {
        var box = card(page);
        var week = DeliveryProgressDashboard.period(store.range(DeliveryProgress.firstOfWeek(today), today), now);
        var month = DeliveryProgressDashboard.period(store.range(today.withDayOfMonth(1), today), now);
        if (!week.hasRecord() && !month.hasRecord()) {
            text(box, DeliveryProgressDashboard.NO_PERIOD_RECORD, 15, MUTED);
            return;
        }
        var columns = row(box);
        columns.setGravity(Gravity.TOP);
        period(columns, "이번 주", week);
        period(columns, "이번 달", month);
        text(box, "확인된 기록 기준", 12, MUTED);
    }

    private void period(LinearLayout row, String name, DeliveryProgressDashboard.PeriodSummary data) {
        var column = column();
        var params = new LinearLayout.LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) params.setMarginStart(ui.dp(8));
        row.addView(column, params);
        column.setPadding(ui.dp(6), ui.dp(3), ui.dp(5), ui.dp(3));
        column.setBackground(ui.shape(TONAL, 12, false));
        text(column, name, 14, MUTED);
        if (data.hasRecord()) bold(column, data.completed(), 17);
        else text(column, data.completed(), 14, MUTED);
        if (!data.rate().isEmpty()) text(column, data.rate(), 12, MUTED);
    }

    private void summary(LinearLayout box, DeliveryProgress.Day day, long now, boolean live, boolean forHistory) {
        if (forHistory) bold(box, day.date.toString() + (day.partial() ? " · 부분 기록" : ""), 16);
        var summary = DeliveryProgressDashboard.summary(day, now, live);
        var columns = row(box);
        columns.setGravity(Gravity.TOP);
        for (int i = 0; i < METRICS.length; i++) {
            var cell = column();
            cell.setPadding(ui.dp(5), ui.dp(4), ui.dp(4), ui.dp(4));
            cell.setBackground(ui.shape(TONAL, 10, false));
            var params = new LinearLayout.LayoutParams(0, -1, 1);
            if (i != 0) params.setMarginStart(ui.dp(5));
            columns.addView(cell, params);
            var label = text(cell, METRICS[i], 12, MUTED);
            var configuration = getResources().getConfiguration();
            if (configuration.fontScale >= 1.65f) label.setMinLines(3);
            else if (configuration.fontScale >= 1.25f || configuration.screenWidthDp < 355) label.setMinLines(2);
            bold(cell, summary.values().get(i), 16);
        }
        pair(box, DeliveryProgressText.firstDeliveryLabel(day), summary.times().get(0));
        pair(box, "마지막 배송 시각", summary.times().get(1));
        pair(box, "휴식 시간", summary.times().get(2));
        if (day.driverConfirmedCount() > 0) pair(box,"기사 확인",
                DeliveryProgressText.orders(day.driverConfirmedCount()) + " · 마지막 확인 "
                        + DeliveryProgressText.time(day.lastDriverConfirmation()));
        if (!forHistory) return;
        var divider = new View(this);
        divider.setBackgroundColor(OUTLINE);
        box.addView(divider, new LinearLayout.LayoutParams(-1, ui.dp(1)));
        bold(box, "출발·완료 비교", 14);
        for (String line : DeliveryProgressText.comparison(day)) {
            String displayed = summary.values().get(0).equals(DeliveryProgressDashboard.UNKNOWN)
                    ? line.replace("배송완료 0건 (확인분)", "배송완료 확인 전").replace("배송완료 0건", "배송완료 확인 전") : line;
            text(box, displayed, 13, MUTED);
        }
    }

    private void pair(LinearLayout box, String name, String value) {
        var row = row(box);
        var label = text(row, name, 14, INK);
        label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.2f));
        var item = text(row, value, 14, INK);
        item.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        var params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginStart(ui.dp(8));
        item.setLayoutParams(params);
    }

    private void calendar(LinearLayout page, LocalDate today, long now) {
        var box = card(page);
        var bar = row(box);
        icon(bar, R.drawable.ui_back, "이전 달", () -> goMonth(-1, today));
        var heading = text(bar, month.getYear() + "년 " + month.getMonthValue() + "월", 17, INK);
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        var next = icon(bar, R.drawable.ui_back, "다음 달", () -> goMonth(1, today));
        next.setRotation(180);
        next.setEnabled(month.isBefore(YearMonth.from(today)));
        next.setAlpha(next.isEnabled() ? 1 : .4f);
        var markers = new LinkedHashMap<LocalDate, Boolean>();
        var counts = new LinkedHashMap<LocalDate, Long>();
        for (var day : store.range(month.atDay(1), month.atEndOfMonth()))
            if (DeliveryProgressDashboard.hasDisplayRecord(day)) {
                markers.put(day.date, day.partial());
                counts.put(day.date, day.metrics(now, day.date.equals(today)).completed());
            }
        var weekdays = row(box);
        for (String weekday : new String[]{"일", "월", "화", "수", "목", "금", "토"}) {
            var label = text(weekdays, weekday, 12, MUTED);
            label.setGravity(Gravity.CENTER);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        }
        int offset = month.atDay(1).getDayOfWeek().getValue() % 7;
        LinearLayout line = null;
        for (int i = 0; i < (offset + month.lengthOfMonth() + 6) / 7 * 7; i++) {
            if (i % 7 == 0) { line = row(box); line.setGravity(Gravity.TOP); }
            int n = i - offset + 1;
            var slot = new LinearLayout.LayoutParams(0, ui.dp(56), 1);
            if (n < 1 || n > month.lengthOfMonth()) { line.addView(new View(this), slot); continue; }
            LocalDate day = month.atDay(n);
            boolean active = day.equals(selected), hasRecord = markers.containsKey(day), partial = Boolean.TRUE.equals(markers.get(day));
            long done = counts.getOrDefault(day, 0L);
            var cell = column();
            cell.setGravity(Gravity.CENTER);
            if (active) cell.setBackground(ui.shape(SELECTED, 12, false));
            var number = text(cell, Integer.toString(n), 14, active ? RECORD : day.isAfter(today) ? MUTED : INK);
            number.setGravity(Gravity.CENTER);
            number.setPadding(0, 0, 0, ui.dp(2));
            if (active) number.setTypeface(null, Typeface.BOLD);
            if (hasRecord && done > 0) {
                var count = new TextView(this);
                count.setText(String.format(java.util.Locale.KOREA, "%,d건", done));
                count.setTextSize(11);
                count.setTypeface(null, Typeface.BOLD);
                count.setTextColor(partial ? WARNING : RECORD);
                count.setGravity(Gravity.CENTER);
                count.setSingleLine();
                count.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.addView(count, new LinearLayout.LayoutParams(-1, -2));
            } else if (hasRecord) {
                int tint = partial ? WARNING : RECORD;
                GradientDrawable shape = new GradientDrawable();
                shape.setShape(GradientDrawable.OVAL);
                shape.setColor(partial ? Color.TRANSPARENT : tint);
                if (partial) shape.setStroke(ui.dp(1), tint);
                var dot = new View(this);
                dot.setBackground(shape);
                cell.addView(dot, new LinearLayout.LayoutParams(ui.dp(6), ui.dp(6)));
            }
            cell.setSelected(active);
            cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cell.setContentDescription(day + (hasRecord && done > 0 ? " 완료 " + done + "건" : "")
                    + (hasRecord ? partial ? " 부분 기록" : " 배송 기록 있음" : " 배송 기록 없음")
                    + (active ? " 선택됨" : ""));
            if (!day.isAfter(today)) {
                cell.setFocusable(true);
                cell.setOnClickListener(view -> { selected = day; render(true, false); });
            }
            line.addView(cell, slot);
        }
        text(box, "숫자는 완료 건수예요. 파란색은 배송 기록, 주황색은 부분 기록이에요.", 12, MUTED);
    }

    private void weekdays(LinearLayout page, LocalDate today, long now) {
        var box = card(page);
        var toggle = new Button(this);
        ui.action(toggle, INK, SURFACE, false);
        toggle.setPadding(0, ui.dp(6), 0, ui.dp(6));
        toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        toggle.setText("요일별 통계");
        toggle.setTypeface(null, Typeface.BOLD);
        box.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        var content = column();
        box.addView(content);
        LocalDate from = today.minusDays(DeliveryProgressDashboard.WEEKDAY_DAYS - 1L);
        text(content, String.format(Locale.KOREA, "최근 4주 · %d/%d~%d/%d",
                from.getMonthValue(), from.getDayOfMonth(), today.getMonthValue(), today.getDayOfMonth()), 13, MUTED);
        text(content, "하루 평균은 전체 배송을 확인한 날만, 속도는 휴식을 뺀 유효 측정 구간만 집계해요.", 12, MUTED);
        for (var weekday : DeliveryProgressDashboard.weekdays(store.range(from, today), now)) {
            var line = new View(this);
            line.setBackgroundColor(OUTLINE);
            content.addView(line, new LinearLayout.LayoutParams(-1, ui.dp(1)));
            bold(content, weekday.title(), 14);
            text(content, weekday.volumeLine() + " · " + weekday.speedLine(), 13, INK);
            text(content, weekday.basisLine(), 12, MUTED);
            if (!weekday.partialLine().isEmpty()) text(content, weekday.partialLine(), 12, MUTED);
        }
        Runnable refresh = () -> {
            toggle.setCompoundDrawablesRelative(null, null, ui.smallIcon(
                    weekdayOpen ? R.drawable.ui_chevron_up : R.drawable.ui_chevron, MUTED, 20), null);
            if (Build.VERSION.SDK_INT >= 30) toggle.setStateDescription(weekdayOpen ? "펼쳐짐" : "접힘");
            content.setVisibility(weekdayOpen ? View.VISIBLE : View.GONE);
        };
        refresh.run();
        toggle.setOnClickListener(view -> { weekdayOpen = !weekdayOpen; refresh.run(); });
    }

    private void goMonth(int delta, LocalDate today) {
        month = month.plusMonths(delta);
        selected = month.equals(YearMonth.from(today)) ? today : month.atDay(1);
        render(false, true);
    }

    private LinearLayout card(LinearLayout parent) {
        var view = column();
        var shape = ui.shape(SURFACE, 12, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        view.setBackground(shape);
        view.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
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
        parent.addView(text, new LinearLayout.LayoutParams(-1, -2));
        return text;
    }

    private void bold(LinearLayout parent, String value, int size) {
        text(parent, value, size, INK).setTypeface(null, Typeface.BOLD);
    }

    private Button icon(LinearLayout parent, int icon, String label, Runnable action) {
        var view = new Button(this);
        ui.action(view, INK, Color.TRANSPARENT, false);
        view.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        view.setCompoundDrawablesRelative(ui.smallIcon(icon, INK, 22), null, null, null);
        view.setContentDescription(label);
        view.setOnClickListener(v -> action.run());
        parent.addView(view, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        return view;
    }

    private Button headerText(LinearLayout parent, String label) {
        var view = new Button(this);
        ui.action(view, RECORD, Color.TRANSPARENT, false);
        view.setText(label);
        view.setTextSize(15);
        view.setCompoundDrawablePadding(ui.dp(6));
        view.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_back, RECORD, 18), null, null, null);
        parent.addView(view, new LinearLayout.LayoutParams(-2, -2));
        return view;
    }

    private void tab(LinearLayout parent, String name, boolean active, Runnable action) {
        var tab = new Button(this);
        ui.action(tab, active ? RECORD : MUTED, active ? SELECTED : TONAL, false);
        if (active) tab.setTypeface(null, Typeface.BOLD);
        tab.setSelected(active);
        tab.setText(name);
        tab.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(0, -1, 1);
        params.setMargins(ui.dp(3), ui.dp(8), ui.dp(3), ui.dp(8));
        parent.addView(tab, params);
    }

    private void fullAction(LinearLayout parent, String label, int color, int ink, Runnable action) {
        var button = new Button(this);
        ui.action(button, ink, color, false);
        if (color == SURFACE) {
            // Bordered white action, as on 택배 접수.
            var shape = ui.shape(SURFACE, 12, false);
            shape.setStroke(ui.dp(1), OUTLINE);
            button.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x222563EB), shape, ui.shape(Color.WHITE, 12, false)));
        }
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ui.dp(4);
        parent.addView(button, params);
    }

    private LinearLayout row(LinearLayout parent) {
        var view = new LinearLayout(this);
        view.setBaselineAligned(false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private LinearLayout column() {
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
}
