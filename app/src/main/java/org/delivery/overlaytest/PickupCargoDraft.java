package org.delivery.overlaytest;

/** Holds an editor's pending override separately from its displayed effective value. */
final class PickupCargoDraft {
    enum Mode { ORIGINAL, OVERRIDE, INHERIT }

    final String initial;
    final String originalSource;
    final String fallback;
    final String fallbackSource;
    private Mode mode = Mode.ORIGINAL;
    private String override = "";
    private String derivedDefault;
    private final String initialHint;

    PickupCargoDraft(String initial, String originalSource, String fallback, String fallbackSource) {
        this(initial, originalSource, fallback, fallbackSource, null);
    }

    private PickupCargoDraft(String initial, String originalSource, String fallback, String fallbackSource, String initialHint) {
        this.initial = initial;
        this.originalSource = originalSource;
        this.fallback = fallback;
        this.fallbackSource = fallbackSource;
        this.initialHint = initialHint;
    }

    static PickupCargoDraft optional(String initial, String originalSource, String fallback, String fallbackSource, String initialHint) {
        return new PickupCargoDraft(initial, originalSource, fallback, fallbackSource, initialHint);
    }

    boolean optional() { return initialHint != null; }
    String inputValue() { return optional() && mode == Mode.INHERIT ? "" : value(); }
    String inputHint() {
        if (!optional()) return "";
        return switch (mode) {
            case ORIGINAL -> initialHint;
            case INHERIT -> fallback;
            case OVERRIDE -> "";
        };
    }

    void editInput(String value, boolean pin) {
        if (optional() && value.isEmpty()) {
            if (initial.isEmpty()) {
                if (mode != Mode.INHERIT) mode = Mode.ORIGINAL;
            } else inherit();
        } else edit(value, pin);
    }

    String value() {
        return switch (mode) {
            case ORIGINAL -> derivedDefault != null && originalSource.equals("기본값") ? derivedDefault : initial;
            case OVERRIDE -> override;
            case INHERIT -> derivedDefault != null && fallbackSource.equals("기본값") ? derivedDefault : fallback;
        };
    }

    Mode mode() { return mode; }
    String declaredValueIssue() {
        return mode == Mode.OVERRIDE && !value().isEmpty() && !PickupFare.validDeclaredValue(value())
                ? "화물가액을 10,000원 이상 입력하세요." : null;
    }
    void useDerivedDefault(String value) { derivedDefault = value; }

    void edit(String value, boolean pin) {
        String effectiveInitial = derivedDefault != null && originalSource.equals("기본값") ? derivedDefault : initial;
        if (!pin && value.equals(effectiveInitial) && mode != Mode.INHERIT) {
            mode = Mode.ORIGINAL;
        } else {
            override = value;
            mode = Mode.OVERRIDE;
        }
    }

    void inherit() { mode = Mode.INHERIT; }
}
