package org.delivery.overlaytest;

import android.accessibilityservice.InputMethod.AccessibilityInputConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.delivery.overlaytest.PickupInputTest.Node;

final class PickupFareKeyboard {
    static boolean erase(DeliveryService service, Node field) {
        if (Build.VERSION.SDK_INT < 33) return set(field, "");
        var pair = connection(service, field);
        if (pair == null || pair.visible().isEmpty()) return false;
        key(pair.input(), KeyEvent.KEYCODE_MOVE_END);
        for (int i = 0; i < pair.visible().length(); i++) key(pair.input(), KeyEvent.KEYCODE_DEL);
        return true;
    }

    static boolean type(DeliveryService service, Node field, String digits) {
        if (digits.isEmpty() || !PickupFare.digits(digits).equals(digits)) return false;
        if (Build.VERSION.SDK_INT < 33) return set(field, digits);
        var pair = connection(service, field);
        if (pair == null || !PickupFare.cleared(pair.visible())) return false;
        for (int i = 0; i < digits.length(); i++) key(pair.input(), KeyEvent.KEYCODE_0 + digits.charAt(i) - '0');
        return true;
    }

    private record Editor(AccessibilityInputConnection input, String visible) {}

    private static Editor connection(DeliveryService service, Node field) {
        if (service == null || !field.info.isFocused() || !field.info.isEditable()
                || !DeliveryService.MALPS.contentEquals(String.valueOf(field.info.getPackageName()))) return null;
        var ime = service.getInputMethod();
        if (ime == null || !ime.getCurrentInputStarted()) return null;
        var info = ime.getCurrentInputEditorInfo();
        var input = ime.getCurrentInputConnection();
        if (info == null || !DeliveryService.MALPS.equals(info.packageName) || input == null) return null;
        var surrounding = input.getSurroundingText(48, 48, 0);
        if (surrounding == null || surrounding.getOffset() != 0) return null;
        String text = surrounding.getText().toString();
        if (!text.equals(field.value()) && (!(PickupFare.cleared(text) && PickupFare.cleared(field.value()))
                && !text.replace(",", "").equals(field.value().replace(",", "")))) return null;
        if (!text.isEmpty() && PickupFare.digits(text).isEmpty()) return null;
        return new Editor(input, text);
    }

    private static void key(AccessibilityInputConnection input, int code) {
        long now = SystemClock.uptimeMillis();
        input.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        input.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0));
    }

    private static boolean set(Node field, String value) {
        if (!field.info.isFocused() || !field.info.isEditable()) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        return field.info.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    private PickupFareKeyboard() {}
}
