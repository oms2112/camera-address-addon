package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

final class PickupBatchHistory {
    static final int JOB = 4176;
    private static final long RETENTION = TimeUnit.DAYS.toMillis(7);
    private static final int MAXIMUM_BYTES = 8 * 1024 * 1024;

    record Receipt(String id, long when, String actualFare, Map<String, String> values) {
        String label() {
            return time(when) + " · " + values.get("s이름") + " → " + values.get("r이름")
                    + "\n" + values.getOrDefault("상품명", "") + " · " + PickupFare.display(actualFare) + " · 접수 성공";
        }

        boolean matches(String query) {
            if (query.isEmpty()) return true;
            String digits = query.replaceAll("[^0-9]", "");
            for (String side : new String[]{"s", "r"}) {
                if (values.getOrDefault(side + "이름", "").toLowerCase(Locale.ROOT).contains(query)) return true;
                if (!digits.isEmpty() && query.matches("[0-9 .-]+")) {
                    for (int phone = 1; phone <= 2; phone++)
                        if (values.getOrDefault(side + "전화번호" + phone, "").replaceAll("[^0-9]", "")
                                .contains(digits)) return true;
                }
            }
            return false;
        }

        String detail() {
            var text = new StringBuilder(time(when)).append(" · 접수 성공");
            for (String side : new String[]{"s", "r"}) {
                text.append("\n\n").append(side.equals("s") ? "보내는 사람" : "받는 사람");
                for (String field : PickupText.PARTY_FIELDS) {
                    String value = values.getOrDefault(side + field, "");
                    if (!value.isEmpty()) text.append('\n').append(field).append("  ").append(value);
                }
            }
            text.append("\n\n화물정보");
            for (String key : PickupBatch.CARGO) {
                String value = values.getOrDefault(key, "");
                if (key.equals(PickupFare.FIELD)) value = PickupFare.display(value);
                if (!value.isEmpty()) text.append('\n').append(key).append("  ").append(value);
            }
            if (!actualFare.isEmpty()) text.append("\n양식 운임  ").append(PickupFare.display(actualFare));
            return text.toString();
        }
    }

    static synchronized void append(Context context, PickupBatchFlow.Entry entry, String actualFare) throws Exception {
        var receipts = new ArrayList<>(load(context));
        if (receipts.stream().anyMatch(item -> item.id().equals(entry.id()))) return;
        var draft = entry.draft();
        var values = new LinkedHashMap<String, String>();
        for (int i = 0; i < draft.people().length; i++)
            values.put((i < 3 ? "s" : "r") + PickupText.PARTY_FIELDS[i % 3], draft.people()[i]);
        values.put("s기본주소", draft.senderBase());
        values.put("s상세주소", draft.senderDetail());
        values.put("r기본주소", draft.recipientBase());
        values.put("r상세주소", draft.recipientDetail());
        values.put("상품명", draft.item());
        values.put("화물가액", draft.amount());
        values.put("배송요청사항", draft.request());
        values.put("박스 수량", draft.quantity());
        values.put("박스 규격", draft.size());
        values.put("신선식품", draft.fresh() ? "예" : "아니오");
        values.put("배송 유형", draft.special() ? "특화" : "일반");
        values.put("운임구분", draft.cash() ? "착불" : "선불");
        values.put(PickupFare.FIELD, draft.fare());
        receipts.add(0, new Receipt(entry.id(), System.currentTimeMillis(), actualFare, values));
        write(context, receipts);
        schedule(context);
    }

