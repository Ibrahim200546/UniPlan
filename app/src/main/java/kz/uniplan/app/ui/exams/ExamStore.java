package kz.uniplan.app.ui.exams;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import kz.uniplan.app.domain.exams.ExamSchedule.Exam;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class ExamStore {
    private final SharedPreferences local;
    private final String owner;
    ExamStore(Context context, String owner) {
        local = context.getSharedPreferences("exam_schedule", Context.MODE_PRIVATE);
        this.owner = owner;
    }
    List<Exam> read() {
        String json = local.getString(owner, "[]");
        List<Exam> exams = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(json);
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
    void write(List<Exam> exams) {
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
        local.edit().putString(owner, rows.toString()).apply();
    }
}
