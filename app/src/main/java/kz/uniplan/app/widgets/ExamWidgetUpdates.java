package kz.uniplan.app.widgets;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentCallbacks;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.widget.RemoteViews;
import java.time.Instant;
import java.util.Locale;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.exams.ExamStore;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.ui.auth.AuthActivity;
import kz.uniplan.app.util.AppearancePalette;

/** Publishes only the currently authenticated account's locally imported exam. */
public final class ExamWidgetUpdates {
    private static final int OPEN_CODE = 0x5743, REFRESH_CODE = 0x5744;
    private static ExamWidgetUpdates instance;
    private final UniPlanApp app;
    private final AppWidgetManager manager;
    private final AlarmManager alarms;
    private final ComponentName component, ringsComponent;
    private final SharedPreferences.OnSharedPreferenceChangeListener examListener = (prefs, key) -> refresh();
    private final SharedPreferences.OnSharedPreferenceChangeListener appearanceListener = (prefs, key) -> {
        if (key == null || "language".equals(key) || "theme".equals(key) || key.startsWith("appearance_")) refresh();
    };

    public static ExamWidgetUpdates initialize(UniPlanApp app) {
        if (instance == null || instance.app != app) instance = new ExamWidgetUpdates(app);
        return instance;
    }

    private ExamWidgetUpdates(UniPlanApp app) {
        this.app = app;
        manager = AppWidgetManager.getInstance(app);
        alarms = app.getSystemService(AlarmManager.class);
        component = new ComponentName(app, ExamCountdownWidget.class);
        ringsComponent = new ComponentName(app, ExamRingsWidget.class);
        app.getSharedPreferences(ExamStore.PREFERENCES, Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(examListener);
        app.getSharedPreferences("device_settings", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(appearanceListener);
        app.auth().session().observeForever(ignored -> refresh());
        app.registerComponentCallbacks(new ComponentCallbacks() {
            @Override public void onConfigurationChanged(Configuration config) { refresh(); }
            @Override public void onLowMemory() {}
        });
    }

    void refresh() {
        if (manager == null) return;
        int[] ids = manager.getAppWidgetIds(component);
        int[] ringIds = manager.getAppWidgetIds(ringsComponent);
        if (ids.length == 0 && ringIds.length == 0) { cancel(); return; }
        Instant now = Instant.now();
        AuthRepository.Session session = app.auth().current();
        ExamSchedule.Exam next = null;
        int status = session == null ? R.string.widget_sign_in : R.string.widget_exam_empty;
        if (session != null) {
            try {
                next = ExamSchedule.next(new ExamStore(app, session.uid).read(), now);
            } catch (RuntimeException unavailable) {
                status = R.string.widget_exam_unavailable;
            }
        }

        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.setLocale(Locale.forLanguageTag(app.prefs().language()));
        Context localized = app.createConfigurationContext(config);
        boolean night = ScheduleWidgetViews.night(app.prefs().theme(),
                (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
        AppearancePalette palette = app.prefs().appearance(night);
        PendingIntent open = PendingIntent.getActivity(app, OPEN_CODE,
                new Intent(app, AuthActivity.class).putExtra(ExamCountdownWidget.OPEN_EXAMS, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        for (int id : ids) {
            RemoteViews view = ScheduleWidgetViews.examForOptions(localized, palette, night, open, next,
                    status, now, SystemClock.elapsedRealtime(), manager.getAppWidgetOptions(id));
            manager.updateAppWidget(id, view);
        }

        for (int id : ringIds) {
            RemoteViews view = ScheduleWidgetViews.examRings(localized, palette, open, next, status, now);
            manager.updateAppWidget(id, view);
        }

        if (next == null) {
            cancel();
        } else if (alarms != null) {
            Instant refresh = refreshAt(now, next.start());
            if (ringIds.length != 0) {
                Instant ringRefresh = refreshRingsAt(now, next.start());
                if (ringRefresh.isBefore(refresh)) refresh = ringRefresh;
            }
            long when = refresh.toEpochMilli();
            // The inexact alarm refreshes snapshots and switches exams without waking the device.
            alarms.set(AlarmManager.RTC, when, refreshIntent(PendingIntent.FLAG_UPDATE_CURRENT));
        }
    }

    static Instant refreshAt(Instant now, Instant exam) {
        long remaining = exam.toEpochMilli() - now.toEpochMilli();
        if (remaining < 86_400_000L) return exam;
        // The displayed hours are floored; refresh immediately after crossing the next whole hour.
        return now.plusMillis(remaining % 3_600_000L + 1);
    }

    static Instant refreshRingsAt(Instant now, Instant exam) {
        long remaining = exam.toEpochMilli() - now.toEpochMilli();
        // Best effort, never a wake-up/exact alarm. Render snapshots less often while far away.
        long step = remaining <= 3_600_000L ? 60_000L : 300_000L;
        if (remaining <= 0) return now;
        // Remaining rounds up to seconds; cross the boundary by one full second.
        return now.plusMillis(Math.min(remaining, remaining % step + 1_000));
    }

    private PendingIntent refreshIntent(int flags) {
        return PendingIntent.getBroadcast(app, REFRESH_CODE,
                new Intent(app, ExamCountdownWidget.class).setAction(ExamCountdownWidget.REFRESH),
                PendingIntent.FLAG_IMMUTABLE | flags);
    }

    private void cancel() {
        if (alarms == null) return;
        PendingIntent pending = refreshIntent(PendingIntent.FLAG_NO_CREATE);
        if (pending != null) alarms.cancel(pending);
    }
}
