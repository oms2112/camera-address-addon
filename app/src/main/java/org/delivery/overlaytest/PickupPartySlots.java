package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Uses the installed app's existing sender and recipient preset storage keys. */
final class PickupPartySlots {
    static void show(DashboardUi ui, String side, Supplier<Map<String, String>> draft, Consumer<Map<String, String>> use) {
        var prefs = ui.activity.getSharedPreferences("pickup_presets", Activity.MODE_PRIVATE);
        boolean sender = side.equals("s");
        var sheet = new DashboardSheet(ui, sender ? "고정 보내는 사람" : "고정 받는 사람",
                R.drawable.ui_contact, ui.info, "닫기");
        for (int i = 0; i < 3; i++) {
            String title = "슬롯 " + (i + 1), prefix = (sender ? "sender" : "recipient") + i + "_";
            String name = prefs.getString(prefix + "이름", "");
            var group = sheet.group(sheet.body);
            var apply = sheet.button(title + " · " + (name.isEmpty() ? "비어 있음" : name), ui.ink, ui.tonal, () -> {
                var values = new LinkedHashMap<String, String>();
                for (String field : PickupText.PARTY_FIELDS) values.put(side + field, prefs.getString(prefix + field, ""));
                use.accept(values);
                sheet.dismiss();
            });
            apply.setEnabled(!name.isEmpty());
            group.addView(apply, new LinearLayout.LayoutParams(-1, -2));
            var actions = new LinearLayout(ui.activity);
            group.addView(actions, new LinearLayout.LayoutParams(-1, -2));
            actions.addView(sheet.button(name.isEmpty() ? "추가" : "수정", ui.info, ui.surface, () -> {
                sheet.dismiss();
                edit(ui, side, draft, use, title, prefix, name.isEmpty());
            }), new LinearLayout.LayoutParams(-2, -2));
            if (!name.isEmpty()) actions.addView(sheet.button("삭제", ui.accent, ui.surface, () -> new AlertDialog.Builder(ui.activity)
                    .setTitle(title + " 저장 정보를 삭제할까요?")
                    .setNegativeButton("취소", null).setPositiveButton("삭제", (d, w) -> {
                        var change = prefs.edit();
                        for (String field : PickupText.PARTY_FIELDS) change.remove(prefix + field);
                        change.apply();
                        sheet.dismiss();
                        show(ui, side, draft, use);
                    }).show()), new LinearLayout.LayoutParams(-2, -2));
        }
        sheet.open(sheet::dismiss, () -> false);
    }

    private static void edit(DashboardUi ui, String side, Supplier<Map<String, String>> draft,
                             Consumer<Map<String, String>> use, String title, String prefix, boolean adding) {
        var prefs = ui.activity.getSharedPreferences("pickup_presets", Activity.MODE_PRIVATE);
        var sheet = new DashboardSheet(ui, title + " 저장 정보 " + (adding ? "추가" : "수정"), R.drawable.ui_edit, ui.info);
        var initial = new LinkedHashMap<String, String>();
        var fields = new LinkedHashMap<String, EditText>();
        var defaults = draft.get();
        for (String field : PickupText.PARTY_FIELDS) {
            var group = sheet.group(sheet.body);
            sheet.caption(group, field, field.equals("이름") || field.equals("전화번호1"), "");
            var input = sheet.input(group, field, InputType.TYPE_CLASS_TEXT, 1);
            if (field.startsWith("전화번호")) input.setRawInputType(InputType.TYPE_CLASS_PHONE);
            String value = adding ? defaults.getOrDefault(side + field, "") : prefs.getString(prefix + field, "");
            initial.put(field, value);
            input.setText(value);
            fields.put(field, input);
        }
        sheet.open(() -> {
            var change = prefs.edit();
            for (var entry : fields.entrySet()) {
                String field = entry.getKey(), value = entry.getValue().getText().toString().trim();
                String issue = field.equals("기본주소") ? null : PickupPartyEdit.valueIssue(field, value);
                if (issue != null) {
                    entry.getValue().setError(issue);
                    entry.getValue().requestFocus();
                    return;
                }
                change.putString(prefix + field, value);
            }
            change.apply();
            sheet.dismiss();
            show(ui, side, draft, use);
        }, () -> fields.entrySet().stream().anyMatch(e -> !e.getValue().getText().toString().equals(initial.get(e.getKey()))));
    }

    private PickupPartySlots() {}
}
