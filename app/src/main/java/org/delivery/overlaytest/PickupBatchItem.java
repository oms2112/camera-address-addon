package org.delivery.overlaytest;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class PickupBatchItem {
    final String id = UUID.randomUUID().toString();
    private final Map<String, String> local = new LinkedHashMap<>();
    private final Map<String, String> sharedFields = new LinkedHashMap<>();
    private final Set<String> sharedReview = new LinkedHashSet<>();
    private final Set<String> manual = new LinkedHashSet<>();
    private final Set<String> uncertain = new LinkedHashSet<>();
    boolean selected = true;
    boolean expanded;
    String reviewedDuplicate;
    // UTF-16 bounds in the pasted original, not in a concatenated sender template.
    PickupRecipientList.Range sourceRange;

    PickupBatchItem() {}

    static PickupBatchItem recipient(Map<String, String> fields, Set<String> review) {
        var item = new PickupBatchItem();
        item.local.putAll(fields);
        item.uncertain.addAll(review);
        return item;
    }

    PickupBatchItem(PickupText.Result result, boolean shared) {
        result.fields().forEach((key, value) -> (shared && key.startsWith("s") ? sharedFields : local).put(key, value));
        uncertain.addAll(result.uncertain());
    }

    PickupBatchItem(PickupBatchItem template) {
        local.putAll(template.local);
        sharedFields.putAll(template.sharedFields);
        sharedReview.addAll(template.sharedReview);
        manual.addAll(template.manual);
        uncertain.addAll(template.uncertain);
        sourceRange = template.sourceRange;
    }

    String local(String key) { return local.getOrDefault(key, ""); }
    boolean explicit(String key) { return local.containsKey(key); }
    boolean manual(String key) { return manual.contains(key); }
    String shared(String key) { return sharedFields.getOrDefault(key, ""); }
    boolean uncertain(String key) { return uncertain.contains(key); }
    boolean sharedUncertain(String key) { return sharedReview.contains(key); }
    boolean hasAnalysis() { return !local.isEmpty() || !sharedFields.isEmpty() || !uncertain.isEmpty(); }

    void inheritImport(Map<String, String> common, Set<String> review) {
        common.forEach(sharedFields::putIfAbsent);
        for (String key : review)
            if (!sharedFields.containsKey(key)) sharedReview.add(key);
    }

    void edit(String key, String value) {
        local.put(key, value.trim());
        manual.add(key);
        uncertain.remove(key);
    }

    void inherit(String key) {
        local.remove(key);
        manual.remove(key);
        uncertain.remove(key);
    }
}
