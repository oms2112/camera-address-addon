package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Toast;

final class PickupRuleSettings {
    static void show(Activity activity) {
        String[] menu = {
                "앱 버전 " + BuildConfig.VERSION_NAME,
                PickupRuleStore.statusLine(),
                autoLabel(),
                "지금 업데이트 확인", "업데이트 변경 내역", "문자 분석 테스트",
                "이전 규칙으로 복원", "내장 기본 규칙으로 초기화"
        };
        var adapter = new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, java.util.Arrays.asList(menu)) {
                    @Override public boolean areAllItemsEnabled() { return false; }
                    @Override public boolean isEnabled(int position) { return position >= 2; }
                };
        Runnable refresh = () -> {
            menu[1] = PickupRuleStore.statusLine();
            menu[2] = autoLabel();
            adapter.notifyDataSetChanged();
        };
        var settings = new AlertDialog.Builder(activity).setTitle("문자 분석 설정")
                .setAdapter(adapter, (dialog, choice) -> {
                    switch (choice) {
                        case 2 -> { PickupRuleStore.setAuto(!PickupRuleStore.auto()); show(activity); }
                        case 3 -> {
                            Toast.makeText(activity, "규칙 버전을 확인합니다.", Toast.LENGTH_SHORT).show();
                            PickupRuleStore.update(true, message -> notify(activity, message));
                        }
                        case 4 -> new AlertDialog.Builder(activity).setTitle("규칙 " + PickupRuleStore.version() + " 변경 내역")
                                .setMessage(PickupRuleStore.changes()).setPositiveButton("닫기", (box, which) -> show(activity)).show();
                        case 5 -> test(activity);
                        case 6, 7 -> new AlertDialog.Builder(activity).setTitle(menu[choice])
                                .setMessage("복원하면 자동 업데이트가 꺼집니다.")
                                .setNegativeButton("취소", (box, which) -> show(activity))
                                .setPositiveButton("복원", (box, which) ->
                                        PickupRuleStore.restore(choice == 7, message -> notify(activity, message))).show();
                        default -> { }
                    }
                }).setNegativeButton("닫기", null).create();
        settings.setOnDismissListener(dialog -> PickupRuleStore.unobserve(refresh));
        settings.show();
        PickupRuleStore.observe(refresh);
        refresh.run();
    }

    private static String autoLabel() {
        return "자동 업데이트 · " + (PickupRuleStore.auto() ? "켜짐" : "꺼짐");
    }

    private static void notify(Activity activity, String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        if (!activity.isFinishing() && !activity.isDestroyed() && activity.hasWindowFocus()) show(activity);
    }

    private static void test(Activity activity) {
        var input = new EditText(activity);
        input.setMinLines(3);
        input.setMaxLines(6);
        input.setGravity(android.view.Gravity.TOP);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8000)});
        input.setHint("테스트용 가상 접수 문자");
        var dialog = new AlertDialog.Builder(activity).setTitle("문자 분석 테스트")
                .setView(input).setNegativeButton("닫기", (box, which) -> show(activity))
                .setPositiveButton("분석", (box, which) -> {
                    PickupRules rules = PickupRuleStore.rules();
                    if (rules == null) {
                        notify(activity, "문자 분석 규칙을 읽지 못했습니다.");
                        return;
                    }
                    var result = PickupText.parse(input.getText().toString(), rules);
                    String[] names = {"이름", "전화번호1", "전화번호2", "기본주소", "상세주소"};
                    var output = new StringBuilder();
                    appendParty(output, result, "s", "보내는 사람", names);
                    appendParty(output, result, "r", "받는 사람", names);
                    for (var entry : result.fields().entrySet()) {
                        String label = switch (entry.getKey()) {
                            case "상품명" -> "상품명";
                            case "화물가액" -> "화물가액";
                            case "박스 수량" -> "박스 수량";
                            case "운임구분" -> "운임구분";
                            case "배송요청사항" -> "배송요청사항";
                            default -> "";
                        };
                        if (!label.isEmpty()) output.append(label).append("  추출 성공 · •••\n");
                    }
                    if (!result.uncertain().isEmpty()) output.append("\n확인 필요 항목 ").append(result.uncertain().size()).append("개");
                    if (BuildConfig.PICKUP_NODE_PROBE) {
                        output.append("\n\n스키마 ").append(rules.schema).append("\n원문 범위 · 시작 포함, 끝 제외\n");
                        for (var span : result.spans().subList(0, Math.min(40, result.spans().size()))) {
                            output.append(span.field()).append("  ").append(span.start()).append("–").append(span.end()).append('\n');
                        }
                        output.append(String.join("\n", result.diagnostics()));
                    }
                    new AlertDialog.Builder(activity).setTitle("분석 결과 · 규칙 " + PickupRuleStore.version())
                            .setMessage(output.toString()).setPositiveButton("닫기", (resultBox, index) -> show(activity)).show();
                }).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private static void appendParty(StringBuilder output, PickupText.Result result, String prefix, String title, String[] names) {
        output.append(title).append('\n');
        String[] suffixes = PickupText.PARTY_FIELDS;
        boolean any = false;
        for (int i = 0; i < names.length; i++) {
            String value = result.fields().get(prefix + suffixes[i]);
            if (value == null || value.isEmpty()) continue;
            output.append(names[i]).append("  추출 성공 · •••\n");
            any = true;
        }
        if (!any) output.append("인식된 정보 없음\n");
        output.append('\n');
    }
}
