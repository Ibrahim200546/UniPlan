package kz.uniplan.app.data.exams;

import android.content.Context;
import java.io.IOException;
import java.util.List;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.auth.AuthRepository.Session;
import kz.uniplan.app.data.auth.SupabaseHttp;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.exams.ExamSchedule.Exam;
import org.json.JSONArray;
import org.json.JSONObject;

/** Separate snapshot so older clients syncing coursework cannot discard exams. */
public final class ExamCloudSync {
    private final Context context;
    private final AuthRepository auth;
    private final SupabaseHttp.Transport http;
    public ExamCloudSync(Context context, AuthRepository auth, SupabaseHttp.Transport http) {
        this.context = context.getApplicationContext();
        this.auth = auth;
        this.http = http;
    }
    private void verify(Session session) throws IOException {
        if (session == null || auth.current() != session || !auth.supportsCloud())
            throw new IOException("Session changed");
    }
    private SupabaseHttp.Response request(Session session, String method, String path, JSONObject body) throws Exception {
        verify(session);
        String token = auth.accessToken();
        verify(session);
        SupabaseHttp.Response response = http.request(method, path, body, token);
        verify(session);
        if (!response.successful()) throw new IOException("Exam sync unavailable");
        return response;
    }
    public void sync(Session session) throws Exception {
        verify(session);
        ExamStore store = new ExamStore(context, session.uid);
        for (int attempt = 0; attempt < 3; attempt++) {
            ExamStore.Copies observed = store.copies();
            JSONArray rows = request(session, "GET", "/rest/v1/uniplan_exam_state?select=revision,exams", null).array();
            if (rows.length() > 1) throw new IOException("Invalid exam snapshot");
            JSONObject row = rows.optJSONObject(0);
            if (row == null && rows.length() != 0) throw new IOException("Invalid exam snapshot");
            long revision = row == null ? 0 : row.getLong("revision");
            if (row != null && revision <= 0) throw new IOException("Invalid exam revision");
            // Unexpected loss of a known backup must not erase local data.
            List<Exam> base = row == null ? List.of() : observed.base();
            List<Exam> remote = row == null ? List.of() : ExamStore.decode(row.getJSONArray("exams"));
            List<Exam> merged = ExamSchedule.reconcile(base, observed.current(), remote);
            if (!merged.equals(remote)) {
                JSONObject reply = request(session, "POST", "/rest/v1/rpc/save_uniplan_exams",
                        new JSONObject().put("expected_revision", revision).put("data", ExamStore.encode(merged))).json;
                if (!reply.optBoolean("ok")) {
                    if (reply.optBoolean("conflict")) continue;
                    throw new IOException("Invalid exam save");
                }
                if (reply.getLong("revision") != revision + 1) throw new IOException("Invalid exam revision");
            }
            verify(session);
            store.synced(observed, merged);
            return;
        }
        throw new IOException("Concurrent exam sync");
    }
}
