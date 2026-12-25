package org.delivery.overlaytest;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * The parts of a backup added in 1.4.4: 배송 현황 (daily records and banner settings), 집하 현황 and
 * 착불 관리; 일상 점검 since 1.5.2. Older backups lack some parts, and restoring them leaves those
 * features untouched.
 */
final class BackupExtras {
    private static final String PICKUP = "pickupTally", COD = "cod", DAYS = "deliveryDays",
            DAY_KEY = "deliveryKey", DELIVERY_SETTINGS = "deliverySettings",
            INSPECTION = "inspection", INSPECTION_SETTINGS = "inspectionSettings";
    private static final String[] DELIVERY_SWITCHES = {DeliveryProgressStore.ENABLED,
            DeliveryProgressStore.HIDE_COMPLETED_BANNER, DeliveryProgressStore.DELIVERY_SCREEN_ONLY};

    static JSONObject capture(Context context) throws Exception {
        var settings = AddonState.preferences(context);
        var delivery = new JSONObject();
        for (String key : DELIVERY_SWITCHES)
            if (settings.contains(key)) delivery.put(key, settings.getBoolean(key, false));
        if (settings.contains(DeliveryProgressStore.BACKGROUND_TRANSPARENCY))
            delivery.put(DeliveryProgressStore.BACKGROUND_TRANSPARENCY,
                    settings.getInt(DeliveryProgressStore.BACKGROUND_TRANSPARENCY, DeliveryProgressText.DEFAULT_TRANSPARENCY));
        var store = DeliveryProgressStore.get(context);
        byte[] key = store.exportKey();
        var out = new JSONObject()
                .put(PICKUP, dump(PickupTallyStore.get(context).preferences()))
                .put(COD, dump(CodStore.get(context).preferences()))
                .put(DAYS, store.exportDays())
                .put(DELIVERY_SETTINGS, delivery)
                .put(INSPECTION, dump(context.getSharedPreferences(DailyInspectionActivity.WEB_PREFS, Context.MODE_PRIVATE)))
                .put(INSPECTION_SETTINGS, dump(context.getSharedPreferences(InspectionReminders.PREFS, Context.MODE_PRIVATE)));
        if (key != null) out.put(DAY_KEY, android.util.Base64.encodeToString(key, android.util.Base64.NO_WRAP));
        return out;
    }

    /** Checks shape and size before anything is written. */
    static void validate(JSONObject extra) throws IOException {
        try {
            for (String name : new String[]{PICKUP, COD, INSPECTION, INSPECTION_SETTINGS}) {
                var prefs = extra.optJSONObject(name);
                if (prefs == null) continue;
                for (Iterator<String> keys = prefs.keys(); keys.hasNext(); ) {
                    var value = prefs.getJSONObject(keys.next());
                    if (!Set.of("s", "i", "l", "b", "f").contains(value.getString("t"))) throw new IOException("Invalid value");
                }
            }
            var days = extra.optJSONObject(DAYS);
            if (days != null) {
                if (days.length() > 1000) throw new IOException("Too many days");
                for (Iterator<String> dates = days.keys(); dates.hasNext(); ) {
                    String date = dates.next();
                    DeliveryProgress.Day.read(java.time.LocalDate.parse(date), days.getJSONObject(date));
                }
            }
            var inspection = extra.optJSONObject(INSPECTION);
            var database = inspection == null ? null : inspection.optJSONObject(DailyInspectionActivity.WEB_DB_KEY);
            if (database != null) new JSONObject(database.getString("v"));
            String key = extra.optString(DAY_KEY, "");
            if (!key.isEmpty() && android.util.Base64.decode(key, android.util.Base64.NO_WRAP).length != 32)
                throw new IOException("Invalid key");
        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IOException("Invalid extra", failure);
        }
    }

