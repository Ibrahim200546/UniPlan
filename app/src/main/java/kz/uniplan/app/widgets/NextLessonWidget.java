package kz.uniplan.app.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import kz.uniplan.app.UniPlanApp;

public final class NextLessonWidget extends AppWidgetProvider {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (ScheduleWidgets.BOUNDARY.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            receiveRefresh(context);
        } else super.onReceive(context, intent);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { receiveRefresh(context); }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        receiveRefresh(context);
    }

    @Override public void onDisabled(Context context) {
        ScheduleWidgets.initialize(UniPlanApp.get(context)).refresh(() -> {});
    }

    private void receiveRefresh(Context context) {
        PendingResult pending = goAsync();
        ScheduleWidgets.initialize(UniPlanApp.get(context)).refresh(() -> { if (pending != null) pending.finish(); });
    }
}
