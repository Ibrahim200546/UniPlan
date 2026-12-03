package kz.uniplan.app.domain.schedule;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class FirstLessonAlarmPlan {
    public static final int DEFAULT_MINUTES = 30;

    private FirstLessonAlarmPlan() {}

    public static int leadMinutes(double distanceKm) {
        if (!Double.isFinite(distanceKm) || distanceKm < 0 || distanceKm > 20100) {
            throw new IllegalArgumentException("Invalid distance");
        }
        if (distanceKm >= 10) return 120;
        if (distanceKm >= 5) return 60;
        return DEFAULT_MINUTES;
    }

    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        if (!validCoordinate(lat1, lon1) || !validCoordinate(lat2, lon2)) {
            throw new IllegalArgumentException("Invalid coordinates");
        }
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double hav = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.pow(Math.sin(dLon / 2), 2);
        return 12742.0176 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, hav))));
    }

    public static boolean validCoordinate(double latitude, double longitude) {
        return Double.isFinite(latitude) && Double.isFinite(longitude)
                && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
    }

    /** day follows ISO (Monday=1). A day whose first lesson began is never reassigned to a later lesson. */
    public static long firstStart(int[] earliestMinuteByDay, long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        for (int offset = 0; offset <= 7; offset++) {
            LocalDate date = today.plusDays(offset);
            int minute = earliestMinuteByDay[date.getDayOfWeek().getValue() - 1];
            if (minute < 0 || minute >= 1440) continue;
            long start = date.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli();
            if (start > now) return start;
        }
        return -1;
    }
}
