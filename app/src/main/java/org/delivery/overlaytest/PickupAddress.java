package org.delivery.overlaytest;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

final class PickupAddress {
    private static final String[] PROVINCES = {
        "서울특별시|서울시|서울", "부산광역시|부산시|부산", "대구광역시|대구시|대구", "인천광역시|인천시|인천",
        "광주광역시|광주", "대전광역시|대전시|대전", "울산광역시|울산시|울산", "세종특별자치시|세종시|세종",
        "경기도|경기", "강원특별자치도|강원도|강원", "충청북도|충북", "충청남도|충남",
        "전북특별자치도|전라북도|전북", "전라남도|전남", "경상북도|경북", "경상남도|경남",
        "제주특별자치도|제주도|제주"
    };
    private static final Pattern NUMBER = Pattern.compile("(?:산\\s*)?[0-9]{1,6}(?:\\s*-\\s*[0-9]{1,6})?");
    private static final Pattern ADDRESS = Pattern.compile(
            "^((?:[가-힣]+[시군구]\\s+){0,3})([가-힣0-9·. -]+?(?:대로|번길|로|길|읍|면|리|동|가))\\s*((?:산\\s*)?[0-9]{1,6}(?:\\s*-\\s*[0-9]{1,6})?)$");
    private static final Pattern UNIT = Pattern.compile("([A-Za-z가-힣]?[0-9]+)(동|층|호)");

    private static final Pattern ALTERNATE_ROAD = Pattern.compile(
            "(?:^|[\\s(])([가-힣0-9·.-]+(?:대로|번길|로|길))\\s*([0-9]{1,6}(?:\\s*-\\s*[0-9]{1,6})?)(?=$|[\\s),])");

    static boolean hasAlternateRoad(Key expected, String detail) {
        return !expected.road() && ALTERNATE_ROAD.matcher(plain(detail)).find();
    }

    static String verifiedParcelDetail(Key expected, String detail, String alternateLabel) {
        if (expected.road()) return detail;
        Key alternate = parse(alternateLabel);
        if (alternate == null || !alternate.road() || !alternate.province().equals(expected.province())
                || !alternate.locality().equals(expected.locality())) return detail;
        String normalized = plain(detail);
        var road = ALTERNATE_ROAD.matcher(normalized);
        if (!road.find()) return detail;
        int start = road.start(1), end = road.end(2);
        boolean matches = alternate.street().equals(road.group(1)) && alternate.number().equals(compact(road.group(2)));
        if (!matches || road.find() || !normalized.substring(end).matches("\\s*[)]?\\s*")) return detail;
        String prefix = normalized.substring(0, start).trim();
        if (prefix.endsWith("(")) prefix = prefix.substring(0, prefix.length() - 1).trim();
        return prefix;
    }

    record Key(String province, String locality, String street, String number) {
        boolean road() { return street.matches(".*(?:로|길)$"); }
    }

    static String plain(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .replace('–', '-').replace('−', '-').replaceAll("\\s+", " ").trim();
    }

    static String provinceQualified(String raw) {
        String value = plain(raw);
        int space = value.indexOf(' ');
        if (space < 0) return value;
        String head = value.substring(0, space);
        String body = value.substring(space + 1);
        if (head.equals("광주시")) {
            String ward = body.split(" ", 2)[0];
            if (PickupRegions.inferred(head, ward).equals("광주광역시")) return "광주광역시 " + body;
            return value;
        }
        String province = provinceName(head);
        if (!province.isEmpty()) {
            if (head.matches("서울시|부산시|대구시|인천시|대전시|울산시|세종시|강원도|전라북도|제주도"))
                return province + " " + body;
            return value;
        }
        province = PickupRegions.inferred(head, body.split(" ", 2)[0]);
        if (!province.isEmpty()) return (province.equals("경기도") ? "경기" : province) + " " + value;
        return value;
    }

