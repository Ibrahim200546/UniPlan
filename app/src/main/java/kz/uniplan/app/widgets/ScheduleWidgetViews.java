package kz.uniplan.app.widgets;

import android.app.PendingIntent;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Build;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
import androidx.annotation.RequiresApi;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import kz.uniplan.app.R;
import kz.uniplan.app.util.AppearancePalette;

/** Builds launcher-safe RemoteViews. The renderer has no account or database access. */
final class ScheduleWidgetViews {
    private static final int WIDE_MIN_WIDTH = 250;
    private static final int[] BANDS = {R.id.widget_band_1, R.id.widget_band_2, R.id.widget_band_3};
    private static final int[] TIMES = {R.id.widget_slot_1, R.id.widget_slot_2, R.id.widget_slot_3};
    private static final int[] SUBJECTS = {R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3};
    private static final int[] ROOMS = {R.id.widget_room_1, R.id.widget_room_2, R.id.widget_room_3};

    private ScheduleWidgetViews() {}

    record Colors(int card, int row, int pill, int title, int ink, int muted, int onPill, int rowInk, int rowMuted) {
        static Colors from(AppearancePalette palette, boolean custom, boolean night) {
            int card = custom ? AppearancePalette.blend(palette.card, palette.accent, .07)
                    : night ? 0xff253f38 : 0xfff1f8f5;
            int row = custom ? AppearancePalette.blend(card, palette.card, .65)
                    : night ? 0xff2b4840 : 0xffffffff;
            int pill = custom ? AppearancePalette.blend(row, palette.accent, .19)
                    : night ? 0xff33554a : 0xffddece5;
            return new Colors(card, row, pill, palette.accentOn(card), palette.foregroundOn(card),
                    palette.mutedOn(card), palette.accentOn(pill), palette.foregroundOn(row), palette.mutedOn(row));
        }
    }

    static RemoteViews next(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                            WidgetSchedule.Snapshot snapshot, int status) {
        Colors colors = Colors.from(palette, Build.VERSION.SDK_INT >= 31, night);
        RemoteViews view = card(context, colors, night, open, R.layout.widget_next_lesson, R.string.widget_next_title);
        WidgetSchedule.Card lesson = snapshot == null ? null : snapshot.next();
        view.setTextColor(R.id.widget_primary, colors.ink());
        if (context.getResources().getConfiguration().fontScale >= 1.30f) {
            view.setInt(R.id.widget_primary, "setMaxLines", 1);
        }
        view.setTextColor(R.id.widget_date, colors.muted());
        view.setTextColor(R.id.widget_room, colors.muted());
        view.setTextColor(R.id.widget_time, colors.onPill());
        paint(view, R.id.widget_time, colors.pill(), night ? R.drawable.widget_time_night : R.drawable.widget_time_day);
        view.setViewVisibility(R.id.widget_next_meta, lesson == null ? View.GONE : View.VISIBLE);
        view.setTextViewText(R.id.widget_primary, lesson == null
                ? context.getString(status == 0 ? R.string.widget_empty : status) : lesson.subject());
        view.setTextViewText(R.id.widget_room, lesson == null ? "" : room(lesson));
        view.setViewVisibility(R.id.widget_room, lesson == null || room(lesson).isEmpty() ? View.GONE : View.VISIBLE);
        if (lesson == null) {
            view.setTextViewText(R.id.widget_time, "");
            view.setTextViewText(R.id.widget_date, "");
        } else {
            Locale locale = context.getResources().getConfiguration().getLocales().get(0);
            view.setTextViewText(R.id.widget_time, minute(lesson.minute()));
            view.setTextViewText(R.id.widget_date, DateTimeFormatter.ofPattern("EEE, d MMM", locale)
                    .format(Instant.ofEpochMilli(lesson.nextStart()).atZone(ZoneId.systemDefault())));
        }
        return view;
    }

    @RequiresApi(31)
    static RemoteViews responsiveToday(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                                       WidgetSchedule.Snapshot snapshot, int status) {
        return new RemoteViews(Map.of(
                new SizeF(220, 135), today(context, palette, night, open, snapshot, status, false),
                new SizeF(WIDE_MIN_WIDTH, 135), today(context, palette, night, open, snapshot, status, true)));
    }

