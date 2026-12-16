package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

public final class AddressAliasesActivity extends Activity {
    private DashboardUi ui;
    private SharedPreferences settings;
    private List<AddressAliases.Entry> entries;
    private LinearLayout list;
    private TextView listTitle;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        settings = AddonState.preferences(this);
        AddressAliasStore.removeOldSeed(settings);
        entries = AddressAliasStore.read(settings);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        LinearLayout content = column();
        content.setPadding(dp(12), dp(4), dp(12), dp(16));
        scroll.addView(content);
        setContentView(scroll);
        ui.subpageHeader(content, "주소 등록");
        TextView hint = new TextView(this);
        hint.setText("등록 주소와 일치하면 아파트명과 동·호수만 표시합니다.");
        hint.setTextColor(ui.muted);
        hint.setTextSize(14);
        hint.setPadding(dp(2), dp(4), dp(2), dp(8));
        content.addView(hint);
        ui.pageAction(content, "주소 추가", R.drawable.ui_pin, true, () -> edit(-1));
        listTitle = ui.listTitle(content, "");
        list = column();
        content.addView(list);
        render();
    }

    private void render() {
        list.removeAllViews();
        listTitle.setText("등록 주소 " + entries.size() + "곳");
        if (entries.isEmpty()) ui.emptyState(list, R.drawable.ui_pin, "등록된 주소가 없습니다.",
                "아파트명과 지번·도로명 주소를 추가하세요.");
        for (int i = 0; i < entries.size(); i++) {
            int index = i;
            AddressAliases.Entry entry = entries.get(i);
            String detail = (entry.parcel().isEmpty() ? "" : "지번 " + entry.parcel())
                    + (entry.parcel().isEmpty() || entry.road().isEmpty() ? "" : "\n")
                    + (entry.road().isEmpty() ? "" : "도로명 " + entry.road());
            ui.listItem(list, entry.name(), detail, () -> edit(index));
        }
    }

    private void edit(int index) {
        boolean existing = index >= 0;
        AddressAliases.Entry original = existing ? entries.get(index) : new AddressAliases.Entry("", "", "");
        LinearLayout fields = column();
        fields.setPadding(dp(20), 0, dp(20), 0);
        EditText name = field(fields, "아파트명", original.name());
        EditText parcel = field(fields, "지번", original.parcel());
        EditText road = field(fields, "도로명 주소", original.road());
        TextView dongLabel = new TextView(this);
        dongLabel.setText("동 번호 형식");
        fields.addView(dongLabel);
        int[] digitOptions = {-1, 0, 1, 2, 3, 4};
        Spinner dong = new Spinner(this);
        ArrayAdapter<String> options = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
                new String[]{"자동", "동 없음", "동 있음 · 한 자리", "동 있음 · 두 자리",
                        "동 있음 · 세 자리", "동 있음 · 네 자리"});
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dong.setAdapter(options);
        for (int i = 0; i < digitOptions.length; i++) {
            if (digitOptions[i] == original.dongDigits()) dong.setSelection(i);
        }
        fields.addView(dong);
        ScrollView form = new ScrollView(this);
        form.addView(fields);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existing ? "주소 수정" : "주소 추가")
                .setView(form).setNegativeButton("취소", null).setPositiveButton("저장", null);
        if (existing) builder.setNeutralButton("삭제", (dialog, which) ->
                new AlertDialog.Builder(this).setMessage(original.name() + " 주소 등록을 삭제할까요?")
                        .setNegativeButton("취소", null).setPositiveButton("삭제", (confirm, action) -> {
                            entries.remove(index);
                            save();
                        }).show());
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            AddressAliases.Entry entry = new AddressAliases.Entry(name.getText().toString().trim(),
                    parcel.getText().toString().trim(), road.getText().toString().trim(),
                    digitOptions[dong.getSelectedItemPosition()]);
            String error = AddressAliases.validate(entry, entries, index);
            if (error != null) {
                android.widget.Toast.makeText(this, error, android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (existing) entries.set(index, entry);
            else entries.add(entry);
            save();
            dialog.dismiss();
        });
    }

    private void save() {
        AddressAliasStore.save(settings, entries);
        render();
    }

    private EditText field(LinearLayout content, String hint, String value) {
        TextView label = new TextView(this);
        label.setText(hint);
        content.addView(label);
        EditText field = new EditText(this);
        ui.input(field);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setHint(hint);
        field.setText(value);
        content.addView(field);
        return field;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
