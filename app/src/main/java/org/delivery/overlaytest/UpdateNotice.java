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

/**
 * Drivers seldom open SM비서 itself, so the in-app update dialog went unseen. Once a day, with a network,
 * the latest GitHub release is checked in the background; a newer one is announced with a notification
 * that opens the main screen, where the usual update dialog appears. One notice per version per day.
 */
final class UpdateNotice {
    // 4176 belongs to PickupBatchHistory.
    static final int JOB = 4179, SOON = 4178;
    private static final String CHANNEL = "app_update";
    private static final int NOTICE = 4177;
    private static final String SHOWN_TAG = "updateNoticeTag", SHOWN_AT = "updateNoticeAt";
    private static final long DAY = 86_400_000L;
    /** Staging builds wait minutes, not a day, so the notice can be tried on a phone. */
    static final boolean QUICK = "parser-staging".equals(BuildConfig.PARSER_RULES_REF);
    private static final String LAST = "updateNoticeLast";
    private static final long QUIET = QUICK ? 120_000L : DAY - 3_600_000L;

    static void schedule(Context context) {
        if (BuildConfig.UPDATE_REPOSITORY.isEmpty()) return;
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try {
            // A first look soon after install, reboot or app start; the daily check follows.
            if (scheduler.getPendingJob(SOON) == null) soon(context, scheduler, QUICK ? 15_000L : 60_000L);
            if (scheduler.getPendingJob(JOB) != null) return;
            scheduler.schedule(new JobInfo.Builder(JOB, new ComponentName(context, MaintenanceJob.class))
                    .setPeriodic(DAY).setPersisted(true).build());
            // No network constraint: the manifest drops ACCESS_NETWORK_STATE, without which JobScheduler
            // refuses one. Offline, a check simply finds nothing.
        } catch (RuntimeException ignored) {
            // The main screen still checks whenever it opens.
        }
    }

    private static void soon(Context context, JobScheduler scheduler, long wait) {
        scheduler.schedule(new JobInfo.Builder(SOON, new ComponentName(context, MaintenanceJob.class))
                .setMinimumLatency(wait).setOverrideDeadline(QUICK ? wait + 300_000L : 6 * 3_600_000L).build());
    }

    /** Runs off the main thread. */
    static void check(Context context) {
        String outcome = notice(context);
        AddonState.preferences(context).edit().putString(LAST, new java.text.SimpleDateFormat("HH:mm",
                java.util.Locale.KOREA).format(new java.util.Date()) + " " + outcome).apply();
        if (!QUICK) return;
        // Staging keeps trying every few minutes so a test does not wait for tomorrow.
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) {
            try { soon(context, scheduler, 180_000L); } catch (RuntimeException ignored) { }
        }
    }

    /** Staging only: when the last background check ran and what it found. */
    static String status(Context context) {
        return "업데이트 알림 확인: " + AddonState.preferences(context).getString(LAST, "아직 안 함");
    }

    private static String notice(Context context) {
        String[] found = GitHubUpdates.latest();
        if (found == null) return "새 버전 없음 또는 연결 실패";
        var prefs = AddonState.preferences(context);
        long now = System.currentTimeMillis();
        if (found[0].equals(prefs.getString(SHOWN_TAG, "")) && now - prefs.getLong(SHOWN_AT, 0) < QUIET)
            return found[0] + " 방금 안내해서 쉼";
        var manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return "알림 서비스 없음";
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "업데이트 알림",
                NotificationManager.IMPORTANCE_DEFAULT));
        if (!manager.areNotificationsEnabled()) return found[0] + " 찾음 · 앱 알림 꺼짐";
        var channel = manager.getNotificationChannel(CHANNEL);
        if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE)
            return found[0] + " 찾음 · 업데이트 알림 꺼짐";
        var open = PendingIntent.getActivity(context, NOTICE, new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String version = found[0].startsWith("v") ? found[0].substring(1) : found[0];
        try {
            manager.notify(NOTICE, new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_brand_symbol)
                    .setContentTitle(context.getString(R.string.app_name) + " 새 버전 " + version)
                    .setContentText("눌러서 업데이트하세요.")
                    .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build());
            prefs.edit().putString(SHOWN_TAG, found[0]).putLong(SHOWN_AT, now).apply();
            return found[0] + " 알림 보냄";
        } catch (SecurityException refused) {
            // Notifications are off; the main screen still offers the update.
            return found[0] + " 찾음 · 알림 권한 없음";
        }
    }

    /** The main screen offered this version itself; no notice for it today. */
    static void markShown(Context context, String tag) {
        AddonState.preferences(context).edit().putString(SHOWN_TAG, tag).putLong(SHOWN_AT, System.currentTimeMillis()).apply();
        var manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTICE);
    }

    private UpdateNotice() {}
}
