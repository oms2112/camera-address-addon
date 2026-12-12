package org.delivery.overlaytest;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class PickupBatchItem {
    final String id = UUID.randomUUID().toString();
    private final Map<String, String> local = new LinkedHashMap<>();
    private final Map<String, String> sharedSender = new LinkedHashMap<>();
    private final Set<String> manual = new LinkedHashSet<>();
    private final Set<String> uncertain = new LinkedHashSet<>();
    boolean selected = true;
    boolean expanded;
    String reviewedDuplicate;

    PickupBatchItem() {}

    static PickupBatchItem recipient(Map<String, String> fields, Set<String> review) {
        var item = new PickupBatchItem();
        item.local.putAll(fields);
        item.uncertain.addAll(review);
        return item;
    }

    PickupBatchItem(PickupText.Result result, boolean shared) {
        result.fields().forEach((key, value) -> (shared && key.startsWith("s") ? sharedSender : local).put(key, value));
        uncertain.addAll(result.uncertain());
    }

    PickupBatchItem(PickupBatchItem template) {
        local.putAll(template.local);
        sharedSender.putAll(template.sharedSender);
        manual.addAll(template.manual);
        uncertain.addAll(template.uncertain);
    }

    String local(String key) { return local.getOrDefault(key, ""); }
    boolean explicit(String key) { return local.containsKey(key); }
    boolean manual(String key) { return manual.contains(key); }
    String shared(String key) { return sharedSender.getOrDefault(key, ""); }
    boolean uncertain(String key) { return uncertain.contains(key); }
    boolean hasAnalysis() { return !local.isEmpty() || !sharedSender.isEmpty() || !uncertain.isEmpty(); }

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
