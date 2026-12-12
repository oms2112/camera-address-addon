package org.delivery.overlaytest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.provider.Settings;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.accessibility.AccessibilityManager;

import java.text.DateFormat;
import java.util.Date;

final class ServiceRecovery {
    static final String ENABLED = "automaticServiceRecovery";
    static final int JOB = 4172;
    private static final int NOTICE = 4173;
    private static final String CHANNEL = "addon_recovery";
    private static final String CONNECTED = "connected";
    private static final String ATTEMPTS = "attempts";
    private static final String TIME = "time";
    private static final String CAUSE = "cause";
    private static final String RESULT = "result";
    private static boolean observedConnection;

    private static SharedPreferences journal(Context context) {
        return context.getSharedPreferences("service_recovery", Context.MODE_PRIVATE);
    }

    static boolean permitted(Context context) {
        var manager = context.getSystemService(AccessibilityManager.class);
        var service = new ComponentName(context, DeliveryService.class);
        for (var info : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (service.equals(ComponentName.unflattenFromString(info.getId()))) return true;
        }
        return false;
    }

    static boolean exempt(Context context) {
        return context.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(context.getPackageName());
    }

    private static boolean wanted(Context context) {
        var prefs = AddonState.preferences(context);
        return prefs.getBoolean(ENABLED, true) && prefs.getBoolean(AddonState.ENABLED, false)
                && Activation.active(context);
    }

    static void request(Context context, String reason) {
        if (!wanted(context)) {
            cancel(context);
            return;
        }
        journal(context).edit().putLong(TIME, System.currentTimeMillis()).putString(CAUSE, reason)
                .putString(RESULT, "연결 확인 대기").putInt(ATTEMPTS, 0).putBoolean(CONNECTED, false).apply();
        schedule(context, 10_000);
    }

    private static void schedule(Context context, long delay) {
        var job = new JobInfo.Builder(JOB, new ComponentName(context, MaintenanceJob.class))
                .setMinimumLatency(delay).build();
        if (context.getSystemService(JobScheduler.class).schedule(job) != JobScheduler.RESULT_SUCCESS) {
            result(context, "복구 작업을 예약하지 못함");
            notifyProblem(context, false);
        }
    }

    static void opened(Context context) {
        if (!wanted(context)) {
            cancel(context);
            return;
        }
        if (DeliveryService.current != null && DeliveryService.current.isRunning()) return;
        var record = journal(context);
        if (record.getBoolean(CONNECTED, false) || !record.contains(TIME)) {
            request(context, record.getBoolean(CONNECTED, false) ? "이전 서비스 연결이 종료됨" : "서비스 미연결");
        } else if (!permitted(context)) {
            result(context, "접근성 권한 설정 필요");
            notifyProblem(context, true);
        }
    }

    static void preferenceChanged(Context context) {
        if (!wanted(context)) {
            cancel(context);
        } else if (DeliveryService.current == null || !DeliveryService.current.isRunning()) {
            request(context, "서비스 활성화 설정 변경");
        }
    }

    static void connected(Context context) {
        var record = journal(context);
        var edit = record.edit().putBoolean(CONNECTED, true).putInt(ATTEMPTS, 0);
        if (wanted(context)) {
            if (!observedConnection && record.getBoolean(CONNECTED, false)) {
                edit.putLong(TIME, System.currentTimeMillis()).putString(CAUSE, "이전 프로세스 연결 종료 감지")
                        .putString(RESULT, "시스템 재연결 확인");
            } else if (record.contains(TIME) && !record.getBoolean(CONNECTED, false)) {
                edit.putString(RESULT, "서비스 연결 확인");
            }
        }
        observedConnection = true;
        edit.apply();
        cancel(context);
    }

    static void disconnected(Context context) {
        if (wanted(context)) request(context, "접근성 서비스 연결 해제");
        else journal(context).edit().putBoolean(CONNECTED, false).apply();
    }

    static void cancel(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB);
        context.getSystemService(NotificationManager.class).cancel(NOTICE);
    }

    static void check(Context context) {
        if (!wanted(context)) {
            cancel(context);
            return;
        }
        if (!permitted(context)) {
            result(context, "접근성 권한 설정 필요");
            notifyProblem(context, true);
            return;
        }
        DeliveryService service = DeliveryService.current;
        if (service != null && service.recoverConnection()) {
            connected(context);
            return;
        }
        int attempts = journal(context).getInt(ATTEMPTS, 0) + 1;
        journal(context).edit().putInt(ATTEMPTS, attempts).apply();
        if (attempts >= 3) {
            result(context, "시스템이 서비스를 연결하지 못함");
            notifyProblem(context, false);
        } else {
            result(context, "시스템 재연결 대기 (" + attempts + "/3)");
            schedule(context, attempts == 1 ? 60_000 : 300_000);
        }
    }

    private static void result(Context context, String message) {
        journal(context).edit().putString(RESULT, message).apply();
    }

    private static void notifyProblem(Context context, boolean permission) {
        var manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "서비스 복구 안내",
                NotificationManager.IMPORTANCE_DEFAULT));
        if (!manager.areNotificationsEnabled()) return;
        Intent target = permission || exempt(context) ? new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                : new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        var open = PendingIntent.getActivity(context, 4173, target,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            manager.notify(NOTICE, new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_camera_status).setContentTitle("애드온 서비스 확인 필요")
                    .setContentText(permission ? "접근성 설정에서 카메라 주소 애드온을 켜 주세요."
                            : "서비스 연결 또는 배터리 최적화 상태를 확인해 주세요.")
                    .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build());
        } catch (SecurityException ignored) {
            // The status also appears in the application.
        }
    }

    static String lastEvent(Context context) {
        var record = journal(context);
        if (!record.contains(TIME)) return "";
        return DateFormat.getDateTimeInstance().format(new Date(record.getLong(TIME, 0)))
                + "\n" + record.getString(CAUSE, "") + " · " + record.getString(RESULT, "");
    }

    private ServiceRecovery() {}
}
