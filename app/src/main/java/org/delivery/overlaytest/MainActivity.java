package org.delivery.overlaytest;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int ACTIVE_MINT = 0xFF6EE7B7;
    private static final int BACKUP_SETTINGS = 4202, FONT_BLOCK_CONSENT = 4203;
    private Switch fontBlock;
    private TextView fontBlockStatus, menuTapStatus, quickMoveStatus, updateNoticeStatus;
    private android.widget.CompoundButton.OnCheckedChangeListener fontBlockListener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences settings;
    private TextView status;
    private TextView detail;
    private TextView failure;
    private Button setup;
    private DashboardUi ui;
    private TextView licenseStatus;
    private Button license;
    private Boolean licenseQuiet;
    private Button trialAction;
    private LinearLayout onlineSummary, greeting;
    private TextView greetingText, onlineStatus, onlineRemaining, onlineExpiry, onlineNumber;
    private Button refreshLicense, copyRenewal;
    private boolean trialPromptShown;
    private android.graphics.drawable.Drawable activeIcon;
    private Switch toggle;
    private Button accessibilityStatus;
    private Button notificationStatus;
    private Button recoveryStatusButton;
    private final java.util.List<FeatureBadge> featureBadges = new java.util.ArrayList<>();
    private record FeatureBadge(TextView label, java.util.function.IntSupplier active, int total) {}
    private boolean updating;
    private final GitHubUpdates githubUpdates = new GitHubUpdates(this);
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            updateState();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) getWindow().getDecorView().post(this::requestBatteryExemption);
        ui = new DashboardUi(this);
        PickupPhotoActivity.cleanStale(this);
        UpdateNotice.schedule(this);
        settings = AddonState.preferences(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.background);
        LinearLayout body = column();
        body.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(body);
        setContentView(scroll);

        LinearLayout hero = column();
        hero.setPadding(0, 0, 0, 0);

        body.addView(hero);
        ImageView brand = new ImageView(this);
        brand.setImageResource(R.drawable.ic_brand_badge);
        brand.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);
        hero.addView(heroRow);
        heroRow.addView(brand, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView title = label(getString(R.string.app_name), 22, ui.ink, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        LinearLayout heading = column();
        heading.setPadding(dp(12), 0, 0, 0);
        heading.addView(title);
        heading.addView(label(getString(R.string.app_name_en), 12, ui.muted, true));
        heroRow.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button help = new Button(this);
        help.setText("도움말");
        ui.action(help, ui.ink, android.graphics.Color.TRANSPARENT, false);
        help.setMaxWidth(dp(88));
        help.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("사용 방법")
                .setMessage("애드온을 켠 뒤 스마일 마스터에서 배송지를 선택하고 사진촬영/서명 카메라를 여세요. "
                        + "선택한 배송지의 주소가 카메라 상단에 표시됩니다.")
                .setNeutralButton("앱 정보", (dialog, which) -> showAppInfo())
                .setPositiveButton("닫기", null).show());
        heroRow.addView(help, new LinearLayout.LayoutParams(-2, -2));
        title.setOnLongClickListener(view -> {
            StringBuilder examples = new StringBuilder("실제 배송 정보 없이 확인하는 예시입니다.\n");
            for (CaptureIssue issue : CaptureIssue.values()) examples.append("\n• ").append(issue.message);
            new AlertDialog.Builder(this).setTitle("실패 안내 미리보기")
                    .setMessage(examples).setPositiveButton("닫기", null).show();
            return true;
        });

        addOnlineSummary(body);
        LinearLayout panel = column();
        panel.setPadding(dp(12), dp(4), dp(12), dp(8));
        panel.setBackground(ui.shape(DashboardUi.NAVY, 16, false));
        place(body, panel, 12);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(row);
        status = label("꺼짐", 18, DashboardUi.ON_NAVY, true);
        status.setCompoundDrawablePadding(dp(6));
        activeIcon = ui.icon(R.drawable.ui_check, ACTIVE_MINT);
        row.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = new Switch(this);
        toggle.setContentDescription(getString(R.string.app_name));
        int[][] stateColors = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(stateColors, new int[]{DashboardUi.GREEN, 0xFFBBC5CE}));
        toggle.setTrackTintList(new ColorStateList(stateColors, new int[]{0xFF286047, 0xFF536576}));
        row.addView(toggle, new LinearLayout.LayoutParams(-2, dp(48)));
        // The switch is the whole add-on, not only the camera address: say what it does.
        place(panel, label("스마일 마스터 사진·서명 카메라에 선택한 배송지 주소를 띄워요. "
                + "배송 현황, 집배달예정 스캔, 택배 접수 입력도 이 스위치가 켜져 있어야 작동해요.",
                13, 0xFFB7C4CF, false), 0);
        detail = label("", 15, DashboardUi.ON_NAVY, false);
        place(panel, detail, 1);
        failure = label("", 14, 0xFFFFBA68, true);
        place(panel, failure, 8);
        setup = new Button(this);
        setup.setAllCaps(false);
        ui.action(setup, Color.WHITE, 0xFF304656, false);
        setup.setOnClickListener(view -> {
            if (!accessibilityEnabled()) openAccessibility();
            else openNotifications();
        });
        place(panel, setup, 4);

        LinearLayout licenseRow = new LinearLayout(this);
        licenseRow.setGravity(Gravity.CENTER_VERTICAL);
        place(panel, licenseRow, 0);
        licenseStatus = label("", 13, DashboardUi.ON_NAVY, false);
        licenseStatus.setPadding(0, 0, dp(8), 0);
        licenseRow.addView(licenseStatus, new LinearLayout.LayoutParams(0, -2, 1));
        license = new Button(this);
        license.setAllCaps(false);
        license.setText("사용 코드 등록");
        license.setOnClickListener(view -> showActivation());
        licenseRow.addView(license, new LinearLayout.LayoutParams(-2, -2));
        trialAction = new Button(this);
        trialAction.setAllCaps(false);
        ui.action(trialAction,Color.WHITE,ui.accent,true);
        trialAction.setOnClickListener(view -> {
            if (mayStartTrial()) showTrial(false);
            else if (mayConvertOffline()) showOnlineConversion();
            else if (mayPreviewTrial()) showTrial(true);
        });
        place(panel,trialAction,4);

        LinearLayout management = section(body, "배송 관리");
        LinearLayout managementGrid = managementRow(management);
        managementAction(managementGrid, "주소 등록", R.drawable.ui_pin, ui.accent, getColor(R.color.dashboard_address_tile),
                () -> startActivity(new Intent(this, AddressAliasesActivity.class)));
        managementAction(managementGrid, "배송 메모", R.drawable.ui_note, ui.info, getColor(R.color.dashboard_memo_tile),
                () -> startActivity(new Intent(this, DeliveryMemosActivity.class)));
        managementAction(managementGrid, "오류 내역", R.drawable.ui_warning, ui.warning, getColor(R.color.dashboard_error_tile),
                this::showAddressErrors);
        LinearLayout progressGrid = managementRow(management);
        int status = getColor(R.color.dashboard_status), statusTile = getColor(R.color.dashboard_status_tile);
        managementAction(progressGrid, DeliveryProgressText.TITLE, R.drawable.ui_progress_gauge, status, statusTile,
                () -> startActivity(new Intent(this, DeliveryProgressActivity.class)));
        managementAction(progressGrid, "집하 현황", R.drawable.ui_activity_line, status, statusTile,
                () -> startActivity(new Intent(this, PickupTallyActivity.class)));
        managementAction(progressGrid, "착불 관리", R.drawable.ui_bookmark, ui.info, getColor(R.color.dashboard_memo_tile),
                () -> startActivity(new Intent(this, CodLedgerActivity.class)));
        LinearLayout pickupGrid = managementRow(management);
        managementAction(pickupGrid, "택배 접수", R.drawable.ui_box_add, ui.info, getColor(R.color.dashboard_memo_tile),
                () -> startActivity(new Intent(this, BatchPickupActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        managementAction(pickupGrid, "일상 점검", R.drawable.ui_vehicle_check, status, statusTile,
                () -> startActivity(new Intent(this, DailyInspectionActivity.class)));
        pickupGrid.addView(new View(this), managementCell(pickupGrid));

        LinearLayout features = section(body, "기능 설정");
        LinearLayout cameraOptions = collapsibleSection(features, "카메라와 주소 안내", "카메라 열기 · 동 확인 · 주소 음성",
                R.drawable.ui_camera, ui.accent, 3, () -> enabledCount(
                        settings.getBoolean(AddonState.AUTO_CAMERA, false),
                        settings.getBoolean(DeliveryService.DONG_WARNING_DIALOG, true),
                        settings.getBoolean(AddressSpeech.KEY, false)));
        LinearLayout options = cameraOptions;
        Switch autoCamera = new Switch(this);
        autoCamera.setText("주소 준비 후 카메라 열기");
        ui.toggle(autoCamera);
        autoCamera.setChecked(settings.getBoolean(AddonState.AUTO_CAMERA, false));
        autoCamera.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(AddonState.AUTO_CAMERA, checked).apply());
        place(options, autoCamera, 0);
        Button cameraGuide = new Button(this);
        cameraGuide.setText("주소 준비 후 카메라 열기 설명서");
        cameraGuide.setOnClickListener(view -> {
            var image = new android.widget.ImageView(this);
            image.setImageResource(R.drawable.auto_camera_guide);
            image.setAdjustViewBounds(true);
            image.setContentDescription("스마일 마스터 업무별 기능 설정에서 사진간소화는 일반, "
                    + "사진전송 카메라 자동 작동은 수동 작동으로 설정하고 확인을 누르세요. "
                    + "애드온 촬영 설정에서 주소 준비 후 카메라 열기를 켜세요.");
            var guideScroll = new android.widget.ScrollView(this);
            guideScroll.addView(image, new android.widget.ScrollView.LayoutParams(-1, -2));
            new AlertDialog.Builder(this).setTitle("카메라 열기 설정 설명서")
                    .setView(guideScroll).setPositiveButton("닫기", null).show();
        });
        ui.action(cameraGuide, ui.ink, ui.tonal, true);
        place(options, cameraGuide, 4);
        place(options, label("사용하려면 스마일 마스터의 자동 카메라 열기를 먼저 끄세요.", 13, ui.muted, false), 2);
        addPostalAddressSetting(options, "촬영 주소 표기", PostalAddressDisplay.CAMERA,
                PostalAddressDisplay.ORIGINAL, PostalAddressDisplay.PARCEL, PostalAddressDisplay.ROAD);
        place(options, label("집배달예정 스캔에서 선택한 지역 주소 DB를 사용합니다. 조회되지 않으면 기존 주소를 표시합니다.",
                13, ui.muted, false), 2);

        divider(features);
        options = collapsibleSection(features, "집배달예정 스캔", "스캔 주소 · 수량 음성 · 지역 DB",
                R.drawable.ui_scan, ui.info, 2, () -> enabledCount(
                        settings.getBoolean(ScanList.ENABLED, false),
                        settings.getBoolean(AddressSpeech.SCAN_COUNT_KEY, false)));
        Switch scanAddress = new Switch(this);
        scanAddress.setText("집배달예정 스캔 주소 배너");
        ui.toggle(scanAddress);
        scanAddress.setChecked(settings.getBoolean(ScanList.ENABLED, false));
        scanAddress.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(ScanList.ENABLED, checked).apply());
        place(options, scanAddress, 4);
        addPostalAddressSetting(options, "스캔 주소 표기", PostalAddressDisplay.SCAN,
                PostalAddressDisplay.BOTH, PostalAddressDisplay.PARCEL, PostalAddressDisplay.ROAD);
        Switch scanCountSpeech = new Switch(this);
        scanCountSpeech.setText("스캔 수량 읽어주기");
        ui.toggle(scanCountSpeech);
        scanCountSpeech.setChecked(settings.getBoolean(AddressSpeech.SCAN_COUNT_KEY, false));
        scanCountSpeech.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(AddressSpeech.SCAN_COUNT_KEY, checked).apply());
        place(options, scanCountSpeech, 2);
        Button addressRegion = new Button(this);
        ui.choice(addressRegion);
        ui.setChoice(addressRegion, "스캔 주소 DB", "지역 선택");
        addressRegion.setOnClickListener(view -> {
            int selectedRegion = settings.getInt(OfflineAddressDb.REGION, -1);
            new AlertDialog.Builder(this).setTitle("주소 DB 지역 선택")
                    .setSingleChoiceItems(OfflineAddressDb.NAMES, selectedRegion, (dialog, region) -> {
                        dialog.dismiss();
                        if (OfflineAddressDb.ready(this, region)) {
                            useScanRegion(region, scanAddress, addressRegion);
                            return;
                        }
                        new AlertDialog.Builder(this).setTitle(OfflineAddressDb.NAMES[region] + " 주소 DB")
                                .setMessage("지역 주소 DB를 한 번 내려받으면 오프라인으로 조회할 수 있습니다.")
                                .setNegativeButton("취소", null)
                                .setPositiveButton("다운로드", (confirm, button) ->
                                        downloadScanRegion(region, scanAddress, addressRegion)).show();
                    }).setNegativeButton("닫기", null).show();
        });
        int selectedRegion = settings.getInt(OfflineAddressDb.REGION, -1);
        if (OfflineAddressDb.ready(this, selectedRegion)) {
            ui.setChoice(addressRegion, "스캔 주소 DB", OfflineAddressDb.NAMES[selectedRegion]);
        }
        place(options, addressRegion, 2);

        options = cameraOptions;
        Switch dongWarning = new Switch(this);
        dongWarning.setText("배송지 동 경고 확인창");
        ui.toggle(dongWarning);
        dongWarning.setChecked(settings.getBoolean(DeliveryService.DONG_WARNING_DIALOG, true));
        dongWarning.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(DeliveryService.DONG_WARNING_DIALOG, checked).apply());
        place(options, dongWarning, 4);
        place(options, label("직전 배송지와 동이 다르거나, 함께 선택한 배송지에 여러 동이 섞일 때 적용됩니다. "
                + "끄면 배너 상단에 빨간 경고가 표시됩니다.", 13, ui.muted, false), 2);

        Switch readAddress = new Switch(this);
        readAddress.setText("등록된 주소 읽어주기");
        ui.toggle(readAddress);
        readAddress.setChecked(settings.getBoolean(AddressSpeech.KEY, false));
        readAddress.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(AddressSpeech.KEY, checked).apply());
        place(options, readAddress, 4);
        place(options, label("기본 음성 엔진으로 동·호수만 읽습니다. 음성 엔진 설정에 따라 인터넷을 사용할 수 있습니다.", 13, ui.muted, false), 2);

        voiceEngineHelp = new Button(this);
        voiceEngineHelp.setText("음성 엔진 안내 · 연결 실패(-1)");
        voiceEngineHelp.setVisibility(AddressSpeech.needsEngineHelp(this)
                ? android.view.View.VISIBLE : android.view.View.GONE);
        voiceEngineHelp.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("음성 엔진 연결 실패(-1)")
                .setMessage("Google의 Speech Recognition & Synthesis를 설치하거나 업데이트해 보세요. "
                        + "설치 후에도 연결되지 않으면 휴대전화 설정의 글자 읽어주기에서 "
                        + "기본 엔진을 Google로 바꾸고 다시 시도하세요.")
                .setNegativeButton("닫기", null)
                .setPositiveButton("Play 스토어 열기", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                                "https://play.google.com/store/apps/details?id=com.google.android.tts")));
                    } catch (android.content.ActivityNotFoundException unavailable) {
                        Toast.makeText(this, "Play 스토어에서 Speech Recognition & Synthesis를 검색하세요.",
                                Toast.LENGTH_LONG).show();
                    }
                }).show());
        ui.action(voiceEngineHelp, ui.ink, ui.tonal, true);
        place(options, voiceEngineHelp, 4);

        divider(features);
        options = collapsibleSection(features, "스마일 마스터 빠르게", "바로가기 버튼 · 구글 글꼴 차단 · 두 번 누름 방지",
                R.drawable.ui_fresh, ui.info, 3, () -> enabledCount(settings.getBoolean(QuickMoveController.ENABLED, false),
                        settings.getBoolean(FontBlockVpnService.ENABLED, false),
                        settings.getBoolean(MenuTapGuard.ENABLED, true)));
        Switch quickMove = new Switch(this);
        quickMove.setText("배송·집하 바로가기 버튼");
        ui.toggle(quickMove);
        quickMove.setChecked(settings.getBoolean(QuickMoveController.ENABLED, false));
        quickMove.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(QuickMoveController.ENABLED, checked).apply());
        place(options, quickMove, 4);
        quickMoveStatus = label(QuickMoveController.status(settings), 13, ui.muted, false);
        place(options, quickMoveStatus, 2);
        place(options, label("배달완료·집하완료 화면 오른쪽 끝에 작은 화살표가 떠요. 누르면 집하 또는 배송 버튼이 나오고, 그 버튼을 누르면 "
                + "메인을 거쳐 대신 이동해요. 화살표는 위아래로 끌어 옮길 수 있어요.", 13, ui.muted, false), 2);
        place(options, label("전송 버튼은 누르지 않아요. 전송 안 한 스캔이 있어 \"이동 하시겠습니까?\"가 뜨면 예를 대신 누르고, "
                + "스캔이 남아 있다고 알려 줘요.", 13, ui.muted, false), 2);
        if (CardRowLog.available()) {
            Button rowLog = new Button(this);
            rowLog.setText("시험용 · 카드 줄 기록 복사");
            rowLog.setOnClickListener(v -> {
                String rows = CardRowLog.text(settings);
                if (rows.isEmpty()) {
                    Toast.makeText(this, "아직 기록이 없어요. 배달완료나 지도를 열면 기록돼요.", Toast.LENGTH_LONG).show();
                    return;
                }
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                        android.content.ClipData.newPlainText("카드 줄 기록", BuildConfig.VERSION_NAME + " · "
                                + BuildConfig.SOURCE_COMMIT.substring(0, Math.min(7, BuildConfig.SOURCE_COMMIT.length()))
                                + "\n" + rows));
                Toast.makeText(this, "기록을 복사했어요.", Toast.LENGTH_SHORT).show();
            });
            ui.action(rowLog, ui.ink, ui.tonal, true);
            place(options, rowLog, 4);
        }
        fontBlock = new Switch(this);
        fontBlock.setText("구글 글꼴 차단");
        ui.toggle(fontBlock);
        fontBlock.setChecked(settings.getBoolean(FontBlockVpnService.ENABLED, false));
        fontBlockListener = (button, checked) -> {
            if (checked) confirmFontBlock();
            else {
                settings.edit().putBoolean(FontBlockVpnService.ENABLED, false).apply();
                FontBlockVpnService.stop(this);
            }
        };
        fontBlock.setOnCheckedChangeListener(fontBlockListener);
        place(options, fontBlock, 4);
        fontBlockStatus = label(FontBlockVpnService.status(), 13, ui.muted, false);
        place(options, fontBlockStatus, 2);
        place(options, label("인터넷이 느릴 때 스마일 마스터 사진촬영·서명 화면이 늦게 뜨는 원인인 구글 글꼴 내려받기를 막아요. "
                + "스마일 마스터에만 적용되고, 다른 앱의 인터넷은 그대로예요.", 13, ui.muted, false), 2);
        place(options, label("휴대폰 위에 VPN 표시가 떠요. Tailscale 같은 다른 VPN과는 함께 쓸 수 없어요.", 13, ui.muted, false), 2);
        Switch menuTap = new Switch(this);
        menuTap.setText("메인 메뉴 두 번 누름 방지");
        ui.toggle(menuTap);
        menuTap.setChecked(settings.getBoolean(MenuTapGuard.ENABLED, true));
        menuTap.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(MenuTapGuard.ENABLED, checked).apply());
        place(options, menuTap, 4);
        menuTapStatus = label(MenuTapGuard.status(), 13, ui.muted, false);
        place(options, menuTapStatus, 2);
        place(options, label("스마일 마스터 메인에서 배달완료·집하완료 같은 메뉴를 누르면, 새 화면이 열릴 때까지(최대 2초) "
                + "다음 터치를 막아요. 같은 화면이 두 번 열려 로딩이 멈추는 것을 막아 줘요.", 13, ui.muted, false), 2);

        divider(features);
        options = collapsibleSection(features, "주소 사진 저장", "사진 저장 · 확인 버튼 · 개인정보",
                R.drawable.ui_photo, ui.warning, 1, () -> enabledCount(
                        Build.VERSION.SDK_INT >= 34 && settings.getBoolean(AddressPhoto.KEY, false)));
        Switch savePhoto = new Switch(this);
        savePhoto.setText("주소 사진 저장");
        ui.toggle(savePhoto);
        savePhoto.setChecked(settings.getBoolean(AddressPhoto.KEY, false));
        savePhoto.setEnabled(Build.VERSION.SDK_INT >= 34);
        savePhoto.setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(AddressPhoto.KEY, checked).apply());
        place(options, savePhoto, 4);
        place(options, label(Build.VERSION.SDK_INT >= 34
                ? "촬영 확인 화면에서 확인을 누르면 주소 사진을 저장하고 진행합니다."
                : "주소 사진 저장은 Android 14 이상에서 사용할 수 있습니다.", 13, ui.muted, false), 2);
        Button privacy = new Button(this);
        privacy.setText("개인정보 안내");
        privacy.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("개인정보 안내")
                .setMessage("오배송을 방지하고 미수령 문의에 대응하기 위해 배송 사진에 배송지 주소를 표시합니다. "
                        + "삼성 카메라의 날짜·시간 워터마크를 켜면 저장된 사진에서 촬영 시각도 확인할 수 있습니다.\n\n"
                        + "고객 성명과 전화번호는 앱이 사진에 추가하지 않습니다.\n\n"
                        + "주소 사진 저장 기능은 배송지 주소와 사진을 기사님 휴대폰 안에서만 처리합니다. "
                        + "이 기능에서 주소와 사진을 외부로 전송하거나 제3자에게 제공하지 않습니다.")
                .setPositiveButton("닫기", null).show());
        ui.action(privacy, ui.ink, ui.tonal, true);
        place(options, privacy, 4);

        Button cameraCoordinates = new Button(this);
        coordinateButton = cameraCoordinates;
        ui.choice(cameraCoordinates);
        refreshCoordinateLabel();
        cameraCoordinates.setOnClickListener(view -> {
            int x = settings.getInt(AddressPhoto.CONFIRM_X, -1);
            int y = settings.getInt(AddressPhoto.CONFIRM_Y, -1);
            new AlertDialog.Builder(this)
                    .setTitle("확인 버튼 좌표")
                    .setMessage(x < 0 || y < 0 ? "등록된 좌표가 없습니다." : "X " + x + " px    Y " + y + " px")
                    .setPositiveButton("닫기", null)
                    .setNeutralButton("초기화", (dialog, which) -> {
                        settings.edit().remove(AddressPhoto.CONFIRM_X).remove(AddressPhoto.CONFIRM_Y).apply();
                        refreshCoordinateLabel();
                    })
                    .show();
        });
        place(options, cameraCoordinates, 4);
        Button confirmDelay = new Button(this);
        ui.choice(confirmDelay);
        setConfirmDelayLabel(confirmDelay);
        confirmDelay.setOnClickListener(view -> {
            var input = new android.widget.EditText(this);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            input.setText(Integer.toString(settings.getInt(AddressPhoto.CONFIRM_DELAY,
                    AddressPhoto.DEFAULT_CONFIRM_DELAY_MS)));
            input.selectAll();
            var dialog = new AlertDialog.Builder(this)
                    .setTitle("자동 확인 대기 시간")
                    .setMessage("사진 저장 후 좌표를 누르기까지 기다리는 시간입니다. 0~3000 ms")
                    .setView(ui.dialogField(input))
                    .setNegativeButton("취소", null)
                    .setNeutralButton("기본값", (box, which) -> {
                        settings.edit().remove(AddressPhoto.CONFIRM_DELAY).apply();
                        setConfirmDelayLabel(confirmDelay);
                    })
                    .setPositiveButton("저장", null)
                    .create();
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
                String value = input.getText().toString().trim();
                if (!value.matches("[0-9]{1,4}") || Integer.parseInt(value) > AddressPhoto.MAX_CONFIRM_DELAY_MS) {
                    input.setError("0~3000 사이의 숫자를 입력하세요.");
                    return;
                }
                settings.edit().putInt(AddressPhoto.CONFIRM_DELAY, Integer.parseInt(value)).apply();
                setConfirmDelayLabel(confirmDelay);
                dialog.dismiss();
            });
        });
        place(options, confirmDelay, 4);

        addManagementAndSupport(body);
        addStatusFooter(body);

        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (updating) return;
            settings.edit().putBoolean(AddonState.ENABLED, checked).apply();
            ServiceRecovery.preferenceChanged(this);
            if (checked && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 11);
            } else if (checked && !accessibilityEnabled()) {
                openAccessibility();
            }
            updateState();
        });
    }


    private void showAppInfo() {
        String source = BuildConfig.SOURCE_COMMIT.matches("[0-9a-f]{40}")
                ? BuildConfig.SOURCE_COMMIT.substring(0, 12) : "미확인";
        String heading = getString(R.string.app_name_en) + "\n" + getString(R.string.app_description)
                + "\n\n" + getString(R.string.app_unofficial) + "\n\n버전 " + BuildConfig.VERSION_NAME
                + " (" + BuildConfig.VERSION_CODE + ")"
                + "\n빌드 " + BuildConfig.BUILD_TIME_UTC.replace("T", " ").replace("Z", " UTC")
                + "\n소스 커밋 " + source;
        var builder = new AlertDialog.Builder(this).setTitle(R.string.app_name).setIcon(R.drawable.ic_brand_badge)
                .setMessage(heading + "\n\n" + PickupRuleStore.buildInfo())
                .setPositiveButton("닫기", null);
        if (PickupCompletionProbe.ENABLED) builder.setNeutralButton("집하 진단 복사", (box, which) -> copyPickupProbe());
        var info = builder.create();
        Runnable refresh = () -> info.setMessage(heading + "\n\n" + PickupRuleStore.buildInfo());
        info.setOnDismissListener(dialog -> PickupRuleStore.unobserve(refresh));
        PickupRuleStore.observe(refresh);
        info.show();
    }

    private void copyPickupProbe() {
        var clip = android.content.ClipData.newPlainText("집하 화면 진단", PickupCompletionProbe.report());
        var metadata = new android.os.PersistableBundle();
        metadata.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(metadata);
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
        Toast.makeText(this, "집하 화면 진단을 복사했어요.", Toast.LENGTH_SHORT).show();
    }

    private void addManagementAndSupport(LinearLayout body) {
        LinearLayout card = section(body, "시스템 관리 및 지원");
        LinearLayout row = compactRow(card);
        menuAction(row, "자동 복구", R.drawable.ui_autorenew, 0xFF15803D, 0xFFDCFCE7,
                this::showRecoverySettings);
        menuAction(row, "백업·복원", R.drawable.ui_database_restore, 0xFF2563EB, 0xFFEAF1FF, () ->
                startActivityForResult(new Intent(this, BackupActivity.class), BACKUP_SETTINGS));
        menuAction(row, "카톡 문의", R.drawable.ui_chat, 0xFF735619, 0xFFFFF5CD, () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open.kakao.com/o/squw9MYi")));
            } catch (android.content.ActivityNotFoundException unavailable) {
                Toast.makeText(this, "오픈채팅 링크를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
            }
        });
        menuAction(row, "배너 끄기", R.drawable.ui_eye_off, 0xFF475569, 0xFFF0F2F5, () -> {
            DeliveryService service = DeliveryService.current;
            if (service != null) {
                service.dismissAllBanners();
                Toast.makeText(this, "현재 배너를 닫았습니다.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "애드온 서비스가 연결되어 있지 않습니다.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private LinearLayout compactRow(LinearLayout parent) {
        HorizontalScrollView viewport = new HorizontalScrollView(this);
        viewport.setFillViewport(true);
        viewport.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setMeasureWithLargestChildEnabled(true);
        viewport.addView(row, new HorizontalScrollView.LayoutParams(-2, -2));
        place(parent, viewport, 0);
        return row;
    }

    static final String OPEN_CHAT = "https://open.kakao.com/o/g00lgNYi";

    private LinearLayout managementRow(LinearLayout parent) {
        var row = new LinearLayout(this);
        row.setBaselineAligned(false);
        place(parent, row, 8);
        return row;
    }

    private LinearLayout.LayoutParams managementCell(LinearLayout row) {
        var params = new LinearLayout.LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) params.setMarginStart(dp(6));
        return params;
    }

    private void managementAction(LinearLayout row, String title, int icon, int tint, int fill, Runnable action) {
        var button = new Button(this);
        ui.action(button, ui.ink, Color.TRANSPARENT, false);
        button.setText(title);
        button.setTextSize(14);
        button.setMinHeight(dp(64));
        button.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        button.setPadding(dp(3), dp(8), dp(3), dp(6));
        button.setOnClickListener(view -> action.run());
        setMenuIcon(button, icon, tint, fill);
        row.addView(button, managementCell(row));
    }

    private Button compactAction(LinearLayout row, int textSize, Runnable action) {
        Button button = new Button(this);
        ui.action(button, ui.ink, Color.TRANSPARENT, false);
        button.setTextSize(textSize);
        button.setSingleLine(true);
        button.setMinWidth(dp(48));
        button.setMinimumWidth(dp(48));
        button.setPadding(dp(4), dp(2), dp(4), dp(2));
        button.setIncludeFontPadding(false);
        button.setGravity(Gravity.CENTER);
        button.setOnClickListener(view -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(-2, -2, 1));
        return button;
    }

    private void menuAction(LinearLayout row, String title, int icon, int tint, int fill, Runnable action) {
        Button button = compactAction(row, 14, action);
        button.setText(title);
        setMenuIcon(button, icon, tint, fill);
    }

    private void setMenuIcon(Button button, int icon, int tint, int fill) {
        var badge = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {
                ui.shape(fill, 11, false), ui.icon(icon, tint)
        });
        badge.setLayerInset(1, dp(7), dp(7), dp(7), dp(7));
        badge.setBounds(0, 0, dp(34), dp(34));
        button.setCompoundDrawablePadding(dp(4));
        button.setCompoundDrawablesRelative(null, badge, null, null);
    }

    private void addPostalAddressSetting(LinearLayout options, String title, String key,
                                         PostalAddressDisplay... modes) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        ui.choice(button);
        var saved = PostalAddressDisplay.read(settings.getString(key, ""), modes[0]);
        ui.setChoice(button, title, saved.label);
        button.setOnClickListener(view -> {
            CharSequence[] labels = new CharSequence[modes.length];
            var selected = PostalAddressDisplay.read(settings.getString(key, ""), modes[0]);
            int checked = 0;
            for (int index = 0; index < modes.length; index++) {
                labels[index] = modes[index].label;
                if (modes[index] == selected) checked = index;
            }
            new AlertDialog.Builder(this).setTitle(title)
                    .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                        var mode = modes[which];
                        settings.edit().putString(key, mode.name()).apply();
                        ui.setChoice(button, title, mode.label);
                        dialog.dismiss();
                    }).setNegativeButton("닫기", null).show();
        });
        place(options, button, 4);
    }

    private void useScanRegion(int region, Switch scanAddress, Button addressRegion) {
        settings.edit().putInt(OfflineAddressDb.REGION, region).putBoolean(ScanList.ENABLED, true).apply();
        scanAddress.setChecked(true);
        ui.setChoice(addressRegion, "스캔 주소 DB", OfflineAddressDb.NAMES[region]);
    }

    private void downloadScanRegion(int region, Switch scanAddress, Button addressRegion) {
        addressRegion.setEnabled(false);
        CharSequence previous = addressRegion.getText();
        ui.setChoice(addressRegion, "스캔 주소 DB", "다운로드 중…");
        new Thread(() -> {
            boolean installed;
            try {
                OfflineAddressDb.download(getApplicationContext(), region);
                installed = true;
            } catch (java.io.IOException | RuntimeException error) {
                installed = false;
            }
            boolean success = installed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                addressRegion.setEnabled(true);
                if (success) useScanRegion(region, scanAddress, addressRegion);
                else {
                    addressRegion.setText(previous);
                    android.widget.Toast.makeText(this, "주소 DB를 받지 못했습니다. 연결과 저장공간을 확인해 주세요.",
                            android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }, "offline-address-download").start();
    }

    private void showAddressErrors() {
        startActivity(new Intent(this, AddressErrorsActivity.class));
    }

    private boolean mayStartTrial() {
        return TrialAccess.configured() && !TrialAccess.selected(this)
                && !OnlineLicense.selected(this) && !settings.contains(Activation.CODE);
    }

    private boolean mayPreviewTrial() {
        return "parser-staging".equals(BuildConfig.PARSER_RULES_REF)
                && !mayStartTrial() && !(TrialAccess.configured() && TrialAccess.selected(this));
    }

    private boolean mayConvertOffline() {
        return TrialAccess.configured() && !TrialAccess.selected(this) && !OnlineLicense.selected(this)
                && Activation.offlineExpiry(this)>Activation.now(this);
    }

    private void showOnlineConversion() {
        if (!mayConvertOffline()) return;
        var name = new android.widget.EditText(this);
        name.setSingleLine();
        name.setHint("이름 또는 별명");
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        var assigned = new android.widget.CheckBox(this);
        assigned.setText("관리자가 미리 지정한 기간 사용");
        var content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24),dp(10),dp(24),0);
        content.addView(name);
        content.addView(assigned);
        var dialog = new AlertDialog.Builder(this).setTitle("온라인 이용권으로 전환")
                .setMessage("서버에서 이 기기의 기존 이용 기간을 확인합니다. 관리자 지정 기간을 사용하려면 먼저 관리자가 이 기기를 등록해야 합니다. 온라인 인증에 성공하면 이 기기의 오프라인 인증만 제거됩니다.")
                .setView(content).setNegativeButton("취소",null)
                .setPositiveButton("전환",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String alias = name.getText().toString().strip();
            if (alias.isEmpty()) { name.setError("이름 또는 별명을 입력해 주세요."); return; }
            view.setEnabled(false);
            name.setEnabled(false);
            assigned.setEnabled(false);
            dialog.setCancelable(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            TrialAccess.migrate(this,alias,assigned.isChecked(),error -> {
                if (isDestroyed() || isFinishing() || !dialog.isShowing()) return;
                if (error == null) {
                    dialog.dismiss();
                    updateState();
                    Toast.makeText(this,"온라인 이용권으로 전환했어요.",Toast.LENGTH_SHORT).show();
                } else {
                    view.setEnabled(true);
                    name.setEnabled(true);
                    assigned.setEnabled(true);
                    dialog.setCancelable(true);
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                    name.setError(error);
                }
            });
        });
    }

    private void showTrial(boolean preview) {
        trialPromptShown = true;
        var alias = new android.widget.EditText(this);
        alias.setSingleLine(true);
        alias.setHint(preview ? "테스트 별명" : "이름 또는 별명");
        alias.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        var dialog = new AlertDialog.Builder(this).setTitle(preview ? "무료 체험 5일 · 미리보기" : "무료 체험 5일")
                .setMessage(preview ? "별명을 입력하면 체험 시작 화면을 볼 수 있어요. 현재 이용 기간은 그대로 유지됩니다."
                        : "이름 또는 별명만 입력하면 바로 시작할 수 있어요.")
                .setView(ui.dialogField(alias)).setNegativeButton("나중에",null)
                .setNeutralButton("사용 코드 등록",(window,which) -> showActivation())
                .setPositiveButton("5일 무료 체험 시작",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = alias.getText().toString().strip();
            if (name.isEmpty()) { alias.setError("이름 또는 별명을 입력해 주세요."); return; }
            if (preview) {
                dialog.dismiss();
                long sampleExpiry = System.currentTimeMillis()+5*org.delivery.license.LicenseCode.DAY_MS;
                var format = java.text.DateFormat.getDateTimeInstance(
                        java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT);
                new AlertDialog.Builder(this).setTitle("체험 시작 · 미리보기")
                        .setMessage(name + " 님\n남은 기간 5일\n만료 " + format.format(new java.util.Date(sampleExpiry)))
                        .setPositiveButton("닫기",null).show();
                return;
            }
            view.setEnabled(false);
            TrialAccess.start(this,name,error -> {
                if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                view.setEnabled(true);
                if (error != null) { alias.setError(error); return; }
                dialog.dismiss();
                updateState();
            });
        });
    }

    private void addOnlineSummary(LinearLayout body) {
        onlineSummary = column();
        onlineSummary.setPadding(dp(12),dp(10),dp(12),dp(10));
        onlineSummary.setBackground(ui.shape(ui.surface,16,true));
        onlineSummary.setVisibility(View.GONE);
        place(body,onlineSummary,10);
        greeting = column();
        onlineSummary.addView(greeting);
        greetingText = label("",18,ui.ink,true);
        if (Build.VERSION.SDK_INT >= 28) greetingText.setAccessibilityHeading(true);
        greeting.addView(greetingText);
        place(greeting,label("오늘도 안전배송, 화이팅입니다.",13,ui.muted,false),2);

        boolean stack = getResources().getConfiguration().screenWidthDp < 360
                || getResources().getConfiguration().fontScale > 1.25f;
        // Status and expiry share the first line; the days left sit beside 연장 요청 정보 복사, which
        // stands above 이용 기간 갱신; 카카오톡 오픈채팅 takes the last row's left half.
        onlineStatus = label("",13,ui.muted,true);
        onlineExpiry = label("",13,ui.muted,false);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setBaselineAligned(false);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        statusRow.addView(onlineStatus,stack ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1));
        statusRow.addView(onlineExpiry,new LinearLayout.LayoutParams(stack ? -1 : -2,-2));
        if (!stack) onlineExpiry.setPadding(dp(8),0,0,0);
        place(onlineSummary,statusRow,8);

        onlineRemaining = label("",22,ui.accent,true);
        onlineNumber = label("",13,ui.ink,false);
        LinearLayout middle = new LinearLayout(this);
        middle.setBaselineAligned(false);
        middle.setGravity(Gravity.CENTER_VERTICAL);
        middle.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        LinearLayout left = column();
        left.addView(onlineRemaining);
        place(left,onlineNumber,2);
        var leftLayout = stack ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1);
        if (!stack) leftLayout.setMarginEnd(dp(6));
        middle.addView(left,leftLayout);
        copyRenewal = new Button(this);
        copyRenewal.setText("연장 요청 정보 복사");
        ui.action(copyRenewal,ui.ink,ui.surface,true);
        copyRenewal.setOnClickListener(view -> copyRenewalInformation());
        var copyLayout = stack ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1);
        if (stack) copyLayout.topMargin = dp(4);
        middle.addView(copyRenewal,copyLayout);
        place(onlineSummary,middle,4);

        LinearLayout actions = new LinearLayout(this);
        actions.setBaselineAligned(false);
        actions.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        place(onlineSummary,actions,6);
        Button chat = new Button(this);
        chat.setText("카카오톡 오픈채팅");
        ui.action(chat,0xFF3C1E1E,0xFFFEE500,true);
        chat.setContentDescription("카카오톡 오픈채팅방 입장");
        chat.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(OPEN_CHAT)));
            } catch (android.content.ActivityNotFoundException none) {
                Toast.makeText(this, "링크를 열 앱이 없어요.", Toast.LENGTH_SHORT).show();
            }
        });
        var chatLayout = stack ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1);
        if (stack) chatLayout.bottomMargin = dp(4);
        else chatLayout.setMarginEnd(dp(6));
        actions.addView(chat,chatLayout);
        refreshLicense = new Button(this);
        refreshLicense.setText("이용 기간 갱신");
        ui.action(refreshLicense,ui.info,ui.surface,true);
        refreshLicense.setOnClickListener(this::refreshLicense);
        actions.addView(refreshLicense,stack ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1));
    }

    private void copyRenewalInformation() {
        var profile = TrialAccess.profile(this);
        if (profile == null) return;
        var clip = android.content.ClipData.newPlainText("이용 기간 연장 요청",
                "SM비서 이용 기간 연장 부탁드립니다.\n등록 이름: "+profile.name()+"\n사용자 번호: "+profile.number());
        if (Build.VERSION.SDK_INT >= 33) {
            var extras = new android.os.PersistableBundle();
            extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true);
            clip.getDescription().setExtras(extras);
        }
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
        Toast.makeText(this,"연장 요청 정보가 복사되었습니다.",Toast.LENGTH_SHORT).show();
    }

    private void refreshLicense(View view) {
        view.setEnabled(false);
        java.util.function.Consumer<String> result = error -> {
            if (isFinishing() || isDestroyed()) return;
            view.setEnabled(true);
            updateState();
            Toast.makeText(this,error == null ? "이용 기간을 갱신했어요." : error,Toast.LENGTH_SHORT).show();
        };
        if (TrialAccess.configured() && TrialAccess.selected(this)) TrialAccess.renew(this,result);
        else if (OnlineLicense.selected(this)) OnlineLicense.renew(this,result);
        else result.accept("갱신할 온라인 이용권을 확인해 주세요.");
    }

    private void updateOnlineSummary(boolean online,boolean supabase,boolean licensed,long expiry,long remaining) {
        onlineSummary.setVisibility(online ? View.VISIBLE : View.GONE);
        if (!online) return;
        var profile = supabase ? TrialAccess.profile(this) : null;
        greeting.setVisibility(profile != null ? View.VISIBLE : View.GONE);
        copyRenewal.setVisibility(profile != null ? View.VISIBLE : View.GONE);
        refreshLicense.setVisibility(!supabase || TrialAccess.configured() ? View.VISIBLE : View.GONE);
        if (profile != null) setTextIfChanged(greetingText,profile.name()+"님, 어서 오세요!");
        setTextIfChanged(onlineNumber,profile != null ? "사용자 번호 "+profile.number()
                : supabase ? "사용자 번호 확인 대기" : "");
        onlineNumber.setVisibility(supabase ? View.VISIBLE : View.GONE);
        setTextIfChanged(onlineStatus,(supabase ? "온라인 이용권" : "온라인 사용 코드")+" · "
                +(licensed ? "정상 이용 중" : supabase ? TrialAccess.status(this) : OnlineLicense.status(this)));
        onlineStatus.setTextColor(licensed ? ui.ink : ui.warning);
        long day = org.delivery.license.LicenseCode.DAY_MS;
        long days = remaining / day + (remaining % day == 0 ? 0 : 1);
        setTextIfChanged(onlineRemaining,expiry <= 0 ? "이용 기간 확인 대기"
                : remaining <= 0 ? "0일 남음" : remaining < day ? "1일 미만 남음" : days+"일 남음");
        onlineExpiry.setVisibility(expiry > 0 ? View.VISIBLE : View.GONE);
        if (expiry > 0) setTextIfChanged(onlineExpiry,"만료 "+java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT).format(new java.util.Date(expiry)));
    }

    private static void setTextIfChanged(TextView view,String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private void showActivation() {
        String device = Activation.device(this);
        android.widget.EditText code = new android.widget.EditText(this);
        code.setSingleLine(true);
        code.setHint("사용 코드 또는 카톡 답장 붙여넣기");
        String mode = TrialAccess.selected(this) || OnlineLicense.selected(this) ? "온라인 이용권"
                : settings.contains(Activation.CODE) ? "오프라인 코드" : "등록 전";
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("이용권 관리")
                .setMessage("현재 인증 · "+mode+"\n\n기기 등록번호\n" + (device.isEmpty() ? "등록번호를 읽을 수 없습니다." : device))
                .setView(ui.dialogField(code)).setNegativeButton("닫기", null).setPositiveButton("등록", null)
                .setNeutralButton("기기번호 복사", (window, which) -> {
                    if (device.isEmpty()) return;
                    getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                            android.content.ClipData.newPlainText("기기 등록번호", device));
                }).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String token = OnlineLicense.token(code.getText().toString());
            if (token != null) {
                if (!OnlineLicense.configured()) {
                    code.setError("이 APK에 온라인 발급 서버 주소가 설정되지 않았습니다.");
                    return;
                }
                view.setEnabled(false);
                OnlineLicense.register(this,token,error -> {
                    if (isDestroyed() || isFinishing() || !dialog.isShowing()) return;
                    view.setEnabled(true);
                    if (error != null) { code.setError(error); return; }
                    updateState();
                    dialog.dismiss();
                });
                return;
            }
            if (!Activation.register(this, code.getText().toString())) {
                code.setError("이 기기의 유효한 코드인지 또는 기존 코드보다 만료일이 이른지 확인해 주세요.");
                return;
            }
            updateState();
            dialog.dismiss();
        });
    }

    /**
     * While an online license is active the home card above already shows it, so registering a code
     * stays available as a quiet text link instead of a prominent outlined button.
     */
    private void styleLicenseButton(boolean quiet) {
        if (licenseQuiet != null && licenseQuiet == quiet) return;
        licenseQuiet = quiet;
        if (quiet) {
            ui.action(license, 0xFFB7C4CF, DashboardUi.NAVY, false);
            license.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), null, ui.shape(Color.WHITE, 12, false)));
            license.setElevation(0);
            license.setTextSize(13);
            license.setText("사용 코드 등록");
            license.setMaxWidth(dp(176));
        } else {
            ui.action(license, Color.WHITE, DashboardUi.NAVY, false);
            license.setTextSize(14);
            license.setText("사용 코드 등록");
            license.setMaxWidth(dp(144));
            var outline = ui.shape(DashboardUi.NAVY, 16, false);
            outline.setStroke(dp(1), 0xFF8596A4);
            license.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), outline, null));
        }
    }

    private void updateState() {
        boolean licensed = Activation.active(this);
        long expiry = Activation.expiry(this);
        long remaining = expiry - Activation.now(this);
        boolean trial = TrialAccess.selected(this);
        boolean onlineCode = trial || OnlineLicense.selected(this);
        boolean convertOffline = mayConvertOffline();
        boolean previewTrial = !convertOffline && mayPreviewTrial();
        trialAction.setVisibility(mayStartTrial() || convertOffline || previewTrial ? View.VISIBLE : View.GONE);
        trialAction.setText(convertOffline ? "온라인 이용권으로 전환" : previewTrial ? "5일 체험 미리보기"
                : "5일 무료 체험");
        updateOnlineSummary(onlineCode,trial,licensed,expiry,remaining);
        String licenseText = onlineCode ? "" : expiry == 0 ? "사용 코드 등록 필요" : "오프라인 코드 · 사용 기간 만료";
        if (licensed && !onlineCode) {
            long day = org.delivery.license.LicenseCode.DAY_MS;
            long days = remaining / day + (remaining % day == 0 ? 0 : 1);
            var format = java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
            licenseText = (remaining < day ? "남은 기간 1일 미만" : "남은 기간 " + days + "일")
                    + "\n오프라인 코드 · 만료 " + format.format(new java.util.Date(expiry));
        }
        styleLicenseButton(licensed && onlineCode);
        refreshCoordinateLabel();
        if (!licenseText.contentEquals(licenseStatus.getText())) {
            android.text.SpannableString styled = new android.text.SpannableString(licenseText);
            if (licensed && !onlineCode) {
                int start = "남은 기간 ".length();
                int end = licenseText.indexOf('\n');
                styled.setSpan(new android.text.style.RelativeSizeSpan(1.9f), start, end, 0);
                styled.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, end, 0);
            }
            licenseStatus.setText(styled);
        }
        boolean desired = licensed && settings.getBoolean(AddonState.ENABLED, false);
        DeliveryService service = DeliveryService.current;
        boolean running = desired && service != null && service.isRunning();
        updating = true;
        toggle.setEnabled(licensed);
        toggle.setChecked(desired);
        updating = false;
        status.setText(running ? "주소 안내 서비스 켜짐" : desired ? "주소 안내 서비스 · 설정 필요" : "주소 안내 서비스 꺼짐");
        status.setTextColor(running ? ACTIVE_MINT : DashboardUi.ON_NAVY);
        updateStatusBadges(desired, running);
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(running ? activeIcon : null, null, null, null);
        detail.setVisibility(View.VISIBLE);
        setup.setVisibility(View.GONE);
        CaptureIssue issue = running ? service.lastIssue() : null;
        failure.setVisibility(issue == null ? View.GONE : View.VISIBLE);
        if (issue != null) failure.setText("최근 촬영 실패\n" + issue.message);
        if (!licensed && onlineCode) {
            detail.setVisibility(View.GONE);
        } else if (!licensed) {
            detail.setText(mayStartTrial() ? "이름 또는 별명만 입력하면 5일간 체험할 수 있어요."
                    : "대리점 관리자에게 기기 등록번호를 보내고 사용 코드를 받으세요.");
        } else if (!desired) {
            detail.setVisibility(View.GONE);
        } else if (!accessibilityEnabled()) {
            detail.setText("갤럭시 접근성 설정에서 SM비서를 허용해 주세요.");
            setup.setText("접근성 설정 열기");
            setup.setVisibility(View.VISIBLE);
        } else if (!running) {
            detail.setText("접근성 서비스 연결을 기다리는 중입니다.");
        } else if (!AddonState.canNotify(this)) {
            detail.setText("SM비서가 작동 중입니다. 상태 표시줄 아이콘을 보려면 알림을 허용해 주세요.");
            setup.setText("알림 설정 열기");
            setup.setVisibility(View.VISIBLE);
        } else {
            detail.setVisibility(View.GONE);
        }
    }

    private boolean accessibilityEnabled() {
        AccessibilityManager manager = getSystemService(AccessibilityManager.class);
        ComponentName service = new ComponentName(this, DeliveryService.class);
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (service.equals(ComponentName.unflattenFromString(info.getId()))) return true;
        }
        return false;
    }

    private void openAccessibility() {
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    private void openNotifications() {
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != 11) return;
        if (DeliveryService.current != null) DeliveryService.current.syncEnabled();
        if (settings.getBoolean(AddonState.ENABLED, false) && !accessibilityEnabled()) openAccessibility();
        updateState();
    }

    @android.annotation.SuppressLint("BatteryLife") // Explicit system consent for the delivery workflow.
    private void requestBatteryExemption() {
        if (isFinishing() || isDestroyed()) return;
        var power = getSystemService(android.os.PowerManager.class);
        if (power.isIgnoringBatteryOptimizations(getPackageName())) return;
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.fromParts("package", getPackageName(), null)));
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, "배터리 최적화 예외 설정을 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private Button coordinateButton;

    /** The coordinate is registered from the camera, so the label is refreshed whenever the home updates. */
    private void refreshCoordinateLabel() {
        if (coordinateButton == null) return;
        int x = settings.getInt(AddressPhoto.CONFIRM_X, -1);
        int y = settings.getInt(AddressPhoto.CONFIRM_Y, -1);
        ui.setChoice(coordinateButton, "확인 버튼 좌표", x < 0 || y < 0 ? "등록 안 됨" : "X " + x + " · Y " + y);
    }

    private void setConfirmDelayLabel(Button button) {
        ui.setChoice(button, "자동 확인 대기 시간", settings.getInt(AddressPhoto.CONFIRM_DELAY,
                AddressPhoto.DEFAULT_CONFIRM_DELAY_MS) + " ms");
    }

    private Button voiceEngineHelp;

    @Override protected void onResume() {
        super.onResume();
        if (voiceEngineHelp != null) voiceEngineHelp.setVisibility(AddressSpeech.needsEngineHelp(this)
                ? android.view.View.VISIBLE : android.view.View.GONE);
        if (DeliveryService.current != null) DeliveryService.current.syncEnabled();
        // Another VPN may have taken over since; the service turned the switch off then.
        setFontBlockChecked(settings.getBoolean(FontBlockVpnService.ENABLED, false));
        if (fontBlockStatus != null) fontBlockStatus.setText(FontBlockVpnService.status());
        if (menuTapStatus != null) menuTapStatus.setText(MenuTapGuard.status());
        if (quickMoveStatus != null) quickMoveStatus.setText(QuickMoveController.status(settings));
        if (updateNoticeStatus != null) updateNoticeStatus.setText(UpdateNotice.status(this));
        ServiceRecovery.opened(this);
        MaintenanceJob.syncBackup(this);
        handler.post(refresh);
        githubUpdates.resume();
        if (!trialPromptShown && mayStartTrial()) showTrial(false);
    }

    private void confirmFontBlock() {
        new AlertDialog.Builder(this).setTitle("구글 글꼴 차단")
                .setMessage("스마일 마스터가 구글 글꼴을 내려받지 못하게 막아 화면이 빨리 뜨게 해요. "
                        + "글씨체는 휴대폰 기본 글꼴로 바뀌어요.\n\n"
                        + "이 기능은 안드로이드 VPN을 사용해요. 스마일 마스터의 주소 조회만 SM비서를 거치고, "
                        + "구글 글꼴 주소 두 개만 막고 나머지는 공용 DNS로 그대로 보내요. 내용은 저장하거나 보내지 않아요.\n\n"
                        + "• 다음 창에서 VPN 연결을 허용해 주세요.\n"
                        + "• Tailscale 같은 다른 VPN을 켜면 이 기능은 꺼져요.\n"
                        + "• 휴대폰 설정의 '개인 DNS'를 켜 두었다면 꺼야 작동해요.\n"
                        + "• 켠 뒤 스마일 마스터를 한 번 완전히 닫았다가 다시 열어 주세요.")
                .setNegativeButton("취소", (dialog, which) -> setFontBlockChecked(false))
                .setOnCancelListener(dialog -> setFontBlockChecked(false))
                .setPositiveButton("켜기", (dialog, which) -> {
                    Intent consent = android.net.VpnService.prepare(this);
                    if (consent == null) onActivityResult(FONT_BLOCK_CONSENT, RESULT_OK, null);
                    else {
                        try { startActivityForResult(consent, FONT_BLOCK_CONSENT); }
                        catch (RuntimeException unavailable) { setFontBlockChecked(false); }
                    }
                }).show();
    }

    private void setFontBlockChecked(boolean checked) {
        if (fontBlock == null) return;
        fontBlock.setOnCheckedChangeListener(null);
        fontBlock.setChecked(checked);
        fontBlock.setOnCheckedChangeListener(fontBlockListener);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == FONT_BLOCK_CONSENT) {
            boolean ok = result == RESULT_OK;
            settings.edit().putBoolean(FontBlockVpnService.ENABLED, ok).apply();
            setFontBlockChecked(ok);
            if (ok) {
                FontBlockVpnService.start(this);
                android.widget.Toast.makeText(this, "구글 글꼴 차단을 켰어요. 스마일 마스터를 다시 열어 주세요.",
                        android.widget.Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (request == BACKUP_SETTINGS && result == RESULT_OK) {
            ServiceRecovery.preferenceChanged(this);
            recreate();
        }
    }

    private String recoveryStatus() {
        if (!settings.getBoolean(ServiceRecovery.ENABLED, true)) return "꺼짐";
        if (!settings.getBoolean(AddonState.ENABLED, false) || !Activation.active(this)) return "켜짐 · 대기";
        if (DeliveryService.current != null && DeliveryService.current.isRunning()) return "켜짐 · 연결됨";
        return "켜짐 · 연결 확인 필요";
    }

    private void showRecoverySettings() {
        LinearLayout content = column();
        content.setPadding(dp(20), dp(8), dp(20), dp(8));
        Switch enabled = new Switch(this);
        enabled.setText("서비스 자동 복구");
        ui.toggle(enabled);
        enabled.setChecked(settings.getBoolean(ServiceRecovery.ENABLED, true));
        content.addView(enabled);
        TextView connection = label(recoveryStatus(), 15, ui.ink, true);
        content.addView(connection);
        content.addView(label(ServiceRecovery.exempt(this) ? "배터리 최적화 예외 적용 중"
                : "배터리 최적화 적용 중 · 서비스 연결에 문제가 있을 때 설정을 확인하세요.", 15, ui.muted, false));
        enabled.setOnCheckedChangeListener((button, checked) -> {
            settings.edit().putBoolean(ServiceRecovery.ENABLED, checked).apply();
            ServiceRecovery.preferenceChanged(this);
            connection.setText(recoveryStatus());
            updateState();
        });
        var dialog = new AlertDialog.Builder(this).setTitle("서비스 자동 복구").setView(content)
                .setPositiveButton("닫기", null)
                .setNeutralButton("배터리 설정", (window, which) ->
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        if (!accessibilityEnabled()) dialog.setNegativeButton("접근성 설정", (window, which) -> openAccessibility());
        dialog.show();
    }

    @Override protected void onPause() {
        githubUpdates.pause();
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    private LinearLayout section(LinearLayout body, String title) {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.setBackground(ui.shape(ui.surface, 16, false));
        place(body, card, 12);
        place(card, label(title, 18, ui.ink, true), 0);
        return card;
    }

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(ui.outline);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private final java.util.List<Runnable> sectionClosers = new java.util.ArrayList<>();

    private LinearLayout collapsibleSection(LinearLayout card, String title, String summary, int icon, int tint,
                                            int total, java.util.function.IntSupplier active) {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(48));
        header.setFocusable(true);
        header.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x22384957), ui.shape(ui.surface, 16, false), null));
        header.setPadding(dp(4), dp(4), dp(4), dp(4));
        var featureIcon = new ImageView(this);
        featureIcon.setImageDrawable(ui.icon(icon, tint));
        featureIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(featureIcon, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView headingView = label(title, 15, ui.ink, true);
        var titleSlot = new LinearLayout.LayoutParams(0, -2, 1);
        titleSlot.setMarginStart(dp(10));
        header.addView(headingView, titleSlot);
        TextView badge = label("", 12, ui.muted, true);
        badge.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        badge.setPadding(dp(6), dp(3), dp(6), dp(3));
        badge.setCompoundDrawablePadding(dp(3));
        int badgeWidth = Math.max(76, Math.min(114, getResources().getConfiguration().screenWidthDp / 3));
        var badgeColumn = new android.widget.FrameLayout(this);
        LinearLayout.LayoutParams badgeLayout = new LinearLayout.LayoutParams(dp(badgeWidth), -2);
        badgeLayout.setMarginStart(dp(4));
        badgeColumn.addView(badge, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        header.addView(badgeColumn, badgeLayout);
        featureBadges.add(new FeatureBadge(badge, active, total));
        ImageView arrow = new ImageView(this);
        arrow.setImageDrawable(ui.icon(R.drawable.ui_chevron, ui.muted));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));
        if (Build.VERSION.SDK_INT >= 30) header.setStateDescription("접힘");
        place(card, header, 0);
        LinearLayout content = column();
        content.setPadding(dp(14), 0, dp(14), dp(12));
        content.setVisibility(View.GONE);
        place(card, content, 0);
        place(content, label(summary, 13, ui.muted, false), 2);
        java.util.function.Consumer<Boolean> show = open -> {
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            arrow.setImageDrawable(ui.icon(open ? R.drawable.ui_chevron_up : R.drawable.ui_chevron, ui.muted));
            if (Build.VERSION.SDK_INT >= 30) header.setStateDescription(open ? "펼쳐짐" : "접힘");
        };
        sectionClosers.add(() -> show.accept(false));
        header.setOnClickListener(view -> {
            boolean open = content.getVisibility() != View.VISIBLE;
            // Opening one feature closes the others so the settings page stays short.
            if (open) sectionClosers.forEach(Runnable::run);
            show.accept(open);
            if (open) header.post(() -> header.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, header.getWidth(), header.getHeight()), false));
        });
        return content;
    }

    private static int enabledCount(boolean... settings) {
        int count = 0;
        for (boolean enabled : settings) if (enabled) count++;
        return count;
    }

    private void addStatusFooter(LinearLayout body) {
        LinearLayout permissions = compactRow(body);
        recoveryStatusButton = compactAction(permissions, 13, this::showRecoverySettings);
        accessibilityStatus = compactAction(permissions, 13, this::openAccessibility);
        notificationStatus = compactAction(permissions, 13, this::openNotifications);
        TextView footer = label(getString(R.string.app_name_en) + " · " + BuildConfig.VERSION_NAME
                        + "\n안전하고 정확한 배송을 함께합니다.",
                12, ui.muted, false);
        footer.setGravity(Gravity.CENTER);
        place(body, footer, 0);
        if (UpdateNotice.QUICK) {
            updateNoticeStatus = label(UpdateNotice.status(this), 12, ui.muted, false);
            updateNoticeStatus.setGravity(Gravity.CENTER);
            place(body, updateNoticeStatus, 0);
        }
    }

    private void updateStatusBadges(boolean desired, boolean running) {
        for (FeatureBadge feature : featureBadges) {
            int active = feature.active().getAsInt();
            boolean allOn = active == feature.total();
            String state = active == 0 ? "꺼짐" : allOn ? "켜짐" : "일부 켜짐";
            TextView badge = feature.label();
            if (state.contentEquals(badge.getText())) continue;
            int ink = getColor(active == 0 ? R.color.badge_off_ink
                    : allOn ? R.color.badge_on_ink : R.color.badge_partial_ink);
            int fill = getColor(active == 0 ? R.color.badge_off_fill
                    : allOn ? R.color.badge_on_fill : R.color.badge_partial_fill);
            int icon = active == 0 ? R.drawable.ui_badge_off
                    : allOn ? R.drawable.ui_badge_on : R.drawable.ui_badge_partial;
            badge.setText(state);
            badge.setTextColor(ink);
            badge.setBackground(ui.shape(fill, 12, false));
            badge.setCompoundDrawablesRelative(ui.smallIcon(icon, ink, 14), null, null, null);
        }
        boolean accessibility = accessibilityEnabled();
        boolean notifications = AddonState.canNotify(this);
        int normal = getColor(R.color.permission_on_ink);
        int warning = getColor(R.color.permission_off_ink);
        boolean recovery = settings.getBoolean(ServiceRecovery.ENABLED, true);
        String recoveryLabel = !recovery ? "복구 꺼짐" : !desired ? "복구 대기"
                : running && accessibility ? "복구 켜짐" : "복구 확인";
        updatePermissionBadge(recoveryStatusButton, recoveryLabel,
                !recovery || !desired ? ui.muted : running && accessibility ? normal : warning, R.drawable.ui_autorenew);
        String accessLabel = !accessibility || (desired && !running) ? "접근성 확인"
                : desired ? "접근성 연결" : "접근성 대기";
        updatePermissionBadge(accessibilityStatus, accessLabel,
                !accessibility || (desired && !running) ? warning : desired ? normal : ui.muted, R.drawable.ui_access);
        updatePermissionBadge(notificationStatus, notifications ? "알림 허용" : "알림 미허용",
                notifications ? normal : warning, R.drawable.ui_bell);
    }

    private void updatePermissionBadge(Button badge, String text, int ink, int icon) {
        if (text.contentEquals(badge.getText())) return;
        badge.setCompoundDrawablePadding(dp(4));
        badge.setCompoundDrawablesRelative(ui.smallIcon(icon, ink, 14), null, null, null);
        badge.setTextColor(ink);
        badge.setText(text);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setLineSpacing(dp(3), 1);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private void place(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

