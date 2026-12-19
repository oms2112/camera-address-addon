package org.delivery.overlaytest;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

final class SettingsBackup {
    // 배송 현황 daily records made backups larger in 1.4.4.
    static final int MAX_BYTES = 32 * 1024 * 1024;
    static final String AUTO = "automaticSettingsBackup";
    private static final String KEY_ALIAS = "camera-addon-backup-v1";
    private static final int SCHEMA = 1;
    private static final long DAY = 86_400_000;
    private static final Map<String, Boolean> SWITCHES = new LinkedHashMap<>();
    static {
        SWITCHES.put(AddonState.AUTO_CAMERA, false);
        SWITCHES.put(ScanList.ENABLED, false);
        SWITCHES.put(AddressSpeech.SCAN_COUNT_KEY, false);
        SWITCHES.put(AddressSpeech.KEY, false);
        SWITCHES.put(DeliveryService.DONG_WARNING_DIALOG, true);
        SWITCHES.put(AddressPhoto.KEY, false);
        SWITCHES.put(ServiceRecovery.ENABLED, true);
    }

    /** {@code extra} holds 배송 현황, 집하 현황 and 착불 관리; null in backups made before 1.4.4. */
    record Snapshot(long date, String version, List<AddressAliases.Entry> addresses, List<DeliveryMemo> memos,
                    Map<String, Boolean> switches, int region, int delay, JSONObject extra) {}

    static SharedPreferences metadata(Context context) {
        return context.getSharedPreferences("backup_metadata", Context.MODE_PRIVATE);
    }

    static Snapshot capture(Context context) throws Exception {
        var prefs = AddonState.preferences(context);
        Map<String, Boolean> switches = new LinkedHashMap<>();
        SWITCHES.keySet().stream().sorted().forEach(key -> switches.put(key, prefs.getBoolean(key, SWITCHES.get(key))));
        return new Snapshot(System.currentTimeMillis(), BuildConfig.VERSION_NAME,
                AddressAliasStore.read(prefs), DeliveryMemoStore.read(prefs), switches,
                prefs.getInt(OfflineAddressDb.REGION, -1),
                prefs.getInt(AddressPhoto.CONFIRM_DELAY, AddressPhoto.DEFAULT_CONFIRM_DELAY_MS),
                BackupExtras.capture(context));
    }

    private static JSONArray addresses(List<AddressAliases.Entry> entries) throws org.json.JSONException {
        JSONArray rows = new JSONArray();
        for (var entry : entries) rows.put(new JSONObject().put("name", entry.name())
                .put("parcel", entry.parcel()).put("road", entry.road()).put("dongDigits", entry.dongDigits()));
        return rows;
    }

    private static JSONArray memos(List<DeliveryMemo> entries) throws org.json.JSONException {
        JSONArray rows = new JSONArray();
        for (var entry : entries) rows.put(new JSONObject().put("building", entry.building())
                .put("dong", entry.dong()).put("room", entry.room()).put("text", entry.text()));
        return rows;
    }

    private static JSONObject payload(Snapshot snapshot) throws org.json.JSONException {
        var out = new JSONObject().put("addresses", addresses(snapshot.addresses())).put("memos", memos(snapshot.memos()))
                .put("settings", new JSONObject(snapshot.switches()))
                .put("region", snapshot.region()).put("confirmDelay", snapshot.delay());
        if (snapshot.extra() != null) out.put("extra", snapshot.extra());
        return out;
    }

    static byte[] encode(Snapshot snapshot, char[] password, SecretKey key) throws Exception {
        byte[] data = payload(snapshot).put("schema", SCHEMA).put("appVersion", snapshot.version())
                .put("date", snapshot.date()).toString().getBytes(StandardCharsets.UTF_8);
        if (data.length > MAX_BYTES - 128) throw new IOException("Backup too large");
        return BackupCrypto.encrypt(data, password, key);
    }

    static Snapshot decode(byte[] file, char[] password, SecretKey key) throws Exception {
        var data = new JSONObject(new String(BackupCrypto.decrypt(file, password, key), StandardCharsets.UTF_8));
        if (data.getInt("schema") != SCHEMA) throw new UnsupportedOperationException("Unsupported schema");
        long date = data.getLong("date");
        String version = data.getString("appVersion");
        if (date <= 0 || version.trim().isEmpty() || version.length() > 40) throw new IOException("Invalid metadata");
        var addressRows = data.getJSONArray("addresses");
        var memoRows = data.getJSONArray("memos");
        if (addressRows.length() > 5000 || memoRows.length() > 5000) throw new IOException("Too many entries");
        List<AddressAliases.Entry> aliases = new ArrayList<>();
        for (int i = 0; i < addressRows.length(); i++) {
            var row = addressRows.getJSONObject(i);
            var entry = new AddressAliases.Entry(row.getString("name"), row.getString("parcel"),
                    row.getString("road"), row.getInt("dongDigits"));
            if (entry.parcel().length() > 100 || entry.road().length() > 100
                    || entry.dongDigits() < -1 || entry.dongDigits() > 4
                    || AddressAliases.validate(entry, aliases, -1) != null) throw new IOException("Invalid address");
            aliases.add(entry);
        }
        List<DeliveryMemo> notes = new ArrayList<>();
        for (int i = 0; i < memoRows.length(); i++) {
            var row = memoRows.getJSONObject(i);
            var entry = new DeliveryMemo(row.getString("building"), row.getString("dong"),
                    row.getString("room"), row.getString("text"));
            if (!DeliveryMemo.validNumbers(entry.dong(), entry.room()) || entry.building().length() > 45
                    || entry.text().trim().isEmpty() || entry.text().length() > DeliveryMemo.TEXT_LIMIT) {
                throw new IOException("Invalid memo");
            }
            if (notes.stream().noneMatch(entry::sameKey)) notes.add(entry);
        }
        var values = data.getJSONObject("settings");
        Map<String, Boolean> switches = new LinkedHashMap<>();
        for (String name : SWITCHES.keySet()) {
            if (values.has(name) && !(values.get(name) instanceof Boolean)) throw new IOException("Invalid switch");
            switches.put(name, values.optBoolean(name, SWITCHES.get(name)));
        }
        int region = data.getInt("region");
        int delay = data.getInt("confirmDelay");
        if (region < -1 || region >= OfflineAddressDb.NAMES.length || delay < 0
                || delay > AddressPhoto.MAX_CONFIRM_DELAY_MS) throw new IOException("Invalid setting");
        JSONObject extra = data.optJSONObject("extra");
        if (extra != null) BackupExtras.validate(extra);
        return new Snapshot(date, version, aliases, notes, switches, region, delay, extra);
    }

