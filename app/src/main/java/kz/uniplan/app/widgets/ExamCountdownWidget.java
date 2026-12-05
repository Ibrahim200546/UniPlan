package kz.uniplan.app.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import kz.uniplan.app.UniPlanApp;

public final class ExamCountdownWidget extends AppWidgetProvider {
    public static final String OPEN_EXAMS = "openExams";
    static final String REFRESH = "kz.uniplan.app.widget.EXAM_REFRESH";

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (REFRESH.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action) || Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            refresh(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { refresh(context); }
    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        refresh(context);
    }
    @Override public void onDisabled(Context context) { refresh(context); }

    private void refresh(Context context) { ExamWidgetUpdates.initialize(UniPlanApp.get(context)).refresh(); }
}
