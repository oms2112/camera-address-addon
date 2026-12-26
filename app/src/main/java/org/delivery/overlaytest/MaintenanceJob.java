package org.delivery.overlaytest;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

public final class MaintenanceJob extends JobService {
    private static final int BACKUP = 4174;
    private volatile JobParameters backupRun;

    static void syncBackup(Context context) {
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        if (!SettingsBackup.metadata(context).getBoolean(SettingsBackup.AUTO, false)) {
            scheduler.cancel(BACKUP);
        } else if (scheduler.getPendingJob(BACKUP) == null) {
            scheduler.schedule(new JobInfo.Builder(BACKUP, new ComponentName(context, MaintenanceJob.class))
                    .setPeriodic(86_400_000L).setPersisted(true).build());
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (params.getJobId() == ServiceRecovery.JOB) {
            new Handler(Looper.getMainLooper()).post(() -> ServiceRecovery.check(this));
            return false;
        }
        if (params.getJobId() == UpdateNotice.JOB || params.getJobId() == UpdateNotice.SOON) {
            new Thread(() -> {
                try { UpdateNotice.check(this); }
                catch (RuntimeException ignored) { }
                jobFinished(params, false);
            }, "update-notice").start();
            return true;
        }
        if (params.getJobId() == PickupBatchHistory.JOB) {
            new Thread(() -> {
                boolean retry = false;
                try { PickupBatchHistory.load(this); }
                catch (Exception unavailable) { retry = true; }
                jobFinished(params, retry);
            }, "pickup-history-expiry").start();
            return true;
        }
        if (params.getJobId() != BACKUP) return false;
        backupRun = params;
        new Thread(() -> {
            boolean failed = false;
            try {
                if (backupRun == params) SettingsBackup.automatic(this);
            } catch (Exception failure) {
                failed = true;
            }
            boolean result = failed;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (backupRun != params) return;
                backupRun = null;
                SettingsBackup.metadata(this).edit().putBoolean("autoFailed", result).apply();
                jobFinished(params, false);
            });
        }, "settings-backup").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (params.getJobId() == PickupBatchHistory.JOB) return true;
        if (backupRun == params) backupRun = null;
        return false;
    }
}
