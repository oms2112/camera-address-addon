package org.delivery.overlaytest;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

/** Private, no-backup daily records. Only verified upper zone-card labels are stored with keyed digests. */
final class DeliveryProgressStore {
    static final String ENABLED = "deliveryProgressEnabled";
    static final String BACKGROUND_TRANSPARENCY = "deliveryBannerBackgroundTransparency";
    static final String HIDE_COMPLETED_BANNER = "deliveryHideCompletedBanner";
    static boolean bannerEnabled(android.content.SharedPreferences settings) {
        return settings.getBoolean(ENABLED, false);
    }
    static boolean hideCompletedBanner(android.content.SharedPreferences settings) {
        return settings.getBoolean(HIDE_COMPLETED_BANNER, false);
    }
    static final String DELIVERY_SCREEN_ONLY = "deliveryBannerDeliveryScreenOnly";
    /** Show the banner only on the driver app's 배달완료 screen, not as the small badge on its other screens. */
    static boolean deliveryScreenOnly(android.content.SharedPreferences settings) {
        return settings.getBoolean(DELIVERY_SCREEN_ONLY, false);
    }
    private static DeliveryProgressStore instance;
    private final File directory;
    private byte[] key;
    private DeliveryProgress.Day current;
    private boolean saveError;

    static DeliveryProgressStore get(Context context) {
        if (instance == null) instance = new DeliveryProgressStore(context);
        return instance;
    }

    private DeliveryProgressStore(Context context) {
        directory = new File(context.getNoBackupFilesDir(), "delivery_progress");
    }

    DeliveryProgress.Day today(long now) {
        LocalDate date = DeliveryProgress.date(now);
        if (current == null || !current.date.equals(date)) current = load(date);
        return current;
    }

    DeliveryProgress.Day day(LocalDate date) {
        return current != null && current.date.equals(date) ? current : load(date);
    }

    List<DeliveryProgress.Day> range(LocalDate from, LocalDate through) {
        var result = new ArrayList<DeliveryProgress.Day>();
        for (LocalDate date = from; !date.isAfter(through); date = date.plusDays(1)) result.add(day(date));
        return List.copyOf(result);
    }

    boolean saveError() { return saveError; }

    DeliveryZoneSweep.Result latestSweep(LocalDate date) { return day(date).sweepSnapshot(); }

    boolean resolveLastZone(LocalDate date,String key,int count,boolean delivered,long now) {
        var day = today(now);
        if (!day.date.equals(date) || !day.canConfirmLast(key) || day.zone(key).remaining() != count) return false;
        // Publish to both screens only after the changed record is durably written.
        try {
            var candidate = DeliveryProgress.Day.read(date,day.json());
            if (!(delivered ? candidate.confirmLast(key,now) : candidate.discardLast(key,now))) return false;
            writeDay(candidate);
            if (!saveError) { current = candidate; return true; }
        } catch (Exception failed) { saveError = true; }
        return false;
    }

    boolean applyServerResult(DeliveryProgress.Day day,DeliveryProgress.ServerDeliveryWatch.Result result,long now) {
        try {
            if (today(now) != day) return false;
            var candidate = DeliveryProgress.Day.read(day.date,day.json());
            boolean changed = switch (result.notice()) {
                case SCAN_CANCELLED -> candidate.cancelScans(result.key(),result.before(),result.remaining(),now);
                case SENT -> candidate.followupMode()
                        ? candidate.confirmServerAdditional(result.key(),result.before(),now)
                        : candidate.confirmServerFinal(result.key(),result.before(),now);
            };
            if (!changed) return false;
            candidate.resumeAfterDelivery();
            writeDay(candidate);
            if (!saveError) { current = candidate; return true; }
        } catch (Exception failed) { saveError = true; }
        return false;
    }

