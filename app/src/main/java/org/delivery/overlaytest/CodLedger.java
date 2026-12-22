package org.delivery.overlaytest;

import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 착불 관리: reads one parcel from Smile Master's 화물추적 page, keeps unpaid 착불 parcels, and builds
 * the reminder text. Pure, so it runs in host tests.
 */
final class CodLedger {
    private CodLedger() {}

    /** One text node of the 화물추적 page, in tree order, with its screen bounds. */
    record Item(String text, int left, int top, int right, int bottom) {
        int centerY() { return (top + bottom) / 2; }
    }

    /** What the 화물추적 page shows for the receiver and the parcel. */
    record Parcel(String waybill, String name, String phone1, String phone2, String address,
                  String product, String quantity, String fareType, int fare) {
        boolean cod() { return fareType.replaceAll("\\s+", "").equals("착불"); }
    }

    private static final Set<String> LABELS = Set.of("운송장번호", "송장번호", "보내는 사람", "보내는사람", "받는사람", "받는 사람",
            "전화번호1", "전화번호2", "원본", "지번", "도로", "상품명", "수량", "운임구분", "운임", "요청사항",
            // 배달 상세정보 headings
            "수량운임", "인수자", "배송요청사항", "기사메모", "출입문 비밀번호", "서명");
    /** Button names on the page (the call and text icons describe themselves as 전화번호). */
    private static final Set<String> IGNORED = Set.of("주소 번역", "주소번역", "전화번호", "전화", "통화", "문자",
            "전화걸기", "문자보내기", "지도", "지도보기", "위치", "길찾기");
    private static final Pattern WAYBILL = Pattern.compile("\\d{4}-?\\d{4}-?\\d{4}");
    private static final Pattern MONEY = Pattern.compile("([\\d,]+)\\s*원?");

    static boolean label(String text) { return LABELS.contains(text.trim()); }

    /** The receiver and parcel, or null when the page has not loaded far enough to read them. */
    static Parcel parse(List<Item> raw) {
        // 배달 상세정보 labels both phone rows plain 전화번호, which the call icons also say. A 전화번호 in
        // the label column (under 받는사람 or 보내는사람) is a row label: number them as 화물추적 does.
        // The label column is where the first bare label (운송장번호, 송장번호, 원본 ...) starts.
        int labelLeft = Integer.MIN_VALUE;
        for (var item : raw)
            if (item.text() != null && (LABELS.contains(item.text().trim()) || item.text().trim().equals("전화번호"))) {
                labelLeft = item.left();
                break;
            }
        var items = new ArrayList<Item>();
        int phones = 0;
        for (var item : raw) {
            String text = item.text() == null ? "" : item.text().replaceAll("\\s+", " ").trim();
            boolean inLabelColumn = Math.abs(item.left() - labelLeft) <= 8;
            // 배달 상세정보 hands over a row as one text: 받는사람김가상, 운임구분착불, 운임2,550. Split a
            // text in the label column that starts with a label into the label and its value.
            // A joined text right of the column (운임구분착불 beside 수량1) splits too, but a value beside its
            // own bare label (an address right of 원본) never does.
            String head = inLabelColumn || item.left() > labelLeft && !besideBareLabel(raw, item, labelLeft)
                    ? leadingLabel(text) : null;
            if (LABELS.contains(text) && (text.startsWith("받는") || text.startsWith("보내는"))
                    || head != null && (head.startsWith("받는") || head.startsWith("보내는"))) phones = 0;
            if (text.equals("전화번호") && inLabelColumn) text = "전화번호" + Math.min(2, ++phones);
            if (head != null && text.length() > head.length() && !LABELS.contains(text)) {
                String rest = text.substring(head.length()).trim();
                items.add(new Item(head, item.left(), item.top(), item.left() + 1, item.bottom()));
                items.add(new Item(rest, item.left() + 20, item.top(), item.right(), item.bottom()));
                continue;
            }
            if (!text.isEmpty() && !IGNORED.contains(text))
                items.add(new Item(text, item.left(), item.top(), item.right(), item.bottom()));
        }
        int receiver = find(items, 0, "받는사람", "받는 사람");
        if (receiver < 0) return null;
        String waybill = "";
        for (var item : items) {
            if (WAYBILL.matcher(item.text()).matches()) { waybill = item.text(); break; }
        }
        int product = find(items, receiver + 1, "상품명");
        int end = product < 0 ? items.size() : product;
        String name = value(items, receiver);
        String phone1 = valueIn(items, receiver + 1, end, "전화번호1");
        String phone2 = valueIn(items, receiver + 1, end, "전화번호2");
        String address = valueIn(items, receiver + 1, end, "원본");
        if (address.isEmpty()) address = valueIn(items, receiver + 1, end, "도로");
        if (address.isEmpty()) address = valueIn(items, receiver + 1, end, "지번");
        String productName = valueIn(items, receiver + 1, items.size(), "상품명");
        String quantity = valueIn(items, receiver + 1, items.size(), "수량");
        String fareType = valueIn(items, receiver + 1, items.size(), "운임구분");
        String fareText = valueIn(items, receiver + 1, items.size(), "운임");
        if (fareType.isEmpty() || waybill.isEmpty()) return null;
        return new Parcel(waybill, name, phone1, phone2, address, productName, quantity, fareType, money(fareText));
    }

