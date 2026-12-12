package org.delivery.overlaytest;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.util.regex.Pattern;
import org.delivery.license.LicenseCode;

final class Activation {
    static final String CODE = "activationCode";
    private static final String LAST_TIME = "activationLastTime";
    private static final Pattern CODE_TOKEN = Pattern.compile(
            "(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{29,180}(?![A-Za-z0-9_-])");
    private static String cachedCode;
    private static String deviceNumber;
    private static long cachedExpiry;

    static synchronized String device(Context context) {
        if (deviceNumber != null) return deviceNumber;
        String id = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (id == null || id.isEmpty()) return "";
        deviceNumber = LicenseCode.deviceNumber(id);
        return deviceNumber;
    }

    static synchronized long expiry(Context context) {
        String code = AddonState.preferences(context).getString(CODE, "");
        if (code.isEmpty()) return 0;
        String device = device(context);
        if (device.isEmpty()) return 0;
        if (!code.equals(cachedCode)) {
            cachedCode = code;
            cachedExpiry = LicenseCode.verify(device, code);
        }
        return cachedExpiry;
    }

    static long now(Context context) {
        return Math.max(System.currentTimeMillis(), AddonState.preferences(context).getLong(LAST_TIME, 0));
    }

    static boolean active(Context context) {
        long expiry = expiry(context);
        if (expiry == 0) return false;
        SharedPreferences prefs = AddonState.preferences(context);
        long time = now(context);
        long last = prefs.getLong(LAST_TIME, 0);
        if (time > last && (time - last >= 60_000 || (last < expiry && time >= expiry))) {
            prefs.edit().putLong(LAST_TIME, time).apply();
        }
        return expiry > time;
    }

    static boolean register(Context context, String input) {
        String device = device(context);
        if (device.isEmpty()) return false;
        long now = now(context);
        long currentExpiry = expiry(context);
        var tokens = CODE_TOKEN.matcher(input);
        while (tokens.find()) {
            String code = tokens.group();
            long expiry = LicenseCode.verify(device, code);
            if (expiry > now && expiry >= currentExpiry) {
                AddonState.preferences(context).edit().putString(CODE, code).apply();
                return true;
            }
        }
        return false;
    }

    private Activation() {}
}
