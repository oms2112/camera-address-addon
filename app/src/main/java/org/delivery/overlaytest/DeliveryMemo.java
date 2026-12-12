package org.delivery.overlaytest;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

record DeliveryMemo(String building, String dong, String room, String text) {
    static final int TEXT_LIMIT = 100;
    private static final Pattern UNIT = Pattern.compile("^(?:([0-9]{1,8})동\\s+)?([0-9]{1,6})호$");
    private static final Pattern DONG = Pattern.compile("[0-9]{1,4}");
    private static final Pattern ROOM = Pattern.compile("[0-9]{1,6}");

    static boolean validNumbers(String dong, String room) {
        return (dong.isEmpty() || DONG.matcher(dong).matches()) && ROOM.matcher(room).matches();
    }

    String unitLabel() {
        return (dong.isEmpty() ? "" : dong + "동 ") + room + "호";
    }

    boolean sameKey(DeliveryMemo other) {
        return normalizeBuilding(building).equals(normalizeBuilding(other.building))
                && numericKey(dong).equals(numericKey(other.dong))
                && numericKey(room).equals(numericKey(other.room));
    }

    static String find(List<DeliveryMemo> memos, Address address) {
        if (address.source() != Address.Source.ADDRESS) return "";
        Matcher unit = UNIT.matcher(address.unit());
        if (!unit.matches()) return "";
        var target = new DeliveryMemo(address.building(), unit.group(1) == null ? "" : unit.group(1), unit.group(2), "");
        var anyBuilding = new DeliveryMemo("", target.dong, target.room, "");
        String fallback = "";
        for (DeliveryMemo memo : memos) {
            if (memo.sameKey(target)) return memo.text;
            if (memo.sameKey(anyBuilding)) fallback = memo.text;
        }
        return fallback;
    }

    private static String normalizeBuilding(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("\\s+", "")
                .toLowerCase(java.util.Locale.ROOT);
    }

    private static String numericKey(String value) {
        return value.replaceFirst("^0+(?=[0-9])", "");
    }
}