    private static boolean besideBareLabel(List<Item> raw, Item value, int labelLeft) {
        for (var item : raw) {
            String text = item.text() == null ? "" : item.text().replaceAll("\\s+", " ").trim();
            if (item != value && Math.abs(item.left() - labelLeft) <= 8 && Math.abs(item.top() - value.top()) <= 12
                    && (LABELS.contains(text) || text.equals("전화번호"))) return true;
        }
        return false;
    }

    /** The longest label a joined row text starts with (운임구분 before 운임), or null. */
    private static String leadingLabel(String text) {
        String best = null;
        for (String label : LABELS)
            if (text.startsWith(label) && (best == null || label.length() > best.length())) best = label;
        return best;
    }

    static int money(String text) {
        var m = MONEY.matcher(text == null ? "" : text.trim());
        if (!m.matches()) return 0;
        try { return Integer.parseInt(m.group(1).replace(",", "")); } catch (NumberFormatException big) { return 0; }
    }

    private static int find(List<Item> items, int from, String... names) {
        for (int i = Math.max(0, from); i < items.size(); i++)
            for (String name : names) if (items.get(i).text().equals(name)) return i;
        return -1;
    }

    private static String valueIn(List<Item> items, int from, int to, String label) {
        for (int i = from; i < to && i < items.size(); i++)
            if (items.get(i).text().equals(label)) return value(items, i);
        return "";
    }

    /**
     * The text right of a label, on its row: from the label's top down to the next label below it.
     * The label's own node may span the whole row, so a value only has to start right of where the
     * label starts. A container repeating the label with its value is skipped.
     */
    private static String value(List<Item> items, int index) {
        Item label = items.get(index);
        // Rows scrolled out of the web view all report one zero-height box at the page bottom, so
        // their places say nothing: take the zero-height texts that follow the label in page order.
        if (label.top() == label.bottom()) {
            var hidden = new ArrayList<String>();
            for (int i = index + 1; i < items.size(); i++) {
                Item item = items.get(i);
                if (label(item.text())) break;
                if (item.top() == item.bottom() && !hidden.contains(item.text())) hidden.add(item.text());
            }
            return String.join(" ", hidden).trim();
        }
        int nextTop = Integer.MAX_VALUE;
        for (var item : items)
            if (label(item.text()) && item.top() > label.top() + 4 && item.top() < nextTop) nextTop = item.top();
        // Two labels can share a row (수량 · 운임구분): a value stops where the next label starts.
        int right = Integer.MAX_VALUE;
        for (var item : items)
            if (item != label && label(item.text()) && Math.abs(item.top() - label.top()) <= 4
                    && item.left() > label.left() + 8 && item.left() < right) right = item.left();
        var parts = new ArrayList<String>();
        for (int i = index + 1; i < items.size(); i++) {
            Item item = items.get(i);
            if (label(item.text())) {
                if (item.top() >= nextTop) break;
                continue;
            }
            if (item.left() <= label.left() + 8 || item.left() >= right || item.text().contains(label.text())) continue;
            if (item.centerY() < label.top() - 8 || item.top() >= nextTop) continue;
            if (!parts.contains(item.text())) parts.add(item.text());
        }
        // A wrapper holding all the row's parts is dropped when the parts are also listed.
        if (parts.size() > 1) {
            String joined = String.join(" ", parts.subList(1, parts.size()));
            if (parts.get(0).replace(" ", "").equals(joined.replace(" ", ""))) parts.remove(0);
        }
        return String.join(" ", parts).trim();
    }

