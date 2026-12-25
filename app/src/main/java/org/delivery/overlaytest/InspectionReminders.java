package org.delivery.overlaytest;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Calendar;

/** 일상 점검 daily reminder and optional automatic 모두 양호 / 미운행 record. */
public final class InspectionReminders extends BroadcastReceiver {
    static final String PREFS = "daily_inspection_native";
    static final String KEY_DONE_DATE = "done_date";
    static final String KEY_VEHICLE = "vehicle_number";
    static final String KEY_DONE_RESULT = "done_result";
    static final String KEY_DONE_TIME = "done_time";
    static final String KEY_ENABLED = "reminder_enabled";
    static final String KEY_AUTO_SAVE = "auto_save_all_ok";
    static final String KEY_OFF_DAYS = "auto_save_off_days";
    static final String KEY_TIME = "reminder_time";
    static final String KEY_REPEAT = "repeat_minutes";
    private static final String CHANNEL = "daily_inspection_reminders";
    private static final int NOTIFICATION = 7401, ITEMS = 11;

    static void configure(Context context, boolean enabled, String time, int repeatMinutes,
                          boolean autoSave, String offDaysJson) {
        prefs(context).edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putBoolean(KEY_AUTO_SAVE, autoSave)
                .putString(KEY_OFF_DAYS, offDaysJson == null ? "[]" : offDaysJson)
                .putString(KEY_TIME, time)
                .putInt(KEY_REPEAT, repeatMinutes)
                .apply();
        reschedule(context);
        InspectionWidget.updateAll(context);
    }

