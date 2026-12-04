package kz.uniplan.app.widgets;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kz.uniplan.app.data.local.entity.LessonEntity;
import kz.uniplan.app.data.local.entity.SubjectEntity;
import kz.uniplan.app.domain.schedule.LessonTimes;

/** Pure selection and ordering. No launcher data is shared between account epochs. */
final class WidgetSchedule {
    static final int TODAY_LIMIT = 10;
    record Card(String subject, int minute, String room, long nextStart) {}
    record Snapshot(Card next, List<Card> today, int remaining, long refreshAt) {}

    static Snapshot select(String uid, List<LessonEntity> lessons, List<SubjectEntity> subjects, ZonedDateTime now) {
        long millis = now.toInstant().toEpochMilli();
        Map<Long, String> names = new HashMap<>();
        for (SubjectEntity subject : subjects) if (uid.equals(subject.ownerUid)) names.put(subject.id, subject.name);
        List<LessonEntity> ordered = new ArrayList<>(lessons);
        ordered.sort(Comparator.comparingInt((LessonEntity lesson) -> lesson.startMinute).thenComparingLong(lesson -> lesson.id));
        List<Card> today = new ArrayList<>(TODAY_LIMIT);
        Card next = null;
        int remaining = 0;
        long refresh = LocalDate.from(now).plusDays(1).atStartOfDay(now.getZone()).toInstant().toEpochMilli();
        for (LessonEntity lesson : ordered) {
            if (!uid.equals(lesson.ownerUid) || lesson.dayOfWeek < 1 || lesson.dayOfWeek > 7
                    || lesson.startMinute < 0 || lesson.startMinute >= 1440) continue;
            String name = names.get(lesson.subjectId);
            if (name == null || name.trim().isEmpty()) continue;
            long start = LessonTimes.nextStart(lesson.dayOfWeek, lesson.startMinute, millis, now.getZone());
            Card card = new Card(name, lesson.startMinute, lesson.room, start);
            if (next == null || start < next.nextStart()) next = card;
            if (lesson.dayOfWeek == now.getDayOfWeek().getValue()) {
                if (today.size() < TODAY_LIMIT) today.add(card);
                else remaining++;
            }
        }
        if (next != null) refresh = Math.min(refresh, next.nextStart());
        return new Snapshot(next, Collections.unmodifiableList(today), remaining, refresh);
    }
}
