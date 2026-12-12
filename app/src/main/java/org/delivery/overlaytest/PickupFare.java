package org.delivery.overlaytest;

final class PickupFare {
    static final String FIELD = "운임";
    static final String DEFAULT = "4000";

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
