package org.delivery.overlaytest;

import android.app.AlertDialog;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

final class PickupDeveloperDiagnostics {
    private final PickupActivity activity;
    private LinearLayout debug;
    private TextView report;
    private TextView addressReport;

    PickupDeveloperDiagnostics(PickupActivity activity) { this.activity = activity; }

    String option() { return debug == null ? null : "개발용 진단"; }
    String description() { return "스테이징 검증 도구"; }

    void attach(LinearLayout page) {
        debug = activity.column();
        debug.setVisibility(android.view.View.GONE);
        page.addView(debug);
        activity.action(debug, "택배 접수 화면 진단", () -> PickupDeveloperNodeProbe.show(activity));
        activity.action(debug, "수량·운임구분·운임계산 단독 진단", () -> activity.confirmFlow(true));

        LinearLayout test = activity.card(debug, "이름·전화번호 자동 입력 테스트");
        activity.label(test, "아래 테스트는 가상 정보 6개로만 진행합니다. 스마일 마스터에서 빈 개인택배접수 화면을 먼저 열어두세요.");
        report = activity.label(test, PickupInputDiagnostic.status());
        activity.action(test, "가상 이름·전화번호 입력 테스트", this::startTest);
        activity.action(test, "테스트 중단", () -> {
            PickupInputDiagnostic.stop();
            refreshReport();
        });
        activity.action(test, "진단 결과 보기", this::showReport);
        LinearLayout addressTest = activity.card(debug, "주소 자동 입력 테스트");
        activity.label(addressTest, "시·도를 포함한 공개 예시 주소를 입력하고, 스마일 마스터의 빈 주소 칸에서 테스트하세요.");
        addressReport = activity.label(addressTest, PickupAddressTest.status());
        activity.action(addressTest, "송하인 주소 테스트 시작", () -> confirmAddressTest(false, false));
        activity.action(addressTest, "송하인·수하인 주소 테스트 시작", () -> confirmAddressTest(false, true));
        activity.action(addressTest, "주소 테스트 재개", () -> confirmAddressTest(true, false));
        activity.action(addressTest, "주소 테스트 중단", () -> {
            PickupAddressTest.stop();
            addressReport.setText(PickupAddressTest.status());
        });
        activity.action(addressTest, "주소 진단 결과 보기", () ->
                new AlertDialog.Builder(activity).setTitle("주소 자동 입력 진단")
                        .setMessage(PickupAddressTest.status()).setPositiveButton("닫기", null).show());
        LinearLayout cargoTest = activity.card(debug, "화물정보 자동 입력 테스트");
        activity.label(cargoTest, "상품명, 첫 번째 박스 규격, 화물가액, 배송요청사항을 입력합니다.");
        activity.action(cargoTest, "화물정보 입력 테스트", this::confirmCargoTest);
        activity.action(cargoTest, "화물 테스트 중단", () -> {
            PickupCargoTest.stop();
            showCargoReport();
        });
        activity.action(cargoTest, "화물 진단 결과 보기", this::showCargoReport);
    }

    void onResume() {
        if (report != null) refreshReport();
        if (addressReport != null) addressReport.setText(PickupAddressTest.status());
    }

