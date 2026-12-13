package org.delivery.overlaytest;

import java.util.List;
import java.util.Map;

record PickupBatchResult(List<PickupBatchItem> items, List<String> errors, boolean confirmationRequired,
                         boolean recipientList, Map<String, String> common, int expectedCount,
                         boolean commonScope, boolean boundaryReview, List<PickupRecipientList.Range> excluded) {
    PickupBatchResult(List<PickupBatchItem> items, List<String> errors, boolean confirmationRequired) {
        this(items, errors, confirmationRequired, false, Map.of(), 0, false, false, List.of());
    }
}
