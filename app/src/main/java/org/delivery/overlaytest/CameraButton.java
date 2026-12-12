package org.delivery.overlaytest;

import android.view.accessibility.AccessibilityNodeInfo;

final class CameraButton {
    private AccessibilityNodeInfo match;
    private boolean ambiguous;
    private int visited;

    enum Result { UNAVAILABLE, CLICKED, FAILED }

    static Result clickUnique(AccessibilityNodeInfo root, String owner) {
        CameraButton search = new CameraButton();
        try {
            search.find(root, owner, 0);
            if (search.ambiguous || search.match == null) return Result.UNAVAILABLE;
            return search.match.performAction(AccessibilityNodeInfo.ACTION_CLICK) ? Result.CLICKED : Result.FAILED;
        } finally {
            if (search.match != null) search.match.recycle();
        }
    }

    private void find(AccessibilityNodeInfo node, String owner, int depth) {
        if (ambiguous) return;
        if (++visited > 2000 || depth > 48) {
            ambiguous = true;
            return;
        }
        CharSequence pkg = node.getPackageName();
        if (!node.isVisibleToUser() || !node.isEnabled() || pkg == null || !owner.contentEquals(pkg)) return;
        if (node.isClickable() && (identifiesCamera(node, owner) || hasCameraIcon(node, owner))) {
            if (match == null) match = AccessibilityNodeInfo.obtain(node);
            else ambiguous = true;
            return;
        }
        for (int index = 0; index < node.getChildCount() && !ambiguous; index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child == null) {
                ambiguous = true;
                break;
            }
            try {
                find(child, owner, depth + 1);
            } finally {
                child.recycle();
            }
        }
    }

    private static boolean identifiesCamera(AccessibilityNodeInfo node, String owner) {
        return cameraLabel(node.getContentDescription()) || cameraLabel(node.getText())
                || cameraId(node.getViewIdResourceName(), owner);
    }

    private static boolean hasCameraIcon(AccessibilityNodeInfo button, String owner) {
        if (button.getChildCount() != 1) return false;
        AccessibilityNodeInfo icon = button.getChild(0);
        if (icon == null) return false;
        try {
            CharSequence pkg = icon.getPackageName();
            return pkg != null && owner.contentEquals(pkg) && icon.isVisibleToUser() && icon.isEnabled()
                    && !icon.isClickable() && icon.getChildCount() == 0 && identifiesCamera(icon, owner);
        } finally {
            icon.recycle();
        }
    }

    private static boolean cameraLabel(CharSequence label) {
        if (label == null || label.length() > 32) return false;
        return switch (label.toString().replaceAll("\\s+", "").toLowerCase(java.util.Locale.ROOT)) {
            case "카메라", "카메라열기", "카메라실행", "카메라촬영", "카메라버튼", "사진촬영", "사진촬영버튼", "사진찍기",
                    "camera", "opencamera", "takephoto", "takepicture" -> true;
            default -> false;
        };
    }

    private static boolean cameraId(String id, String owner) {
        if (id == null || !id.startsWith(owner + ":id/")) return false;
        return switch (id.substring(owner.length() + 4)) {
            case "camera", "btn_camera", "camera_button", "button_camera", "iv_camera", "img_camera" -> true;
            default -> false;
        };
    }
}