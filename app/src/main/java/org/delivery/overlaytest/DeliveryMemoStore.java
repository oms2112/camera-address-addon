package org.delivery.overlaytest;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

final class DeliveryMemoStore {
    static final String KEY = "deliveryMemos";

    static List<DeliveryMemo> read(SharedPreferences settings) {
        List<DeliveryMemo> memos = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(settings.getString(KEY, "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                if (row == null) continue;
                String dong = row.optString("dong");
                String room = row.optString("room");
                String text = row.optString("text");
                if (DeliveryMemo.validNumbers(dong, room) && !text.trim().isEmpty()) {
                    memos.add(new DeliveryMemo(row.optString("building"), dong, room, text));
                }
            }
        } catch (JSONException malformed) {
            return new ArrayList<>();
        }
        return memos;
    }

    static void save(SharedPreferences settings, List<DeliveryMemo> memos) {
        JSONArray data = new JSONArray();
        try {
            for (DeliveryMemo memo : memos) {
                data.put(new JSONObject().put("building", memo.building()).put("dong", memo.dong())
                        .put("room", memo.room()).put("text", memo.text()));
            }
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
        settings.edit().putString(KEY, data.toString()).apply();
    }

    private DeliveryMemoStore() {}
}