    static Key parse(String value) {
        String address = provinceQualified(value).replaceFirst("(?<=\\d)번지$", "");
        String province = "";
        for (String aliases : PROVINCES) {
            String[] parts = aliases.split("\\|");
            for (String part : parts) {
                if (!address.startsWith(part + " ")) continue;
                province = parts[0];
                address = address.substring(part.length()).trim();
                break;
            }
            if (!province.isEmpty()) break;
        }
        var match = ADDRESS.matcher(address);
        if (!match.matches()) return null;
        String locality = match.group(1).strip();
        if (locality.isEmpty() && !province.equals("세종특별자치시")) return null;
        if (!province.isEmpty() && !PickupRegions.compatible(province, locality.isEmpty() ? new String[0] : locality.split(" +"))) return null;
        return new Key(province, compact(match.group(1)), compact(match.group(2)), compact(match.group(3)));
    }

    static String compact(String value) { return plain(value).replace(" ", ""); }

    static boolean provinceLabel(Key expected, String label) {
        return expected.province().equals(provinceName(label));
    }

    static String provinceName(String label) {
        String candidate = compact(label);
        for (String aliases : PROVINCES) {
            String[] names = aliases.split("\\|");
            for (String name : names) if (candidate.equals(name)) return names[0];
        }
        return "";
    }

    static boolean matches(Key expected, String actual) {
        Key key = parse(actual);
        return key != null && !key.province().isEmpty() && expected.province().equals(key.province())
                && expected.locality().equals(key.locality()) && expected.street().equals(key.street())
                && expected.number().equals(key.number());
    }

    static Key sameDistrictParcel(Key expected, String address) {
        if (!expected.road()) return null;
        Key parcel = parse(address);
        return parcel != null && !parcel.road() && expected.province().equals(parcel.province())
                && expected.locality().equals(parcel.locality()) ? parcel : null;
    }

    static String merge(Key expected, String base, String existing, String requested) {
        String original = plain(existing);
        String suffix = plain(requested);
        if (hasAlternateRoad(expected, suffix)) return null;
        if (!matches(expected, base)) {
            var number = NUMBER.matcher(original);
            if (!number.lookingAt() || !matches(expected, base + " " + number.group())) return null;
            if (number.end() < original.length() && original.charAt(number.end()) != ' ') return null;
        }
        var duplicate = NUMBER.matcher(suffix);
        if (duplicate.lookingAt() && compact(duplicate.group()).equals(expected.number())
                && (duplicate.end() == suffix.length() || suffix.charAt(duplicate.end()) == ' ')) {
            suffix = suffix.substring(duplicate.end()).trim();
        }
        if (suffix.isEmpty()) return existing;
        if (compact(original).endsWith(compact(suffix))) return existing;
        var baseNumber = NUMBER.matcher(original);
        String originalDetail = baseNumber.lookingAt() && compact(baseNumber.group()).equals(expected.number())
                && (baseNumber.end() == original.length() || original.charAt(baseNumber.end()) == ' ')
                ? original.substring(baseNumber.end()).trim() : original;
        String[] before = tokens(originalDetail);
        var merged = new LinkedHashSet<String>();
        java.util.Collections.addAll(merged, before);
        for (String token : tokens(suffix)) {
            if (merged.contains(token) || compact(expected.number()).equals(compact(token))) continue;
            var unit = UNIT.matcher(token);
            if (unit.matches()) {
                for (String part : merged) {
                    var old = UNIT.matcher(part);
                    if (old.matches() && unit.group(2).equals(old.group(2))) return null;
                }
            } else if (NUMBER.matcher(token).matches()) {
                return null;
            } else {
                for (String part : before) {
                    if (!NUMBER.matcher(part).matches() && !UNIT.matcher(part).matches()) return null;
                }
            }
            merged.add(token);
        }
        var added = new java.util.ArrayList<String>();
        for (String token : merged) {
            if (!java.util.Arrays.asList(before).contains(token)) added.add(token);
        }
        return added.isEmpty() ? existing : (existing.trim() + " " + String.join(" ", added)).trim();
    }

    private static String[] tokens(String value) {
        if (value.trim().isEmpty()) return new String[0];
        return value.replaceAll("([0-9](?:동|층|호))(?=[A-Za-z]?[0-9])", "$1 ")
                .replaceAll("([0-9])\\s+(동|층|호)(?=\\s|$)", "$1$2").split("[\\s,]+");
    }
    private PickupAddress() {}
}
