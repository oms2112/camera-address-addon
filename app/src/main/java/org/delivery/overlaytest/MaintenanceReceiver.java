package org.delivery.overlaytest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class MaintenanceReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            ServiceRecovery.request(context, Intent.ACTION_BOOT_COMPLETED.equals(action) ? "휴대폰 재부팅" : "앱 업데이트");
            MaintenanceJob.syncBackup(context);
            CodReminder.schedule(context);
            InspectionReminders.reschedule(context);
            FontBlockVpnService.restore(context);
            UpdateNotice.schedule(context);
            InspectionWidget.updateAll(context);
        }
    }
}