    static byte[] read(InputStream input) throws IOException {
        if (input == null) throw new IOException("File unavailable");
        try (input; var output = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int size;
            while ((size = input.read(chunk)) != -1) {
                if (output.size() + size > MAX_BYTES) throw new IOException("Backup too large");
                output.write(chunk, 0, size);
            }
            return output.toByteArray();
        }
    }

    static synchronized void restore(Context context, Snapshot incoming, boolean merge) throws Exception {
        Snapshot before = capture(context);
        File safety = safetyFile(context);
        writeInternal(safety, before);
        if (readInternal(safety).date() != before.date()) throw new IOException("Safety backup not written");
        var prefs = AddonState.preferences(context);
        var original = prefs.getAll();
        var editor = prefs.edit();
        List<AddressAliases.Entry> aliases = new ArrayList<>(merge ? before.addresses() : Collections.emptyList());
        for (var entry : incoming.addresses()) {
            if (AddressAliases.validate(entry, aliases, -1) == null) aliases.add(entry);
        }
        List<DeliveryMemo> notes = new ArrayList<>(merge ? before.memos() : Collections.emptyList());
        for (var entry : incoming.memos()) if (notes.stream().noneMatch(entry::sameKey)) notes.add(entry);
        editor.putString(AddressAliasStore.KEY, addresses(aliases).toString())
                .putBoolean(AddressAliasStore.SEED_REMOVED, true)
                .putString(DeliveryMemoStore.KEY, memos(notes).toString())
                .putInt(OfflineAddressDb.REGION, incoming.region())
                .putInt(AddressPhoto.CONFIRM_DELAY, incoming.delay());
        incoming.switches().forEach(editor::putBoolean);
        if (!editor.commit()) {
            var rollback = prefs.edit();
            List<String> keys = new ArrayList<>(SWITCHES.keySet());
            keys.addAll(Arrays.asList(AddressAliasStore.KEY, AddressAliasStore.SEED_REMOVED,
                    DeliveryMemoStore.KEY, OfflineAddressDb.REGION, AddressPhoto.CONFIRM_DELAY));
            for (String name : keys) {
                Object value = original.get(name);
                if (value instanceof String string) rollback.putString(name, string);
                else if (value instanceof Integer number) rollback.putInt(name, number);
                else if (value instanceof Boolean flag) rollback.putBoolean(name, flag);
                else rollback.remove(name);
            }
            if (!rollback.commit()) throw new IOException("Rollback write failed");
            throw new IOException("Restore write failed");
        }
        if (incoming.extra() != null) BackupExtras.restore(context, incoming.extra(), merge);
    }

    static synchronized void automatic(Context context) throws Exception {
        var metadata = metadata(context);
        if (!metadata.getBoolean(AUTO, false)) return;
        long last = metadata.getLong("autoTime", 0);
        Snapshot snapshot = capture(context);
        if (last > 0 && snapshot.date() - last < DAY) return;
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(payload(snapshot).toString().getBytes(StandardCharsets.UTF_8));
        String digest = android.util.Base64.encodeToString(hash, android.util.Base64.NO_WRAP);
        if (digest.equals(metadata.getString("digest", ""))) return;
        writeInternal(new File(directory(context), "auto-" + snapshot.date() + ".cab"), snapshot);
        metadata.edit().putLong("autoTime", snapshot.date()).putString("digest", digest).apply();
        File[] files = automaticFiles(context);
        for (int i = 7; i < files.length; i++) new AtomicFile(files[i]).delete();
    }

    private static File directory(Context context) throws IOException {
        File directory = new File(context.getNoBackupFilesDir(), "settings-backups");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Backup directory unavailable");
        return directory;
    }

    static File[] automaticFiles(Context context) throws IOException {
        File[] files = directory(context).listFiles((dir, name) -> name.matches("auto-[0-9]{13}\\.cab"));
        if (files == null) throw new IOException("Backup directory unavailable");
        Arrays.sort(files, Comparator.comparing(File::getName).reversed());
        return files;
    }

    static File safetyFile(Context context) throws IOException {
        return new File(directory(context), "before-restore.cab");
    }

    static Snapshot readInternal(File file) throws Exception {
        return decode(read(new AtomicFile(file).openRead()), null, internalKey());
    }

    private static void writeInternal(File file, Snapshot snapshot) throws Exception {
        byte[] bytes = encode(snapshot, null, internalKey());
        AtomicFile atomic = new AtomicFile(file);
        var output = atomic.startWrite();
        try {
            output.write(bytes);
            atomic.finishWrite(output);
        } catch (IOException | RuntimeException failure) {
            atomic.failWrite(output);
            throw failure;
        }
    }

    private static synchronized SecretKey internalKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.getKey(KEY_ALIAS, null) instanceof SecretKey key) return key;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }

    private SettingsBackup() {}
}