    // ---- ledger ----

    /** One 착불 parcel. Collecting keeps every detail, so the driver can answer the customer later. */
    record Entry(String waybill, String name, String phone1, String phone2, String address, String product,
                 int fare, String registered, String collected) {
        boolean paid() { return !collected.isEmpty(); }

        Entry collect(LocalDate on) {
            return new Entry(waybill, name, phone1, phone2, address, product, fare, registered, on.toString());
        }

        Entry reopen() { return new Entry(waybill, name, phone1, phone2, address, product, fare, registered, ""); }

        /** The driver's own corrections; the waybill and dates stay. */
        Entry edit(String name, String phone1, String phone2, String address, String product, int fare) {
            return new Entry(waybill, name.trim(), phone1.trim(), phone2.trim(), address.trim(), product.trim(),
                    Math.max(0, fare), registered, collected);
        }

        String phone() { return !phone1.isEmpty() ? phone1 : phone2; }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("waybill", waybill).put("name", name).put("phone1", phone1)
                    .put("phone2", phone2).put("address", address).put("product", product).put("fare", fare)
                    .put("registered", registered).put("collected", collected);
        }

        static Entry fromJson(JSONObject o) {
            return new Entry(o.optString("waybill"), o.optString("name"), o.optString("phone1"),
                    o.optString("phone2"), o.optString("address"), o.optString("product"), o.optInt("fare"),
                    o.optString("registered"), o.optString("collected"));
        }

