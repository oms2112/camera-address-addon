package org.delivery.overlaytest;

import java.util.List;

record PickupBatchResult(List<PickupBatchItem> items, List<String> errors, boolean confirmationRequired) {}
