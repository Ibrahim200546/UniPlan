package kz.uniplan.app.data.exams;

import android.app.Application;
import android.content.Context;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.test.core.app.ApplicationProvider;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.auth.SupabaseHttp.Response;
import kz.uniplan.app.domain.exams.ExamSchedule.Exam;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class)
public class ExamCloudSyncTest {
    private static final String A = "11111111-1111-4111-8111-111111111111";
    private static final String B = "22222222-2222-4222-8222-222222222222";
    private static final Exam FIRST = new Exam(Instant.parse("2026-12-15T04:00:00Z"), "3D Max-та моделдеу", "315");
    private static final Exam SECOND = new Exam(Instant.parse("2026-12-18T09:00:00Z"), "JavaScript", "301 а");

    private static class Auth implements AuthRepository {
        Session current = new Session(A, "", "");
        public Session current() { return current; }
        public LiveData<Session> session() { return new MutableLiveData<>(current); }
        public boolean isDemo() { return false; }
        public boolean supportsCloud() { return true; }
        public String accessToken() { return current.uid; }
        public void openDemo(int i) {}
        public void signIn(String email, String password, Callback result) {}
        public void register(String name, String email, String password, Callback result) {}
        public void resetPassword(String email, Callback result) {}
        public void signOut() { current = null; }
    }
    @Test public void savesAnOldLocalCopyAndRestoresItOnFreshLocalStorage() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        Auth auth = new Auth();
        ExamStore first = new ExamStore(ctx, A);
        first.write(List.of(FIRST, SECOND));
        JSONArray[] server = {null};
        ExamCloudSync sync = new ExamCloudSync(ctx, auth, (method,path,body,token) -> {
            assertEquals(A, token);
            try {
                if (method.equals("GET")) {
                    return new Response(200, server[0] == null ? "[]" :
                            new JSONArray().put(new JSONObject().put("revision", 1).put("exams", server[0])).toString());
                }
                assertEquals("/rest/v1/rpc/save_uniplan_exams", path);
                assertEquals(0, body.getLong("expected_revision"));
                server[0] = body.getJSONArray("data");
                return new Response(200, "{\"ok\":true,\"revision\":1}");
            } catch (org.json.JSONException bad) { throw new IOException(bad); }
        });
        sync.sync(auth.current());
        assertEquals(List.of(FIRST, SECOND), ExamStore.decode(server[0]));
        ctx.getSharedPreferences(ExamStore.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit();
        new ExamStore(ctx, B).write(List.of(SECOND));
        assertTrue(first.read().isEmpty());
        sync.sync(auth.current());
        assertEquals(List.of(FIRST, SECOND), first.read());
        assertEquals(List.of(SECOND), new ExamStore(ctx, B).read());
    }
    @Test public void failedOrStaleAccountFetchCannotEraseLocalData() {
        Context ctx = ApplicationProvider.getApplicationContext();
        Auth auth = new Auth();
        ExamStore store = new ExamStore(ctx, A);
        store.write(List.of(FIRST));
        assertThrows(Exception.class, () -> new ExamCloudSync(ctx, auth,
                (method,path,body,token) -> new Response(503, "error")).sync(auth.current()));
        assertThrows(Exception.class, () -> new ExamCloudSync(ctx, auth, (method,path,body,token) -> {
            auth.signOut();
            return new Response(200, "[]");
        }).sync(auth.current()));
        assertEquals(List.of(FIRST), store.read());
    }
}