    /** After boot, an update or a new notification grant. */
    static void reschedule(Context context) {
        cancel(context);
        scheduleInitial(context);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void cancel(Context context) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager != null) manager.cancel(alarm(context));
    }

    private static void scheduleInitial(Context context) {
        if (!isActive(prefs(context))) return;
        Calendar when = at(context, 0);
        if (when.getTimeInMillis() <= System.currentTimeMillis()) when.add(Calendar.DATE, 1);
        scheduleAt(context, when.getTimeInMillis());
    }

    static void scheduleTomorrow(Context context) {
        if (!isActive(prefs(context))) return;
        scheduleAt(context, at(context, 1).getTimeInMillis());
    }

    private static Calendar at(Context context, int daysAhead) {
        int hour = 8, minute = 0;
        try {
            String[] parts = prefs(context).getString(KEY_TIME, "08:00").split(":");
            hour = Integer.parseInt(parts[0]);
            minute = Integer.parseInt(parts[1]);
        } catch (RuntimeException ignored) {
        }
        Calendar when = Calendar.getInstance();
        when.add(Calendar.DATE, daysAhead);
        when.set(Calendar.HOUR_OF_DAY, hour);
        when.set(Calendar.MINUTE, minute);
        when.set(Calendar.SECOND, 0);
        when.set(Calendar.MILLISECOND, 0);
        return when;
    }

    private static void scheduleAt(Context context, long millis) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager != null) manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, alarm(context));
    }

    private static PendingIntent alarm(Context context) {
        return PendingIntent.getBroadcast(context, 701, new Intent(context, InspectionReminders.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static boolean isDoneToday(Context context) {
        return LocalDate.now().toString().equals(prefs(context).getString(KEY_DONE_DATE, ""));
    }

    private static boolean isActive(SharedPreferences prefs) {
        return prefs.getBoolean(KEY_ENABLED, false) || prefs.getBoolean(KEY_AUTO_SAVE, false);
    }

    @Override public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = prefs(context);
        String today = LocalDate.now().toString();
        removeExpiredOffDates(context, prefs, today);
        if (!isActive(prefs)) return;
        InspectionWidget.updateAll(context);
        if (isDoneToday(context)) {
            scheduleTomorrow(context);
            return;
        }
        boolean offDay = isOffDate(prefs, today);
        if (prefs.getBoolean(KEY_AUTO_SAVE, false) && saveAutomaticRecord(context, offDay)) {
            InspectionWidget.updateAll(context);
            notify(context, offDay ? "오늘은 미운행으로 기록했어요" : "오늘 차량 일상점검 저장 완료",
                    offDay ? "미리 지정한 휴무 날짜라 미운행으로 처리했어요." : "모든 점검 항목을 양호로 기록했어요.");
            scheduleTomorrow(context);
            return;
        }
        if (prefs.getBoolean(KEY_ENABLED, false)) {
            notify(context, "오늘 차량 일상점검", "아직 오늘 점검표가 저장되지 않았어요. 눌러서 점검해 주세요.");
        }
        Calendar next = Calendar.getInstance();
        next.add(Calendar.MINUTE, Math.max(5, prefs.getInt(KEY_REPEAT, 30)));
        if (next.get(Calendar.DAY_OF_YEAR) == Calendar.getInstance().get(Calendar.DAY_OF_YEAR)) {
            scheduleAt(context, next.getTimeInMillis());
        } else {
            scheduleTomorrow(context);
        }
    }

    private static void removeExpiredOffDates(Context context, SharedPreferences prefs, String today) {
        try {
            JSONArray stored = new JSONArray(prefs.getString(KEY_OFF_DAYS, "[]"));
            JSONArray current = new JSONArray();
            for (int i = 0; i < stored.length(); i++) {
                String date = stored.optString(i);
                if (date.compareTo(today) >= 0) current.put(date);
            }
            if (current.length() == stored.length()) return;
            prefs.edit().putString(KEY_OFF_DAYS, current.toString()).apply();
            SharedPreferences web = context.getSharedPreferences(DailyInspectionActivity.WEB_PREFS, Context.MODE_PRIVATE);
            String raw = web.getString(DailyInspectionActivity.WEB_DB_KEY, "");
            if (raw.isEmpty()) return;
            JSONObject db = new JSONObject(raw);
            JSONObject settings = db.optJSONObject("settings");
            if (settings == null) return;
            settings.put("offDates", current);
            web.edit().putString(DailyInspectionActivity.WEB_DB_KEY, db.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    private static boolean isOffDate(SharedPreferences prefs, String date) {
        try {
            JSONArray dates = new JSONArray(prefs.getString(KEY_OFF_DAYS, "[]"));
            for (int i = 0; i < dates.length(); i++) if (date.equals(dates.optString(i))) return true;
        } catch (JSONException ignored) {
        }
        return false;
    }

    private static boolean saveAutomaticRecord(Context context, boolean offDay) {
        try {
            SharedPreferences web = context.getSharedPreferences(DailyInspectionActivity.WEB_PREFS, Context.MODE_PRIVATE);
            String raw = web.getString(DailyInspectionActivity.WEB_DB_KEY, "");
            JSONObject db = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            JSONObject profile = db.optJSONObject("profile");
            if (profile == null) profile = new JSONObject();
            JSONObject records = db.optJSONObject("records");
            if (records == null) records = new JSONObject();
            JSONArray values = new JSONArray();
            for (int i = 0; i < ITEMS; i++) values.put(offDay ? "na" : "ok");
            String date = LocalDate.now().toString();
            String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
            JSONObject record = new JSONObject()
                    .put("values", values)
                    .put("note", "")
                    .put("signature", db.optString("signatureData", ""))
                    .put("signatureName", profile.optString("driver", ""))
                    .put("updatedAt", OffsetDateTime.now().toString());
            records.put(date, record);
            db.put("profile", profile);
            db.put("records", records);
            if (db.optJSONObject("settings") == null) db.put("settings", new JSONObject());
            web.edit().putString(DailyInspectionActivity.WEB_DB_KEY, db.toString()).commit();
            prefs(context).edit()
                    .putString(KEY_VEHICLE, profile.optString("vehicle", ""))
                    .putString(KEY_DONE_DATE, date)
                    .putString(KEY_DONE_RESULT, offDay ? "all-na" : "all-ok")
                    .putString(KEY_DONE_TIME, time)
                    .commit();
            return true;
        } catch (JSONException ex) {
            return false;
        }
    }

    private static void notify(Context context, String title, String text) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL, "일상 점검 알림",
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("오늘 차량 일상점검을 저장하지 않았거나 자동 저장했을 때 알려드려요.");
        manager.createNotificationChannel(channel);
        Intent open = new Intent(context, DailyInspectionActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(context, 702, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        manager.notify(NOTIFICATION, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ui_bell)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(content)
                .setAutoCancel(true)
                .build());
    }
}
