package kz.uniplan.app.notifications;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.local.AppDatabase;
import kz.uniplan.app.data.local.entity.LessonEntity;
import kz.uniplan.app.ui.auth.AuthActivity;

/** Date-specific, one-off exact alarm independent of ordinary lesson reminders. */
public final class FirstLessonAlarm {
    public static final String FIRE = "kz.uniplan.app.FIRST_LESSON_ALARM";
    public static final String DISMISS = "kz.uniplan.app.FIRST_LESSON_ALARM_DISMISS";
    static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final String CHANNEL = "first_lesson_alarm";
    private static final int NOTIFICATION = 241;
    private final UniPlanApp app;
    private final AlarmManager alarms;
    private final NotificationManager notifications;
    private final SharedPreferences state;

    public FirstLessonAlarm(UniPlanApp app) {
        this.app = app;
        alarms = app.getSystemService(AlarmManager.class);
        notifications = app.getSystemService(NotificationManager.class);
        state = app.getSharedPreferences("first_lesson_alarm", Context.MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 26 && notifications.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, app.getString(R.string.first_alarm_title), NotificationManager.IMPORTANCE_HIGH);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            channel.enableVibration(true);
            channel.setSound(sound(), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            notifications.createNotificationChannel(channel);
        }
    }

    private static Uri sound() {
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
    }

    public static int[] earliest(List<LessonEntity> lessons, String ownerUid) {
        int[] earliest = new int[7];
        Arrays.fill(earliest, -1);
        for (LessonEntity lesson : lessons) {
            int day = lesson.dayOfWeek - 1, minute = lesson.startMinute;
            if (!ownerUid.equals(lesson.ownerUid) || day < 0 || day >= 7 || minute < 0 || minute >= 1440) continue;
            if (earliest[day] < 0 || minute < earliest[day]) earliest[day] = minute;
        }
        return earliest;
    }

    public boolean hasExactPermission() {
        return Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms();
    }

    public boolean hasAudibleChannel() {
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT < 26) return true;
        NotificationChannel channel = notifications.getNotificationChannel(CHANNEL);
        return channel != null && channel.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT && channel.getSound() != null;
    }

    public Intent notificationSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            return new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, app.getPackageName())
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CHANNEL);
        }
        return new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", app.getPackageName(), null));
    }

    private PendingIntent operation(String action, int request) {
        return PendingIntent.getBroadcast(app, request, new Intent(app, FirstLessonAlarmReceiver.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent open() {
        Intent enterSchedule = new Intent(app, AuthActivity.class).putExtra("openSchedule", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(app, 241, enterSchedule, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void apply(long at) {
        alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(at, open()), operation(FIRE, 241));
    }

    public long plannedAt(String uid) {
        if (!uid.equals(state.getString("owner", ""))) return -1;
        long at = state.getLong("at", -1);
        return at > System.currentTimeMillis() ? at : -1;
    }

    public boolean set(String uid, long start, long at) {
        synchronized (FirstLessonAlarm.class) {
            AuthRepository.Session active = app.auth().current();
            if (active == null || !uid.equals(active.uid) || at <= System.currentTimeMillis() || at >= start
                    || !hasExactPermission() || !hasAudibleChannel()) return false;
            try {
                apply(at);
                state.edit().putString("owner", uid).putLong("at", at).putLong("start", start)
                        .putString("zone", ZoneId.systemDefault().getId()).apply();
                notifications.cancel(NOTIFICATION);
                return true;
            } catch (SecurityException denied) {
                return false;
            }
        }
    }

    public void cancel(String uid) {
        synchronized (FirstLessonAlarm.class) {
            if (uid.equals(state.getString("owner", ""))) clear();
            notifications.cancel(NOTIFICATION);
        }
    }

    private void clear() {
        alarms.cancel(operation(FIRE, 241));
        state.edit().clear().apply();
    }

    public static void watchSignOut(UniPlanApp app) {
        app.auth().session().observeForever(new androidx.lifecycle.Observer<AuthRepository.Session>() {
            private String lastUid;
            @Override public void onChanged(AuthRepository.Session session) {
                String uid = session == null ? null : session.uid;
                String departed = lastUid;
                lastUid = uid;
                if (departed != null && !departed.equals(uid)) {
                    worker.execute(() -> new FirstLessonAlarm(app).cancel(departed));
                }
            }
        });
    }

    void handle(String action) {
        synchronized (FirstLessonAlarm.class) {
            if (DISMISS.equals(action)) {
                notifications.cancel(NOTIFICATION);
                return;
            }
            long at = state.getLong("at", -1);
            if (at <= 0) return;
            long start = state.getLong("start", -1), now = System.currentTimeMillis();
            AuthRepository.Session active = app.auth().current();
            ZoneId zone = ZoneId.systemDefault();
            if (active == null || !active.uid.equals(state.getString("owner", ""))
                    || !zone.getId().equals(state.getString("zone", "")) || start <= now) {
                clear();
                return;
            }
            if (FIRE.equals(action) && now < at - 2000) return;
            if (FIRE.equals(action) && now - at > 120000) { clear(); return; }
            if (!FIRE.equals(action) && at <= now) { clear(); return; }

            int[] first = earliest(AppDatabase.get(app).studyDao().lessons(active.uid), active.uid);
            var date = Instant.ofEpochMilli(start).atZone(zone);
            int minute = first[date.getDayOfWeek().getValue() - 1];
            long expected = minute < 0 ? -1 : date.toLocalDate().atTime(minute / 60, minute % 60)
                    .atZone(zone).toInstant().toEpochMilli();
            if (expected != start || app.auth().current() != active) {
                clear();
                return;
            }
            if (FIRE.equals(action)) {
                clear();
                if (!hasAudibleChannel() || app.auth().current() != active) return;
                NotificationCompat.Builder builder = new NotificationCompat.Builder(app, CHANNEL)
                        .setSmallIcon(R.drawable.ic_schedule)
                        .setContentTitle(app.getString(R.string.first_alarm_title))
                        .setContentText(app.getString(R.string.first_alarm_ring))
                        .setCategory(NotificationCompat.CATEGORY_ALARM)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true).setTimeoutAfter(120000).setContentIntent(open())
                        .addAction(R.drawable.ic_schedule, app.getString(R.string.first_alarm_dismiss), operation(DISMISS, 242));
                if (Build.VERSION.SDK_INT < 26) builder.setSound(sound(), android.media.AudioManager.STREAM_ALARM)
                        .setVibrate(new long[]{0, 500, 750, 500});
                Notification notification = builder.build();
                notification.flags |= Notification.FLAG_INSISTENT;
                try { notifications.notify(NOTIFICATION, notification); }
                catch (SecurityException denied) { /* Permission may have been revoked since the check. */ }
            } else if (hasExactPermission()) {
                // Restore after a reboot or after the user re-enables exact alarms.
                try { apply(at); } catch (SecurityException denied) { /* Leave the UI able to cancel. */ }
            }
        }
    }
}
