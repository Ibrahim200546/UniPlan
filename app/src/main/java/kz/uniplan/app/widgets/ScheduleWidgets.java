package kz.uniplan.app.widgets;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.RemoteViews;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.local.AppDatabase;
import kz.uniplan.app.data.local.dao.StudyDao;
import kz.uniplan.app.ui.auth.AuthActivity;

public final class ScheduleWidgets {
    static final String BOUNDARY = "kz.uniplan.app.widget.SCHEDULE_BOUNDARY";
    private static final int OPEN_CODE = 0x5741, ALARM_CODE = 0x5742;
    private static ScheduleWidgets instance;
    private final UniPlanApp app;
    private final AppWidgetManager manager;
    private final AlarmManager alarms;
    private final ComponentName nextComponent, todayComponent;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Runnable> callbacks = new ArrayList<>();
    private boolean loading;
    private int generation;
    private boolean observedIdentity;
    private AuthRepository.Session previous;
    // SharedPreferences weakly references the listener, so retain this field.
    private final SharedPreferences.OnSharedPreferenceChangeListener languageListener =
            (preferences, key) -> { if ("language".equals(key)) refresh(() -> {}); };

    /** Call once from the app's main thread after the repository is initialized. */
    public static ScheduleWidgets initialize(UniPlanApp app) {
        if (instance == null || instance.app != app) instance = new ScheduleWidgets(app);
        return instance;
    }

