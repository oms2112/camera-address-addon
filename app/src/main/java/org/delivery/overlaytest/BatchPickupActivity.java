package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class BatchPickupActivity extends Activity {
    private static final int ALL = 0, SINGLE = 1;
    private static final class Session {
        final PickupBatch batch = new PickupBatch();
        final String[] raw = {"", ""};
    }

    private Session session;
    private DashboardUi ui;
    private LinearLayout list;
    private ScrollView scroll;
    private TextView count, footer;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Object retained = getLastNonConfigurationInstance();
        session = retained instanceof Session current ? current : new Session();
        ui = new DashboardUi(this);
        PickupRuleStore.initialize(this);
        LinearLayout root = column();
        root.setBackgroundColor(ui.background);
        root.setPadding(ui.dp(16), 0, ui.dp(16), 0);
        LinearLayout title = row(root);
        Button back = addButton(title, "‹ 단건", this::finish);
        back.setContentDescription("단건 접수로 돌아가기");
        TextView heading = text(title, "다건 접수", 22, ui.ink);
        heading.setGravity(android.view.Gravity.CENTER);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button history = addButton(title, "내역", () -> {});
        history.setEnabled(false);
        history.setAlpha(0.5f);
        history.setContentDescription("접수 내역 · 개발 예정");

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var page = column();
        scroll.addView(page);
        var controls = card(page);
        count = text(controls, "", 17, ui.ink);
        count.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout imports = row(controls);
        equal(imports, addButton(imports, "전체 붙여넣기", () -> input(ALL)));
        equal(imports, addButton(imports, "문자 개별 추가", () -> input(SINGLE)));
        LinearLayout edits = row(controls);
        equal(edits, addButton(edits, "직접 추가", () -> edit(new PickupBatchItem(), true, false)));
        equal(edits, addButton(edits, "공통 정보", () -> edit(null, false, true)));
        LinearLayout selection = row(controls);
        equal(selection, addButton(selection, "전체 선택", () -> { session.batch.selectAll(true); render(); }));
        equal(selection, addButton(selection, "선택 해제", () -> { session.batch.selectAll(false); render(); }));
        list = column();
        page.addView(list);
        footer = text(root, "", 15, ui.ink);
        footer.setPadding(0, ui.dp(12), 0, ui.dp(12));
        setContentView(root);
        render();
    }

    @Override public Object onRetainNonConfigurationInstance() { return session; }

    private void input(int mode) {
        var field = new EditText(this);
        field.setSaveEnabled(false);
        field.setText(session.raw[mode]);
        field.setMinLines(4);
        field.setMaxLines(9);
        field.setGravity(android.view.Gravity.TOP);
        field.setHint(mode == ALL ? "접수 문자를 붙여넣으세요. 건 사이에 ---를 넣을 수 있습니다." : "접수 문자 한 건을 붙여넣으세요.");
        var dialog = new AlertDialog.Builder(this).setTitle(mode == ALL ? "전체 문자 붙여넣기" : "문자 개별 추가")
                .setView(ui.dialogField(field)).setNegativeButton("닫기", null).setPositiveButton("분석", null).create();
        dialog.setOnDismissListener(box -> session.raw[mode] = field.getText().toString());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            var rules = PickupRuleStore.rules();
            if (rules == null) { field.setError("문자 분석 규칙을 불러오는 중입니다."); return; }
            String raw = field.getText().toString();
            session.raw[mode] = raw;
            var result = new BatchPickupParser(rules).parse(raw, mode == SINGLE);
            if (!result.errors().isEmpty()) {
                field.setError(String.join("\n", result.errors().stream().distinct().toArray(String[]::new)));
                return;
            }
            dialog.dismiss();
            if (result.confirmationRequired() || session.batch.items().size() >= PickupBatch.LIMIT)
                preview(result.items(), mode);
            else if (session.batch.add(result.items())) {
                session.raw[mode] = "";
                render();
            }
        });
    }

    private void preview(List<PickupBatchItem> items, int mode) {
        int available = PickupBatch.LIMIT - session.batch.items().size();
        boolean[] checked = new boolean[items.size()];
        var labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            checked[i] = items.size() <= available;
            labels[i] = title(item) + "\n" + shown(item, "r기본주소");
        }
        var builder = new AlertDialog.Builder(this).setTitle("분리된 접수 건 " + items.size() + "건")
                .setMultiChoiceItems(labels, checked, (box, index, selected) -> checked[index] = selected)
                .setNegativeButton("원문 편집", (box, action) -> input(mode))
                .setPositiveButton("선택 건 추가", null);
        if (available > 0 && items.size() > available) builder.setNeutralButton("앞 " + available + "건 선택", null);
        var dialog = builder.create();
        dialog.show();
        if (available > 0 && items.size() > available) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                for (int i = 0; i < checked.length; i++) {
                    checked[i] = i < available;
                    dialog.getListView().setItemChecked(i, checked[i]);
                }
            });
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            var selected = new ArrayList<PickupBatchItem>();
            for (int i = 0; i < checked.length; i++) if (checked[i]) selected.add(items.get(i));
            if (selected.isEmpty() || !session.batch.add(selected)) {
                notice(available == 0 ? "목록이 가득 찼습니다. 원문은 유지됩니다." : "추가할 접수 건을 " + available + "건 이하로 선택하세요.");
                return;
            }
            if (selected.size() == items.size()) session.raw[mode] = "";
            dialog.dismiss();
            render();
        });
        if (items.size() > available) notice("최대 20건까지 추가할 수 있습니다. 원문은 유지됩니다.");
    }

    private void render() {
        int previousScroll = scroll.getScrollY();
        list.removeAllViews();
        var items = session.batch.items();
        count.setText(items.size() + " / 20건");
        footer.setText("선택 " + items.stream().filter(item -> item.selected).count()
                + "건 · 입력 가능 " + session.batch.selectedReady() + "건\n자동 접수 및 내역 · 개발 예정");
        if (items.isEmpty()) text(list, "접수 문자를 붙여넣거나 직접 추가하세요.", 14, ui.muted);
        for (int i = 0; i < items.size(); i++) showItem(items.get(i), i, items.size());
        scroll.post(() -> scroll.scrollTo(0, previousScroll));
    }

    private void showItem(PickupBatchItem item, int index, int total) {
        LinearLayout card = card(list);
        LinearLayout header = row(card);
        CheckBox selected = new CheckBox(this);
        selected.setMinHeight(ui.dp(48));
        selected.setMinWidth(ui.dp(48));
        selected.setContentDescription((index + 1) + "번째 접수 선택");
        selected.setChecked(item.selected);
        header.addView(selected);
        selected.setOnCheckedChangeListener((button, checked) -> { item.selected = checked; render(); });
        Button expand = addButton(header, title(item) + (item.expanded ? "  ▴" : "  ▾"),
                () -> { item.expanded = !item.expanded; render(); });
        equal(header, expand);
        text(card, "보내는 주소  " + shown(item, "s기본주소"), 14, ui.muted);
        text(card, "받는 주소  " + shown(item, "r기본주소"), 14, ui.ink);
        text(card, shown(item, "상품명") + " · " + shown(item, "운임구분"), 14, ui.ink);
        List<String> issues = session.batch.issues(item);
        text(card, issues.isEmpty() ? "입력 가능" : "확인 필요 · " + String.join(", ", issues),
                13, issues.isEmpty() ? 0xFF15803D : ui.warning);
        if (!item.expanded) return;
        String duplicate = session.batch.duplicate(item);
        if (!duplicate.isEmpty()) addButton(card, "중복 후보 확인", () -> new AlertDialog.Builder(this)
                .setMessage("같은 수하인·주소·상품·수량의 접수 건이 있습니다. 별도 건으로 유지할까요?")
                .setNegativeButton("취소", null).setPositiveButton("확인", (box, action) -> {
                    item.reviewedDuplicate = duplicate;
                    render();
                }).show());
        LinearLayout actions = row(card);
        equal(actions, addButton(actions, "수정", () -> edit(item, false, false)));
        Button up = addButton(actions, "↑", () -> { session.batch.move(item, -1); render(); });
        up.setContentDescription("위로 이동");
        up.setEnabled(index > 0);
        Button down = addButton(actions, "↓", () -> { session.batch.move(item, 1); render(); });
        down.setContentDescription("아래로 이동");
        down.setEnabled(index + 1 < total);
        addButton(actions, "삭제", () -> new AlertDialog.Builder(this).setTitle("접수 건 삭제")
                .setNegativeButton("취소", null).setPositiveButton("삭제", (box, action) -> {
                    session.batch.remove(item);
                    render();
                }).show());
        for (var entry : fields(false).entrySet()) {
            String key = entry.getKey();
            text(card, entry.getValue() + "  " + shown(item, key) + "  ·  " + session.batch.origin(item, key), 13, ui.muted);
        }
    }

    private void edit(PickupBatchItem item, boolean adding, boolean common) {
        if (adding && session.batch.items().size() >= PickupBatch.LIMIT) { notice("최대 20건까지 추가할 수 있습니다."); return; }
        var edit = new DashboardSheet(ui, common ? "공통 정보" : adding ? "직접 접수 추가" : "접수 정보 수정",
                R.drawable.ui_box_add, ui.info);
        var entries = new LinkedHashMap<String, EditText>();
        var initial = new LinkedHashMap<String, String>();
        var inherit = new LinkedHashMap<String, CheckBox>();
        for (var entry : fields(common).entrySet()) {
            String key = entry.getKey(), label = entry.getValue();
            LinearLayout group = edit.group(edit.body);
            edit.caption(group, label, false, common ? "공통" : session.batch.origin(item, key));
            int type = key.contains("전화번호") ? android.text.InputType.TYPE_CLASS_PHONE
                    : key.equals("박스 수량") ? android.text.InputType.TYPE_CLASS_NUMBER
                    : android.text.InputType.TYPE_CLASS_TEXT;
            EditText field = edit.input(group, label, type, 1);
            field.setSaveEnabled(false);
            String value = common ? session.batch.common(key) : item.local(key);
            initial.put(key, value);
            field.setText(value);
            if (!common && !item.explicit(key) && !session.batch.get(item, key).isEmpty())
                field.setHint(session.batch.get(item, key));
            entries.put(key, field);
            if (!common && (key.startsWith("s") || PickupBatch.DEFAULTS.containsKey(key) || key.equals("상품명"))) {
                var check = new CheckBox(this);
                check.setMinHeight(ui.dp(48));
                check.setText("공통 또는 기본값 사용");
                check.setChecked(!item.explicit(key) && !item.uncertain(key));
                field.setEnabled(!check.isChecked());
                check.setOnCheckedChangeListener((view, checked) -> field.setEnabled(!checked));
                group.addView(check);
                inherit.put(key, check);
            }
        }
        edit.open(() -> {
            for (var entry : entries.entrySet()) {
                String key = entry.getKey(), value = entry.getValue().getText().toString().trim();
                if (common) session.batch.setCommon(key, value);
                else if (inherit.containsKey(key) && inherit.get(key).isChecked()) item.inherit(key);
                else if (!value.equals(initial.get(key))
                        || inherit.containsKey(key) && !item.explicit(key) && !item.uncertain(key))
                    item.edit(key, value);
            }
            if (adding && !session.batch.add(List.of(item))) { notice("최대 20건까지 추가할 수 있습니다."); return; }
            edit.dismiss();
            render();
        }, () -> entries.entrySet().stream().anyMatch(entry -> !entry.getValue().getText().toString().equals(initial.get(entry.getKey())))
                || inherit.entrySet().stream().anyMatch(entry -> entry.getValue().isChecked() == (item.explicit(entry.getKey()) || item.uncertain(entry.getKey()))));
    }

    private static LinkedHashMap<String, String> fields(boolean common) {
        var fields = new LinkedHashMap<String, String>();
        for (String side : common ? new String[]{"s"} : new String[]{"s", "r"}) {
            for (String field : PickupText.PARTY_FIELDS)
                fields.put(side + field, (side.equals("s") ? "송하인 " : "수하인 ") + field);
        }
        for (String field : PickupBatch.CARGO) fields.put(field, field.equals("화물중량") ? "화물중량 (kg)" : field);
        return fields;
    }

    private String title(PickupBatchItem item) { return shown(item, "s이름") + " → " + shown(item, "r이름"); }
    private String shown(PickupBatchItem item, String key) {
        String value = session.batch.get(item, key);
        return value.isEmpty() ? "미입력" : value;
    }
    private void notice(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private LinearLayout column() {
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private LinearLayout row(LinearLayout parent) {
        var layout = new LinearLayout(this);
        layout.setGravity(android.view.Gravity.CENTER_VERTICAL);
        parent.addView(layout, new LinearLayout.LayoutParams(-1, -2));
        return layout;
    }
    private LinearLayout card(LinearLayout parent) {
        LinearLayout layout = column();
        layout.setBackground(ui.shape(ui.surface, 16, false));
        layout.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = ui.dp(12);
        parent.addView(layout, params);
        return layout;
    }
    private TextView text(LinearLayout parent, String value, int size, int color) {
        var view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, ui.dp(3), 0, ui.dp(3));
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }
    private Button addButton(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        ui.action(button, ui.info, ui.tonal, false);
        button.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(-2, -2);
        params.setMargins(ui.dp(2), ui.dp(3), ui.dp(2), ui.dp(3));
        parent.addView(button, params);
        return button;
    }
    private void equal(LinearLayout parent, Button child) {
        var params = (LinearLayout.LayoutParams) child.getLayoutParams();
        params.width = 0;
        params.weight = 1;
        child.setLayoutParams(params);
    }
}
