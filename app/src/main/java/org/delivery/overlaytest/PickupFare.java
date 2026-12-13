package org.delivery.overlaytest;

final class PickupFare {
    static final String FIELD = "운임";
    static final String TOTAL = "총 운임";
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

    static String quantityIssue(String raw) {
        if (raw.matches("-[0-9]+|0+")) return "박스 수량은 1박스 이상이어야 합니다.";
        return raw.matches("[1-9][0-9]{0,3}") ? null : "박스 수량은 1~9999박스의 정수여야 합니다.";
    }

    record Amounts(String perBox, String reportedTotal, String total, String suppliedToForm, String issue) {}

    /** The legacy form receives the stated value, never the computed settlement. */
    static Amounts amounts(String perBox, String reported, String quantity, String size, boolean perBoxSpecified) {
        String box = digits(perBox), total = digits(reported);
        boolean explicitTotal = !reported.isBlank();
        if (quantityIssue(quantity) != null || explicitTotal && total.isEmpty())
            return new Amounts(box, total, "", perBoxSpecified || !explicitTotal ? box : total,
                    explicitTotal && total.isEmpty() ? "총 운임을 확인하세요." : quantityIssue(quantity));
        java.math.BigInteger n = new java.math.BigInteger(quantity);
        if (explicitTotal && !perBoxSpecified) {
            String min = minimum(size);
            String error = !min.isEmpty() && new java.math.BigInteger(total).compareTo(new java.math.BigInteger(min).multiply(n)) < 0
                    ? "총 운임이 규격별 최소 박스당 운임과 수량의 합계보다 낮습니다." : null;
            return new Amounts("", total, total, total, error);
        }
        String error = issue(perBox, size);
        if (box.isEmpty()) return new Amounts("", total, "", "", error);
        String extended = new java.math.BigInteger(box).multiply(n).toString();
        if (explicitTotal && !extended.equals(total) && error == null) error = "박스당 운임과 명시된 합계가 일치하지 않습니다.";
        return new Amounts(box, total, explicitTotal ? total : extended, box, error);
    }

    static String perBoxFromTotal(String total, String quantity) {
        String amount = digits(total);
        if (amount.isEmpty() || quantityIssue(quantity) != null) return "";
        var pair = new java.math.BigInteger(amount).divideAndRemainder(new java.math.BigInteger(quantity));
        return pair[1].signum() == 0 ? pair[0].toString() : "";
    }

    static String cardFare(Amounts amount, String quantity) {
        if (amount.total().isEmpty()) return "운임 확인 필요";
        if (!amount.reportedTotal().isEmpty()) return "총 " + display(amount.reportedTotal()) + " (명시)";
        if ("1".equals(quantity)) return display(amount.perBox());
        return display(amount.perBox()) + " × " + quantity + " = " + display(amount.total());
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
