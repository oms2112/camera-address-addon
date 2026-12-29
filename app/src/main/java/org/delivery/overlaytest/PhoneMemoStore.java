package org.delivery.overlaytest;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Kept apart from the address memos: these last one day, so they are not part of the settings backup. */
final class PhoneMemoStore {
    static final String KEY = "phoneMemos";

    static String today() { return DeliveryProgress.date(System.currentTimeMillis()).toString(); }

    static List<PhoneMemo> read(SharedPreferences settings) {
        List<PhoneMemo> memos = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(settings.getString(KEY, "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                if (row != null) memos.add(new PhoneMemo(row.optString("tail"), row.optString("text"), row.optString("date")));
            }
        } catch (JSONException malformed) {
            return new ArrayList<>();
        }
        return new ArrayList<>(PhoneMemo.ofDay(memos, today()));
    }

    /** Removes the notes of earlier days from the phone as well. */
    static void purge(SharedPreferences settings) {
        if (!settings.contains(KEY)) return;
        var left = read(settings);
        try {
            if (new JSONArray(settings.getString(KEY, "[]")).length() == left.size()) return;
        } catch (JSONException malformed) { /* Rewritten below. */ }
        save(settings, left);
    }

    static void save(SharedPreferences settings, List<PhoneMemo> memos) {
        if (memos.isEmpty()) {
            settings.edit().remove(KEY).apply();
            return;
        }
        JSONArray data = new JSONArray();
        try {
            for (var memo : memos) data.put(new JSONObject().put("tail", memo.tail()).put("text", memo.text())
                    .put("date", memo.date()));
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
        settings.edit().putString(KEY, data.toString()).apply();
    }

    private PhoneMemoStore() {}
}
