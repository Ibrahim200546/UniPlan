package kz.uniplan.app.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;
import kz.uniplan.app.UniPlanApp;

public final class TodayScheduleWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        receiveRefresh(context);
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        receiveRefresh(context);
    }

    private void receiveRefresh(Context context) {
        PendingResult pending = goAsync();
        ScheduleWidgets.initialize(UniPlanApp.get(context)).refresh(() -> { if (pending != null) pending.finish(); });
    }

    @Override public void onDisabled(Context context) {
        ScheduleWidgets.initialize(UniPlanApp.get(context)).refresh(() -> {});
    }
}
