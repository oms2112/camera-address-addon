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

    PickupCargoDraft(String initial, String originalSource, String fallback, String fallbackSource) {
        this.initial = initial;
        this.originalSource = originalSource;
        this.fallback = fallback;
        this.fallbackSource = fallbackSource;
    }

    String value() {
        return switch (mode) {
            case ORIGINAL -> initial;
            case OVERRIDE -> override;
            case INHERIT -> fallback;
        };
    }

    Mode mode() { return mode; }

    void edit(String value, boolean pin) {
        if (!pin && value.equals(initial) && mode != Mode.INHERIT) {
            mode = Mode.ORIGINAL;
        } else {
            override = value;
            mode = Mode.OVERRIDE;
        }
    }

    void inherit() { mode = Mode.INHERIT; }
}
