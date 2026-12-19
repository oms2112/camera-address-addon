package org.delivery.overlaytest;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Device-local 착불 ledger. Customer details stay on the phone and leave it only in the driver's own text. */
final class CodStore {
    static final String PREFS = "cod_ledger";
    static final String ENTRIES = "entries", BUTTON = "trackButton", OVERDUE = "overdueDays",
            BANK = "bank", ACCOUNT = "account", HOLDER = "holder", ALARM = "alarm", ALARM_HOUR = "alarmHour";
    private static final int KEEP_PAID_DAYS = 400;
    private final SharedPreferences prefs;

    private CodStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static CodStore get(Context context) { return new CodStore(context); }

    SharedPreferences preferences() { return prefs; }

    static LocalDate today() { return DeliveryProgress.date(System.currentTimeMillis()); }

    List<CodLedger.Entry> entries() {
        var out = new ArrayList<CodLedger.Entry>();
        try {
            var rows = new JSONArray(prefs.getString(ENTRIES, "[]"));
            for (int i = 0; i < rows.length(); i++) out.add(CodLedger.Entry.fromJson(rows.getJSONObject(i)));
        } catch (JSONException broken) {
            return out;
        }
        return out;
    }

    void save(List<CodLedger.Entry> entries) {
        String cutoff = today().minusDays(KEEP_PAID_DAYS).toString();
        var rows = new JSONArray();
        try {
            for (var e : entries) {
                if (e.paid() && e.collected().compareTo(cutoff) < 0) continue;
                rows.put(e.toJson());
            }
        } catch (JSONException impossible) {
            return;
        }
        prefs.edit().putString(ENTRIES, rows.toString()).apply();
    }

    boolean buttonEnabled() { return prefs.getBoolean(BUTTON, true); }
    void setButtonEnabled(boolean on) { prefs.edit().putBoolean(BUTTON, on).apply(); }
    int overdueDays() { return Math.max(1, Math.min(prefs.getInt(OVERDUE, 3), 60)); }
    void setOverdueDays(int days) { prefs.edit().putInt(OVERDUE, Math.max(1, Math.min(days, 60))).apply(); }
    boolean alarmEnabled() { return prefs.getBoolean(ALARM, false); }
    void setAlarmEnabled(boolean on) { prefs.edit().putBoolean(ALARM, on).apply(); }
    int alarmHour() { return Math.floorMod(prefs.getInt(ALARM_HOUR, 18), 24); }
    void setAlarmHour(int hour) { prefs.edit().putInt(ALARM_HOUR, Math.floorMod(hour, 24)).apply(); }
    String bank() { return prefs.getString(BANK, ""); }
    String account() { return prefs.getString(ACCOUNT, ""); }
    String holder() { return prefs.getString(HOLDER, ""); }
    void setPayee(String bank, String account, String holder) {
        prefs.edit().putString(BANK, bank.trim()).putString(ACCOUNT, account.trim()).putString(HOLDER, holder.trim()).apply();
    }
}
