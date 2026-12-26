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
    static final int JOB = 4176, SOON = 4178;
    private static final String CHANNEL = "app_update";
    private static final int NOTICE = 4177;
    private static final String SHOWN_TAG = "updateNoticeTag", SHOWN_AT = "updateNoticeAt";
    private static final long DAY = 86_400_000L;
    /** Staging builds wait minutes, not a day, so the notice can be tried on a phone. */
    private static final boolean QUICK = "parser-staging".equals(BuildConfig.PARSER_RULES_REF);
    private static final long QUIET = QUICK ? 120_000L : DAY - 3_600_000L;

    static void schedule(Context context) {
        if (BuildConfig.UPDATE_REPOSITORY.isEmpty()) return;
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try {
            // A first look soon after install, reboot or app start; the daily check follows.
            if (scheduler.getPendingJob(SOON) == null)
                scheduler.schedule(new JobInfo.Builder(SOON, new ComponentName(context, MaintenanceJob.class))
                        .setMinimumLatency(QUICK ? 15_000L : 60_000L).setOverrideDeadline(QUICK ? 300_000L : 6 * 3_600_000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
            if (scheduler.getPendingJob(JOB) != null) return;
            scheduler.schedule(new JobInfo.Builder(JOB, new ComponentName(context, MaintenanceJob.class))
                    .setPeriodic(DAY).setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        } catch (RuntimeException ignored) {
            // The main screen still checks whenever it opens.
        }
    }

    /** Runs off the main thread. */
    static void check(Context context) {
        String[] found = GitHubUpdates.latest();
        if (found == null) return;
        var prefs = AddonState.preferences(context);
        long now = System.currentTimeMillis();
        if (found[0].equals(prefs.getString(SHOWN_TAG, "")) && now - prefs.getLong(SHOWN_AT, 0) < QUIET) return;
        var manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "업데이트 알림",
                NotificationManager.IMPORTANCE_DEFAULT));
        if (!manager.areNotificationsEnabled()) return;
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
        } catch (SecurityException ignored) {
            // Notifications are off; the main screen still offers the update.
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
