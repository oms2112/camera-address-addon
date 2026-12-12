package org.delivery.overlaytest;

import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

final class OverlayRemoval {
    static <T extends View> T hideAndRemove(WindowManager manager, T view) {
        if (view == null) return null;
        view.setVisibility(View.INVISIBLE);
        if (view instanceof TextView text) text.setText("");
        try {
            manager.removeViewImmediate(view);
            return null;
        } catch (IllegalArgumentException alreadyRemoved) {
            return null;
        } catch (RuntimeException immediateFailure) {
            try {
                manager.removeView(view);
                return null;
            } catch (IllegalArgumentException alreadyRemoved) {
                return null;
            } catch (RuntimeException removeFailed) {
                return view;
            }
        }
    }

    private OverlayRemoval() {}
}
