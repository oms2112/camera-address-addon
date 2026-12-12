package org.delivery.overlaytest;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

final class AddressAliasStore {
    static final String KEY = "addressAliases";
    static final String SEED_REMOVED = "addressAliasSeedRemoved";

    static List<AddressAliases.Entry> read(SharedPreferences settings) {
        List<AddressAliases.Entry> entries = new ArrayList<>();
        String stored = settings.getString(KEY, null);
        if (stored == null) return entries;
        try {
            JSONArray rows = new JSONArray(stored);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                entries.add(new AddressAliases.Entry(row.getString("name"), row.optString("parcel"), row.optString("road"), row.optInt("dongDigits", -1)));
            }
        } catch (JSONException malformed) {
            return new ArrayList<>();
        }
        return entries;
    }

    static void removeOldSeed(SharedPreferences settings) {
        if (settings.getBoolean(SEED_REMOVED, false)) return;
        List<AddressAliases.Entry> entries = read(settings);
        AddressAliases.Entry seed = new AddressAliases.Entry("풍림2차", "월곶동1010-1", "월곶중앙로14번길87");
        SharedPreferences.Editor editor = settings.edit().putBoolean(SEED_REMOVED, true);
        if (entries.remove(seed)) editor.putString(KEY, encode(entries));
        editor.apply();
    }

    static void save(SharedPreferences settings, List<AddressAliases.Entry> entries) {
        settings.edit().putString(KEY, encode(entries)).putBoolean(SEED_REMOVED, true).apply();
    }

    private static String encode(List<AddressAliases.Entry> entries) {
        JSONArray rows = new JSONArray();
        try {
            for (AddressAliases.Entry entry : entries) {
                rows.put(new JSONObject().put("name", entry.name()).put("parcel", entry.parcel()).put("road", entry.road()).put("dongDigits", entry.dongDigits()));
            }
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return rows.toString();
    }
}
