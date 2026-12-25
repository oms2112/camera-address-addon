package org.delivery.overlaytest;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Home-screen card for today's 일상 점검; resizes down to the compact layout. */
public class InspectionWidget extends AppWidgetProvider {
    private static final int PENDING = 0xFFC8202C, DONE = 0xFF15803D, IDLE = 0xFF4B5563, BAD = 0xFFB45309;

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        update(context, manager, ids, false);
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        update(context, manager, new int[]{id}, false);
    }

    static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        update(context, manager, manager.getAppWidgetIds(new ComponentName(context, InspectionWidget.class)), false);
        update(context, manager, manager.getAppWidgetIds(new ComponentName(context, Compact.class)), true);
    }

    static void update(Context context, AppWidgetManager manager, int[] ids, boolean forceCompact) {
        if (ids == null || ids.length == 0) return;
        boolean done = InspectionReminders.isDoneToday(context);
        SharedPreferences prefs = context.getSharedPreferences(InspectionReminders.PREFS, Context.MODE_PRIVATE);
        String vehicle = prefs.getString(InspectionReminders.KEY_VEHICLE, "");
        String result = prefs.getString(InspectionReminders.KEY_DONE_RESULT, "");
        String time = prefs.getString(InspectionReminders.KEY_DONE_TIME, "");
        String at = time.isEmpty() ? "" : " (" + time + ")";
        String status;
        int color;
        if (!done) { status = "아직 점검 전이에요"; color = PENDING; }
        else if ("all-ok".equals(result)) { status = "점검 완료 · 모두 양호" + at; color = DONE; }
        else if ("all-na".equals(result)) { status = "오늘 미운행 등록" + at; color = IDLE; }
        else if ("has-bad".equals(result)) { status = "점검 완료 · 불량 항목 확인" + at; color = BAD; }
        else { status = "점검 기록 완료" + at; color = DONE; }
        for (int id : ids) {
            Bundle options = manager.getAppWidgetOptions(id);
            int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
            boolean compact = forceCompact || (width > 0 && width < 280) || (height > 0 && height < 205);
            RemoteViews views = new RemoteViews(context.getPackageName(),
                    compact ? R.layout.inspection_widget_compact : R.layout.inspection_widget);
            String datePattern = compact ? "M월 d일 (E)" : "yyyy년 M월 d일 (E)";
            views.setTextViewText(R.id.inspection_widget_date,
                    new SimpleDateFormat(datePattern, Locale.KOREAN).format(new Date()));
            views.setTextViewText(R.id.inspection_widget_vehicle, vehicle.isEmpty() ? "차량번호 미입력" : vehicle);
            views.setTextViewText(R.id.inspection_widget_status, status);
            views.setTextColor(R.id.inspection_widget_status, color);
            views.setTextViewText(R.id.inspection_widget_action,
                    compact ? (done ? "완료" : "점검") : (done ? "오늘 점검 완료" : "모두 양호로 점검 저장"));
            Intent open = new Intent(context, DailyInspectionActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (!done) open.putExtra(DailyInspectionActivity.EXTRA_QUICK_CHECK, true);
            views.setOnClickPendingIntent(R.id.inspection_widget_action, PendingIntent.getActivity(context, 800 + id,
                    open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            manager.updateAppWidget(id, views);
        }
    }

    /** Separate widget-picker entry for the small card. */
    public static final class Compact extends AppWidgetProvider {
        @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
            update(context, manager, ids, true);
        }

        @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
            update(context, manager, new int[]{id}, true);
        }
    }
}
