package kz.uniplan.app.data.chat;

import androidx.lifecycle.LiveData;
import java.io.IOException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.auth.SupabaseHttp;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=android.app.Application.class)
public final class ChatApiTest {
    private static class Auth implements AuthRepository {
        Session current=new Session("internal","Student","student@example.test");
        boolean cloud=true;
        boolean switchOnToken;
        @Override public Session current() { return current; }
        @Override public LiveData<Session> session() { return null; }
        @Override public boolean isDemo() { return !cloud; }
        @Override public boolean supportsCloud() { return cloud; }
        @Override public void openDemo(int index) { }
        @Override public void signIn(String email,String password,Callback callback) { }
        @Override public void register(String name,String email,String password,Callback callback) { }
        @Override public void resetPassword(String email,Callback callback) { }
        @Override public void signOut() { current=null; }
        @Override public String accessToken() { if(switchOnToken) current=new Session("other","New","other@example.test");return "access"; }
    }

    @Test public void postsAuthenticatedRpcWithoutAccountIdentifiers() throws Exception {
        Auth auth=new Auth();
        ChatApi api=new ChatApi(auth,(method,path,body,token)->{
            assertEquals("POST",method);
            assertEquals("/rest/v1/rpc/uniplan_chat",path);
            assertEquals("access",token);
            assertEquals("group",body.optString("op"));
            assertEquals("Ұлттық топ",body.optJSONObject("input").optString("name"));
            assertFalse(body.toString().contains("internal"));
            assertFalse(body.toString().contains("student@example.test"));
            return new SupabaseHttp.Response(200,"{\"ok\":true}");
        });
        assertTrue(api.call(auth.current,"group",new JSONObject().put("name","Ұлттық топ")).getBoolean("ok"));
    }

    @Test public void attachmentsUseDedicatedRpcAndDoNotLeakIdentity() throws Exception {
        Auth auth = new Auth();
        ChatApi api = new ChatApi(auth,(method,path,body,token)->{
            assertEquals("POST",method);
            assertEquals("/rest/v1/rpc/uniplan_chat_share",path);
            assertEquals("access",token);
            assertEquals("get_data",body.optString("op"));
            assertEquals(123,body.optJSONObject("input").optLong("sequence"));
            assertFalse(body.toString().contains(auth.current.uid));
            return new SupabaseHttp.Response(200,"{\"ok\":true,\"kind\":\"exams\"}");
        });
        assertEquals("exams",api.share(auth.current,"get_data",new JSONObject().put("id","room").put("sequence",123L)).getString("kind"));
    }

    @Test public void messageReadFallsBackOnlyIfAttachmentRpcIsMissing() throws Exception {
        Auth auth = new Auth();
        java.util.List<String> paths = new java.util.ArrayList<>();
        ChatApi api = new ChatApi(auth,(method,path,body,token)->{
            paths.add(path);
            if (path.endsWith("_share")) return new SupabaseHttp.Response(404,"{\"code\":\"PGRST202\"}");
            return new SupabaseHttp.Response(200,"{\"ok\":true,\"messages\":[]}");
        });
        assertEquals(0,api.messages(auth.current,new JSONObject().put("id","room")).getJSONArray("messages").length());
        assertEquals(java.util.List.of("/rest/v1/rpc/uniplan_chat_share","/rest/v1/rpc/uniplan_chat"),paths);
        ChatApi forbidden = new ChatApi(auth,(method,path,body,token)->{
            assertTrue(path.endsWith("_share"));
            return new SupabaseHttp.Response(403,"{\"code\":\"42501\"}");
        });
        assertTrue(assertThrows(ChatApi.Failure.class,()->forbidden.messages(auth.current,new JSONObject())).accessDenied);
    }

    @Test public void cancelsBeforeRequestWhenAuthEpochChanges() {
        Auth auth=new Auth();auth.switchOnToken=true;
        ChatApi api=new ChatApi(auth,(m,p,b,t)->{throw new AssertionError("request must not leave device");});
        assertThrows(IOException.class,()->api.call(auth.current,"list",new JSONObject()));
    }

    @Test public void rejectsResponseAfterSignOutAndNeverUsesDemo() {
        Auth auth=new Auth();
        ChatApi api=new ChatApi(auth,(m,p,b,t)->{auth.signOut();return new SupabaseHttp.Response(200,"{\"ok\":true}");});
        assertThrows(IOException.class,()->api.call(auth.current,"list",new JSONObject()));
        auth.current=new AuthRepository.Session("demo","Demo","");auth.cloud=false;
        ChatApi demo=new ChatApi(auth,(m,p,b,t)->{throw new AssertionError("demo has no network chat");});
        assertThrows(IOException.class,()->demo.call(auth.current,"list",new JSONObject()));
    }

    @Test public void identifiesAnUninstalledRpcWithoutLeakingErrorBody() {
        Auth auth=new Auth();
        ChatApi api=new ChatApi(auth,(m,p,b,t)->new SupabaseHttp.Response(404,"{\"code\":\"PGRST202\",\"message\":\"private error\"}"));
        ChatApi.Failure failure=assertThrows(ChatApi.Failure.class,()->api.call(auth.current,"list",new JSONObject()));
        assertTrue(failure.missingBackend);
        assertFalse(failure.getMessage().contains("private error"));
    }
}
