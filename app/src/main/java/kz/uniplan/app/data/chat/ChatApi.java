package kz.uniplan.app.data.chat;

import java.io.IOException;
import org.json.JSONObject;
import kz.uniplan.app.BuildConfig;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.auth.SupabaseHttp;

/** Chat uses the same authenticated HTTPS transport as sync, isolated from study data. */
public final class ChatApi {
    private final AuthRepository auth;
    private final SupabaseHttp.Transport transport;

    public ChatApi(AuthRepository auth) {
        this(auth, new SupabaseHttp(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)::request);
    }

    ChatApi(AuthRepository auth, SupabaseHttp.Transport transport) {
        this.auth = auth;
        this.transport = transport;
    }

    public JSONObject call(AuthRepository.Session session, String op, JSONObject input) throws Exception {
        verify(session);
        String token=auth.accessToken();
        verify(session);
        SupabaseHttp.Response response=transport.request("POST", "/rest/v1/rpc/uniplan_chat",
                new JSONObject().put("op",op).put("input",input),token);
        verify(session);
        if(!response.successful()) throw new Failure(response.status, response.json.optString("code"));
        if(!response.json.optBoolean("ok")) throw new IOException("Invalid chat response");
        return response.json;
    }

    private void verify(AuthRepository.Session session) throws IOException {
        if(session==null || auth.current()!=session || !auth.supportsCloud()) throw new IOException("Chat unavailable");
    }

    public static final class Failure extends IOException {
        public final boolean missingBackend;
        public final boolean unavailable;
        public final boolean accessDenied;
        Failure(int status,String code) {
            super("Chat request failed");
            missingBackend=status==404 && ("PGRST202".equals(code) || "42883".equals(code));
            accessDenied=status==401 || status==403 || "42501".equals(code);
            unavailable=accessDenied || status==400 || status==409;
        }
    }
}
