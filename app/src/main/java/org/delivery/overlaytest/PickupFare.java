package org.delivery.overlaytest;

final class PickupFare {
    static final String FIELD = "운임";
    static final String DEFAULT = "4000";
    static final String SIZE = "5kg 110cm 이하";
    static final String[] SIZES = {SIZE, "15kg 130cm 이하", "25kg 160cm 이하"};

    static String minimum(String size) {
        return switch (size) {
            case "5kg 110cm 이하" -> "4000";
            case "15kg 130cm 이하" -> "5000";
            case "25kg 160cm 이하" -> "6000";
            default -> "";
        };
    }

    static String defaultFor(String size) {
        String value = minimum(size);
        return value.isEmpty() ? DEFAULT : value;
    }

    static String issue(String value, String size) {
        String fare = digits(value), minimum = minimum(size);
        if (fare.isEmpty()) return "0 이상의 원 단위 정수를 입력하세요.";
        if (!minimum.isEmpty() && (fare.length() < minimum.length()
                || fare.length() == minimum.length() && fare.compareTo(minimum) < 0))
            return "선택한 박스 규격의 최소 운임은 " + display(minimum) + "입니다.";
        return null;
    }

    static boolean weightConflict(String size, String weight) {
        if (minimum(size).isEmpty() || weight.isBlank()) return false;
        try { return new java.math.BigDecimal(weight).compareTo(new java.math.BigDecimal(size.substring(0, size.indexOf("kg")))) > 0; }
        catch (NumberFormatException invalid) { return true; }
    }

    static String digits(String text) {
        String value = text.trim();
        if (!value.matches("(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)")) return "";
        return value.replace(",", "").replaceFirst("^0+(?=[0-9])", "");
    }

    static String displayedDigits(String text) {
        return digits(text.trim().replaceFirst("\\s*원$", ""));
    }

    static String display(String text) {
        String value = digits(text);
        return value.isEmpty() ? "" : value.replaceAll("\\B(?=(\\d{3})+(?!\\d))", ",") + "원";
    }

    static boolean cleared(String text) {
        return text.isBlank() || "0".equals(displayedDigits(text));
    }

    static boolean validDeclaredValue(String text) {
        String digits = displayedDigits(text);
        return digits.length() >= 5 && digits.length() <= 9;
    }

    private PickupFare() {}
}
