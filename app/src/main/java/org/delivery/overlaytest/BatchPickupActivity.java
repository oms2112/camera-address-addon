package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class BatchPickupActivity extends Activity {
    private static final int ALL = 0, SINGLE = 1;
    private static final int BACKGROUND = 0xFFF2F4F6, PAPER = 0xFFFFFFFF, BLUE = 0xFF2563EB;
    private static final int INK = 0xFF152634, MUTED = 0xFF64748B, GREEN = 0xFF15803D;
    private static final int WARNING = 0xFFB45309, RED = 0xFFDC2626, BORDER = 0xFFE2E8F0;
    private static final class Session {
        final PickupBatch batch = new PickupBatch();
        final String[] raw = {"", ""};
        final List<PhotoCard> photoCards = new ArrayList<>();
        final java.util.Map<String, List<String>> photoNotes = new LinkedHashMap<>();
        final java.util.Map<String, android.net.Uri> photoSources = new LinkedHashMap<>();
        final java.util.Set<String> partlyAdded = new java.util.HashSet<>();
        int photoImports;
        String retrySource;
        boolean photoOpen;
    }
    private record PhotoCard(String source, PickupBatchItem item) {}

    private Session session;
    private DashboardUi ui;
    private LinearLayout list;
    private ScrollView scroll;
    private TextView count, readyCount, reviewCount, prepaid, footer;
    private CheckBox selectAll;
    private Button start, paste, direct, deleteSelection, pendingPhotos;
    private boolean updatingSelection;
    private AlertDialog inputDialog;
    private EditText inputField;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Object retained = getLastNonConfigurationInstance();
        session = retained instanceof Session current ? current : new Session();
        ui = new DashboardUi(this);
        PickupRuleStore.initialize(this);
        LinearLayout root = column();
        root.setBackgroundColor(BACKGROUND);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout title = row(root);
        title.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        Button back = button(title, "뒤로", R.drawable.ui_back, BLUE, BACKGROUND, this::finish);
        back.setContentDescription("대시보드로 돌아가기");
        TextView heading = text(title, "택배 접수", 22, INK);
        heading.setGravity(android.view.Gravity.CENTER);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button history = button(title, "내역", R.drawable.ui_history, BLUE, BACKGROUND, this::showHistory);
        history.setContentDescription("접수 내역");

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var page = column();
        page.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(6));
        scroll.addView(page);
        paste = button(page, "문자 붙여넣기", R.drawable.ui_clipboard_paste, PAPER, BLUE, () -> input(ALL));
        paste.getLayoutParams().width = -1;
        LinearLayout shortcuts = row(page);
        direct = button(shortcuts, "직접 추가", R.drawable.ui_box_add, BLUE, PAPER, () -> edit(PickupBatchItem.directDraft(), true, false));
        equal(direct);
        equal(button(shortcuts, "공통 정보", R.drawable.ui_settings, BLUE, PAPER, () -> edit(null, false, true)));
        LinearLayout photos = row(page);
        equal(button(photos, "사진 촬영", R.drawable.ui_camera, BLUE, PAPER, () -> openPickupPhoto(true)));
        equal(button(photos, "사진 불러오기", R.drawable.ui_photo, BLUE, PAPER, () -> openPickupPhoto(false)));
        pendingPhotos = button(page, "", R.drawable.ui_photo, BLUE, PAPER, this::previewPhotos);
        LinearLayout summaryCard = card(page);
        LinearLayout metrics = row(summaryCard);
        count = metric(metrics, "전체 접수", INK);
        readyCount = metric(metrics, "입력 가능", GREEN);
        reviewCount = metric(metrics, "확인 필요", WARNING);
        prepaid = text(summaryCard, "", 14, BLUE);
        prepaid.setPadding(0, ui.dp(4), 0, 0);
        prepaid.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout listHeader = row(page);
        TextView listTitle = text(listHeader, "접수 목록", 17, INK);
        listTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        listTitle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        selectAll = checkbox("전체 선택");
        selectAll.setText("전체 선택");
        listHeader.addView(selectAll, new LinearLayout.LayoutParams(-2, -2));
        deleteSelection = button(listHeader, "선택 삭제", R.drawable.ui_trash, RED, PAPER, this::confirmDeleteSelected);
        selectAll.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSelection) return;
            session.batch.selectAll(checked);
            render();
        });
        list = column();
        page.addView(list, new LinearLayout.LayoutParams(-1, -2, 1));
        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        root.addView(divider, new LinearLayout.LayoutParams(-1, ui.dp(1)));
        LinearLayout bottom = column();
        bottom.setBackgroundColor(PAPER);
        bottom.setPadding(ui.dp(12), ui.dp(5), ui.dp(12), ui.dp(5));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        footer = text(bottom, "", 13, INK);
        start = button(bottom, "", R.drawable.ui_play, MUTED, BORDER, null);
        start.getLayoutParams().width = -1;
        start.setEnabled(false);
        start.setOnClickListener(view -> confirmBatchStart());
        setContentView(root);
        render();
        receiveImport(getIntent());
    }

    @Override public Object onRetainNonConfigurationInstance() { return session; }

    private void openPickupPhoto(boolean camera) {
        openPickupPhoto(PickupPhotoActivity.quickIntent(this, camera));
    }

    private void openPickupPhoto(Intent intent) {
        if (session.photoOpen) { notice("진행 중인 사진 분석을 먼저 마쳐 주세요."); return; }
        try {
            session.photoOpen = true;
            startActivityForResult(intent, PickupShareActivity.REQUEST_PHOTO);
        } catch (RuntimeException invalid) {
            session.photoOpen = false;
            notice("사진 접근 권한을 확인하거나 앱에서 직접 불러오세요.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PickupShareActivity.REQUEST_PHOTO) return;
        session.photoOpen = false;
        String retrySource = session.retrySource;
        session.retrySource = null;
        if (result == RESULT_OK && data != null) {
            var photos = PickupImportInbox.takePhotos(data.getStringExtra(PickupShareActivity.RESULT_PHOTOS));
            if (photos.isEmpty()) { notice("사진 결과를 가져오지 못했습니다. 사진을 다시 선택해 주세요."); return; }
            collectPhotos(photos, data, retrySource);
        } else if (retrySource != null) previewPhotos();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receiveImport(intent);
    }

    private void receiveImport(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(PickupShareActivity.SHARED_PHOTOS, false)) {
            try {
                var images = PickupShareActivity.images(intent);
                if (!images.isEmpty()) openPickupPhoto(PickupShareActivity.withImages(PickupPhotoActivity.quickIntent(this, false), images)
                        .putExtra(PickupShareActivity.SHARED_PHOTOS, true));
            } catch (RuntimeException invalid) { notice("공유된 사진을 열 수 없습니다."); }
            finally {
                intent.removeExtra(PickupShareActivity.SHARED_PHOTOS);
                intent.setClipData(null);
            }
        }
        String imported = PickupImportInbox.take(intent.getStringExtra(PickupShareActivity.RESULT_TOKEN));
        intent.removeExtra(PickupShareActivity.RESULT_TOKEN);
        if (imported != null) offerImportedText(imported);
    }

    private void offerImportedText(String text) {
        if (text == null || text.isBlank() || text.length() > PickupShareActivity.MAX_TEXT) return;
        if (session.raw[ALL].isEmpty() && (inputField == null || inputField.length() == 0)) {
            if (inputDialog != null) inputDialog.dismiss();
            input(ALL, text);
        }
        else new AlertDialog.Builder(this).setTitle("가져온 문자 검토")
                .setMessage("기존 접수 목록은 유지됩니다. 편집 중인 원문을 가져온 문자로 바꿀까요?")
                .setNegativeButton("기존 원문 유지", null)
                .setPositiveButton("가져온 문자 검토", (d, w) -> {
                    if (inputDialog != null) inputDialog.dismiss();
                    input(ALL, text);
                }).show();
    }

    private void input(int mode) { input(mode, session.raw[mode]); }

    private void input(int mode, String content) { input(mode, content, false); }

    private void input(int mode, String content, boolean reviewBoundaries) {
        var field = new EditText(this);
        field.setSaveEnabled(false);
        field.setText(content);
        field.setMinLines(4);
        field.setMaxLines(9);
        field.setGravity(android.view.Gravity.TOP);
        field.setHint("한 건 또는 여러 건의 접수 문자를 붙여넣으세요.");
        var editor = ui.dialogField(field);
        View contentView = editor;
        if (mode == ALL) {
            editor.setOrientation(LinearLayout.VERTICAL);
            editor.removeView(field);
            var clearRow = row(editor);
            clearRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            Button clear = button(clearRow, "모두 삭제", R.drawable.ui_trash, RED, ui.tonal, () -> {
                field.getText().clear();
                field.setError(null);
                session.raw[mode] = "";
                field.requestFocus();
            });
            clear.setEnabled(field.length() != 0);
            clear.setAlpha(clear.isEnabled() ? 1f : .45f);
            field.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    clear.setEnabled(s.length() != 0);
                    clear.setAlpha(clear.isEnabled() ? 1f : .45f);
                    if (s.length() == 0) field.setError(null);
                }
                @Override public void afterTextChanged(android.text.Editable text) {}
            });
        }
        if (reviewBoundaries) {
            field.setMaxLines(6);
            // Keep the boundary controls above the text when the keyboard reduces the dialog.
            text(editor, "나눌 건의 첫 줄을 선택하거나, 합칠 건 앞의 구분선을 선택하세요.", 13, ui.muted);
            var actions = row(editor);
            var split = button(actions, "여기서 분리", R.drawable.ui_crop, BLUE, ui.tonal, () -> changeBoundary(field, true));
            var merge = button(actions, "구분선 제거", R.drawable.ui_arrow_swap, ui.ink, ui.tonal, () -> changeBoundary(field, false));
            for (Button action : List.of(split, merge)) {
                var slot = new LinearLayout.LayoutParams(0, -2, 1);
                slot.setMargins(ui.dp(3), ui.dp(4), ui.dp(3), 0);
                action.setLayoutParams(slot);
            }
        }
        if (mode == ALL) {
            editor.addView(field, new LinearLayout.LayoutParams(-1, -2));
            var scrollableEditor = new ScrollView(this);
            scrollableEditor.addView(editor);
            contentView = scrollableEditor;
        }
        var dialog = new AlertDialog.Builder(this).setTitle(reviewBoundaries ? "원문 · 분리 및 병합 검토"
                        : "접수 문자 붙여넣기")
                .setView(contentView).setNegativeButton("닫기", null).setPositiveButton("분석", null).create();
        inputDialog = dialog;
        inputField = field;
        dialog.setOnDismissListener(box -> {
            session.raw[mode] = field.getText().toString();
            if (inputDialog == dialog) { inputDialog = null; inputField = null; }
        });
        if (reviewBoundaries && dialog.getWindow() != null)
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            var rules = PickupRuleStore.rules();
            if (rules == null) { field.setError("문자 분석 규칙을 불러오는 중입니다."); return; }
            String raw = field.getText().toString();
            session.raw[mode] = raw;
            var result = new BatchPickupParser(rules).parse(raw, mode == SINGLE);
            if (!result.errors().isEmpty() && (mode == SINGLE || result.items().isEmpty() && !result.boundaryReview() && result.excluded().isEmpty())) {
                field.setError(String.join("\n", result.errors().stream().distinct().toArray(String[]::new)));
                return;
            }
            dialog.dismiss();
            if (result.confirmationRequired() || session.batch.items().size() >= PickupBatch.LIMIT)
                preview(result, mode);
            else if (session.batch.add(result.items())) {
                session.raw[mode] = "";
                render();
            }
        });
    }

    private void changeBoundary(EditText field, boolean split) {
        String raw = field.getText().toString();
        int cursor = Math.max(0, field.getSelectionStart());
        int start = raw.lastIndexOf('\n', cursor - 1) + 1;
        int end = raw.indexOf('\n', start);
        if (end < 0) end = raw.length();
        if (split && start > 0 && !raw.substring(start, end).isBlank()
                && !raw.substring(start, end).strip().matches("[-=─]{3,}")) {
            field.getText().insert(start, "---\n");
            field.setSelection(start + 4);
        } else if (!split && raw.substring(start, end).strip().matches("[-=─]{3,}")) {
            field.getText().delete(start, Math.min(raw.length(), end + 1));
            field.setSelection(start);
        } else notice(split ? "다음 접수 건의 첫 줄에 커서를 놓으세요." : "삭제할 구분선에 커서를 놓으세요.");
    }

    private void preview(PickupBatchResult result, int mode) {
        if (result.commonScope() || result.expectedCount() > 0 || result.boundaryReview() || !result.excluded().isEmpty()) {
            commonPreview(result, mode);
            return;
        }
        var items = result.items();
        int available = PickupBatch.LIMIT - session.batch.items().size();
        boolean[] checked = new boolean[items.size()];
        var labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            checked[i] = items.size() <= available;
            boolean incomplete = java.util.List.of("r이름", "r전화번호1", "r기본주소", "r상세주소").stream()
                    .anyMatch(key -> item.uncertain(key) || !key.equals("r상세주소") && item.local(key).isBlank());
            labels[i] = title(item) + "\n" + shown(item, "r기본주소") + (incomplete ? " · 수하인 확인 필요" : "");
        }
        String title = result.recipientList() ? "수하인 목록 " + items.size() + "건으로 추가할까요?"
                : "분리된 접수 건 " + items.size() + "건";
        if (!result.errors().isEmpty()) title += "\n확인 필요 · 원문 유지";
        var builder = new AlertDialog.Builder(this).setTitle(title)
                .setMultiChoiceItems(labels, checked, (box, index, selected) -> checked[index] = selected)
                .setNegativeButton("원문 편집", (box, action) -> input(mode, session.raw[mode], mode == ALL))
                .setPositiveButton("선택 건 추가", null);
        if (available > 0 && items.size() > available) builder.setNeutralButton("앞 " + available + "건 선택", null);
        var dialog = builder.create();
        dialog.show();
        if (available > 0 && items.size() > available) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                for (int i = 0; i < checked.length; i++) {
                    checked[i] = i < available;
                    dialog.getListView().setItemChecked(i, checked[i]);
                }
            });
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            var selected = new ArrayList<PickupBatchItem>();
            for (int i = 0; i < checked.length; i++) if (checked[i]) selected.add(items.get(i));
            if (selected.isEmpty() || !session.batch.add(selected)) {
                notice(available == 0 ? "목록이 가득 찼습니다. 원문은 유지됩니다." : "추가할 접수 건을 " + available + "건 이하로 선택하세요.");
                return;
            }
            if (selected.size() == items.size() && !result.recipientList() && result.errors().isEmpty()) session.raw[mode] = "";
            dialog.dismiss();
            render();
        });
        if (items.size() > available) notice("최대 20건까지 추가할 수 있습니다. 원문은 유지됩니다.");
    }

    @SuppressWarnings("deprecation")
    private void collectPhotos(List<PickupPhotoImport.Photo> photos, Intent data, String retrySource) {
        int group = retrySource == null ? ++session.photoImports : session.photoImports;
        for (var photo : photos) {
            String source = retrySource == null
                    ? (group == 1 ? "" : "가져오기 " + group + " · ") + "사진 " + photo.number() : retrySource;
            android.net.Uri original = data.getParcelableExtra("pickup.photo." + photo.number());
            if (original != null) session.photoSources.put(source, original);
            if (retrySource != null && !photo.items().isEmpty())
                session.photoCards.removeIf(candidate -> candidate.source().equals(source));
            for (var item : photo.items()) session.photoCards.add(new PhotoCard(source, item));
            if (photo.notes().isEmpty()) session.photoNotes.remove(source);
            else session.photoNotes.put(source, photo.notes());
        }
        render();
        previewPhotos();
    }

    private void previewPhotos() {
        var candidates = List.copyOf(session.photoCards);
        var preview = new DashboardSheet(ui, "사진 접수 카드 미리보기", R.drawable.ui_photo, ui.info, "선택 건 추가");
        int available = PickupBatch.LIMIT - session.batch.items().size();
        text(preview.body, "현재 목록 " + session.batch.items().size() + "건 · 추가 가능 " + available + "건", 14, ui.ink);
        if (candidates.size() > available)
            text(preview.body, "추가할 건을 선택하세요. 선택하지 않은 결과는 ‘사진 결과 검토’에 남습니다.", 13, ui.warning);
        for (var note : session.photoNotes.entrySet())
            text(preview.body, note.getKey() + " · " + String.join(" · ", note.getValue()), 13, ui.warning);
        for (var source : session.photoSources.entrySet()) {
            if (session.partlyAdded.contains(source.getKey())) continue;
            button(preview.body, source.getKey() + " 원본 보기 · 다시 분석", R.drawable.ui_crop, BLUE, PAPER, () -> {
                if (session.photoOpen) return;
                session.retrySource = source.getKey();
                preview.dismiss();
                openPickupPhoto(PickupPhotoActivity.retryIntent(this, source.getValue()));
                if (!session.photoOpen) { session.retrySource = null; previewPhotos(); }
            });
        }
        var choices = new LinkedHashMap<PhotoCard, CheckBox>();
        var effective = session.batch.withPreview(candidates.stream().map(PhotoCard::item).toList());
        for (var candidate : candidates) {
            var item = candidate.item();
            LinearLayout card = card(preview.body);
            var select = checkbox(candidate.source() + " 접수 선택");
            select.setText(candidate.source() + " · " + effective.get(item, "r이름"));
            select.setChecked(candidates.size() <= available);
            card.addView(select);
            choices.put(candidate, select);
            var lines = new ArrayList<String>();
            for (String key : List.of("r전화번호1", "r전화번호2", "r기본주소", "r상세주소", "s이름", "상품명")) {
                String value = effective.get(item, key);
                if (!value.isBlank()) lines.add((key.equals("상품명") ? key : key.equals("s이름") ? "보내는 사람" : key.substring(1))
                        + " · " + value);
            }
            text(card, String.join("\n", lines), 14, ui.ink);
            var issues = new ArrayList<>(effective.issues(item));
            if (requestTooLong(effective, item) && !issues.contains("배송요청사항")) issues.add("배송요청사항");
            for (String issue : issues)
                text(card, issue + " · " + issueReason(effective, item, issue), 12, ui.warning);
        }
        button(preview.body, "사진 결과 지우기", R.drawable.ui_trash, RED, PAPER,
                () -> new AlertDialog.Builder(this).setTitle("아직 추가하지 않은 사진 결과를 지울까요?")
                        .setMessage("접수 목록과 갤러리 원본은 유지됩니다.").setNegativeButton("취소", null)
                        .setPositiveButton("지우기", (d, w) -> {
                            session.photoCards.clear();
                            session.photoNotes.clear();
                            session.photoSources.clear();
                            session.partlyAdded.clear();
                            preview.dismiss();
                            render();
                        }).show());
        preview.open(() -> {
            var selected = choices.entrySet().stream().filter(e -> e.getValue().isChecked()).map(java.util.Map.Entry::getKey).toList();
            if (selected.isEmpty() || !session.batch.add(selected.stream().map(PhotoCard::item).toList())) {
                notice(available == 0 ? "목록이 가득 찼습니다. 사진 결과는 남겨 둡니다."
                        : "추가할 건을 " + available + "건 이하로 선택하세요.");
                return;
            }
            session.photoCards.removeAll(selected);
            for (var entry : selected) {
                if (session.photoCards.stream().anyMatch(other -> other.source().equals(entry.source()))) {
                    session.partlyAdded.add(entry.source());
                } else {
                    session.photoNotes.remove(entry.source());
                    session.photoSources.remove(entry.source());
                    session.partlyAdded.remove(entry.source());
                }
            }
            preview.dismiss();
            render();
            if (!session.photoCards.isEmpty()) notice("미리보기에서 선택하지 않은 " + session.photoCards.size() + "건은 그대로 남았습니다.");
        }, () -> false);
    }

    private void commonPreview(PickupBatchResult result, int mode) {
        var items = result.items();
        int available = PickupBatch.LIMIT - session.batch.items().size();
        String title = items.isEmpty() ? "접수 건 경계를 확인하세요" : result.recipientList() ? "수하인 목록 " + items.size() + "건을 추가할까요?"
                : "분리된 접수 건 " + items.size() + "건";
        var sheet = new DashboardSheet(ui, title, R.drawable.ui_people, ui.info, "추가");
        var summaryCard = sheet.group(sheet.body);
        summaryCard.setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11));
        summaryCard.setBackground(ui.shape(ui.tonal, 16, false));
        String summaryTitle = !result.commonScope() ? "접수 건수 확인"
                : result.errors().isEmpty() ? "공통 정보 분석 완료" : "공통 정보 확인 필요";
        var heading = text(summaryCard, summaryTitle, 16, ui.ink);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setCompoundDrawablePadding(ui.dp(8));
        heading.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_people, ui.info, 20), null, null, null);
        heading.setPadding(0, 0, 0, ui.dp(7));
        var common = result.common();
        if (common.containsKey("s이름")) previewPair(summaryCard, "보내는 사람", effectiveCommon(common, "s이름"));
        if (common.containsKey("s기본주소")) previewPair(summaryCard, "보내는 주소", effectiveCommon(common, "s기본주소"));
        if (common.containsKey("상품명")) previewPair(summaryCard, "상품명", effectiveCommon(common, "상품명"));
        previewPair(summaryCard, "박스 수량", unresolvedCommon(items, "박스 수량") ? "확인 필요"
                : "각 " + effectiveCommon(common, "박스 수량") + "박스");
        String commonFare = PickupFare.display(effectiveCommon(common, PickupFare.FIELD));
        previewPair(summaryCard, "운임", unresolvedCommon(items, PickupFare.FIELD) ? "확인 필요" : "각 " + commonFare);
        if (common.containsKey("화물가액")) previewPair(summaryCard, "화물가액", PickupFare.display(effectiveCommon(common, "화물가액")));
        for (String key : List.of("운임구분", "박스 규격", "신선식품", "배송 유형", "배송요청사항"))
            if (common.containsKey(key)) previewPair(summaryCard, key, effectiveCommon(common, key));
        previewPair(summaryCard, "분석된 접수 건수", items.size() + "건");
        if (common.entrySet().stream().anyMatch(entry -> !session.batch.common(entry.getKey()).isBlank()
                && !session.batch.common(entry.getKey()).equals(entry.getValue())))
            text(summaryCard, "기존 공통 정보가 설정된 항목에는 기존 값이 우선 적용됩니다.", 12, ui.muted);
        for (String warning : result.errors()) {
            TextView notice = text(sheet.body, warning, 13, ui.warning);
            notice.setPadding(0, 0, 0, ui.dp(8));
        }
        if (result.boundaryReview())
            text(sheet.body, "경계 확인 필요 · 아래에는 분리된 접수 건만 표시합니다.", 13, ui.warning);
        String original = session.raw[mode];
        if (!result.excluded().isEmpty()) {
            int max = Math.min(10, result.excluded().size());
            for (var range : result.excluded().subList(0, max)) {
                int firstLine = 1 + (int) original.substring(0, range.start()).chars().filter(ch -> ch == '\n').count();
                int lastLine = firstLine + (int) original.substring(range.start(), range.end()).stripTrailing().chars().filter(ch -> ch == '\n').count();
                button(sheet.body, "원문 " + firstLine + (firstLine == lastLine ? "" : "–" + lastLine) + "줄 확인",
                        R.drawable.ui_warning, ui.warning, ui.tonal, () -> {
                            sheet.dismiss();
                            input(mode, original, true);
                            if (inputField != null) inputField.setSelection(range.start(), range.end());
                        });
            }
            if (result.excluded().size() > max) text(sheet.body, "나머지 제외 구간은 원문 편집에서 확인하세요.", 13, ui.warning);
        }
        if (items.size() > available)
            text(sheet.body, "추가할 " + available + "건 이하를 선택하세요. 초과 원문은 보존됩니다.", 13, ui.warning);

        var footerSummary = new LinearLayout(this);
        footerSummary.setGravity(Gravity.CENTER_VERTICAL);
        footerSummary.setPadding(0, ui.dp(5), 0, ui.dp(4));
        var readyLabel = text(footerSummary, "", 14, GREEN);
        readyLabel.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        readyLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        var totalLabel = text(footerSummary, "", 15, ui.ink);
        totalLabel.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        totalLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        var add = sheet.configureFooter("원문 편집", () -> { sheet.dismiss(); input(mode, session.raw[mode], mode == ALL); }, BLUE, footerSummary);
        var checks = new ArrayList<CheckBox>();
        var statuses = new ArrayList<TextView>();
        Runnable refresh = () -> {
            var selected = new ArrayList<PickupBatchItem>();
            for (int i = 0; i < checks.size(); i++) if (checks.get(i).isChecked()) selected.add(items.get(i));
            var preview = session.batch.withPreview(selected);
            int ready = 0;
            var total = java.math.BigInteger.ZERO;
            boolean allFareKnown = true;
            for (int i = 0; i < checks.size(); i++) {
                var item = items.get(i);
                boolean complete = preview.issues(item).isEmpty()
                        && PickupBatchFlow.eligible(PickupBatchFlow.entry(preview, item));
                statuses.get(i).setText(complete ? "입력 가능" : "확인 필요");
                statuses.get(i).setTextColor(complete ? GREEN : ui.warning);
                if (checks.get(i).isChecked()) {
                    if (complete) ready++;
                    String fare = preview.fares(item).total();
                    if (!fare.isEmpty()) total = total.add(new java.math.BigInteger(fare));
                    else allFareKnown = false;
                }
            }
            readyLabel.setText("입력 가능 " + ready + "건" + (ready == selected.size() ? ""
                    : " · 확인 필요 " + (selected.size() - ready) + "건"));
            totalLabel.setText(allFareKnown ? PickupFare.display(total.toString()) : "운임 확인 필요");
            add.setText(selected.size() + "건 추가");
            add.setEnabled(!selected.isEmpty() && selected.size() <= available);
            add.setAlpha(add.isEnabled() ? 1f : .45f);
        };
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var itemRow = row(sheet.body);
            itemRow.setPadding(0, ui.dp(3), 0, ui.dp(3));
            var check = checkbox((i + 1) + "번 접수 선택");
            check.setChecked(items.size() <= available);
            itemRow.addView(check, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            checks.add(check);
            var contact = column();
            itemRow.addView(contact, new LinearLayout.LayoutParams(0, -2, 1));
            var name = text(contact, String.format(java.util.Locale.ROOT, "%02d  %s", i + 1, title(item)), 15, ui.ink);
            name.setTypeface(null, android.graphics.Typeface.BOLD);
            text(contact, shown(item, "r기본주소"), 12, ui.muted);
            var state = text(itemRow, "", 11, GREEN);
            state.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            state.setPadding(ui.dp(6), 0, 0, 0);
            statuses.add(state);
            var divider = new View(this);
            divider.setBackgroundColor(ui.outline);
            sheet.body.addView(divider, new LinearLayout.LayoutParams(-1, ui.dp(1)));
        }
        for (var check : checks) check.setOnCheckedChangeListener((button, checked) -> refresh.run());
        refresh.run();
        sheet.open(() -> {
            var selected = new ArrayList<PickupBatchItem>();
            for (int i = 0; i < items.size(); i++) if (checks.get(i).isChecked()) selected.add(items.get(i));
            if (selected.isEmpty() || !session.batch.add(selected)) {
                notice("추가할 접수 건을 확인하세요. 원문은 유지됩니다.");
                return;
            }
            if (selected.size() == items.size() && !result.recipientList() && result.errors().isEmpty()) session.raw[mode] = "";
            sheet.dismiss();
            render();
        }, () -> false);
    }

    private String effectiveCommon(java.util.Map<String, String> imported, String key) {
        String existing = session.batch.common(key);
        if (key.equals(PickupFare.FIELD) && existing.isEmpty() && !imported.containsKey(key))
            return PickupFare.defaultFor(effectiveCommon(imported, PickupCargoEditor.SIZE));
        return existing.isEmpty() ? imported.getOrDefault(key, PickupBatch.DEFAULTS.getOrDefault(key, "")) : existing;
    }

    private boolean unresolvedCommon(List<PickupBatchItem> items, String key) {
        return session.batch.common(key).isEmpty() && items.stream().anyMatch(item -> item.sharedUncertain(key));
    }

    private void previewPair(LinearLayout parent, String label, String value) {
        var pair = row(parent);
        pair.setPadding(0, ui.dp(4), 0, ui.dp(4));
        var caption = text(pair, label, 13, ui.muted);
        caption.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 2));
        var view = text(pair, value, 14, ui.ink);
        view.setGravity(Gravity.END);
        view.setTypeface(null, android.graphics.Typeface.BOLD);
        view.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 3));
    }

    private void render() {
        int previousScroll = scroll.getScrollY();
        list.removeAllViews();
        var items = session.batch.items();
        count.setText(items.size() + " / 20건");
        List<List<String>> issues = new ArrayList<>(items.size());
        for (PickupBatchItem item : items) issues.add(listIssues(item));
        long ready = issues.stream().filter(List::isEmpty).count();
        readyCount.setText(ready + "건");
        reviewCount.setText((items.size() - ready) + "건");
        var settlement = session.batch.prepaid(item -> PickupBatchFlow.eligible(PickupBatchFlow.entry(session.batch, item)));
        prepaid.setText(settlement.orders() == 0 ? "선불 0건 · 0원"
                : "선불 " + settlement.orders() + "건 · " + settlement.boxes() + "박스　" + PickupFare.display(settlement.won()));
        long selected = items.stream().filter(item -> item.selected).count();
        updatingSelection = true;
        boolean multiple = items.size() >= 2;
        selectAll.setVisibility(multiple ? View.VISIBLE : View.GONE);
        selectAll.setEnabled(multiple);
        selectAll.setChecked(!items.isEmpty() && selected == items.size());
        selectAll.setText(selectAll.isChecked() ? "전체 선택 해제" : "전체 선택");
        updatingSelection = false;
        deleteSelection.setVisibility(multiple ? View.VISIBLE : View.GONE);
        deleteSelection.setEnabled(multiple && selected > 0 && !PickupBatchFlow.active());
        deleteSelection.setAlpha(deleteSelection.isEnabled() ? 1f : .45f);
        long selectedReady = readyEntries().size();
        footer.setText((multiple ? "선택 " + selected + "건 · " : "") + "입력 가능 " + selectedReady
                + "건 · 확인 필요 또는 처리 제외 " + (selected - selectedReady) + "건");
        start.setText(PickupBatch.startLabel(selectedReady));
        start.setContentDescription(start.getText());
        start.setEnabled(selectedReady > 0 && !PickupBatchFlow.active() && !PickupFlow.active());
        ui.action(start, start.isEnabled() ? android.graphics.Color.WHITE : MUTED,
                start.isEnabled() ? BLUE : BORDER, false);
        boolean canAdd = items.size() < PickupBatch.LIMIT;
        direct.setEnabled(canAdd);
        direct.setAlpha(canAdd ? 1f : 0.48f);
        pendingPhotos.setVisibility(session.photoCards.isEmpty() && session.photoNotes.isEmpty() ? View.GONE : View.VISIBLE);
        pendingPhotos.setText("사진 결과 검토" + (session.photoCards.isEmpty() ? "" : " · " + session.photoCards.size() + "건"));
        list.setGravity(items.isEmpty() ? Gravity.CENTER : Gravity.TOP);
        if (items.isEmpty()) emptyList();
        for (int i = 0; i < items.size(); i++) showItem(items.get(i), i, items.size(), issues.get(i));
        scroll.post(() -> scroll.scrollTo(0, previousScroll));
    }

    private void confirmDeleteSelected() {
        if (PickupBatchFlow.active()) return;
        var chosen = session.batch.items().stream().filter(item -> item.selected).toList();
        if (chosen.isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("선택한 " + chosen.size() + "건을 삭제할까요?")
                .setMessage("현재 목록에서만 삭제합니다. 공통 정보와 접수 내역은 유지됩니다.")
                .setNegativeButton("취소", null).setPositiveButton("삭제", (dialog, which) -> {
                    if (PickupBatchFlow.active()) return;
                    session.batch.removeSelected();
                    render();
                }).show();
    }

    private void showHistory() {
        if (PickupBatchFlow.active()) {
            notice("진행 중인 접수의 확인을 마친 뒤 내역을 열어 주세요.");
            return;
        }
        PickupBatchHistory.show(this, values -> {
            var item = new PickupBatchItem();
            values.forEach(item::edit);
            if (!session.batch.add(List.of(item))) {
                notice("최대 20건까지 추가할 수 있습니다.");
                return;
            }
            render();
        });
    }

    private List<PickupBatchFlow.Entry> readyEntries() {
        return session.batch.items().stream().filter(item -> item.selected && session.batch.issues(item).isEmpty())
                .map(item -> PickupBatchFlow.entry(session.batch, item)).filter(PickupBatchFlow::eligible).toList();
    }

    private List<String> listIssues(PickupBatchItem item) {
        var issues = new ArrayList<>(session.batch.issues(item));
        if (requestTooLong(session.batch, item) && !issues.contains("배송요청사항")) issues.add("배송요청사항");
        if (!PickupBatchFlow.eligible(PickupBatchFlow.entry(session.batch, item)) && issues.isEmpty())
            issues.add(PickupBatchFlow.status(item.id).equals("접수 성공") ? "접수 완료"
                    : "실행 상태");
        return issues;
    }

    private boolean requestTooLong(PickupBatch batch, PickupBatchItem item) {
        String value = batch.requestForForm(item);
        return value.length() > PickupCargoTest.REQUEST_MAX_LENGTH && PickupCargoTest.requestOption(value) == null;
    }

    private String issueReason(PickupBatch batch, PickupBatchItem item, String label) {
        String key = PickupBatch.issueKey(label);
        if (key.startsWith("s") || key.startsWith("r")) return batch.contactIssue(item, key);
        if (label.equals("접수 완료")) return "이미 접수한 건으로 다시 실행하지 않습니다.";
        if (label.equals("실행 상태")) return "이전 접수 실행 결과를 확인해 주세요.";
        if (batch.missing(item, label)) return "미입력";
        String reason = switch (key) {
            case "상품명" -> batch.get(item, key).length() > 20 ? "상품명을 20자 이내로 입력해 주세요." : null;
            case "박스 수량" -> PickupFare.quantityIssue(batch.get(item, key));
            case "운임" -> batch.fares(item).issue();
            case "화물가액" -> "화물가액을 10,000원 이상 정확히 입력해 주세요.";
            case "운임구분" -> "선불 또는 착불을 선택해 주세요.";
            case "박스 규격" -> "선택한 규격과 화물중량을 확인해 주세요.";
            case "배송요청사항" -> requestTooLong(batch, item)
                    ? "기타 배송요청사항은 20자까지 입력할 수 있습니다." : null;
            case "중복 후보" -> "같은 수하인·주소·상품·수량의 접수 건이 있습니다.";
            default -> null;
        };
        return reason == null ? "원문과 대조해 값을 확인해 주세요." : reason;
    }

    private void confirmBatchStart() {
        var ready = readyEntries();
        long selected = session.batch.items().stream().filter(item -> item.selected).count();
        if (ready.isEmpty()) return;
        String summary = "선택 " + selected + "건 중 " + ready.size() + "건을 입력합니다. 확인 필요 또는 처리 제외 "
                + (selected - ready.size()) + "건은 건너뜁니다.";
        var included = ready.stream().map(PickupBatchFlow.Entry::id).collect(java.util.stream.Collectors.toSet());
        var review = new StringBuilder(summary);
        var orders = session.batch.items();
        for (int i = 0; i < orders.size(); i++) {
            var item = orders.get(i);
            if (!included.contains(item.id)) continue;
            review.append("\n\n").append(i + 1).append("번 · ").append(title(item));
            if (item.usesCommonSender()) review.append(" · 송하인 공통값");
            review.append("\n").append(appliedCargoLine(item, PickupCargoEditor.AMOUNT));
            review.append("\n").append(appliedCargoLine(item, PickupCargoEditor.REQUEST));
        }
        String reviewMessage = review.toString();
        new AlertDialog.Builder(this).setTitle("접수 방식 선택").setMessage(reviewMessage)
                .setNegativeButton("취소", null)
                .setNeutralButton("전체 자동 접수", (dialog, which) ->
                        new AlertDialog.Builder(this).setTitle("전체 자동 접수 승인")
                                .setMessage("선택한 각 고객의 택배 발송 요청을 확인해 주세요. 승인하면 애드온이 해당 건의 동의를 표시하고 실제 접수합니다.\n\n" + reviewMessage)
                                .setNegativeButton("취소", null)
                                .setPositiveButton("발송 요청 확인 · 자동 접수", (confirm, index) ->
                                        PickupBatchFlow.start(this, ready, true, this::render)).show())
                .setPositiveButton("건별 확인 접수", (dialog, which) ->
                        PickupBatchFlow.start(this, ready, false, this::render))
                .show();
    }

    @Override protected void onResume() {
        super.onResume();
        if (list != null) render();
    }

    private void showItem(PickupBatchItem item, int index, int total, List<String> issues) {
        LinearLayout card = card(list);
        LinearLayout header = row(card);
        if (total >= 2) {
            CheckBox selected = checkbox((index + 1) + "번째 접수 선택");
            selected.setGravity(Gravity.CENTER);
            selected.setPadding(ui.dp(5), 0, 0, 0);
            selected.setChecked(item.selected);
            header.addView(selected, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
            selected.setOnCheckedChangeListener((button, checked) -> { item.selected = checked; render(); });
        }
        String order = String.format(java.util.Locale.ROOT, "%02d", index + 1);
        TextView number = text(header, order, 12, MUTED);
        number.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        var name = text(header, title(item), 14, INK);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setPadding(ui.dp(6), 0, ui.dp(4), 0);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Runnable toggle = () -> { item.expanded = !item.expanded; render(); };
        String runStatus = PickupBatchFlow.status(item.id);
        var state = text(header, runStatus.isEmpty() ? (issues.isEmpty() ? "입력 가능" : "확인 필요")
                : runStatus, 12, runStatus.equals("접수 성공") || runStatus.isEmpty() && issues.isEmpty() ? GREEN : WARNING);
        state.setMaxWidth(ui.dp(66));
        state.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        name.setOnClickListener(v -> toggle.run());
        iconButton(header, item.expanded ? "접수 카드 접기" : "접수 카드 펼치기",
                item.expanded ? R.drawable.ui_chevron_up : R.drawable.ui_chevron, MUTED, toggle);
        text(card, shown(item, "r기본주소") + (session.batch.get(item, "r상세주소").isEmpty() ? "" :
                " " + session.batch.get(item, "r상세주소")), 13, MUTED);
        if (item.usesCommonSender()) {
            String issue = session.batch.commonSenderIssue();
            text(card, issue == null ? "송하인 " + shown(item, "s이름") + " · 공통값" : issue,
                    12, issue == null ? MUTED : WARNING);
        }
        if (!item.expanded) {
            text(card, appliedCargoLine(item, PickupCargoEditor.AMOUNT), 12, MUTED);
            text(card, appliedCargoLine(item, PickupCargoEditor.REQUEST), 12, MUTED);
        }
        if (!item.expanded) for (String issue : issues)
            text(card, issue + " · " + issueReason(session.batch, item, issue), 12, WARNING);
        LinearLayout detail = row(card);
        TextView cargo = text(detail, shown(item, "상품명") + " · " + shown(item, "박스 수량") + "박스 · " + shown(item, "운임구분") + " · " + fareLabel(item), 13, INK);
        cargo.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        cargo.setMinHeight(ui.dp(48));
        cargo.setGravity(Gravity.CENTER_VERTICAL);
        cargo.setContentDescription(order + "번 화물정보 수정 · " + cargo.getText());
        cargo.setFocusable(true);
        cargo.setOnClickListener(view -> edit(item, false, false, true));
        iconButton(detail, "수정", R.drawable.ui_edit, BLUE, () -> edit(item, false, false));
        iconButton(detail, "삭제", R.drawable.ui_trash, RED, () -> new AlertDialog.Builder(this).setTitle("접수 건 삭제")
                .setNegativeButton("취소", null).setPositiveButton("삭제", (box, action) -> {
                    session.batch.remove(item);
                    render();
                }).show());
        if (!item.expanded) return;
        String duplicate = session.batch.duplicate(item);
        if (!duplicate.isEmpty()) button(card, "중복 후보 확인", R.drawable.ui_warning, WARNING, BACKGROUND, () -> new AlertDialog.Builder(this)
                .setMessage("같은 수하인·주소·상품·수량의 접수 건이 있습니다. 별도 건으로 유지할까요?")
                .setNegativeButton("취소", null).setPositiveButton("확인", (box, action) -> {
                    item.reviewedDuplicate = duplicate;
                    render();
                }).show());
        if (total >= 2) {
            LinearLayout actions = row(card);
            Button up = button(actions, "위로", R.drawable.ui_chevron_up, BLUE, BACKGROUND, () -> { session.batch.move(item, -1); render(); });
            up.setContentDescription("위로 이동");
            up.setEnabled(index > 0);
            Button down = button(actions, "아래로", R.drawable.ui_chevron, BLUE, BACKGROUND, () -> { session.batch.move(item, 1); render(); });
            down.setContentDescription("아래로 이동");
            down.setEnabled(index + 1 < total);
        }
        String group = "";
        for (var entry : fields(false).entrySet()) {
            String key = entry.getKey();
            String nextGroup = key.startsWith("s") ? "송하인" : key.startsWith("r") ? "수하인" : "화물정보";
            if (!group.equals(nextGroup)) {
                group = nextGroup;
                if (group.equals("송하인") || group.equals("수하인")) {
                    var actions = row(card);
                    String side = key.substring(0, 1), who = side.equals("s") ? "보내는 사람" : "받는 사람";
                    var heading = text(actions, who, 14, INK);
                    heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
                    heading.setTypeface(null, android.graphics.Typeface.BOLD);
                    iconButton(actions, who + " 수정", R.drawable.ui_edit, BLUE,
                            () -> edit(item, false, false, false, side));
                } else text(card, group, 14, INK).setTypeface(null, android.graphics.Typeface.BOLD);
            }
            String label = key.startsWith("s") || key.startsWith("r") ? entry.getValue().substring(4) : entry.getValue();
            String issueLabel = key.startsWith("s") || key.startsWith("r") ? entry.getValue() : key;
            boolean issue = issues.contains(issueLabel);
            String shown = shown(item, key);
            String origin = session.batch.origin(item, key);
            if (key.equals(PickupFare.TOTAL)) {
                var amounts = session.batch.fares(item);
                if (amounts.reportedTotal().isEmpty() && !amounts.total().isEmpty() && !issue) {
                    shown = PickupFare.display(amounts.total());
                    origin = "박스당 운임 × 수량으로 계산";
                } else if (!amounts.reportedTotal().isEmpty()) {
                    shown = PickupFare.display(amounts.reportedTotal());
                    origin = "명시된 총 운임";
                }
            }
            text(card, label + "  " + shown + "  ·  " + (issue ? issueReason(session.batch, item, issueLabel) : origin),
                    13, issue ? WARNING : MUTED);
        }
    }

    private void edit(PickupBatchItem item, boolean adding, boolean common) {
        edit(item, adding, common, false);
    }

    private void edit(PickupBatchItem item, boolean adding, boolean common, boolean cargoOnly) {
        edit(item, adding, common, cargoOnly, "");
    }

    private void edit(PickupBatchItem item, boolean adding, boolean common, boolean cargoOnly, String partyOnly) {
        edit(item, adding, common, cargoOnly, partyOnly, null);
    }

    private void edit(PickupBatchItem item, boolean adding, boolean common, boolean cargoOnly, String partyOnly, Runnable applied) {
        if (adding && session.batch.items().size() >= PickupBatch.LIMIT) { notice("최대 20건까지 추가할 수 있습니다."); return; }
        String number = common || adding ? "" : String.format(java.util.Locale.ROOT, "%02d번 ", session.batch.items().indexOf(item) + 1);
        var edit = new DashboardSheet(ui, common ? (partyOnly.isEmpty() ? "공통 화물정보" : "공통 송하인 정보")
                : !partyOnly.isEmpty() ? (partyOnly.equals("s") ? "보내는 사람 수정" : "받는 사람 수정")
                : adding ? "직접 접수 추가"
                : number + (cargoOnly ? "화물정보 수정" : "접수 정보 수정"),
                R.drawable.ui_box_add, ui.info, common ? "공통 정보 적용" : "수정 완료");
        if (common) {
            TextView note = text(edit.body, "공통 정보를 변경해도 개별 수정값은 유지됩니다.", 13, ui.muted);
            note.setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8));
            note.setBackground(ui.shape(ui.tonal, 10, false));
            ((LinearLayout.LayoutParams) note.getLayoutParams()).bottomMargin = ui.dp(10);
        }
        if (!common && !adding && !cargoOnly && !item.sourceText.isEmpty())
            button(edit.body, "인식 원문 보기", R.drawable.ui_note, ui.info, ui.tonal, () ->
                    new AlertDialog.Builder(this).setTitle("이 접수 건의 원문")
                            .setMessage(item.sourceText).setPositiveButton("닫기", null).show());
        if (!common && !adding && !cargoOnly && java.util.Arrays.stream(PickupText.PARTY_FIELDS).anyMatch(field ->
                (partyOnly.isEmpty() || partyOnly.equals("s")) && item.uncertain("s" + field)
                        || (partyOnly.isEmpty() || partyOnly.equals("r")) && item.uncertain("r" + field)))
            text(edit.body, "값이 맞으면 해당 항목의 ‘원문 대조 완료’를 누른 뒤 저장하세요.", 13, ui.muted);
        var cargo = partyOnly.isEmpty() ? batchCargoEditor(edit, item, common) : null;
        if (cargo != null && (common || cargoOnly)) cargo.addAll();
        var entries = new LinkedHashMap<String, EditText>();
        var initial = new LinkedHashMap<String, String>();
        var inherit = new LinkedHashMap<String, Boolean>();
        var originalMode = new LinkedHashMap<String, Boolean>();
        var reviewed = new java.util.HashSet<String>();
        var refreshModes = new LinkedHashMap<String, Runnable>();
        boolean senderChoice = !common && !cargoOnly && !partyOnly.equals("r") && item.choosesSender();
        boolean initialCommonSender = senderChoice && item.usesCommonSender();
        boolean[] useCommonSender = {initialCommonSender};
        String section = "";
        for (var entry : fields(common).entrySet()) {
            String key = entry.getKey(), label = entry.getValue();
            if (cargoOnly || !(key.startsWith("s") || key.startsWith("r"))
                    || !partyOnly.isEmpty() && !key.startsWith(partyOnly)) continue;
            String next = key.startsWith("s") ? (common ? "공통 송하인 정보" : "보내는 사람") : "받는 사람";
            if (!section.equals(next)) {
                section = next;
                sectionHeading(edit.body, section,
                        key.startsWith("s") ? R.drawable.ui_person : key.startsWith("r") ? R.drawable.ui_contact : R.drawable.ui_box_add);
                String side = key.substring(0, 1);
                boolean managedSender = senderChoice && side.equals("s");
                LinearLayout slotActions = managedSender ? row(edit.body) : edit.body;
                Button slots = button(slotActions, "고정 송수하주", R.drawable.ui_contact, ui.info, ui.tonal,
                        () -> PickupPartySlots.show(ui, side, () -> {
                            var values = new LinkedHashMap<String, String>();
                            entries.forEach((k, v) -> values.put(k, Boolean.TRUE.equals(inherit.get(k))
                                    ? fallbackValue(item, k) : v.getText().toString().trim()));
                            return values;
                        }, values -> values.forEach((k, v) -> {
                            var input = entries.get(k);
                            if (input == null) return;
                            if (inherit.containsKey(k)) inherit.put(k, false);
                            input.setText(v);
                            if (!common && item.uncertain(k) && !v.isEmpty()
                                    && PickupPartyEdit.valueIssue(k.substring(1), v) == null) reviewed.add(k);
                            refreshModes.get(k).run();
                        })));
                if (managedSender) {
                    equal(slots);
                    var useCommon = checkbox("공통 송하인 사용");
                    useCommon.setText("공통 송하인 사용");
                    useCommon.setMinHeight(ui.dp(48));
                    slotActions.addView(useCommon, new LinearLayout.LayoutParams(0, -2, 1));
                    TextView commonNote = text(edit.body, "", 13, ui.muted);
                    var openCommon = button(edit.body, "공통 정보 열기", R.drawable.ui_settings, ui.info, ui.tonal, null);
                    Runnable refreshSender = () -> {
                        slots.setEnabled(!useCommonSender[0]);
                        commonNote.setVisibility(useCommonSender[0] ? View.VISIBLE : View.GONE);
                        openCommon.setVisibility(useCommonSender[0] ? View.VISIBLE : View.GONE);
                        if (useCommonSender[0]) {
                            String issue = session.batch.commonSenderIssue();
                            commonNote.setText(issue == null ? session.batch.common("s이름") + " · 공통값" : issue);
                            commonNote.setTextColor(issue == null ? ui.muted : ui.warning);
                        }
                        refreshModes.forEach((field, refresh) -> { if (field.startsWith("s")) refresh.run(); });
                    };
                    openCommon.setOnClickListener(v -> edit(null, false, true, false, "s", refreshSender));
                    useCommon.setChecked(initialCommonSender);
                    useCommon.setOnCheckedChangeListener((button, enabled) -> {
                        useCommonSender[0] = enabled;
                        refreshSender.run();
                    });
                    refreshSender.run();
                }
            }
            LinearLayout group = edit.group(edit.body);
            ((LinearLayout.LayoutParams) group.getLayoutParams()).bottomMargin = ui.dp(6);
            LinearLayout caption = row(group);
            TextView fieldTitle = text(caption, label, 14, ui.ink);
            fieldTitle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            boolean address = key.endsWith("주소");
            EditText field = edit.input(group, label, android.text.InputType.TYPE_CLASS_TEXT
                    | (address ? android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0), address ? 2 : 1);
            if (key.contains("전화번호")) field.setRawInputType(android.text.InputType.TYPE_CLASS_PHONE);
            field.setMinHeight(ui.dp(48));
            field.setPadding(ui.dp(12), ui.dp(5), ui.dp(12), ui.dp(5));
            field.setSaveEnabled(false);
            String value = common ? session.batch.common(key) : item.local(key);
            initial.put(key, value);
            field.setText(value);
            entries.put(key, field);
            Runnable updateSource;
            boolean managedSenderField = senderChoice && key.startsWith("s");
            if (!common && key.startsWith("s") && !managedSenderField) {
                boolean useFallback = !item.explicit(key) && !item.uncertain(key);
                inherit.put(key, useFallback);
                originalMode.put(key, useFallback);
                String fallback = fallbackValue(item, key);
                String source = fallbackSource(item, key);
                Button mode = button(caption, "", R.drawable.ui_chevron, ui.info, ui.tonal, null);
                updateSource = () -> {
                    boolean usingFallback = inherit.get(key);
                    String local = !field.getText().toString().isBlank() ? "개별값"
                            : item.uncertain(key) ? "확인 필요" : "개별 · 비움";
                    if (reviewed.contains(key)) local = "사용자 확인";
                    mode.setText(usingFallback ? source : local);
                    mode.setContentDescription(label + " 출처 · " + mode.getText());
                    field.setEnabled(!usingFallback);
                    field.setHint(usingFallback ? (fallback.isEmpty() ? "미입력" : fallback) : "");
                    if (usingFallback) field.clearFocus();
                };
                mode.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle(label)
                        .setSingleChoiceItems(new String[]{"개별값 입력", source.equals("미입력")
                                ? "개별값 해제 · 미입력" : source + " 적용"}, inherit.get(key) ? 1 : 0,
                                (dialog, selected) -> {
                                    inherit.put(key, selected == 1);
                                    reviewed.remove(key);
                                    refreshModes.get(key).run();
                                    dialog.dismiss();
                                }).setNegativeButton("취소", null).show());
            } else {
                TextView source = text(caption, common ? (value.isEmpty() ? "미입력" : "공통값")
                        : session.batch.origin(item, key), 12, ui.muted);
                source.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
                updateSource = () -> source.setText(reviewed.contains(key) ? "사용자 확인"
                        : !field.getText().toString().trim().equals(initial.get(key)) ? "직접 수정"
                        : common ? (value.isEmpty() ? "미입력" : "공통값")
                        : managedSenderField ? (value.isEmpty() ? "미입력" : "직접 입력") : session.batch.origin(item, key));
            }
            TextView reason = text(group, "", 12, ui.warning);
            Button confirm = button(group, "원문 대조 완료", R.drawable.ui_check, ui.info, ui.tonal, () -> {
                reviewed.add(key);
                refreshModes.get(key).run();
            });
            confirm.setContentDescription(label + " 원문 대조 완료");
            Runnable refresh = () -> {
                updateSource.run();
                if (managedSenderField) {
                    group.setVisibility(useCommonSender[0] ? View.GONE : View.VISIBLE);
                    if (useCommonSender[0]) field.clearFocus();
                }
                String draft = field.getText().toString().trim();
                boolean active = !common && !Boolean.TRUE.equals(inherit.get(key))
                        && !(managedSenderField && useCommonSender[0]);
                boolean candidate = active && item.uncertain(key) && draft.equals(initial.get(key)) && !reviewed.contains(key);
                String invalid = active ? PickupPartyEdit.issue(key.substring(1), draft, candidate) : null;
                reason.setText(invalid);
                reason.setVisibility(invalid == null ? View.GONE : View.VISIBLE);
                edit.outline(field, invalid != null);
                confirm.setVisibility(candidate && !draft.isEmpty() && PickupPartyEdit.valueIssue(key.substring(1), draft) == null
                        ? View.VISIBLE : View.GONE);
            };
            refreshModes.put(key, refresh);
            field.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    reviewed.remove(key);
                    refresh.run();
                }
                @Override public void afterTextChanged(android.text.Editable s) {}
            });
            refresh.run();
        }
        if (cargo != null && !common && !cargoOnly) {
            sectionHeading(edit.body, "화물정보", R.drawable.ui_box_add);
            cargo.addAll();
        }
        edit.open(() -> {
            if (cargo != null && !cargo.validateBatch()) return;
            if (senderChoice) item.useCommonSender(useCommonSender[0]);
            for (var entry : entries.entrySet()) {
                String key = entry.getKey(), value = entry.getValue().getText().toString().trim();
                if (common) {
                    if (!value.equals(initial.get(key))) session.batch.setCommon(key, value);
                } else if (Boolean.TRUE.equals(inherit.get(key))) {
                    if (!originalMode.get(key)) item.inherit(key);
                } else if (Boolean.TRUE.equals(originalMode.get(key)) && value.equals(initial.get(key))) {
                    item.edit(key, value);
                } else item.saveContact(key, value, reviewed.contains(key));
            }
            if (cargo != null) cargo.changes((key, field) -> session.batch.saveCargoDraft(item, key, field));
            if (adding && !session.batch.add(List.of(item))) { notice("최대 20건까지 추가할 수 있습니다."); return; }
            edit.dismiss();
            render();
            if (applied != null) applied.run();
        }, () -> senderChoice && useCommonSender[0] != initialCommonSender
                || cargo != null && cargo.dirty() || !reviewed.isEmpty()
                || entries.entrySet().stream().anyMatch(entry -> !entry.getValue().getText().toString().equals(initial.get(entry.getKey())))
                || !inherit.equals(originalMode));
    }

    private PickupCargoEditor batchCargoEditor(DashboardSheet sheet, PickupBatchItem item, boolean common) {
        String weight = common ? session.batch.common("화물중량") : session.batch.get(item, "화물중량");
        return new PickupCargoEditor(sheet, common ? PickupCargoEditor.Scope.COMMON : PickupCargoEditor.Scope.ITEM,
                ui.surface == android.graphics.Color.WHITE ? BACKGROUND : ui.tonal, key -> {
            if (PickupBatch.optionalCargo(key)) return session.batch.optionalCargoDraft(item, key);
            if (common) {
                String saved = session.batch.common(key);
                String initial = saved.isEmpty() ? PickupBatch.DEFAULTS.getOrDefault(key, "") : saved;
                String fallback = key.equals(PickupFare.FIELD) ? PickupFare.defaultFor(session.batch.common(PickupCargoEditor.SIZE))
                        : PickupBatch.DEFAULTS.getOrDefault(key, "");
                if (saved.isEmpty() && key.equals(PickupFare.FIELD)) initial = fallback;
                String source = fallback.isEmpty() ? "미입력" : "기본값";
                return new PickupCargoDraft(initial, saved.isEmpty() ? source : "공통값", fallback, source);
            }
            return new PickupCargoDraft(session.batch.get(item, key), session.batch.origin(item, key),
                    fallbackValue(item, key), fallbackSource(item, key));
        }, weight, false);
    }

    private void sectionHeading(LinearLayout parent, String label, int icon) {
        TextView heading = text(parent, label, 16, ui.ink);
        heading.setPadding(0, ui.dp(11), 0, ui.dp(4));
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setCompoundDrawablePadding(ui.dp(8));
        heading.setCompoundDrawablesRelative(ui.smallIcon(icon, ui.info, 20), null, null, null);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    }

    private String fallbackValue(PickupBatchItem item, String key) {
        String common = session.batch.common(key);
        if (!common.isEmpty()) return common;
        if (!item.shared(key).isEmpty()) return item.shared(key);
        return key.equals(PickupFare.FIELD) ? PickupFare.defaultFor(session.batch.get(item, PickupCargoEditor.SIZE))
                : PickupBatch.DEFAULTS.getOrDefault(key, "");
    }

    private String fallbackSource(PickupBatchItem item, String key) {
        if (!session.batch.common(key).isEmpty() || !item.shared(key).isEmpty()) return "공통값";
        return PickupBatch.DEFAULTS.containsKey(key) ? "기본값" : "미입력";
    }

    private static LinkedHashMap<String, String> fields(boolean common) {
        var fields = new LinkedHashMap<String, String>();
        for (String side : common ? new String[]{"s"} : new String[]{"s", "r"}) {
            for (String field : PickupText.PARTY_FIELDS)
                fields.put(side + field, (side.equals("s") ? "송하인 " : "수하인 ") + field);
        }
        for (String field : PickupBatch.CARGO) fields.put(field, field.equals("화물중량") ? "화물중량 (kg)" : field);
        return fields;
    }

    private String fareLabel(PickupBatchItem item) {
        return PickupFare.cardFare(session.batch.fares(item), session.batch.get(item, "박스 수량"));
    }

    private String title(PickupBatchItem item) { return shown(item, "s이름") + " → " + shown(item, "r이름"); }
    private String appliedCargoLine(PickupBatchItem item, String key) {
        String origin = item.hasEmptyDeliveryMessage() && key.equals(PickupCargoEditor.REQUEST)
                ? "사진 배송메시지 비어 있음" : session.batch.origin(item, key);
        return key + " " + shown(item, key) + " · " + origin;
    }
    private String shown(PickupBatchItem item, String key) {
        String value = key.equals(PickupCargoEditor.REQUEST) ? session.batch.requestForForm(item) : session.batch.get(item, key);
        if (value.isEmpty()) return "미입력";
        if (key.equals("화물가액")) {
            String formatted = PickupFare.display(value);
            if (!formatted.isEmpty()) return formatted;
        }
        return key.equals(PickupFare.FIELD) ? fareLabel(item) : value;
    }
    private void notice(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private LinearLayout column() {
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private LinearLayout row(LinearLayout parent) {
        var layout = new LinearLayout(this);
        layout.setGravity(android.view.Gravity.CENTER_VERTICAL);
        parent.addView(layout, new LinearLayout.LayoutParams(-1, -2));
        return layout;
    }
    private LinearLayout card(LinearLayout parent) {
        LinearLayout layout = column();
        GradientDrawable surface = ui.shape(PAPER, 12, false);
        surface.setStroke(ui.dp(1), BORDER);
        layout.setBackground(surface);
        layout.setPadding(ui.dp(8), ui.dp(2), ui.dp(8), ui.dp(2));
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ui.dp(4);
        params.bottomMargin = ui.dp(4);
        parent.addView(layout, params);
        return layout;
    }
    private TextView text(LinearLayout parent, String value, int size, int color) {
        var view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, ui.dp(3), 0, ui.dp(3));
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }
    private TextView metric(LinearLayout row, String label, int color) {
        LinearLayout cell = column();
        cell.setPadding(0, ui.dp(4), 0, ui.dp(4));
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text(cell, "", 16, color);
        value.setGravity(Gravity.CENTER);
        value.setTypeface(null, android.graphics.Typeface.BOLD);
        text(cell, label, 12, MUTED).setGravity(Gravity.CENTER);
        return value;
    }
    private void emptyList() {
        var icon = new android.widget.ImageView(this);
        icon.setImageDrawable(ui.icon(R.drawable.ui_box_add, BLUE));
        var params = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = ui.dp(7);
        list.addView(icon, params);
        text(list, "등록된 접수 건이 없습니다.", 16, INK).setGravity(Gravity.CENTER);
        text(list, "고객 문자를 붙여넣거나 직접 추가하세요.", 14, MUTED).setGravity(Gravity.CENTER);
    }
    private CheckBox checkbox(String description) {
        CheckBox checkbox = new CheckBox(this);
        checkbox.setMinHeight(ui.dp(48));
        checkbox.setTextColor(INK);
        checkbox.setButtonTintList(new ColorStateList(
                new int[][] {{android.R.attr.state_checked}, {}}, new int[] {BLUE, MUTED}));
        checkbox.setContentDescription(description);
        return checkbox;
    }
    private Button button(LinearLayout parent, String label, int icon, int color, int fill, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        ui.action(button, color, fill, false);
        button.setTextSize(14);
        button.setPadding(ui.dp(6), 0, ui.dp(6), 0);
        button.setCompoundDrawablePadding(ui.dp(4));
        button.setCompoundDrawablesRelative(ui.smallIcon(icon, color, 16), null, null, null);
        button.setBackground(actionBackground(fill));
        if (action != null) button.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(-2, -2);
        params.setMargins(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2));
        parent.addView(button, params);
        return button;
    }
    private RippleDrawable actionBackground(int fill) {
        GradientDrawable shape = ui.shape(fill, 11, false);
        if (fill == PAPER) shape.setStroke(ui.dp(1), BORDER);
        return new RippleDrawable(ColorStateList.valueOf(0x222563EB), shape, ui.shape(PAPER, 11, false));
    }
    private void iconButton(LinearLayout parent, String label, int icon, int color, Runnable action) {
        var button = new android.widget.ImageButton(this);
        button.setImageDrawable(ui.smallIcon(icon, color, 19));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setContentDescription(label);
        button.setBackground(actionBackground(android.graphics.Color.TRANSPARENT));
        button.setOnClickListener(v -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
    }
    private void equal(Button child) {
        var params = (LinearLayout.LayoutParams) child.getLayoutParams();
        params.width = 0;
        params.weight = 1;
        child.setLayoutParams(params);
    }
}
