package kz.uniplan.app.data.exams;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.exams.ExamSchedule.Exam;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class ExamStore {
    public static final String PREFERENCES = "exam_schedule";
    private static final Object LOCK = new Object();
    private final SharedPreferences local;
    public record Copies(List<Exam> current, List<Exam> base) {}
    private final String owner;
    public ExamStore(Context context, String owner) {
        local = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        this.owner = owner;
    }
    public List<Exam> read() {
        synchronized (LOCK) { return readRows(owner); }
    }
    public Copies copies() {
        synchronized (LOCK) { return new Copies(readRows(owner), readRows(owner + ":cloudBase")); }
    }
    private List<Exam> readRows(String key) {
        try { return decode(new JSONArray(local.getString(key, "[]"))); }
        catch (JSONException corrupt) { throw new IllegalStateException(corrupt); }
    }
    public static List<Exam> decode(JSONArray rows) throws JSONException {
        if (rows.length() > ExamSchedule.MAX_EXAMS) throw new JSONException("Invalid exam count");
        List<Exam> exams = new ArrayList<>();
        try {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                exams.add(new Exam(Instant.ofEpochSecond(row.getLong("start")),
                        row.getString("title"), row.getString("room")));
            }
        } catch (JSONException | IllegalArgumentException corrupt) {
            throw new IllegalStateException(corrupt);
        }
        return List.copyOf(exams);
    }
    public void write(List<Exam> exams) {
        synchronized (LOCK) { local.edit().putString(owner, encode(exams).toString()).apply(); }
    }
    public List<Exam> mutate(java.util.function.UnaryOperator<List<Exam>> update) {
        synchronized (LOCK) {
            List<Exam> exams = update.apply(readRows(owner));
            write(exams);
            return List.copyOf(exams);
        }
    }
    // The network call is not locked. Rebase edits made while it was in flight.
    public void synced(Copies observed, List<Exam> cloud) {
        synchronized (LOCK) {
            List<Exam> current = readRows(owner);
            List<Exam> combined = current.equals(observed.current()) ? cloud
                    : ExamSchedule.reconcile(observed.current(), current, cloud);
            local.edit().putString(owner, encode(combined).toString())
                    .putString(owner + ":cloudBase", encode(cloud).toString()).apply();
        }
    }
    public static JSONArray encode(List<Exam> exams) {
        if (exams.size() > ExamSchedule.MAX_EXAMS) throw new IllegalArgumentException("Invalid exam count");
        JSONArray rows = new JSONArray();
        try {
            for (Exam exam : exams) {
                JSONObject row = new JSONObject();
                row.put("start", exam.start().getEpochSecond());
                row.put("title", exam.title());
                row.put("room", exam.room());
                rows.put(row);
            }
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return rows;
    }
}
