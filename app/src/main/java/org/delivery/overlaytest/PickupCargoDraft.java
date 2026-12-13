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

    PickupCargoDraft(String initial, String originalSource, String fallback, String fallbackSource) {
        this.initial = initial;
        this.originalSource = originalSource;
        this.fallback = fallback;
        this.fallbackSource = fallbackSource;
    }

    String value() {
        return switch (mode) {
            case ORIGINAL -> derivedDefault != null && originalSource.equals("기본값") ? derivedDefault : initial;
            case OVERRIDE -> override;
            case INHERIT -> derivedDefault != null && fallbackSource.equals("기본값") ? derivedDefault : fallback;
        };
    }

    Mode mode() { return mode; }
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
