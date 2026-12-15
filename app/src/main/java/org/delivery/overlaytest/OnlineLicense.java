package org.delivery.overlaytest;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Online codes follow the server clock and are valid only during a short, in-memory lease. */
final class OnlineLicense {
    static final String CODE = "onlineActivationCode";
    static final String REVISION = "onlineActivationRevision";
    private static final long CHECK_INTERVAL = 30_000, RETRY_INTERVAL = 10_000, LEASE_MS = 60_000;
    private static final Pattern TOKEN = Pattern.compile("(?<![A-Za-z0-9_-])LPO-[A-Za-z0-9_-]{24}(?![A-Za-z0-9_-])");
    private static final java.util.concurrent.Executor EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Check current;
    private static String inFlight;
    private static String scheduledCode;
    private static long nextCheck;
    private static final java.util.ArrayList<Consumer<String>> REFRESH_WAITERS = new java.util.ArrayList<>();

    private record Check(String code,String state,long expiry,long serverTime,long checkedAt) {
        long currentTime(long elapsed) { return serverTime + Math.max(0,elapsed - checkedAt); }
        boolean active(long elapsed) {
            return state.equals("active") && elapsed-checkedAt < LEASE_MS && currentTime(elapsed) < expiry;
        }
    }

    private OnlineLicense() {}

    static boolean configured() { return !BuildConfig.ONLINE_LICENSE_URL.isEmpty(); }
    static String token(String text) {
        var match = TOKEN.matcher(text);
        return match.find() ? match.group() : null;
    }
    static boolean selected(Context context) { return configured() && !code(context).isEmpty(); }

    private static String code(Context context) { return AddonState.preferences(context).getString(CODE,""); }
    private static Check check(Context context) {
        var cached = current;
        return cached != null && cached.code().equals(code(context)) ? cached : null;
    }

    static boolean active(Context context) {
        refresh(context);
        var checked = check(context);
        return checked != null && checked.active(SystemClock.elapsedRealtime());
    }

    static long expiry(Context context) {
        var checked = check(context);
        return checked == null ? 0 : checked.expiry();
    }

    static long now(Context context) {
        var checked = check(context);
        return checked == null ? System.currentTimeMillis() : checked.currentTime(SystemClock.elapsedRealtime());
    }

    static String status(Context context) {
        var checked = check(context);
        if (checked == null) return "온라인 사용 상태 확인 필요";
        return switch (checked.state()) {
            case "paused" -> "온라인 사용 정지";
            case "expired" -> "온라인 사용 기간 만료";
            case "invalid" -> "온라인 사용 코드 확인 필요";
            default -> checked.expiry() <= now(context) ? "온라인 사용 기간 만료" : "온라인 서버 연결 필요";
        };
    }

    static void refresh(Context context) { refresh(context,null); }
    static void renew(Context context,Consumer<String> callback) { refresh(context,callback); }

    private static synchronized void refresh(Context context,Consumer<String> callback) {
        String code = code(context);
        long time = SystemClock.elapsedRealtime();
        if (!configured() || code.isEmpty() || inFlight != null && !inFlight.equals(code)) {
            if (callback != null) callback.accept("등록된 온라인 코드를 확인해 주세요.");
            return;
        }
        if (callback != null) REFRESH_WAITERS.add(callback);
        if (inFlight != null || callback == null && time < nextCheck && code.equals(scheduledCode)) return;
        inFlight = code;
        scheduledCode = code;
        nextCheck = time + CHECK_INTERVAL;
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Check result = request(app,code);
            MAIN.post(() -> finishRefresh(app,code,result));
        });
    }

    private static synchronized void finishRefresh(Context context,String code,Check result) {
        inFlight = null;
        String error = null;
        if (!code.equals(code(context))) {
            error = "사용 코드가 바뀌었어요. 다시 갱신해 주세요.";
        } else if (result == null) {
            nextCheck = SystemClock.elapsedRealtime() + RETRY_INTERVAL;
            error = "온라인 서버에 연결하지 못했어요. 다시 갱신해 주세요.";
        } else {
            current = result;
            notifyChanged(context);
        }
        var callbacks = java.util.List.copyOf(REFRESH_WAITERS);
        REFRESH_WAITERS.clear();
        for (var callback : callbacks) callback.accept(error);
    }

    static void register(Context context,String token,Consumer<String> resultHandler) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Check checked = request(app,token);
            MAIN.post(() -> {
                if (checked == null) { resultHandler.accept("온라인 서버에 연결하지 못했습니다."); return; }
                if (checked.state().equals("invalid")) {
                    resultHandler.accept("코드가 유효하지 않거나 다른 기기에 등록됐습니다.");
                    return;
                }
                var prefs = AddonState.preferences(app);
                current = checked;
                synchronized (OnlineLicense.class) {
                    scheduledCode = token;
                    nextCheck = SystemClock.elapsedRealtime() + CHECK_INTERVAL;
                }
                prefs.edit().putString(CODE,token).remove(TrialAccess.GRANT).apply();
                notifyChanged(app);
                resultHandler.accept(null);
            });
        });
    }

    private static void notifyChanged(Context context) {
        AddonState.preferences(context).edit().putLong(REVISION,SystemClock.elapsedRealtime()).apply();
    }

    private static Check request(Context context,String code) {
        String device = Activation.device(context);
        if (!configured() || device.isEmpty()) return null;
        HttpURLConnection connection = null;
        long started = SystemClock.elapsedRealtime();
        try {
            byte[] body = new JSONObject().put("code",code).put("device",device).toString().getBytes(StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(BuildConfig.ONLINE_LICENSE_URL + "/v1/license/status").openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(5_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json");
            connection.setFixedLengthStreamingMode(body.length);
            try (var out = connection.getOutputStream()) { out.write(body); }
            if (connection.getResponseCode() != 200) return null;
            var bytes = new java.io.ByteArrayOutputStream();
            try (var stream = connection.getInputStream()) {
                byte[] buffer = new byte[256];
                for (int length; (length = stream.read(buffer)) >= 0;) {
                    if (bytes.size() + length > 512) return null;
                    bytes.write(buffer,0,length);
                }
            }
            var value = new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
            long expiry = value.getLong("expiry"), serverTime = value.getLong("serverTime");
            String state = value.getString("state");
            if (expiry < 0 || serverTime <= 0 || !java.util.Set.of("active","paused","expired","invalid").contains(state))
                return null;
            return new Check(code,state,expiry,serverTime,started);
        } catch (IOException | org.json.JSONException unavailable) {
            return null;
        } finally { if (connection != null) connection.disconnect(); }
    }
}
