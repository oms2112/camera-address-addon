package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.function.Consumer;

public final class BackupActivity extends Activity {
    private static final int EXPORT = 4180;
    private static final int IMPORT = 4181;
    private TextView status;
    private DashboardUi ui;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(24));
        scroll.setBackgroundColor(ui.background);
        scroll.addView(body);

        ui.subpageHeader(body, "백업 및 복원");
        ui.listTitle(body, "백업 상태");
        status = (TextView) ui.listItem(body, "", null, null);
        ui.listTitle(body, "백업 대상");
        ui.listItem(body, "등록 주소, 배송 메모, 선택한 지역, 카메라·스캔·주소 사진 저장 설정, 배송 현황 기록과 배너 설정, "
                        + "집하 현황(업체 목록·기록·설정), 착불 관리(고객 정보 포함), 일상 점검(기록·서명·알림 설정)",
                "인증 정보, 사진, 오류 내역은 제외됩니다. 착불 고객 정보가 들어 있으니 백업 비밀번호를 남에게 알려 주지 마세요. "
                        + "다른 기기에서는 공식 지역 DB를 다시 내려받으세요.", null);
        ui.listTitle(body, "백업과 복원");
        ui.pageAction(body, "암호화 백업 내보내기", R.drawable.ui_database_restore, true, () -> chooseDocument(EXPORT));
        ui.pageAction(body, "백업 파일 불러오기", 0, false, () -> chooseDocument(IMPORT));
        ui.pageAction(body, "기기 내부 백업에서 복원", 0, false, this::browseInternal);

        Switch auto = new Switch(this);
        auto.setText("자동 백업");
        ui.toggle(auto);
        auto.setChecked(SettingsBackup.metadata(this).getBoolean(SettingsBackup.AUTO, false));
        auto.setOnCheckedChangeListener((view, enabled) -> {
            SettingsBackup.metadata(this).edit().putBoolean(SettingsBackup.AUTO, enabled).apply();
            MaintenanceJob.syncBackup(this);
            refreshStatus();
        });
        body.addView(auto);
        description(body, "변경 사항이 있을 때 하루 최대 한 번, 최근 7개를 기기 안에 보관합니다. 실행 시각은 Android가 결정하며, 앱을 삭제하면 기기 내부 백업도 삭제될 수 있습니다.");
        setContentView(scroll);
        refreshStatus();
    }

    private TextView description(LinearLayout body, String label) {
        TextView view = new TextView(this);
        view.setTextColor(ui.muted);
        view.setTextSize(14);
        view.setPadding(0, ui.dp(8), 0, ui.dp(8));
        view.setText(label);
        body.addView(view);
        return view;
    }

    private void addAction(LinearLayout body, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        ui.action(button, ui.info, ui.surface, true);
        button.setOnClickListener(view -> action.run());
        body.addView(button);
    }

    private static String date(long millis) {
        return millis > 0 ? DateFormat.getDateTimeInstance().format(new Date(millis)) : "아직 없음";
    }

    private void refreshStatus() {
        var meta = SettingsBackup.metadata(this);
        status.setText("최근 내보내기  " + date(meta.getLong("exportTime", 0))
                + "\n최근 자동 백업  " + date(meta.getLong("autoTime", 0))
                + (meta.getBoolean("autoFailed", false) ? "\n최근 자동 백업 중 오류가 발생했습니다." : ""));
    }

    private void chooseDocument(int operation) {
        Intent intent = new Intent(operation == EXPORT ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(operation == EXPORT ? "application/octet-stream" : "*/*");
        if (operation == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "CameraAddressAddon.cab");
        try {
            startActivityForResult(intent, operation);
        } catch (android.content.ActivityNotFoundException failure) {
            message("파일 선택기를 열 수 없습니다.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == EXPORT || request == IMPORT) promptPassword(data.getData(), request == EXPORT);
    }

    private EditText passwordField(String hint) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setHint(hint);
        field.setSaveEnabled(false);
        return field;
    }

    private void promptPassword(Uri uri, boolean export) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(ui.dp(20), 0, ui.dp(20), 0);
        EditText password = passwordField("백업 비밀번호");
        EditText repeat = passwordField("비밀번호 확인");
        fields.addView(password);
        if (export) fields.addView(repeat);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(export ? "백업 비밀번호 설정" : "백업 비밀번호 입력")
                .setView(fields).setNegativeButton("취소", null).setPositiveButton("계속", null).create();
        dialog.setOnDismissListener(window -> {
            password.getText().clear();
            repeat.getText().clear();
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int length = password.length();
            if (length < 8 || length > 128) {
                password.setError("8~128자로 입력하세요.");
                return;
            }
            if (export && !android.text.TextUtils.equals(password.getText(), repeat.getText())) {
                repeat.setError("비밀번호가 일치하지 않습니다.");
                return;
            }
            char[] secret = new char[length];
            password.getText().getChars(0, length, secret, 0);
            dialog.dismiss();
            if (export) run(() -> {
                try {
                    var snapshot = SettingsBackup.capture(this);
                    byte[] bytes = SettingsBackup.encode(snapshot, secret, null);
                    try (var output = getContentResolver().openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException();
                        output.write(bytes);
                    }
                    SettingsBackup.metadata(this).edit().putLong("exportTime", snapshot.date()).apply();
                    return snapshot;
                } finally {
                    Arrays.fill(secret, '\0');
                }
            }, snapshot -> {
                refreshStatus();
                message("암호화 백업을 저장했습니다.");
            });
            else run(() -> {
                try {
                    return SettingsBackup.decode(SettingsBackup.read(getContentResolver().openInputStream(uri)), secret, null);
                } finally {
                    Arrays.fill(secret, '\0');
                }
            }, this::preview);
        });
    }

    private void browseInternal() {
        run(() -> {
            var files = new ArrayList<>(Arrays.asList(SettingsBackup.automaticFiles(this)));
            File safety = SettingsBackup.safetyFile(this);
            if (safety.exists()) files.add(safety);
            return files;
        }, files -> {
            if (files.isEmpty()) {
                message("기기에 저장된 백업이 없습니다.");
                return;
            }
            String[] labels = new String[files.size()];
            for (int i = 0; i < labels.length; i++) {
                File file = files.get(i);
                labels[i] = (file.getName().startsWith("auto-") ? "자동 백업" : "복원 직전 백업")
                        + " · " + date(file.lastModified());
            }
            new AlertDialog.Builder(this).setTitle("기기 내부 백업")
                    .setItems(labels, (dialog, index) ->
                            run(() -> SettingsBackup.readInternal(files.get(index)), this::preview))
                    .setNegativeButton("닫기", null).show();
        });
    }

    private void preview(SettingsBackup.Snapshot snapshot) {
        String region = snapshot.region() < 0 ? "선택 없음" : OfflineAddressDb.NAMES[snapshot.region()];
        String summary = "백업 날짜  " + date(snapshot.date()) + "\n앱 버전  " + snapshot.version()
                + "\n등록 주소  " + snapshot.addresses().size() + "건\n배송 메모  " + snapshot.memos().size()
                + "건\n스캔 지역  " + region + "\n기능 옵션  " + snapshot.switches().size()
                + "개 및 자동 확인 시간" + BackupExtras.summary(snapshot.extra())
                + (snapshot.extra() == null ? "\n(1.4.4 이전 백업이라 배송·집하·착불 기록은 없어요.)" : "")
                + "\n\n병합은 기존 중복 항목을 유지하고 없는 기록만 더합니다. 두 방식 모두 백업의 기능 설정을 적용합니다.";
        new AlertDialog.Builder(this).setTitle("복원할 백업 확인").setMessage(summary)
                .setNegativeButton("취소", null)
                .setNeutralButton("병합", (dialog, which) -> restore(snapshot, true))
                .setPositiveButton("덮어쓰기", (dialog, which) ->
                        new AlertDialog.Builder(this).setTitle("덮어쓰기")
                                .setMessage("현재 등록 주소, 배송 메모, 집하 현황, 착불 관리, 일상 점검을 백업 내용으로 바꿀까요? 배송 현황은 백업에 있는 날짜만 바뀌어요.")
                                .setNegativeButton("취소", null)
                                .setPositiveButton("덮어쓰기", (confirm, action) -> restore(snapshot, false)).show())
                .show();
    }

    private void restore(SettingsBackup.Snapshot snapshot, boolean merge) {
        run(() -> {
            SettingsBackup.restore(this, snapshot, merge);
            return snapshot;
        }, result -> {
            setResult(RESULT_OK);
            message("복원했습니다. 복원 직전 데이터는 기기 내부 백업에서 확인할 수 있습니다.");
        });
    }

    private interface Operation<T> {
        T run() throws Exception;
    }

    private <T> void run(Operation<T> operation, Consumer<T> completed) {
        var progress = new AlertDialog.Builder(this).setMessage("처리 중…").setCancelable(false).show();
        new Thread(() -> {
            try {
                T result = operation.run();
                finishWork(progress, () -> completed.accept(result));
            } catch (UnsupportedOperationException failure) {
                finishWork(progress, () -> message("지원하지 않는 백업 버전입니다."));
            } catch (javax.crypto.AEADBadTagException failure) {
                finishWork(progress, () -> message("비밀번호가 틀렸거나 백업 파일이 손상되었습니다."));
            } catch (Exception failure) {
                finishWork(progress, () -> message("백업을 처리할 수 없습니다. 파일과 저장 공간을 확인하세요."));
            }
        }, "backup-file").start();
    }

    private void finishWork(AlertDialog progress, Runnable action) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            progress.dismiss();
            action.run();
        });
    }

    private void message(String text) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton("확인", null).show();
    }
}
