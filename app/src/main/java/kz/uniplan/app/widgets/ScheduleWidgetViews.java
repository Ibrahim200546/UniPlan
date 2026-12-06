package kz.uniplan.app.widgets;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import androidx.annotation.RequiresApi;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kz.uniplan.app.R;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.util.AppearancePalette;

/** Builds launcher-safe RemoteViews. The renderer has no account or database access. */
final class ScheduleWidgetViews {
    private static final int WIDE_MIN_WIDTH = 250;
    private static final int MIN_NEXT_WIDTH = 164;
    private static final int COMPACT_HOST_HEIGHT = 80;
    private static final int SHORT_LINE_HEIGHT = 90;
    private static final int MIN_TODAY_WIDTH = 220;
    private static final int STANDARD_TODAY_HEIGHT = 135;
    private static final int MIN_WIDGET_HEIGHT = 110;

    // Android already matches Unicode character classes and rejects that opt-in flag on some versions.
    private static final Pattern NUMBERED_ROOM = Pattern.compile(
            "^(?:ауд(?:итория)?(?:[.]|[\\s\\p{Z}])+)?(?:№[\\s\\p{Z}]*)?([0-9]{1,6}(?:[/-][0-9]{1,4})?)(?:[\\s\\p{Z}]*(-?\\p{L}))?(?=$|[\\s\\p{Z}(\\[,:;–—])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BUILDING_ONLY = Pattern.compile(
            "^[\\s\\p{Z}]*(?:оқу[\\s\\p{Z}]+ғимараты|корпус|здание|учебный[\\s\\p{Z}]+корпус|building)(?![\\p{L}\\p{M}\\p{N}_])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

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
        return next(context, palette, night, open, snapshot, status, STANDARD_TODAY_HEIGHT);
    }

    static RemoteViews nextForOptions(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                                      WidgetSchedule.Snapshot snapshot, int status, Bundle options) {
        return sizedViews(options, MIN_NEXT_WIDTH,
                (width, height) -> next(context, palette, night, open, snapshot, status, height));
    }

    private static RemoteViews next(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                                    WidgetSchedule.Snapshot snapshot, int status, int heightDp) {
        Colors colors = Colors.from(palette, Build.VERSION.SDK_INT >= 31, night);
        RemoteViews view = card(context, colors, night, open, R.layout.widget_next_lesson, R.string.widget_next_title);
        WidgetSchedule.Card lesson = snapshot == null ? null : snapshot.next();
        fitShortHost(context, view, heightDp, 11);
        boolean veryShort = heightDp < SHORT_LINE_HEIGHT;
        int gap = dp(context, veryShort ? 2 : 8);
        view.setViewPadding(R.id.widget_primary, 0, gap, 0, 0);
        view.setViewPadding(R.id.widget_next_meta, 0, gap, 0, 0);
        view.setTextViewTextSize(R.id.widget_primary, TypedValue.COMPLEX_UNIT_SP, veryShort ? 16 : 18);
        int badgeHorizontal = dp(context, 7);
        int badgeVertical = dp(context, veryShort ? 2 : 3);
        view.setViewPadding(R.id.widget_time, badgeHorizontal, badgeVertical, badgeHorizontal, badgeVertical);
        view.setViewPadding(R.id.widget_room, badgeHorizontal, badgeVertical, badgeHorizontal, badgeVertical);
        view.setTextColor(R.id.widget_primary, colors.ink());
        view.setInt(R.id.widget_primary, "setMaxLines",
                heightDp < MIN_WIDGET_HEIGHT || context.getResources().getConfiguration().fontScale >= 1.30f ? 1 : 2);
        view.setTextColor(R.id.widget_date, colors.muted());
        view.setTextColor(R.id.widget_room, colors.onPill());
        paint(view, R.id.widget_room, colors.pill(), night ? R.drawable.widget_time_night : R.drawable.widget_time_day);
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

    static RemoteViews todayForOptions(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                                       WidgetSchedule.Snapshot snapshot, int status, Bundle options) {
        return sizedViews(options, MIN_TODAY_WIDTH,
                (width, height) -> today(context, palette, night, open, snapshot, status,
                        wide(width) || (height < MIN_WIDGET_HEIGHT && width >= MIN_TODAY_WIDTH), height));
    }

    static RemoteViews examForOptions(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                                      ExamSchedule.Exam exam, int status, Instant now, long elapsed, Bundle options) {
        return sizedViews(options, MIN_NEXT_WIDTH,
                (width, height) -> exam(context, palette, night, open, exam, status, now, elapsed, height));
    }

    private static RemoteViews exam(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                                    ExamSchedule.Exam exam, int status, Instant now, long elapsed, int heightDp) {
        Colors colors = Colors.from(palette, Build.VERSION.SDK_INT >= 31, night);
        RemoteViews view = card(context, colors, night, open, R.layout.widget_exam_countdown, R.string.widget_exam_title);
        fitShortHost(context, view, heightDp, 8);
        view.setTextColor(R.id.widget_exam_clock, colors.title());
        view.setTextColor(R.id.widget_exam_remaining, colors.title());
        view.setTextColor(R.id.widget_exam_subject, colors.ink());
        view.setTextColor(R.id.widget_exam_date, colors.muted());
        long until = exam == null ? 0 : exam.start().toEpochMilli() - now.toEpochMilli();
        boolean ticking = until > 0 && until < 86_400_000L;
        view.setChronometerCountDown(R.id.widget_exam_clock, true);
        view.setChronometer(R.id.widget_exam_clock, elapsed + Math.max(0, until), null, ticking);
        view.setViewVisibility(R.id.widget_exam_clock, ticking ? View.VISIBLE : View.GONE);
        view.setViewVisibility(R.id.widget_exam_remaining, until >= 86_400_000L ? View.VISIBLE : View.GONE);
        view.setViewVisibility(R.id.widget_exam_date, until > 0 ? View.VISIBLE : View.GONE);
        if (until <= 0) {
            view.setTextViewText(R.id.widget_exam_subject, context.getString(status));
        } else {
            Locale locale = context.getResources().getConfiguration().getLocales().get(0);
            view.setTextViewText(R.id.widget_exam_subject, exam.title());
            view.setTextViewText(R.id.widget_exam_remaining, context.getString(R.string.widget_exam_days,
                    until / 86_400_000L, until / 3_600_000L % 24));
            String when = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)
                    .format(exam.start().atOffset(ExamSchedule.CAMPUS_OFFSET));
            String room = shortRoom(exam.room());
            view.setTextViewText(R.id.widget_exam_date, room.isEmpty() ? when : when + " · " + room);
        }
        return view;
    }

