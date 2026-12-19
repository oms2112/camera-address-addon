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
    private static boolean homeProfileRequested;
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

    static TrialGrant.Profile profile(Context context) {
        var grant = snapshot(context).grant();
        return grant == null ? null : grant.profile();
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

    static void migrate(Context context,String alias,boolean assigned,Consumer<String> onResult) {
        String code = AddonState.preferences(context).getString(Activation.CODE,"");
        if (!configured() || selected(context) || OnlineLicense.selected(context)
                || code.isEmpty() || Activation.offlineExpiry(context)<=Activation.now(context)) {
            onResult.accept("이 기기의 유효한 오프라인 인증을 확인해 주세요.");
            return;
        }
        request(context,alias,true,onResult,code,assigned);
    }

    private static void request(Context context,String alias,boolean force,Consumer<String> onResult) {
        request(context,alias,force,onResult,null,false);
    }

    private static synchronized void request(Context context,String alias,boolean force,Consumer<String> onResult,
                                             String offlineCode,boolean assigned) {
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
        boolean needsHomeProfile = !homeProfileRequested && seen.grant() != null && seen.grant().profile() == null
                && !"transferred".equals(seen.grant().state()) && !"unregistered".equals(seen.grant().state());
        if (!force && (elapsed < retryAt || !needsHomeProfile && age >= 0 && age < TrialGrant.RECHECK_MS
                && (seen.grant() == null || !"active".equals(seen.grant().state()) || seen.grant().active(age)))) return;
        inFlight = true;
        homeProfileRequested = true;
        if (onResult != null) WAITING.add(onResult);
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Check result = check(app,alias,offlineCode,assigned);
            MAIN.post(() -> finish(app,result,alias != null,seen.token(),offlineCode));
        });
    }

    private static synchronized void finish(Context context,Check result,boolean registration,String prior,String offlineCode) {
        Snapshot answer = result.answer();
        inFlight = false;
        retryAt = answer == null ? SystemClock.elapsedRealtime()+TrialGrant.RETRY_MS : 0;
        var prefs = AddonState.preferences(context);
        String message = null;
        if (answer == null) message = result.error();
        else if (offlineCode != null) {
            if (!offlineCode.equals(prefs.getString(Activation.CODE,"")) || selected(context) || OnlineLicense.selected(context))
                message = "현재 이용권이 바뀌었어요. 이용 상태를 다시 확인해 주세요.";
            else if (!answer.grant().active(SystemClock.elapsedRealtime()-answer.checkedAt()))
                message = "서버에서 사용 가능한 온라인 이용권을 확인하지 못했어요. 오프라인 이용권을 유지합니다.";
            else {
                long last = prefs.getLong(Activation.LAST_TIME,0);
                boolean saved = prefs.edit().putLong(CHECKED,answer.checkedAt()).putInt(BOOT,answer.boot())
                        .putString(GRANT,answer.token()).remove(Activation.CODE).remove(Activation.LAST_TIME).commit();
                if (saved) {
                    cached = answer;
                    trustedInProcess = answer;
                    acknowledge(context,answer);
                } else {
                    prefs.edit().remove(CHECKED).remove(BOOT).remove(GRANT)
                            .putString(Activation.CODE,offlineCode).putLong(Activation.LAST_TIME,last).commit();
                    message = "온라인 이용권을 저장하지 못했어요. 오프라인 이용권을 유지합니다.";
                }
            }
        }
        else if (!registration && !prior.equals(prefs.getString(GRANT,"")))
            message = "사용 코드가 바뀌었습니다. 다시 확인해 주세요.";
        else {
            cached = answer;
            trustedInProcess = answer;
            if (prefs.edit().putLong(CHECKED,answer.checkedAt()).putInt(BOOT,answer.boot()).putString(GRANT,answer.token()).commit())
                acknowledge(context,answer);
            else message = "기기에 인증 결과를 저장하지 못했어요. 다시 갱신해 주세요.";
        }
        var callbacks = java.util.List.copyOf(WAITING);
        WAITING.clear();
        for (var callback : callbacks) callback.accept(message);
    }

    private record Check(Snapshot answer,String error) {}
    private record Reply(int status,String body) {}
    private static final Check UNAVAILABLE = new Check(null,"서버에 연결하지 못했습니다. 기존 이용 기간은 유지됩니다.");

    private static void acknowledge(Context context,Snapshot answer) {
        if (!"active".equals(answer.grant().state())) return;
        String device = Activation.device(context);
        EXECUTOR.execute(() -> {
            try { post("ack",new JSONObject().put("device",device).put("grant",answer.token())); }
            catch (IOException | JSONException unavailable) { /* The next successful authentication will acknowledge again. */ }
        });
    }

    private static Check check(Context context,String alias,String offlineCode,boolean assigned) {
        String device = Activation.device(context);
        if (device.isEmpty()) return UNAVAILABLE;
        long started = SystemClock.elapsedRealtime();
        try {
            // The version is shown to the administrator only; it carries no customer data.
            var body = new JSONObject().put("device",device).put("home_profile",true)
                    .put("app_version",BuildConfig.VERSION_NAME).put("app_code",BuildConfig.VERSION_CODE);
            if (alias != null) body.put("alias",alias);
            if (offlineCode != null) body.put("offline_code",offlineCode).put("use_assigned",assigned);
            var reply = post(offlineCode == null ? "check" : "migrate",body);
            int status = reply.status();
            if (status != 200) {
                if (offlineCode != null && status == 409 && assigned)
                    return new Check(null,"이 기기에 적용할 관리자 지정 기간을 확인하지 못했어요. 오프라인 이용권을 유지합니다.");
                if (offlineCode != null && (status == 400 || status == 409))
                    return new Check(null,"온라인 전환을 확인하지 못했어요. 오프라인 이용권을 유지합니다.");
                return UNAVAILABLE;
            }
            String token = new JSONObject(reply.body()).getString("grant");
            var grant = TrialGrant.verify(token,device,BuildConfig.TRIAL_PUBLIC_KEY);
            return grant == null ? UNAVAILABLE : new Check(new Snapshot(token,grant,started,boot(context)),null);
        } catch (IOException | JSONException unavailable) {
            return UNAVAILABLE;
        }
    }

    private static Reply post(String action,JSONObject body) throws IOException {
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        var url = new URL(BuildConfig.TRIAL_SUPABASE_ORIGIN + "/functions/v1/delivery-license/" + action);
        var connection = (HttpURLConnection)url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(5_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json");
            connection.setFixedLengthStreamingMode(payload.length);
            try (var output = connection.getOutputStream()) { output.write(payload); }
            int status = connection.getResponseCode();
            if (status != 200) return new Reply(status,"");
            var bytes = new ByteArrayOutputStream();
            try (var stream = connection.getInputStream()) {
                byte[] buffer = new byte[512];
                for (int length; (length = stream.read(buffer)) >= 0;) {
                    if (bytes.size()+length > 2_048) throw new IOException("License response too long");
                    bytes.write(buffer,0,length);
                }
            }
            return new Reply(status,new String(bytes.toByteArray(),StandardCharsets.UTF_8));
        } finally { connection.disconnect(); }
    }
}
