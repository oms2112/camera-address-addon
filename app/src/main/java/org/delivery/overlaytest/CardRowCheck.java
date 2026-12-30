package org.delivery.overlaytest;

import java.util.List;
import java.util.regex.Pattern;

/** Tells a whole zone card from loose texts in the card row. */
final class CardRowCheck {
    private static final Pattern COUNT = Pattern.compile("^\\d{1,4}$");
    private static final Pattern BOTH = Pattern.compile("^집\\s*(\\d{0,4})\\s*/\\s*배\\s*(\\d{0,4})$");
    private static final Pattern TIME = Pattern.compile("^\\d{1,2}(?::\\d{2})?\\s*~\\s*\\d{1,2}(?::\\d{2})?\\s*시?$");

    /** For a row whose cards have no box of their own: whether these texts, in order, make up one whole card. */
    static boolean whole(List<String> texts) {
        if (texts.isEmpty()) return false;
        String last = texts.get(texts.size() - 1).strip();
        return BOTH.matcher(last).matches() || COUNT.matcher(last).matches()
                && texts.stream().anyMatch(text -> TIME.matcher(text.strip()).matches());
    }
}
