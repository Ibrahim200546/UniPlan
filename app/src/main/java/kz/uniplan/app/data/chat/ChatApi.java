package kz.uniplan.app.data.chat;

import java.io.IOException;
import java.io.File;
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

    public JSONObject share(AuthRepository.Session session, String op, JSONObject input) throws Exception {
        String token = token(session);
        SupabaseHttp.Response response = transport.request("POST", "/rest/v1/rpc/uniplan_chat_share",
                new JSONObject().put("op", op).put("input", input), token);
        verify(session);
        if (!response.successful()) throw new Failure(response.status, response.json.optString("code"));
        if (!response.json.optBoolean("ok")) throw new IOException("Invalid attachment response");
        return response.json;
    }

    public JSONObject messages(AuthRepository.Session session, JSONObject input) throws Exception {
        try {
            return share(session, "messages", input);
        } catch (Failure problem) {
            if (!problem.missingBackend) throw problem;
            return call(session, "messages", input);
        }
    }

    public void upload(AuthRepository.Session session, String room, String path, File file) throws Exception {
        ChatAttachmentFiles.upload(token(session), room, path, file);
        verify(session);
    }

    public void download(AuthRepository.Session session, String room, String path, int size, File file) throws Exception {
        ChatAttachmentFiles.download(token(session), room, path, size, file);
        verify(session);
    }

    public void deleteDraft(AuthRepository.Session session, String room, String path) throws Exception {
        ChatAttachmentFiles.delete(token(session), room, path);
        verify(session);
    }

    private String token(AuthRepository.Session session) throws Exception {
        verify(session);
        String token = auth.accessToken();
        verify(session);
        return token;
    }

    public byte[] photo(AuthRepository.Session session, String operation, String room, byte[] jpeg) throws Exception {
        verify(session);
        if (jpeg != null && jpeg.length > ChatPhotos.AVATAR_LIMIT) throw new IOException("Avatar too large");
        JSONObject params = new JSONObject().put("photo_op", operation)
                .put("room_id", room == null ? JSONObject.NULL : room)
                .put("image", jpeg == null ? JSONObject.NULL
                        : android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP));
        String token = auth.accessToken();
        verify(session);
        SupabaseHttp.Response response = transport.request("POST", "/rest/v1/rpc/uniplan_chat_photo", params, token);
        verify(session);
        if (!response.successful()) throw new Failure(response.status, response.json.optString("code"));
        if (!response.json.optBoolean("ok")) throw new IOException("Invalid photo response");
        if (response.json.isNull("image")) return null;
        String image = response.json.getString("image");
        if (image.length() > (ChatPhotos.AVATAR_LIMIT + 2) / 3 * 4) throw new IOException("Avatar too large");
        byte[] decoded = android.util.Base64.decode(image, android.util.Base64.DEFAULT);
        if (decoded.length > ChatPhotos.AVATAR_LIMIT) throw new IOException("Avatar too large");
        return decoded;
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
