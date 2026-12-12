package org.delivery.overlaytest;

/** One durable attempt per row. A recorded success is never demoted. */
final class PickupBatchRunState {
    record Sender(String name, String phone, String alternatePhone, String base, String detail) {}
    enum Stage { PENDING, INPUT, READY, SEARCHING, WAITING, SUCCESS, ERROR, UNCERTAIN, STOPPED }
    private final Stage[] stages;
    private int index;
    private boolean awaitingReset, automaticConsentClaimed, automaticClickClaimed;

    PickupBatchRunState(int count) {
        if (count < 1 || count > 20) throw new IllegalArgumentException("batch size");
        stages = new Stage[count];
        java.util.Arrays.fill(stages, Stage.PENDING);
    }

    int index() { return index; }
    int total() { return stages.length; }
    Stage stage() { return stages[index]; }
    boolean awaitingReset() { return awaitingReset; }
    int count(Stage stage) {
        int count = 0;
        for (Stage value : stages) if (value == stage) count++;
        return count;
    }

    void input() { transition(Stage.PENDING, Stage.INPUT); }
    void ready() { transition(Stage.INPUT, Stage.READY); }
    void arm() { arm(false); }
    void arm(boolean automatic) {
        transition(Stage.READY, automatic ? Stage.SEARCHING : Stage.WAITING);
        automaticConsentClaimed = false;
        automaticClickClaimed = false;
    }

    boolean claimAutomaticConsent(boolean verified) {
        if (stage() != Stage.SEARCHING || !verified || automaticConsentClaimed || automaticClickClaimed) return false;
        automaticConsentClaimed = true;
        return true;
    }

    boolean claimAutomaticClick(boolean consent, boolean verified) {
        if (stage() != Stage.SEARCHING || !consent || !verified || automaticClickClaimed) return false;
        automaticClickClaimed = true;
        transition(Stage.SEARCHING, Stage.WAITING);
        return true;
    }
    boolean observeManualClick() {
        if (stage() == Stage.SEARCHING) transition(Stage.SEARCHING, Stage.WAITING);
        return stage() == Stage.WAITING;
    }

    boolean success() {
        if (stage() != Stage.WAITING) return false;
        stages[index] = Stage.SUCCESS;
        awaitingReset = true;
        return true;
    }

    boolean advance(boolean clean) {
        if (!awaitingReset || !clean) return false;
        awaitingReset = false;
        if (index + 1 == stages.length) return false;
        index++;
        return true;
    }

    boolean skipInput(boolean clean) {
        if (!clean || stage() != Stage.INPUT) return false;
        stages[index] = Stage.ERROR;
        if (index + 1 == stages.length) return false;
        index++;
        return true;
    }

    void stop() {
        if (stage() == Stage.WAITING) stages[index] = Stage.UNCERTAIN;
        else if (stage() != Stage.SUCCESS) stages[index] = Stage.STOPPED;
    }

    Stage recorded(int position) { return stages[position]; }
    private void transition(Stage from, Stage to) {
        if (stage() != from) throw new IllegalStateException("batch transition");
        stages[index] = to;
    }
}
