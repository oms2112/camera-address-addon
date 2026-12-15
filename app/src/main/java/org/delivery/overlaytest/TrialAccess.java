package org.delivery.overlaytest;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.delivery.license.TrialGrant;
import org.json.JSONException;
import org.json.JSONObject;

/** Persists signed authorization and the monotonic clock of the successful request. */
final class TrialAccess {
    static final String GRANT = "supabaseTrialGrant";
    private static final String CHECKED = "supabaseTrialCheckedElapsed", BOOT = "supabaseTrialBoot";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.Executor EXECUTOR = Executors.newSingleThreadExecutor();
    private static final java.util.ArrayList<Consumer<String>> WAITING = new java.util.ArrayList<>();
    private static Snapshot cached;
    private static volatile Snapshot trustedInProcess;
    private static Integer currentBoot;
    private static boolean inFlight;
    private static long retryAt;

    private record Snapshot(String token,TrialGrant grant,long checkedAt,int boot) {}

    private TrialAccess() {}

    static boolean configured() { return !BuildConfig.TRIAL_SUPABASE_ORIGIN.isEmpty(); }
    static boolean selected(Context context) { return AddonState.preferences(context).contains(GRANT); }

    private static synchronized int boot(Context context) {
        if (currentBoot == null)
            currentBoot = Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
        return currentBoot;
    }

    private static synchronized Snapshot snapshot(Context context) {
        var prefs = AddonState.preferences(context);
        String token = prefs.getString(GRANT,"");
        long checked = prefs.getLong(CHECKED,-1);
        int boot = prefs.getInt(BOOT,-1);
        if (cached != null && token.equals(cached.token()) && checked == cached.checkedAt() && boot == cached.boot()) return cached;
        var grant = !configured() || token.isEmpty() ? null
                : TrialGrant.verify(token,Activation.device(context),BuildConfig.TRIAL_PUBLIC_KEY);
        cached = new Snapshot(token,grant,checked,boot);
        return cached;
    }

    private static long age(Context context,Snapshot seen) {
        long elapsed = SystemClock.elapsedRealtime();
        int boot = boot(context);
        if (seen.checkedAt() < 0 || elapsed < seen.checkedAt()
                || (boot < 0 ? !seen.equals(trustedInProcess) : seen.boot() != boot)) return -1;
        return elapsed-seen.checkedAt();
    }

    static boolean active(Context context) {
        request(context,null,false,null);
        var seen = snapshot(context);
        return seen.grant() != null && seen.grant().active(age(context,seen));
    }

    static long expiry(Context context) {
        var grant = snapshot(context).grant();
        return grant == null ? 0 : grant.expiry();
    }

    static long now(Context context) {
        var seen = snapshot(context);
        long age = age(context,seen);
        return seen.grant() == null || age < 0 ? System.currentTimeMillis() : seen.grant().serverTime(age);
    }

    static String status(Context context) {
        var seen = snapshot(context);
        if (seen.grant() == null) return "온라인 인증 확인 필요";
        return switch (seen.grant().state()) {
            case "paused" -> "이용 정지";
            case "expired" -> "이용 기간 만료";
            case "transferred" -> "다른 기기로 이전됨";
            case "unregistered" -> "온라인 등록 필요";
            default -> expiry(context) <= now(context) ? "이용 기간 만료" : "인터넷 연결 후 이용 갱신";
        };
    }

    static void start(Context context,String alias,Consumer<String> onResult) { request(context,alias,true,onResult); }
    static void renew(Context context,Consumer<String> onResult) { request(context,null,true,onResult); }

    private static synchronized void request(Context context,String alias,boolean force,Consumer<String> onResult) {
        if (!configured() || !force && !selected(context)) return;
        if (inFlight) {
            if (onResult != null) {
                if (alias != null) onResult.accept("인증 확인 중입니다. 잠시 후 다시 시도해 주세요.");
                else WAITING.add(onResult);
            }
            return;
        }
        long elapsed = SystemClock.elapsedRealtime();
        var seen = snapshot(context);
        long age = age(context,seen);
        if (!force && (elapsed < retryAt || age >= 0 && age < TrialGrant.RECHECK_MS
                && (seen.grant() == null || !"active".equals(seen.grant().state()) || seen.grant().active(age)))) return;
        inFlight = true;
        if (onResult != null) WAITING.add(onResult);
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Snapshot answer = check(app,alias);
            MAIN.post(() -> finish(app,answer,alias != null,seen.token()));
        });
    }

    private static synchronized void finish(Context context,Snapshot answer,boolean registration,String prior) {
        inFlight = false;
        retryAt = answer == null ? SystemClock.elapsedRealtime()+TrialGrant.RETRY_MS : 0;
        var prefs = AddonState.preferences(context);
        String message = null;
        if (answer == null) message = "서버에 연결하지 못했습니다. 기존 이용 기간은 유지됩니다.";
        else if (!registration && !prior.equals(prefs.getString(GRANT,"")))
            message = "사용 코드가 바뀌었습니다. 다시 확인해 주세요.";
        else {
            cached = answer;
            trustedInProcess = answer;
            prefs.edit().putLong(CHECKED,answer.checkedAt()).putInt(BOOT,answer.boot()).putString(GRANT,answer.token()).apply();
        }
        var callbacks = java.util.List.copyOf(WAITING);
        WAITING.clear();
        for (var callback : callbacks) callback.accept(message);
    }

    private static Snapshot check(Context context,String alias) {
        String device = Activation.device(context);
        if (device.isEmpty()) return null;
        long started = SystemClock.elapsedRealtime();
        HttpURLConnection connection = null;
        try {
            var body = new JSONObject().put("device",device);
            if (alias != null) body.put("alias",alias);
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            var url = new URL(BuildConfig.TRIAL_SUPABASE_ORIGIN + "/functions/v1/delivery-license/check");
            connection = (HttpURLConnection)url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(5_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json");
            connection.setFixedLengthStreamingMode(payload.length);
            try (var output = connection.getOutputStream()) { output.write(payload); }
            if (connection.getResponseCode() != 200) return null;
            var bytes = new ByteArrayOutputStream();
            try (var stream = connection.getInputStream()) {
                byte[] buffer = new byte[512];
                for (int length; (length = stream.read(buffer)) >= 0;) {
                    if (bytes.size()+length > 2_048) return null;
                    bytes.write(buffer,0,length);
                }
            }
            String token = new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8)).getString("grant");
            var grant = TrialGrant.verify(token,device,BuildConfig.TRIAL_PUBLIC_KEY);
            return grant == null ? null : new Snapshot(token,grant,started,boot(context));
        } catch (IOException | JSONException unavailable) {
            return null;
        } finally { if (connection != null) connection.disconnect(); }
    }
}
