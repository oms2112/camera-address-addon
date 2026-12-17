package org.delivery.overlaytest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

enum PostalAddressDisplay {
    ORIGINAL("기존 주소 표기"),
    BOTH("도로명·지번 모두 표기"),
    PARCEL("지번 주소만 표기"),
    ROAD("도로명 주소만 표기");

    static final String CAMERA = "cameraPostalAddressDisplay";
    static final String SCAN = "scanPostalAddressDisplay";
    static final Pattern BUILDING = Pattern.compile(
            "(?<![가-힣A-Za-z0-9])([가-힣A-Za-z0-9·]+?(대로|번길|로|길|동|리|가))\\s*"
                    + "((?:산|지하)\\s*)?[0-9]{1,6}+(?:\\s*-\\s*[0-9]{1,6}+)?+"
                    + "(?![0-9-]|\\s*번길|\\s*[동층호](?=\\s|[0-9]|$))");
    private static final Pattern AREA_PREFIX = Pattern.compile("(?:[가-힣]+[시도군구읍면]\\s+)*");
    private static final Pattern DISPLAY_PREFIX = Pattern.compile(
            "^(?:[가-힣]+(?:특별자치시|특별자치도|특별시|광역시)|경기도|강원도|충청북도|충청남도"
                    + "|전라북도|전라남도|경상북도|경상남도|제주도)\\s+(?:[가-힣]+[시군구]\\s+)*");
    private static final Pattern PARENTHETICAL = Pattern.compile("[（(]([^()（）]+)[）)]");
    private static final String JOINED_AREA = "^((?:[가-힣]+[시도군구읍면]\\s+)*)";
    private static final String JOINED_UNIT = "\\s*동(?![가-힣])\\s*(.*)$";
    private static final Pattern JOINED_PARCEL = Pattern.compile(JOINED_AREA
            + "([가-힣0-9]*[가-힣][동리가])\\s*([1-9][0-9]{0,4})\\s*-\\s*([1-9][0-9]{1,8})" + JOINED_UNIT);
    private static final Pattern JOINED_ROAD = Pattern.compile(JOINED_AREA
            + "([가-힣A-Za-z0-9]*[가-힣](?:대로|번길|로|길))\\s*()([1-9][0-9]{1,8})" + JOINED_UNIT);
    private static final Pattern PLACE_NUMBER = Pattern.compile("(?<=[가-힣][가-힣][동리가])(?=[0-9])");
    private static final Pattern SPACED_ROOM = Pattern.compile("([0-9])\\s+호");

    record CameraLine(String detail, String postal, boolean unit) {
        CameraLine(String detail, String postal) { this(detail, postal, false); }
    }

    /**
     * One way to read a lot or building number written against the 동 number, as in
     * 가온동1010-1203동 or 가온중앙로14번길87209동1502호. {@code key} is the lot or road address
     * without spaces, as the address DB keys it.
     */
    record JoinedAddress(boolean road, String key, String address, String text, String detail) {}

    /**
     * Lists the ways the glued digits can be shared between the lot or building number and the 동
     * number. Only a lookup of the address in the address DB may choose one; the caller keeps the
     * original reading unless exactly one candidate exists.
     */
    static List<JoinedAddress> joinedAddresses(String raw) {
        List<JoinedAddress> candidates = new ArrayList<>();
        String line = raw.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
        Matcher match = JOINED_PARCEL.matcher(line);
        boolean road = false;
        if (!match.matches()) {
            match = JOINED_ROAD.matcher(line);
            if (!match.matches()) return candidates;
            road = true;
        }
        String area = match.group(1);
        String place = match.group(2);
        String lot = match.group(3);
        String digits = match.group(4);
        String rest = SPACED_ROOM.matcher(match.group(5).trim()).replaceAll("$1호");
        for (int split = 1; split < digits.length(); split++) {
            String number = digits.substring(0, split);
            String building = digits.substring(split);
            if (building.startsWith("0") || building.length() > 4 || number.length() > 5) continue;
            String address = road ? place + " " + number : place + " " + lot + "-" + number;
            String detail = building + "동" + (rest.isEmpty() ? "" : " " + rest);
            candidates.add(new JoinedAddress(road, address.replace(" ", ""), address,
                    area + address + " " + detail, detail));
        }
        return candidates;
    }

    /**
     * Chooses among the readings whose address exists: the only one, or else the only one whose 동
     * number has at most three digits, since four-digit 동 numbers are rare. Null leaves the line as written.
     */
    static JoinedAddress chooseJoined(List<JoinedAddress> existing) {
        if (existing.size() == 1) return existing.get(0);
        JoinedAddress chosen = null;
        for (var candidate : existing) {
            if (candidate.detail().indexOf('동') > 3) continue;
            if (chosen != null) return null;
            chosen = candidate;
        }
        return chosen;
    }

    /** Separates a place name from the lot number glued to it, for a full address shown as it is. */
    static String readable(String address) { return PLACE_NUMBER.matcher(address).replaceAll(" "); }

    final String label;

    PostalAddressDisplay(String label) { this.label = label; }

    static PostalAddressDisplay read(String value, PostalAddressDisplay fallback) {
        for (var mode : values()) if (mode.name().equals(value)) return mode;
        return fallback;
    }

    String scanText(String road, String parcel) {
        String roadLine = "도로명  " + compactDisplay(road);
        String parcelLine = "지번  " + compactDisplay(parcel);
        return switch (this) {
            case ROAD -> roadLine;
            case PARCEL -> parcelLine;
            default -> roadLine + "\n" + parcelLine;
        };
    }

    CameraLine cameraLine(Address address, String road, String parcel) {
        if (this != PARCEL && this != ROAD) return null;
        String source = address.lookupAddress();
        var match = BUILDING.matcher(source);
        if (!match.find() || !AREA_PREFIX.matcher(source.substring(0, match.start())).matches()
                || !matchesPostal(match.group(), road, parcel)) return null;

        String detail = address.bannerUnit();
        if (!address.displayAddress().isEmpty() || address.source() == Address.Source.FULL_ADDRESS) {
            detail = source.substring(match.end()).trim();
            if (detail.startsWith("번지")) detail = detail.substring(2).trim();
            var references = PARENTHETICAL.matcher(detail);
            StringBuffer kept = new StringBuffer();
            while (references.find()) {
                if (matchesPostal(references.group(1), road, parcel)) references.appendReplacement(kept, "");
            }
            detail = references.appendTail(kept).toString();
            detail = address.withDetail(detail.trim()).bannerUnit();
        }
        String postal = compactDisplay(this == PARCEL ? parcel : road);
        if (this == PARCEL && !postal.endsWith("번지")) postal += "번지";
        return new CameraLine(detail, "(" + postal + ")");
    }

    private static boolean matchesPostal(String value, String road, String parcel) {
        String normalized = value.trim();
        var match = BUILDING.matcher(normalized);
        if (!match.find()) return false;
        String prefix = normalized.substring(0, match.start());
        String tail = normalized.substring(match.end()).trim();
        if (!AREA_PREFIX.matcher(prefix).matches() || !(tail.isEmpty() || tail.equals("번지"))) return false;
        String key = match.group().replaceAll("\\s+", "");
        return key.equals(buildingKey(road)) || key.equals(buildingKey(parcel));
    }

    private static String buildingKey(String value) {
        var match = BUILDING.matcher(value);
        return match.find() ? match.group().replaceAll("\\s+", "") : "";
    }

    private static String compactDisplay(String value) { return DISPLAY_PREFIX.matcher(value).replaceFirst(""); }
}
