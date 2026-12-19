package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** 집하 현황: today's counts, the business list for the 전산집하 banner, and past days. */
public final class PickupTallyActivity extends Activity {
    private static final int BACKGROUND = 0xFFF7F8FA, SURFACE = 0xFFFFFFFF, OUTLINE = 0xFFE5E7EB,
            INK = 0xFF1F2937, MUTED = 0xFF4B5563, TONAL = 0xFFF3F4F6,
            SELECTED = 0xFFEAF1FF, RECORD = 0xFF2563EB, SUCCESS = 0xFF166534, WARNING = 0xFF9A430B;
    private static final int TODAY = 0, LIST = 1, HISTORY = 2;
    private DashboardUi ui;
    private PickupTallyStore store;
    private int tab;
    private ScrollView pageScroll;
    private String openDay;
    private static final int WEEK = 0, MONTH = 1, DAILY = 2;
    private int historyMode = WEEK;
    private LocalDate anchor = PickupTallyStore.today();
    private boolean byCount;
    private boolean dragging;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> {
        // The service saves a send while this screen is open.
        // The slider saves while it moves; rebuilding the page would end the drag.
        if (!dragging && !PickupTallyStore.TRANSPARENCY.equals(key)) render(true);
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store = PickupTallyStore.get(this);
        tab = state == null ? (store.businesses().isEmpty() ? LIST : TODAY) : state.getInt("tab", TODAY);
        openDay = state == null ? null : state.getString("openDay");
        if (state != null) {
            historyMode = state.getInt("historyMode", WEEK);
            anchor = LocalDate.parse(state.getString("anchor", anchor.toString()));
            byCount = state.getBoolean("byCount");
        }
    }

    @Override protected void onStart() {
        super.onStart();
        store.preferences().registerOnSharedPreferenceChangeListener(changed);
    }

