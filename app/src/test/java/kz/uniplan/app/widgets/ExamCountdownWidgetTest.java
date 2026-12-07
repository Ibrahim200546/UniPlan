package kz.uniplan.app.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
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
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.util.concurrent.TimeUnit;
import java.time.Instant;
import java.util.List;
import kz.uniplan.app.R;
import kz.uniplan.app.data.exams.ExamStore;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.util.AppearancePalette;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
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

    @Test public void circularWidgetPublishesNativeClockForDistantExamWithSubjectBelow() {
        Instant start = now.plusSeconds(86_400 + 2 * 3600 + 3 * 60 + 4);
        long elapsed = SystemClock.elapsedRealtime();
        View view = renderRings(exam(start, "Ақпараттық технологиядағы нейрондық желілер"),
                0, now, false, elapsed);
        Chronometer clock = view.findViewById(R.id.widget_exam_ring_clock);
        assertTrue(clock.isCountDown());
        assertEquals(View.VISIBLE, view.findViewById(R.id.widget_exam_rings).getVisibility());
        assertEquals(elapsed + 93_784_999, clock.getBase());
        assertEquals("26:03:04", clock.getText().toString());
        assertEquals("Ақпараттық технологиядағы нейрондық желілер", text(view, R.id.widget_exam_subject));
    }

    @Test public void circularDigitTicksInLauncherViewWithoutAWidgetRefresh() {
        // Mount the exact RemoteViews layout on a host Activity and advance its main looper.
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            View widget = renderRings(exam(now.plusSeconds(65), "3D Max"), 0, now, false);
            activity.setContentView(widget);
            host.visible();
            // Robolectric does not deliver the launcher's window-visibility transition.
            // Deliver that lifecycle event; do not start or directly tick the clock in the test.
            widget.dispatchWindowVisibilityChanged(View.VISIBLE);
            Chronometer clock = widget.findViewById(R.id.widget_exam_ring_clock);
            assertTrue(clock.isShown());
            assertEquals("01:05", clock.getText().toString());
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
            assertEquals("01:03", clock.getText().toString());
        }
    }

    @Test public void bothDisplayTheSameRemainingWholeSecondAtAnyPhase() {
        Instant start = now.plusSeconds(65);
        for (long millis : new long[]{0, 1, 498, 999, 1_000, 64_999}) {
            Instant sample = now.plusMillis(millis);
            ExamSchedule.Remaining inApp = ExamSchedule.Remaining.until(sample, start);
            long expected = inApp.minutes() * 60L + inApp.seconds();
            long elapsed = 7000 + millis;
            assertEquals(expected, (ScheduleWidgetViews.roundedChronometerBase(sample, start, elapsed)
                    - elapsed) / 1_000);
        }
    }

    @Test public void circularWidgetClearsExpiredAndSignedOutContentAtRefresh() {
        ExamSchedule.Exam first = exam(now.plusSeconds(65), "3D Max");
        ExamSchedule.Exam second = exam(now.plusSeconds(3600), "JavaScript");
        View expired = renderRings(first, R.string.widget_exam_empty, first.start(), true);
        assertEquals(View.GONE, expired.findViewById(R.id.widget_exam_rings).getVisibility());
        assertEquals(View.GONE, expired.findViewById(R.id.widget_exam_date).getVisibility());
        assertFalse(expired.findViewById(R.id.widget_exam_ring_clock).isShown());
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
    public void newerLauncherHasLightTintAndFitsTheLiveRingAtMinimumSize() {
        View root = renderRings(exam(now.plusSeconds(65), "Ақпараттық технологиядағы нейрондық желілер"), 0, now, true);
        View container = root.findViewById(R.id.widget_container);
        int tint = container.getBackgroundTintList().getDefaultColor();
        assertTrue("Dark mode must not tint the background black", android.graphics.Color.red(tint) > 185);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(164 * density);
        int height = Math.round(146 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        View face = root.findViewById(R.id.widget_exam_rings);
        View clock = root.findViewById(R.id.widget_exam_ring_clock);
        View subject = root.findViewById(R.id.widget_exam_subject);
        View date = root.findViewById(R.id.widget_exam_date);
        assertEquals(Math.round(68 * density), face.getWidth());
        assertEquals(face.getWidth(), face.getHeight());
        assertTrue(clock.getRight() <= face.getWidth());
        assertTrue(subject.getTop() >= face.getBottom());
        assertTrue(date.getBottom() <= container.getHeight());
    }

    private View renderRings(ExamSchedule.Exam exam, int status, Instant at, boolean night) {
        return renderRings(exam, status, at, night, SystemClock.elapsedRealtime());
    }

    private View renderRings(ExamSchedule.Exam exam, int status, Instant at, boolean night, long elapsed) {
        PendingIntent open = PendingIntent.getActivity(context, 13, new Intent("exam.test"), PendingIntent.FLAG_IMMUTABLE);
        return ScheduleWidgetViews.examRings(context, AppearancePalette.defaults(night), open,
                exam, status, at, elapsed).apply(context, new FrameLayout(context));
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