    static RemoteViews examRings(Context context, AppearancePalette palette, PendingIntent open,
                                ExamSchedule.Exam exam, int status, Instant now) {
        boolean custom = Build.VERSION.SDK_INT >= 31;
        int surface = custom ? AppearancePalette.blend(0xffedf7f3, palette.accent, .12) : 0xffedf7f3;
        // Contrast is calculated against the darkest possible composite of the light, translucent card.
        int contrastSurface = AppearancePalette.blend(0xff000000, surface, 240.0 / 255.0);
        int accent = AppearancePalette.legible(palette.accent, contrastSurface);
        int ink = palette.foregroundOn(contrastSurface);
        int muted = palette.mutedOn(contrastSurface);
        RemoteViews view = cardChrome(context, accent, open, R.layout.widget_exam_rings, R.string.widget_exam_title);
        if (custom) {
            // Keep the panel translucency after applying the accent tint, including on dark launchers.
            view.setColorStateList(R.id.widget_container, "setBackgroundTintList",
                    ColorStateList.valueOf(surface));
        }
        view.setTextColor(R.id.widget_exam_subject, ink);
        view.setTextColor(R.id.widget_exam_date, muted);
        boolean active = exam != null && exam.start().isAfter(now);
        view.setViewVisibility(R.id.widget_exam_rings, active ? View.VISIBLE : View.GONE);
        view.setViewVisibility(R.id.widget_exam_date, active ? View.VISIBLE : View.GONE);
        // A launcher Chronometer runs below zero when the host delays rollover. Publish only
        // nonnegative snapshots here; tapping opens the actual foreground second-by-second timer.
        if (!active) {
            view.setTextViewText(R.id.widget_exam_subject, context.getString(status));
            return view;
        }

        int[] faces = {R.id.widget_ring_days, R.id.widget_ring_hours, R.id.widget_ring_minutes, R.id.widget_ring_seconds};
        int[] labels = {R.id.widget_ring_days_label, R.id.widget_ring_hours_label, R.id.widget_ring_minutes_label, R.id.widget_ring_seconds_label};
        int[] names = {R.string.exam_days, R.string.exam_hours, R.string.exam_minutes, R.string.exam_seconds};
        int[] scales = {30, 24, 60, 60};
        ExamSchedule.Remaining t = ExamSchedule.Remaining.until(now, exam.start());
        long[] values = {t.days(), t.hours(), t.minutes(), t.seconds()};
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        for (int i = 0; i < faces.length; i++) {
            String number = String.format(locale, "%02d", values[i]);
            String unit = context.getString(names[i]);
            view.setImageViewBitmap(faces[i], ExamRingGraphic.draw(number, values[i], scales[i], surface, accent));
            view.setContentDescription(faces[i], context.getString(R.string.exam_count_unit, unit, number));
            view.setTextViewText(labels[i], unit);
            view.setTextColor(labels[i], muted);
        }
        String when = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)
                .format(exam.start().atOffset(ExamSchedule.CAMPUS_OFFSET));
        String room = shortRoom(exam.room());
        view.setTextViewText(R.id.widget_exam_date, room.isEmpty() ? when : when + " · " + room);
        view.setTextViewText(R.id.widget_exam_subject, exam.title());
        return view;
    }

    private interface WidgetRenderer {
        RemoteViews render(int widthDp, int heightDp);
    }

    private static RemoteViews sizedViews(Bundle options, int defaultWidth, WidgetRenderer renderer) {
        if (Build.VERSION.SDK_INT >= 31) {
            RemoteViews exact = exactViews(options, renderer);
            if (exact != null) return exact;
        }
        // Legacy launchers publish portrait/landscape bounds rather than exact sizes.
        int minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, defaultWidth);
        int minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, COMPACT_HOST_HEIGHT);
        int maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidth);
        int maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHeight);
        RemoteViews portrait = renderer.render(minWidth, maxHeight);
        if (maxWidth == minWidth && maxHeight == minHeight) return portrait;
        RemoteViews landscape = renderer.render(maxWidth, minHeight);
        return new RemoteViews(landscape, portrait);
    }

    @RequiresApi(31)
    @SuppressWarnings("deprecation")
    private static RemoteViews exactViews(Bundle options, WidgetRenderer renderer) {
        List<SizeF> sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
        if (sizes == null || sizes.isEmpty() || sizes.size() > 8) return null;
        Map<SizeF, RemoteViews> variants = new LinkedHashMap<>();
        for (SizeF size : sizes) {
            if (size == null || !Float.isFinite(size.getWidth()) || !Float.isFinite(size.getHeight())
                    || size.getWidth() <= 0 || size.getHeight() <= 0) continue;
            variants.put(size, renderer.render(Math.round(size.getWidth()), Math.round(size.getHeight())));
        }
        return variants.isEmpty() ? null : new RemoteViews(variants);
    }

    static RemoteViews today(Context context, AppearancePalette palette, boolean night, PendingIntent open,
                             WidgetSchedule.Snapshot snapshot, int status, boolean wide, int heightDp) {
        Colors colors = Colors.from(palette, Build.VERSION.SDK_INT >= 31, night);
        RemoteViews view = card(context, colors, night, open,
                wide ? R.layout.widget_today_schedule_wide : R.layout.widget_today_schedule, R.string.widget_today_title);
        fitShortHost(context, view, heightDp, 9);
        List<WidgetSchedule.Card> lessons = snapshot == null ? Collections.emptyList() : snapshot.today();
        float fontScale = context.getResources().getConfiguration().fontScale;
        boolean multiLine = heightDp >= 160 && fontScale < 1.3f;
        int shown = Math.min(lessons.size(), visibleRows(wide, heightDp, fontScale));
        int hidden = snapshot == null ? 0 : lessons.size() - shown + snapshot.remaining();
        view.setViewVisibility(R.id.widget_empty_state, shown == 0 ? View.VISIBLE : View.GONE);
        view.setTextViewText(R.id.widget_empty_state, shown == 0
                ? context.getString(status == 0 ? R.string.widget_empty_today : status) : "");
        view.setTextColor(R.id.widget_empty_state, colors.ink());
        if (wide) {
            boolean showHeading = shown > 0 && fontScale < 1.3f
                    && (heightDp >= 145 || (heightDp >= STANDARD_TODAY_HEIGHT && hidden == 0));
            view.setViewVisibility(R.id.widget_table_head, showHeading ? View.VISIBLE : View.GONE);
            for (int id : new int[]{R.id.widget_col_time, R.id.widget_col_subject, R.id.widget_col_room}) {
                view.setTextColor(id, colors.muted());
            }
            view.setTextViewText(R.id.widget_col_time, context.getString(R.string.widget_column_time));
            view.setTextViewText(R.id.widget_col_subject, context.getString(R.string.widget_column_subject));
            view.setTextViewText(R.id.widget_col_room, context.getString(R.string.widget_column_room));
        }
        // Reapply clears the old collection first, including after sign-out or a profile change.
        view.removeAllViews(R.id.widget_rows);
        for (int index = 0; index < shown; index++) {
            view.addView(R.id.widget_rows, todayRow(context, colors, night, wide, multiLine, lessons.get(index)));
        }
        view.setViewVisibility(R.id.widget_more, hidden == 0 ? View.GONE : View.VISIBLE);
        view.setTextColor(R.id.widget_more, colors.title());
        view.setTextViewText(R.id.widget_more, hidden == 0 ? "" : context.getString(R.string.widget_more, hidden));
        return view;
    }

    private static void fitShortHost(Context context, RemoteViews view, int heightDp, int paddingDp) {
        // Keep the card style; tighten only vertical padding on one-row launchers.
        int horizontal = dp(context, paddingDp);
        int vertical = dp(context, heightDp < SHORT_LINE_HEIGHT ? 2 : heightDp < MIN_WIDGET_HEIGHT ? 5 : paddingDp);
        view.setViewPadding(R.id.widget_container, horizontal, vertical, horizontal, vertical);
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    static int visibleRows(boolean wide, int heightDp, float fontScale) {
        int height = Math.max(MIN_WIDGET_HEIGHT, heightDp);
        if (height < 160) {
            if (fontScale >= 1.75f || height < 120) return 1;
            if (fontScale >= 1.30f) return wide && height >= 135 ? 2 : 1;
            return wide && height >= STANDARD_TODAY_HEIGHT ? 3 : 2;
        }
        // Budget for padding, header/columns and overflow, then the tallest allowed row.
        int rowDp = Math.round((wide ? 42 : 58) * Math.max(1f, fontScale));
        int fitted = (height - 60) / rowDp;
        int baseline = fontScale >= 1.75f ? 1 : fontScale >= 1.30f || !wide ? 2 : 3;
        return Math.min(WidgetSchedule.TODAY_LIMIT, Math.max(baseline, fitted));
    }

    private static RemoteViews todayRow(Context context, Colors colors, boolean night, boolean wide,
                                        boolean multiLine, WidgetSchedule.Card lesson) {
        RemoteViews row = new RemoteViews(context.getPackageName(),
                wide ? R.layout.widget_today_row_wide : R.layout.widget_today_row_compact);
        String label = room(lesson);
        row.setTextViewText(R.id.widget_row_time, minute(lesson.minute()));
        row.setTextViewText(R.id.widget_row_subject, lesson.subject());
        row.setInt(R.id.widget_row_subject, "setMaxLines", multiLine ? 2 : 1);
        row.setTextViewText(R.id.widget_row_room, label);
        row.setViewVisibility(R.id.widget_row_room, label.isEmpty() ? View.GONE : View.VISIBLE);
        row.setTextColor(R.id.widget_row_time, colors.onPill());
        row.setTextColor(R.id.widget_row_subject, colors.rowInk());
        row.setTextColor(R.id.widget_row_room, colors.onPill());
        paint(row, R.id.widget_row_band, colors.row(), night ? R.drawable.widget_row_night : R.drawable.widget_row_day);
        int badge = night ? R.drawable.widget_time_night : R.drawable.widget_time_day;
        paint(row, R.id.widget_row_time, colors.pill(), badge);
        paint(row, R.id.widget_row_room, colors.pill(), badge);
        return row;
    }

    static boolean wide(int widthDp) { return widthDp >= WIDE_MIN_WIDTH; }

    static boolean night(int appTheme, boolean systemNight) { return appTheme == 2 || (appTheme == 0 && systemNight); }

    private static RemoteViews card(Context context, Colors colors, boolean night, PendingIntent open,
                                    int layout, int title) {
        RemoteViews view = cardChrome(context, colors.title(), open, layout, title);
        paint(view, R.id.widget_container, colors.card(),
                night ? R.drawable.widget_schedule_night : R.drawable.widget_schedule_day);
        return view;
    }

    private static RemoteViews cardChrome(Context context, int accent, PendingIntent open, int layout, int title) {
        RemoteViews view = new RemoteViews(context.getPackageName(), layout);
        view.setOnClickPendingIntent(R.id.widget_container, open);
        view.setTextViewText(R.id.widget_title, context.getString(title));
        view.setTextColor(R.id.widget_title, accent);
        view.setInt(R.id.widget_icon, "setColorFilter", accent);
        view.setInt(R.id.widget_open_icon, "setColorFilter", accent);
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
    private static String room(WidgetSchedule.Card lesson) { return shortRoom(lesson.room()); }

    static String shortRoom(String raw) {
        String label = raw == null ? "" : raw.trim();
        Matcher match = NUMBERED_ROOM.matcher(label);
        if (!match.find()) return label;
        // A leading building-only label (e.g. «№ 2 оқу ғимараты») has no room.
        // Parenthesized building details after a real room are not part of its badge.
        if (match.group(2) == null && BUILDING_ONLY.matcher(label.substring(match.end())).find()) return label;
        return match.group(1) + (match.group(2) == null ? "" : match.group(2));
    }
}
