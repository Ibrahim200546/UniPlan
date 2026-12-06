package kz.uniplan.app.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.time.Instant;
import java.util.List;
import kz.uniplan.app.R;
import kz.uniplan.app.data.exams.ExamStore;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.util.AppearancePalette;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = 28, qualifiers = "ru-rRU")
public class ExamCountdownWidgetTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private final Instant now = Instant.parse("2026-12-15T04:00:00Z");

    @Test public void selectsNextImportedExamFromOnlyTheCurrentAccount() {
        ExamSchedule.Exam past = exam(now.minusSeconds(60), "Past");
        ExamSchedule.Exam soon = exam(now.plusSeconds(60), "JavaScript");
        ExamSchedule.Exam later = exam(now.plusSeconds(3_601), "1C");
        ExamStore first = new ExamStore(context, "widget_account_a");
        first.write(List.of(later, past, soon));
        new ExamStore(context, "widget_account_b").write(List.of(exam(now.plusSeconds(1), "Not yours")));
        assertEquals(soon, ExamSchedule.next(first.read(), now));
        assertEquals(later, ExamSchedule.next(first.read(), soon.start()));
        assertTrue(new ExamStore(context, "widget_account_c").read().isEmpty());
    }

    @Test public void nearExamUsesLiveCountdownAndSignOutDoesNotKeepContent() {
        long elapsed = SystemClock.elapsedRealtime();
        View active = render(exam(now.plusSeconds(3_650), "JavaScript"), 0, elapsed);
        Chronometer clock = active.findViewById(R.id.widget_exam_clock);
        assertEquals(elapsed + 3_650_000, clock.getBase());
        assertEquals(View.VISIBLE, clock.getVisibility());
        assertTrue(clock.isCountDown());
        assertEquals("JavaScript", text(active, R.id.widget_exam_subject));
        assertTrue(text(active, R.id.widget_exam_date).endsWith("10:00 · 315"));
        View cleared = render(null, R.string.widget_sign_in, elapsed);
        assertEquals(context.getString(R.string.widget_sign_in), text(cleared, R.id.widget_exam_subject));
        assertEquals(View.GONE, cleared.findViewById(R.id.widget_exam_clock).getVisibility());
        assertEquals(View.GONE, cleared.findViewById(R.id.widget_exam_date).getVisibility());
    }

    @Test public void distantExamUsesDaysAndHoursThenRefreshesAtTheRightBoundary() {
        Instant start = now.plusSeconds(2 * 86_400L + 3 * 3_600L + 600L);
        View view = render(exam(start, "1C"), 0, SystemClock.elapsedRealtime());
        assertEquals(context.getString(R.string.widget_exam_days, 2L, 3L), text(view, R.id.widget_exam_remaining));
        assertEquals(View.GONE, view.findViewById(R.id.widget_exam_clock).getVisibility());
        assertEquals(now.plusMillis(600_001), ExamWidgetUpdates.refreshAt(now, start));
        assertEquals(now.plusSeconds(60), ExamWidgetUpdates.refreshAt(now, now.plusSeconds(60)));
    }

    @Test public void secondWidgetRendersFourAccessibleRingsWithTheSubjectBeneath() {
        View view = renderRings(exam(now.plusSeconds(86_400 + 2 * 3600 + 3 * 60 + 4),
                "Ақпараттық технологиядағы нейрондық желілер"), 0, now, false);
        int[] ids = {R.id.widget_ring_days, R.id.widget_ring_hours, R.id.widget_ring_minutes, R.id.widget_ring_seconds};
        int[] labels = {R.string.exam_days, R.string.exam_hours, R.string.exam_minutes, R.string.exam_seconds};
        for (int i = 0; i < ids.length; i++) {
            ImageView face = view.findViewById(ids[i]);
            assertTrue(face.getDrawable() != null);
            assertEquals(context.getString(R.string.exam_count_unit, context.getString(labels[i]), "0"+(i+1)),
                    face.getContentDescription().toString());
        }
        assertEquals("Ақпараттық технологиядағы нейрондық желілер", text(view, R.id.widget_exam_subject));
        assertNull(view.findViewById(R.id.widget_exam_clock));
    }

    @Test public void circularWidgetShowsASnapshotAndClearsExpiredOrSignedOutContent() {
        ExamSchedule.Exam first = exam(now.plusSeconds(65), "3D Max");
        ExamSchedule.Exam second = exam(now.plusSeconds(3600), "JavaScript");
        View active = renderRings(first, 0, now, true);
        assertEquals(View.VISIBLE, active.findViewById(R.id.widget_exam_rings).getVisibility());
        assertNull(active.findViewById(R.id.widget_exam_clock));
        assertEquals(context.getString(R.string.exam_count_unit, context.getString(R.string.exam_seconds), "05"),
                active.findViewById(R.id.widget_ring_seconds).getContentDescription());
        assertEquals(now.plusSeconds(6), ExamWidgetUpdates.refreshRingsAt(now, first.start()));
        assertEquals(now.plusSeconds(1), ExamWidgetUpdates.refreshRingsAt(now, now.plusSeconds(60)));
        assertEquals(now.plusSeconds(12), ExamWidgetUpdates.refreshRingsAt(now, now.plusSeconds(12)));

        View expired = renderRings(first, R.string.widget_exam_empty, first.start(), true);
        assertEquals(View.GONE, expired.findViewById(R.id.widget_exam_rings).getVisibility());
        assertEquals(View.GONE, expired.findViewById(R.id.widget_exam_date).getVisibility());
        assertNull(expired.findViewById(R.id.widget_exam_clock));
        View rolled = renderRings(ExamSchedule.next(List.of(first, second), first.start()), 0, first.start(), true);
        assertEquals("JavaScript", text(rolled, R.id.widget_exam_subject));

        View empty = renderRings(null, R.string.widget_sign_in, now, true);
        assertEquals(View.GONE, empty.findViewById(R.id.widget_exam_rings).getVisibility());
        assertEquals(context.getString(R.string.widget_sign_in), text(empty, R.id.widget_exam_subject));
    }

    @Test public void circularWidgetDarkThemeStillUsesALightTranslucentCard() {
        View dark = renderRings(exam(now.plusSeconds(65), "3D Max"), 0, now, true);
        View container = dark.findViewById(R.id.widget_container);
        GradientDrawable surface = (GradientDrawable) container.getBackground();
        assertEquals(0xf0edf7f3, surface.getColor().getDefaultColor());
    }

    @Test @Config(sdk = 34, qualifiers = "ru-rRU")
    public void newerLauncherHasLightTintAndFitsFourRingsAtMinimumWidth() {
        View root = renderRings(exam(now.plusSeconds(65), "3D Max"), 0, now, true);
        View container = root.findViewById(R.id.widget_container);
        int tint = container.getBackgroundTintList().getDefaultColor();
        assertTrue("Dark mode must not tint the background black", android.graphics.Color.red(tint) > 185);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(164 * density);
        int height = Math.round(100 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        int[] rings = {R.id.widget_ring_days, R.id.widget_ring_hours,
                R.id.widget_ring_minutes, R.id.widget_ring_seconds};
        for (int id : rings) {
            View face = root.findViewById(id);
            assertEquals(Math.round(36 * density), face.getWidth());
            assertTrue(face.getLeft() >= 0);
            assertTrue(face.getRight() <= ((View) face.getParent()).getWidth());
        }
    }

    private View renderRings(ExamSchedule.Exam exam, int status, Instant at, boolean night) {
        PendingIntent open = PendingIntent.getActivity(context, 13, new Intent("exam.test"), PendingIntent.FLAG_IMMUTABLE);
        return ScheduleWidgetViews.examRings(context, AppearancePalette.defaults(night), open,
                exam, status, at).apply(context, new FrameLayout(context));
    }

    private View render(ExamSchedule.Exam exam, int status, long elapsed) {
        Bundle bounds = new Bundle();
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 164);
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 80);
        PendingIntent open = PendingIntent.getActivity(context, 13, new Intent("exam.test"),
                PendingIntent.FLAG_IMMUTABLE);
        return ScheduleWidgetViews.examForOptions(context, AppearancePalette.defaults(false), false, open,
                exam, status, now, elapsed, bounds).apply(context, new FrameLayout(context));
    }

    private static ExamSchedule.Exam exam(Instant start, String title) {
        return new ExamSchedule.Exam(start, title, "315 (№ 2 оқу ғимараты)");
    }

    private static String text(View view, int id) {
        return ((TextView) view.findViewById(id)).getText().toString();
    }
}
