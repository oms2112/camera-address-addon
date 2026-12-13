package org.delivery.overlaytest;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;

final class PickupRuleStore {
    private static final long AUTO_INTERVAL = 6 * 60 * 60 * 1000L;
    private static final long MANUAL_INTERVAL = 15_000L;
    private static final int MAX_SAVED_BYTES = 512 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor();
    private static Context context;
    private static volatile Snapshot bundled;
    private static Snapshot active;
    private static Snapshot previous;
    private static int highestAccepted;
    private static boolean busy;
    private static boolean loaded;
    private static Runnable deferred;
    private static final java.util.Set<Runnable> observers = new java.util.LinkedHashSet<>();

    private record Snapshot(PickupRuleManifest manifest, PickupRules rules, String metadata, String parser,
                            String address, String signature) {
        JSONObject encode() throws Exception {
            if (signature == null) return new JSONObject().put("bundled", true);
            return new JSONObject().put("manifest", metadata).put("parser", parser).put("address", address)
                    .put("signature", signature);
        }
    }

    static void initialize(Context supplied) {
        if (context != null) return;
        context = supplied.getApplicationContext();
        WORKER.execute(() -> {
            try {
                bundle();
            } catch (RuntimeException | LinkageError ignored) {
                // Rule availability must not prevent either dashboard from opening.
            }
            Snapshot savedActive = null, savedPrevious = null;
            int savedHighest = 0;
            try (InputStream input = storage().openRead()) {
                JSONObject saved = new JSONObject(utf8(read(input, MAX_SAVED_BYTES)));
                savedActive = decode(saved.optJSONObject("current"));
                savedPrevious = decode(saved.optJSONObject("previous"));
                savedHighest = Math.max(0, saved.optInt("highestAccepted", 0));
            } catch (Exception ignored) {
                // A missing or invalid file falls back to the bundled rules.
            }
            Snapshot current = savedActive == null ? savedPrevious : savedActive;
            Snapshot old = savedActive == null ? null : savedPrevious;
            int restoredHighest = Math.max(savedHighest, Math.max(versionOf(savedActive), versionOf(savedPrevious)));
            MAIN.post(() -> {
                active = current;
                previous = old;
                highestAccepted = restoredHighest;
                loaded = true;
                notifyObservers();
                if (auto()) update(false, message -> {});
            });
        });
    }

    private static Snapshot bundle() {
        if (bundled == null) {
            try {
                bundled = snapshot(asset(PickupRuleManifest.MANIFEST, PickupRuleManifest.MAX_BYTES),
                        asset(PickupRuleManifest.PARSER, PickupRules.MAX_FILE_BYTES),
                        asset(PickupRuleManifest.ADDRESS, PickupRules.MAX_FILE_BYTES), null);
            } catch (Exception invalid) {
                throw new IllegalStateException("Invalid bundled parser rules", invalid);
            }
        }
        return bundled;
    }

