package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.WindowManager;
import android.widget.EditText;

import java.util.List;

public final class ScanVoiceActivity extends Activity {
    static final String TEXT_INPUT = "scanAddressTextInput";
    private static final String INPUT_STATE = "addressInput";
    private EditText addressInput;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent().getBooleanExtra(TEXT_INPUT, false)) {
            showTextSearch(state);
            return;
        }
        if (state != null) return;
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "도로명 또는 지번 주소를 말해 주세요.");
        try {
            startActivityForResult(intent, 1);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            new AlertDialog.Builder(this).setMessage("휴대전화에서 음성 인식을 사용할 수 없습니다.")
                    .setPositiveButton("닫기", (dialog, action) -> finishAndRemoveTask())
                    .setOnCancelListener(dialog -> finishAndRemoveTask()).show();
        }
    }

    private void showTextSearch(Bundle state) {
        addressInput = new EditText(this);
        addressInput.setSingleLine(true);
        addressInput.setHint("예: 월곶중앙로 59");
        if (state != null) addressInput.setText(state.getString(INPUT_STATE, ""));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("도로명 또는 지번 주소 검색")
                .setView(new DashboardUi(this).dialogField(addressInput))
                .setNegativeButton("취소", (window, action) -> finishAndRemoveTask())
                .setPositiveButton("검색", null)
                .setOnCancelListener(window -> finishAndRemoveTask())
                .create();
        addressInput.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String address = addressInput.getText().toString().trim();
            if (address.isEmpty() || address.length() > 350) {
                addressInput.setError("검색할 주소를 350자 이내로 입력해 주세요.");
                return;
            }
            completeSearch(List.of(address));
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (addressInput != null) state.putString(INPUT_STATE, addressInput.getText().toString());
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1) return;
        var results = result == RESULT_OK && data != null
                ? data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) : null;
        completeSearch(results);
    }

    private void completeSearch(List<String> results) {
        finishAndRemoveTask();
        if (DeliveryService.current != null) DeliveryService.current.finishScanVoice(results);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing() && DeliveryService.current != null) DeliveryService.current.finishScanVoice(null);
    }
}