    static String summary(JSONObject extra) {
        if (extra == null) return "";
        int days = extra.optJSONObject(DAYS) == null ? 0 : extra.optJSONObject(DAYS).length();
        int businesses = 0, pickupDays = 0, cod = 0;
        var pickup = extra.optJSONObject(PICKUP);
        if (pickup != null) {
            for (Iterator<String> keys = pickup.keys(); keys.hasNext(); ) if (keys.next().startsWith("day.")) pickupDays++;
            try {
                var list = pickup.optJSONObject("businesses");
                if (list != null) businesses = new JSONArray(list.getString("v")).length();
            } catch (JSONException ignored) { }
        }
        var ledger = extra.optJSONObject(COD);
        if (ledger != null) {
            try {
                var entries = ledger.optJSONObject(CodStore.ENTRIES);
                if (entries != null) cod = new JSONArray(entries.getString("v")).length();
            } catch (JSONException ignored) { }
        }
        String text = "\n배송 현황  " + days + "일\n집하 현황  업체 " + businesses + "곳 · 기록 " + pickupDays + "일\n착불 관리  "
                + cod + "건";
        var inspection = extra.optJSONObject(INSPECTION);
        if (inspection == null) return text + "\n일상 점검  (1.5.2 이전 백업이라 없음)";
        int records = 0;
        try {
            var database = inspection.optJSONObject(DailyInspectionActivity.WEB_DB_KEY);
            var list = database == null ? null : new JSONObject(database.getString("v")).optJSONObject("records");
            if (list != null) records = list.length();
        } catch (JSONException ignored) { }
        return text + "\n일상 점검  " + records + "일";
    }

    static void restore(Context context, JSONObject extra, boolean merge) throws Exception {
        validate(extra);
        var pickup = extra.optJSONObject(PICKUP);
        if (pickup != null) load(PickupTallyStore.get(context).preferences(), pickup, merge, PickupTallyStore.PREFS);
        var cod = extra.optJSONObject(COD);
        if (cod != null) load(CodStore.get(context).preferences(), cod, merge, CodStore.PREFS);
        var delivery = extra.optJSONObject(DELIVERY_SETTINGS);
        if (delivery != null && !merge) {
            var editor = AddonState.preferences(context).edit();
            for (String key : DELIVERY_SWITCHES) if (delivery.has(key)) editor.putBoolean(key, delivery.getBoolean(key));
            if (delivery.has(DeliveryProgressStore.BACKGROUND_TRANSPARENCY))
                editor.putInt(DeliveryProgressStore.BACKGROUND_TRANSPARENCY,
                        DeliveryProgressText.transparency(delivery.getInt(DeliveryProgressStore.BACKGROUND_TRANSPARENCY)));
            if (!editor.commit()) throw new IOException("Delivery settings write failed");
        }
        var days = extra.optJSONObject(DAYS);
        String key = extra.optString(DAY_KEY, "");
        if (days != null) DeliveryProgressStore.get(context).importDays(days,
                key.isEmpty() ? null : android.util.Base64.decode(key, android.util.Base64.NO_WRAP), merge);
        CodReminder.schedule(context);
        var inspection = extra.optJSONObject(INSPECTION);
        if (inspection != null) load(context.getSharedPreferences(DailyInspectionActivity.WEB_PREFS, Context.MODE_PRIVATE),
                inspection, merge, DailyInspectionActivity.WEB_PREFS);
        var inspectionSettings = extra.optJSONObject(INSPECTION_SETTINGS);
        if (inspectionSettings != null) load(context.getSharedPreferences(InspectionReminders.PREFS, Context.MODE_PRIVATE),
                inspectionSettings, merge, InspectionReminders.PREFS);
        if (inspection != null || inspectionSettings != null) {
            InspectionReminders.reschedule(context);
            InspectionWidget.updateAll(context);
        }
    }

    private static JSONObject dump(SharedPreferences prefs) throws JSONException {
        var out = new JSONObject();
        for (var entry : prefs.getAll().entrySet()) {
            Object value = entry.getValue();
            String type = value instanceof String ? "s" : value instanceof Integer ? "i" : value instanceof Long ? "l"
                    : value instanceof Boolean ? "b" : value instanceof Float ? "f" : null;
            if (type == null) continue;
            out.put(entry.getKey(), new JSONObject().put("t", type).put("v", value));
        }
        return out;
    }

