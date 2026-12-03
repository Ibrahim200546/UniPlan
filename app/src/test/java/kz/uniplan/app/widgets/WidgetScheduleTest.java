package kz.uniplan.app.widgets;

import static org.junit.Assert.*;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import kz.uniplan.app.data.local.entity.LessonEntity;
import kz.uniplan.app.data.local.entity.SubjectEntity;

public class WidgetScheduleTest {
    private static final String OWNER = "active", OTHER = "other";
    private static final ZoneId ZONE = ZoneId.of("Asia/Almaty");
    private static final ZonedDateTime MONDAY = ZonedDateTime.of(2026, 12, 7, 9, 0, 0, 0, ZONE);

    @Test public void nextIsStrictlyFutureAndTodayStartsFromFirstSlot() {
        WidgetSchedule.Snapshot snapshot = WidgetSchedule.select(OWNER,
                Arrays.asList(lesson(3, OWNER, 1, 1, 600), lesson(1, OWNER, 1, 1, 480),
                        lesson(2, OWNER, 1, 1, 540)),
                Collections.singletonList(subject(1, OWNER, "3D")), MONDAY);
        assertEquals(600, snapshot.next().minute());
        assertEquals("315", snapshot.next().room());
        assertEquals(480, snapshot.today().get(0).minute());
        assertEquals(540, snapshot.today().get(1).minute());
        assertEquals(MONDAY.plusHours(1).toInstant().toEpochMilli(), snapshot.refreshAt());
    }

    @Test public void nextCrossesWeekendAndTodayIsEmpty() {
        WidgetSchedule.Snapshot snapshot = WidgetSchedule.select(OWNER,
                Collections.singletonList(lesson(1, OWNER, 1, 1, 540)),
                Collections.singletonList(subject(1, OWNER, "3D")), MONDAY.plusDays(6));
        assertEquals(MONDAY.plusWeeks(1).toInstant().toEpochMilli(), snapshot.next().nextStart());
        assertTrue(snapshot.today().isEmpty());
        assertEquals(MONDAY.plusWeeks(1).withHour(0).toInstant().toEpochMilli(), snapshot.refreshAt());
    }

    @Test public void noForeignSubjectsOrLessonsEvenWithMatchingIds() {
        WidgetSchedule.Snapshot snapshot = WidgetSchedule.select(OWNER,
                Arrays.asList(lesson(1, OTHER, 1, 1, 550), lesson(2, OWNER, 2, 1, 560),
                        lesson(3, OWNER, 1, 1, 570)),
                Arrays.asList(subject(1, OWNER, "Course"), subject(1, OTHER, "Private"),
                        subject(2, OTHER, "Private 2")), MONDAY);
        assertEquals(1, snapshot.today().size());
        assertEquals(570, snapshot.next().minute());
        assertEquals("Course", snapshot.next().subject());
    }

    @Test public void capsRowsAndReportsRemainingCount() {
        WidgetSchedule.Snapshot snapshot = WidgetSchedule.select(OWNER,
                Arrays.asList(lesson(5, OWNER, 1, 1, 900), lesson(3, OWNER, 1, 1, 700),
                        lesson(1, OWNER, 1, 1, 500), lesson(4, OWNER, 1, 1, 800),
                        lesson(2, OWNER, 1, 1, 600)),
                Collections.singletonList(subject(1, OWNER, "Course")), MONDAY);
        assertEquals(3, snapshot.today().size());
        assertEquals(2, snapshot.remaining());
        assertEquals(700, snapshot.today().get(2).minute());
    }

    @Test public void skipsInvalidClockAndHandlesEmptySchedule() {
        WidgetSchedule.Snapshot snapshot = WidgetSchedule.select(OWNER,
                Arrays.asList(lesson(1, OWNER, 1, 8, 600), lesson(2, OWNER, 1, 1, 1440)),
                Collections.singletonList(subject(1, OWNER, "Course")), MONDAY);
        assertNull(snapshot.next());
        assertEquals(0, snapshot.remaining());
        assertTrue(snapshot.today().isEmpty());
    }

    private static LessonEntity lesson(long id, String uid, long subject, int day, int minutes) {
        LessonEntity lesson = new LessonEntity();
        lesson.id = id;
        lesson.ownerUid = uid;
        lesson.subjectId = subject;
        lesson.dayOfWeek = day;
        lesson.startMinute = minutes;
        lesson.room = "315";
        return lesson;
    }

    private static SubjectEntity subject(long id, String uid, String name) {
        SubjectEntity entity = new SubjectEntity();
        entity.id = id;
        entity.ownerUid = uid;
        entity.name = name;
        return entity;
    }
}
