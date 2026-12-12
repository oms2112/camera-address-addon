package org.delivery.overlaytest;

import java.util.List;

record PickupBatchResult(List<PickupBatchItem> items, List<String> errors, boolean confirmationRequired,
                         boolean recipientList) {
    PickupBatchResult(List<PickupBatchItem> items, List<String> errors, boolean confirmationRequired) {
        this(items, errors, confirmationRequired, false);
    }
}
