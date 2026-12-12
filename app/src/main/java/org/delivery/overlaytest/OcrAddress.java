package org.delivery.overlaytest;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class OcrAddress {
    private static final Pattern LOT = Pattern.compile(
            "^(?:[^\\s\\d()]+[동리가]\\s*)?\\d{1,5}(?:\\s*[-–]\\s*\\d{1,5})?(?:\\s+|(?=\\()|$)");
    static final String FLOOR = "(?:지하\\s*|[Bb]\\s*)?[0-9]{1,3}\\s*층";
    private static final Pattern PAIR = Pattern.compile(
            "(?<!\\d)(\\d{1,12})\\s*동\\s*[,/·-]?\\s*(?:" + FLOOR + "\\s*)?(\\d{1,6})\\s*호");
    private static final Pattern COMPACT_PAIR = Pattern.compile(
            "(?<![\\d-])(\\d{2,12})\\s*[-–,，.．·]\\s*(\\d{2,5})(?![\\d-])(?:\\s*호)?");
    private static final Pattern ROOM_LIST = Pattern.compile(
            "(?<![\\d-])([0-9]{1,6}\\s*호(?:\\s*[,/·，]?\\s*[0-9]{1,6}\\s*호)+)(?![가-힣A-Za-z0-9])");
    private static final Pattern ROOM = Pattern.compile(
            "(?<![\\d-])(\\d{1,6})\\s*호(?![가-힣A-Za-z0-9])");
    private static final Pattern BUILDING = Pattern.compile(
            "[가-힣A-Za-z0-9][가-힣A-Za-z0-9 .·-]{0,38}(?:아파트|하버뷰|오피스텔|빌라|타워|캐슬|파크|센트럴|자이|푸르지오|래미안|아이파크|더샵|힐스테이트|e편한세상|아이원|프라자|플라자|빌딩)(?:\\s*\\d{1,2}\\s*차)?");
    private static final Pattern ROAD_PREFIX = Pattern.compile(
            "^\\S{1,50}(?:대로|번길|로|길)\\s*\\d{1,6}(?:\\s*-\\s*\\d{1,6})?(?=\\s|(?!번길)[가-힣]|$)");
    private static final Pattern ROAD_REFERENCE = Pattern.compile(
            "\\(([^()\\s]+(?:대로|번길|로|길))\\s*(\\d{1,6})\\)");
    private static final Pattern PARENTHETICAL = Pattern.compile("\\(([^()]*)\\)");
    private static final Pattern TRAILING_ROAD = Pattern.compile("\\([^()]*[로길]\\s*\\d+[^()]*\\)?\\s*$");
    private static final Pattern CONTINUATION = Pattern.compile(
            "^\\d{1,12}\\s*(?:호|동(?=\\s|\\d|$)|[-–,，.．·/／]\\s*\\d).*");

    static boolean startsUnit(String line) {
        return CONTINUATION.matcher(normalize(line)).matches();
    }

    static boolean hasBuildingName(String field) {
        return buildingName(normalize(field)) != null;
    }

    static boolean startsAddress(String field) {
        String line = normalize(field);
        return ROAD_PREFIX.matcher(line).find() || LOT.matcher(line + " ").lookingAt()
                && line.matches("^[가-힣]+[동리가].*");
    }

    static Address parse(String input) {
        String line = separateRepeatedRoadNumber(normalize(input));
        Matcher rooms = ROOM_LIST.matcher(line);
        if (rooms.find()) {
            String unitLabel = rooms.group(1).replaceAll("\\s+", "")
                    .replaceAll("호[,/·，]?(?=[0-9])", "호 / ");
            String before = line.substring(0, rooms.start()).trim();
            String suffix = line.substring(rooms.end()).trim();
            if (rooms.find() || PAIR.matcher(line).find()) return null;
            return roomAddress(before, suffix, unitLabel);
        }
        Matcher unit = PAIR.matcher(line);
        if (unit.find()) {
            String digits = unit.group(1);
            int start = unit.start(1) + Math.max(0, digits.length() - 3);
            String formatted = buildingNumber(digits) + "동 " + unit.group(2) + "호";
            int end = unit.end();
            if (unit.find()) return null;
            String before = line.substring(0, start).trim();
            String building = buildingName(before);
            if (building == null) building = buildingAfterUnit(line.substring(end));
            if (building != null) return new Address(building, formatted);
            if (before.isEmpty() || ROAD_PREFIX.matcher(before).find()
                    || LOT.matcher(before + " ").lookingAt()
                    || TRAILING_ROAD.matcher(line).find()) {
                return new Address("", formatted);
            }
            return null;
        }

        String withoutRoad = TRAILING_ROAD.matcher(line).replaceFirst("").trim();
        Matcher pair = COMPACT_PAIR.matcher(withoutRoad);
        while (pair.find()) {
            if (!withoutRoad.substring(pair.end()).trim().isEmpty()) continue;
            String before = withoutRoad.substring(0, pair.start()).trim();
            String building = buildingName(before);
            String formatted = buildingNumber(pair.group(1)) + "동 " + pair.group(2) + "호";
            if (building != null) return new Address(building, formatted);
            if (startsAddress(before + " ")) return new Address("", formatted);
        }
        return parseRoomOnly(line);
    }

    private static Address parseRoomOnly(String line) {
        Matcher room = ROOM.matcher(line);
        if (!room.find()) return null;
        String before = line.substring(0, room.start()).trim();
        String suffix = line.substring(room.end()).trim();
        String unit = room.group(1) + "호";
        if (room.find()) return null;
        return roomAddress(before, suffix, unit);
    }

    private static Address roomAddress(String before, String suffix, String unit) {
        if (!suffix.isEmpty() && !suffix.startsWith("(")
                && !(suffix.matches("[0-9]{5}") && startsAddress(before))) return null;
        String building = buildingName(before);
        if (building == null) building = buildingAfterUnit(suffix);
        if (building != null) return new Address(building, unit);
        return before.isEmpty() || startsAddress(before) ? new Address("", unit) : null;
    }

    private static String separateRepeatedRoadNumber(String line) {
        Matcher repeated = ROAD_REFERENCE.matcher(line);
        while (repeated.find()) {
            String prefix = repeated.group(1);
            if (!line.startsWith(prefix)) continue;
            int digitsStart = prefix.length();
            while (digitsStart < repeated.start() && line.charAt(digitsStart) == ' ') digitsStart++;
            String number = repeated.group(2);
            int boundary = digitsStart + number.length();
            if (boundary >= repeated.start() || !line.startsWith(number, digitsStart)) continue;
            String remainder = line.substring(boundary, repeated.start());
            if (remainder.matches("[0-9]{1,6}\\s*호\\s*")) {
                return line.substring(0, boundary) + " " + line.substring(boundary);
            }
        }
        return line;
    }

    private static String buildingNumber(String digits) {
        return digits.substring(Math.max(0, digits.length() - 3));
    }

    static boolean hasOpenParenthesis(CharSequence text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '(' || text.charAt(i) == '（') depth++;
            if (text.charAt(i) == ')' || text.charAt(i) == '）') depth--;
        }
        return depth > 0;
    }

    private static String buildingAfterUnit(String suffix) {
        Matcher groups = PARENTHETICAL.matcher(suffix);
        while (groups.find()) {
            String name = buildingName(groups.group(1));
            if (name != null) return name;
        }
        return null;
    }

    private static String buildingName(String prefix) {
        String source = prefix.trim().replaceFirst("^주소\\s*[:：]\\s*", "");
        source = LOT.matcher(source).replaceFirst("");
        source = source.replaceFirst("^[가-힣]+[동리가]\\s*\\d{1,5}(?:-\\d{1,5})?\\s*", "");
        source = source.replaceFirst("^.*(?:대로|로|길)\\s*\\d{1,6}(?:-\\d{1,6})?\\s*[,)]?\\s*", "");
        source = source.replaceFirst("^\\(\\s*[가-힣]+[동리가]\\s*\\)\\s*", "");
        int parenthesis = source.lastIndexOf('(');
        if (parenthesis >= 0) source = source.substring(parenthesis + 1).trim();
        source = source.replaceFirst("^[^\\s,]+[동리가]\\s*[,，]\\s*", "");
        Matcher name = BUILDING.matcher(source);
        if (!name.lookingAt()) return null;
        return name.group().trim();
    }

    private static String normalize(String text) {
        return text.replace('\u00a0', ' ').replace('\u200b', ' ').replace('（', '(').replace('）', ')')
                .replaceAll("\\s+", " ").trim();
    }
}
