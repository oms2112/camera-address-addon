package org.delivery.overlaytest;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class AddonTile extends TileService {
    private SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (AddonState.ENABLED.equals(key) || Activation.CODE.equals(key) || OnlineLicense.CODE.equals(key)
                || OnlineLicense.REVISION.equals(key) || TrialAccess.GRANT.equals(key)) updateTile();
    };

    @Override public void onStartListening() {
        super.onStartListening();
        preferences = AddonState.preferences(this);
        preferences.registerOnSharedPreferenceChangeListener(listener);
        updateTile();
    }

    @Override public void onStopListening() {
        stopWatching();
        super.onStopListening();
    }

    @Override public void onDestroy() {
        stopWatching();
        super.onDestroy();
    }

    private void stopWatching() {
        if (preferences == null) return;
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
        preferences = null;
    }

    @Override public void onClick() {
        super.onClick();
        if (isLocked()) unlockAndRun(this::toggle);
        else toggle();
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated") // Intent fallback runs only on API 33 and lower.
    private void toggle() {
        SharedPreferences prefs = AddonState.preferences(this);
        boolean licensed = Activation.active(this);
        boolean turnOn = licensed && !prefs.getBoolean(AddonState.ENABLED, false);
        if (licensed) prefs.edit().putBoolean(AddonState.ENABLED, turnOn).apply();
        updateTile();
        if (!licensed || (turnOn && DeliveryService.current == null)) {
            Intent settings = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 1, settings,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } else {
                startActivityAndCollapse(settings);
            }
        }
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean licensed = Activation.active(this);
        boolean enabled = licensed && AddonState.preferences(this).getBoolean(AddonState.ENABLED, false);
        tile.setState(enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(!licensed ? "사용 코드 등록 필요" : enabled ? (DeliveryService.current == null ? "접근성 설정 필요" : "켜짐") : "꺼짐");
        }
        tile.updateTile();
    }
}