        static Entry of(Parcel parcel, LocalDate on) {
            return new Entry(parcel.waybill(), parcel.name(), parcel.phone1(), parcel.phone2(), parcel.address(),
                    parcel.product(), parcel.fare(), on.toString(), "");
        }
    }

    static String digits(String waybill) { return waybill.replaceAll("\\D", ""); }

    static boolean registered(List<Entry> list, String waybill) {
        for (var e : list) if (digits(e.waybill()).equals(digits(waybill))) return true;
        return false;
    }

    /** Adds a parcel. A waybill already in the ledger is never added twice or overwritten. */
    static List<Entry> register(List<Entry> list, Entry entry) {
        if (registered(list, entry.waybill())) return list;
        var out = new ArrayList<Entry>(list);
        out.add(0, entry);
        return out;
    }

    /** Parcels shown as one card: one customer's parcels registered the same day, unpaid or paid. */
    record Group(String key, List<Entry> entries) {
        Entry first() { return entries.get(0); }
        boolean paid() { return first().paid(); }
        int total() { int sum = 0; for (var e : entries) sum += e.fare(); return sum; }
        String oldest() {
            String date = first().registered();
            for (var e : entries) if (e.registered().compareTo(date) < 0) date = e.registered();
            return date;
        }
    }

    static List<Group> groups(List<Entry> list) {
        var map = new LinkedHashMap<String, List<Entry>>();
        for (var e : list) {
            String key = (e.paid() ? "paid|" + e.collected() : "open") + "|" + e.registered() + "|" + e.name()
                    + "|" + e.phone().replaceAll("\\D", "");
            map.computeIfAbsent(key, k -> new ArrayList<>()).add(e);
        }
        var out = new ArrayList<Group>();
        for (var e : map.entrySet()) out.add(new Group(e.getKey(), e.getValue()));
        return out;
    }

    /** Days since the oldest parcel of an unpaid card was registered. */
    static long age(Group group, LocalDate today) {
        return java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(group.oldest()), today);
    }

    static boolean overdue(Group group, LocalDate today, int days) {
        return !group.paid() && age(group, today) >= days;
    }

    static boolean matches(Group group, String query) {
        String q = query == null ? "" : query.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return true;
        for (var e : group.entries()) {
            String hay = (e.name() + e.address() + e.phone1() + e.phone2() + e.waybill() + digits(e.waybill()))
                    .replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
            if (hay.contains(q) || (!q.replaceAll("\\D", "").isEmpty() && q.equals(q.replaceAll("\\D", ""))
                    && (e.phone1() + e.phone2()).replaceAll("\\D", "").contains(q))) return true;
        }
        return false;
    }

    /** One month of 착불 by registration date: everything, what was collected, and what is still open. */
    record Month(String month, int total, int paid, int open) {}

    /** Months that have 착불, newest first ("2026-12"). */
    static List<Month> months(List<Entry> list) {
        var map = new java.util.TreeMap<String, int[]>(java.util.Comparator.reverseOrder());
        for (var e : list) {
            if (e.registered().length() < 7) continue;
            int[] v = map.computeIfAbsent(e.registered().substring(0, 7), k -> new int[3]);
            v[0] += e.fare();
            if (e.paid()) v[1] += e.fare(); else v[2] += e.fare();
        }
        var out = new ArrayList<Month>();
        for (var e : map.entrySet()) out.add(new Month(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]));
        return out;
    }

    /** The next time the daily reminder rings: today at {@code hour} if still ahead, else tomorrow. */
    static java.time.LocalDateTime nextAlarm(java.time.LocalDateTime now, int hour) {
        var at = now.toLocalDate().atTime(hour, 0);
        return at.isAfter(now) ? at : at.plusDays(1);
    }

    static String won(int amount) { return String.format(Locale.KOREA, "%,d원", amount); }

    /** The reminder the driver sends from their own messaging app. */
    static String reminder(Group group, String bank, String account, String holder) {
        LocalDate date = LocalDate.parse(group.oldest());
        var first = group.first();
        // Oldest parcel first, so the date, the product and the waybills read in order.
        var entries = new ArrayList<>(group.entries());
        entries.sort((x, y) -> x.registered().equals(y.registered())
                ? x.waybill().compareTo(y.waybill()) : x.registered().compareTo(y.registered()));
        String product = "";
        for (var e : entries) if (!e.product().isEmpty()) { product = e.product(); break; }
        if (!product.isEmpty() && group.entries().size() > 1) product += " 외 " + (group.entries().size() - 1) + "건";
        var waybills = new ArrayList<String>();
        for (var e : entries) waybills.add(e.waybill());
        String payTo = (bank.trim() + " " + account.trim()).trim();
        if (!holder.trim().isEmpty()) payTo += " (예금주 " + holder.trim() + ")";
        return "[롯데택배] 안녕하세요? " + first.name() + " 고객님, " + date.getMonthValue() + "월 " + date.getDayOfMonth()
                + "일 " + (product.isEmpty() ? "" : product + " ") + "착불비 " + group.entries().size() + "건 "
                + won(group.total()) + "이 입금되지 않고 있습니다. "
                + (payTo.isEmpty() ? "" : payTo + "로 ") + "입금 부탁드립니다.\n송장번호 : " + String.join(", ", waybills);
    }
}
