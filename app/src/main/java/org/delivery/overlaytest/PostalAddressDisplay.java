package org.delivery.overlaytest;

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

    record CameraLine(String detail, String postal) {}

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
