package kz.uniplan.app.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import kz.uniplan.app.R;
import kz.uniplan.app.util.AppearancePalette;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = 28, qualifiers = "ru-rRU")
public class ScheduleWidgetViewsTest {
    private final Context context = russian();
    private final AppearancePalette palette = AppearancePalette.defaults(false);

    @Test public void nextShowsSubjectTimeRoomAndKeepsItsScheduleClick() {
        RemoteViews views = ScheduleWidgetViews.next(context, palette, false, open(), snapshot(), 0);
        View widget = views.apply(context, new FrameLayout(context));
        assertEquals("JavaScript", text(widget, R.id.widget_primary));
        assertEquals("08:30", text(widget, R.id.widget_time));
        assertEquals("315", text(widget, R.id.widget_room));
        assertTrue(widget.hasOnClickListeners());
        measure(widget, 164, 120);
        assertTrue(widget.findViewById(R.id.widget_next_meta).getBottom() <= widget.getHeight());
    }

    @Test public void compactTableShowsRoomUnderSubjectAndCountsHiddenLessons() {
        RemoteViews views = ScheduleWidgetViews.today(context, palette, false, open(), snapshot(), 0, false);
        View table = views.apply(context, new FrameLayout(context));
        assertEquals("08:30", text(table, R.id.widget_slot_1));
        assertEquals("JavaScript", text(table, R.id.widget_row_1));
        assertEquals("315", text(table, R.id.widget_room_1));
        assertEquals(View.GONE, table.findViewById(R.id.widget_band_3).getVisibility());
        assertEquals("Ещё 3", text(table, R.id.widget_more));
        measure(table, 220, 135);
        View subject = table.findViewById(R.id.widget_row_1), room = table.findViewById(R.id.widget_room_1);
        assertTrue(room.getTop() >= subject.getBottom());
        assertTrue(table.findViewById(R.id.widget_more).getBottom() <= table.getHeight());
    }

    @Test public void wideTableShowsThreeColumnsAndClearsOldRowsOnSignOut() {
        RemoteViews views = ScheduleWidgetViews.today(context, palette, false, open(), snapshot(), 0, true);
        View table = views.apply(context, new FrameLayout(context));
        assertEquals("Время", text(table, R.id.widget_col_time));
        assertEquals("Предмет", text(table, R.id.widget_col_subject));
        assertEquals("Ауд.", text(table, R.id.widget_col_room));
        assertEquals(View.VISIBLE, table.findViewById(R.id.widget_band_3).getVisibility());
        assertEquals("Ещё 2", text(table, R.id.widget_more));
        measure(table, 252, 135);
        assertTrue(table.findViewById(R.id.widget_slot_1).getRight() <= table.findViewById(R.id.widget_row_1).getLeft());
        assertTrue(table.findViewById(R.id.widget_row_1).getRight() <= table.findViewById(R.id.widget_room_1).getLeft());
        ScheduleWidgetViews.today(context, palette, false, open(), null, R.string.widget_sign_in, true)
                .reapply(context, table);
        assertEquals("Войдите в UniPlan", text(table, R.id.widget_empty_state));
        assertEquals(View.GONE, table.findViewById(R.id.widget_table_head).getVisibility());
        assertEquals(View.GONE, table.findViewById(R.id.widget_band_1).getVisibility());
        assertEquals("", text(table, R.id.widget_row_1));
        assertEquals("", text(table, R.id.widget_room_1));
    }

    @Test public void appearanceAndResponsiveBreakpointsKeepTextLegible() {
        assertFalse(ScheduleWidgetViews.wide(249));
        assertTrue(ScheduleWidgetViews.wide(250));
        assertFalse(ScheduleWidgetViews.night(1, true));
        assertTrue(ScheduleWidgetViews.night(2, false));
        assertTrue(ScheduleWidgetViews.night(0, true));
        for (boolean night : new boolean[]{false, true}) {
            for (boolean custom : new boolean[]{false, true}) {
                AppearancePalette selected = custom
                        ? new AppearancePalette(0xff222222, 0xff808080, 0xff888888, 24)
                        : AppearancePalette.defaults(night);
                ScheduleWidgetViews.Colors colors = ScheduleWidgetViews.Colors.from(selected, custom, night);
                assertTrue(AppearancePalette.contrast(colors.ink(), colors.card()) >= 4.5);
                assertTrue(AppearancePalette.contrast(colors.title(), colors.card()) >= 4.5);
                assertTrue(AppearancePalette.contrast(colors.muted(), colors.card()) >= 4.5);
                assertTrue(AppearancePalette.contrast(colors.onPill(), colors.pill()) >= 4.5);
                assertTrue(AppearancePalette.contrast(colors.rowInk(), colors.row()) >= 4.5);
                assertTrue(AppearancePalette.contrast(colors.rowMuted(), colors.row()) >= 4.5);
            }
        }
    }

    private static Context russian() {
        Context app = ApplicationProvider.getApplicationContext();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.setLocale(Locale.forLanguageTag("ru"));
        return app.createConfigurationContext(config);
    }

    private PendingIntent open() {
        return PendingIntent.getActivity(context, 44,
                new Intent(Intent.ACTION_VIEW).setPackage(context.getPackageName()),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private static WidgetSchedule.Snapshot snapshot() {
        WidgetSchedule.Card first = new WidgetSchedule.Card("JavaScript", 510, "315",
                Instant.parse("2026-12-04T03:30:00Z").toEpochMilli());
        return new WidgetSchedule.Snapshot(first, List.of(first,
                new WidgetSchedule.Card("3D Max", 600, "№ 1 оқу ғимараты", 0),
                new WidgetSchedule.Card("1C", 720, "", 0)), 2, 0);
    }

    private static String text(View parent, int id) { return ((TextView) parent.findViewById(id)).getText().toString(); }

    private void measure(View view, int widthDp, int heightDp) {
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(widthDp * density), height = Math.round(heightDp * density);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