    static RemoteViews today(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                             WidgetSchedule.Snapshot snapshot, int status, boolean wide) {
        Colors colors = Colors.from(palette, Build.VERSION.SDK_INT >= 31, night);
        RemoteViews view = card(context, colors, night, open,
                wide ? R.layout.widget_today_schedule_wide : R.layout.widget_today_schedule, R.string.widget_today_title);
        List<WidgetSchedule.Card> lessons = snapshot == null ? Collections.emptyList() : snapshot.today();
        float fontScale = context.getResources().getConfiguration().fontScale;
        // Leave room for localized labels and the hidden-row count at large text sizes.
        int shown = Math.min(lessons.size(), fontScale >= 1.75f ? 1
                : fontScale >= 1.30f ? (wide ? 2 : 1) : (wide ? 3 : 2));
        view.setViewVisibility(R.id.widget_empty_state, shown == 0 ? View.VISIBLE : View.GONE);
        view.setTextViewText(R.id.widget_empty_state, shown == 0
                ? context.getString(status == 0 ? R.string.widget_empty_today : status) : "");
        view.setTextColor(R.id.widget_empty_state, colors.ink());
        if (wide) {
            view.setViewVisibility(R.id.widget_table_head, shown == 0 || fontScale >= 1.30f ? View.GONE : View.VISIBLE);
            for (int id : new int[] {R.id.widget_col_time, R.id.widget_col_subject, R.id.widget_col_room}) {
                view.setTextColor(id, colors.muted());
            }
            view.setTextViewText(R.id.widget_col_time, context.getString(R.string.widget_column_time));
            view.setTextViewText(R.id.widget_col_subject, context.getString(R.string.widget_column_subject));
            view.setTextViewText(R.id.widget_col_room, context.getString(R.string.widget_column_room));
        }
        for (int index = 0; index < BANDS.length; index++) {
            WidgetSchedule.Card lesson = index < shown ? lessons.get(index) : null;
            String room = lesson == null ? "" : room(lesson);
            view.setViewVisibility(BANDS[index], lesson == null ? View.GONE : View.VISIBLE);
            view.setViewVisibility(ROOMS[index], room.isEmpty() ? View.GONE : View.VISIBLE);
            // Clear every slot too; the launcher may reapply views rather than reinflate them.
            view.setTextViewText(TIMES[index], lesson == null ? "" : minute(lesson.minute()));
            view.setTextViewText(SUBJECTS[index], lesson == null ? "" : lesson.subject());
            view.setTextViewText(ROOMS[index], room);
            view.setTextColor(TIMES[index], colors.onPill());
            view.setTextColor(SUBJECTS[index], colors.rowInk());
            view.setTextColor(ROOMS[index], colors.rowMuted());
            paint(view, BANDS[index], colors.row(), night ? R.drawable.widget_row_night : R.drawable.widget_row_day);
            paint(view, TIMES[index], colors.pill(), night ? R.drawable.widget_time_night : R.drawable.widget_time_day);
        }
        int hidden = snapshot == null ? 0 : lessons.size() - shown + snapshot.remaining();
        view.setViewVisibility(R.id.widget_more, hidden == 0 ? View.GONE : View.VISIBLE);
        view.setTextColor(R.id.widget_more, colors.title());
        view.setTextViewText(R.id.widget_more, hidden == 0 ? "" : context.getString(R.string.widget_more, hidden));
        return view;
    }

    static boolean wide(int widthDp) { return widthDp >= WIDE_MIN_WIDTH; }

    static boolean night(int appTheme, boolean systemNight) { return appTheme == 2 || (appTheme == 0 && systemNight); }

    private static RemoteViews card(Context context, Colors colors, boolean night, PendingIntent open,
                                    int layout, int title) {
        RemoteViews view = new RemoteViews(context.getPackageName(), layout);
        view.setOnClickPendingIntent(R.id.widget_container, open);
        view.setTextViewText(R.id.widget_title, context.getString(title));
        view.setTextColor(R.id.widget_title, colors.title());
        view.setInt(R.id.widget_icon, "setColorFilter", colors.title());
        view.setInt(R.id.widget_open_icon, "setColorFilter", colors.title());
        paint(view, R.id.widget_container, colors.card(),
                night ? R.drawable.widget_schedule_night : R.drawable.widget_schedule_day);
        return view;
    }

    private static void paint(RemoteViews view, int id, int color, int fallback) {
        if (Build.VERSION.SDK_INT >= 31) {
            view.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color));
        } else {
            view.setInt(id, "setBackgroundResource", fallback);
        }
    }

    private static String minute(int minute) { return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60); }
    private static String room(WidgetSchedule.Card lesson) { return lesson.room() == null ? "" : lesson.room().trim(); }
}
