package org.delivery.overlaytest;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** The daily 착불 미입금 reminder at the hour the driver picks in 착불 관리 → 설정. */
public final class CodReminder extends BroadcastReceiver {
    private static final String CHANNEL = "cod_overdue";
    private static final int NOTIFICATION = 7301;

    /** Arms (or cancels) the next reminder. An inexact window keeps it battery-friendly. */
    static void schedule(Context context) {
        var store = CodStore.get(context);
        var alarms = context.getSystemService(AlarmManager.class);
        PendingIntent pending = pending(context);
        alarms.cancel(pending);
        if (!store.alarmEnabled()) return;
        ZoneId zone = ZoneId.of("Asia/Seoul");
        LocalDateTime next = CodLedger.nextAlarm(LocalDateTime.now(zone), store.alarmHour());
        long at = next.atZone(zone).toInstant().toEpochMilli();
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60 * 1000L, pending);
    }

    private static PendingIntent pending(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, CodReminder.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override public void onReceive(Context context, Intent intent) {
        try {
            notifyOverdue(context);
        } finally {
            schedule(context);
        }
    }

    private static void notifyOverdue(Context context) {
        var store = CodStore.get(context);
        if (!store.alarmEnabled()) return;
        var today = CodStore.today();
        int days = store.overdueDays(), count = 0, sum = 0;
        for (var group : CodLedger.groups(store.entries())) {
            if (!CodLedger.overdue(group, today, days)) continue;
            count += group.entries().size();
            sum += group.total();
        }
        if (count == 0) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        var manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "착불 미입금 알림",
                NotificationManager.IMPORTANCE_DEFAULT));
        var open = PendingIntent.getActivity(context, 0, new Intent(context, CodLedgerActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // Counts and totals only: no customer names in the notification shade.
        manager.notify(NOTIFICATION, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ui_bell)
                .setContentTitle("착불 미입금 " + count + "건 · " + CodLedger.won(sum))
                .setContentText(days + "일 넘게 입금되지 않은 착불이 있어요. 눌러서 확인하세요.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }
}
