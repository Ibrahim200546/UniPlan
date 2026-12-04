package kz.uniplan.app.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.time.Instant;
import java.util.ArrayList;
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

    @Test public void nextShowsRoomBadgeAndPaintsOnlyItsContent() {
        RemoteViews views = ScheduleWidgetViews.next(context, palette, false, open(), snapshot(), 0);
        View widget = views.apply(context, new FrameLayout(context));
        assertEquals("JavaScript", text(widget, R.id.widget_primary));
        assertEquals("08:30", text(widget, R.id.widget_time));
        assertEquals("315Б", text(widget, R.id.widget_room));
        assertTrue(widget.findViewById(R.id.widget_room).getBackground() != null);
        assertTrue(widget.findViewById(R.id.widget_container).hasOnClickListeners());
        measure(widget, 164, 225);
        View inner = widget.findViewById(R.id.widget_container);
        assertTrue(widget.getBackground() == null);
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, inner.getLayoutParams().height);
        assertTrue(inner.getHeight() < widget.getHeight());
        assertTrue(widget.findViewById(R.id.widget_next_meta).getBottom() <= inner.getHeight());
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void shortLauncherReservationKeepsNextAndTodayUsable() {
        for (int height : new int[]{80, 96}) {
            Bundle options = new Bundle();
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 164);
            View next = ScheduleWidgetViews.nextForOptions(context, palette, false, open(), snapshot(), 0, options)
                    .apply(context, new FrameLayout(context));
            measure(next, 164, height);
            assertEquals(1, ((TextView) next.findViewById(R.id.widget_primary)).getMaxLines());
            assertEquals("08:30", text(next, R.id.widget_time));
            assertEquals("315Б", text(next, R.id.widget_room));
            assertTextFits(next, R.id.widget_primary);
            assertTextFits(next, R.id.widget_time);
            assertTextFits(next, R.id.widget_room);
            assertTrue(next.findViewById(R.id.widget_next_meta).getBottom()
                    + next.findViewById(R.id.widget_container).getPaddingBottom() <= next.getHeight());

            for (int width : new int[]{220, 272}) {
                options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
                View today = ScheduleWidgetViews.todayForOptions(context, palette, false, open(), snapshot(), 0, options)
                        .apply(context, new FrameLayout(context));
                measure(today, width, height);
                assertEquals(1, rows(today).getChildCount());
                assertEquals("08:30", text(rows(today).getChildAt(0), R.id.widget_row_time));
                assertEquals("315Б", text(rows(today).getChildAt(0), R.id.widget_row_room));
                assertEquals("Ещё 4", text(today, R.id.widget_more));
                assertTextFits(rows(today).getChildAt(0), R.id.widget_row_time);
                assertTextFits(rows(today).getChildAt(0), R.id.widget_row_room);
                assertTextFits(today, R.id.widget_more);
                assertTrue(today.findViewById(R.id.widget_more).getBottom()
                        + today.findViewById(R.id.widget_container).getPaddingBottom() <= today.getHeight());
            }
        }
    }

    private static void assertTextFits(View root, int id) {
        TextView label = root.findViewById(id);
        assertTrue(label.getLayout() != null);
        int needed = label.getLayout().getHeight() + label.getCompoundPaddingTop() + label.getCompoundPaddingBottom();
        assertTrue(label.getResources().getResourceEntryName(id) + " in host " + root.getWidth() + "×"
                + root.getHeight() + " takes " + label.getHeight() + "px, needs " + needed + "px",
                needed <= label.getHeight());
    }

    @Test public void compactTableShowsRoomUnderSubjectAndCountsHiddenLessons() {
        RemoteViews views = ScheduleWidgetViews.today(context, palette, false, open(), snapshot(), 0, false, 135);
        View table = views.apply(context, new FrameLayout(context));
        View first = rows(table).getChildAt(0);
        assertEquals("08:30", text(first, R.id.widget_row_time));
        assertEquals("JavaScript", text(first, R.id.widget_row_subject));
        assertEquals("315Б", text(first, R.id.widget_row_room));
        assertEquals(2, rows(table).getChildCount());
        assertEquals("Ещё 3", text(table, R.id.widget_more));
        measure(table, 220, 135);
        View subject = first.findViewById(R.id.widget_row_subject), room = first.findViewById(R.id.widget_row_room);
        assertTrue(room.getTop() >= subject.getBottom());
        assertTrue(table.findViewById(R.id.widget_more).getBottom() <= table.getHeight());
    }

    @Test public void wideTableUsesMoreHeightAndClearsRowsOnSignOut() {
        List<WidgetSchedule.Card> lessons = new ArrayList<>(snapshot().today());
        String longTitle = "Java тілінде мобильді қосымшаларды құру";
        lessons.add(new WidgetSchedule.Card(longTitle, 740, "323 (Электроника)", 0));
        lessons.add(new WidgetSchedule.Card("3D", 790, "321", 0));
        lessons.add(new WidgetSchedule.Card("English", 840, "Кабинет Хуавей", 0));
        WidgetSchedule.Snapshot roomy = new WidgetSchedule.Snapshot(snapshot().next(), lessons, 0, 0);
        View table = ScheduleWidgetViews.today(context, palette, false, open(), roomy, 0, true, 380)
                .apply(context, new FrameLayout(context));
        assertEquals("Время", text(table, R.id.widget_col_time));
        assertEquals("Предмет", text(table, R.id.widget_col_subject));
        assertEquals("Ауд.", text(table, R.id.widget_col_room));
        assertEquals(6, rows(table).getChildCount());
        assertEquals(View.GONE, table.findViewById(R.id.widget_more).getVisibility());
        View longRow = rows(table).getChildAt(3);
        assertEquals(longTitle, text(longRow, R.id.widget_row_subject));
        assertEquals(2, ((TextView) longRow.findViewById(R.id.widget_row_subject)).getMaxLines());
        assertEquals("323", text(longRow, R.id.widget_row_room));
        assertEquals("Кабинет Хуавей", text(rows(table).getChildAt(5), R.id.widget_row_room));
        measure(table, 320, 380);
        assertTrue(table.getBackground() == null);
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT,
                table.findViewById(R.id.widget_container).getLayoutParams().height);
        ScheduleWidgetViews.today(context, palette, false, open(), null, R.string.widget_sign_in, true, 380)
                .reapply(context, table);
        assertEquals("Войдите в UniPlan", text(table, R.id.widget_empty_state));
        assertEquals(View.GONE, table.findViewById(R.id.widget_table_head).getVisibility());
        assertEquals(0, rows(table).getChildCount());
    }

    @Test public void shortRoomNeverChangesAnUnnumberedOrBuildingOnlyLabel() {
        assertEquals("323", ScheduleWidgetViews.shortRoom("323 (Электроника және радиоэлектроника зертханасы)"));
        assertEquals("320", ScheduleWidgetViews.shortRoom("320 (№ 2 оқу ғимараты)"));
        assertEquals("301а", ScheduleWidgetViews.shortRoom("301 а (№ 1 оқу ғимараты)"));
        assertEquals("315Б", ScheduleWidgetViews.shortRoom("ауд. 315Б, корпус 2"));
        assertEquals("315Б", ScheduleWidgetViews.shortRoom("315Б (корпус 2)"));
        assertEquals("315", ScheduleWidgetViews.shortRoom("315 (корпус 2)"));
        assertEquals("2 корпус", ScheduleWidgetViews.shortRoom("2 корпус"));
        assertEquals("323/1", ScheduleWidgetViews.shortRoom("323/1, корпус 2"));
        assertEquals("№ 2 оқу ғимараты", ScheduleWidgetViews.shortRoom("№ 2 оқу ғимараты"));
        assertEquals("Кабинет Хуавей", ScheduleWidgetViews.shortRoom("Кабинет Хуавей"));
        assertEquals("", ScheduleWidgetViews.shortRoom(null));
        assertEquals(1, ScheduleWidgetViews.visibleRows(false, 110, 1f));
        assertEquals(3, ScheduleWidgetViews.visibleRows(true, 135, 1f));
        assertTrue(ScheduleWidgetViews.visibleRows(true, 380, 1f) > 3);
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
        WidgetSchedule.Card first = new WidgetSchedule.Card("JavaScript", 510, "315Б (корпус 2)",
                Instant.parse("2026-12-04T03:30:00Z").toEpochMilli());
        return new WidgetSchedule.Snapshot(first, List.of(first,
                new WidgetSchedule.Card("3D Max", 600, "№ 1 оқу ғимараты", 0),
                new WidgetSchedule.Card("1C", 720, "", 0)), 2, 0);
    }

    private static LinearLayout rows(View parent) { return parent.findViewById(R.id.widget_rows); }

    private static String text(View parent, int id) { return ((TextView) parent.findViewById(id)).getText().toString(); }

    private void measure(View view, int widthDp, int heightDp) {
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(widthDp * density), height = Math.round(heightDp * density);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
