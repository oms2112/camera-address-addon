package org.delivery.overlaytest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AddressAliases {
    record Entry(String name, String parcel, String road, int dongDigits) {
        Entry(String name, String parcel, String road) { this(name, parcel, road, -1); }
    }
    private record Rule(Entry entry, int length, Pattern prefix, Pattern pattern, Pattern joinedUnit) {}
    private static final Pattern PARCEL = Pattern.compile("[가-힣]+[동리가][0-9]{1,6}(?:-[0-9]{1,6})?");
    private static final Pattern ROAD = Pattern.compile("[가-힣A-Za-z0-9]+(?:대로|로|길)[0-9]{1,6}(?:-[0-9]{1,6})?");
    static final AddressAliases EMPTY = new AddressAliases(java.util.Collections.emptyList());
    private final List<Rule> rules = new ArrayList<>();

    AddressAliases(List<Entry> entries) {
        for (Entry entry : entries) {
            add(entry, entry.parcel(), PARCEL);
            add(entry, entry.road(), ROAD);
        }
    }

    private void add(Entry entry, String value, Pattern type) {
        String key = key(value);
        if (entry.name().trim().isEmpty() || !type.matcher(key).matches()) return;
        StringBuilder expression = new StringBuilder("(?<![\\p{L}\\p{N}-])");
        for (int i = 0; i < key.length(); i++) {
            if (i > 0) expression.append("\\s*");
            expression.append(Pattern.quote(key.substring(i, i + 1)));
        }
        Pattern prefix = Pattern.compile(expression.toString());
        Pattern joinedUnit = Pattern.compile(expression
                + "([1-9][0-9]{1,2})\\s*[-,，]\\s*([0-9]{2,5})\\s*$");
        expression.append("(?=(?:[0-9]{1,3}\\s*동(?=\\s|[0-9]|$))|(?:[^0-9-]|$))");
        rules.add(new Rule(entry, key.length(), prefix, Pattern.compile(expression.toString()), joinedUnit));
    }

    private static final Pattern REGISTERED_UNIT = Pattern.compile(
            "(?<![0-9-])([0-9]{1,8})\\s*(?:동\\s*(?:" + OcrAddress.FLOOR
                    + "\\s*)?|[-,.·/]\\s*)([0-9]{1,6})(?:\\s*호(?=\\s|\\(|$)|(?=\\s*(?:\\(|$)))");
    private static final Pattern REGISTERED_ROOM = Pattern.compile(
            "(?<![0-9-])([0-9]{1,6})\\s*호(?=\\s|\\(|$)");
    private static final Pattern ROOM_WITHOUT_SUFFIX = Pattern.compile(
            "\\s([0-9]{3,5})(?=\\s*(?:\\([^()0-9]*\\)\\s*)?$)");
    private static final Pattern JOINED_ROOM_WITHOUT_SUFFIX = Pattern.compile("[0-9]{3,4}\\s*");
    private static final Pattern SCAN_DONG = Pattern.compile("(?<![0-9-])([0-9]{1,4})\\s*동(?![가-힣])");

    String scanUnit(String name, String source) {
        Address address = parseRegistered(source);
        if (address != null && !name.equals(address.building())) return "";
        if (address == null) address = OcrAddress.parse(source);
        if (address != null && !address.unit().isEmpty()) {
            return address.unit().contains("동") ? address.unit() : "동없음 " + address.unit();
        }
        Matcher dong = SCAN_DONG.matcher(normalize(source));
        if (!dong.find()) return "";
        String number = dong.group(1);
        return dong.find() ? "" : number + "동";
    }

    Address parseRegistered(String rawAddress) {
        String source = normalize(rawAddress);
        String knownName = nameFor(source);
        Address result = null;
        for (Rule rule : rules) {
            Matcher prefix = rule.prefix().matcher(source);
            if (!prefix.find() || (knownName != null && !knownName.equals(rule.entry().name()))) continue;
            String tail = source.substring(prefix.end());
            if (tail.matches("^\\s*-\\s*[0-9].*")) continue;
            boolean joined = !tail.isEmpty() && Character.isDigit(tail.charAt(0));
            Matcher unit = REGISTERED_UNIT.matcher(tail);
            Address candidate;
            int digits = rule.entry().dongDigits();
            if (unit.find()) {
                if (joined && unit.start() != 0) continue;
                String dong = unit.group(1);
                if (unit.group().contains("/") && (digits == 0
                        || dong.length() != (digits > 0 ? digits : 3))) continue;
                if (digits < 0 && dong.length() > 3) continue;
                if (digits == 0) {
                    candidate = Address.registered(rule.entry().name(), unit.group(2) + "호");
                } else {
                    candidate = Address.registered(rule.entry().name(), dong + "동 " + unit.group(2) + "호");
                }
            } else {
                if (digits < 0 || (joined && (digits != 0 || knownName != null))) continue;
                Matcher room = REGISTERED_ROOM.matcher(tail);
                if (room.find()) {
                    if (joined && room.start() != 0) continue;
                    String roomNumber = room.group(1);
                    if (room.find()) continue;
                    candidate = Address.registered(rule.entry().name(), roomNumber + "호");
                } else {
                    if (digits != 0) continue;
                    if (joined) {
                        if (!JOINED_ROOM_WITHOUT_SUFFIX.matcher(tail).matches()) continue;
                        candidate = Address.registered(rule.entry().name(), tail.trim() + "호");
                    } else {
                        Matcher bareRoom = ROOM_WITHOUT_SUFFIX.matcher(tail);
                        if (!bareRoom.find() || tail.substring(0, bareRoom.start()).trim().matches(".*[0-9-]$")) continue;
                        candidate = Address.registered(rule.entry().name(), bareRoom.group(1) + "호");
                    }
                }
            }
            if (result != null && !result.equals(candidate)) return null;
            result = candidate;
        }
        return result;
    }

    Address parseJoinedUnit(String rawAddress) {
        String source = normalize(rawAddress).trim();
        if (nameFor(source) != null) return null;
        Address result = null;
        for (Rule rule : rules) {
            Matcher match = rule.joinedUnit().matcher(source);
            if (!match.find()) continue;
            Address candidate = Address.registered(rule.entry().name(), match.group(1) + "동 " + match.group(2) + "호");
            if (result != null && !result.equals(candidate)) return null;
            result = candidate;
        }
        return result;
    }

    String nameFor(String rawAddress) {
        String source = normalize(rawAddress);
        Map<Integer, Rule> matches = new HashMap<>();
        for (Rule rule : rules) {
            Matcher match = rule.pattern().matcher(source);
            while (match.find()) {
                matches.merge(match.start(), rule, (first, next) ->
                        first.length() >= next.length() ? first : next);
            }
        }
        String name = null;
        for (Rule rule : matches.values()) {
            if (name != null && !name.equals(rule.entry().name())) return null;
            name = rule.entry().name();
        }
        return name;
    }

    static String validate(Entry entry, List<Entry> entries, int replaceIndex) {
        if (entry.name().trim().isEmpty() || entry.name().length() > 45) return "아파트명을 입력해 주세요.";
        String parcel = key(entry.parcel());
        String road = key(entry.road());
        if (parcel.isEmpty() && road.isEmpty()) return "지번이나 도로명 주소를 하나 이상 입력해 주세요.";
        if (!parcel.isEmpty() && !PARCEL.matcher(parcel).matches()) return "지번은 월곶동1010-1처럼 입력해 주세요.";
        if (!road.isEmpty() && !ROAD.matcher(road).matches()) return "도로명은 월곶중앙로14번길87처럼 입력해 주세요.";
        for (int i = 0; i < entries.size(); i++) {
            if (i == replaceIndex) continue;
            Entry existing = entries.get(i);
            if ((!parcel.isEmpty() && parcel.equals(key(existing.parcel())))
                    || (!road.isEmpty() && road.equals(key(existing.road())))) return "이미 등록된 주소입니다.";
        }
        return null;
    }

    private static String key(String value) { return normalize(value).replaceAll("\\s+", ""); }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replace('–', '-').replace('−', '-');
    }
}
