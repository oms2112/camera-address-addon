package org.delivery.overlaytest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Pickup counts per business for one day. Counts only: no waybill is ever kept. */
final class PickupTally {
    static final String RETURN = "return", OTHER = "other";
    static final String RETURN_NAME = "반품", OTHER_NAME = "기타 집하";
    private static final Pattern NUMBERING = Pattern.compile("^\\s*(?:\\d{1,3}\\s*[.)．]|[-•·*])\\s*");

    record Business(String id, String name) {}

    static final class Day {
        final String date;
        final Map<String,Integer> counts = new LinkedHashMap<>();
        final Map<String,String> names = new LinkedHashMap<>();
        /** Businesses finished today (saved or marked 집하없음), in finishing order. */
        final List<String> done = new ArrayList<>();
        final Set<String> none = new LinkedHashSet<>();

        Day(String date) { this.date = date; }

        int count(String key) { return counts.getOrDefault(key, 0); }

        int total() {
            int sum = 0;
            for (int value : counts.values()) sum += value;
            return sum;
        }

        boolean isDone(String id) { return done.contains(id); }
        boolean isNone(String id) { return none.contains(id); }
        boolean isEmpty() { return counts.isEmpty() && done.isEmpty() && none.isEmpty(); }

        /** Adds a confirmed send. Saves add up: 1 then 3 is 4. */
        void add(String key, String name, int count) {
            if (count <= 0) return;
            counts.merge(key, count, Integer::sum);
            names.put(key, name);
            if (business(key)) finish(key);
        }

        void markNone(String id, String name) {
            names.put(id, name);
            finish(id);
            none.add(id);
        }

        /** Back to the open part of the banner; the saved count stays. */
        void reopen(String id) {
            done.remove(id);
            none.remove(id);
        }

        /**
         * A correction from the 집하 현황 screen. A business set to 0 goes back to 미완료, so a day never
         * shows a finished business with nothing collected and no 집하없음.
         */
        void setCount(String key, String name, int count) {
            names.put(key, name);
            if (count <= 0) {
                counts.remove(key);
                if (business(key)) reopen(key);
            } else {
                counts.put(key, count);
                if (business(key)) finish(key);
            }
        }

        /** 집하없음 chosen on the 집하 현황 screen: any count is dropped. */
        void setNone(String id, String name) {
            counts.remove(id);
            markNone(id, name);
        }

        private void finish(String id) {
            none.remove(id);
            done.remove(id);
            done.add(id);
        }

        JSONObject toJson() throws JSONException {
            var json = new JSONObject();
            var countJson = new JSONObject();
            for (var e : counts.entrySet()) countJson.put(e.getKey(), e.getValue());
            var nameJson = new JSONObject();
            for (var e : names.entrySet()) nameJson.put(e.getKey(), e.getValue());
            json.put("counts", countJson);
            json.put("names", nameJson);
            json.put("done", new JSONArray(done));
            json.put("none", new JSONArray(new ArrayList<>(none)));
            return json;
        }

        static Day fromJson(String date, JSONObject json) {
            var day = new Day(date);
            if (json == null) return day;
            var countJson = json.optJSONObject("counts");
            if (countJson != null) for (var it = countJson.keys(); it.hasNext();) {
                String key = it.next();
                int value = countJson.optInt(key, 0);
                if (value > 0) day.counts.put(key, value);
            }
            var nameJson = json.optJSONObject("names");
            if (nameJson != null) for (var it = nameJson.keys(); it.hasNext();) {
                String key = it.next();
                day.names.put(key, nameJson.optString(key, ""));
            }
            var doneJson = json.optJSONArray("done");
            if (doneJson != null) for (int i = 0; i < doneJson.length(); i++) {
                String id = doneJson.optString(i, null);
                if (id != null && !day.done.contains(id)) day.done.add(id);
            }
            var noneJson = json.optJSONArray("none");
            if (noneJson != null) for (int i = 0; i < noneJson.length(); i++) {
                String id = noneJson.optString(i, null);
                if (id != null) day.none.add(id);
            }
            return day;
        }
    }

    static boolean business(String key) { return !RETURN.equals(key) && !OTHER.equals(key); }

    static String name(String key, Day day, List<Business> list) {
        if (RETURN.equals(key)) return RETURN_NAME;
        if (OTHER.equals(key)) return OTHER_NAME;
        for (var business : list) if (business.id().equals(key)) return business.name();
        String saved = day == null ? null : day.names.get(key);
        return saved == null || saved.isEmpty() ? "삭제한 업체" : saved;
    }

    /** Open businesses in the driver's order, then finished ones in finishing order. */
    static List<Business> bannerOrder(List<Business> list, Day day) {
        var open = new ArrayList<Business>();
        var byId = new LinkedHashMap<String,Business>();
        for (var business : list) {
            byId.put(business.id(), business);
            if (!day.isDone(business.id())) open.add(business);
        }
        for (String id : day.done) {
            var business = byId.get(id);
            if (business != null) open.add(business);
        }
        return open;
    }

    /** Names from pasted lines such as "1. 가나상사"; blank lines, numbering and duplicates are dropped. */
    static List<String> parseNames(String text, List<Business> existing) {
        var seen = new LinkedHashSet<String>();
        for (var business : existing) seen.add(business.name());
        var names = new ArrayList<String>();
        if (text == null) return names;
        for (String line : text.split("\\R")) {
            String name = NUMBERING.matcher(line).replaceFirst("").replaceAll("\\s+", " ").trim();
            if (name.length() > 40) name = name.substring(0, 40).trim();
            if (!name.isEmpty() && seen.add(name)) names.add(name);
        }
        return names;
    }

