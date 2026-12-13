package org.delivery.overlaytest;

import java.util.List;

/** Host regression for the editor state and its effective-value contract with a batch. */
public final class PickupCargoDraftFixtures {
    private static int checks;

    public static void main(String[] args) {
        var batch = new PickupBatch();
        var item = new PickupBatchItem();
        var sibling = new PickupBatchItem();
        batch.add(List.of(item, sibling));
        String fare = PickupFare.FIELD;
        var defaultFare = new PickupCargoDraft(batch.get(item, fare), batch.origin(item, fare), "4000", "기본값");
        check(defaultFare.value().equals("4000"), "initial effective default");
        defaultFare.useDerivedDefault("5000");
        check(defaultFare.value().equals("5000") && defaultFare.mode() == PickupCargoDraft.Mode.ORIGINAL, "changing size refreshes an unpinned default");
        defaultFare.edit("5001", true);
        defaultFare.useDerivedDefault("6000");
        check(defaultFare.value().equals("5001"), "derived default never overwrites explicit fare");
        defaultFare.inherit();
        check(defaultFare.value().equals("6000"), "restore previews current size default");
        defaultFare = new PickupCargoDraft(batch.get(item, fare), batch.origin(item, fare), "4000", "기본값");
        check(defaultFare.mode() == PickupCargoDraft.Mode.ORIGINAL && batch.common(fare).isEmpty(), "display is not an override");
        defaultFare.edit("5251", false);
        check(defaultFare.mode() == PickupCargoDraft.Mode.OVERRIDE && batch.get(item, fare).equals("4000"), "unapplied edit stays local to draft");
        defaultFare.edit("4000", false);
        check(defaultFare.mode() == PickupCargoDraft.Mode.ORIGINAL, "unchanged edit does not become common");
        defaultFare.edit("4000", true);
        check(defaultFare.mode() == PickupCargoDraft.Mode.OVERRIDE, "pinning the same value is explicit");
        defaultFare.edit("5251", false);
        item.edit(fare, defaultFare.value());
        batch.setCommon(fare, "6703");
        check(batch.get(item, fare).equals("5251") && batch.get(sibling, fare).equals("6703"), "override precedes common");
        var reset = new PickupCargoDraft(batch.get(item, fare), batch.origin(item, fare), batch.common(fare), "공통값");
        reset.inherit();
        check(reset.mode() == PickupCargoDraft.Mode.INHERIT && reset.value().equals("6703"), "reset previews common");
        check(batch.get(item, fare).equals("5251"), "cancel leaves override intact");
        item.inherit(fare);
        check(batch.get(item, fare).equals("6703") && batch.origin(item, fare).equals("공통"), "saved reset restores inheritance");
        var request = new PickupCargoDraft("배송 전 연락바랍니다.", "기본값", "배송 전 연락바랍니다.", "기본값");
        request.edit("없음", true);
        item.edit("배송요청사항", request.value());
        check(batch.get(item, "배송요청사항").equals("없음") && !batch.issues(item).contains("배송요청사항"), "explicit none is valid");
        request.edit("", true);
        item.edit("배송요청사항", request.value());
        check(batch.get(item, "배송요청사항").isEmpty() && batch.issues(item).contains("배송요청사항"), "explicit blank is not none");
        item.edit("신선식품", "아니오");
        batch.setCommon("신선식품", "예");
        check(batch.get(item, "신선식품").equals("아니오") && !batch.issues(item).contains("신선식품"), "explicit OFF overrides common ON");
        check(PickupFare.digits("5,251").equals("5251") && PickupFare.digits("-5251").isEmpty()
                && PickupFare.digits("5251.1").isEmpty(), "won amount supports exact won and rejects invalid input");
        System.out.println(checks + " cargo editor checks passed");
    }

    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
        checks++;
    }
}
