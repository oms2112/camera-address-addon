package org.delivery.overlaytest;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

final class AddressErrors {
    private static final String KEY = "addressErrors";
    private static final long RETENTION_MS = 7 * 24 * 60 * 60 * 1000L;
    private static final int LIMIT = 30;
    record Entry(long time, String address, String reason) {}

    static List<Entry> read(SharedPreferences settings) {
        List<Entry> entries = new ArrayList<>();
        long cutoff = System.currentTimeMillis() - RETENTION_MS;
        try {
            JSONArray stored = new JSONArray(settings.getString(KEY, "[]"));
            for (int i = 0; i < stored.length(); i++) {
                JSONArray row = stored.optJSONArray(i);
                if (row != null && row.optLong(0) >= cutoff) {
                    entries.add(new Entry(row.optLong(0), row.optString(1), row.optString(2)));
                }
            }
            if (entries.size() != stored.length()) save(settings, entries);
        } catch (JSONException invalid) {
            clear(settings);
        }
        return entries;
    }

    static void record(SharedPreferences settings, String address, String reason) {
        List<Entry> entries = read(settings);
        long now = System.currentTimeMillis();
        if (entries.stream().anyMatch(entry -> now - entry.time() < 30_000
                && address.equals(entry.address()) && reason.equals(entry.reason()))) return;
        entries.add(0, new Entry(now, address, reason));
        if (entries.size() > LIMIT) entries.remove(LIMIT);
        save(settings, entries);
    }

    private static void save(SharedPreferences settings, List<Entry> entries) {
        JSONArray rows = new JSONArray();
        for (Entry entry : entries) {
            rows.put(new JSONArray().put(entry.time()).put(entry.address()).put(entry.reason()));
        }
        settings.edit().putString(KEY, rows.toString()).apply();
    }

    static void clear(SharedPreferences settings) {
        settings.edit().remove(KEY).apply();
    }

    private AddressErrors() {}
}
