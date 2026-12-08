package kz.uniplan.app.data.chat;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.schedule.ScheduleImport;
import kz.uniplan.app.domain.schedule.ScheduleParser;
import org.json.JSONArray;
import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=android.app.Application.class)
public final class ChatShareDataTest {
    @Test public void timetableRoundTripDropsMeetingLinksAndLocalIds() throws Exception {
        ScheduleImport.Entry original = new ScheduleImport.Entry(42, 1, 4, 685, 735,
                "Деректер қоры", "Зертханалық сабақ", "С. Мұрат", "323",
                "https://example.test/private?token=credential");
        JSONArray shared = ChatShareData.schedule(List.of(original));
        assertEquals(8,shared.getJSONObject(0).length());
        assertFalse(shared.toString().contains("credential"));
        ScheduleImport.Entry decoded = ChatShareData.decodeSchedule(shared).get(0);
        assertEquals("",decoded.url);
        assertEquals("Деректер қоры",decoded.subject);
        assertEquals("323",decoded.room);
        assertEquals(685,decoded.start);
    }

    @Test public void portalTimetableWithMultilineTeachersSharesAllTwentyThreeLessons() throws Exception {
        StringBuilder table = new StringBuilder("<table><tr><th>День</th><th>Занятие</th><th>Время</th>"
                + "<th>Наименование дисциплины</th><th>Вид занятия</th><th>Фио преподавателя</th>"
                + "<th>Аудитория</th><th>Ссылка ВКС</th><th>Логин/пароль ВКС</th></tr>");
        for (int i=0; i<23; i++) {
            table.append("<tr><td>").append(i < 12 ? "ПН" : "ВТ").append("</td><td>")
                    .append(i % 12 + 1).append("</td><td>").append(8 + i % 12)
                    .append(":30-").append(8 + i % 12)
                    .append(":50</td><td>3D Max-та моделдеу</td><td>Дәріс</td>"
                            + "<td>магистр<br>оқытушы - дәріскер<br>Оразбаева Асель Айтмухамедовна</td>"
                            + "<td>321 (А.Т.Қожамқұлов атындағы сымсыз компьютерлік желілер зертханасы)"
                            + " (№ 2 оқу ғимараты)</td><td>https://example.test/private</td>"
                            + "<td>private-login</td></tr>");
        }
        ScheduleImport.Preview imported = ScheduleParser.parse(table.append("</table>").toString());
        assertTrue(imported.canImport());
        assertEquals(23, imported.entries.size());
        assertTrue(imported.entries.get(0).teacher.contains("\n"));
        JSONArray wire = ChatShareData.schedule(imported.entries);
        assertFalse(wire.toString().contains("private"));
        List<ScheduleImport.Entry> received = ChatShareData.decodeSchedule(wire);
        assertEquals(23, received.size());
        assertEquals("магистр оқытушы - дәріскер Оразбаева Асель Айтмухамедовна", received.get(0).teacher);
        assertEquals(imported.entries.get(22).start, received.get(22).start);
        assertEquals(imported.entries.get(22).room, received.get(22).room);
        assertTrue(imported.entries.get(0).teacher.contains("\n")); // Sending does not edit local data.
    }

    @Test public void oversizedLocalFieldsAreBoundedWithoutSplittingUnicode() throws Exception {
        ScheduleImport.Entry room = new ScheduleImport.Entry(1, 1, 1, 510, 560,
                "Бағдарламалау", "x".repeat(100), "А".repeat(179) + "🧑", "321 " + "Ұ".repeat(400), "");
        ScheduleImport.Entry wire = ChatShareData.decodeSchedule(ChatShareData.schedule(List.of(room))).get(0);
        assertEquals("Бағдарламалау", wire.subject);
        assertEquals(70, wire.type.length());
        assertEquals(179, wire.teacher.length());
        assertTrue(wire.room.startsWith("321 "));
        assertEquals(180, wire.room.length());
    }

    @Test public void reportsEmptyAndRealPayloadLimitSeparately() throws Exception {
        ScheduleImport.Entry wide = new ScheduleImport.Entry(1, 1, 1, 510, 560,
                "Ә".repeat(180), "Ө".repeat(70), "Ұ".repeat(180), "Ү".repeat(180), "");
        assertEquals(ChatShareData.ScheduleShareException.Reason.EMPTY, assertThrows(
                ChatShareData.ScheduleShareException.class, () -> ChatShareData.schedule(List.of())).reason);
        assertEquals(ChatShareData.ScheduleShareException.Reason.TOO_LARGE, assertThrows(
                ChatShareData.ScheduleShareException.class,
                () -> ChatShareData.schedule(java.util.Collections.nCopies(250, wide))).reason);
    }

    @Test public void malformedRowsAreNotPartiallyImported() throws Exception {
        JSONArray bad = new JSONArray("[{\"day\":1,\"number\":4,\"start\":685,\"end\":735,\"subject\":\"Java\",\"type\":\"\",\"teacher\":\"\",\"room\":\"323\"}]");
        bad.put(bad.getJSONObject(0).getString("room"));
        assertThrows(JSONException.class,()->ChatShareData.decodeSchedule(bad));
        bad.remove(1);
        bad.getJSONObject(0).put("start", "685");
        assertThrows(JSONException.class,()->ChatShareData.decodeSchedule(bad));
        assertThrows(JSONException.class,()->ChatShareData.decodeExams(new JSONArray()));
    }

    @Test public void examWireValuePreservesInstantAndRoom() throws Exception {
        ExamSchedule.Exam entry = new ExamSchedule.Exam(Instant.parse("2026-12-15T04:00:00Z"),"3D Max-та моделдеу","315");
        assertEquals(List.of(entry), ChatShareData.decodeExams(ChatShareData.exams(List.of(entry))));
    }

    @Test public void attachmentPathsNeverAcceptExternalUrlsOrDifferentRooms() {
        String room="aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        String suffix="/bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb/cccccccc-cccc-cccc-cccc-cccccccccccc";
        assertTrue(ChatAttachmentFiles.validPath(room,room+suffix));
        assertFalse(ChatAttachmentFiles.validPath(room,"https://example.test/"+room+suffix));
        assertFalse(ChatAttachmentFiles.validPath(room,room+suffix+"?q=2"));
        assertFalse(ChatAttachmentFiles.validPath(room,room+"/../"+suffix));
        assertFalse(ChatAttachmentFiles.validPath("dddddddd-dddd-dddd-dddd-dddddddddddd",room+suffix));
    }

    @Test public void fileStreamingIsBoundedAndFilenamesHaveNoPathsOrBidiControls() throws Exception {
        byte[] data = {0,1,2,3};
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        assertEquals(4,ChatAttachmentFiles.copy(new ByteArrayInputStream(data),copy,4));
        assertArrayEquals(data,copy.toByteArray());
        assertThrows(ChatAttachmentFiles.LimitExceeded.class, () ->
                ChatAttachmentFiles.copy(new ByteArrayInputStream(data),new ByteArrayOutputStream(),3));
        assertEquals(".._a_b_txt", ChatShareData.filename("../a\\b\u202etxt"));
        assertEquals("attachment", ChatShareData.filename(".."));
    }
}