    /**
     * Replace writes the backup's values over a cleared file. Merge keeps what is already here and adds
     * what is missing; the 착불 list is joined by waybill, keeping this phone's copy of a parcel.
     */
    private static void load(SharedPreferences prefs, JSONObject dump, boolean merge, String file) throws Exception {
        var editor = prefs.edit();
        if (!merge) editor.clear();
        var existing = prefs.getAll();
        for (Iterator<String> keys = dump.keys(); keys.hasNext(); ) {
            String key = keys.next();
            var item = dump.getJSONObject(key);
            if (merge && existing.containsKey(key)) {
                if (file.equals(CodStore.PREFS) && key.equals(CodStore.ENTRIES)) {
                    editor.putString(key, joinCod(String.valueOf(existing.get(key)), item.getString("v")));
                } else if (file.equals(DailyInspectionActivity.WEB_PREFS) && key.equals(DailyInspectionActivity.WEB_DB_KEY)) {
                    editor.putString(key, joinInspection(String.valueOf(existing.get(key)), item.getString("v")));
                } else if (file.equals(PickupTallyStore.PREFS) && key.equals("nextId")) {
                    long here = ((Number) existing.get(key)).longValue();
                    long there = item.getLong("v");
                    if (there > here) put(editor, key, item);
                } else if (file.equals(PickupTallyStore.PREFS) && key.equals("businesses")
                        && "[]".equals(String.valueOf(existing.get(key)).trim())) {
                    put(editor, key, item);
                }
                continue;
            }
            put(editor, key, item);
        }
        if (!editor.commit()) throw new IOException("Restore write failed: " + file);
    }

    private static void put(SharedPreferences.Editor editor, String key, JSONObject item) throws JSONException {
        switch (item.getString("t")) {
            case "s" -> editor.putString(key, item.getString("v"));
            case "i" -> editor.putInt(key, item.getInt("v"));
            case "l" -> editor.putLong(key, item.getLong("v"));
            case "b" -> editor.putBoolean(key, item.getBoolean("v"));
            case "f" -> editor.putFloat(key, (float) item.getDouble("v"));
            default -> { }
        }
    }

    private static String joinCod(String here, String there) throws JSONException {
        var mine = new JSONArray(here);
        var seen = new HashSet<String>();
        var out = new ArrayList<JSONObject>();
        for (int i = 0; i < mine.length(); i++) {
            var row = mine.getJSONObject(i);
            seen.add(CodLedger.digits(row.optString("waybill")));
            out.add(row);
        }
        var theirs = new JSONArray(there);
        for (int i = 0; i < theirs.length(); i++) {
            var row = theirs.getJSONObject(i);
            if (seen.add(CodLedger.digits(row.optString("waybill")))) out.add(row);
        }
        return new JSONArray(out).toString();
    }

    /** Adds the backup's inspection days this phone lacks; everything already here stays as it is. */
    static String joinInspection(String here, String there) throws JSONException {
        var mine = here == null || here.trim().isEmpty() ? new JSONObject() : new JSONObject(here);
        var theirs = new JSONObject(there);
        var records = mine.optJSONObject("records");
        if (records == null) mine.put("records", records = new JSONObject());
        var incoming = theirs.optJSONObject("records");
        if (incoming != null) {
            for (Iterator<String> dates = incoming.keys(); dates.hasNext(); ) {
                String date = dates.next();
                if (!records.has(date)) records.put(date, incoming.get(date));
            }
        }
        var profile = mine.optJSONObject("profile");
        if ((profile == null || profile.length() == 0) && theirs.optJSONObject("profile") != null)
            mine.put("profile", theirs.getJSONObject("profile"));
        if (mine.optString("signatureData", "").isEmpty() && !theirs.optString("signatureData", "").isEmpty())
            mine.put("signatureData", theirs.getString("signatureData"));
        if (mine.optJSONObject("settings") == null && theirs.optJSONObject("settings") != null)
            mine.put("settings", theirs.getJSONObject("settings"));
        return mine.toString();
    }

    private BackupExtras() {}
}