    private ScheduleWidgets(UniPlanApp app) {
        this.app = app;
        manager = AppWidgetManager.getInstance(app);
        alarms = app.getSystemService(AlarmManager.class);
        nextComponent = new ComponentName(app, NextLessonWidget.class);
        todayComponent = new ComponentName(app, TodayScheduleWidget.class);
        app.auth().session().observeForever(current -> {
            // Replace any cached launcher content immediately before reading a new account's rows.
            if (!observedIdentity || current != previous) {
                observedIdentity = true;
                previous = current;
                clear(current);
            }
            refresh(() -> {});
        });
        app.data().lessons().observeForever(ignored -> refresh(() -> {}));
        app.data().subjects().observeForever(ignored -> refresh(() -> {}));
        app.getSharedPreferences("device_settings", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(languageListener);
    }

    void refresh(Runnable complete) {
        generation++;
        if (!installed()) {
            cancelBoundary();
            complete.run();
            return;
        }
        callbacks.add(complete);
        if (!loading) dispatch();
    }

    private boolean installed() {
        return manager != null && (manager.getAppWidgetIds(nextComponent).length > 0
                || manager.getAppWidgetIds(todayComponent).length > 0);
    }

    private void dispatch() {
        int started = generation;
        AuthRepository.Session captured = app.auth().current();
        if (captured == null) {
            clear(null);
            finish();
            return;
        }
        loading = true;
        worker.execute(() -> {
            WidgetSchedule.Snapshot data = null;
            try {
                StudyDao dao = AppDatabase.get(app).studyDao();
                data = WidgetSchedule.select(captured.uid, dao.lessons(captured.uid), dao.subjects(captured.uid),
                        ZonedDateTime.now());
            } catch (RuntimeException failed) {
                // A damaged or still-opening database must never leave another account's data visible.
                android.util.Log.w("UniPlanWidgets", "Could not read local schedule");
            }
            WidgetSchedule.Snapshot snapshot = data;
            main.post(() -> {
                loading = false;
                if (captured != app.auth().current()) clear(app.auth().current());
                if (!installed()) {
                    cancelBoundary();
                    finish();
                } else if (started != generation || captured != app.auth().current()) {
                    dispatch();
                } else {
                    try {
                        if (snapshot == null) {
                            render(null, R.string.widget_unavailable);
                            cancelBoundary();
                        } else {
                            render(snapshot, 0);
                            scheduleBoundary(snapshot.refreshAt());
                        }
                    } finally {
                        finish();
                    }
                }
            });
        });
    }

    private void finish() {
        List<Runnable> pending = new ArrayList<>(callbacks);
        callbacks.clear();
        for (Runnable complete : pending) complete.run();
    }

    private void clear(AuthRepository.Session current) {
        if (installed()) render(null, current == null ? R.string.widget_sign_in : R.string.widget_loading);
        cancelBoundary();
    }

    private Context localized() {
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.setLocale(Locale.forLanguageTag(app.prefs().language()));
        return app.createConfigurationContext(config);
    }

    private void render(WidgetSchedule.Snapshot snapshot, int status) {
        Context context = localized();
        PendingIntent open = PendingIntent.getActivity(app, OPEN_CODE,
                new Intent(app, AuthActivity.class).putExtra("openSchedule", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (manager.getAppWidgetIds(nextComponent).length > 0) {
            RemoteViews v = new RemoteViews(app.getPackageName(), R.layout.widget_next_lesson);
            v.setTextViewText(R.id.widget_title, context.getString(R.string.widget_next_title));
            v.setOnClickPendingIntent(R.id.widget_container, open);
            WidgetSchedule.Card card = snapshot == null ? null : snapshot.next();
            v.setTextViewText(R.id.widget_primary, card == null
                    ? context.getString(status == 0 ? R.string.widget_empty : status) : card.subject());
            if (card != null) {
                ZonedDateTime start = Instant.ofEpochMilli(card.nextStart()).atZone(ZoneId.systemDefault());
                String time = DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm",
                        Locale.forLanguageTag(app.prefs().language())).format(start);
                v.setTextViewText(R.id.widget_time, time);
                v.setTextViewText(R.id.widget_room, card.room());
            } else {
                v.setTextViewText(R.id.widget_time, "");
                v.setTextViewText(R.id.widget_room, "");
            }
            v.setViewVisibility(R.id.widget_time, card == null ? View.GONE : View.VISIBLE);
            v.setViewVisibility(R.id.widget_room, card == null || card.room().isEmpty() ? View.GONE : View.VISIBLE);
            manager.updateAppWidget(nextComponent, v);
        }
        if (manager.getAppWidgetIds(todayComponent).length > 0) {
            RemoteViews v = new RemoteViews(app.getPackageName(), R.layout.widget_today_schedule);
            v.setTextViewText(R.id.widget_title, context.getString(R.string.widget_today_title));
            v.setOnClickPendingIntent(R.id.widget_container, open);
            int[] rows = {R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3};
            List<WidgetSchedule.Card> today = snapshot == null ? Collections.emptyList() : snapshot.today();
            for (int i = 0; i < rows.length; i++) {
                boolean visible = i < today.size() || i == 0;
                v.setViewVisibility(rows[i], visible ? View.VISIBLE : View.GONE);
                if (i < today.size()) {
                    WidgetSchedule.Card card = today.get(i);
                    String time = String.format(Locale.ROOT, "%02d:%02d", card.minute() / 60, card.minute() % 60);
                    String room = card.room().isEmpty() ? "" : " · " + card.room();
                    v.setTextViewText(rows[i], time + "  " + card.subject() + room);
                } else {
                    v.setTextViewText(rows[i], i == 0
                            ? context.getString(status == 0 ? R.string.widget_empty_today : status) : "");
                }
            }
            int remaining = snapshot == null ? 0 : snapshot.remaining();
            v.setViewVisibility(R.id.widget_more, remaining == 0 ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.widget_more,
                    remaining == 0 ? "" : context.getString(R.string.widget_more, remaining));
            manager.updateAppWidget(todayComponent, v);
        }
    }

    private PendingIntent boundary() {
        return PendingIntent.getBroadcast(app, ALARM_CODE,
                new Intent(app, NextLessonWidget.class).setAction(BOUNDARY),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private void scheduleBoundary(long when) {
        // Non-wakeup, inexact hint; launcher polling also refreshes after sleep.
        if (alarms != null) alarms.set(AlarmManager.RTC, when, boundary());
    }

    private void cancelBoundary() {
        if (alarms == null) return;
        PendingIntent existing = PendingIntent.getBroadcast(app, ALARM_CODE,
                new Intent(app, NextLessonWidget.class).setAction(BOUNDARY),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (existing != null) alarms.cancel(existing);
    }
}
