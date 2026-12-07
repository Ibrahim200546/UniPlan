package kz.uniplan.app.data.chat;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.schedule.ScheduleImport;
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
