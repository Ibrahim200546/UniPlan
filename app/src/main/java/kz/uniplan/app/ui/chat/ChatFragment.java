package kz.uniplan.app.ui.chat;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.appcompat.widget.PopupMenu;
import com.google.android.material.color.MaterialColors;
import java.text.DateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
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
    private LinearLayout body, messages, composer, conversationHeader;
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
        conversationHeader = new LinearLayout(context);
        conversationHeader.setOrientation(LinearLayout.VERTICAL);
        conversationHeader.setVisibility(View.GONE);
        root.addView(conversationHeader);

        status = ChatBubble.text(context, "", 14, ink());
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        root.addView(status);

        scroller=new ScrollView(context);
        root.addView(scroller,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        body=new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(16*getResources().getDisplayMetrics().density);
        body.setPadding(padding,padding,padding,padding);
        scroller.setFillViewport(true);
        scroller.addView(body);
        composer=new LinearLayout(context);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setVisibility(View.GONE);
        root.addView(composer, new LinearLayout.LayoutParams(-1, -2));
        if(state!=null){room=state.getString("room");roomName=state.getString("roomName");}
        if(session!=null && auth.supportsCloud()) {
            if(room==null) home(); else open(room,roomName);
        } else {
            body.addView(new ChatLobby(context).empty(true));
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
        body=null;status=null;messages=null;scroller=null;compose=null;composer=null;conversationHeader=null;
        busy=false;generation++;super.onDestroyView();
    }
    private void layout() {
        busy=false;generation++;
        body.removeAllViews();
        body.setPadding(dp(16), dp(16), dp(16), dp(16));
        report(0);
        conversationHeader.removeAllViews();
        conversationHeader.setVisibility(View.GONE);
        rendered = "";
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
        if(indicate) report(R.string.chat_loading);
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
                        report(R.string.chat_backend_missing);
                    else if(problem instanceof ChatApi.Failure && ((ChatApi.Failure)problem).unavailable)
                        report(R.string.chat_unavailable);
                    else report(R.string.chat_error);
                    return;
                }
                report(0);
                try { result.accept(output); }
                catch(JSONException failure) {report(R.string.chat_error);}
            });
        });
    }
    private void home() {
        room=null;roomName=null;layout();
        Context context = requireContext();
        ChatLobby lobby = new ChatLobby(context);
        body.addView(lobby.header(
                () -> request("list", args(), true, this::profile),
                () -> requireProfile(this::search),
                () -> requireProfile(this::createGroup),
                () -> { if (!busy) home(); }));
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        body.addView(list, new LinearLayout.LayoutParams(-1, -2));
        request("list",args(),true,result->{
            hasProfile=result.optJSONObject("profile")!=null;
            JSONArray rows=result.getJSONArray("rooms");
            if(rows.length()==0) {
                list.addView(lobby.empty(false));
                return;
            }
            for(int i=0;i<rows.length();i++){
                JSONObject item=rows.getJSONObject(i);
                String id=item.getString("id");
                String name=item.isNull("name") ? getString(R.string.chat_removed) : item.getString("name");
                if (i > 0) list.addView(lobby.divider());
                list.addView(lobby.room(name, () -> open(id,name)));
            }
        });
    }
    private void requireProfile(Runnable next) {
        if(busy) return;
        if(hasProfile) { next.run(); return; }
        request("list",args(),true,result->{
            if(result.optJSONObject("profile")!=null){ hasProfile=true;next.run();return; }
            report(R.string.chat_profile_first);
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
    private int dp(float amount) { return ChatBubble.dp(requireContext(), amount); }

    private int theme(int attr) { return ChatBubble.token(requireContext(), attr); }

    private int ink() { return theme(com.google.android.material.R.attr.colorOnSurface); }

    private int surface() { return theme(com.google.android.material.R.attr.colorSurface); }

    private void report(int label) {
        if (label == 0) {
            status.setText("");
            status.setVisibility(View.GONE);
        } else {
            status.setText(label);
            status.setPadding(dp(16), dp(6), dp(16), dp(6));
            status.setVisibility(View.VISIBLE);
        }
    }

    private View separator() {
        View line = new View(requireContext());
        line.setBackgroundColor(MaterialColors.layer(surface(), ink(), .13f));
        line.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
        return line;
    }

    private ImageButton action(int icon, int description, int fill, int tint, Runnable run) {
        ImageButton view = new ImageButton(requireContext());
        view.setImageResource(icon);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageTintList(ColorStateList.valueOf(tint));
        view.setBackground(ChatBubble.ripple(requireContext(), fill, tint, 24));
        view.setContentDescription(getString(description));
        androidx.appcompat.widget.TooltipCompat.setTooltipText(view, getString(description));
        view.setOnClickListener(v -> run.run());
        return view;
    }

    private void conversationBar(String id, String name) {
        Context context = requireContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(4), dp(4), dp(4), dp(4));
        row.setBackgroundColor(surface());
        row.addView(action(R.drawable.ic_back, R.string.chat_back, Color.TRANSPARENT, ink(), this::home),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = ChatBubble.text(context, name, 18, ink());
        title.setTypeface(null, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(6), 0, dp(6), 0);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton more = action(R.drawable.ic_chat_more, R.string.chat_menu, Color.TRANSPARENT, ink(), () -> {});
        more.setOnClickListener(v -> {
            PopupMenu options = new PopupMenu(context, v);
            options.getMenu().add(0, R.string.chat_reload, 0, R.string.chat_reload);
            options.getMenu().add(0, R.string.chat_info, 1, R.string.chat_info);
            options.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.string.chat_info) groupInfo(id);
                else if (!busy) { before = 0; loadMessages(true); }
                return true;
            });
            options.show();
        });
        row.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        conversationHeader.addView(row);
        conversationHeader.addView(separator());
        conversationHeader.setVisibility(View.VISIBLE);
    }

    private void setupComposer(String id) {
        Context context = requireContext();
        composer.setBackgroundColor(surface());
        composer.addView(separator());
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.BOTTOM);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        compose = new EditText(context);
        compose.setHint(R.string.chat_message_hint);
        compose.setTextColor(ink());
        compose.setHintTextColor(MaterialColors.layer(surface(), ink(), .76f));
        compose.setTextSize(16);
        compose.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        compose.setMaxLines(5);
        compose.setMinHeight(dp(48));
        compose.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        compose.setPadding(dp(15), dp(11), dp(15), dp(11));
        GradientDrawable fieldBackground = ChatBubble.shape(context, MaterialColors.layer(surface(), ink(), .05f), 23);
        fieldBackground.setStroke(dp(1), MaterialColors.layer(surface(), ink(), .20f));
        compose.setBackground(fieldBackground);
        row.addView(compose, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams send = new LinearLayout.LayoutParams(dp(48), dp(48));
        send.setMarginStart(dp(8));
        row.addView(action(R.drawable.ic_chat_send, R.string.chat_send,
                theme(com.google.android.material.R.attr.colorPrimary),
                theme(com.google.android.material.R.attr.colorOnPrimary), () -> {
                    String value = compose.getText().toString().trim();
                    if (value.isEmpty()) { compose.setError(getString(R.string.chat_required)); return; }
                    request("send", args("id", id, "text", value), true, result -> {
                        if (compose.getText().toString().trim().equals(value)) compose.setText("");
                        before = 0;
                        loadMessages(true);
                    });
                }), send);
        composer.addView(row);
        composer.setVisibility(View.VISIBLE);
    }

    private void open(String id,String name) {
        room=id;roomName=name;before=0;hasMore=false;layout();
        body.setPadding(dp(12), dp(4), dp(12), dp(10));
        conversationBar(id, name);
        Button older = button(body, R.string.chat_older, this::loadOlder);
        older.setVisibility(View.GONE);
        setupComposer(id);
        messages=new LinearLayout(requireContext());messages.setOrientation(LinearLayout.VERTICAL);messages.setTag(older);
        body.addView(messages);
        loadMessages(true);
    }
    private long anchor;
    private String rendered="";
    private void loadOlder() {
        if(!busy && hasMore && anchor>0){ before=anchor;loadMessages(true); }
    }
    private void loadMessages(boolean indicate) {
        request("messages",args("id",room,"before",before),indicate,r->{
            JSONArray values=r.getJSONArray("messages");
            String digest=room + ":" + before + ":" + values.toString();
            if(!indicate && digest.equals(rendered)) return;
            rendered=digest;
            boolean followLatest = before == 0 && (indicate
                    || body.getHeight() - scroller.getHeight() - scroller.getScrollY() <= dp(60));
            messages.removeAllViews();anchor=0;hasMore=values.length()==40;
            if(values.length()==0) messages.addView(line(getString(R.string.chat_no_messages)));
            Context context = requireContext();
            DateFormat clock = android.text.format.DateFormat.getTimeFormat(context);
            DateFormat date = android.text.format.DateFormat.getMediumDateFormat(context);
            ZoneId zone = ZoneId.systemDefault();
            LocalDate shownDay = null;
            for(int i=0;i<values.length();i++){
                JSONObject value=values.getJSONObject(i);
                if(i==0) anchor=value.getLong("sequence");
                boolean mine = value.optBoolean("mine");
                String author = value.isNull("sender") ? getString(R.string.chat_removed) : value.getString("sender");
                ZonedDateTime sent = ChatBubble.localTimestamp(value.optString("sentAt"), zone);
                Date instant = sent == null ? null : Date.from(sent.toInstant());
                if (sent != null && !sent.toLocalDate().equals(shownDay)) {
                    shownDay = sent.toLocalDate();
                    messages.addView(ChatBubble.day(context, date.format(instant)));
                }
                messages.addView(ChatBubble.message(context, mine, author, value.getString("text"),
                        instant == null ? "" : clock.format(instant)));
            }
            ((Button)messages.getTag()).setVisibility(hasMore ? View.VISIBLE : View.GONE);
            if (followLatest) {
                int pageEpoch=generation;
                scroller.post(()->{
                    if (scroller!=null && pageEpoch==generation)
                        scroller.scrollTo(0, Math.max(0, body.getHeight()-scroller.getHeight()));
                });
            } else if (indicate && before > 0) {
                scroller.scrollTo(0, 0);
            }
        });
    }
    private void groupInfo(String id) {
        request("room",args("id",id),true,result->{
            if(!result.optBoolean("group")){ report(R.string.chat_direct);return; }
            LinearLayout content=new LinearLayout(requireContext());content.setOrientation(LinearLayout.VERTICAL);
            content.addView(line(getString(R.string.chat_id,id)));
            button(content,R.string.chat_copy_id,()->copy(id));
            boolean owner=result.optBoolean("owner");
            if(owner) {
                EditText invite=field(content,R.string.chat_invite_hint,64);
                JSONArray members=result.getJSONArray("members");
                button(content,R.string.chat_invite,()->request("invite",args("id",id,"person",invite.getText().toString().trim()),true,r->{
                    invite.setText("");report(R.string.chat_invited);
                }));
                button(content,R.string.chat_remove_member,()->request("remove",args("id",id,"person",invite.getText().toString().trim()),true,r->{
                    invite.setText("");report(R.string.chat_member_removed);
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
