package org.delivery.overlaytest;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Device-local business list and daily pickup counts. */
final class PickupTallyStore {
    static final String PREFS = "pickup_tally";
    static final String ENABLED = "enabled", COLLAPSED = "collapsed", TRANSPARENCY = "transparency",
            AUTO_COMPUTER = "autoComputerTab";
    private static final String BUSINESSES = "businesses", NEXT_ID = "nextId", DAY = "day.";
    private static final int KEEP_DAYS = 400;
    private final SharedPreferences prefs;

    private PickupTallyStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static PickupTallyStore get(Context context) { return new PickupTallyStore(context); }

    SharedPreferences preferences() { return prefs; }

    static LocalDate today() { return DeliveryProgress.date(System.currentTimeMillis()); }

    boolean enabled() { return prefs.getBoolean(ENABLED, true); }
    void setEnabled(boolean enabled) { prefs.edit().putBoolean(ENABLED, enabled).apply(); }
    /** Opens 집하완료 on 전산집하 instead of 일반집하. Off unless the driver turns it on. */
    boolean autoComputerTab() { return prefs.getBoolean(AUTO_COMPUTER, false); }
    void setAutoComputerTab(boolean on) { prefs.edit().putBoolean(AUTO_COMPUTER, on).apply(); }
    int transparency() {
        return DeliveryProgressText.transparency(prefs.getInt(TRANSPARENCY, DeliveryProgressText.DEFAULT_TRANSPARENCY));
    }
    void setTransparency(int value) { prefs.edit().putInt(TRANSPARENCY, value).apply(); }
    boolean collapsed() { return prefs.getBoolean(COLLAPSED, false); }
    void setCollapsed(boolean collapsed) { prefs.edit().putBoolean(COLLAPSED, collapsed).apply(); }

    List<PickupTally.Business> businesses() {
        try {
            return PickupTally.businessesFrom(new JSONArray(prefs.getString(BUSINESSES, "[]")));
        } catch (JSONException broken) {
            return new ArrayList<>();
        }
    }

    void saveBusinesses(List<PickupTally.Business> list) {
        try {
            prefs.edit().putString(BUSINESSES, PickupTally.businessesJson(list).toString()).apply();
        } catch (JSONException ignored) { /* Names are plain strings. */ }
    }

    String newId() {
        int next = prefs.getInt(NEXT_ID, 1);
        prefs.edit().putInt(NEXT_ID, next + 1).apply();
        return "b" + next;
    }

    PickupTally.Day day(LocalDate date) {
        String raw = prefs.getString(DAY + date, null);
        if (raw == null) return new PickupTally.Day(date.toString());
        try {
            return PickupTally.Day.fromJson(date.toString(), new JSONObject(raw));
        } catch (JSONException broken) {
            return new PickupTally.Day(date.toString());
        }
    }

    void save(PickupTally.Day day) {
        var edit = prefs.edit();
        try {
            if (day.isEmpty()) edit.remove(DAY + day.date);
            else edit.putString(DAY + day.date, day.toJson().toString());
        } catch (JSONException ignored) {
            return;
        }
        LocalDate oldest = today().minusDays(KEEP_DAYS);
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(DAY)) continue;
            try {
                if (LocalDate.parse(key.substring(DAY.length())).isBefore(oldest)) edit.remove(key);
            } catch (RuntimeException broken) {
                edit.remove(key);
            }
        }
        edit.apply();
    }

    /** Saved days, newest first. */
    List<PickupTally.Day> history() {
        var dates = new ArrayList<LocalDate>();
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(DAY)) continue;
            try { dates.add(LocalDate.parse(key.substring(DAY.length()))); }
            catch (RuntimeException ignored) { /* Skip a malformed key. */ }
        }
        dates.sort((a, b) -> b.compareTo(a));
        var days = new ArrayList<PickupTally.Day>();
        for (var date : dates) {
            var day = day(date);
            if (!day.isEmpty()) days.add(day);
        }
        return days;
    }
}
