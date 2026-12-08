package kz.uniplan.app.data.chat;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.schedule.ScheduleImport;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Explicit allowlists: no local IDs, credentials, links, or notes leave the account. */
public final class ChatShareData {
    public static final String FILE = "file", SCHEDULE = "schedule", EXAMS = "exams";
    public static final int FILE_LIMIT = 20 * 1024 * 1024;
    public static final int MAX_ROWS = 250, ROW_BYTES_LIMIT = 180 * 1024;
    private static final long FIRST_EXAM = Instant.parse("2000-01-01T00:00:00Z").getEpochSecond();
    private static final long LAST_EXAM = Instant.parse("2100-12-31T23:59:59Z").getEpochSecond();

    private ChatShareData() {}

    public static JSONArray schedule(List<ScheduleImport.Entry> values) throws JSONException {
        if (values.isEmpty()) throw new ScheduleShareException(ScheduleShareException.Reason.EMPTY);
        if (values.size() > MAX_ROWS) throw new ScheduleShareException(ScheduleShareException.Reason.TOO_LARGE);
        JSONArray rows = new JSONArray();
        for (ScheduleImport.Entry value : values) rows.put(new JSONObject()
                .put("day", value.day).put("number", value.number).put("start", value.start)
                .put("end", value.end).put("subject", scheduleField(value.subject, 180))
                .put("type", scheduleField(value.type, 70)).put("teacher", scheduleField(value.teacher, 180))
                .put("room", scheduleField(value.room, 180)));
        // PostgreSQL jsonb::text inserts spaces after commas and colons; allow for its expanded representation.
        if (rows.toString().getBytes(StandardCharsets.UTF_8).length + 16L * rows.length() > ROW_BYTES_LIMIT)
            throw new ScheduleShareException(ScheduleShareException.Reason.TOO_LARGE);
        decodeSchedule(rows);
        return rows;
    }

    public static final class ScheduleShareException extends JSONException {
        public enum Reason { EMPTY, TOO_LARGE }
        public final Reason reason;
        private ScheduleShareException(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    // The campus portal intentionally keeps multi-line teacher cells. Flatten only the wire copy,
    // fitting the existing server schema and preserving valid Unicode code points.
    private static String scheduleField(String value, int max) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        boolean needsSpace = false;
        for (int i=0; i<value.length();) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            if (Character.getType(c) == Character.FORMAT) continue;
            if (Character.isISOControl(c) || Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                needsSpace = out.length() > 0;
                continue;
            }
            if (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE) continue;
            if (out.length() + (needsSpace ? 1 : 0) + Character.charCount(c) > max) break;
            if (needsSpace) out.append(' ');
            out.appendCodePoint(c);
            needsSpace = false;
        }
        return out.toString();
    }

    public static List<ScheduleImport.Entry> decodeSchedule(JSONArray rows) throws JSONException {
        checkCount(rows, Math.min(MAX_ROWS, ScheduleImport.MAX_ROWS));
        List<ScheduleImport.Entry> values = new ArrayList<>(rows.length());
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            ScheduleImport.Entry entry = new ScheduleImport.Entry(i + 1, integer(row,"day"), integer(row,"number"),
                    integer(row,"start"), integer(row,"end"), string(row,"subject").trim(), string(row,"type"),
                    string(row,"teacher"), string(row,"room"), "");
            if (!entry.valid() || entry.subject.length()>180 || entry.type.length()>70
                    || entry.teacher.length()>180 || entry.room.length()>180) throw new JSONException("Invalid schedule entry");
            values.add(entry);
        }
        return List.copyOf(values);
    }

    public static JSONArray exams(List<ExamSchedule.Exam> values) throws JSONException {
        JSONArray rows = new JSONArray();
        for (ExamSchedule.Exam value : values) rows.put(new JSONObject()
                .put("start", value.start().getEpochSecond()).put("title", value.title()).put("room", value.room()));
        decodeExams(rows);
        return rows;
    }

    public static List<ExamSchedule.Exam> decodeExams(JSONArray rows) throws JSONException {
        checkCount(rows, ExamSchedule.MAX_EXAMS);
        List<ExamSchedule.Exam> values = new ArrayList<>(rows.length());
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            long epoch = number(row, "start");
            if (epoch < FIRST_EXAM || epoch > LAST_EXAM) throw new JSONException("Invalid date");
            String title = string(row,"title"), room = string(row,"room");
            if (title.length()>180 || room.length()>180) throw new JSONException("Invalid exam entry");
            try {
                values.add(new ExamSchedule.Exam(Instant.ofEpochSecond(epoch), title, room));
            } catch (IllegalArgumentException invalid) { throw new JSONException("Invalid exam entry"); }
        }
        return List.copyOf(values);
    }

    public static String filename(String value) {
        String clean = value == null ? "" : value.replaceAll("[/\\\\\\p{Cc}\\p{Cf}]", "_").trim();
        if (clean.length() > 120) {
            int end = Character.isHighSurrogate(clean.charAt(119)) ? 119 : 120;
            clean = clean.substring(0, end).trim();
        }
        return clean.isEmpty() || clean.equals(".") || clean.equals("..") ? "attachment" : clean;
    }

    private static void checkCount(JSONArray rows, int maximum) throws JSONException {
        if (rows == null || rows.length() == 0 || rows.length() > maximum
                || rows.toString().getBytes(StandardCharsets.UTF_8).length > ROW_BYTES_LIMIT) throw new JSONException("Invalid row count");
    }

    private static String string(JSONObject row, String key) throws JSONException {
        Object value = row.get(key);
        if (!(value instanceof String)) throw new JSONException("Invalid text");
        String text = (String)value;
        for (int i=0; i<text.length(); i++) if (Character.isISOControl(text.charAt(i))) throw new JSONException("Invalid text");
        return text;
    }

    private static long number(JSONObject row, String key) throws JSONException {
        Object value = row.get(key);
        if (!(value instanceof Integer || value instanceof Long)) throw new JSONException("Invalid number");
        return ((Number) value).longValue();
    }

    private static int integer(JSONObject row, String key) throws JSONException {
        long value = number(row, key);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) throw new JSONException("Invalid integer");
        return (int)value;
    }
}
