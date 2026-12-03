package kz.uniplan.app.domain;

import static org.junit.Assert.*;
import java.time.Instant;
import java.time.ZoneId;
import kz.uniplan.app.domain.schedule.FirstLessonAlarmPlan;
import org.junit.Test;

public final class FirstLessonAlarmPlanTest {
    @Test public void thresholdsAreInclusive() {
        assertEquals(30, FirstLessonAlarmPlan.leadMinutes(0));
        assertEquals(30, FirstLessonAlarmPlan.leadMinutes(4.999));
        assertEquals(60, FirstLessonAlarmPlan.leadMinutes(5));
        assertEquals(60, FirstLessonAlarmPlan.leadMinutes(9.999));
        assertEquals(120, FirstLessonAlarmPlan.leadMinutes(10));
        assertEquals(120, FirstLessonAlarmPlan.leadMinutes(23.2));
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsNonFiniteDistance() {
        FirstLessonAlarmPlan.leadMinutes(Double.NaN);
    }
    @Test public void distanceIsGreatCircleIncludingAntimeridian() {
        assertEquals(0, FirstLessonAlarmPlan.distanceKm(45, 78, 45, 78), 0.00001);
        assertEquals(22.239, FirstLessonAlarmPlan.distanceKm(0, 179.9, 0, -179.9), 0.01);
        assertEquals(111.195, FirstLessonAlarmPlan.distanceKm(0, 0, 1, 0), 0.01);
        assertFalse(FirstLessonAlarmPlan.validCoordinate(-91, 1));
    }
    @Test public void nextFirstClassSkipsDaysAndAlreadyStartedFirstClass() {
        ZoneId zone = ZoneId.of("Asia/Almaty");
        int[] classes = {8*60+30, -1, 9*60, -1, -1, -1, -1};
        // Monday 08:00 local.
        assertEquals(Instant.parse("2026-12-07T03:30:00Z").toEpochMilli(),
                FirstLessonAlarmPlan.firstStart(classes, Instant.parse("2026-12-07T03:00:00Z").toEpochMilli(), zone));
        // Exactly at Monday's first class means the next candidate is Wednesday.
        assertEquals(Instant.parse("2026-12-09T04:00:00Z").toEpochMilli(),
                FirstLessonAlarmPlan.firstStart(classes, Instant.parse("2026-12-07T03:30:00Z").toEpochMilli(), zone));
        assertEquals(-1, FirstLessonAlarmPlan.firstStart(new int[]{-1,-1,-1,-1,-1,-1,-1}, 1, zone));
    }
}
