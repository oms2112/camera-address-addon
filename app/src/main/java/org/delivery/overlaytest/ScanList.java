package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

final class ScanList {
    static final String ENABLED = "scanListAddressBanner";
    private static final Pattern WAYBILL = Pattern.compile(
            "(?<![0-9])((?!050[0-9])[0-9]{4})\\s*[-–]\\s*([0-9]{4})\\s*[-–]\\s*([0-9]{4})(?![0-9])");
    private static final Pattern DEPARTURE = Pattern.compile(
            "^(?:출발\\s*확정\\s*([0-9]{1,4})?|([0-9]{1,4})\\s*출발\\s*확정)$");
    private static final Pattern ADDRESS = Pattern.compile(
            "^(?:[가-힣]+[시도구군읍면]\\s+)*[가-힣][가-힣A-Za-z0-9]{0,39}"
                    + "(?:대로|번길|로|길|동|리|가)\\s*[0-9]");
    private static final Pattern CASH_BADGE = Pattern.compile(
            "^(?:착불(?:\\s*[:：]?\\s*[₩￦]?[0-9,]+\\s*원?)?|[₩￦]\\s*[0-9,]+(?:\\s*원)?"
                    + "|[0-9]+(?:,[0-9]{3})+|[0-9,]+\\s*원)$");

    record Field(String text, int left, int top, int right, int bottom) {
        int centerX() { return left + (right - left) / 2; }
        int centerY() { return top + (bottom - top) / 2; }
    }

    record Snapshot(String waybill, String address, int departureCount, boolean cashOnDelivery) {}

    static boolean isCashBadge(String text) {
        return CASH_BADGE.matcher(text.trim()).matches();
    }

    static Snapshot read(List<Field> fields) {
        int count = departureCount(fields);
        if (count < 0) return null;
        String waybill = null;
        Field waybillField = null;
        boolean cashOnDelivery = false;
        String address = "";
        List<Field> ordered = new ArrayList<>(fields);
        ordered.sort(Comparator.comparingInt(Field::top));
        for (Field field : ordered) {
            var match = WAYBILL.matcher(field.text());
            if (match.find()) {
                String id = match.group(1) + match.group(2) + match.group(3);
                if (waybill != null && !waybill.equals(id)) break;
                waybill = id;
                if (waybillField == null) {
                    waybillField = field;
                    cashOnDelivery = isCashBadge(field.text().substring(match.end()));
                }
                continue;
            }
            String value = field.text().replaceAll("\\s+", " ").trim();
            if (waybill != null && address.isEmpty() && ADDRESS.matcher(value).find()) address = value;
        }
        if (waybillField == null) return null;
        for (Field field : fields) {
            if (field.centerX() > waybillField.centerX()
                    && field.top() < waybillField.bottom() && field.bottom() > waybillField.top()
                    && isCashBadge(field.text())) {
                cashOnDelivery = true;
                break;
            }
        }
        return new Snapshot(waybill, address, count, cashOnDelivery);
    }

    private static int departureCount(List<Field> fields) {
        Field button = null;
        for (Field field : fields) {
            var match = DEPARTURE.matcher(field.text());
            if (!match.matches()) continue;
            String count = match.group(1) == null ? match.group(2) : match.group(1);
            if (count != null) return Integer.parseInt(count);
            button = field;
        }
        if (button == null) return -1;
        int height = button.bottom() - button.top();
        int width = button.right() - button.left();
        for (Field field : fields) {
            if (field.text().matches("[0-9]{1,4}") && field.centerX() >= button.centerX()
                    && field.centerX() <= button.right() + width
                    && Math.abs(field.centerY() - button.centerY()) <= height * 3) {
                return Integer.parseInt(field.text());
            }
        }
        return 0;
    }

    private ScanList() {}
}
