package kz.uniplan.app.domain.exams;

import static org.junit.Assert.*;
import java.time.Instant;
import java.util.List;
import org.junit.Test;

public class ExamScheduleTest {
    private static final String HEADER = "| № | Күні | Уақыт | Пән | Аудитория |\n"
            + "| :- | --- | --- | --- | --- |\n";
    private static final String ROW = "| 1 | 15.12.2026 | 09:00 | Пән А (Аралас емтихан) | 515 (№ 2 оқу ғимараты) |\n";

    @Test public void markdownPreviewKeepsDetailsAndCampusTimeAndOrdersByDate() {
        var result = ExamSchedule.parse(HEADER + "| 2 | 18.12.2026 | 14:00 | Пән B | 102 |\n" + ROW);
        assertTrue(result.canSave());
        assertEquals(2, result.exams().size());
        var first = result.exams().get(0);
        assertEquals(Instant.parse("2026-12-15T04:00:00Z"), first.start());
        assertEquals("Пән А (Аралас емтихан)", first.title());
        assertEquals("515 (№ 2 оқу ғимараты)", first.room());
    }

    @Test public void htmlAndTsvAndOptionalRoom() {
        var html = ExamSchedule.parse("<table><tr><th>Дата</th><th>Время</th><th>Предмет</th></tr>"
                + "<tr><td>1.2.2027</td><td>9:05</td><td>Математика&nbsp;II</td></tr></table>");
        assertTrue(html.canSave());
        assertEquals("Математика II", html.exams().get(0).title());
        assertEquals("", html.exams().get(0).room());
        var tsv = ExamSchedule.parse("Пән\tАудитория\tКүні\tУақыт\nЕмтихан\t 201\t01.02.2027\t09:05");
        assertEquals(Instant.parse("2027-02-01T04:05:00Z"), tsv.exams().get(0).start());
    }

    @Test public void rejectsInvalidDateTimeOrPartialImport() {
        var result = ExamSchedule.parse(HEADER + ROW + ROW.replace("15.12.2026", "31.02.2026"));
        assertEquals(4, result.errorRow());
        assertTrue(result.exams().isEmpty());
        assertFalse(ExamSchedule.parse(HEADER + ROW.replace("09:00", "24:00")).canSave());
        assertFalse(ExamSchedule.parse(HEADER + ROW.replace("Пән А (Аралас емтихан)", "")).canSave());
        assertFalse(ExamSchedule.parse("ПН\t08:30\tПервый урок").canSave());
    }

    @Test public void reimportDoesNotDuplicateAndUpdatesRoom() {
        var original = ExamSchedule.parse(HEADER + ROW).exams();
        var incoming = ExamSchedule.parse(HEADER + ROW.replace("515", "512")).exams();
        assertEquals(original, ExamSchedule.merge(original, original));
        assertEquals(incoming, ExamSchedule.merge(original, incoming));
    }

    @Test public void countdownRoundsUpAndPicksNextWhenFirstStarts() {
        var first = ExamSchedule.parse(HEADER + ROW).exams().get(0);
        var later = new ExamSchedule.Exam(first.start().plusSeconds(180_000), "Пән C", "");
        var exams = List.of(later, first);
        assertEquals(first, ExamSchedule.next(exams, first.start().minusMillis(3)));
        assertEquals(later, ExamSchedule.next(exams, first.start()));
        assertNull(ExamSchedule.next(exams, later.start()));
        assertEquals(new ExamSchedule.Remaining(0, 0, 0, 1),
                ExamSchedule.Remaining.until(first.start().minusMillis(3), first.start()));
        assertEquals(new ExamSchedule.Remaining(2, 2, 0, 0),
                ExamSchedule.Remaining.until(first.start(), later.start()));
    }
    @Test public void cloudReconcilesNewDevicesAndPreciseRemovals() {
        var first = ExamSchedule.parse(HEADER + ROW).exams().get(0);
        var later = new ExamSchedule.Exam(first.start().plusSeconds(180_000), "Пән C", "");
        var movedRoom = new ExamSchedule.Exam(first.start(), first.title(), "317");
        assertEquals(List.of(first, later), ExamSchedule.reconcile(List.of(), List.of(first), List.of(later)));
        assertEquals(List.of(first), ExamSchedule.reconcile(List.of(), List.of(), List.of(first)));
        assertEquals(List.of(later), ExamSchedule.reconcile(List.of(first), List.of(), List.of(first, later)));
        assertEquals(List.of(movedRoom, later), ExamSchedule.reconcile(List.of(first), List.of(), List.of(movedRoom, later)));
        assertEquals(List.of(movedRoom, later),
                ExamSchedule.reconcile(List.of(first), List.of(movedRoom), List.of(first, later)));
        assertEquals(List.of(), ExamSchedule.reconcile(List.of(first), List.of(first), List.of()));
    }
}
