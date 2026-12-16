package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.stream.Collectors;

/** Address display failures and the last service recovery, laid out like the other sub-pages. */
public final class AddressErrorsActivity extends Activity {
    private DashboardUi ui;
    private SharedPreferences settings;
    private LinearLayout list;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        settings = AddonState.preferences(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(16));
        scroll.addView(page);
        setContentView(scroll);
        ui.subpageHeader(page, "오류 내역");
        TextView hint = new TextView(this);
        hint.setText("카메라 배너에 주소를 정리해 표시하지 못한 기록이에요. 주소 등록을 확인해 주세요.");
        hint.setTextColor(ui.muted);
        hint.setTextSize(14);
        hint.setPadding(ui.dp(2), ui.dp(4), ui.dp(2), ui.dp(8));
        page.addView(hint);
        ui.pageAction(page, "주소 등록", R.drawable.ui_pin, true,
                () -> startActivity(new Intent(this, AddressAliasesActivity.class)));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.addView(list);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        list.removeAllViews();
        var aliases = new AddressAliases(AddressAliasStore.read(settings));
        var entries = AddressErrors.read(settings).stream()
                .filter(entry -> aliases.nameFor(entry.address()) != null).collect(Collectors.toList());
        var timeFormat = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM);
        String recovery = ServiceRecovery.lastEvent(this);
        if (!recovery.isEmpty()) {
            ui.listTitle(list, "서비스 복구");
            ui.listItem(list, recovery.contains("\n") ? recovery.substring(recovery.indexOf('\n') + 1) : recovery,
                    recovery.contains("\n") ? recovery.substring(0, recovery.indexOf('\n')) : "", null);
        }
        ui.listTitle(list, "주소 표시 오류 " + entries.size() + "건");
        if (entries.isEmpty()) {
            ui.emptyState(list, R.drawable.ui_warning, "기록된 오류가 없습니다.",
                    "주소를 정리하지 못하면 여기에 표시돼요.");
            return;
        }
        for (AddressErrors.Entry entry : entries) {
            String address = entry.address().isEmpty() ? "주소를 가져오지 못했습니다." : entry.address();
            ui.listItem(list, address, timeFormat.format(new java.util.Date(entry.time())) + "\n" + entry.reason(), null);
        }
        ui.pageAction(list, "오류 내역 지우기", R.drawable.ui_trash, ui.accent, ui.surface, () ->
                new AlertDialog.Builder(this).setMessage("오류 내역을 모두 지울까요?")
                        .setNegativeButton("취소", null)
                        .setPositiveButton("지우기", (confirm, action) -> {
                            AddressErrors.clear(settings);
                            render();
                        }).show());
    }
}
