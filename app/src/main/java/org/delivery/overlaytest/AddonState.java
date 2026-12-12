package org.delivery.overlaytest;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

final class AddonState {
    static final String AUTO_CAMERA = "openCameraAfterAddressReady";
    static final String ENABLED = "addonEnabled";
    static final String CHANNEL = "camera_addon";
    static final int NOTIFICATION = 4101;

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("configuration", Context.MODE_PRIVATE);
    }

    static boolean canNotify(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void updateNotification(Context context, boolean active) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!active || !canNotify(context)) {
            manager.cancel(NOTIFICATION);
            return;
        }
        manager.notify(NOTIFICATION, foregroundNotification(context));
    }

    static Notification foregroundNotification(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "애드온 상태",
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
        PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_camera_status)
                .setContentTitle(context.getString(R.string.app_running))
                .setContentText("스마일 마스터 촬영 시 선택한 배송지 주소를 표시합니다.")
                .setContentIntent(open)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }
}