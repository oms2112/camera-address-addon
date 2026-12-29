package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

public final class DeliveryMemosActivity extends Activity {
    private DashboardUi ui;
    private SharedPreferences settings;
    private LinearLayout list;
    private TextView listTitle;
    private List<DeliveryMemo> memos;
    private List<PhoneMemo> phoneMemos;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        settings = AddonState.preferences(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        LinearLayout page = column();
        page.setPadding(dp(12), dp(4), dp(12), dp(16));
        scroll.addView(page);
        setContentView(scroll);
        ui.subpageHeader(page, "배송 메모");
        TextView hint = label(page, "카메라 배너에 메모가 표시돼요. 주소를 모르는 전화는 뒷번호로 적어 두세요. 뒷번호 메모는 오늘만 보관해요.", 14);
        hint.setTextColor(ui.muted);
        hint.setPadding(dp(2), dp(4), dp(2), dp(8));
        ui.pageAction(page, "뒷번호 메모 추가", R.drawable.ui_note, true, () -> editPhone(-1));
        ui.pageAction(page, "동·호수 메모 추가", R.drawable.ui_note, false, () -> edit(-1));
        listTitle = ui.listTitle(page, "");
        list = column();
        page.addView(list);
    }

    @Override protected void onResume() {
        super.onResume();
        memos = DeliveryMemoStore.read(settings);
        PhoneMemoStore.purge(settings);
        phoneMemos = PhoneMemoStore.read(settings);
        render();
    }

    private void render() {
        list.removeAllViews();
        listTitle.setText("저장된 메모 " + (memos.size() + phoneMemos.size()) + "건");
        if (memos.isEmpty() && phoneMemos.isEmpty()) ui.emptyState(list, R.drawable.ui_note, "저장된 메모가 없습니다.",
                "뒷번호나 동·호수로 메모를 추가하세요.");
        for (int i = 0; i < phoneMemos.size(); i++) {
            int index = i;
            PhoneMemo memo = phoneMemos.get(i);
            ui.listItem(list, "뒷번호 " + memo.tail(), "오늘만 · " + memo.text(), () -> editPhone(index));
        }
        for (int i = 0; i < memos.size(); i++) {
            int index = i;
            DeliveryMemo memo = memos.get(i);
            String title = memo.building().isEmpty() ? memo.unitLabel() : memo.building() + " " + memo.unitLabel();
            ui.listItem(list, title, "메모 · " + memo.text(), () -> edit(index));
        }
    }

