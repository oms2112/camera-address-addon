package org.delivery.overlaytest;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** Shared cargo input controls. Activities own persistence and supply effective values and sources. */
final class PickupCargoEditor {
    static final String PRODUCT = "상품명", AMOUNT = "화물가액", QUANTITY = "박스 수량", PAYMENT = "운임구분",
            SIZE = "박스 규격", REQUEST = "배송요청사항", FRESH = "신선식품", SERVICE = "배송 유형";
    private static final String OTHER = "기타 (직접 입력)";
    private static final String[] ORDER = {PRODUCT, AMOUNT, PickupFare.FIELD, QUANTITY, PAYMENT, SIZE, REQUEST, FRESH, SERVICE};
    enum Scope { SINGLE, COMMON, ITEM }

    private final DashboardSheet sheet;
    private final DashboardUi ui;
    private final Context context;
    private final Scope scope;
    private final int tile;
    private final Function<String, PickupCargoDraft> values;
    private final Map<String, Field> fields = new LinkedHashMap<>();
    private final String weight;
    private boolean sizeReview;
    private boolean sizeSelected;
    private boolean binding;
    private EditText typing;

    PickupCargoEditor(DashboardSheet sheet, Scope scope, int tile, Function<String, PickupCargoDraft> values,
                      String weight, boolean sizeReview) {
        this.sheet = sheet;
        ui = sheet.ui;
        context = ui.activity;
        this.scope = scope;
        this.tile = tile;
        this.values = values;
        this.weight = weight;
        this.sizeReview = sizeReview;
    }

    void addAll() {
        for (String key : ORDER) {
            add(key, null);
            if (key.equals(AMOUNT) && scope == Scope.SINGLE
                    && fields.get(key).draft.originalSource.equals("기본값")) {
                TextView note = sheet.text("기본 설정값입니다. 고객이 신고한 가액을 확인하세요.", 12);
                note.setTextColor(ui.warning);
                sheet.group(sheet.body).addView(note);
            }
        }
    }

    EditText add(String key, Consumer<String> immediate) {
        Field field = new Field(key, sheet.group(sheet.body), values.apply(key));
        fields.put(key, field);
        boolean switchField = key.equals(FRESH) || key.equals(SERVICE);
        if (!switchField && (scope != Scope.SINGLE || !(key.equals(SIZE) || key.equals(REQUEST))))
            field.caption = sheet.caption(field.group, key, key.equals(PRODUCT), "");
        if (scope != Scope.SINGLE && !switchField) addSource(field, (LinearLayout) field.caption.getParent());
        switch (key) {
            case QUANTITY -> quantity(field);
            case PAYMENT -> payment(field, immediate);
            case SIZE -> size(field);
            case REQUEST -> request(field);
            case FRESH, SERVICE -> toggle(field);
            default -> text(field);
        }
        refresh(field);
        if (key.equals(SIZE) || key.equals(PickupFare.FIELD)) refreshDerivedFare();
        return field.input;
    }