    private static Snapshot current() { return active == null ? bundle() : active; }
    static PickupRules rules() {
        try {
            return current().rules;
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
    static String version() { return active != null || bundled != null ? Integer.toString(current().manifest.version) : "미확인"; }
    static String date() { return active != null || bundled != null ? current().manifest.date : "미확인"; }
    static String changes() { return active != null || bundled != null ? current().manifest.changes : "규칙을 읽지 못했습니다."; }
    static String statusLine() {
        if (active != null || bundled != null) return "문자 분석 규칙 " + version() + " · 배포일 " + date();
        return loaded ? "문자 분석 규칙을 읽지 못했습니다." : "문자 분석 규칙 확인 중…";
    }
    static String buildInfo() {
        String channel = "규칙 채널 " + BuildConfig.PARSER_RULES_REF;
        if (active == null && bundled == null)
            return channel + (loaded ? "\n적용 규칙 미확인" : "\n적용 규칙 확인 중…");
        try {
            Snapshot snapshot = current();
            String provenance = snapshot.signature == null ? "내장" : "서명된 원격 규칙";
            return channel + "\n적용 규칙 v" + snapshot.manifest.version + " · " + provenance
                    + " · 스키마 " + snapshot.manifest.schema
                    + "\n규칙 해시(문자 / 주소) " + snapshot.manifest.displayFingerprint();
        } catch (Exception unavailable) {
            return channel + "\n적용 규칙 미확인";
        }
    }

    static void observe(Runnable listener) { observers.add(listener); }
    static void unobserve(Runnable listener) { observers.remove(listener); }
    private static void notifyObservers() {
        for (Runnable listener : new java.util.ArrayList<>(observers)) listener.run();
    }
    static boolean auto() { return prefs().getBoolean("auto", true); }

    static void setAuto(boolean value) {
        if (busy) return;
        prefs().edit().putBoolean("auto", value).apply();
        notifyObservers();
        if (value) update(false, message -> {});
    }

    static void update(boolean manual, Consumer<String> done) {
        if (!loaded || busy) { done.accept("규칙을 확인 중입니다."); return; }
        long now = System.currentTimeMillis();
        long last = prefs().getLong("lastCheck", 0L);
        if (now >= last && now - last < (manual ? MANUAL_INTERVAL : AUTO_INTERVAL)) {
            if (manual) done.accept("잠시 후 다시 확인해 주세요.");
            return;
        }
        prefs().edit().putLong("lastCheck", now).apply();
        busy = true;
        Snapshot current = active != null ? active : bundled;
        int version = current == null ? 0 : current.manifest.version;
        int floor = highestAccepted;
        WORKER.execute(() -> {
            try {
                byte[] manifest = download(PickupRuleManifest.MANIFEST, PickupRuleManifest.MAX_BYTES);
                byte[] signature = download(PickupRuleSignature.FILE, PickupRuleSignature.MAX_BYTES);
                verifySignature(manifest, signature);
                PickupRuleManifest metadata = new PickupRuleManifest(utf8(manifest), BuildConfig.VERSION_NAME);
                if (metadata.version < floor) {
                    MAIN.post(() -> finish(done, "이전에 검증한 버전보다 오래된 규칙은 적용하지 않습니다."));
                    return;
                }
                if (!PickupRuleManifest.acceptsRemoteVersion(metadata.version, version, floor)) {
                    MAIN.post(() -> finish(done, "이미 최신 규칙을 사용 중입니다."));
                    return;
                }
                Snapshot next = snapshot(manifest, download(PickupRuleManifest.PARSER, PickupRules.MAX_FILE_BYTES),
                        download(PickupRuleManifest.ADDRESS, PickupRules.MAX_FILE_BYTES), signature);
                MAIN.post(() -> {
                    if (!manual && !auto()) { finish(done, "자동 업데이트가 꺼져 있습니다."); return; }
                    activate(next, done, true, manual);
                });
            } catch (Exception | LinkageError invalid) {
                MAIN.post(() -> finish(done, "규칙을 확인하거나 검증할 수 없어 현재 규칙을 유지합니다."));
            }
        });
    }

    static void restore(boolean defaults, Consumer<String> done) {
        if (!loaded || busy) { done.accept("규칙 변경이 끝난 뒤 다시 시도해 주세요."); return; }
        Snapshot next = defaults ? bundled : previous;
        if (next == null) { done.accept("복원할 이전 규칙이 없습니다."); return; }
        if (next == (active == null ? bundled : active)) { done.accept("이미 내장 기본 규칙을 사용 중입니다."); return; }
        busy = true;
        activate(next, done, false, true);
    }

    private static void activate(Snapshot next, Consumer<String> done, boolean downloaded, boolean manual) {
        whenIdle(() -> {
            if (downloaded && !manual && !auto()) { finish(done, "자동 업데이트가 꺼져 있습니다."); return; }
            Snapshot old = active == null ? bundled : active;
            int nextHighest = downloaded ? Math.max(highestAccepted, next.manifest.version) : highestAccepted;
            WORKER.execute(() -> {
                try {
                    if (!downloaded && !prefs().edit().putBoolean("auto", false).commit()) {
                        MAIN.post(() -> finish(done, "자동 업데이트를 끄지 못해 현재 규칙을 유지합니다."));
                        return;
                    }
                    save(next, old, nextHighest);
                    MAIN.post(() -> whenIdle(() -> {
                        active = next;
                        previous = old;
                        highestAccepted = nextHighest;
                        finish(done, downloaded ? "새 문자 분석 규칙을 적용했습니다." : "규칙을 복원했습니다. 자동 업데이트는 꺼졌습니다.");
                    }));
                } catch (Exception invalid) {
                    MAIN.post(() -> finish(done, "저장에 실패해 현재 규칙을 유지합니다."));
                }
            });
        });
    }

    private static void whenIdle(Runnable action) {
        if (PickupFlow.active()) deferred = action;
        else action.run();
    }

    static void onPickupIdle() {
        if (deferred == null || PickupFlow.active()) return;
        Runnable action = deferred;
        deferred = null;
        action.run();
    }

    private static void finish(Consumer<String> done, String message) {
        busy = false;
        notifyObservers();
        done.accept(message);
    }

    private static AtomicFile storage() {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "pickup-parser-rules-signed-v1" + channelSuffix() + ".json"));
    }

