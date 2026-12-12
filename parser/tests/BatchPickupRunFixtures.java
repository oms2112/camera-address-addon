package org.delivery.overlaytest;

public final class BatchPickupRunFixtures {
    public static void main(String[] args) {
        var full = new PickupBatchRunState(20);
        for (int i = 0; i < 20; i++) {
            require(full.index() == i && full.stage() == PickupBatchRunState.Stage.PENDING);
            require(!full.success());
            full.input();
            require(!full.success());
            full.ready();
            require(!full.success());
            full.arm();
            require(!full.skipInput(true));
            require(full.success() && !full.success());
            require(!full.advance(false) && full.awaitingReset() && full.index() == i);
            require(full.recorded(i) == PickupBatchRunState.Stage.SUCCESS);
            require(full.advance(true) == (i < 19));
        }
        require(full.count(PickupBatchRunState.Stage.SUCCESS) == 20);
        var auto = new PickupBatchRunState(1);
        auto.input();
        require(!auto.claimAutomaticClick(true, true));
        auto.ready();
        auto.arm();
        require(!auto.claimAutomaticConsent(false));
        require(auto.claimAutomaticConsent(true));
        require(!auto.claimAutomaticConsent(true));
        require(!auto.claimAutomaticClick(false, true));
        require(!auto.claimAutomaticClick(true, false));
        require(auto.claimAutomaticClick(true, true));
        require(!auto.claimAutomaticClick(true, true));
        require(auto.success());
        require(!auto.claimAutomaticClick(true, true));
        var uncertain = new PickupBatchRunState(2);
        uncertain.input();
        uncertain.ready();
        uncertain.arm();
        uncertain.stop();
        require(uncertain.stage() == PickupBatchRunState.Stage.UNCERTAIN && !uncertain.success());
        require(uncertain.index() == 0 && uncertain.recorded(1) == PickupBatchRunState.Stage.PENDING);
        var cancelled = new PickupBatchRunState(2);
        cancelled.input();
        cancelled.stop();
        require(cancelled.stage() == PickupBatchRunState.Stage.STOPPED && !cancelled.advance(true));
        var resetFailure = new PickupBatchRunState(2);
        resetFailure.input();
        resetFailure.ready();
        resetFailure.arm();
        resetFailure.success();
        resetFailure.stop();
        require(resetFailure.stage() == PickupBatchRunState.Stage.SUCCESS);
        var skip = new PickupBatchRunState(2);
        skip.input();
        require(!skip.skipInput(false));
        require(skip.skipInput(true));
        require(skip.recorded(0) == PickupBatchRunState.Stage.ERROR && skip.index() == 1);
        var a = new PickupBatchRunState.Sender("sender-a", "01", "", "base", "detail");
        var same = new PickupBatchRunState.Sender("sender-a", "01", "", "base", "detail");
        var alternate = new PickupBatchRunState.Sender("sender-a", "01", "02", "base", "detail");
        var different = new PickupBatchRunState.Sender("sender-b", "03", "", "base", "detail");
        var list = java.util.List.of(a, same, alternate, different, different);
        boolean[] matches = {true, false, false, true};
        for (int i = 0; i < matches.length; i++) require(list.get(i).equals(list.get(i + 1)) == matches[i]);
        require(!a.equals(new PickupBatchRunState.Sender("sender-a", "01", "", "base", "")));
        System.out.println("Batch state: 20 orders, duplicate success, reset failure, uncertain stop, clean skip passed");
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("unexpected batch state");
    }
}
