package org.delivery.overlaytest;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class Screen {
    private static final int MAX_NODES = 2000;
    private static final int MAX_DEPTH = 48;
    private final Map<String, Integer> classes = new TreeMap<>();
    private final Set<String> ids = new TreeSet<>();
    private int nodes;
    boolean photoSignTitle;
    boolean deliveryListTitle;
    boolean scanListTitle;
    boolean incomplete;
    final List<Address> selectedAddresses;
    final Set<String> phoneTails;
    private final List<ScanList.Field> scanFields = new ArrayList<>();

    Screen(AccessibilityNodeInfo source, String packageName, String savedPhotoSignKey, AddressAliases aliases) {
        this(source, packageName, savedPhotoSignKey, aliases, false);
    }

    Screen(AccessibilityNodeInfo source, String packageName, String savedPhotoSignKey, AddressAliases aliases,
           boolean collectScanFields) {
        List<String> fields = new ArrayList<>();
        visit(source, packageName, 0, fields, collectScanFields);
        if (!incomplete && !deliveryListTitle && !scanListTitle && !savedPhotoSignKey.isEmpty()
                && savedPhotoSignKey.equals(structureKey())) photoSignTitle = true;
        selectedAddresses = !incomplete && photoSignTitle
                ? SelectedAddresses.read(fields, aliases) : Collections.emptyList();
        phoneTails = !incomplete && photoSignTitle ? PhoneMemo.tails(fields) : Collections.emptySet();
    }

    ScanList.Snapshot scanSnapshot() {
        return ScanList.read(scanFields);
    }

    private void visit(AccessibilityNodeInfo node, String packageName, int depth, List<String> fields,
                       boolean collectScanFields) {
        if (depth > MAX_DEPTH || ++nodes > MAX_NODES) {
            incomplete = true;
            return;
        }
        CharSequence owner = node.getPackageName();
        if (!node.isVisibleToUser() || owner == null || !packageName.contentEquals(owner)) return;

        CharSequence type = node.getClassName();
        String name = type == null ? "" : type.toString();
        if (!name.matches("[A-Za-z0-9_.$]{1,160}")) name = "?";
        classes.merge(name, 1, Integer::sum);
        String id = node.getViewIdResourceName();
        if (id != null && id.startsWith(packageName + ":id/")
                && id.matches("[A-Za-z0-9_.]+:id/[A-Za-z0-9_]{1,80}")) ids.add(id);

        int childCount = node.getChildCount();
        if (!node.isPassword() && !node.isEditable()) {
            CharSequence text = node.getText();
            if (text == null || text.length() == 0) text = node.getContentDescription();
            if (text != null && text.length() > 0 && text.length() <= 350) {
                String value = text.toString().trim();
                if (childCount == 0) fields.add(value);
                if (collectScanFields && (childCount == 0 || value.contains("출발확정")
                        || ScanList.isCashBadge(value))) {
                    Rect bounds = new Rect();
                    node.getBoundsInScreen(bounds);
                    if (!bounds.isEmpty()) scanFields.add(new ScanList.Field(value,
                            bounds.left, bounds.top, bounds.right, bounds.bottom));
                }
                if (value.length() <= 30) {
                    String label = value.replaceAll("\\s+", "");
                    photoSignTitle |= "사진촬영/서명".equals(label);
                    deliveryListTitle |= "배달완료".equals(label);
                    scanListTitle |= "집배달예정".equals(label);
                }
            }
        }
        for (int i = 0; i < childCount && !incomplete; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                incomplete = true;
                break;
            }
            try {
                visit(child, packageName, depth + 1, fields, collectScanFields);
            } finally {
                child.recycle();
            }
        }
    }

    private String structureKey() {
        String data = classes.toString() + ids;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte value : hash) {
                result.append(Character.forDigit((value & 0xff) >>> 4, 16));
                result.append(Character.forDigit(value & 0x0f, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