    void open(ScrollView scroll) {
        if (debug == null) return;
        debug.setVisibility(debug.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        if (debug.getVisibility() == View.VISIBLE) scroll.post(() -> scroll.smoothScrollTo(0, debug.getTop()));
    }

    private void confirmAddressTest(boolean resume, boolean both) {
        if (!Activation.active(activity)) {
            Toast.makeText(activity, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (resume && !PickupAddressTest.resumable()) {
            Toast.makeText(activity, "재개할 주소 단계가 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle(resume ? "주소 테스트 재개" : both ? "송하인·수하인 주소 테스트" : "송하인 주소 테스트")
                .setMessage("시작 후 12초 안에 스마일 마스터로 돌아가세요. 주소에 맞는 시·도와 시·군·구를 찾습니다.")
                .setNegativeButton("취소", null).setPositiveButton("시작", (dialog, action) -> {
                    if (resume) {
                        PickupAddressTest.resume();
                    } else if (!PickupAddressTest.start(activity.get("s기본주소"), activity.get("s상세주소"),
                            activity.get("r기본주소"), activity.get("r상세주소"), both)) {
                        var sender = PickupAddress.parse(activity.get("s기본주소"));
                        EditText invalid = activity.diagnosticInput(sender == null || sender.province().isEmpty() ? "s기본주소" : "r기본주소");
                        invalid.setError("시·도와 시·군·구, 번지를 포함한 주소를 입력하세요.");
                        invalid.requestFocus();
                        Toast.makeText(activity, "기본주소 형식을 확인하세요.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    addressReport.setText(PickupAddressTest.status());
                    Toast.makeText(activity, "12초 안에 스마일 마스터로 돌아가세요.", Toast.LENGTH_LONG).show();
                }).show();
    }

    private void startTest() {
        if (!Activation.active(activity)) {
            Toast.makeText(activity, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean overwrite = PickupInputDiagnostic.needsApproval();
        new AlertDialog.Builder(activity).setTitle(overwrite ? "기존 입력 덮어쓰기 확인" : "가상 정보 테스트")
                .setMessage(overwrite ? "같은 테스트 화면의 기존 이름과 전화번호를 가상 값으로 바꿀까요?"
                        : "가상 이름과 전화번호만 입력합니다. 시작 후 12초 안에 최근 앱에서 스마일 마스터로 돌아가세요.")
                .setNegativeButton("취소", null).setPositiveButton(overwrite ? "덮어쓰기 승인" : "시작", (dialog, which) -> {
                    PickupInputDiagnostic.start(overwrite);
                    refreshReport();
                    Toast.makeText(activity, "12초 안에 개인택배접수 화면으로 돌아가세요.", Toast.LENGTH_LONG).show();
                }).show();
    }

    private void refreshReport() { report.setText(PickupInputDiagnostic.status()); }

    private void confirmCargoTest() {
        if (!Activation.active(activity)) {
            Toast.makeText(activity, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = activity.get("상품명");
        if (name.isEmpty() || name.length() > 20) {
            activity.diagnosticInput("상품명").setError("상품명을 1~20자로 입력하세요.");
            activity.diagnosticInput("상품명").requestFocus();
            return;
        }
        String amount = activity.cargoValue("화물가액").replace(",", "").replaceFirst("원$", "").trim();
        String request = activity.cargoValue("배송요청사항");
        if (!amount.matches("[0-9]{1,9}")) {
            EditText invalid = activity.diagnosticInput(!amount.matches("[0-9]{1,9}") ? "화물가액" : "배송요청사항");
            invalid.setError("입력값을 직접 확인해 주세요.");
            invalid.requestFocus();
            return;
        }
        activity.set("화물가액", amount);
        activity.set("배송요청사항", request);
        new AlertDialog.Builder(activity).setTitle("화물정보 입력 테스트")
                .setMessage("화물가액 " + amount + "원\n배송요청사항 " + request
                        + "\n\n스마일 마스터에서 개인택배접수를 열어두세요. 12초 뒤 테스트합니다.")
                .setNegativeButton("취소", null).setPositiveButton("시작", (dialog, which) ->
                        PickupCargoTest.start(name, amount, request, activity.diagnosticPackageSize()))
                .show();
    }

    private void showCargoReport() {
        new AlertDialog.Builder(activity).setTitle("화물정보 자동 입력 진단")
                .setMessage(PickupCargoTest.status()).setPositiveButton("닫기", null).show();
    }

    private void showReport() {
        refreshReport();
        new AlertDialog.Builder(activity).setTitle("자동 입력 진단 결과")
                .setMessage(PickupInputDiagnostic.status())
                .setPositiveButton("닫기", null).show();
    }

}