    boolean addMissedParcel(DeliveryProgress.Day day,DeliveryProgress.AddedParcel addition,long now) {
        try {
            if (today(now) != day) return false;
            var candidate = DeliveryProgress.Day.read(day.date,day.json());
            if (!candidate.addMissedParcel(addition)) return false;
            writeDay(candidate);
            if (!saveError) { current = candidate; return true; }
        } catch (Exception failed) { saveError = true; }
        return false;
    }

    /** Adds the next round's load found by a whole refresh. Returns the added parcels. */
    int startRound(DeliveryProgress.Day day,DeliveryZoneSweep.Result sweep,java.util.Map<String,String> names,long now) {
        return addLoad(day,now,candidate -> candidate.startRound(sweep,names,now));
    }

    int addScans(DeliveryProgress.Day day,java.util.Map<String,DeliveryProgress.Zone> cards,
                 java.util.Map<String,String> names,int scans,long scannedAt,long now) {
        return addLoad(day,now,candidate -> candidate.addScans(cards,names,scans,scannedAt,now));
    }

    boolean releaseTemporary(DeliveryProgress.Day day,String key,long now) {
        return addLoad(day,now,candidate -> candidate.releaseTemporary(key) ? 1 : 0) > 0;
    }

    private int addLoad(DeliveryProgress.Day day,long now,java.util.function.ToIntFunction<DeliveryProgress.Day> change) {
        try {
            if (today(now) != day) return 0;
            var candidate = DeliveryProgress.Day.read(day.date,day.json());
            int added = change.applyAsInt(candidate);
            if (added <= 0) return 0;
            writeDay(candidate);
            if (!saveError) { current = candidate; return added; }
        } catch (Exception failed) { saveError = true; }
        return 0;
    }

    boolean reassignAdditionalScan(DeliveryProgress.Day day,DeliveryProgress.FollowupScanWatch.Assignment assignment,
                                  String name,long now) {
        try {
            if (today(now) != day) return false;
            var candidate = DeliveryProgress.Day.read(day.date,day.json());
            if (!candidate.reassignAdditionalScan(assignment,name)) return false;
            writeDay(candidate);
            if (!saveError) { current = candidate; return true; }
        } catch (Exception failed) { saveError = true; }
        return false;
    }

    boolean confirmManualCoverage(DeliveryProgress.Day day,DeliveryZoneSweep.Result reviewed,
                                  java.util.Map<String,String> names,long now) {
        try {
            if (today(now) != day) return false;
            var candidate = DeliveryProgress.Day.read(day.date,day.json());
            if (!candidate.confirmManualCoverage(reviewed,names,now)) return false;
            writeDay(candidate);
            if (!saveError) { current = candidate; return true; }
        } catch (Exception failed) { saveError = true; }
        return false;
    }

    boolean resolveAdditional(LocalDate date,String key,int count,boolean missing,boolean delivered,long now) {
        var day = today(now);
        if (!day.date.equals(date)) return false;
        try {
            var candidate = DeliveryProgress.Day.read(date,day.json());
            if (!candidate.resolveAdditional(key,count,missing,delivered,now)) return false;
            writeDay(candidate);
            if (!saveError) { current = candidate; return true; }
        } catch (Exception failed) { saveError = true; }
        return false;
    }

    void save(DeliveryProgress.Day day) {
        // A queued observer must not overwrite a date that was replaced by deletion or confirmation.
        if (current != null && current.date.equals(day.date) && current != day) return;
        writeDay(day);
    }

    boolean deleteDay(LocalDate date,long now) {
        LocalDate today = DeliveryProgress.date(now);
        if (date.isAfter(today)) return false;
        var empty = date.equals(today) ? DeliveryProgress.Day.afterDeletion(date) : new DeliveryProgress.Day(date);
        // Atomically replace the old payload, so there is no old data to recover on restart.
        writeDay(empty);
        if (saveError) return false;
        if (date.equals(today) || current != null && current.date.equals(date)) current = empty;
        return true;
    }