    private static SharedPreferences prefs() {
        return context.getSharedPreferences("pickup-parser-update" + channelSuffix(), Context.MODE_PRIVATE);
    }

    private static String channelSuffix() {
        return "parser-staging".equals(BuildConfig.PARSER_RULES_REF) ? "-staging" : "";
    }

    private static Snapshot decode(JSONObject object) {
        if (object == null) return null;
        try {
            if (object.length() == 1 && object.optBoolean("bundled")) return bundle();
            byte[] metadata = bytes(object.getString("manifest"));
            byte[] signature = bytes(object.getString("signature"));
            verifySignature(metadata, signature);
            return snapshot(metadata, bytes(object.getString("parser")), bytes(object.getString("address")), signature);
        } catch (Exception invalid) {
            return null;
        }
    }

    private static void verifySignature(byte[] metadata, byte[] signature) throws Exception {
        PickupRuleSignature.verify(BuildConfig.UPDATE_REPOSITORY, BuildConfig.PARSER_RULES_REF, metadata, signature);
    }

    private static Snapshot snapshot(byte[] metadata, byte[] parser, byte[] address, byte[] signature) throws Exception {
        PickupRules.require(metadata.length <= PickupRuleManifest.MAX_BYTES);
        String manifestText = utf8(metadata), parserText = utf8(parser), addressText = utf8(address);
        var manifest = new PickupRuleManifest(manifestText, BuildConfig.VERSION_NAME);
        manifest.verify(PickupRuleManifest.PARSER, parser);
        manifest.verify(PickupRuleManifest.ADDRESS, address);
        PickupRules rules = PickupRules.read(parserText, addressText);
        PickupRules.require(rules.version == manifest.version && rules.schema == manifest.schema);
        return new Snapshot(manifest, rules, manifestText, parserText, addressText, signature == null ? null : utf8(signature));
    }

    private static int versionOf(Snapshot snapshot) {
        return snapshot != null && snapshot.signature != null ? snapshot.manifest.version : 0;
    }

    private static void save(Snapshot next, Snapshot old, int floor) throws Exception {
        JSONObject saved = new JSONObject().put("current", next.encode()).put("highestAccepted", floor);
        if (old != null) saved.put("previous", old.encode());
        byte[] value = bytes(saved.toString());
        PickupRules.require(value.length <= MAX_SAVED_BYTES);
        AtomicFile file = storage();
        FileOutputStream output = file.startWrite();
        try {
            output.write(value);
            file.finishWrite(output);
        } catch (Exception invalid) {
            file.failWrite(output);
            throw invalid;
        }
    }

    private static byte[] download(String name, int limit) throws Exception {
        String repository = BuildConfig.UPDATE_REPOSITORY;
        PickupRules.require(repository.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"));
        URL url = new URL("https://raw.githubusercontent.com/" + repository + "/" + BuildConfig.PARSER_RULES_REF + "/parser/" + name);
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(6000);
        try {
            PickupRules.require(connection.getResponseCode() == 200 && connection.getContentLength() <= limit);
            try (InputStream input = connection.getInputStream()) { return read(input, limit); }
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] asset(String name, int limit) throws Exception {
        try (InputStream input = context.getAssets().open("parser/" + name)) { return read(input, limit); }
    }

    private static byte[] read(InputStream input, int limit) throws Exception {
        var output = new ByteArrayOutputStream();
        byte[] block = new byte[4096];
        int count;
        while ((count = input.read(block)) != -1) {
            PickupRules.require(output.size() + count <= limit);
            output.write(block, 0, count);
        }
        return output.toByteArray();
    }

    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static String utf8(byte[] data) throws Exception {
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
    }
}