    static synchronized List<Receipt> load(Context context) throws Exception {
        var file = store(context);
        if (!file.exists()) return List.of();
        var list = new JSONArray(file.read());
        var receipts = new ArrayList<Receipt>();
        long cutoff = System.currentTimeMillis() - RETENTION;
        for (int i = 0; i < list.length(); i++) {
            var record = list.getJSONObject(i);
            long time = record.getLong("time");
            if (time <= cutoff) continue;
            var fields = record.getJSONObject("values");
            var values = new LinkedHashMap<String, String>();
            var keys = fields.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                values.put(key, fields.getString(key));
            }
            receipts.add(new Receipt(record.getString("id"), time, record.getString("fare"), values));
        }
        if (receipts.size() != list.length()) write(context, receipts);
        return List.copyOf(receipts);
    }

    private static synchronized void delete(Context context, String id) throws Exception {
        var receipts = new ArrayList<>(load(context));
        if (receipts.removeIf(item -> item.id().equals(id))) write(context, receipts);
    }

    private static synchronized void deleteAll(Context context) {
        store(context).clear();
        if (store(context).exists()) throw new IllegalStateException("history deletion");
    }

    private static void write(Context context, List<Receipt> receipts) throws Exception {
        var file = store(context);
        if (receipts.isEmpty()) {
            file.clear();
            return;
        }
        var data = new JSONArray();
        for (Receipt receipt : receipts) {
            data.put(new JSONObject().put("id", receipt.id()).put("time", receipt.when())
                    .put("fare", receipt.actualFare()).put("values", new JSONObject(receipt.values())));
        }
        file.write(data.toString());
    }

    private static PickupBatchJournal store(Context context) {
        return new PickupBatchJournal(context, "pickup-history-7d", MAXIMUM_BYTES);
    }

    private static void schedule(Context context) {
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null && scheduler.getPendingJob(JOB) == null)
            scheduler.schedule(new JobInfo.Builder(JOB, new ComponentName(context, MaintenanceJob.class))
                    .setPeriodic(TimeUnit.HOURS.toMillis(6)).setPersisted(true).build());
    }

    static void show(Activity activity, Consumer<Map<String, String>> loadIntoDraft) {
        var ui = new DashboardUi(activity);
        var box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        var search = new EditText(activity);
        search.setSingleLine(true);
        search.setSaveEnabled(false);
        search.setHint("이름 또는 전화번호");
        ui.input(search);
        box.addView(search);
        var list = new ListView(activity);
        box.addView(list, new LinearLayout.LayoutParams(-1, ui.dp(280)));
        var filtered = new ArrayList<Receipt>();
        Runnable refresh = () -> {
            filtered.clear();
            try {
                String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
                for (Receipt receipt : load(activity)) if (receipt.matches(query)) filtered.add(receipt);
                schedule(activity);
            } catch (Exception unavailable) { toast(activity, "접수 내역을 읽지 못했습니다."); }
            list.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1,
                    filtered.stream().map(Receipt::label).toList()));
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refresh.run(); }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        var dialog = new AlertDialog.Builder(activity).setTitle("7일 접수 내역").setView(box)
                .setNegativeButton("닫기", null).setNeutralButton("전체 삭제", null).create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= filtered.size()) return;
            Receipt receipt = filtered.get(position);
            new AlertDialog.Builder(activity).setTitle("접수 상세정보").setMessage(receipt.detail())
                    .setNeutralButton("복사", (d, which) -> copy(activity, receipt))
                    .setNegativeButton("삭제", (d, which) -> new AlertDialog.Builder(activity)
                            .setMessage("기기에서 이 접수 내역을 삭제할까요? 스마일 마스터의 실제 접수는 유지됩니다.")
                            .setNegativeButton("취소", null).setPositiveButton("삭제", (yes, index) -> {
                                try { delete(activity, receipt.id()); refresh.run(); }
                                catch (Exception unavailable) { toast(activity, "접수 내역을 삭제하지 못했습니다."); }
                            }).show())
                    .setPositiveButton("신규 작성", (d, which) -> new AlertDialog.Builder(activity)
                            .setMessage("기존 접수는 유지됩니다. 같은 정보를 새 초안으로 불러올까요?")
                            .setNegativeButton("취소", null).setPositiveButton("불러오기", (yes, index) -> {
                                loadIntoDraft.accept(receipt.values());
                                dialog.dismiss();
                            }).show()).show();
        });
        refresh.run();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setTitle("기기 내 접수 내역 전체 삭제")
                .setMessage("검색 결과와 관계없이 기기의 접수 내역을 모두 삭제합니다. 스마일 마스터의 실제 접수는 유지됩니다.")
                .setNegativeButton("취소", null).setPositiveButton("전체 삭제", (yes, which) -> {
                    try { deleteAll(activity); search.setText(""); refresh.run(); }
                    catch (Exception unavailable) { toast(activity, "접수 내역을 삭제하지 못했습니다."); }
                }).show());
    }

    private static void copy(Activity activity, Receipt receipt) {
        var clipboard = activity.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        var clip = ClipData.newPlainText("접수 상세정보", receipt.detail());
        var extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        clip.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(clip);
        toast(activity, "접수 상세정보를 복사했습니다.");
    }

    private static String time(long timestamp) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(new Date(timestamp));
    }

    private static void toast(Activity activity, String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }

    private PickupBatchHistory() {}
}