    private void writeDay(DeliveryProgress.Day day) {
        try {
            makeDirectory();
            write(file(day.date), day.json().toString().getBytes(StandardCharsets.UTF_8));
            saveError = false;
        } catch (Exception failed) { saveError = true; }
    }

    String token(LocalDate day, String area, String schedule) {
        try {
            if (key == null) {
                makeDirectory();
                AtomicFile keyFile = new AtomicFile(new File(directory, "area.key"));
                try { key = keyFile.readFully(); }
                catch (java.io.FileNotFoundException missing) {
                    byte[] created = new byte[32];
                    new SecureRandom().nextBytes(created);
                    write(keyFile, created);
                    key = created;
                }
                if (key.length != 32) { key = null; throw new IOException("Invalid local key"); }
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] digest = mac.doFinal((day.toString() + "\n" + area + "\n" + schedule).getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder(64);
            for (byte value : digest) {
                hex.append(Character.forDigit((value >>> 4) & 15, 16));
                hex.append(Character.forDigit(value & 15, 16));
            }
            return hex.toString();
        } catch (Exception failure) {
            saveError = true;
            return null;
        }
    }

    private DeliveryProgress.Day load(LocalDate date) {
        AtomicFile file = file(date);
        try {
            try (var input = file.openRead()) {
                var data = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = input.read(buffer)) != -1 && data.size() <= 4 * 1024 * 1024) data.write(buffer, 0, n);
                byte[] bytes = data.toByteArray();
                if (bytes.length <= 4 * 1024 * 1024)
                    return DeliveryProgress.Day.read(date, new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
            }
            saveError = true;
        } catch (java.io.FileNotFoundException missing) {
            // No observations for this day yet.
        } catch (Exception failure) { saveError = true; }
        return new DeliveryProgress.Day(date);
    }

    private void makeDirectory() throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Progress directory unavailable");
    }

    /** Every saved day as JSON, by date, for the settings backup. */
    synchronized org.json.JSONObject exportDays() throws Exception {
        var out = new JSONObject();
        File[] files = directory.listFiles((dir, name) -> name.matches("\\d{4}-\\d{2}-\\d{2}\\.json"));
        if (files == null) return out;
        for (File f : files) {
            byte[] bytes = new AtomicFile(f).readFully();
            if (bytes.length > 4 * 1024 * 1024) continue;
            out.put(f.getName().substring(0, 10), new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
        }
        return out;
    }

    /** The local key behind the stored area digests, or null before any was made. */
    synchronized byte[] exportKey() {
        try { return new AtomicFile(new File(directory, "area.key")).readFully(); }
        catch (IOException missing) { return null; }
    }

    /**
     * Writes restored days. Replace takes every day in the backup and the backup's key; merge only adds
     * days this phone does not have, and takes the key only when this phone has none.
     */
    synchronized void importDays(JSONObject days, byte[] backupKey, boolean merge) throws Exception {
        makeDirectory();
        AtomicFile keyFile = new AtomicFile(new File(directory, "area.key"));
        boolean hasKey = new File(directory, "area.key").exists();
        if (backupKey != null && backupKey.length == 32 && (!merge || !hasKey)) write(keyFile, backupKey);
        for (var it = days.keys(); it.hasNext(); ) {
            String date = it.next();
            LocalDate day = LocalDate.parse(date);
            if (merge && file(day).getBaseFile().exists()) continue;
            write(file(day), days.getJSONObject(date).toString().getBytes(StandardCharsets.UTF_8));
        }
        key = null;
        current = null;
    }

    private AtomicFile file(LocalDate date) { return new AtomicFile(new File(directory, date + ".json")); }

    private static void write(AtomicFile file, byte[] bytes) throws IOException {
        FileOutputStream output = file.startWrite();
        try {
            output.write(bytes);
            file.finishWrite(output);
        } catch (IOException | RuntimeException failed) {
            file.failWrite(output);
            throw failed;
        }
    }
}
