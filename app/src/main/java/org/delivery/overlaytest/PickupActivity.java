package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.LinkedHashMap;
import java.util.Map;

public final class PickupActivity extends Activity {
    private final Map<String, EditText> inputs = new LinkedHashMap<>();
    private final Map<String, TextView> inputStatus = new LinkedHashMap<>();
    private final Map<String, LinearLayout> editors = new LinkedHashMap<>();
    private final java.util.Set<String> manual = new java.util.HashSet<>();
    private final Map<String, PickupText.Change> changes = new LinkedHashMap<>();
    private final java.util.Set<String> supplied = new java.util.HashSet<>();
    private boolean binding;
    private boolean analyzed;
    private LinearLayout original;
    private TextView analysisStatus, senderSummary, recipientSummary, cargoDetails;
    private final Map<String, TextView> cargoTiles = new LinkedHashMap<>();
    private final Map<String, TextView> cargoValues = new LinkedHashMap<>();
    private Button startFlow, flowStatusButton;
    private LinearLayout debug;
    private ScrollView scroll;
    private Button foldSource;
    private int canvas, tileColor, ink, muted;
    private final android.os.Handler fixedHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable fixedCapture = this::captureFixedParty;
    private String[] fixedParty;
    private boolean fixedRecipient;
    private boolean fixedPending;
    private String fixedError;
    private java.util.Set<String> uncertainFields = java.util.Collections.emptySet();
    private DashboardUi ui;
    private SharedPreferences presets;
    private EditText source;
    private TextView report;
    private TextView addressReport;
    private TextView flowReport;
    private Switch freshFood;
    private Switch specialService;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!BuildConfig.PICKUP_NODE_PROBE) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        ui = new DashboardUi(this);
        boolean night = (getResources().getConfiguration().uiMode & 48) == 32;
        canvas = night ? ui.background : 0xFFF2F4F6;
        tileColor = night ? ui.tonal : 0xFFF2F4F6;
        ink = night ? ui.ink : 0xFF152634;
        muted = night ? ui.muted : 0xFF64748B;
        getWindow().setStatusBarColor(canvas);
        getWindow().setNavigationBarColor(canvas);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        presets = getSharedPreferences("pickup_presets", MODE_PRIVATE);
        LinearLayout page = column();
        page.setBackgroundColor(canvas);
        page.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        LinearLayout shell = column();
        shell.setBackgroundColor(canvas);
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        toolbar.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), 0);
        iconButton(toolbar, "뒤로", R.drawable.ui_back, ink, this::finish);
        TextView title = new TextView(this);
        title.setText("택배 접수");
        title.setTextSize(22);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        title.setTextColor(ink);
        title.setPadding(ui.dp(8), 0, 0, 0);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        iconButton(toolbar, "접수 설정", R.drawable.ui_settings, ink, this::showPickupSettings);
        shell.addView(toolbar);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(shell);

        LinearLayout paste = card(page, "");
        LinearLayout sourceHeader = cardHeader(paste, "고객 정보 가져오기", R.drawable.ui_chat, ui.info, tileColor);
        iconButton(sourceHeader, "원문 지우기", R.drawable.ui_trash, muted, () -> {
            source.setText("");
            showOriginal(true);
        });
        foldSource = iconButton(sourceHeader, "원문 접기", R.drawable.ui_chevron_up, muted,
                () -> showOriginal(original.getVisibility() != android.view.View.VISIBLE));
        analysisStatus = label(paste, "");
        analysisStatus.setTextSize(12);
        original = column();
        paste.addView(original);
        source = new EditText(this);
        source.setHint("고객이 보낸 내용을 여기에 붙여넣으세요");
        source.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        source.setLines(3);
        source.setGravity(android.view.Gravity.TOP);
        source.setVerticalScrollBarEnabled(true);
        source.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8000)});
        source.setSaveEnabled(false);
        ui.input(source);
        source.setBackground(ui.shape(tileColor, 12, false));
        source.setBackgroundTintList(null);
        source.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        source.setOnTouchListener((view, event) -> {
            if (source.canScrollVertically(-1) || source.canScrollVertically(1)) {
                view.getParent().requestDisallowInterceptTouchEvent(event.getActionMasked() != android.view.MotionEvent.ACTION_UP
                        && event.getActionMasked() != android.view.MotionEvent.ACTION_CANCEL);
            }
            return false;
        });
        original.addView(source);
        if (Intent.ACTION_SEND.equals(getIntent().getAction()) && "text/plain".equals(getIntent().getType())) {
            CharSequence shared = getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (shared != null) source.setText(shared.subSequence(0, Math.min(shared.length(), 8000)).toString());
            getIntent().removeExtra(Intent.EXTRA_TEXT);
        }
        LinearLayout sourceActions = new LinearLayout(this);
        original.addView(sourceActions);
        pairButton(sourceActions, "붙여넣기", ink, tileColor, this::pasteSource);
        pairButton(sourceActions, "정보 분석", android.graphics.Color.WHITE, 0xFFC8202C, this::analyze);

        party(page, "보내는 사람", "s");
        LinearLayout swapRow = new LinearLayout(this);
        swapRow.setGravity(android.view.Gravity.CENTER);
        page.addView(swapRow);
        smallAction(swapRow, "송수하인 바꾸기", R.drawable.ui_autorenew, this::swap, false);
        party(page, "받는 사람", "r");
        LinearLayout cargo = card(page, "");
        LinearLayout cargoHeader = cardHeader(cargo, "화물정보", R.drawable.ui_box_add, ui.info, tileColor);
        LinearLayout cargoEditor = column();
        iconButton(cargoHeader, "화물정보 수정", R.drawable.ui_edit, ink, () -> toggle(cargoEditor));
        for (int i = 0; i < 4; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setBaselineAligned(false);
            cargo.addView(row);
            for (int k = i; k < i + 2; k++) {
                String name = PickupText.CARGO_FIELDS[k];
                LinearLayout tile = column();
                tile.setBackground(ui.shape(tileColor, 12, false));
                tile.setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8));
                var cell = new LinearLayout.LayoutParams(0, -1, 1);
                cell.topMargin = ui.dp(6);
                if (k == i) cell.setMarginEnd(ui.dp(8));
                row.addView(tile, cell);
                TextView key = label(tile, name);
                key.setTextSize(12);
                key.setTextColor(muted);
                TextView value = label(tile, "");
                value.setTextSize(17);
                value.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
                cargoTiles.put(name, key);
                cargoValues.put(name, value);
            }
        }
        cargoDetails = label(cargo, "");
        cargo.addView(cargoEditor);
        cargoEditor.setVisibility(android.view.View.GONE);
        for (String name : PickupText.CARGO_FIELDS) {
            field(cargoEditor, name, name + (required(name) ? " *" : ""));
            set(name, cargoDefault(name));
        }
        freshFood = new Switch(this);
        freshFood.setText("신선식품");
        freshFood.setMinHeight(ui.dp(48));
        cargoEditor.addView(freshFood);
        freshFood.setOnCheckedChangeListener((view, checked) -> refreshSummary());
        specialService = new Switch(this);
        specialService.setText("특화 배송");
        specialService.setMinHeight(ui.dp(48));
        cargoEditor.addView(specialService);
        specialService.setOnCheckedChangeListener((view, checked) -> refreshSummary());
        LinearLayout footer = column();
        footer.setBackgroundColor(ui.surface);
        footer.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8));
        shell.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        flowReport = label(footer, PickupFlow.status());
        flowStatusButton = action(footer, "자동 입력 상태 보기", this::showFlowStatus);
        startFlow = action(footer, "스마일 마스터 자동 입력 시작", () -> confirmFlow(false));
        styleButton(startFlow, android.graphics.Color.WHITE, DashboardUi.NAVY);
        startFlow.setCompoundDrawablePadding(ui.dp(6));
        startFlow.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_play, android.graphics.Color.WHITE, 20), null, null, null);
        if (BuildConfig.PICKUP_NODE_PROBE) {
            debug = column();
            debug.setVisibility(android.view.View.GONE);
            page.addView(debug);
            action(debug, "택배 접수 화면 진단", () -> PickupNodeProbe.show(this));
            action(debug, "수량·운임구분·운임계산 단독 진단", () -> confirmFlow(true));

            LinearLayout test = card(debug, "이름·전화번호 자동 입력 테스트");
            label(test, "아래 테스트는 가상 정보 6개로만 진행합니다. 스마일 마스터에서 빈 개인택배접수 화면을 먼저 열어두세요.");
            report = label(test, PickupInputTest.status());
            action(test, "가상 이름·전화번호 입력 테스트", this::startTest);
            action(test, "테스트 중단", () -> {
                PickupInputTest.stop();
                refreshReport();
            });
            action(test, "진단 결과 보기", this::showReport);
            LinearLayout addressTest = card(debug, "주소 자동 입력 테스트");
            label(addressTest, "시·도를 포함한 공개 예시 주소를 입력하고, 스마일 마스터의 빈 주소 칸에서 테스트하세요.");
            addressReport = label(addressTest, PickupAddressTest.status());
            action(addressTest, "송하인 주소 테스트 시작", () -> confirmAddressTest(false, false));
            action(addressTest, "송하인·수하인 주소 테스트 시작", () -> confirmAddressTest(false, true));
            action(addressTest, "주소 테스트 재개", () -> confirmAddressTest(true, false));
            action(addressTest, "주소 테스트 중단", () -> {
                PickupAddressTest.stop();
                addressReport.setText(PickupAddressTest.status());
            });
            action(addressTest, "주소 진단 결과 보기", () ->
                    new AlertDialog.Builder(this).setTitle("주소 자동 입력 진단")
                            .setMessage(PickupAddressTest.status()).setPositiveButton("닫기", null).show());
            LinearLayout cargoTest = card(debug, "화물정보 자동 입력 테스트");
            label(cargoTest, "상품명, 첫 번째 박스 규격, 화물가액, 배송요청사항을 입력합니다.");
            action(cargoTest, "화물정보 입력 테스트", this::confirmCargoTest);
            action(cargoTest, "화물 테스트 중단", () -> {
                PickupCargoTest.stop();
                showCargoReport();
            });
            action(cargoTest, "화물 진단 결과 보기", this::showCargoReport);
        }
        refreshSummary();
    }

    @Override protected void onResume() {
        super.onResume();
        if (report != null) refreshReport();
        if (addressReport != null) addressReport.setText(PickupAddressTest.status());
        refreshSummary();
        if (fixedParty != null || fixedError != null) reviewFixedParty();
    }

    @Override protected void onDestroy() {
        fixedHandler.removeCallbacks(fixedCapture);
        PickupNodeProbe.hideCountdown(fixedCapture);
        fixedParty = null;
        super.onDestroy();
    }

    private void showFixedParty(boolean sender) {
        if (PickupFlow.active() || fixedPending) {
            Toast.makeText(this, "현재 진행 중인 접수 작업을 먼저 확인하세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String role = sender ? "보내는 사람" : "받는 사람";
        new AlertDialog.Builder(this).setTitle(role + " 고정송수하주")
                .setMessage("스마일 마스터의 개인택배접수에서 " + role
                        + "의 고정송수하주를 먼저 선택하세요. 가져오기를 시작한 뒤 12초 안에 선택된 접수 화면으로 돌아가면 해당 카드에 넣을 정보를 읽습니다.")
                .setNegativeButton("닫기", null).setPositiveButton("선택한 정보 가져오기", (box, which) -> {
                    if (DeliveryService.current == null || !DeliveryService.current.isRunning() || !Activation.active(this)) {
                        Toast.makeText(this, "애드온 접근성 서비스 연결과 사용 기간을 확인하세요.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    fixedRecipient = !sender;
                    fixedPending = true;
                    long at = android.os.SystemClock.uptimeMillis() + PickupNodeProbe.WAIT_MS;
                    PickupNodeProbe.showCountdown(fixedCapture, "고정송수하주 가져오기", at);
                    fixedHandler.postAtTime(fixedCapture, at);
                }).show();
    }

    private void captureFixedParty() {
        fixedPending = false;
        PickupNodeProbe.hideCountdown(fixedCapture);
        var service = DeliveryService.current;
        var root = service == null ? null : service.getRootInActiveWindow();
        var children = new java.util.ArrayList<android.view.accessibility.AccessibilityNodeInfo>();
        fixedError = "선택된 이름·전화번호·기본주소를 확인할 수 없습니다. 개인택배접수에서 해당 거래처를 먼저 선택하세요.";
        try {
            if (root != null && root.getPackageName() != null
                    && DeliveryService.MALPS.contentEquals(root.getPackageName())) {
                var tree = PickupInputTest.read(root, children, 0);
                var tabs = new java.util.ArrayList<PickupInputTest.Node>();
                PickupInputTest.collect(tree, "개인택배접수", tabs);
                var form = tabs.size() == 1 ? PickupInputTest.enclosingWebView(tabs.get(0)) : null;
                if (form != null) {
                    int index = fixedRecipient ? 3 : 0;
                    var nodes = new PickupInputTest.Node[6];
                    String[] address = PickupAddressTest.readFixedPartyAddress(form, fixedRecipient);
                    if (address != null && PickupInputTest.party(form, fixedRecipient ? "받는 사람" : "보내는 사람",
                            fixedRecipient ? "보내는 사람" : "받는 사람", nodes, index)) {
                        String name = nodes[index].value();
                        String phone = PickupText.normalizedPhone(nodes[index + 1].value());
                        String second = PickupText.normalizedPhone(nodes[index + 2].value());
                        if (!name.isEmpty() && !nodes[index].info.isShowingHintText() && !phone.isEmpty()
                                && !name.startsWith("이름을 입력")) {
                            fixedParty = new String[]{name, phone, second, address[0], address[1]};
                            fixedError = null;
                        }
                    }
                }
            }
        } catch (RuntimeException changed) {
            fixedError = "화면이 바뀌어 고정송수하주 정보를 읽지 못했습니다.";
        } finally {
            for (var child : children) child.recycle();
            if (root != null) root.recycle();
        }
        Toast.makeText(this, "애드온으로 돌아가 가져오기 결과를 확인하세요.", Toast.LENGTH_LONG).show();
        if (hasWindowFocus()) reviewFixedParty();
    }

    private void reviewFixedParty() {
        if (fixedError != null) {
            String error = fixedError;
            fixedError = null;
            new AlertDialog.Builder(this).setMessage(error).setPositiveButton("닫기", null).show();
            return;
        }
        String[] party = fixedParty;
        fixedParty = null;
        if (party == null) return;
        String prefix = fixedRecipient ? "r" : "s";
        new AlertDialog.Builder(this).setTitle(fixedRecipient ? "받는 사람 정보 확인" : "보내는 사람 정보 확인")
                .setMessage(party[0] + " · " + displayPhone(party[1]) + "\n" + party[3] + " " + party[4])
                .setNegativeButton("취소", null).setPositiveButton("카드에 적용", (box, which) -> {
                    for (int i = 0; i < PickupText.PARTY_FIELDS.length; i++) {
                        String key = prefix + PickupText.PARTY_FIELDS[i];
                        set(key, party[i]);
                        manual.add(key);
                    }
                    refreshSummary();
                }).show();
    }

    private void showFlowStatus() {
        flowReport.setText(PickupFlow.status());
        var dialog = new AlertDialog.Builder(this).setTitle("접수 자동 입력 상태")
                .setMessage(PickupFlow.status() + PickupFlow.timings()).setPositiveButton("닫기", null);
        if (PickupFlow.active()) {
            dialog.setNegativeButton("중단", (box, which) -> PickupFlow.stop());
            if (PickupFlow.paused()) dialog.setNeutralButton("재개", (box, which) -> {
                Toast.makeText(this, "스마일 마스터 화면의 배너에서 재개를 눌러주세요.", Toast.LENGTH_LONG).show();
            });
        }
        dialog.show();
    }

    private void confirmFlow(boolean optionsOnly) {
        if (PickupFlow.active()) return;
        if (!Activation.active(this)) {
            Toast.makeText(this, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!optionsOnly && !validateFields(uncertainFields)) {
            for (var entry : inputs.entrySet()) {
                if (entry.getValue().getError() != null) {
                    flowError(entry.getKey(), entry.getValue().getError().toString());
                    return;
                }
            }
        }
        String[] parties = new String[6];
        for (int i = 0; i < parties.length; i++) {
            String key = (i < 3 ? "s" : "r") + PickupText.PARTY_FIELDS[i % 3];
            String raw = get(key);
            parties[i] = i % 3 == 0 ? raw : PickupText.normalizedPhone(raw);
            if (!optionsOnly && (parties[i].isEmpty() && (i % 3 != 2 || !raw.isEmpty()))) {
                flowError(key, "이름과 전화번호를 확인하세요.");
                return;
            }
        }
        if (!optionsOnly) {
            for (String key : new String[]{"s기본주소", "r기본주소"}) {
                var address = PickupAddress.parse(get(key));
                if (address == null || address.province().isEmpty()) {
                    flowError(key, "시·도와 시·군·구를 포함한 기본주소를 확인하세요.");
                    return;
                }
            }
        }
        String name = get("상품명");
        String amount = cargoValue("화물가액").replace(",", "").replaceFirst("원$", "").trim();
        String request = PickupCargoTest.requestOption(cargoValue("배송요청사항"));
        String quantity = cargoValue("박스 수량");
        String payment = cargoValue("운임구분");
        if (name.isEmpty() || name.length() > 20) { flowError("상품명", "상품명을 1~20자로 입력하세요."); return; }
        if (!amount.matches("[0-9]{1,9}")) { flowError("화물가액", "원 단위 숫자를 확인하세요."); return; }
        if (request == null) { flowError("배송요청사항", "스마일 마스터 목록의 요청사항을 선택해 주세요."); return; }
        if (!quantity.matches("[1-9][0-9]{0,3}")) { flowError("박스 수량", "박스 수량을 확인하세요."); return; }
        if (!payment.matches("선불|현불|착불")) { flowError("운임구분", "선불 또는 착불을 선택하세요."); return; }
        var draft = new PickupFlow.Draft(parties, get("s기본주소"), get("s상세주소"), get("r기본주소"), get("r상세주소"),
                name, amount, request, quantity, freshFood.isChecked(), specialService.isChecked(), payment.equals("착불"));
        new AlertDialog.Builder(this).setTitle(optionsOnly ? "화물 옵션·운임 단독 진단" : "접수 자동 입력 시작")
                .setMessage(optionsOnly ? "양쪽 주소와 상품명·규격·가액·배송요청사항을 미리 채우고 12초 안에 스마일 마스터로 돌아가세요."
                        : "확인한 정보로 자동 입력과 운임계산을 진행합니다. 기존 입력값이 다르면 멈춥니다. 운임 확인과 실제 접수는 직접 진행하세요.")
                .setNegativeButton("취소", null).setPositiveButton("시작", (dialog, which) -> {
                    if (!PickupFlow.start(this, draft, optionsOnly)) {
                        Toast.makeText(this, "스마일 마스터 설치와 애드온 서비스 연결 또는 실행 중인 작업을 확인하세요.",
                                Toast.LENGTH_LONG).show();
                    }
                    refreshSummary();
                }).show();
    }

    private void flowError(String key, String message) {
        EditText input = inputs.get(key);
        editors.get(key).setVisibility(android.view.View.VISIBLE);
        input.setError(message);
        input.requestFocus();
        input.post(() -> input.requestRectangleOnScreen(new android.graphics.Rect(0, 0, input.getWidth(), input.getHeight())));
    }

    private void confirmAddressTest(boolean resume, boolean both) {
        if (!Activation.active(this)) {
            Toast.makeText(this, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (resume && !PickupAddressTest.resumable()) {
            Toast.makeText(this, "재개할 주소 단계가 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(resume ? "주소 테스트 재개" : both ? "송하인·수하인 주소 테스트" : "송하인 주소 테스트")
                .setMessage("시작 후 12초 안에 스마일 마스터로 돌아가세요. 주소에 맞는 시·도와 시·군·구를 찾습니다.")
                .setNegativeButton("취소", null).setPositiveButton("시작", (dialog, action) -> {
                    if (resume) {
                        PickupAddressTest.resume();
                    } else if (!PickupAddressTest.start(get("s기본주소"), get("s상세주소"),
                            get("r기본주소"), get("r상세주소"), both)) {
                        var sender = PickupAddress.parse(get("s기본주소"));
                        EditText invalid = inputs.get(sender == null || sender.province().isEmpty() ? "s기본주소" : "r기본주소");
                        invalid.setError("시·도와 시·군·구, 번지를 포함한 주소를 입력하세요.");
                        invalid.requestFocus();
                        Toast.makeText(this, "기본주소 형식을 확인하세요.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    addressReport.setText(PickupAddressTest.status());
                    Toast.makeText(this, "12초 안에 스마일 마스터로 돌아가세요.", Toast.LENGTH_LONG).show();
                }).show();
    }

    private void party(LinearLayout page, String title, String prefix) {
        LinearLayout party = card(page, "");
        boolean sender = prefix.equals("s");
        LinearLayout editor = column();
        LinearLayout head = cardHeader(party, title, R.drawable.ui_person,
                sender ? 0xFFC8202C : 0xFF2563EB, sender ? 0xFFFCE9EC : 0xFFEAF1FF);
        iconButton(head, title + " 수정", R.drawable.ui_edit, ink, () -> toggle(editor));
        TextView summary = label(party, "");
        if (prefix.equals("s")) senderSummary = summary; else recipientSummary = summary;
        LinearLayout buttons = new LinearLayout(this);
        party.addView(buttons);
        smallAction(buttons, "고정송수하주", R.drawable.ui_person, () -> showFixedParty(sender), sender);
        if (prefix.equals("s")) {
            smallAction(buttons, "불러오기", R.drawable.ui_database_restore, this::chooseSender, true);
            smallAction(buttons, "저장", R.drawable.ui_check, this::offerSaveSender, true);
        }
        party.addView(editor);
        editor.setVisibility(android.view.View.GONE);
        for (String name : PickupText.PARTY_FIELDS) {
            field(editor, prefix + name, name + (required(prefix + name) ? " *" : " (선택)"));
        }
    }

    private void offerSaveSender() {
        String name = get("s이름");
        if (name.isEmpty() || PickupText.normalizedPhone(get("s전화번호1")).isEmpty()) {
            Toast.makeText(this, "이름과 올바른 전화번호1을 먼저 입력하세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] options = senderSlots();
        new AlertDialog.Builder(this).setTitle("저장할 송하인 선택").setItems(options, (box, index) ->
                new AlertDialog.Builder(this).setMessage("기기 안의 " + options[index] + "에 현재 송하인을 저장할까요?")
                        .setNegativeButton("취소", null).setPositiveButton("저장", (confirm, which) -> {
                            var edit = presets.edit();
                            for (String field : PickupText.PARTY_FIELDS) {
                                edit.putString("sender" + index + "_" + field, get("s" + field));
                            }
                            edit.apply();
                        }).show()).show();
    }

    private void chooseSender() {
        var slots = senderSlots();
        new AlertDialog.Builder(this).setTitle("저장한 보내는 사람 선택")
                .setItems(slots, (box, index) -> {
                    String key = "sender" + index + "_";
                    if (!presets.getString(key + "이름", "").isEmpty()) {
                        fillPreset(key, PickupText.PARTY_FIELDS, "s");
                        for (String field : PickupText.PARTY_FIELDS) manual.add("s" + field);
                        refreshSummary();
                    }
                }).setNegativeButton("닫기", null).show();
    }

    private String[] senderSlots() {
        String[] options = new String[3];
        for (int i = 0; i < options.length; i++) {
            String name = presets.getString("sender" + i + "_이름", "");
            options[i] = "송하인 " + (i + 1) + " · " + (name.isEmpty() ? "비어 있음" : name);
        }
        return options;
    }

    private void editCargoDefaults() {
        LinearLayout editor = column();
        String[] names = {"박스 수량", "운임구분"};
        EditText[] fields = new EditText[names.length];
        for (int i = 0; i < fields.length; i++) {
            EditText field = new EditText(this);
            field.setHint(names[i]);
            field.setSingleLine(true);
            field.setText(presets.getString("cargo_" + names[i], ""));
            editor.addView(ui.dialogField(field));
            fields[i] = field;
        }
        var dialog = new AlertDialog.Builder(this).setTitle("기본 화물정보")
                .setMessage("운임구분은 선불 또는 착불로 입력하세요. 비워두면 기본값을 지웁니다.")
                .setView(editor).setNegativeButton("취소", null).setPositiveButton("저장", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String quantity = fields[0].getText().toString().trim();
            String payment = fields[1].getText().toString().trim().replace("현불", "선불");
            if (!quantity.isEmpty() && !quantity.matches("[1-9][0-9]{0,3}")) {
                fields[0].setError("1~9999 사이의 수량을 입력하세요.");
                return;
            }
            if (!payment.isEmpty() && !payment.matches("선불|착불")) {
                fields[1].setError("선불 또는 착불을 입력하세요.");
                return;
            }
            String[] values = {quantity, payment};
            var edit = presets.edit();
            boolean[] updateForm = new boolean[names.length];
            for (int i = 0; i < names.length; i++) {
                String preset = "cargo_" + names[i];
                updateForm[i] = get(names[i]).equals(cargoDefault(names[i]));
                edit.putString(preset, values[i]);
            }
            edit.apply();
            for (int i = 0; i < names.length; i++) {
                if (updateForm[i]) set(names[i], cargoDefault(names[i]));
            }
            refreshSummary();
            dialog.dismiss();
        });
    }

    private void analyze() {
        if (source.length() == 0) {
            source.setError("분석할 내용을 붙여넣으세요.");
            return;
        }
        PickupRuleStore.initialize(this);
        PickupRules rules = PickupRuleStore.rules();
        if (rules == null) {
            Toast.makeText(this, "문자 분석 규칙을 읽지 못했습니다. 접수 정보를 직접 입력할 수 있습니다.", Toast.LENGTH_LONG).show();
            return;
        }
        PickupText.Result result = PickupText.parse(source.getText().toString(), rules);
        uncertainFields = result.uncertain();
        supplied.clear();
        supplied.addAll(result.fields().keySet());
        changes.clear();
        changes.putAll(result.changes());
        analyzed = true;
        for (var entry : inputs.entrySet()) {
            String key = entry.getKey();
            if (!manual.contains(key)) {
                set(key, PickupText.resolve(result, key, get(key), false, cargoDefault(key)));
            }
        }
        validateFields(result.uncertain());
        showOriginal(false);
        refreshSummary();
        Toast.makeText(this, "분석한 내용을 아래에서 확인하고 수정하세요.", Toast.LENGTH_SHORT).show();
    }

    private void swap() {
        for (String name : PickupText.PARTY_FIELDS) {
            String sender = get("s" + name);
            set("s" + name, get("r" + name));
            set("r" + name, sender);
            manual.add("s" + name);
            manual.add("r" + name);
        }
        refreshSummary();
    }

    private boolean validateFields(java.util.Set<String> uncertain) {
        boolean valid = true;
        for (var item : inputs.entrySet()) {
            String key = item.getKey();
            String value = get(key);
            String issue = null;
            if (uncertain.contains(key) && !manual.contains(key))
                issue = "내용을 확인해 주세요.";
            else if (required(key) && value.isEmpty()) issue = "필수 입력 항목입니다.";
            else if (!value.isEmpty() && key.contains("전화번호") && PickupText.normalizedPhone(value).isEmpty())
                issue = "전화번호 형식을 확인하세요.";
            else if (!value.isEmpty() && key.equals("운임구분") && !value.matches("선불|현불|착불"))
                issue = "선불 또는 착불을 입력하세요.";
            else if (!value.isEmpty() && key.equals("박스 수량") && !value.matches("[1-9][0-9]{0,3}"))
                issue = "1~9999 사이의 수량을 입력하세요.";
            else if (!value.isEmpty() && key.equals("화물가액") && !value.replace(",", "").matches("[0-9]{1,9}"))
                issue = "원 단위 숫자를 입력하세요.";
            item.getValue().setError(issue);
            valid &= issue == null;
        }
        return valid;
    }

    private boolean required(String key) {
        return key.matches("[sr](이름|전화번호1|기본주소)|상품명");
    }

    private String cargoDefault(String key) {
        String saved = presets.getString("cargo_" + key, "");
        if (!saved.isEmpty()) return saved;
        return switch (key) {
            case "화물가액" -> PickupCargoTest.DEFAULT_AMOUNT;
            case "배송요청사항" -> PickupCargoTest.DEFAULT_REQUEST;
            case "박스 수량" -> "1";
            case "운임구분" -> "선불";
            default -> "";
        };
    }

    private String cargoValue(String key) {
        String value = get(key);
        return value.isEmpty() && (!uncertainFields.contains(key) || manual.contains(key)) ? cargoDefault(key) : value;
    }

    private void startTest() {
        if (!Activation.active(this)) {
            Toast.makeText(this, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean overwrite = PickupInputTest.needsApproval();
        new AlertDialog.Builder(this).setTitle(overwrite ? "기존 입력 덮어쓰기 확인" : "가상 정보 테스트")
                .setMessage(overwrite ? "같은 테스트 화면의 기존 이름과 전화번호를 가상 값으로 바꿀까요?"
                        : "가상 이름과 전화번호만 입력합니다. 시작 후 12초 안에 최근 앱에서 스마일 마스터로 돌아가세요.")
                .setNegativeButton("취소", null).setPositiveButton(overwrite ? "덮어쓰기 승인" : "시작", (dialog, which) -> {
                    PickupInputTest.start(overwrite);
                    refreshReport();
                    Toast.makeText(this, "12초 안에 개인택배접수 화면으로 돌아가세요.", Toast.LENGTH_LONG).show();
                }).show();
    }

    private void refreshReport() { report.setText(PickupInputTest.status()); }

    private void confirmCargoTest() {
        if (!Activation.active(this)) {
            Toast.makeText(this, "사용 기간을 확인해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = get("상품명");
        if (name.isEmpty() || name.length() > 20) {
            inputs.get("상품명").setError("상품명을 1~20자로 입력하세요.");
            inputs.get("상품명").requestFocus();
            return;
        }
        String amount = cargoValue("화물가액").replace(",", "").replaceFirst("원$", "").trim();
        String request = PickupCargoTest.requestOption(cargoValue("배송요청사항"));
        if (!amount.matches("[0-9]{1,9}") || request == null) {
            EditText invalid = inputs.get(!amount.matches("[0-9]{1,9}") ? "화물가액" : "배송요청사항");
            invalid.setError("입력값을 직접 확인해 주세요.");
            invalid.requestFocus();
            return;
        }
        set("화물가액", amount);
        set("배송요청사항", request);
        new AlertDialog.Builder(this).setTitle("화물정보 입력 테스트")
                .setMessage("화물가액 " + amount + "원\n배송요청사항 " + request
                        + "\n\n스마일 마스터에서 개인택배접수를 열어두세요. 12초 뒤 테스트합니다.")
                .setNegativeButton("취소", null).setPositiveButton("시작", (dialog, which) ->
                        PickupCargoTest.start(name, amount, request))
                .show();
    }

    private void showCargoReport() {
        new AlertDialog.Builder(this).setTitle("화물정보 자동 입력 진단")
                .setMessage(PickupCargoTest.status()).setPositiveButton("닫기", null).show();
    }

    private void showReport() {
        refreshReport();
        new AlertDialog.Builder(this).setTitle("자동 입력 진단 결과")
                .setMessage(PickupInputTest.status())
                .setPositiveButton("닫기", null).show();
    }

    private String get(String key) { return inputs.get(key).getText().toString().trim(); }

    private void set(String key, String value) {
        EditText field = inputs.get(key);
        binding = true;
        try {
            field.setText(value);
            field.setError(null);
        } finally {
            binding = false;
        }
    }

    private void fillPreset(String storedPrefix, String[] fields, String formPrefix) {
        for (String name : fields) set(formPrefix + name, presets.getString(storedPrefix + name, ""));
    }

    private void field(LinearLayout parent, String key, String title) {
        label(parent, title);
        EditText field = new EditText(this);
        field.setSaveEnabled(false);
        field.setSingleLine(true);
        if (key.contains("전화번호")) field.setInputType(InputType.TYPE_CLASS_PHONE);
        if (key.equals("화물가액") || key.equals("박스 수량")) field.setInputType(InputType.TYPE_CLASS_NUMBER);
        ui.input(field);
        parent.addView(field);
        inputs.put(key, field);
        editors.put(key, parent);
        TextView provenance = label(parent, "");
        provenance.setTextSize(12);
        inputStatus.put(key, provenance);
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (binding) return;
                manual.add(key);
                field.setError(null);
                refreshSummary();
            }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
    }

    private void pasteSource() {
        var clipboard = getSystemService(android.content.ClipboardManager.class);
        var clip = clipboard == null ? null : clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
            Toast.makeText(this, "클립보드에 복사된 문자가 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        source.setText(clip.getItemAt(0).getText().toString());
    }

    private void refreshSummary() {
        if (startFlow == null) return;
        boolean missing = false, review = false;
        for (var entry : inputStatus.entrySet()) {
            String key = entry.getKey();
            String state = provenance(key);
            entry.getValue().setText(state);
            entry.getValue().setVisibility(state.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
            entry.getValue().setTextColor(state.equals("확인 필요") ? ui.warning : ui.muted);
            missing |= required(key) && get(key).isEmpty();
            review |= state.equals("확인 필요");
        }
        analysisStatus.setVisibility(analyzed ? android.view.View.VISIBLE : android.view.View.GONE);
        analysisStatus.setTextColor(missing || review ? ui.warning : muted);
        analysisStatus.setText(missing ? "필수 정보 확인 필요"
                : review ? "확인이 필요한 항목이 있습니다." : "문자 분석 완료");
        summarizeParty(senderSummary, "s");
        summarizeParty(recipientSummary, "r");
        for (var tile : cargoTiles.entrySet()) {
            String name = tile.getKey();
            String value = cargoValue(name);
            if (name.equals("화물가액") && value.matches("[0-9]{1,9}"))
                value = java.text.NumberFormat.getIntegerInstance(java.util.Locale.KOREA).format(Long.parseLong(value)) + "원";
            if (name.equals("박스 수량") && !value.isEmpty()) value += "박스";
            String origin = provenance(name);
            tile.getValue().setText(name + ("기본값".equals(origin) ? " · 기본값" : ""));
            TextView display = cargoValues.get(name);
            display.setText(value.isEmpty() ? "미입력" : value);
            display.setTextColor(value.isEmpty() ? muted : name.equals("운임구분")
                    ? ("착불".equals(value) ? 0xFFC8202C : 0xFF2563EB) : ink);
            display.setContentDescription(name + " " + display.getText()
                    + (origin.isEmpty() ? "" : " " + origin));
        }
        String request = cargoValue("배송요청사항");
        String requestState = provenance("배송요청사항");
        cargoDetails.setText("박스 규격 · " + PickupCargoTest.SIZE + " (자동 선택)\n"
                + "신선식품 " + (freshFood.isChecked() ? "사용" : "미사용")
                + " · " + (specialService.isChecked() ? "특화" : "일반")
                + "\n배송요청 · " + (request.isEmpty() ? "확인 필요" : request)
                + (requestState.isEmpty() ? "" : " · " + requestState));
        boolean recent = PickupFlow.hasWork();
        flowReport.setVisibility(recent ? android.view.View.VISIBLE : android.view.View.GONE);
        flowStatusButton.setVisibility(recent ? android.view.View.VISIBLE : android.view.View.GONE);
        flowReport.setText(PickupFlow.status());
        startFlow.setEnabled(!missing && !PickupFlow.active());
        startFlow.setAlpha(startFlow.isEnabled() ? 1f : .48f);
    }

    private void summarizeParty(TextView summary, String prefix) {
        String name = get(prefix + "이름");
        String number = get(prefix + "전화번호1");
        String second = get(prefix + "전화번호2");
        String address = get(prefix + "기본주소");
        String detail = get(prefix + "상세주소");
        var text = new StringBuilder();
        if (!name.isEmpty()) text.append(name);
        if (!number.isEmpty()) text.append(text.length() == 0 ? "" : " · ").append(displayPhone(number));
        if (!second.isEmpty()) text.append(" / ").append(displayPhone(second));
        if (!address.isEmpty() || !detail.isEmpty()) text.append(text.length() == 0 ? "" : "\n").append((address + " " + detail).trim());
        boolean missing = name.isEmpty() || number.isEmpty() || address.isEmpty();
        boolean review = false;
        for (String field : PickupText.PARTY_FIELDS) {
            String state = provenance(prefix + field);
            review |= state.equals("확인 필요");
            if (state.startsWith("고객 정정")) text.append("\n").append(field).append(" · ").append(state);
        }
        boolean empty = text.length() == 0;
        if (empty) text.append("등록된 정보가 없습니다.");
        else if (analyzed && (missing || review)) text.append("\n").append(missing ? "필수 정보 입력 필요" : "입력값 확인 필요");
        summary.setText(text.toString());
        summary.setTextColor(empty ? muted : ink);
    }

    private String provenance(String key) {
        String value = get(key);
        if (!manual.contains(key) && uncertainFields.contains(key)) return "확인 필요";
        if (value.isEmpty()) return cargoDefault(key).isEmpty() ? "" : "기본값";
        if (manual.contains(key)) return "직접 수정";
        var change = changes.get(key);
        if (change != null) return "고객 정정 · " + (change.before().isEmpty() ? change.after() : change.before() + " → " + change.after());
        if (supplied.contains(key)) return "고객 제공";
        return cargoDefault(key).equals(value) ? "기본값" : "";
    }

    private static String displayPhone(String raw) {
        String digits = PickupText.normalizedPhone(raw);
        if (digits.isEmpty()) return raw;
        int area = digits.startsWith("02") ? 2 : digits.startsWith("050") ? 4 : 3;
        int last = digits.length() - 4;
        return digits.substring(0, area) + "-" + digits.substring(area, last) + "-" + digits.substring(last);
    }

    private void toggle(LinearLayout content) {
        content.setVisibility(content.getVisibility() == android.view.View.VISIBLE
                ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    private void showOriginal(boolean visible) {
        original.setVisibility(visible ? android.view.View.VISIBLE : android.view.View.GONE);
        setIcon(foldSource, visible ? "원문 접기" : "원문 펼치기",
                visible ? R.drawable.ui_chevron_up : R.drawable.ui_chevron, muted);
    }

    private void showPickupSettings() {
        var options = new java.util.ArrayList<String>();
        options.add("기본 화물정보 설정");
        options.add("고정송수하주 가져오기");
        options.add("자동 입력 상태 및 진단");
        options.add("문자 분석 설정");
        if (debug != null) options.add("개발용 진단");
        new AlertDialog.Builder(this).setTitle("접수 설정").setItems(options.toArray(new String[0]), (dialog, which) -> {
            switch (which) {
                case 0 -> editCargoDefaults();
                case 1 -> new AlertDialog.Builder(this).setTitle("고정송수하주")
                        .setItems(new String[]{"보내는 사람", "받는 사람"}, (box, index) -> showFixedParty(index == 0)).show();
                case 2 -> showFlowStatus();
                case 3 -> {
                    PickupRuleStore.initialize(this);
                    PickupRuleSettings.show(this);
                }
                case 4 -> {
                    if (debug == null) return;
                    toggle(debug);
                    if (debug.getVisibility() == android.view.View.VISIBLE) scroll.post(() -> scroll.smoothScrollTo(0, debug.getTop()));
                }
                default -> { }
            }
        }).setNegativeButton("닫기", null).show();
    }

    private LinearLayout cardHeader(LinearLayout parent, String text, int icon, int tint, int background) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        parent.addView(row);
        var badge = new android.widget.ImageView(this);
        badge.setImageDrawable(ui.icon(icon, tint));
        badge.setBackground(ui.shape(background, 10, false));
        badge.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        row.addView(badge, new LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)));
        TextView title = label(row, text);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        title.setPadding(ui.dp(8), 0, 0, 0);
        title.setTextSize(17);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return row;
    }

    private Button iconButton(LinearLayout row, String title, int icon, int tint, Runnable click) {
        Button button = new Button(this);
        styleButton(button, tint, android.graphics.Color.TRANSPARENT);
        button.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        setIcon(button, title, icon, tint);
        button.setOnClickListener(view -> click.run());
        row.addView(button, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        return button;
    }

    private void setIcon(Button button, String title, int icon, int tint) {
        button.setContentDescription(title);
        button.setCompoundDrawablesRelative(ui.smallIcon(icon, tint, 20), null, null, null);
    }

    private void pairButton(LinearLayout row, String title, int foreground, int background, Runnable click) {
        Button button = new Button(this);
        button.setText(title);
        styleButton(button, foreground, background);
        button.setOnClickListener(view -> click.run());
        var params = new LinearLayout.LayoutParams(0, -2, 1);
        params.topMargin = ui.dp(8);
        if (row.getChildCount() > 0) params.setMarginStart(ui.dp(8));
        row.addView(button, params);
    }

    private void smallAction(LinearLayout row, String title, int icon, Runnable click, boolean weighted) {
        Button button = new Button(this);
        button.setText(title);
        styleButton(button, ink, android.graphics.Color.TRANSPARENT);
        button.setTextSize(13);
        button.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        button.setCompoundDrawablesRelative(ui.smallIcon(icon, ui.info, 16), null, null, null);
        button.setCompoundDrawablePadding(ui.dp(3));
        button.setOnClickListener(view -> click.run());
        var params = weighted ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(ui.dp(4));
        row.addView(button, params);
    }

    private void styleButton(Button button, int foreground, int fill) {
        ui.action(button, foreground, fill, false);
        button.setTextSize(14);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x225A7086),
                ui.shape(fill, 12, false), ui.shape(android.graphics.Color.WHITE, 12, false)));
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout card = column();
        card.setBackground(ui.shape(ui.surface, 16, false));
        card.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(14));
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ui.dp(12);
        parent.addView(card, params);
        if (!title.isEmpty()) {
            TextView heading = label(card, title);
            heading.setTextSize(17);
            heading.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        }
        return card;
    }

    private TextView label(LinearLayout parent, String value) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(ink);
        label.setTextSize(14);
        parent.addView(label);
        return label;
    }

    private Button action(LinearLayout parent, String title, Runnable task) {
        Button button = new Button(this);
        button.setText(title);
        styleButton(button, ui.info, tileColor);
        button.setOnClickListener(view -> task.run());
        parent.addView(button);
        return button;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }
}
