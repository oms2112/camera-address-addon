package org.delivery.overlaytest;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class PickupBatchItem {
    enum SenderSource { IMPORTED, DIRECT, COMMON }

    final String id = UUID.randomUUID().toString();
    private final Map<String, String> local = new LinkedHashMap<>();
    private final Map<String, String> sharedFields = new LinkedHashMap<>();
    private final Set<String> sharedReview = new LinkedHashSet<>();
    private final Set<String> manual = new LinkedHashSet<>();
    private final Set<String> confirmed = new LinkedHashSet<>();
    private final Set<String> uncertain = new LinkedHashSet<>();
    boolean selected = true;
    boolean expanded;
    private boolean emptyDeliveryMessage;
    private SenderSource senderSource = SenderSource.IMPORTED;
    String reviewedDuplicate;
    // UTF-16 bounds in the pasted original, not in a concatenated sender template.
    PickupRecipientList.Range sourceRange;
    String sourceText = "";

    PickupBatchItem() {}

    static PickupBatchItem directDraft() {
        var item = new PickupBatchItem();
        item.senderSource = SenderSource.DIRECT;
        return item;
    }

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
        confirmed.addAll(template.confirmed);
        uncertain.addAll(template.uncertain);
        sourceRange = template.sourceRange;
        sourceText = template.sourceText;
        emptyDeliveryMessage = template.emptyDeliveryMessage;
        senderSource = template.senderSource;
    }

    String local(String key) { return local.getOrDefault(key, ""); }
    boolean explicit(String key) { return local.containsKey(key); }
    boolean manual(String key) { return manual.contains(key); }
    boolean confirmed(String key) { return confirmed.contains(key); }
    String shared(String key) { return sharedFields.getOrDefault(key, ""); }
    boolean uncertain(String key) { return uncertain.contains(key); }
    boolean sharedUncertain(String key) { return sharedReview.contains(key); }
    boolean hasAnalysis() { return !local.isEmpty() || !sharedFields.isEmpty() || !uncertain.isEmpty(); }
    boolean hasEmptyDeliveryMessage() { return emptyDeliveryMessage; }
    boolean choosesSender() { return senderSource != SenderSource.IMPORTED; }
    boolean usesCommonSender() { return senderSource == SenderSource.COMMON; }
    void useCommonSender(boolean enabled) { senderSource = enabled ? SenderSource.COMMON : SenderSource.DIRECT; }
    void emptyDeliveryMessage() { emptyDeliveryMessage = true; local.put("배송요청사항", ""); }

    void inheritImport(Map<String, String> common, Set<String> review) {
        common.forEach(sharedFields::putIfAbsent);
        for (String key : review)
            if (!sharedFields.containsKey(key)) sharedReview.add(key);
    }

    void edit(String key, String value) {
        if (key.equals("배송요청사항")) emptyDeliveryMessage = false;
        local.put(key, value.trim());
        manual.add(key);
        confirmed.remove(key);
        uncertain.remove(key);
    }

    void saveContact(String key, String value, boolean reviewed) {
        String draft = value.trim();
        String field = key.substring(1);
        var decision = PickupPartyEdit.decision(field, local(key), draft, reviewed && uncertain(key));
        if (decision == PickupPartyEdit.Decision.EDIT) {
            boolean unresolvedBlank = uncertain(key) && draft.isEmpty();
            edit(key, draft);
            if (unresolvedBlank) uncertain.add(key);
        } else if (decision == PickupPartyEdit.Decision.CONFIRM) {
            edit(key, draft);
            confirmed.add(key);
        }
    }

    void inherit(String key) {
        if (key.equals("배송요청사항")) emptyDeliveryMessage = false;
        local.remove(key);
        manual.remove(key);
        confirmed.remove(key);
        uncertain.remove(key);
    }
}