    @Override protected void onStop() {
        store.preferences().unregisterOnSharedPreferenceChangeListener(changed);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        render(true);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab);
        state.putString("openDay", openDay);
        state.putInt("historyMode", historyMode);
        state.putString("anchor", anchor.toString());
        state.putBoolean("byCount", byCount);
    }

    private void render(boolean keepScroll) {
        int scrollY = keepScroll && pageScroll != null ? pageScroll.getScrollY() : 0;
        var root = column();
        root.setBackgroundColor(BACKGROUND);
        root.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        var header = row(root);
        var back = headerText(header, "뒤로");
        back.setContentDescription("뒤로 가기");
        back.setOnClickListener(v -> finish());
        TextView title = text(header, "집하 현황", 22, INK);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        var balance = headerText(header, "뒤로");
        balance.setVisibility(View.INVISIBLE);
        balance.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var tabs = row(root);
        tab(tabs, "오늘 집하", tab == TODAY, () -> { tab = TODAY; render(false); });
        tab(tabs, "업체 목록", tab == LIST, () -> { tab = LIST; render(false); });
        tab(tabs, "집하 기록", tab == HISTORY, () -> { tab = HISTORY; render(false); });
        var scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var page = column();
        page.setPadding(0, 0, 0, ui.dp(16));
        scroll.addView(page);
        pageScroll = scroll;
        setContentView(root);
        if (tab == TODAY) today(page);
        else if (tab == LIST) businesses(page, scroll);
        else history(page);
        if (scrollY != 0) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    // ---- 오늘 집하 ----

    private void today(LinearLayout page) {
        var list = store.businesses();
        var day = store.day(PickupTallyStore.today());
        var summary = card(page);
        text(summary, dateLabel(LocalDate.parse(day.date)), 14, MUTED);
        var total = text(summary, "오늘 집하 " + day.total() + "건", 26, INK);
        total.setTypeface(null, Typeface.BOLD);
        int finished = 0;
        for (var b : list) if (day.isDone(b.id())) finished++;
        if (!list.isEmpty())
            text(summary, "업체 " + finished + "곳 완료 · 남은 업체 " + (list.size() - finished) + "곳", 14, MUTED);
        var hint = text(summary, "스마일마스터 집하완료 → 전산집하에서 배너의 업체를 선택하고 전송하면 "
                + "확인창의 건수가 전송 성공 후 자동으로 더해져요. 잘못 저장된 건수는 아래에서 고칠 수 있어요.", 12, MUTED);
        hint.setPadding(0, ui.dp(6), 0, 0);

        var counts = card(page);
        bold(counts, "업체별 건수", 17);
        if (list.isEmpty()) text(counts, "등록한 업체가 없어요. 업체 목록 탭에서 추가하세요.", 14, MUTED);
        var shown = new LinkedHashSet<String>();
        for (var b : list) {
            shown.add(b.id());
            String status = day.isDone(b.id()) && day.isNone(b.id()) && day.count(b.id()) == 0 ? "집하없음"
                    : day.count(b.id()) > 0 ? day.count(b.id()) + "건" : "아직 없음";
            countRow(counts, b.id(), (list.indexOf(b) + 1) + ". " + b.name(), status, day.isDone(b.id()));
        }
        for (String key : day.counts.keySet()) {
            if (shown.contains(key) || !PickupTally.business(key)) continue;
            countRow(counts, key, PickupTally.name(key, day, list) + " (삭제함)", day.count(key) + "건", true);
        }
        countRow(counts, PickupTally.RETURN, PickupTally.RETURN_NAME,
                day.count(PickupTally.RETURN) + "건", day.count(PickupTally.RETURN) > 0);
        countRow(counts, PickupTally.OTHER, PickupTally.OTHER_NAME,
                day.count(PickupTally.OTHER) + "건", day.count(PickupTally.OTHER) > 0);
    }

    private void countRow(LinearLayout parent, String key, String name, String status, boolean done) {
        var row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(48));
        row.setBackground(ui.shape(Color.TRANSPARENT, 8, false));
        var label = new TextView(this);
        label.setText(name);
        label.setTextSize(16);
        label.setTextColor(INK);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        var value = new TextView(this);
        value.setText(status);
        value.setTextSize(16);
        value.setTypeface(null, Typeface.BOLD);
        value.setTextColor(done ? SUCCESS : MUTED);
        value.setPadding(ui.dp(8), 0, ui.dp(8), 0);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        var edit = new ImageView(this);
        edit.setImageDrawable(ui.icon(R.drawable.ui_edit, RECORD));
        edit.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        edit.setContentDescription(name + " 건수 고치기");
        row.addView(edit, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        String plain = name.replace(" (삭제함)", "").replaceFirst("^\\d+\\. ", "");
        row.setOnClickListener(v -> editCount(key, plain));
        edit.setOnClickListener(v -> editCount(key, plain));
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void editCount(String key, String name) {
        var day = store.day(PickupTallyStore.today());
        var field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine();
        field.setText(String.valueOf(day.count(key)));
        field.setSelectAllOnFocus(true);
        var builder = new AlertDialog.Builder(this).setTitle(name + " 오늘 건수")
                .setMessage("자동 저장된 건수가 다를 때만 고쳐 주세요.")
                .setView(ui.dialogField(field))
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", (d, w) -> {
                    int value;
                    try { value = Integer.parseInt(field.getText().toString().trim()); }
                    catch (NumberFormatException blank) { value = 0; }
                    var current = store.day(PickupTallyStore.today());
                    current.setCount(key, name, Math.max(0, Math.min(value, 9999)));
                    store.save(current);
                });
        if (PickupTally.business(key)) {
            boolean finished = day.isDone(key);
            builder.setNeutralButton(finished ? "미완료로 되돌리기" : "집하없음", (d, w) -> {
                var current = store.day(PickupTallyStore.today());
                if (finished) current.reopen(key);
                else current.markNone(key, name);
                store.save(current);
            });
        }
        builder.show();
    }

    // ---- 업체 목록 ----

    private void businesses(LinearLayout page, ScrollView scroll) {
        var settings = card(page);
        var toggle = new Switch(this);
        toggle.setText("집하완료 화면에 집하 배너 표시");
        ui.toggle(toggle);
        toggle.setTextColor(INK);
        toggle.setChecked(store.enabled());
        toggle.setOnCheckedChangeListener((b, checked) -> store.setEnabled(checked));
        settings.addView(toggle, new LinearLayout.LayoutParams(-1, ui.dp(56)));
        text(settings, "배너에는 아래 순서대로 업체가 보이고, 완료한 업체는 맨 끝으로 이동해요. "
                + "업체를 고르지 않고 전송하면 반품인지 기타 집하인지 물어봐요.", 12, MUTED);
        transparency(settings);

        var list = new ArrayList<>(store.businesses());
        var box = card(page);
        bold(box, "업체 " + list.size() + "곳", 17);
        if (list.isEmpty()) text(box, "아직 업체가 없어요. 아래 버튼으로 추가하세요.", 14, MUTED);
        else text(box, "왼쪽 손잡이를 끌어 순서를 바꾸고, 이름을 누르면 고칠 수 있어요.", 12, MUTED);
        var rows = column();
        box.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < list.size(); i++) businessRow(rows, list, i, scroll);
        fullAction(box, "업체 추가", RECORD, Color.WHITE, this::addBusinesses);
    }

    private void transparency(LinearLayout parent) {
        int saved = store.transparency();
        var title = text(parent, "", 14, INK);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, ui.dp(10), 0, 0);
        var slider = new android.widget.SeekBar(this);
        slider.setMax(DeliveryProgressText.MAX_TRANSPARENCY);
        slider.setProgress(saved);
        slider.setContentDescription("집하 배너 배경 투명도");
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(RECORD));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(RECORD));
        parent.addView(slider, new LinearLayout.LayoutParams(-1, ui.dp(48)));
        text(parent, "미리보기 · 글씨와 버튼은 그대로 보여요.", 12, MUTED);
        var plate = new LinearLayout(this);
        plate.setPadding(ui.dp(9), ui.dp(8), ui.dp(9), ui.dp(8));
        plate.setBackground(ui.shape(0xFFE5E7EB, 12, false));
        var panel = column();
        panel.setPadding(ui.dp(10), ui.dp(6), ui.dp(8), ui.dp(8));
        plate.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        var head = row(panel);
        var headTitle = new TextView(this);
        headTitle.setText("집하 · 가나상사 선택됨");
        headTitle.setTextSize(13);
        headTitle.setTextColor(0xFFF9FAFB);
        headTitle.setTypeface(null, Typeface.BOLD);
        head.addView(headTitle, new LinearLayout.LayoutParams(0, -2, 1));
        var headTotal = new TextView(this);
        headTotal.setText("오늘 3건");
        headTotal.setTextSize(12);
        headTotal.setTextColor(0xFF82F5B7);
        headTotal.setTypeface(null, Typeface.BOLD);
        head.addView(headTotal, new LinearLayout.LayoutParams(-2, -2));
        var sample = row(panel);
        sample.setPadding(0, ui.dp(6), 0, 0);
        var sampleName = new TextView(this);
        sampleName.setText("▶ 가나상사");
        sampleName.setTextSize(13);
        sampleName.setTextColor(0xFFFFD34E);
        sampleName.setTypeface(null, Typeface.BOLD);
        sample.addView(sampleName, new LinearLayout.LayoutParams(0, -2, 1));
        for (String label : new String[]{"선택됨", "집하없음"}) {
            var chip = new TextView(this);
            chip.setText(label);
            chip.setTextSize(12);
            chip.setTypeface(null, Typeface.BOLD);
            chip.setGravity(Gravity.CENTER);
            boolean primary = label.equals("선택됨");
            chip.setTextColor(primary ? 0xFF232524 : 0xFFF9FAFB);
            chip.setBackground(ui.shape(primary ? 0xFFFFD34E : 0xFF41444A, 8, false));
            chip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            var size = new LinearLayout.LayoutParams(ui.dp(primary ? 56 : 70), ui.dp(32));
            size.leftMargin = ui.dp(4);
            sample.addView(chip, size);
        }
        var plateSize = new LinearLayout.LayoutParams(-1, -2);
        plateSize.topMargin = ui.dp(4);
        parent.addView(plate, plateSize);
        java.util.function.IntConsumer preview = value -> {
            title.setText("집하 배너 배경 투명도 " + value + "%");
            panel.setBackground(ui.shape(DeliveryProgressText.bannerBackground(value), 12, false));
        };
        preview.accept(saved);
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int value, boolean fromUser) {
                preview.accept(value);
                if (fromUser) store.setTransparency(value);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {}
        });
    }

    private void businessRow(LinearLayout rows, List<PickupTally.Business> list, int index, ScrollView scroll) {
        var business = list.get(index);
        var row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(52));
        row.setBackgroundColor(SURFACE);
        var handle = new ImageView(this);
        handle.setImageDrawable(ui.icon(R.drawable.ui_move, MUTED));
        handle.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        handle.setContentDescription(business.name() + " 순서 이동. 끌어서 옮기세요");
        row.addView(handle, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        var name = new TextView(this);
        name.setText((index + 1) + ". " + business.name());
        name.setTextSize(16);
        name.setTextColor(INK);
        name.setMinHeight(ui.dp(48));
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setOnClickListener(v -> renameBusiness(business));
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        var delete = new ImageView(this);
        delete.setImageDrawable(ui.icon(R.drawable.ui_trash, WARNING));
        delete.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        delete.setContentDescription(business.name() + " 삭제");
        delete.setOnClickListener(v -> deleteBusiness(business));
        row.addView(delete, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        handle.setOnTouchListener(new Drag(rows, index, scroll));
        rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Moves a row with its handle; the other rows slide aside and the order is saved on release. */
    private final class Drag implements View.OnTouchListener {
        private final LinearLayout rows;
        private final int index;
        private final ScrollView scroll;
        private float startY;
        private int target;

        Drag(LinearLayout rows, int index, ScrollView scroll) {
            this.rows = rows;
            this.index = index;
            this.scroll = scroll;
        }

        @Override public boolean onTouch(View handle, MotionEvent event) {
            View row = rows.getChildAt(index);
            int step = row.getHeight();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    dragging = true;
                    startY = event.getRawY();
                    target = index;
                    scroll.requestDisallowInterceptTouchEvent(true);
                    row.setElevation(ui.dp(4));
                    row.setBackgroundColor(SELECTED);
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dy = event.getRawY() - startY;
                    row.setTranslationY(dy);
                    target = Math.max(0, Math.min(rows.getChildCount() - 1, index + Math.round(dy / Math.max(1, step))));
                    for (int i = 0; i < rows.getChildCount(); i++) {
                        if (i == index) continue;
                        View other = rows.getChildAt(i);
                        if (i > index && i <= target) other.setTranslationY(-step);
                        else if (i < index && i >= target) other.setTranslationY(step);
                        else other.setTranslationY(0);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false;
                    scroll.requestDisallowInterceptTouchEvent(false);
                    for (int i = 0; i < rows.getChildCount(); i++) rows.getChildAt(i).setTranslationY(0);
                    row.setElevation(0);
                    if (target != index && event.getActionMasked() == MotionEvent.ACTION_UP) {
                        var list = new ArrayList<>(store.businesses());
                        if (index < list.size()) {
                            var moved = list.remove(index);
                            list.add(Math.min(target, list.size()), moved);
                            store.saveBusinesses(list);
                        }
                    }
                    render(true);
                    return true;
                }
                default -> { return false; }
            }
        }
    }

    private void addBusinesses() {
        var field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setMinLines(4);
        field.setGravity(Gravity.TOP);
        field.setHint("1. 가나상사\n2. 다라마트");
        new AlertDialog.Builder(this).setTitle("업체 추가")
                .setMessage("한 줄에 한 업체씩 적어 주세요. 앞의 번호는 자동으로 지워요.")
                .setView(ui.dialogField(field))
                .setNegativeButton("취소", null)
                .setPositiveButton("추가", (d, w) -> {
                    var list = new ArrayList<>(store.businesses());
                    for (String name : PickupTally.parseNames(field.getText().toString(), list))
                        list.add(new PickupTally.Business(store.newId(), name));
                    store.saveBusinesses(list);
                }).show();
    }

    private void renameBusiness(PickupTally.Business business) {
        var field = new EditText(this);
        field.setSingleLine();
        field.setText(business.name());
        field.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("업체 이름 고치기")
                .setView(ui.dialogField(field))
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", (d, w) -> {
                    String name = field.getText().toString().replaceAll("\\s+", " ").trim();
                    if (name.isEmpty()) return;
                    var list = new ArrayList<>(store.businesses());
                    for (int i = 0; i < list.size(); i++)
                        if (list.get(i).id().equals(business.id()))
                            list.set(i, new PickupTally.Business(business.id(), name.length() > 40 ? name.substring(0, 40) : name));
                    store.saveBusinesses(list);
                }).show();
    }

    private void deleteBusiness(PickupTally.Business business) {
        new AlertDialog.Builder(this).setTitle(business.name() + " 업체를 삭제할까요?")
                .setMessage("목록과 배너에서만 빠져요. 이미 저장한 집하 건수는 기록에 그대로 남아요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", (d, w) -> {
                    var list = new ArrayList<>(store.businesses());
                    list.removeIf(b -> b.id().equals(business.id()));
                    store.saveBusinesses(list);
                }).show();
    }

    // ---- 집하 기록 ----

    private void history(LinearLayout page) {
        var modes = row(page);
        tab(modes, "주간", historyMode == WEEK, () -> { historyMode = WEEK; render(false); });
        tab(modes, "월간", historyMode == MONTH, () -> { historyMode = MONTH; render(false); });
        tab(modes, "일별", historyMode == DAILY, () -> { historyMode = DAILY; render(false); });
        if (historyMode == DAILY) daily(page);
        else period(page, historyMode == MONTH);
    }

    private void period(LinearLayout page, boolean month) {
        LocalDate today = PickupTallyStore.today();
        LocalDate from = month ? anchor.withDayOfMonth(1) : DeliveryProgress.firstOfWeek(anchor);
        LocalDate to = month ? from.plusMonths(1).minusDays(1) : from.plusDays(6);
        var summary = PickupTally.period(store.history(), from.toString(), to.toString(), store.businesses());

        var head = card(page);
        bold(head, month ? "월간 통계" : "주간 통계", 20);
        var nav = row(head);
        navButton(nav, "←", (month ? "이전 달" : "이전 주"), () -> {
            anchor = month ? anchor.minusMonths(1) : anchor.minusWeeks(1);
            render(false);
        });
        var label = new TextView(this);
        label.setText(month ? from.getYear() + "년 " + from.getMonthValue() + "월"
                : from.getMonthValue() + "월 " + from.getDayOfMonth() + "일 ~ " + to.getMonthValue() + "월 " + to.getDayOfMonth() + "일");
        label.setTextSize(17);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(INK);
        label.setGravity(Gravity.CENTER);
        nav.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        var next = navButton(nav, "→", (month ? "다음 달" : "다음 주"), () -> {
            anchor = month ? anchor.plusMonths(1) : anchor.plusWeeks(1);
            render(false);
        });
        // No future periods.
        next.setEnabled(to.isBefore(today));
        next.setAlpha(next.isEnabled() ? 1f : 0.35f);
        text(head, "업체별 집하 수량을 " + (month ? "월" : "주") + " 단위로 확인합니다.", 12, MUTED);

        var tiles = row(page);
        tiles.setGravity(Gravity.TOP);
        tile(tiles, "전체 집하 수량", summary.total(), "건", "반품·기타 포함");
        tile(tiles, "집하 완료 업체 기록", summary.completions(), "회", "집하가 저장된 업체 수");
        tile(tiles, "기록한 날짜", summary.recordedDays(), "일", "집하 정보가 저장된 날");

        var table = card(page);
        var tableHead = row(table);
        var title = new TextView(this);
        title.setText("업체별 집하 수량");
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(INK);
        tableHead.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        var sort = new Button(this);
        ui.action(sort, RECORD, SELECTED, false);
        sort.setText(byCount ? "수량 많은 순" : "순번 순");
        sort.setTextSize(13);
        sort.setContentDescription("정렬 바꾸기, 지금 " + (byCount ? "수량 많은 순" : "순번 순"));
        sort.setOnClickListener(v -> { byCount = !byCount; render(true); });
        tableHead.addView(sort, new LinearLayout.LayoutParams(-2, ui.dp(44)));
        var rows = new ArrayList<>(summary.rows());
        if (byCount) rows.sort((a, b) -> a.count() != b.count() ? b.count() - a.count() : a.order() - b.order());
        tableRow(table, true, "업체", "집하 수량", "방문당 평균", "완료 일수", "집하 없음");
        for (var r : rows) {
            boolean business = PickupTally.business(r.key());
            tableRow(table, false, (business ? r.order() + ". " : "") + r.name(), r.count() + "건",
                    business ? String.format(Locale.ROOT, "%.1f건", r.average()) : "–",
                    r.doneDays() + "일", business ? r.noneDays() + "회" : "–");
        }
        text(table, "방문당 평균은 집하가 있던 날과 집하없음으로 완료한 날을 합친 날수로 나눈 값이에요.", 12, MUTED);
    }

    private Button navButton(LinearLayout parent, String arrow, String description, Runnable run) {
        var button = new Button(this);
        ui.action(button, INK, SURFACE, false);
        var shape = ui.shape(SURFACE, 12, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        button.setBackground(shape);
        button.setText(arrow);
        button.setTextSize(18);
        button.setContentDescription(description);
        button.setOnClickListener(v -> run.run());
        parent.addView(button, new LinearLayout.LayoutParams(ui.dp(52), ui.dp(48)));
        return button;
    }

    private void tile(LinearLayout parent, String name, int value, String unit, String hint) {
        var box = column();
        var shape = ui.shape(SURFACE, 12, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        box.setBackground(shape);
        box.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        var label = new TextView(this);
        label.setText(name);
        label.setTextSize(12);
        label.setTextColor(MUTED);
        box.addView(label);
        var number = new TextView(this);
        number.setText(value + " " + unit);
        number.setTextSize(22);
        number.setTypeface(null, Typeface.BOLD);
        number.setTextColor(INK);
        number.setPadding(0, ui.dp(4), 0, ui.dp(4));
        box.addView(number);
        var note = new TextView(this);
        note.setText(hint);
        note.setTextSize(11);
        note.setTextColor(MUTED);
        box.addView(note);
        var size = new LinearLayout.LayoutParams(0, -1, 1);
        size.setMargins(ui.dp(3), 0, ui.dp(3), ui.dp(10));
        parent.addView(box, size);
    }

    private void tableRow(LinearLayout parent, boolean header, String... cells) {
        var row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(header ? 36 : 48));
        row.setPadding(0, ui.dp(4), 0, ui.dp(4));
        if (header) row.setBackgroundColor(TONAL);
        float[] weights = {2.4f, 1.1f, 1.2f, 1f, 1f};
        for (int i = 0; i < cells.length; i++) {
            var cell = new TextView(this);
            cell.setText(cells[i]);
            cell.setTextSize(header ? 11 : 13);
            cell.setTextColor(header ? MUTED : INK);
            if (!header && i <= 1) cell.setTypeface(null, Typeface.BOLD);
            cell.setGravity(i == 0 ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.END | Gravity.CENTER_VERTICAL);
            cell.setPadding(ui.dp(i == 0 ? 6 : 2), 0, ui.dp(i == cells.length - 1 ? 6 : 2), 0);
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, weights[i]));
        }
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        if (!header) {
            var line = new View(this);
            line.setBackgroundColor(OUTLINE);
            parent.addView(line, new LinearLayout.LayoutParams(-1, ui.dp(1)));
        }
    }

    private void daily(LinearLayout page) {
        var days = store.history();
        if (days.isEmpty()) {
            var box = card(page);
            text(box, "아직 집하 기록이 없어요.", 15, MUTED);
            return;
        }
        var list = store.businesses();
        for (var day : days) {
            var box = card(page);
            var line = row(box);
            line.setMinimumHeight(ui.dp(48));
            var date = new TextView(this);
            date.setText(dateLabel(LocalDate.parse(day.date)));
            date.setTextSize(16);
            date.setTextColor(INK);
            line.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
            var total = new TextView(this);
            total.setText(day.total() + "건");
            total.setTextSize(17);
            total.setTypeface(null, Typeface.BOLD);
            total.setTextColor(INK);
            line.addView(total, new LinearLayout.LayoutParams(-2, -2));
            boolean open = day.date.equals(openDay);
            line.setOnClickListener(v -> { openDay = open ? null : day.date; render(true); });
            line.setContentDescription(dateLabel(LocalDate.parse(day.date)) + " 집하 " + day.total() + "건, "
                    + (open ? "접기" : "자세히 보기"));
            if (!open) continue;
            for (var e : day.counts.entrySet())
                text(box, PickupTally.name(e.getKey(), day, list) + "  " + e.getValue() + "건", 14, MUTED);
            for (String id : day.none)
                if (day.count(id) == 0) text(box, PickupTally.name(id, day, list) + "  집하없음", 14, MUTED);
        }
    }

    private static String dateLabel(LocalDate date) {
        return date.getYear() + "." + date.getMonthValue() + "." + date.getDayOfMonth() + " ("
                + date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")";
    }

    // ---- shared views (same light layout as 배송 현황) ----

    private LinearLayout card(LinearLayout parent) {
        var view = column();
        var shape = ui.shape(SURFACE, 12, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        view.setBackground(shape);
        view.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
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
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ui.dp(8);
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
