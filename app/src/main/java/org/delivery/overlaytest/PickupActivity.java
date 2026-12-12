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
    private boolean inferredRecipient;
    private boolean partyReview;
    private int recipientExtracted, senderExtracted, cargoExtracted;
    private String cargoWeight = "";
    private String packageSize = PickupCargoTest.SIZE;
    private boolean packageConfirmed;
    private boolean weightUncertain;
    private boolean pinnedSender, pinnedSenderPreserved;
    private LinearLayout original;
    private TextView analysisStatus, senderSummary, recipientSummary, senderState, recipientState, cargoDetails, cargoRequest, startHint;
    private final Map<String, TextView> cargoTiles = new LinkedHashMap<>();
    private final Map<String, TextView> cargoValues = new LinkedHashMap<>();
    private final Map<String, android.view.View> cargoActions = new LinkedHashMap<>();
    private Button startFlow, flowStatusButton, stopFlow;
    private android.app.Dialog formDialog;
    private final Runnable refreshActiveStatus = this::refreshSummary;
    private final PickupDeveloperDiagnostics developerDiagnostics = new PickupDeveloperDiagnostics(this);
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
    private TextView flowReport;
    private Switch freshFood;
    private Switch specialService;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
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
        Button batch = new Button(this);
        batch.setText("다건");
        batch.setContentDescription("다건 접수");
        ui.action(batch, ui.info, ui.tonal, false);
        batch.setOnClickListener(view -> startActivity(new android.content.Intent(this, BatchPickupActivity.class)));
        toolbar.addView(batch, new LinearLayout.LayoutParams(-2, -2));
        iconButton(toolbar, "접수 내역", R.drawable.ui_history, ui.info, this::showReceiptHistory);
        iconButton(toolbar, "고객 접수 양식 복사", R.drawable.ui_copy_form, ui.info, this::copyCustomerForm)
                .setTooltipText("고객 접수 양식 복사");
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
        analysisStatus.setOnClickListener(view -> { if (partyReview) showPartyReview(); });
        original = column();
        paste.addView(original);
        source = new EditText(this);
        source.setHint("고객이 보낸 내용을 붙여넣거나 사진을 가져오세요.");
        source.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        source.setMinLines(2);
        source.setMaxLines(4);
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
        LinearLayout sourceActions = new LinearLayout(this);
        original.addView(sourceActions);
        pairButton(sourceActions, "붙여넣기", ink, tileColor, R.drawable.ui_clipboard_paste, this::pasteSource);
        pairButton(sourceActions, "정보 분석", android.graphics.Color.WHITE, 0xFFC8202C, R.drawable.ui_scan_text, this::analyze);
        LinearLayout photoActions = new LinearLayout(this);
        original.addView(photoActions);
        pairButton(photoActions, "사진 촬영", ui.info, ui.tonal, R.drawable.ui_camera, () -> openPickupPhoto(true));
        pairButton(photoActions, "사진 불러오기", ui.info, ui.tonal, R.drawable.ui_photo, () -> openPickupPhoto(false));
        var photoNote = label(original, "사진 문자 인식은 기기 내부에서 처리합니다.");
        photoNote.setTextSize(12);
        photoNote.setTextColor(muted);
        photoNote.setPadding(0, ui.dp(5), 0, 0);

        party(page, "보내는 사람", "s");
        LinearLayout swapRow = new LinearLayout(this);
        swapRow.setGravity(android.view.Gravity.CENTER);
        var swapLayout = new LinearLayout.LayoutParams(-1, -2);
        swapLayout.bottomMargin = -ui.dp(8);
        page.addView(swapRow, swapLayout);
        smallAction(swapRow, "송수하인 바꾸기", R.drawable.ui_arrow_swap, this::swap, false);
        party(page, "받는 사람", "r");
        LinearLayout cargo = card(page, "");
        cargo.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(16));
        int gap = ui.dp(10);
        int normalFill = night ? ui.tonal : 0xFFF0F3F6;
        int fareFill = night ? 0xFF182E49 : 0xFFEFF6FF;
        int fareBorder = night ? 0xFF365777 : 0xFFBFDBFE;
        LinearLayout cargoHeader = cardHeader(cargo, "화물정보", R.drawable.ui_box_add, ui.info, normalFill);
        LinearLayout cargoEditor = column();
        iconButton(cargoHeader, "화물정보 수정", R.drawable.ui_edit, ink, () -> openEditor("", null, null));
        for (int i = 0; i < 4; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setBaselineAligned(false);
            var rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = gap;
            cargo.addView(row, rowParams);
            for (int k = i; k < i + 2; k++) {
                var cell = new LinearLayout.LayoutParams(0, -1, 1);
                if (k == i) cell.setMarginEnd(gap);
                row.addView(cargoTile(PickupText.CARGO_FIELDS[k], normalFill, 0, 17), cell);
            }
        }
        var fareParams = new LinearLayout.LayoutParams(-1, -2);
        fareParams.topMargin = gap;
        fareParams.bottomMargin = gap;
        cargo.addView(cargoTile(PickupFare.FIELD, fareFill, fareBorder, 18), fareParams);
        field(cargoEditor, PickupFare.FIELD, PickupFare.FIELD);
        set(PickupFare.FIELD, PickupFare.DEFAULT);

        LinearLayout dimensions = column();
        dimensions.setPadding(ui.dp(10), ui.dp(2), ui.dp(10), ui.dp(8));
        cargo.addView(dimensions);
        TextView dimensionsTitle = label(dimensions, "화물 크기 및 분류");
        dimensionsTitle.setTextSize(12);
        dimensionsTitle.setTextColor(muted);
        cargoDetails = label(dimensions, "");
        cargoDetails.setPadding(0, ui.dp(2), 0, 0);

        var divider = new android.view.View(this);
        divider.setBackgroundColor(night ? 0xFF34465A : 0xFFE2E8F0);
        cargo.addView(divider, new LinearLayout.LayoutParams(-1, ui.dp(1)));
        LinearLayout request = column();
        cargo.addView(request);
        cargoAction(request, "배송요청사항", ui.surface, 0);
        request.setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(4));
        request.setMinimumHeight(ui.dp(48));
        addCargoCaption(request, "배송요청사항");
        cargoRequest = label(request, "");
        cargoRequest.setPadding(0, ui.dp(2), 0, 0);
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
        startHint = label(footer, "");
        startHint.setTextSize(12);
        startHint.setTextColor(ui.warning);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        footer.addView(statusRow);
        flowReport = label(statusRow, "");
        flowReport.setTextSize(12);
        flowReport.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        flowStatusButton = new Button(this);
        flowStatusButton.setText("상태 보기");
        styleButton(flowStatusButton, ui.info, android.graphics.Color.TRANSPARENT);
        flowStatusButton.setOnClickListener(view -> showFlowStatus());
        statusRow.addView(flowStatusButton);
        stopFlow = new Button(this);
        stopFlow.setText("중단");
        styleButton(stopFlow, ui.accent, ui.surface);
        stopFlow.setOnClickListener(view -> { PickupFlow.stop(); refreshSummary(); });
        statusRow.addView(stopFlow);
        startFlow = action(footer, "스마일 마스터 자동 입력 시작", () -> confirmFlow(false));
        styleButton(startFlow, android.graphics.Color.WHITE, DashboardUi.NAVY);
        startFlow.setCompoundDrawablePadding(ui.dp(6));
        startFlow.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_play, android.graphics.Color.WHITE, 20), null, null, null);
        developerDiagnostics.attach(page);
        refreshSummary();
        receiveImport(getIntent());
    }

    private void openPickupPhoto(boolean camera) {
        startActivityForResult(PickupPhotoActivity.intent(this, camera), PickupShareActivity.REQUEST_PHOTO);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receiveImport(intent);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PickupShareActivity.REQUEST_PHOTO && result == RESULT_OK && data != null)
            offerImportedText(data.getStringExtra(PickupShareActivity.RESULT_TEXT));
    }

    private void receiveImport(Intent intent) {
        if (intent == null) return;
        String imported = PickupImportInbox.take(intent.getStringExtra(PickupShareActivity.RESULT_TOKEN));
        intent.removeExtra(PickupShareActivity.RESULT_TOKEN);
        if (imported != null) offerImportedText(imported);
    }

    private void offerImportedText(String text) {
        if (text == null || text.isBlank()) return;
        if (text.length() > 8_000) {
            new AlertDialog.Builder(this).setTitle("다건 접수에서 원문 확인")
                    .setMessage("단건 입력 한도를 넘었습니다. 원문을 자르지 않고 다건 접수로 가져올 수 있습니다.")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("다건 원문 검토", (d, w) -> startActivity(new Intent(this, BatchPickupActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            .putExtra(PickupShareActivity.RESULT_TOKEN, PickupImportInbox.offer(text)))).show();
            return;
        }
        Runnable load = () -> { source.setText(text); showOriginal(true); };
        if (source.length() == 0) load.run();
        else new AlertDialog.Builder(this).setTitle("가져온 문자로 바꿀까요?")
                .setMessage("원문 입력칸만 바뀝니다. 보내는 사람·받는 사람·화물 카드는 그대로 유지됩니다.")
                .setNegativeButton("기존 원문 유지", null)
                .setPositiveButton("가져온 문자 검토", (d, w) -> load.run()).show();
    }

    @Override protected void onResume() {
        super.onResume();
        developerDiagnostics.onResume();
        refreshSummary();
        if (fixedParty != null || fixedError != null) reviewFixedParty();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refreshSummary();
    }

    @Override protected void onPause() {
        fixedHandler.removeCallbacks(refreshActiveStatus);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (formDialog != null) formDialog.dismiss();
        fixedHandler.removeCallbacks(refreshActiveStatus);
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
                    if (prefix.equals("s")) pinnedSender = true;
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

    void confirmFlow(boolean optionsOnly) {
        if (PickupFlow.active()) return;
        if (!optionsOnly && needsSizeReview()) {
            openEditor("", null, null);
            return;
        }
        if (!optionsOnly && partyReview) {
            showPartyReview();
            return;
        }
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
        String request = cargoValue("배송요청사항");
        String quantity = cargoValue("박스 수량");
        String payment = cargoValue("운임구분");
        if (name.isEmpty() || name.length() > 20) { flowError("상품명", "상품명을 1~20자로 입력하세요."); return; }
        if (!PickupFare.validDeclaredValue(amount)) { flowError("화물가액", "화물가액을 10,000원 이상 입력하세요."); return; }
        if (PickupCargoTest.requestOption(request) == null && request.length() > PickupCargoTest.REQUEST_MAX_LENGTH) {
            openEditor("", "배송요청사항", "스마일 마스터 기타 요청사항은 20자까지 입력할 수 있습니다. 원문을 확인하고 직접 수정해 주세요.");
            return;
        }
        if (!quantity.matches("[1-9][0-9]{0,3}")) { flowError("박스 수량", "박스 수량을 확인하세요."); return; }
        if (!payment.matches("선불|현불|착불")) { flowError("운임구분", "선불 또는 착불을 선택하세요."); return; }
        var draft = new PickupFlow.Draft(parties, get("s기본주소"), get("s상세주소"), get("r기본주소"), get("r상세주소"),
                name, amount, request, quantity, packageSize, freshFood.isChecked(), specialService.isChecked(), payment.equals("착불"), cargoValue(PickupFare.FIELD));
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
        openEditor(key.startsWith("s") || key.startsWith("r") ? key.substring(0, 1) : "", key, message);
    }

    private void party(LinearLayout page, String title, String prefix) {
        LinearLayout party = card(page, "");
        boolean sender = prefix.equals("s");
        LinearLayout editor = column();
        LinearLayout head = cardHeader(party, title, R.drawable.ui_person,
                sender ? 0xFFC8202C : 0xFF2563EB, sender ? 0xFFFCE9EC : 0xFFEAF1FF);
        iconButton(head, title + " 수정", R.drawable.ui_edit, ink, () -> openEditor(prefix, null, null));
        TextView state = label(party, "");
        state.setTextSize(12);
        if (sender) senderState = state; else recipientState = state;
        TextView summary = label(party, "");
        if (prefix.equals("s")) senderSummary = summary; else recipientSummary = summary;
        LinearLayout buttons = new LinearLayout(this);
        party.addView(buttons);
        smallAction(buttons, "고정송수하주", R.drawable.ui_contact, () -> showFixedParty(sender), sender);
        if (prefix.equals("s")) {
            smallAction(buttons, "불러오기", R.drawable.ui_folder_open, this::chooseSender, true);
            smallAction(buttons, "저장", R.drawable.ui_save, this::offerSaveSender, true);
        } else {
            smallAction(buttons, "불러오기", R.drawable.ui_folder_open, () -> showSavedParties(false), true);
        }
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

    private void chooseSender() { showSavedParties(true); }

    private void showSavedParties(boolean sender) {
        String side = sender ? "s" : "r";
        DashboardSheet sheet = new DashboardSheet(ui, sender ? "저장한 보내는 사람" : "저장한 받는 사람",
                R.drawable.ui_contact, ui.info);
        for (int i = 0; i < 3; i++) {
            String slot = (sender ? "sender" : "recipient") + i + "_";
            String name = presets.getString(slot + "이름", "");
            String ordinal = "슬롯 " + (i + 1);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            sheet.group(sheet.body).addView(row);
            Button choose = sheet.button(ordinal + " · " + (name.isEmpty() ? "비어 있음" : name),
                    ink, tileColor, () -> {
                        fillPreset(slot, PickupText.PARTY_FIELDS, side);
                        if (sender) pinnedSender = true;
                        for (String field : PickupText.PARTY_FIELDS) manual.add(side + field);
                        sheet.dismiss();
                        refreshSummary();
                    });
            choose.setEnabled(!name.isEmpty());
            row.addView(choose, new LinearLayout.LayoutParams(0, -2, 1));
            iconButton(row, ordinal + (name.isEmpty() ? " 추가" : " 수정"),
                    name.isEmpty() ? R.drawable.ui_box_add : R.drawable.ui_edit, ui.info, () -> {
                        sheet.dismiss();
                        editSavedParty(sender, slot, ordinal);
                    });
            if (!name.isEmpty()) iconButton(row, ordinal + " 삭제", R.drawable.ui_trash, ui.accent,
                    () -> new AlertDialog.Builder(this).setTitle(ordinal + " 삭제")
                            .setMessage("이 슬롯에 저장한 정보를 모두 삭제할까요?")
                            .setNegativeButton("취소", null).setPositiveButton("삭제", (dialog, which) -> {
                                var change = presets.edit();
                                for (String field : PickupText.PARTY_FIELDS) change.remove(slot + field);
                                change.apply();
                                sheet.dismiss();
                                showSavedParties(sender);
                            }).show());
        }
        sheet.openCompact(() -> {}, null, true);
    }

    private void editSavedParty(boolean sender, String slot, String title) {
        DashboardSheet sheet = new DashboardSheet(ui, title + " 저장 정보 수정", R.drawable.ui_edit, ui.info);
        Map<String, EditText> fields = new LinkedHashMap<>();
        for (String name : PickupText.PARTY_FIELDS) {
            LinearLayout group = sheet.group(sheet.body);
            sheet.caption(group, name, name.equals("이름") || name.equals("전화번호1"), "");
            EditText input = sheet.input(group, name, name.startsWith("전화번호")
                    ? InputType.TYPE_CLASS_PHONE : InputType.TYPE_CLASS_TEXT, 1);
            input.setText(presets.getString(slot + name, ""));
            fields.put(name, input);
        }
        sheet.open(() -> {
            String side = sender ? "s" : "r";
            for (var entry : fields.entrySet()) {
                String value = entry.getValue().getText().toString().trim();
                String issue = entry.getKey().equals("기본주소") && value.isEmpty()
                        ? null : fieldIssue(side + entry.getKey(), value);
                if (issue != null) {
                    entry.getValue().setError(issue);
                    entry.getValue().requestFocus();
                    return;
                }
            }
            var change = presets.edit();
            fields.forEach((name, input) -> change.putString(slot + name, input.getText().toString().trim()));
            change.apply();
            sheet.dismiss();
            showSavedParties(sender);
        }, () -> fields.entrySet().stream().anyMatch(entry -> !entry.getValue().getText().toString()
                .equals(presets.getString(slot + entry.getKey(), ""))));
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
        boolean replaceSender = !pinnedSender && hasParty(result, "s") && needsPartyConfirmation(result, "s");
        boolean replaceReceiver = !result.ambiguousParties() && hasParty(result, "r") && needsPartyConfirmation(result, "r");
        if (replaceSender || replaceReceiver) {
            String target = replaceSender && replaceReceiver ? "보내는 사람·받는 사람"
                    : replaceSender ? "보내는 사람" : "받는 사람";
            new AlertDialog.Builder(this).setTitle(target + " 정보 바꾸기")
                    .setMessage("기존 카드와 새 문자 내용을 확인해 주세요. 새 정보로 바꾸면 문자에 없는 " + target + " 항목은 비워집니다.")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("새 정보로 바꾸기", (dialog, which) -> applyAnalysis(result, replaceSender, replaceReceiver))
                    .show();
            return;
        }
        applyAnalysis(result, false, false);
    }

    private boolean hasParty(PickupText.Result result, String role) {
        for (String name : PickupText.PARTY_FIELDS) if (result.fields().containsKey(role + name)) return true;
        return false;
    }

    private boolean needsPartyConfirmation(PickupText.Result result, String role) {
        boolean existing = false, omitted = false, conflict = false;
        for (String field : PickupText.PARTY_FIELDS) {
            String key = role + field, current = get(key), incoming = result.fields().get(key);
            if (current.isEmpty()) continue;
            existing = true;
            if (incoming == null) omitted = true;
            else if (field.contains("전화번호")) {
                conflict |= !PickupText.normalizedPhone(current).equals(PickupText.normalizedPhone(incoming));
            } else conflict |= !current.equals(incoming);
        }
        if (!existing) return false;
        String phone = PickupText.normalizedPhone(get(role + "전화번호1"));
        boolean samePerson = !phone.isEmpty() && phone.equals(result.fields().get(role + "전화번호1"))
                || !get(role + "이름").isEmpty() && get(role + "이름").equals(result.fields().get(role + "이름"))
                && !get(role + "기본주소").isEmpty() && get(role + "기본주소").equals(result.fields().get(role + "기본주소"));
        return conflict || omitted && !samePerson;
    }

    private void applyAnalysis(PickupText.Result result, boolean replaceSender, boolean replaceRecipient) {
        var review = new java.util.HashSet<>(uncertainFields);
        partyReview = result.ambiguousParties();
        inferredRecipient = result.inferredRecipient();
        recipientExtracted = senderExtracted = cargoExtracted = 0;
        String detectedWeight = result.fields().getOrDefault("화물중량", "");
        boolean unclearWeight = result.uncertain().contains("화물중량");
        if (!cargoWeight.equals(detectedWeight) || weightUncertain != unclearWeight) packageConfirmed = false;
        cargoWeight = detectedWeight;
        weightUncertain = unclearWeight;
        pinnedSenderPreserved = pinnedSender && hasParty(result, "s");
        analyzed = true;
        for (String key : inputs.keySet()) {
            boolean received = result.fields().containsKey(key);
            boolean receiverField = key.startsWith("r"), senderField = key.startsWith("s");
            if (senderField && pinnedSender) continue;
            if (replaceRecipient && receiverField || replaceSender && senderField) {
                manual.remove(key);
                supplied.remove(key);
                changes.remove(key);
                review.remove(key);
                if (!received) set(key, "");
            }
            if (result.uncertain().contains(key)) review.add(key);
            else if (received) review.remove(key);
            if (received && (!manual.contains(key) || get(key).equals(result.fields().get(key)))) {
                if (receiverField) recipientExtracted++;
                else if (senderField) senderExtracted++;
                else cargoExtracted++;
                String value = result.fields().get(key);
                if (key.equals("상품명") && !cargoWeight.isEmpty() && !weightUncertain
                        && !value.matches("(?is).*\\d\\s*(?:kg|킬로그램|킬로|키로|그램|g).*")) {
                    value += " " + cargoWeight + "kg";
                }
                set(key, value);
                supplied.add(key);
                var change = result.changes().get(key);
                if (change == null) changes.remove(key); else changes.put(key, change);
            }
        }
        uncertainFields = review;
        validateFields(uncertainFields);
        var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(source.getWindowToken(), 0);
        source.clearFocus();
        showOriginal(false);
        refreshSummary();
        if (partyReview) showPartyReview();
    }

    private void showPartyReview() {
        var dialog = new AlertDialog.Builder(this).setTitle("송수하인 구분 확인 필요")
                .setMessage("여러 사람의 정보가 있어 역할을 자동으로 정하지 않았습니다. 원문에 보내는 사람과 받는 사람을 표시해 다시 분석하거나, 각 카드에서 정보를 확인하고 직접 입력해 주세요.")
                .setNegativeButton("닫기", null)
                .setPositiveButton("원문 확인", (box, which) -> showOriginal(true));
        if (!partyMissing("s") && !partyMissing("r")) {
            dialog.setNeutralButton("카드 확인 완료", (box, which) -> {
                partyReview = false;
                refreshSummary();
            });
        }
        dialog.show();
    }

    private void swap() {
        inferredRecipient = false;
        pinnedSender = false;
        pinnedSenderPreserved = false;
        recipientExtracted = senderExtracted = cargoExtracted = 0;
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
            String issue = uncertain.contains(key) && !manual.contains(key) ? "내용을 확인해 주세요."
                    : fieldIssue(key, get(key));
            item.getValue().setError(issue);
            valid &= issue == null;
        }
        return valid;
    }

    private String fieldIssue(String key, String value) {
        if (key.equals(PickupFare.FIELD) && PickupFare.digits(value).isEmpty()) return "0 이상의 원 단위 정수를 입력하세요.";
        if (value.isEmpty()) return required(key) ? "필수 입력 항목입니다." : null;
        if (key.contains("전화번호") && PickupText.normalizedPhone(value).isEmpty()) return "전화번호 형식을 확인하세요.";
        if (key.equals("운임구분") && !value.matches("선불|현불|착불")) return "선불 또는 착불을 입력하세요.";
        if (key.equals("박스 수량") && !value.matches("[1-9][0-9]{0,3}")) return "1~9999 사이의 수량을 입력하세요.";
        if (key.equals("화물가액") && !PickupFare.validDeclaredValue(value)) return "화물가액을 10,000원 이상 입력하세요.";
        return null;
    }

    private boolean required(String key) {
        return key.matches("[sr](이름|전화번호1|기본주소)|상품명");
    }

    private String cargoDefault(String key) {
        String saved = presets.getString("cargo_" + key, "");
        if (!saved.isEmpty()) return saved;
        return switch (key) {
            case PickupFare.FIELD -> PickupFare.DEFAULT;
            case "화물가액" -> PickupCargoTest.DEFAULT_AMOUNT;
            case "배송요청사항" -> PickupCargoTest.DEFAULT_REQUEST;
            case "박스 수량" -> "1";
            case "운임구분" -> "선불";
            default -> "";
        };
    }

    String cargoValue(String key) {
        String value = get(key);
        return value.isEmpty() && (!uncertainFields.contains(key) || manual.contains(key)) ? cargoDefault(key) : value;
    }

    EditText diagnosticInput(String key) { return inputs.get(key); }
    String diagnosticPackageSize() { return packageSize; }

    String get(String key) { return inputs.get(key).getText().toString().trim(); }

    void set(String key, String value) {
        EditText field = inputs.get(key);
        binding = true;
        try {
            field.setText(value);
            field.setError(null);
        } finally {
            binding = false;
        }
    }

    private void showReceiptHistory() {
        if (PickupFlow.active() || PickupBatchFlow.active()) return;
        PickupBatchHistory.show(this, values -> {
            source.setText("");
            analyzed = inferredRecipient = partyReview = false;
            recipientExtracted = senderExtracted = cargoExtracted = 0;
            uncertainFields = java.util.Collections.emptySet();
            cargoWeight = "";
            weightUncertain = pinnedSender = pinnedSenderPreserved = false;
            manual.clear();
            for (String key : inputs.keySet()) {
                set(key, values.getOrDefault(key, ""));
                if (values.containsKey(key)) manual.add(key);
            }
            String size = values.getOrDefault("박스 규격", PickupCargoTest.SIZE);
            packageSize = java.util.Arrays.asList(PickupCargoTest.SIZES).contains(size) ? size : PickupCargoTest.SIZE;
            packageConfirmed = true;
            freshFood.setChecked("예".equals(values.get("신선식품")));
            specialService.setChecked("특화".equals(values.get("배송 유형")));
            refreshSummary();
        });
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

    private void copyCustomerForm() {
        var clipboard = getSystemService(android.content.ClipboardManager.class);
        if (clipboard == null) {
            Toast.makeText(this, "클립보드를 사용할 수 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("고객 접수 양식", PickupText.CUSTOMER_FORM));
        if (android.os.Build.VERSION.SDK_INT < 33)
            Toast.makeText(this, "고객 접수 양식을 복사했습니다.", Toast.LENGTH_SHORT).show();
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
        analysisStatus.setClickable(partyReview);
        analysisStatus.setTextColor(missing || review ? ui.warning : muted);
        var counts = new java.util.ArrayList<String>();
        if (pinnedSenderPreserved) counts.add("고정 송하인 유지");
        if (senderExtracted > 0) counts.add("보내는 사람 " + senderExtracted + "개");
        if (recipientExtracted > 0) counts.add((inferredRecipient ? "받는 사람으로 분류 " : "받는 사람 ") + recipientExtracted + "개");
        if (cargoExtracted > 0) counts.add("화물정보 " + cargoExtracted + "개");
        String resultStatus = partyReview ? "여러 사람의 정보가 있어 송수하인 구분 확인 필요"
                : counts.isEmpty() ? "새로 반영된 정보 없음" : String.join(" · ", counts);
        String senderPhone = PickupText.normalizedPhone(get("s전화번호1"));
        boolean samePhone = !senderPhone.isEmpty()
                && senderPhone.equals(PickupText.normalizedPhone(get("r전화번호1")));
        if (review && !partyReview) resultStatus += " · 확인할 항목 있음";
        if (samePhone) resultStatus += "\\n송수하인 전화번호가 같습니다. 확인해 주세요.";
        analysisStatus.setTextColor(missing || review || partyReview || samePhone ? ui.warning : muted);
        analysisStatus.setText(resultStatus);
        summarizeParty(senderSummary, "s");
        summarizeParty(recipientSummary, "r");
        for (var tile : cargoTiles.entrySet()) {
            String name = tile.getKey();
            String value = cargoValue(name);
            if (name.equals(PickupFare.FIELD)) value = PickupFare.display(value);
            if (name.equals("화물가액") && value.matches("[0-9]{1,9}"))
                value = java.text.NumberFormat.getIntegerInstance(java.util.Locale.KOREA).format(Long.parseLong(value)) + "원";
            if (name.equals("박스 수량") && !value.isEmpty()) value += "박스";
            String origin = provenance(name);
            String shortOrigin = origin.startsWith("고객 정정") || origin.equals("고객 제공")
                    ? "문자 분석" : origin;
            tile.getValue().setText(name + (shortOrigin.isEmpty() ? "" : " · " + shortOrigin));
            tile.getValue().setTextColor(origin.equals("확인 필요") ? ui.warning : muted);
            TextView display = cargoValues.get(name);
            display.setText(value.isEmpty() ? "미입력" : value);
            display.setTextColor(value.isEmpty() ? muted : name.equals("운임구분")
                    ? ("착불".equals(value) ? 0xFFC8202C : 0xFF2563EB)
                    : name.equals(PickupFare.FIELD) ? (ui.surface == android.graphics.Color.WHITE ? 0xFF2563EB : 0xFF93C5FD) : ink);
            cargoActions.get(name).setContentDescription(name + " 수정, " + display.getText()
                    + (origin.isEmpty() ? "" : " " + origin));
        }
        String request = cargoValue("배송요청사항");
        String requestState = provenance("배송요청사항");
        boolean freshReview = java.util.regex.Pattern.compile("김치|과일|채소|냉장|냉동|사과|배추|딸기|포도|귤")
                .matcher(get("상품명")).find();
        cargoDetails.setText((cargoWeight.isEmpty() ? "" : "중량 " + cargoWeight + "kg · ")
                + (needsSizeReview() ? "규격 확인 필요" : packageSize)
                + (freshReview ? " · 신선식품 여부 확인" : "") + " · "
                + (specialService.isChecked() ? "특화" : "일반")
                + (freshFood.isChecked() ? " · 신선식품" : " · 신선식품 꺼짐"));
        cargoRequest.setText((request.isEmpty() ? "확인 필요" : request)
                + (requestState.isEmpty() ? "" : " · " + requestState));
        cargoActions.get("배송요청사항").setContentDescription("배송요청사항 수정, " + (request.isEmpty() ? "미입력" : request)
                + (requestState.isEmpty() ? "" : ", " + requestState));
        updatePartyState("s", senderState);
        updatePartyState("r", recipientState);
        boolean running = PickupFlow.active();
        boolean recent = PickupFlow.hasWork();
        ((android.view.View) flowReport.getParent()).setVisibility(recent ? android.view.View.VISIBLE : android.view.View.GONE);
        flowStatusButton.setVisibility(recent ? android.view.View.VISIBLE : android.view.View.GONE);
        stopFlow.setVisibility(running ? android.view.View.VISIBLE : android.view.View.GONE);
        flowReport.setText(running ? PickupFlow.status() : "이전 자동 입력 기록");
        String missingFields = missingFields();
        startHint.setText(missing ? missingFields + " 입력 필요" : needsSizeReview()
                ? "중량과 박스 크기를 확인해 규격을 직접 선택해 주세요."
                : review ? "확인 필요한 항목을 검토해 주세요." : "");
        startHint.setVisibility(!running && (missing || review || needsSizeReview()) ? android.view.View.VISIBLE : android.view.View.GONE);
        startFlow.setText(running ? "자동 입력 진행 중" : "스마일 마스터 자동 입력 시작");
        startFlow.setEnabled(!missing && !running && !partyReview);
        startFlow.setAlpha(startFlow.isEnabled() ? 1f : .48f);
        fixedHandler.removeCallbacks(refreshActiveStatus);
        if (running && hasWindowFocus()) fixedHandler.postDelayed(refreshActiveStatus, 750);
    }

    private boolean needsSizeReview() {
        return (!cargoWeight.isEmpty() || weightUncertain) && !packageConfirmed;
    }

    private EditText requestEditor(DashboardSheet sheet, Map<String, EditText> draft) {
        String key = "배송요청사항";
        var group = sheet.group(sheet.body);
        Button chooser = sheet.button(key, ink, tileColor, () -> {});
        group.addView(chooser);
        LinearLayout customFields = sheet.group(group);
        EditText input = draftField(sheet, customFields, draft, key, "요청사항 직접 입력",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 2);
        String current = cargoValue(key);
        input.setText(current);
        String option = PickupCargoTest.requestOption(current);
        boolean custom = option == null;
        String[] customText = {custom ? current : ""};
        customFields.setVisibility(custom ? android.view.View.VISIBLE : android.view.View.GONE);
        chooser.setText(key + " · " + (custom ? "기타 (직접 입력)" : option));
        chooser.setOnClickListener(v -> {
            String[] choices = java.util.Arrays.copyOf(PickupCargoTest.REQUEST_OPTIONS,
                    PickupCargoTest.REQUEST_OPTIONS.length + 1);
            choices[choices.length - 1] = "기타 (직접 입력)";
            new AlertDialog.Builder(this).setTitle(key).setItems(choices, (dialog, index) -> {
                if (customFields.getVisibility() == android.view.View.VISIBLE) customText[0] = input.getText().toString();
                boolean other = index == choices.length - 1;
                input.setText(other ? customText[0] : choices[index]);
                customFields.setVisibility(other ? android.view.View.VISIBLE : android.view.View.GONE);
                chooser.setText(key + " · " + choices[index]);
                if (other) input.requestFocus();
            }).show();
        });
        return input;
    }



    private LinearLayout cargoTile(String key, int fill, int border, int valueSize) {
        LinearLayout tile = column();
        cargoAction(tile, key, fill, border);
        tile.setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8));
        tile.setMinimumHeight(ui.dp(48));
        cargoTiles.put(key, addCargoCaption(tile, key));
        TextView value = label(tile, "");
        value.setTextSize(valueSize);
        value.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        cargoValues.put(key, value);
        return tile;
    }

    private TextView addCargoCaption(LinearLayout parent, String title) {
        LinearLayout caption = new LinearLayout(this);
        caption.setGravity(android.view.Gravity.TOP);
        parent.addView(caption);
        TextView label = label(caption, title);
        label.setTextSize(12);
        label.setTextColor(muted);
        label.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        var icon = new android.widget.ImageView(this);
        icon.setImageDrawable(ui.icon(R.drawable.ui_edit, muted));
        caption.addView(icon, new LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)));
        return label;
    }

    private void cargoAction(android.view.View target, String key, int background, int border) {
        var fill = ui.shape(background, 12, false);
        if (border != 0) fill.setStroke(ui.dp(1), border);
        target.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x225A7086),
                fill, ui.shape(android.graphics.Color.WHITE, 12, false)));
        target.setFocusable(true);
        target.setOnClickListener(view -> openCargoItem(key));
        cargoActions.put(key, target);
    }

    private void openCargoItem(String key) {
        if (formDialog != null) return;
        DashboardSheet sheet = new DashboardSheet(ui, key + " 수정", R.drawable.ui_edit, ui.info);
        formDialog = sheet;
        sheet.setOnDismissListener(dialog -> formDialog = null);
        if (key.equals("운임구분")) {
            addPayment(sheet, new String[]{cargoValue(key)}, value -> {
                commitCargoItem(key, value);
                sheet.dismiss();
            });
            sheet.openCompact(() -> {}, null, true);
            return;
        }
        Map<String, EditText> draft = new LinkedHashMap<>();
        EditText input;
        if (key.equals("박스 수량")) {
            addQuantity(sheet, draft);
            input = draft.get(key);
        } else if (key.equals("배송요청사항")) {
            input = requestEditor(sheet, draft);
        } else {
            boolean money = key.equals("화물가액") || key.equals(PickupFare.FIELD);
            int type = money ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT;
            input = draftField(sheet, sheet.body, draft, key, key,
                    key.equals(PickupFare.FIELD) ? InputType.TYPE_CLASS_TEXT : type, 1);
            if (key.equals(PickupFare.FIELD)) {
                input.setRawInputType(InputType.TYPE_CLASS_NUMBER);
                sheet.suffix(input, "원");
            } else if (money) {
                input.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789,"));
                input.setRawInputType(InputType.TYPE_CLASS_NUMBER);
                sheet.suffix(input, "원");
                formatCargoAmount(input);
            }
        }
        sheet.openCompact(() -> {
            String value = draftValue(key, input);
            String problem = fieldIssue(key, value);
            if (problem != null) {
                sheet.outline(input, true);
                input.setError(problem);
                input.requestFocus();
                return;
            }
            commitCargoItem(key, value);
            sheet.dismiss();
        }, key.equals("박스 수량") || key.equals("배송요청사항") ? null : input, false);
    }

    private void commitCargoItem(String key, String value) {
        if (!value.equals(get(key)) || uncertainFields.contains(key)) {
            set(key, value);
            manual.add(key);
        }
        refreshSummary();
    }

    private String missingFields() {
        var missing = new java.util.ArrayList<String>();
        if (partyMissing("s")) missing.add("보내는 사람");
        if (partyMissing("r")) missing.add("받는 사람");
        if (get("상품명").isEmpty()) missing.add("상품명");
        return String.join(" · ", missing);
    }

    private boolean partyMissing(String prefix) {
        return get(prefix + "이름").isEmpty() || get(prefix + "전화번호1").isEmpty() || get(prefix + "기본주소").isEmpty();
    }

    private void updatePartyState(String prefix, TextView output) {
        var fields = new java.util.ArrayList<String>();
        for (String name : new String[]{"이름", "전화번호1", "기본주소"}) {
            if (get(prefix + name).isEmpty()) fields.add(name);
        }
        boolean review = false;
        for (String name : PickupText.PARTY_FIELDS) {
            String key = prefix + name;
            String value = get(key);
            review |= uncertainFields.contains(key) && !manual.contains(key)
                    || name.startsWith("전화번호") && !value.isEmpty() && PickupText.normalizedPhone(value).isEmpty();
        }
        boolean complete = fields.isEmpty() && !review;
        output.setText(complete ? "필수 정보 입력 완료" : fields.isEmpty()
                ? "필수 정보 확인 필요" : String.join(" · ", fields) + " 입력 필요");
        output.setTextColor(complete ? (ui.surface == android.graphics.Color.WHITE ? 0xFF15803D : 0xFF86EFAC) : ui.warning);
    }

    private void openEditor(String prefix, String errorKey, String error) {
        if (formDialog != null) return;
        boolean cargo = prefix.isEmpty(), sender = prefix.equals("s");
        String title = cargo ? "화물정보 수정" : sender ? "보내는 사람 수정" : "받는 사람 수정";
        DashboardSheet sheet = new DashboardSheet(ui, title, cargo ? R.drawable.ui_box_add : R.drawable.ui_person,
                sender ? ui.accent : ui.info);
        Map<String, EditText> draft = new LinkedHashMap<>();
        String[] payment = {get("운임구분")};
        String[] selectedSize = {packageSize};
        boolean[] confirmedSize = {packageConfirmed};
        Switch fresh = null, special = null;
        if (cargo) {
            draftField(sheet, sheet.body, draft, "상품명", "상품명", InputType.TYPE_CLASS_TEXT, 1);
            EditText amount = draftField(sheet, sheet.body, draft, "화물가액", "화물가액", InputType.TYPE_CLASS_NUMBER, 1);
            amount.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789,"));
            amount.setRawInputType(InputType.TYPE_CLASS_NUMBER);
            sheet.suffix(amount, "원");
            formatCargoAmount(amount);
            if (provenance("화물가액").equals("기본값")) {
                TextView note = sheet.text("기본 설정값입니다. 고객이 신고한 가액을 확인하세요.", 12);
                note.setTextColor(ui.warning);
                sheet.group(sheet.body).addView(note);
            }
            EditText fare = draftField(sheet, sheet.body, draft, PickupFare.FIELD, PickupFare.FIELD,
                    InputType.TYPE_CLASS_TEXT, 1);
            fare.setRawInputType(InputType.TYPE_CLASS_NUMBER);
            sheet.suffix(fare, "원");
            addQuantity(sheet, draft);
            addPayment(sheet, payment);
            Button size = sheet.button("박스 규격 · " + (needsSizeReview() ? "확인 필요" : packageSize),
                    ink, tileColor, () -> {});
            size.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("실제 중량과 크기에 맞는 규격")
                    .setSingleChoiceItems(PickupCargoTest.SIZES, confirmedSize[0]
                            ? java.util.Arrays.asList(PickupCargoTest.SIZES).indexOf(selectedSize[0]) : -1,
                            (dialog, index) -> {
                                String choice = PickupCargoTest.SIZES[index];
                                int limit = Integer.parseInt(choice.substring(0, choice.indexOf("kg")));
                                if (!cargoWeight.isEmpty() && new java.math.BigDecimal(cargoWeight)
                                        .compareTo(java.math.BigDecimal.valueOf(limit)) > 0) {
                                    dialog.dismiss();
                                    new AlertDialog.Builder(this).setMessage("추출된 중량 " + cargoWeight
                                            + "kg이 이 규격의 허용 중량을 초과합니다.")
                                            .setPositiveButton("확인", null).show();
                                    return;
                                }
                                selectedSize[0] = choice;
                                confirmedSize[0] = true;
                                size.setText("박스 규격 · " + choice);
                                dialog.dismiss();
                            }).setNegativeButton("취소", null).show());
            sheet.group(sheet.body).addView(size);
            requestEditor(sheet, draft);
            fresh = sheet.toggle(sheet.body, "신선식품", R.drawable.ui_fresh, freshFood.isChecked());
            special = sheet.toggle(sheet.body, "특화 배송", R.drawable.ui_box_add, specialService.isChecked());
        } else {
            draftField(sheet, sheet.body, draft, prefix + "이름", "이름", InputType.TYPE_CLASS_TEXT, 1);
            LinearLayout phones = new LinearLayout(this);
            sheet.body.addView(phones, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout[] columns = {column(), column()};
            for (int i = 0; i < columns.length; i++) {
                phones.addView(columns[i]);
                String name = "전화번호" + (i + 1);
                draftField(sheet, columns[i], draft, prefix + name, name, InputType.TYPE_CLASS_PHONE, 1);
            }
            boolean initialWide = getResources().getConfiguration().screenWidthDp >= 360
                    && getResources().getConfiguration().fontScale < 1.23f;
            layoutPhoneFields(phones, columns, initialWide);
            phones.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                boolean wide = right - left >= ui.dp(328) && getResources().getConfiguration().fontScale < 1.23f;
                if ((phones.getOrientation() == LinearLayout.HORIZONTAL) != wide) {
                    phones.post(() -> layoutPhoneFields(phones, columns, wide));
                }
            });
            int addressInput = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
            draftField(sheet, sheet.body, draft, prefix + "기본주소", "기본주소", addressInput, 2);
            draftField(sheet, sheet.body, draft, prefix + "상세주소", "상세주소", addressInput, 2);
        }
        Switch newFresh = fresh, newSpecial = special;
        formDialog = sheet;
        sheet.setOnDismissListener(dialog -> formDialog = null);
        sheet.open(() -> {
            if (cargo && PickupFare.digits(draftValue(PickupFare.FIELD, draft.get(PickupFare.FIELD))).isEmpty()) {
                EditText fare = draft.get(PickupFare.FIELD);
                fare.setError("0 이상의 원 단위 정수를 입력하세요.");
                fare.requestFocus();
                return;
            }
            for (var entry : draft.entrySet()) {
                String key = entry.getKey();
                String value = draftValue(key, entry.getValue());
                if (!value.equals(get(key)) || key.equals(errorKey) && !value.isEmpty()) {
                    set(key, value);
                    manual.add(key);
                }
            }
            if (cargo) {
                packageSize = selectedSize[0];
                packageConfirmed = confirmedSize[0];
                if (!payment[0].equals(get("운임구분"))) {
                    set("운임구분", payment[0]);
                    manual.add("운임구분");
                }
                freshFood.setChecked(newFresh.isChecked());
                specialService.setChecked(newSpecial.isChecked());
            }
            sheet.dismiss();
            refreshSummary();
        }, () -> {
            if (cargo && (!selectedSize[0].equals(packageSize) || confirmedSize[0] != packageConfirmed
                    || !payment[0].equals(get("운임구분")) || newFresh.isChecked() != freshFood.isChecked()
                    || newSpecial.isChecked() != specialService.isChecked())) return true;
            for (var entry : draft.entrySet()) {
                if (!draftValue(entry.getKey(), entry.getValue()).equals(get(entry.getKey()))) return true;
            }
            return false;
        });
        EditText invalid = draft.get(errorKey);
        if (invalid != null) {
            sheet.outline(invalid, true);
            invalid.setError(error);
            invalid.requestFocus();
            invalid.post(() -> invalid.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, invalid.getWidth(), invalid.getHeight())));
        }
    }

    private void layoutPhoneFields(LinearLayout phones, LinearLayout[] columns, boolean wide) {
        phones.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (int i = 0; i < columns.length; i++) {
            var params = new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0);
            if (wide && i == 0) params.setMarginEnd(ui.dp(12));
            columns[i].setLayoutParams(params);
        }
    }

    private EditText draftField(DashboardSheet sheet, LinearLayout parent, Map<String, EditText> draft,
                                String key, String title, int type, int lines) {
        var group = sheet.group(parent);
        TextView state = sheet.caption(group, title, required(key), provenance(key).split(" · ", 2)[0]);
        EditText input = sheet.input(group, title, type, lines);
        input.setText(get(key));
        draft.put(key, input);
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                String value = draftValue(key, input);
                state.setText(value.equals(get(key)) ? provenance(key).split(" · ", 2)[0] : "직접 수정");
                sheet.outline(input, false);
            }
            @Override public void afterTextChanged(android.text.Editable text) { }
        });
        return input;
    }

    private String draftValue(String key, EditText field) {
        String value = field.getText().toString().trim();
        if (key.equals(PickupFare.FIELD)) {
            String digits = PickupFare.digits(value);
            return digits.isEmpty() ? value : digits;
        }
        if (!key.equals("화물가액")) return value;
        String digits = value.replace(",", "");
        return digits.equals(get(key).replace(",", "")) ? get(key) : digits;
    }

    private void formatCargoAmount(EditText amount) {
        var formatter = new android.text.TextWatcher() {
            private boolean editing;
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable text) {
                if (editing) return;
                String digits = text.toString().replace(",", "");
                if (!digits.matches("[0-9]{1,9}")) return;
                String formatted = digits.replaceAll("\\B(?=(\\d{3})+(?!\\d))", ",");
                if (text.toString().equals(formatted)) return;
                int cursor = Math.max(0, amount.getSelectionStart());
                int digitsBefore = text.subSequence(0, Math.min(cursor, text.length())).toString().replace(",", "").length();
                editing = true;
                text.replace(0, text.length(), formatted);
                int position = 0;
                while (position < text.length() && digitsBefore > 0) {
                    if (text.charAt(position++) != ',') digitsBefore--;
                }
                amount.setSelection(position);
                editing = false;
            }
        };
        amount.addTextChangedListener(formatter);
        formatter.afterTextChanged(amount.getText());
    }

    private void addQuantity(DashboardSheet sheet, Map<String, EditText> draft) {
        LinearLayout group = sheet.group(sheet.body);
        TextView state = sheet.caption(group, "박스 수량", false, provenance("박스 수량"));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        group.addView(row);
        LinearLayout center = column();
        EditText quantity = sheet.input(center, "박스 수량", InputType.TYPE_CLASS_NUMBER, 1);
        quantity.setGravity(android.view.Gravity.CENTER);
        quantity.setText(get("박스 수량"));
        draft.put("박스 수량", quantity);
        Button less = sheet.button("−", ink, tileColor, () -> stepQuantity(quantity, -1, state));
        less.setContentDescription("박스 수량 감소");
        row.addView(less, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(52)));
        var middle = new LinearLayout.LayoutParams(0, -2, 1);
        middle.setMarginStart(ui.dp(8));
        middle.setMarginEnd(ui.dp(8));
        row.addView(center, middle);
        Button more = sheet.button("+", ink, tileColor, () -> stepQuantity(quantity, 1, state));
        more.setContentDescription("박스 수량 증가");
        row.addView(more, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(52)));
        quantity.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                state.setText(text.toString().equals(get("박스 수량")) ? provenance("박스 수량") : "직접 수정");
            }
            @Override public void afterTextChanged(android.text.Editable text) { }
        });
    }

    private void stepQuantity(EditText quantity, int delta, TextView state) {
        String value = quantity.getText().toString();
        int number = value.matches("[0-9]{1,4}") ? Integer.parseInt(value) : 1;
        quantity.setText(Integer.toString(Math.max(1, Math.min(9999, number + delta))));
        state.setText("직접 수정");
    }

    private void addPayment(DashboardSheet sheet, String[] payment) {
        addPayment(sheet, payment, null);
    }

    private void addPayment(DashboardSheet sheet, String[] payment, java.util.function.Consumer<String> immediate) {
        LinearLayout group = sheet.group(sheet.body);
        TextView state = sheet.caption(group, "운임구분", false, provenance("운임구분"));
        LinearLayout row = new LinearLayout(this);
        group.addView(row);
        Button[] choices = new Button[2];
        String[] options = {"선불", "착불"};
        Runnable repaint = () -> {
            for (int i = 0; i < options.length; i++) {
                boolean selected = options[i].equals(payment[0]) || i == 0 && "현불".equals(payment[0]);
                int color = selected ? android.graphics.Color.WHITE : ink;
                styleButton(choices[i], color, selected ? (i == 0 ? 0xFF2563EB : 0xFFC8202C) : tileColor);
                choices[i].setText(options[i]);
                choices[i].setSelected(selected);
                choices[i].setContentDescription(options[i] + (selected ? ", 선택됨" : ", 선택 안 됨"));
                choices[i].setCompoundDrawablePadding(ui.dp(5));
                choices[i].setCompoundDrawablesRelative(selected ? ui.smallIcon(R.drawable.ui_check, color, 18) : null,
                        null, null, null);
            }
        };
        for (int i = 0; i < options.length; i++) {
            String value = options[i];
            Button choice = new Button(this);
            choices[i] = choice;
            var position = new LinearLayout.LayoutParams(0, -2, 1);
            if (i == 0) position.setMarginEnd(ui.dp(8));
            row.addView(choice, position);
            choice.setOnClickListener(v -> {
                if (immediate != null) {
                    immediate.accept(value);
                    return;
                }
                payment[0] = value;
                state.setText(value.equals(get("운임구분")) ? provenance("운임구분") : "직접 수정");
                repaint.run();
            });
        }
        repaint.run();
    }

    private void showSettingsCard(java.util.List<String> options, String[] descriptions, int[] icons,
                                  java.util.function.IntConsumer selected) {
        var dialog = new android.app.Dialog(this);
        var window = dialog.getWindow();
        window.requestFeature(android.view.Window.FEATURE_NO_TITLE);
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        var panel = column();
        panel.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(10));
        panel.setBackground(ui.shape(ui.surface, 16, false));
        LinearLayout head = cardHeader(panel, "접수 설정", R.drawable.ui_settings, ui.info, tileColor);
        iconButton(head, "닫기", R.drawable.ui_close, muted, dialog::dismiss);
        var scroller = new ScrollView(this);
        scroller.addView(panel);
        dialog.setContentView(scroller);
        for (int i = 0; i < options.size(); i++) {
            int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(ui.dp(6), ui.dp(9), ui.dp(6), ui.dp(9));
            row.setMinimumHeight(ui.dp(56));
            row.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22475C73), null, ui.shape(android.graphics.Color.WHITE, 12, false)));
            var badge = new android.widget.ImageView(this);
            badge.setImageDrawable(ui.icon(icons[i], ui.info));
            row.addView(badge, new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
            LinearLayout words = column();
            words.setPadding(ui.dp(12), 0, ui.dp(8), 0);
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            TextView title = label(words, options.get(i));
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            TextView description = label(words, descriptions[i]);
            description.setTextSize(12);
            description.setTextColor(muted);
            row.setContentDescription(options.get(i) + ", " + descriptions[i]);
            words.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                selected.accept(index);
            });
            panel.addView(row);
        }
        dialog.show();
        int width = Math.min(getResources().getDisplayMetrics().widthPixels - ui.dp(32), ui.dp(440));
        window.setLayout(width, -2);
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
        options.add("진행 배너 불투명도");
        String diagnosticOption = developerDiagnostics.option();
        if (diagnosticOption != null) options.add(diagnosticOption);
        int[] icons = {R.drawable.ui_box_add, R.drawable.ui_contact, R.drawable.ui_activity_line,
                R.drawable.ui_scan_text, R.drawable.ui_activity_line, R.drawable.ui_settings};
        String[] descriptions = {"수량 · 운임구분 · 배송 요청 기본값", "스마일 마스터에 저장된 보내는 사람·받는 사람",
                "현재 진행 단계와 이전 자동 입력 기록", "규칙 버전 · 업데이트 · 분석 테스트", "자동 입력 배너의 흰색 배경 조절", developerDiagnostics.description()};
        showSettingsCard(options, descriptions, icons, which -> {
            switch (which) {
                case 0 -> editCargoDefaults();
                case 1 -> new AlertDialog.Builder(this).setTitle("고정송수하주")
                        .setItems(new String[]{"보내는 사람", "받는 사람"}, (box, index) -> showFixedParty(index == 0)).show();
                case 2 -> showFlowStatus();
                case 3 -> {
                    PickupRuleStore.initialize(this);
                    PickupRuleSettings.show(this);
                }
                case 4 -> PickupFlowOverlay.editOpacity(this);
                case 5 -> developerDiagnostics.open(scroll);
                default -> { }
            }
        });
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

    private void pairButton(LinearLayout row, String title, int foreground, int background, int icon, Runnable click) {
        Button button = new Button(this);
        button.setText(title);
        styleButton(button, foreground, background);
        button.setCompoundDrawablePadding(ui.dp(5));
        button.setCompoundDrawablesRelative(ui.smallIcon(icon, foreground, 18), null, null, null);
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

    LinearLayout card(LinearLayout parent, String title) {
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

    TextView label(LinearLayout parent, String value) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(ink);
        label.setTextSize(14);
        parent.addView(label);
        return label;
    }

    Button action(LinearLayout parent, String title, Runnable task) {
        Button button = new Button(this);
        button.setText(title);
        styleButton(button, ui.info, tileColor);
        button.setOnClickListener(view -> task.run());
        parent.addView(button);
        return button;
    }

    LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }
}
