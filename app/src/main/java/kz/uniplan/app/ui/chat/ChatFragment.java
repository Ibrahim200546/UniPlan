package kz.uniplan.app.ui.chat;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.chat.ChatApi;

/** No messages or search results are persisted on the device. */
public final class ChatFragment extends Fragment {
    private interface Result { void accept(JSONObject value) throws JSONException; }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private AuthRepository auth;
    private AuthRepository.Session session;
    private ChatApi api;
    private LinearLayout body, messages, composer;
    private TextView status;
    private ScrollView scroller;
    private EditText compose;
    private String room, roomName;
    private boolean busy, hasMore, hasProfile;
    private long before;
    private static final long REFRESH_MS=5000;
    private int generation;
    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            if(body==null || !isResumed()) return;
            if(!busy && room!=null && before==0) loadMessages(false);
            ui.postDelayed(this,REFRESH_MS);
        }
    };
    @Override public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
        Context context=requireContext();
        auth=UniPlanApp.get(context).auth();
        session=auth.current();
        api=new ChatApi(auth);
        worker=Executors.newSingleThreadExecutor();
        LinearLayout root=new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        scroller=new ScrollView(context);
        root.addView(scroller,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        body=new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(16*getResources().getDisplayMetrics().density);
        body.setPadding(padding,padding,padding,padding);
        status=new TextView(context);
        scroller.setFillViewport(true);
        scroller.addView(body);
        composer=new LinearLayout(context);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setPadding(padding,0,padding,0);
        composer.setVisibility(View.GONE);
        root.addView(composer);
        if(state!=null){room=state.getString("room");roomName=state.getString("roomName");}
        if(session!=null && auth.supportsCloud()) {
            if(room==null) home(); else open(room,roomName);
        } else {
            body.addView(line(getString(R.string.chat_sign_in)));
        }
        return root;
    }
    @Override public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);out.putString("room",room);out.putString("roomName",roomName);
    }
    @Override public void onResume() { super.onResume(); ui.postDelayed(refresh, REFRESH_MS); }
    @Override public void onPause() { ui.removeCallbacks(refresh); super.onPause(); }
    @Override public void onDestroyView() {
        worker.shutdownNow();ui.removeCallbacksAndMessages(null);
        body=null;status=null;messages=null;scroller=null;compose=null;composer=null;
        busy=false;generation++;super.onDestroyView();
    }
    private void layout() {
        busy=false;generation++;
        body.removeAllViews(); status.setText("");body.addView(status);
        composer.removeAllViews();composer.setVisibility(View.GONE);compose=null;
        scroller.scrollTo(0,0);
    }
    private TextView line(CharSequence value) {
        TextView text=new TextView(requireContext());
        text.setText(value);text.setTextSize(16);
        int space=Math.round(7*getResources().getDisplayMetrics().density);
        text.setPadding(0,space,0,space);
        return text;
    }
    private Button button(LinearLayout into, int label, Runnable run) { return button(into,getString(label),run); }
    private Button button(LinearLayout into, String label, Runnable run) {
        Button button=new Button(requireContext());button.setText(label);button.setAllCaps(false);
        button.setOnClickListener(v->run.run());into.addView(button);return button;
    }
    private EditText field(LinearLayout into,int hint,int length) {
        EditText input=new EditText(requireContext());input.setHint(hint);input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        into.addView(input);return input;
    }
    private static JSONObject args(Object... pairs) {
        JSONObject json=new JSONObject();
        try { for(int i=0;i<pairs.length;i+=2) json.put((String)pairs[i],pairs[i+1]); }
        catch(JSONException failure) { throw new IllegalArgumentException(failure); }
        return json;
    }
    private void request(String op,JSONObject args,boolean indicate,Result result) {
        if(body==null || busy) return;
        busy=true;
        if(indicate) status.setText(R.string.chat_loading);
        final int epoch=generation;
        final ChatApi client=api;
        final AuthRepository.Session expected=session;
        worker.execute(()->{
            JSONObject response=null;Exception error=null;
            try { response=client.call(expected,op,args); }
            catch(Exception failure) {error=failure;}
            final JSONObject output=response;
            final Exception problem=error;
            ui.post(()->{
                if(body==null || generation!=epoch || auth.current()!=expected) return;
                busy=false;
                if(problem!=null) {
                    if(problem instanceof ChatApi.Failure && ((ChatApi.Failure)problem).missingBackend)
                        status.setText(R.string.chat_backend_missing);
                    else if(problem instanceof ChatApi.Failure && ((ChatApi.Failure)problem).unavailable)
                        status.setText(R.string.chat_unavailable);
                    else status.setText(R.string.chat_error);
                    return;
                }
                status.setText("");
                try { result.accept(output); }
                catch(JSONException failure) {status.setText(R.string.chat_error);}
            });
        });
    }
    private void home() {
        room=null;roomName=null;layout();
        body.addView(line(getString(R.string.chat_home_help)));
        button(body,R.string.chat_profile,()->request("list",args(),true,this::profile));
        button(body,R.string.chat_find,()->requireProfile(this::search));
        button(body,R.string.chat_create_group,()->requireProfile(this::createGroup));
        button(body,R.string.chat_reload,this::home);
        request("list",args(),true,result->{
            hasProfile=result.optJSONObject("profile")!=null;
            JSONArray rows=result.getJSONArray("rooms");
            if(rows.length()==0) body.addView(line(getString(R.string.chat_empty)));
            for(int i=0;i<rows.length();i++){
                JSONObject item=rows.getJSONObject(i);
                String id=item.getString("id"),name=item.optString("name",getString(R.string.chat));
                button(body,name,()->open(id,name));
            }
        });
    }
    private void requireProfile(Runnable next) {
        if(busy) return;
        if(hasProfile) { next.run(); return; }
        request("list",args(),true,result->{
            if(result.optJSONObject("profile")!=null){ hasProfile=true;next.run();return; }
            status.setText(R.string.chat_profile_first);
            profile(result);
        });
    }
    private void profile(JSONObject result) throws JSONException {
        JSONObject member=result.optJSONObject("profile");
        LinearLayout content=new LinearLayout(requireContext());content.setOrientation(LinearLayout.VERTICAL);
        EditText name=field(content,R.string.chat_display_name,80);
        name.setText(member!=null ? member.getString("name") : session.displayName);
        EditText studyGroup=field(content,R.string.chat_study_group,60);
        if(member!=null) studyGroup.setText(member.optString("studyGroup",""));
        CheckBox listed=new CheckBox(requireContext());listed.setText(R.string.chat_list_profile);
        listed.setChecked(member!=null&&member.getBoolean("listed"));content.addView(listed);
        if(member!=null){
            String publicId=member.getString("id");
            content.addView(line(getString(R.string.chat_id,publicId)));
            button(content,R.string.chat_copy_id,()->copy(publicId));
        }
        AlertDialog dialog=new AlertDialog.Builder(requireContext()).setTitle(R.string.chat_profile).setView(content)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.chat_save,null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(click->{
            String value=name.getText().toString().trim();
            if(value.isEmpty()){name.setError(getString(R.string.chat_required));return;}
            dialog.dismiss();
            request("profile",args("name",value,"listed",listed.isChecked(),"studyGroup",studyGroup.getText().toString().trim()),true,saved->home());
        }));
        dialog.show();
    }
    private void copy(String value) {
        ClipboardManager clip=(ClipboardManager)requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if(clip!=null) clip.setPrimaryClip(ClipData.newPlainText(getString(R.string.chat),value));
    }
    private void search() {
        layout();button(body,R.string.chat_back,this::home);
        EditText input=field(body,R.string.chat_search_hint,80);
        LinearLayout results=new LinearLayout(requireContext());results.setOrientation(LinearLayout.VERTICAL);
        button(body,R.string.chat_find,()->{
            String query=input.getText().toString().trim();
            if(query.length()<2){input.setError(getString(R.string.chat_query_short));return;}
            request("search",args("query",query),true,result->{
                results.removeAllViews();
                JSONArray rows=result.getJSONArray("results");
                if(rows.length()==0) results.addView(line(getString(R.string.chat_no_matches)));
                for(int i=0;i<rows.length();i++){
                    JSONObject item=rows.getJSONObject(i);
                    String id=item.getString("id"),name=item.getString("name");
                    boolean group=item.getString("type").equals("group");
                    String studyGroup=item.optString("studyGroup","");
                    String display=studyGroup.isEmpty()?name:getString(R.string.chat_member_row,name,studyGroup);
                    button(results,getString(group?R.string.chat_group_result:R.string.chat_person_result,display),()->{
                        if(group){
                            new AlertDialog.Builder(requireContext()).setTitle(name).setMessage(R.string.chat_join_confirm)
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(R.string.chat_join,(d,w)->request("join",args("id",id),true,r->open(id,name))).show();
                        } else request("direct",args("id",id),true,r->open(r.getString("id"),name));
                    });
                }
            });
        });
        body.addView(results);
    }
    private void createGroup() {
        layout();button(body,R.string.chat_back,this::home);
        EditText name=field(body,R.string.chat_group_name,80);
        CheckBox listed=new CheckBox(requireContext());listed.setText(R.string.chat_list_group);body.addView(listed);
        button(body,R.string.chat_create_group,()->{
            String value=name.getText().toString().trim();
            if(value.isEmpty()){name.setError(getString(R.string.chat_required));return;}
            request("group",args("name",value,"listed",listed.isChecked()),true,r->open(r.getString("id"),value));
        });
    }
    private void open(String id,String name) {
        room=id;roomName=name;before=0;hasMore=false;layout();
        body.addView(line(name));
        button(body,R.string.chat_back,this::home);
        button(body,R.string.chat_reload,()->{before=0;loadMessages(true);});
        Button older=button(body,R.string.chat_older,()->loadOlder());older.setEnabled(false);
        button(body,R.string.chat_info,()->groupInfo(id));
        composer.setVisibility(View.VISIBLE);
        compose=field(composer,R.string.chat_message_hint,2000);
        button(composer,R.string.chat_send,()->{
            String value=compose.getText().toString().trim();
            if(value.isEmpty()){compose.setError(getString(R.string.chat_required));return;}
            request("send",args("id",id,"text",value),true,r->{
                if(compose.getText().toString().trim().equals(value)) compose.setText("");
                before=0;loadMessages(true);
            });
        });
        messages=new LinearLayout(requireContext());messages.setOrientation(LinearLayout.VERTICAL);messages.setTag(older);
        body.addView(messages);
        loadMessages(true);
    }
    private long anchor;
    private String rendered="";
    private void loadOlder() {
        if(hasMore && anchor>0){ before=anchor;loadMessages(true); }
    }
    private void loadMessages(boolean indicate) {
        request("messages",args("id",room,"before",before),indicate,r->{
            JSONArray values=r.getJSONArray("messages");
            String digest=room + ":" + before + ":" + values.toString();
            if(!indicate && digest.equals(rendered)) return;
            rendered=digest;
            messages.removeAllViews();anchor=0;hasMore=values.length()==40;
            if(values.length()==0) messages.addView(line(getString(R.string.chat_no_messages)));
            for(int i=0;i<values.length();i++){
                JSONObject value=values.getJSONObject(i);
                if(i==0) anchor=value.getLong("sequence");
                String author=value.optBoolean("mine") ? getString(R.string.chat_you)
                        : value.isNull("sender") ? getString(R.string.chat_removed) : value.getString("sender");
                messages.addView(line(author+"\n"+value.getString("text")));
            }
            ((Button)messages.getTag()).setEnabled(hasMore);
            if(before==0 && indicate) {
                int pageEpoch=generation;
                scroller.post(()->{if(scroller!=null && pageEpoch==generation) scroller.fullScroll(View.FOCUS_DOWN);});
            }
        });
    }
    private void groupInfo(String id) {
        request("room",args("id",id),true,result->{
            if(!result.optBoolean("group")){ status.setText(R.string.chat_direct);return; }
            LinearLayout content=new LinearLayout(requireContext());content.setOrientation(LinearLayout.VERTICAL);
            content.addView(line(getString(R.string.chat_id,id)));
            button(content,R.string.chat_copy_id,()->copy(id));
            boolean owner=result.optBoolean("owner");
            if(owner) {
                EditText invite=field(content,R.string.chat_invite_hint,64);
                JSONArray members=result.getJSONArray("members");
                button(content,R.string.chat_invite,()->request("invite",args("id",id,"person",invite.getText().toString().trim()),true,r->{
                    invite.setText("");status.setText(R.string.chat_invited);
                }));
                button(content,R.string.chat_remove_member,()->request("remove",args("id",id,"person",invite.getText().toString().trim()),true,r->{
                    invite.setText("");status.setText(R.string.chat_member_removed);
                }));
                if(members.length()>0) content.addView(line(getString(R.string.chat_members)));
                for(int i=0;i<members.length();i++){
                    JSONObject member=members.getJSONObject(i);
                    String memberId=member.getString("id");
                    button(content,getString(R.string.chat_member_row,member.getString("name"),memberId),()->invite.setText(memberId));
                }
            }
            ScrollView groupScroll=new ScrollView(requireContext());groupScroll.addView(content);
            AlertDialog dialog=new AlertDialog.Builder(requireContext()).setTitle(R.string.chat_group_info).setView(groupScroll)
                    .setNegativeButton(android.R.string.cancel,null).create();
            if(!owner) button(content,R.string.chat_leave,()->new AlertDialog.Builder(requireContext())
                    .setMessage(R.string.chat_leave_confirm).setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(R.string.chat_leave,(d,w)->{dialog.dismiss();request("leave",args("id",id),true,r->home());}).show());
            dialog.show();
        });
    }
}