    private void editPhone(int index) {
        boolean existing = index >= 0;
        PhoneMemo original = existing ? phoneMemos.get(index) : new PhoneMemo("", "", "");
        LinearLayout form = column();
        form.setPadding(dp(20), 0, dp(20), dp(8));
        EditText tail = field(form, "전화번호 뒷 4자리", original.tail(), InputType.TYPE_CLASS_NUMBER, 4);
        EditText note = field(form, "메모", original.text(), InputType.TYPE_CLASS_TEXT, PhoneMemo.TEXT_LIMIT);
        note.setHint("경비실에 맡겨 주세요");
        button(form, "문 앞", () -> note.setText("문 앞"));
        button(form, "경비실", () -> note.setText("경비실"));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existing ? "뒷번호 메모 수정" : "뒷번호 메모 추가")
                .setView(scroll).setNegativeButton("취소", null).setPositiveButton("저장", null);
        if (existing) {
            builder.setNeutralButton("삭제", (dialog, action) -> new AlertDialog.Builder(this)
                    .setMessage("뒷번호 " + original.tail() + " 메모를 삭제할까요?")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("삭제", (confirm, which) -> {
                        phoneMemos.remove(original);
                        savePhones();
                    }).show());
        }
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            PhoneMemo memo = new PhoneMemo(value(tail), value(note), PhoneMemoStore.today());
            if (!PhoneMemo.validTail(memo.tail())) {
                tail.setError("뒷 4자리를 숫자로 입력해 주세요.");
                return;
            }
            if (memo.text().isEmpty()) {
                note.setError("메모를 입력해 주세요.");
                return;
            }
            for (PhoneMemo other : phoneMemos) {
                if (other != original && other.tail().equals(memo.tail())) {
                    tail.setError("이 뒷번호의 메모가 이미 있습니다. 목록에서 수정해 주세요.");
                    return;
                }
            }
            if (!existing && phoneMemos.size() >= PhoneMemo.MAX) {
                tail.setError("오늘 메모가 너무 많습니다. 지난 메모를 지워 주세요.");
                return;
            }
            int at = phoneMemos.indexOf(original);
            if (at >= 0) phoneMemos.set(at, memo);
            else phoneMemos.add(0, memo);
            savePhones();
            dialog.dismiss();
        });
    }

    private void savePhones() {
        PhoneMemoStore.save(settings, phoneMemos);
        render();
    }

    private void edit(int index) {
        boolean existing = index >= 0;
        DeliveryMemo original = existing ? memos.get(index) : new DeliveryMemo("", "", "", "");
        LinearLayout form = column();
        form.setPadding(dp(20), 0, dp(20), dp(8));
        EditText building = field(form, "건물·단지명 (선택)", original.building(), InputType.TYPE_CLASS_TEXT, 45);
        label(form, "다른 단지에도 같은 동·호수가 있다면 등록한 단지명을 넣어 주세요.", 13);
        LinearLayout numbers = new LinearLayout(this);
        form.addView(numbers);
        LinearLayout left = column();
        LinearLayout right = column();
        var leftParams = new LinearLayout.LayoutParams(0, -2, 1);
        leftParams.setMarginEnd(dp(8));
        numbers.addView(left, leftParams);
        numbers.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        EditText dong = field(left, "동 (선택)", original.dong(), InputType.TYPE_CLASS_NUMBER, 4);
        EditText room = field(right, "호수", original.room(), InputType.TYPE_CLASS_NUMBER, 6);
        EditText note = field(form, "메모", original.text(), InputType.TYPE_CLASS_TEXT, DeliveryMemo.TEXT_LIMIT);
        note.setHint("반품 또는 ○○아파트 101동 201호로 변경");
        LinearLayout presets = new LinearLayout(this);
        form.addView(presets);
        button(presets, "반품", () -> note.setText("반품"));
        button(presets, "수취거부", () -> note.setText("수취거부"));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(existing ? "메모 수정" : "메모 추가")
                .setView(scroll).setNegativeButton("취소", null).setPositiveButton("저장", null);
        if (existing) {
            builder.setNeutralButton("삭제", (dialog, action) -> new AlertDialog.Builder(this)
                    .setMessage(original.unitLabel() + " 메모를 삭제할까요?")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("삭제", (confirm, which) -> {
                        memos.remove(index);
                        save();
                    }).show());
        }
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            DeliveryMemo memo = new DeliveryMemo(value(building), value(dong), value(room), value(note));
            if (!DeliveryMemo.validNumbers(memo.dong(), memo.room())) {
                room.setError("동·호수는 숫자로 입력해 주세요. 호수는 필수입니다.");
                return;
            }
            if (memo.text().isEmpty()) {
                note.setError("메모를 입력해 주세요.");
                return;
            }
            for (int i = 0; i < memos.size(); i++) {
                if (i != index && memo.sameKey(memos.get(i))) {
                    room.setError("이 배송지의 메모가 이미 있습니다. 목록에서 수정해 주세요.");
                    return;
                }
            }
            if (existing) memos.set(index, memo);
            else memos.add(0, memo);
            save();
            dialog.dismiss();
        });
    }

    private void save() {
        DeliveryMemoStore.save(settings, memos);
        render();
    }

    private String value(EditText input) { return input.getText().toString().trim(); }

    private EditText field(LinearLayout parent, String title, String value, int inputType, int limit) {
        label(parent, title, 14);
        EditText input = new EditText(this);
        ui.input(input);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        input.setText(value);
        parent.addView(input);
        return input;
    }

    private TextView label(LinearLayout parent, String title, int size) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextSize(size);
        view.setPadding(0, dp(6), 0, dp(6));
        parent.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String title, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setOnClickListener(view -> action.run());
        ui.action(button, ui.ink, ui.surface, true);
        LinearLayout.LayoutParams item = new LinearLayout.LayoutParams(-1, -2);
        item.topMargin = dp(8);
        parent.addView(button, item);
        return button;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
