package org.delivery.licenseadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.delivery.license.LicenseCode;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

public final class IssuerActivity extends Activity {
    private static final int OPEN_KEY = 1;
    private static final int HISTORY_LIMIT = 250;
    private SharedPreferences settings;
    private TextView keyState;
    private EditText device;
    private EditText days;
    private EditText recipient;
    private Button issue;
    private LinearLayout history;
    private EditText search;
    private CheckBox expiringSoon;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = getSharedPreferences("issuer", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(22);
        page.setPadding(padding, padding, padding, padding);
        scroll.addView(page);
        setContentView(scroll);

        scroll.setBackgroundColor(0xFFF7F8FA);
        button(page, "온라인 이용권 관리로 돌아가기", this::finish);
        TextView title = text(page, "오프라인 코드 관리", 22);
        title.setTextColor(0xFFC8202C);
        keyState = text(page, "", 14);
        button(page, "관리자 설정 키 가져오기", () -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(picker, OPEN_KEY);
        });
        device = field(page, "동료가 보낸 기기 등록번호", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        recipient = field(page, "동료 이름 또는 별명 (선택)", InputType.TYPE_CLASS_TEXT);
        days = field(page, "사용 기간 (1~365일)", InputType.TYPE_CLASS_NUMBER);
        days.setText("30");
        LinearLayout presets = new LinearLayout(this);
        page.addView(presets);
        button(presets, "7일", () -> days.setText("7"));
        button(presets, "30일", () -> days.setText("30"));
        button(presets, "90일", () -> days.setText("90"));
        issue = button(page, "코드 발급", this::issueLicense);

        text(page, "발급 내역", 21);
        text(page, "항목을 눌러 이름을 수정하거나 코드를 복사하고 기간을 연장할 수 있어요.", 14);
        search = field(page, "이름·별명·기기번호 검색", InputType.TYPE_CLASS_TEXT);
        search.setHint("이름 일부 또는 기기번호 끝자리");
        expiringSoon = new CheckBox(this);
        expiringSoon.setText("7일 이내 만료");
        page.addView(expiringSoon);
        history = new LinearLayout(this);
        history.setOrientation(LinearLayout.VERTICAL);
        page.addView(history);
        if (state != null) {
            search.setText(state.getString("historyQuery", ""));
            expiringSoon.setChecked(state.getBoolean("historyExpiringSoon"));
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { renderHistory(); }
        });
        expiringSoon.setOnCheckedChangeListener((view, checked) -> renderHistory());
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("historyQuery", search.getText().toString());
        state.putBoolean("historyExpiringSoon", expiringSoon.isChecked());
    }

    private void issueLicense() {
        String key = settings.getString("issuerKey", "");
        String id = device.getText().toString().trim();
        String label = recipient.getText().toString().trim();
        if (!id.matches("[A-Za-z0-9_-]{16}")) {
            device.setError("동료용 앱에서 복사한 16자리 기기 등록번호를 넣어 주세요.");
            return;
        }
        int duration;
        try {
            duration = Integer.parseInt(days.getText().toString());
        } catch (NumberFormatException invalid) {
            duration = 0;
        }
        if (duration < 1 || duration > 365) {
            days.setError("1~365일을 입력해 주세요.");
            return;
        }

        long now = System.currentTimeMillis();
        JSONArray old = entries();
        long start = now;
        for (int i = 0; i < old.length(); i++) {
            JSONObject row = old.optJSONObject(i);
            if (row != null && id.equals(row.optString("device"))) start = Math.max(start, row.optLong("expiry"));
        }
        long expiry = start + duration * LicenseCode.DAY_MS;
        try {
            String code = LicenseCode.issue(id, expiry, key);
            if (LicenseCode.verify(id, code) != expiry) {
                toast("이 앱과 함께 제공된 관리자 설정 키를 불러오세요.");
                return;
            }
            JSONObject row = new JSONObject().put("device", id).put("name", label)
                    .put("issued", now).put("expiry", expiry).put("code", code);
            JSONArray updated = new JSONArray().put(row);
            for (int i = 0; i < old.length() && updated.length() < HISTORY_LIMIT; i++) {
                JSONObject previous = old.optJSONObject(i);
                if (previous != null && !id.equals(previous.optString("device"))) updated.put(previous);
            }
            if (!settings.edit().putString("history", updated.toString()).commit()) {
                toast("기록을 저장하지 못했습니다. 다시 시도해 주세요.");
                return;
            }
            render();
            showCode(row);
        } catch (GeneralSecurityException | JSONException | IllegalArgumentException invalid) {
            toast("코드를 발급하지 못했습니다. 관리자 설정 키를 확인하세요.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent selected) {
        super.onActivityResult(request, result, selected);
        if (request != OPEN_KEY || result != RESULT_OK || selected == null || selected.getData() == null) return;
        try (var input = getContentResolver().openInputStream(selected.getData())) {
            if (input == null) throw new IllegalArgumentException();
            var bytes = new ByteArrayOutputStream();
            byte[] chunk = new byte[512];
            int read;
            while ((read = input.read(chunk)) != -1) {
                if (bytes.size() + read > 4096) throw new IllegalArgumentException();
                bytes.write(chunk, 0, read);
            }
            String key = new String(bytes.toByteArray(), StandardCharsets.UTF_8).trim();
            String sample = LicenseCode.deviceNumber("issuer-key-test");
            String check = LicenseCode.issue(sample, 1, key);
            if (LicenseCode.verify(sample, check) != 1) throw new IllegalArgumentException();
            settings.edit().putString("issuerKey", key).apply();
            render();
            toast("관리자 설정 키를 등록했습니다.");
        } catch (java.io.IOException | GeneralSecurityException | RuntimeException invalid) {
            toast("이 발급 앱에 맞는 관리자 설정 키를 열지 못했습니다.");
        }
    }

    private void render() {
        boolean ready = !settings.getString("issuerKey", "").isEmpty();
        keyState.setText(ready ? "발급 준비 완료" : "처음 한 번 관리자 설정 키를 가져오세요.");
        issue.setEnabled(ready);
        renderHistory();
    }

    private void renderHistory() {
        history.removeAllViews();
        JSONArray entries = entries();
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean soonOnly = expiringSoon.isChecked();
        long now = System.currentTimeMillis();
        var matches = new ArrayList<JSONObject>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.optJSONObject(i);
            if (row == null) continue;
            long expiry = row.optLong("expiry");
            if (soonOnly && (expiry <= now || expiry > now + 7 * LicenseCode.DAY_MS)) continue;
            String name = row.optString("name");
            String id = row.optString("device");
            if (name.toLowerCase(Locale.ROOT).contains(query)
                    || id.toLowerCase(Locale.ROOT).contains(query)) matches.add(row);
        }
        if (matches.isEmpty()) {
            text(history, entries.length() == 0 ? "아직 발급한 코드가 없습니다." : "조건에 맞는 발급 내역이 없습니다.", 14);
            return;
        }
        if (soonOnly) matches.sort(Comparator.comparingLong(row -> row.optLong("expiry")));
        for (JSONObject row : matches) {
            String name = row.optString("name");
            long expiry = row.optLong("expiry");
            button(history, (name.isEmpty() ? row.optString("device") : name)
                    + "\n" + remaining(expiry) + " · " + date(expiry), () -> showCode(row));
        }
    }

    private void showCode(JSONObject row) {
        String code = row.optString("code");
        String id = row.optString("device");
        String name = row.optString("name");
        long expiry = row.optLong("expiry");
        LinearLayout detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(dp(24), 0, dp(24), dp(12));
        text(detail, (name.isEmpty() ? "이름 미등록" : name) + "\n기기 " + id
                + "\n" + remaining(expiry) + " · 만료 " + date(expiry), 15);
        TextView codeView = text(detail, code, 15);
        codeView.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(detail);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("기기 전용 코드")
                .setView(scroll)
                .setNegativeButton("닫기", null)
                .setNeutralButton("연장 준비", (window, action) -> {
                    device.setText(row.optString("device"));
                    recipient.setText(row.optString("name"));
                    days.requestFocus();
                })
                .setPositiveButton("코드 복사", (window, action) -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("사용 코드", code));
                    toast("코드를 복사했습니다. 동료에게 개인톡으로 보내세요.");
                }).create();
        button(detail, "이름·별명 수정", () -> {
            dialog.dismiss();
            editName(id, name);
        });
        dialog.show();
    }

    private String remaining(long expiry) {
        long millis = expiry - System.currentTimeMillis();
        if (millis <= 0) return "만료";
        if (millis < LicenseCode.DAY_MS) return "남은 기간 1일 미만";
        return "남은 기간 " + (1 + (millis - 1) / LicenseCode.DAY_MS) + "일";
    }

    private void editName(String id, String name) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), 0, dp(24), dp(8));
        EditText input = field(form, "이름 또는 별명 (선택)", InputType.TYPE_CLASS_TEXT);
        input.setText(name);
        input.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("이름·별명 수정")
                .setView(form).setNegativeButton("취소", null).setPositiveButton("저장", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String updatedName = input.getText().toString().trim();
            JSONArray history = entries();
            try {
                for (int i = 0; i < history.length(); i++) {
                    JSONObject row = history.optJSONObject(i);
                    if (row == null || !id.equals(row.optString("device"))) continue;
                    row.put("name", updatedName);
                    settings.edit().putString("history", history.toString()).apply();
                    if (id.equals(device.getText().toString().trim())
                            && name.equals(recipient.getText().toString().trim())) recipient.setText(updatedName);
                    render();
                    dialog.dismiss();
                    return;
                }
            } catch (JSONException invalid) {
                input.setError("이름을 저장하지 못했습니다.");
                return;
            }
            input.setError("기기의 발급 내역을 찾을 수 없습니다.");
        });
    }

    private JSONArray entries() {
        try { return new JSONArray(settings.getString("history", "[]")); }
        catch (JSONException invalid) { return new JSONArray(); }
    }

    private String date(long millis) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(millis));
    }

    private TextView text(LinearLayout parent, String label, int size) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setPadding(0, dp(8), 0, dp(8));
        parent.addView(view);
        return view;
    }

    private EditText field(LinearLayout parent, String hint, int inputType) {
        EditText view = new EditText(this);
        view.setSingleLine();
        view.setInputType(inputType);
        view.setHint(hint);
        parent.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String label, Runnable click) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(label);
        view.setOnClickListener(button -> click.run());
        parent.addView(view);
        return view;
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}