    private void addSource(Field field, LinearLayout row) {
        field.caption.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        Button mode = sheet.button("", ui.info, ui.tonal, () -> chooseSource(field));
        mode.setContentDescription(field.key + " 출처 변경");
        mode.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_chevron, ui.info, 16), null, null, null);
        mode.setBackground(new android.graphics.drawable.InsetDrawable(mode.getBackground(), 0, ui.dp(8), 0, ui.dp(8)));
        mode.setPaddingRelative(ui.dp(16), 0, ui.dp(6), 0);
        var params = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        params.setMarginStart(ui.dp(4));
        row.addView(mode, params);
    }

    String value(String key) { return fields.get(key).draft.value(); }
    boolean isInherited(String key) { return fields.get(key).draft.mode() == PickupCargoDraft.Mode.INHERIT; }
    EditText input(String key) { Field field = fields.get(key); return field == null ? null : field.input; }
    boolean sizeSelected() { return sizeSelected; }
    boolean dirty() {
        return sizeSelected || fields.values().stream().anyMatch(field -> field.draft.mode() != PickupCargoDraft.Mode.ORIGINAL);
    }

    void changes(BiConsumer<String, PickupCargoDraft> apply) {
        fields.forEach((key, field) -> {
            if (field.draft.mode() != PickupCargoDraft.Mode.ORIGINAL) apply.accept(key, field.draft);
        });
    }

    boolean validateBatch() {
        if (!validateFare()) return false;
        for (Field field : fields.values()) {
            if (field.draft.mode() != PickupCargoDraft.Mode.OVERRIDE) continue;
            String value = field.draft.value();
            String problem = null;
            if (field.otherChosen && value.isEmpty()) problem = "기타 배송요청사항을 입력하거나 ‘없음’을 선택하세요.";
            else if (!value.isEmpty()) {
                if (field.key.equals(PickupFare.FIELD) && PickupFare.digits(value).isEmpty())
                    problem = "0 이상의 원 단위 정수를 입력하세요.";
                else if (field.key.equals(AMOUNT)) problem = field.draft.declaredValueIssue();
                else if (field.key.equals(QUANTITY)) problem = PickupFare.quantityIssue(value);
            }
            if (problem != null) {
                error(field.key, problem);
                return false;
            }
        }
        return true;
    }

    boolean validateFare() {
        if (!fields.containsKey(PickupFare.FIELD)) return true;
        String size = fields.containsKey(SIZE) ? value(SIZE) : "";
        String problem = PickupFare.issue(value(PickupFare.FIELD), size);
        if (problem == null) return true;
        error(PickupFare.FIELD, problem);
        return false;
    }

    private void refreshDerivedFare() {
        var fare = fields.get(PickupFare.FIELD);
        var size = fields.get(SIZE);
        if (fare == null || size == null) return;
        fare.draft.useDerivedDefault(PickupFare.defaultFor(size.draft.value()));
        refresh(fare);
    }

    void error(String key, String problem) {
        EditText input = input(key);
        if (input == null || problem == null) return;
        sheet.outline(input, true);
        input.setError(problem);
        input.requestFocus();
        input.post(() -> input.requestRectangleOnScreen(new android.graphics.Rect(0, 0, input.getWidth(), input.getHeight())));
    }

    private void chooseSource(Field field) {
        var draft = field.draft;
        boolean item = scope == Scope.ITEM;
        String inherit = draft.fallbackSource.equals("미입력") ? "개별값 해제 · 미입력"
                : draft.fallbackSource + " 적용";
        if (!item) inherit = draft.fallbackSource.equals("미입력") ? "공통값 해제" : "공통값 해제 · 기본값 사용";
        if (draft.optional()) inherit = "빈칸으로 되돌리기";
        String edit = item ? "현재 값을 개별값으로 지정" : scope == Scope.SINGLE ? "현재 값을 직접 지정" : "현재 값을 공통값으로 지정";
        if (scope == Scope.SINGLE) inherit = "규격 기본 운임 복원";
        boolean inherited = draft.mode() == PickupCargoDraft.Mode.INHERIT
                || draft.mode() == PickupCargoDraft.Mode.ORIGINAL
                && (draft.originalSource.equals(draft.fallbackSource) || draft.originalSource.equals("공통 · 문자 분석"));
        String[] choices = item && !draft.optional() ? new String[]{edit, inherit, "개별값을 비워 두기"} : new String[]{edit, inherit};
        int selected = inherited || draft.optional() && draft.inputValue().isEmpty() ? 1
                : draft.value().isEmpty() && item ? 2 : 0;
        new AlertDialog.Builder(context).setTitle(field.key + " 값의 출처")
                .setSingleChoiceItems(choices, selected, (dialog, choice) -> {
                    if (choice == 1) {
                        field.otherChosen = false;
                        draft.inherit();
                    } else if (choice == 2) {
                        field.otherChosen = false;
                        draft.edit("", true);
                    } else if (!draft.inputValue().isEmpty()) {
                        draft.edit(draft.inputValue(), true);
                    } else if (field.key.equals(REQUEST)) {
                        field.otherChosen = true;
                        draft.editInput("", true);
                    }
                    refresh(field);
                    if (field.key.equals(SIZE)) refreshDerivedFare();
                    dialog.dismiss();
                    if (choice == 0 && field.input != null && field.input.isShown()) field.input.requestFocus();
                }).setNegativeButton("취소", null).show();
    }

    private void changed(Field field, String value, boolean deliberate) {
        if (binding) return;
        field.draft.editInput(value, scope != Scope.SINGLE && deliberate);
        refresh(field);
        if (field.key.equals(SIZE)) refreshDerivedFare();
    }

    private void refresh(Field field) {
        boolean previous = binding;
        binding = true;
        try {
            var draft = field.draft;
            if (field.caption != null) field.caption.setText(switch (draft.mode()) {
                case ORIGINAL -> draft.originalSource;
                case INHERIT -> draft.fallbackSource;
                case OVERRIDE -> scope == Scope.SINGLE ? "직접 수정"
                        : scope == Scope.COMMON ? (draft.value().isEmpty() ? "공통값 해제" : "공통값")
                        : field.otherChosen && draft.value().isEmpty() ? "개별 · 기타 입력"
                        : draft.value().isEmpty() ? "개별 · 비움" : "개별 · 직접 수정";
            });
            field.update.run();
        } finally {
            binding = previous;
        }
    }

    private void text(Field field) {
        boolean money = money(field.key);
        EditText input = sheet.input(field.group, field.key, InputType.TYPE_CLASS_TEXT, 1);
        field.input = input;
        if (scope == Scope.SINGLE && field.key.equals(PickupFare.FIELD))
            field.group.addView(sheet.button("규격 기본 운임 복원", ui.info, ui.tonal, () -> {
                field.draft.inherit();
                refresh(field);
            }));
        if (money) {
            input.setRawInputType(InputType.TYPE_CLASS_NUMBER);
            sheet.suffix(input, "원");
        }
        field.update = () -> {
            String value = field.draft.inputValue();
            showText(field, money ? moneyText(value) : value);
            if (field.draft.optional()) {
                String hint = field.draft.inputHint();
                input.setHint(hint.isEmpty() ? "" : "미입력 시 " + PickupFare.display(hint) + " 적용");
            }
        };
        watch(input, value -> {
            String normalized = money ? value.replace(",", "") : value;
            // Keep invalid pasted contents visible for validation, never strip decimals, signs or letters.
            if (money && (!value.matches("[0-9,]*") || !value.isEmpty() && normalized.isEmpty()))
                normalized = value;
            changed(field, normalized, false);
        });
    }

    private static boolean money(String key) { return key.equals(AMOUNT) || key.equals(PickupFare.FIELD); }

    private static String moneyText(String digits) {
        if (!digits.matches("[0-9]+")) return digits;
        return digits.replaceAll("\\B(?=(\\d{3})+(?!\\d))", ",");
    }

    private void showText(Field field, String value) {
        EditText input = field.input;
        if (value.contentEquals(input.getText())) return;
        if (typing == input && !money(field.key)) return;
        int digitsBefore = 0;
        int cursor = Math.max(0, input.getSelectionStart());
        if (money(field.key)) {
            String before = input.getText().subSequence(0, Math.min(cursor, input.length())).toString();
            digitsBefore = before.replace(",", "").length();
        }
        if (typing == input) input.getText().replace(0, input.length(), value);
        else input.setText(value);
        if (!input.hasFocus()) return;
        if (money(field.key)) {
            int position = 0;
            while (position < value.length() && digitsBefore > 0)
                if (value.charAt(position++) != ',') digitsBefore--;
            input.setSelection(position);
        } else input.setSelection(Math.min(cursor, input.length()));
    }

    private void quantity(Field field) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        field.group.addView(row);
        Button less = sheet.button("−", ui.ink, tile, () -> step(field, -1));
        less.setContentDescription("박스 수량 감소");
        row.addView(less, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(52)));
        var center = sheet.column();
        var middle = new LinearLayout.LayoutParams(0, -2, 1);
        middle.setMarginStart(ui.dp(8));
        middle.setMarginEnd(ui.dp(8));
        row.addView(center, middle);
        field.input = sheet.input(center, QUANTITY, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED, 1);
        field.input.setGravity(Gravity.CENTER);
        Button more = sheet.button("+", ui.ink, tile, () -> step(field, 1));
        more.setContentDescription("박스 수량 증가");
        row.addView(more, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(52)));
        field.update = () -> {
            showText(field, field.draft.value());
            less.setEnabled(!field.draft.value().equals("1"));
            more.setEnabled(!field.draft.value().equals("9999"));
        };
        watch(field.input, value -> changed(field, value, false));
    }

    private void step(Field field, int delta) {
        String value = field.draft.value();
        String issue = PickupFare.quantityIssue(value);
        if (!value.isBlank() && issue != null) {
            error(QUANTITY, issue);
            return;
        }
        int number = value.isBlank() ? 1 : Integer.parseInt(value);
        changed(field, String.valueOf(Math.max(1, Math.min(9999, number + delta))), true);
    }

    private void payment(Field field, Consumer<String> immediate) {
        LinearLayout row = new LinearLayout(context);
        field.group.addView(row);
        String[] options = {"선불", "착불"};
        Button[] buttons = new Button[options.length];
        for (int i = 0; i < options.length; i++) {
            String option = options[i];
            var params = new LinearLayout.LayoutParams(0, -2, 1);
            if (i == 0) params.setMarginEnd(ui.dp(8));
            buttons[i] = sheet.button(option, ui.ink, tile, () -> {
                if (immediate == null) changed(field, option, true);
                else immediate.accept(option);
            });
            row.addView(buttons[i], params);
        }
        field.update = () -> {
            for (int i = 0; i < options.length; i++) {
                Button button = buttons[i];
                String value = field.draft.value();
                boolean selected = options[i].equals(value) || i == 0 && "현불".equals(value);
                int ink = selected ? Color.WHITE : ui.ink;
                ui.action(button, ink, selected ? DashboardSheet.BLUE : tile, false);
                button.setBackground(new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x225A7086),
                        ui.shape(selected ? DashboardSheet.BLUE : tile, 12, false), ui.shape(Color.WHITE, 12, false)));
                button.setSelected(selected);
                button.setContentDescription(options[i] + (selected ? ", 선택됨" : ", 선택 안 됨"));
                button.setCompoundDrawablePadding(ui.dp(5));
                button.setCompoundDrawablesRelative(selected ? ui.smallIcon(R.drawable.ui_check, ink, 18) : null,
                        null, null, null);
            }
        };
    }

    private void size(Field field) {
        int[] limits = {5, 15, 25};
        Button chooser = sheet.button("", ui.ink, tile, () -> {});
        field.group.addView(chooser);
        chooser.setOnClickListener(v -> new AlertDialog.Builder(context).setTitle("실제 중량과 크기에 맞는 규격")
                .setSingleChoiceItems(PickupCargoTest.SIZES,
                        sizeReview ? -1 : Arrays.asList(PickupCargoTest.SIZES).indexOf(field.draft.value()),
                        (dialog, index) -> {
                            dialog.dismiss();
                            if (weight.matches("[0-9]+(?:\\.[0-9]+)?")
                                    && new BigDecimal(weight).compareTo(BigDecimal.valueOf(limits[index])) > 0) {
                                new AlertDialog.Builder(context).setMessage("추출된 중량 " + weight
                                        + "kg이 이 규격의 허용 중량을 초과합니다.").setPositiveButton("확인", null).show();
                                return;
                            }
                            sizeReview = false;
                            sizeSelected = true;
                            changed(field, PickupCargoTest.SIZES[index], true);
                        }).setNegativeButton("취소", null).show());
        if (!weight.isEmpty() && scope != Scope.SINGLE) {
            var note = sheet.text("기록된 중량 " + weight + "kg · 실제 박스 크기도 확인해 주세요.", 12);
            note.setTextColor(ui.muted);
            note.setPadding(0, ui.dp(5), 0, 0);
            field.group.addView(note);
        }
        field.update = () -> showChoice(chooser, SIZE, sizeReview ? "확인 필요"
                : field.draft.value().isEmpty() ? "미입력" : field.draft.value());
    }

    private void request(Field field) {
        Button chooser = sheet.button("", ui.ink, tile, () -> {});
        field.group.addView(chooser);
        TextView guidance = sheet.text("", 12);
        guidance.setTextColor(ui.muted);
        guidance.setPadding(0, ui.dp(4), 0, 0);
        field.group.addView(guidance);
        LinearLayout custom = sheet.column();
        custom.setPadding(0, ui.dp(6), 0, 0);
        field.group.addView(custom);
        field.input = sheet.input(custom, "요청사항 직접 입력", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 2);
        field.update = () -> {
            String value = field.draft.inputValue();
            String option = PickupCargoTest.requestOption(value);
            boolean other = field.otherChosen || !value.isEmpty() && option == null;
            showChoice(chooser, REQUEST, other ? OTHER : value.isEmpty() ? "요청사항 선택" : option);
            String hint = field.draft.inputHint();
            guidance.setText(hint.isEmpty() ? "" : "미선택 시 " + hint + " 적용");
            guidance.setVisibility(hint.isEmpty() ? View.GONE : View.VISIBLE);
            custom.setVisibility(other ? View.VISIBLE : View.GONE);
            showText(field, other ? value : "");
        };
        chooser.setOnClickListener(v -> {
            int otherIndex = PickupCargoTest.REQUEST_OPTIONS.length;
            String[] choices = Arrays.copyOf(PickupCargoTest.REQUEST_OPTIONS, otherIndex + (field.draft.optional() ? 2 : 1));
            choices[otherIndex] = OTHER;
            if (field.draft.optional()) choices[otherIndex + 1] = "선택 안 함 · 공통값 또는 기본값 적용";
            String value = field.draft.inputValue(), option = PickupCargoTest.requestOption(value);
            int current = field.otherChosen || !value.isEmpty() && option == null ? otherIndex
                    : Arrays.asList(choices).indexOf(option);
            new AlertDialog.Builder(context).setTitle(REQUEST).setSingleChoiceItems(choices, current, (dialog, index) -> {
                if (custom.getVisibility() == View.VISIBLE) field.customText = field.input.getText().toString();
                field.otherChosen = index == otherIndex;
                if (index > otherIndex) {
                    field.draft.inherit();
                    refresh(field);
                } else changed(field, field.otherChosen ? field.customText : choices[index], true);
                dialog.dismiss();
                if (field.otherChosen) field.input.requestFocus();
            }).setNegativeButton("취소", null).show();
        });
        watch(field.input, value -> {
            if (!binding) changed(field, value, field.otherChosen);
        });
    }

    private void showChoice(Button button, String label, String value) {
        String accessible = label + " · " + value;
        button.setText(scope == Scope.SINGLE ? accessible : value);
        button.setContentDescription(accessible);
    }

    private void toggle(Field field) {
        boolean fresh = field.key.equals(FRESH);
        String yes = fresh ? "예" : "특화", no = fresh ? "아니오" : "일반";
        LinearLayout target = field.group;
        if (scope != Scope.SINGLE) {
            target = new LinearLayout(context);
            target.setGravity(Gravity.CENTER_VERTICAL);
            field.group.addView(target, new LinearLayout.LayoutParams(-1, -2));
        }
        var toggle = sheet.toggle(target, fresh ? FRESH : "특화 배송",
                fresh ? R.drawable.ui_fresh : R.drawable.ui_box_add, false);
        if (scope != Scope.SINGLE) {
            toggle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            field.caption = sheet.text("", 12);
            field.caption.setTextColor(ui.muted);
            field.caption.setPaddingRelative(ui.dp(8), 0, 0, 0);
            field.caption.setMaxWidth(ui.dp(82));
            target.addView(field.caption, new LinearLayout.LayoutParams(-2, -2));
            addSource(field, target);
        }
        field.update = () -> toggle.setChecked(yes.equals(field.draft.value()));
        toggle.setOnCheckedChangeListener((button, enabled) -> changed(field, enabled ? yes : no, true));
    }

    private void watch(EditText input, Consumer<String> edit) {
        var outlineOnFocus = input.getOnFocusChangeListener();
        input.setOnFocusChangeListener((view, focused) -> {
            if (outlineOnFocus != null) outlineOnFocus.onFocusChange(view, focused);
            if (focused) input.postDelayed(() -> {
                if (input.hasFocus() && input.isShown())
                    input.requestRectangleOnScreen(new android.graphics.Rect(0, 0, input.getWidth(),
                            input.getHeight() + ui.dp(10)));
            }, 320);
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (binding) return;
                input.setError(null);
                sheet.outline(input, false);
                typing = input;
                try {
                    edit.accept(text.toString().trim());
                } finally {
                    typing = null;
                }
            }
        });
    }

    private static final class Field {
        final String key;
        final LinearLayout group;
        final PickupCargoDraft draft;
        TextView caption;
        EditText input;
        Runnable update = () -> {};
        boolean otherChosen;
        String customText = "";
        Field(String key, LinearLayout group, PickupCargoDraft draft) {
            this.key = key;
            this.group = group;
            this.draft = draft;
        }
    }
}