    static JSONArray businessesJson(List<Business> list) throws JSONException {
        var array = new JSONArray();
        for (var business : list) array.put(new JSONObject().put("id", business.id()).put("name", business.name()));
        return array;
    }

    static List<Business> businessesFrom(JSONArray array) {
        var list = new ArrayList<Business>();
        if (array == null) return list;
        for (int i = 0; i < array.length(); i++) {
            var item = array.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id", ""), name = item.optString("name", "");
            if (!id.isEmpty() && !name.isEmpty()) list.add(new Business(id, name));
        }
        return list;
    }

    /** One business (or 반품 / 기타) over a period. */
    record PeriodRow(String key, String name, int count, int doneDays, int noneDays, int order) {
        /** Pickups per checked day: days with a pickup plus days marked 집하없음. */
        double average() {
            int visits = doneDays + noneDays;
            return visits == 0 ? 0 : (double) count / visits;
        }
    }

    record Period(int total, int completions, int recordedDays, List<PeriodRow> rows) {}

    /** Totals for the days from {@code from} to {@code to}, inclusive (ISO dates). */
    static Period period(List<Day> days, String from, String to, List<Business> list) {
        var rows = new LinkedHashMap<String,int[]>();
        var names = new LinkedHashMap<String,String>();
        for (var business : list) {
            rows.put(business.id(), new int[3]);
            names.put(business.id(), business.name());
        }
        int total = 0, completions = 0, recorded = 0;
        for (var day : days) {
            if (day.date.compareTo(from) < 0 || day.date.compareTo(to) > 0 || day.isEmpty()) continue;
            recorded++;
            var keys = new LinkedHashSet<String>(day.counts.keySet());
            keys.addAll(day.none);
            for (String key : keys) {
                if (!business(key)) continue;
                var row = rows.computeIfAbsent(key, k -> new int[3]);
                names.putIfAbsent(key, name(key, day, list));
                int count = day.count(key);
                row[0] += count;
                if (count > 0) { row[1]++; completions++; }
                else if (day.isNone(key)) row[2]++;
            }
            for (String key : new String[]{RETURN, OTHER}) {
                int count = day.count(key);
                if (count == 0) continue;
                var row = rows.computeIfAbsent(key, k -> new int[3]);
                row[0] += count;
                row[1]++;
            }
            total += day.total();
        }
        var result = new ArrayList<PeriodRow>();
        int order = 0;
        for (var e : rows.entrySet()) {
            String key = e.getKey();
            if (!business(key)) continue;
            int[] v = e.getValue();
            result.add(new PeriodRow(key, names.getOrDefault(key, "삭제한 업체"), v[0], v[1], v[2], ++order));
        }
        for (String key : new String[]{RETURN, OTHER}) {
            int[] v = rows.getOrDefault(key, new int[3]);
            result.add(new PeriodRow(key, RETURN.equals(key) ? RETURN_NAME : OTHER_NAME, v[0], v[1], 0, ++order));
        }
        return new Period(total, completions, recorded, result);
    }

    /**
     * One send on Smile Master's 전산집하. The count comes from its own confirm dialog and is saved
     * only on its success toast. SM비서 never presses 전송 or 예.
     */
    static final class Send {
        static final long ARM_MS = 3_000;
        record Commit(String key, int count) {}

        private String selected, choice;
        private boolean dismissed, dialogVisible;
        private int dialogCount = -1;
        private long dialogGoneAt = -1, committedAt = Long.MIN_VALUE / 2;

        String selected() { return selected; }
        String choice() { return choice; }

        void select(String id) {
            selected = Objects.equals(selected, id) ? null : id;
            if (selected != null) choice = null;
        }

        /** 반품 or 기타 for a send with no business selected. */
        void choose(String key) {
            choice = key;
            dismissed = false;
        }

        /** 취소 on the question: the driver picks a business, or 예 saves under 기타. */
        void dismiss() { dismissed = true; }

        void forget(String id) { if (Objects.equals(selected, id)) selected = null; }

        /** A read of the 전산집하 screen: whether Smile Master's confirm dialog shows, and its count. */
        void observe(boolean dialog, int count, long now) {
            // The dialog that was just sent can linger for a read or two after the toast.
            if (dialog && now - committedAt < 1_500) return;
            if (dialog) {
                dialogVisible = true;
                if (count > 0) dialogCount = count;
                dialogGoneAt = -1;
                return;
            }
            if (dialogVisible) {
                dialogVisible = false;
                dialogGoneAt = now;
            }
            // 아니오: no toast follows. The next send asks again.
            if (dialogGoneAt >= 0 && now - dialogGoneAt > ARM_MS) clearDialog();
        }

        /** Leaving the screen ends any pending dialog. */
        void leave() {
            dialogVisible = false;
            clearDialog();
        }

        boolean asking() {
            return dialogVisible && dialogCount > 0 && selected == null && choice == null && !dismissed;
        }

        /** Smile Master's success toast. Null unless its own dialog for this send was seen. */
        Commit sent(long now) {
            boolean armed = dialogCount > 0 && (dialogVisible || dialogGoneAt >= 0 && now - dialogGoneAt <= ARM_MS);
            if (!armed) return null;
            String key = selected != null ? selected : choice != null ? choice : OTHER;
            var commit = new Commit(key, dialogCount);
            selected = null;
            dialogVisible = false;
            committedAt = now;
            clearDialog();
            return commit;
        }

        private void clearDialog() {
            dialogCount = -1;
            dialogGoneAt = -1;
            choice = null;
            dismissed = false;
        }
    }

    private PickupTally() {}
}
