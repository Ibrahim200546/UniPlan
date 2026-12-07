package kz.uniplan.app.ui.chat;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.net.Uri;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.Editable;
import android.text.TextWatcher;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.KeyEvent;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.appcompat.widget.PopupMenu;
import com.google.android.material.color.MaterialColors;
import java.text.DateFormat;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import kz.uniplan.app.data.chat.ChatAttachmentFiles;
import kz.uniplan.app.data.chat.ChatShareData;
import kz.uniplan.app.data.exams.ExamStore;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.schedule.ScheduleImport;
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
import kz.uniplan.app.data.chat.ChatMemory;
import kz.uniplan.app.data.chat.ChatPhotos;

/** No messages or search results are persisted on the device. */
public final class ChatFragment extends Fragment {
    private interface Result { void accept(JSONObject value) throws JSONException; }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService worker, pageWorker, wallpaperWorker, avatarWorker;
    private ImageView wallpaper;
    private String pickerUid, pickerRoom;
    private final ActivityResultLauncher<String> photoPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::pickedPhoto);
    private ExecutorService attachmentWorker;
    private AttachmentScope pendingFileSource;
    private FileToSave pendingFileSave;
    private boolean attaching;
    private final ActivityResultLauncher<String[]> filePicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::pickedAttachment);
    private final ActivityResultLauncher<String> saveFilePicker =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"), this::saveAttachment);
    private static final ChatMemory memory = new ChatMemory();
    private static AuthRepository observedAuth;
    private static final Observer<AuthRepository.Session> forgetOnAuthChange =
            ignored -> memory.bind(observedAuth.current());
    private long pageVersion;
    private boolean pageLoading;
    private AuthRepository auth;
    private AuthRepository.Session session;
    private ChatApi api;
    private LinearLayout body, messages, composer, conversationHeader;
    private TextView status;
    private ScrollView scroller;
    private EditText compose;
    private String room, roomName;
    private boolean busy, hasMore;
    private LobbyState lobbyState;
    private OnBackPressedCallback lobbyBack;
    private long before;
    private static final long REFRESH_MS=5000;
    private int generation;
    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            if(body==null || !isResumed()) return;
            refreshLatestIfDue();
            ui.postDelayed(this,REFRESH_MS);
        }
    };
    @Override public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
        Context context=requireContext();
        auth=UniPlanApp.get(context).auth();
        session=auth.current();
        if (observedAuth != auth) {
            if (observedAuth != null) observedAuth.session().removeObserver(forgetOnAuthChange);
            observedAuth = auth;
            auth.session().observeForever(forgetOnAuthChange);
        }
        memory.bind(session);
        api=new ChatApi(auth);
        worker=Executors.newSingleThreadExecutor();
        pageWorker=Executors.newSingleThreadExecutor();
        wallpaperWorker=Executors.newSingleThreadExecutor();
        avatarWorker=Executors.newSingleThreadExecutor();
        attachmentWorker=Executors.newSingleThreadExecutor();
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

        FrameLayout chatViewport = new FrameLayout(context);
        wallpaper = new ImageView(context);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        boolean glass = ChatBubble.glass(context);
        wallpaper.setImageAlpha(glass ? ChatBubble.glassWallpaperAlpha(context) : 75);
        wallpaper.setBackgroundColor(glass ? ChatBubble.glassWallpaperBase(context) : surface());
        wallpaper.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        wallpaper.setVisibility(View.GONE);
        chatViewport.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        scroller=new ScrollView(context);
        chatViewport.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        root.addView(chatViewport,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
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
        if(state!=null){
            room=state.getString("room");roomName=state.getString("roomName");
            pickerUid=state.getString("chatPickerUid");pickerRoom=state.getString("chatPickerRoom");
        }
        if(session!=null && auth.supportsCloud()) {
            if(room==null) home(); else open(room,roomName);
        } else {
            body.addView(new ChatLobby(context).empty(true));
        }
        return root;
    }
    @Override public void onViewCreated(View view, Bundle state) {
        super.onViewCreated(view, state);
        lobbyBack = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                if (lobbyState != null) lobbyState.back();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), lobbyBack);
        if (lobbyState != null) lobbyState.updateBack();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);out.putString("room",room);out.putString("roomName",roomName);
        out.putString("chatPickerUid",pickerUid);out.putString("chatPickerRoom",pickerRoom);
    }
    @Override public void onResume() {
        super.onResume();
        refreshLatestIfDue();
        ui.postDelayed(refresh, REFRESH_MS);
    }
    @Override public void onPause() { ui.removeCallbacks(refresh); super.onPause(); }
    @Override public void onDestroyView() {
        clearLobby();
        lobbyBack = null;
        worker.shutdownNow();pageWorker.shutdownNow();wallpaperWorker.shutdownNow();avatarWorker.shutdownNow();attachmentWorker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        wallpaper=null;
        body=null;status=null;messages=null;scroller=null;compose=null;composer=null;conversationHeader=null;
        busy=false;pageLoading=false;attaching=false;generation++;super.onDestroyView();
    }
    private void clearLobby() {
        if (lobbyState != null) lobbyState.dispose();
        lobbyState = null;
        if (lobbyBack != null) lobbyBack.setEnabled(false);
    }

    private void layout() {
        clearLobby();
        busy=false;pageLoading=false;attaching=false;generation++;
        body.removeAllViews();
        showWallpaper(null);
        body.setFocusableInTouchMode(false);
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
        request(op, args, indicate, null, result);
    }

    private void request(String op,JSONObject args,boolean indicate,Runnable recordSuccess,Result result) {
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
                if (auth.current() != expected) return;
                if (problem == null && recordSuccess != null) recordSuccess.run();
                if (body == null || generation != epoch) return;
                busy=false;
                try {
                    if(problem!=null) {
                        if ("send".equals(op) && accessDenied(problem)) {
                            forgetRoom();
                        } else reportError(problem);
                        return;
                    }
                    if ("direct".equals(op) || "group".equals(op) || "join".equals(op) || "leave".equals(op))
                        memory.invalidateLobby(expected);
                    report(0);
                    try { result.accept(output); }
                    catch(JSONException failure) {report(R.string.chat_error);}
                } finally {
                    if (lobbyState != null) lobbyState.onIdle();
                }
            });
        });
    }
    private static boolean accessDenied(Exception error) {
        return error instanceof ChatApi.Failure && ((ChatApi.Failure)error).accessDenied;
    }

    private void reportError(Exception error) {
        if (error instanceof ChatApi.Failure && ((ChatApi.Failure)error).missingBackend)
            report(R.string.chat_backend_missing);
        else if (error instanceof ChatApi.Failure && ((ChatApi.Failure)error).unavailable)
            report(R.string.chat_unavailable);
        else report(R.string.chat_error);
    }

    private void forgetRoom() {
        memory.evict(session, room);
        // Do not leave stale messages or a draft visible after membership was rejected.
        home();
        report(R.string.chat_unavailable);
    }

    private void home() {
        room=null;roomName=null;layout();
        lobbyState = new LobbyState();
        ChatMemory.Page cached = memory.lobby(session);
        if (cached != null) {
            try { lobbyState.showRooms(new JSONObject(cached.payload)); }
            catch (JSONException failure) { cached = null; }
        }
        if (cached == null || !cached.isFresh(SystemClock.elapsedRealtime(), REFRESH_MS))
            lobbyState.loadRooms(null, cached == null);
    }

    private void copy(String value) {
        ClipboardManager clip=(ClipboardManager)requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if(clip!=null) clip.setPrimaryClip(ClipData.newPlainText(getString(R.string.chat),value));
    }

    private enum Panel { NONE, PROFILE, GROUP }

    /** Ephemeral UI state: former search/profile/group pages all stay in the chat lobby. */
    private final class LobbyState {
        private final ChatLobby lobby = new ChatLobby(requireContext());
        private final ChatLobby.Header header;
        private final LinearLayout panelHost = column();
        private final LinearLayout rooms = column();
        private final LinearLayout results = column();
        private final Runnable debounce = () -> submitSearch(false);
        private Panel panel = Panel.NONE;
        private JSONObject profile;
        private boolean profileLoaded, waitingSearch;
        private int queryRevision;
        private View searchLoading;
        private ImageView ownPortrait;
        private Bitmap avatar;

        LobbyState() {
            header = lobby.header(this::toggleProfile, this::toggleGroup, this::reload);
            body.addView(header.view);
            body.addView(panelHost);
            body.addView(results);
            body.addView(rooms);
            panelHost.setVisibility(View.GONE);
            results.setVisibility(View.GONE);
            body.setFocusableInTouchMode(true);
            body.requestFocus();
            header.setPanels(false, false, false);
            header.search.setOnFocusChangeListener((v, focused) -> {
                if (focused && panel != Panel.NONE) showPanel(Panel.NONE, null);
            });
            header.search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                    queryRevision++;
                    waitingSearch = false;
                    ui.removeCallbacks(debounce);
                    header.clear.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                    results.removeAllViews();
                    updateVisibleList();
                    if (validQuery(query())) ui.postDelayed(debounce, 330);
                }
                @Override public void afterTextChanged(Editable text) {}
            });
            header.search.setOnEditorActionListener((v, action, event) -> {
                boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                if (action != EditorInfo.IME_ACTION_SEARCH && !enter) return false;
                if (!enter || event.getAction() == KeyEvent.ACTION_DOWN) {
                    ui.removeCallbacks(debounce);
                    submitSearch(true);
                }
                return true;
            });
            updateBack();
        }

        private LinearLayout column() {
            LinearLayout layout = new LinearLayout(requireContext());
            layout.setOrientation(LinearLayout.VERTICAL);
            return layout;
        }

        private boolean isActive() { return lobbyState == this; }

        private String query() { return header.search.getText().toString().trim(); }

        private boolean validQuery(String query) {
            return query.codePointCount(0, query.length()) >= 2;
        }

        void dispose() {
            ui.removeCallbacks(debounce);
            header.close();
        }

        void updateBack() {
            if (lobbyBack != null) lobbyBack.setEnabled(panel != Panel.NONE || header.search.length() > 0);
        }

        void back() {
            if (panel != Panel.NONE) closePanel();
            else {
                hideKeyboard();
                header.search.setText("");
            }
        }

        private void hideKeyboard() {
            if (getContext() == null || body == null) return;
            InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(body.getWindowToken(), 0);
            body.requestFocus();
        }

        private void updateVisibleList() {
            boolean searching = validQuery(query());
            rooms.setVisibility(panel == Panel.NONE && !searching ? View.VISIBLE : View.GONE);
            results.setVisibility(panel == Panel.NONE && searching ? View.VISIBLE : View.GONE);
            updateBack();
        }

        private void reload() {
            if (busy) return;
            if (panel == Panel.NONE && validQuery(query())) submitSearch(false);
            else loadRooms(null);
        }

        void loadRooms(Runnable after) { loadRooms(after, true); }

        void loadRooms(Runnable after, boolean loading) {
            request("list", args(), loading, response -> {
                showRooms(response);
                memory.saveLobby(session, response.toString(), SystemClock.elapsedRealtime());
                if (after != null) after.run();
            });
        }

        private void showRooms(JSONObject response) throws JSONException {
            profile = response.optJSONObject("profile");
            profileLoaded = true;
            JSONArray rows = response.getJSONArray("rooms");
            rooms.removeAllViews();
            if (rows.length() == 0) rooms.addView(lobby.empty(false));
            for (int i=0; i<rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String id = row.getString("id");
                String name = row.isNull("name") ? getString(R.string.chat_removed) : row.getString("name");
                if (i > 0) rooms.addView(lobby.divider());
                rooms.addView(lobby.room(name, () -> {
                    hideKeyboard();
                    open(id, name);
                }));
            }
        }

        void onIdle() {
            if (!busy && searchLoading != null) {
                results.removeView(searchLoading);
                searchLoading = null;
            }
            if (waitingSearch && !busy && panel == Panel.NONE) submitSearch(false);
        }

        private void submitSearch(boolean explicit) {
            if (!isActive() || panel != Panel.NONE) return;
            String query = query();
            if (!validQuery(query)) {
                if (explicit) header.search.setError(getString(R.string.chat_query_short));
                return;
            }
            if (explicit) hideKeyboard();
            if (busy) { waitingSearch = true; return; }
            waitingSearch = false;
            final int revision = queryRevision;
            if (results.getChildCount() == 0) {
                searchLoading = lobby.summary(R.string.chat_loading);
                results.addView(searchLoading);
            }
            request("search", args("query", query), false, response -> {
                if (revision != queryRevision) return; // Ignore results for text the user already replaced.
                results.removeAllViews();
                JSONArray rows = response.getJSONArray("results");
                if (rows.length() == 0) results.addView(lobby.summary(R.string.chat_no_matches));
                for (int i=0; i<rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    String id = row.getString("id"), name = row.getString("name");
                    boolean group = "group".equals(row.getString("type"));
                    String studyGroup = row.optString("studyGroup", "");
                    String display = studyGroup.isEmpty() ? name : getString(R.string.chat_member_row, name, studyGroup);
                    String label = getString(group ? R.string.chat_group_result : R.string.chat_person_result, display);
                    if (i > 0) results.addView(lobby.divider());
                    results.addView(lobby.room(label, name, () -> selectSearchResult(id, name, group)));
                }
            });
        }

        private void selectSearchResult(String id, String name, boolean group) {
            if (busy) return;
            if (!profileLoaded) {
                loadRooms(() -> selectSearchResult(id, name, group));
                return;
            }
            hideKeyboard();
            if (profile == null) {
                report(R.string.chat_profile_first);
                showProfile(false);
                return;
            }
            if (group) {
                new AlertDialog.Builder(requireContext()).setTitle(name).setMessage(R.string.chat_join_confirm)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.chat_join, (d,w) ->
                                request("join", args("id", id), true, response -> open(id, name))).show();
            } else request("direct", args("id", id), true, response -> open(response.getString("id"), name));
        }

        private void toggleProfile() {
            if (panel == Panel.PROFILE) { closePanel(); return; }
            if (busy) return;
            report(0);
            if (profileLoaded) showProfile(false);
            else loadRooms(() -> showProfile(false));
        }

        private void toggleGroup() {
            if (panel == Panel.GROUP) { closePanel(); return; }
            if (busy) return;
            report(0);
            if (profileLoaded) showGroupOrProfile();
            else loadRooms(this::showGroupOrProfile);
        }

        private void showGroupOrProfile() {
            if (profile != null) showGroup();
            else {
                report(R.string.chat_profile_first);
                showProfile(true);
            }
        }

        private void closePanel() {
            hideKeyboard();
            showPanel(Panel.NONE, null);
            if (!busy && !attaching) report(0);
            onIdle();
        }

        private void showPanel(Panel next, View content) {
            if (next != Panel.NONE) hideKeyboard();
            if (body.isLaidOut()) {
                TransitionSet motion = new TransitionSet();
                motion.addTransition(new ChangeBounds());
                motion.addTransition(new Fade());
                motion.setDuration(190);
                TransitionManager.beginDelayedTransition(body, motion);
            }
            panel = next;
            panelHost.removeAllViews();
            if (content != null) panelHost.addView(content);
            panelHost.setVisibility(content == null ? View.GONE : View.VISIBLE);
            header.setPanels(next == Panel.GROUP, next == Panel.PROFILE, body.isLaidOut());
            updateVisibleList();
            if (next == Panel.NONE) onIdle();
        }

        private void showProfile(boolean thenGroup) {
            LinearLayout form = lobby.panel(R.string.chat_profile);
            ownPortrait = portrait(64);
            LinearLayout.LayoutParams portraitSize = new LinearLayout.LayoutParams(dp(64), dp(64));
            portraitSize.topMargin = dp(10);
            form.addView(ownPortrait, portraitSize);
            updateAvatar(avatar);
            if (profile != null) {
                lobby.panelLabel(form, getString(R.string.chat_photo_visibility));
                lobby.panelAction(form, R.string.chat_photo_choose, false, () -> choosePhoto(null));
                lobby.panelAction(form, R.string.chat_photo_remove, false, () ->
                        new AlertDialog.Builder(requireContext())
                                .setMessage(R.string.chat_photo_remove_confirm)
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(R.string.chat_photo_remove, (d, w) -> changeAvatar(null))
                                .show());
                loadAvatar(ownPortrait, null, this);
            } else {
                lobby.panelLabel(form, getString(R.string.chat_photo_requires_profile));
            }
            EditText name = lobby.field(form, R.string.chat_display_name, 80);
            EditText studyGroup = lobby.field(form, R.string.chat_study_group, 60);
            name.setText(profile != null ? profile.optString("name") : session.displayName);
            if (profile != null) studyGroup.setText(profile.optString("studyGroup", ""));
            CheckBox listed = lobby.checkbox(form, R.string.chat_list_profile,
                    profile != null && profile.optBoolean("listed"));
            if (profile != null) {
                String publicId = profile.optString("id", "");
                if (!publicId.isEmpty()) {
                    lobby.panelLabel(form, getString(R.string.chat_id, publicId));
                    lobby.panelAction(form, R.string.chat_copy_id, false, () -> copy(publicId));
                }
            }
            lobby.panelAction(form, R.string.chat_save, true, () -> {
                if (busy) return;
                String value = name.getText().toString().trim();
                if (value.isEmpty()) { name.setError(getString(R.string.chat_required));return; }
                hideKeyboard();
                request("profile", args("name", value, "studyGroup", studyGroup.getText().toString().trim(),
                        "listed", listed.isChecked()), true, ignored -> {
                    // The save response contains no profile ID; get it from the normal list RPC.
                    boolean reopenGroup = thenGroup && panel == Panel.PROFILE;
                    profileLoaded = false;
                    loadRooms(() -> {
                        if (reopenGroup && panel == Panel.PROFILE && profile != null) showGroup();
                        else if (panel == Panel.PROFILE) closePanel();
                        if (!busy) report(R.string.chat_profile_saved);
                    });
                });
            });
            if (profile != null) kz.uniplan.app.push.ChatNotificationControl.addTo(ChatFragment.this, form);
            showPanel(Panel.PROFILE, form);
        }

        private void updateAvatar(Bitmap bitmap) {
            avatar = bitmap;
            if (ownPortrait == null) return;
            if (bitmap != null) {
                ownPortrait.setImageTintList(null);
                ownPortrait.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ownPortrait.setImageBitmap(bitmap);
            } else {
                ownPortrait.setImageResource(R.drawable.ic_profile);
                ownPortrait.setImageTintList(ColorStateList.valueOf(ink()));
                ownPortrait.setScaleType(ImageView.ScaleType.CENTER);
            }
        }

        private void showGroup() {
            LinearLayout form = lobby.panel(R.string.chat_create_group);
            EditText name = lobby.field(form, R.string.chat_group_name, 80);
            CheckBox listed = lobby.checkbox(form, R.string.chat_list_group, false);
            lobby.panelAction(form, R.string.chat_create_group, true, () -> {
                if (busy) return;
                String value = name.getText().toString().trim();
                if (value.isEmpty()) { name.setError(getString(R.string.chat_required));return; }
                hideKeyboard();
                request("group", args("name", value, "listed", listed.isChecked()), true,
                        response -> open(response.getString("id"), value));
            });
            showPanel(Panel.GROUP, form);
        }
    }

    private boolean photoSessionActive(AuthRepository.Session expected) {
        return body != null && auth.current() == expected && expected != null;
    }

    private void choosePhoto(String roomId) {
        if (!photoSessionActive(session)) return;
        pickerUid = session.uid;
        pickerRoom = roomId;
        try {
            photoPicker.launch("image/*");
        } catch (android.content.ActivityNotFoundException failure) {
            pickerUid = null;pickerRoom = null;
            report(R.string.chat_photo_error);
        }
    }

    private void pickedPhoto(Uri uri) {
        String uid = pickerUid, roomId = pickerRoom;
        pickerUid = null;pickerRoom = null;
        if (uri == null || !photoSessionActive(session) || !session.uid.equals(uid)) return;
        if (roomId == null) changeAvatar(uri);
        else changeWallpaper(roomId, uri);
    }

    private void showWallpaper(Bitmap bitmap) {
        if (wallpaper == null) return;
        wallpaper.setImageBitmap(bitmap);
        wallpaper.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
    }

    private void readWallpaper(String roomId) {
        Context context = requireContext().getApplicationContext();
        AuthRepository.Session expected = session;
        wallpaperWorker.execute(() -> {
            Bitmap bitmap = ChatPhotos.wallpaper(context, expected.uid, roomId);
            ui.post(() -> {
                if (photoSessionActive(expected) && roomId.equals(room)) showWallpaper(bitmap);
                else if (bitmap != null) bitmap.recycle();
            });
        });
    }

    private void changeWallpaper(String roomId, Uri chosen) {
        if (!photoSessionActive(session)) return;
        Context context = requireContext().getApplicationContext();
        AuthRepository.Session expected = session;
        AuthRepository repository = auth;
        wallpaperWorker.execute(() -> {
            Bitmap bitmap = null;
            boolean failed = false;
            try {
                if (repository.current() != expected) return;
                byte[] jpeg = chosen == null ? null
                        : ChatPhotos.picked(context.getContentResolver(), chosen, ChatPhotos.Kind.WALLPAPER);
                if (repository.current() != expected) return;
                ChatPhotos.saveWallpaper(context, expected.uid, roomId, jpeg);
                if (jpeg != null) bitmap = ChatPhotos.wallpaper(context, expected.uid, roomId);
            } catch (Exception invalid) { failed = true; }
            Bitmap image = bitmap;
            boolean error = failed;
            ui.post(() -> {
                if (photoSessionActive(expected) && roomId.equals(room)) {
                    if (error) report(R.string.chat_photo_error);
                    else showWallpaper(image);
                } else if (image != null) image.recycle();
            });
        });
    }

    private void changeAvatar(Uri chosen) {
        if (!photoSessionActive(session)) return;
        Context context = requireContext().getApplicationContext();
        AuthRepository.Session expected = session;
        ChatApi client = api;
        avatarWorker.execute(() -> {
            Bitmap bitmap = null;
            boolean failed = false;
            try {
                byte[] jpeg = chosen == null ? null
                        : ChatPhotos.picked(context.getContentResolver(), chosen, ChatPhotos.Kind.AVATAR);
                client.photo(expected, "set", null, jpeg);
                bitmap = ChatPhotos.avatar(jpeg);
            } catch (Exception invalid) { failed = true; }
            Bitmap image = bitmap;
            boolean error = failed;
            ui.post(() -> {
                if (!photoSessionActive(expected) || lobbyState == null) {
                    if (image != null) image.recycle();
                    return;
                }
                if (error) report(R.string.chat_photo_error);
                else {
                    lobbyState.updateAvatar(image);
                    report(R.string.chat_photo_saved);
                }
            });
        });
    }

    private void loadAvatar(ImageView image, String roomId, LobbyState profileOwner) {
        AuthRepository.Session expected = session;
        ChatApi client = api;
        avatarWorker.execute(() -> {
            Bitmap bitmap;
            try { bitmap = ChatPhotos.avatar(client.photo(expected, roomId == null ? "self" : "peer", roomId, null)); }
            catch (Exception unavailable) { return; } // Normal chat works if photos aren't provisioned.
            ui.post(() -> {
                if (!photoSessionActive(expected) || (roomId != null &&
                        (!roomId.equals(room) || !image.isAttachedToWindow()))
                        || (profileOwner != null && lobbyState != profileOwner)) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (profileOwner != null) profileOwner.updateAvatar(bitmap);
                else {
                    image.setImageBitmap(bitmap);
                    image.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
                }
            });
        });
    }

    private ImageView portrait(int size) {
        ImageView image = new ImageView(requireContext());
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(ChatBubble.shape(requireContext(),
                theme(com.google.android.material.R.attr.colorPrimaryContainer), size / 2));
        image.setClipToOutline(true);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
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
        ImageView peerPhoto = portrait(40);
        peerPhoto.setVisibility(View.GONE);
        row.addView(peerPhoto, new LinearLayout.LayoutParams(dp(40), dp(40)));
        loadAvatar(peerPhoto, id, null);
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
            options.getMenu().add(0, R.string.chat_wallpaper_choose, 2, R.string.chat_wallpaper_choose);
            if (wallpaper.getVisibility() == View.VISIBLE)
                options.getMenu().add(0, R.string.chat_wallpaper_reset, 3, R.string.chat_wallpaper_reset);
            options.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.string.chat_info) groupInfo(id);
                else if (item.getItemId() == R.string.chat_wallpaper_choose) choosePhoto(id);
                else if (item.getItemId() == R.string.chat_wallpaper_reset) changeWallpaper(id, null);
                else if (!busy) fetchPage(0, true, false);
                return true;
            });
            options.show();
        });
        row.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        conversationHeader.addView(row);
        conversationHeader.addView(separator());
        conversationHeader.setVisibility(View.VISIBLE);
    }

    private record AttachmentScope(AuthRepository.Session session, String room, int generation) {}
    private record FileToSave(AttachmentScope scope, String name, String path, int size) {}
    private static final class FileSizeException extends IOException {}
    private interface Transfer<T> { T run() throws Exception; }

    private AttachmentScope attachmentScope() { return new AttachmentScope(session,room,generation); }
    private boolean attachmentActive(AttachmentScope scope) {
        return scope != null && body != null && scope.session != null && auth.current() == scope.session
                && java.util.Objects.equals(scope.room, room) && scope.room != null && generation == scope.generation;
    }

    private <T> void transfer(AttachmentScope scope, Transfer<T> operation, java.util.function.Consumer<T> success) {
        if (!attachmentActive(scope) || attaching) return;
        attaching = true;
        report(R.string.chat_attach_loading);
        attachmentWorker.execute(() -> {
            T value = null;
            Exception error = null;
            try { value = operation.run(); }
            catch (Exception failure) { error = failure; }
            T result = value;
            Exception problem = error;
            ui.post(() -> {
                if (!attachmentActive(scope)) return;
                attaching = false;
                if (problem == null) { report(0); success.accept(result); }
                else if (problem instanceof FileSizeException) report(R.string.chat_attach_limit);
                else if (problem instanceof ChatApi.Failure && ((ChatApi.Failure)problem).missingBackend)
                    report(R.string.chat_backend_missing);
                else report(R.string.chat_attach_error);
            });
        });
    }

    private void attachMenu() {
        if (attaching || pendingFileSource != null || pendingFileSave != null) return;
        AttachmentScope scope = attachmentScope();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.chat_attach_title)
                .setItems(new CharSequence[]{getText(R.string.chat_attach_file),getText(R.string.chat_attach_data)},
                        (d,which)->{
                            if (!attachmentActive(scope)) return;
                            if (which == 0) {
                                pendingFileSource = scope;
                                try { filePicker.launch(new String[]{"*/*"}); }
                                catch (android.content.ActivityNotFoundException missing) {
                                    pendingFileSource = null; report(R.string.chat_attach_error);
                                }
                            } else new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                                    .setTitle(R.string.chat_attach_data)
                                    .setItems(new CharSequence[]{getText(R.string.chat_attach_schedule),getText(R.string.chat_attach_exams)},
                                            (d2,data)->prepareSharedData(scope,data==0 ? ChatShareData.SCHEDULE : ChatShareData.EXAMS))
                                    .setNegativeButton(R.string.chat_attach_cancel,null).show();
                        })
                .setNegativeButton(R.string.chat_attach_cancel,null).show();
    }

    private void pickedAttachment(Uri uri) {
        AttachmentScope scope = pendingFileSource;
        pendingFileSource = null;
        if (uri == null || !"content".equals(uri.getScheme()) || !attachmentActive(scope)) return;
        Context ctx = requireContext().getApplicationContext();
        transfer(scope, () -> ChatAttachmentMenu.fileName(ctx.getContentResolver(),uri), name ->
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.chat_attach_file)
                        .setMessage(getString(R.string.chat_attach_file_confirm,name))
                        .setNegativeButton(R.string.chat_attach_cancel,null)
                        .setPositiveButton(R.string.chat_attach_send,(d,w)->sendFile(scope,ctx,uri,name))
                        .show());
    }

    private void sendFile(AttachmentScope scope, Context ctx, Uri uri, String name) {
        ChatApi client = api;
        transfer(scope, () -> {
            File local = File.createTempFile("chat-out-", ".part", ctx.getCacheDir());
            String path = null;
            try {
                long size;
                try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(local)) {
                    if (in == null) throw new IOException("No file");
                    try { size = ChatAttachmentFiles.copy(in, out, ChatShareData.FILE_LIMIT); }
                    catch (ChatAttachmentFiles.LimitExceeded sizeError) { throw new FileSizeException(); }
                }
                if (size <= 0) throw new FileSizeException();
                path = client.share(scope.session,"reserve_file",args("id",scope.room,"name",name,"size",size)).getString("path");
                client.upload(scope.session,scope.room,path,local);
                client.share(scope.session,"send_file",args("id",scope.room,"path",path));
                return true;
            } catch (Exception error) {
                if (path != null) {
                    try {
                        // DELETE policy permits only a draft; an already published upload stays intact.
                        client.deleteDraft(scope.session,scope.room,path);
                        client.share(scope.session,"cancel_file",args("id",scope.room,"path",path));
                    } catch (Exception cleanup) { /* Draft quota and expiry are enforced by the server. */ }
                }
                throw error;
            } finally { local.delete(); }
        }, ignored -> attachmentSent(scope));
    }

    private void attachmentSent(AttachmentScope scope) {
        memory.invalidateLobby(scope.session);
        memory.invalidateLatest(scope.session,scope.room);
        if (attachmentActive(scope)) fetchPage(0,true,true);
    }

    private void prepareSharedData(AttachmentScope scope, String kind) {
        if (!attachmentActive(scope) || attaching) return;
        Context ctx = requireContext().getApplicationContext();
        if (ChatShareData.SCHEDULE.equals(kind)) {
            UniPlanApp.get(ctx).data().shareSchedule(scope.session,(entries,error)->{
                if (!attachmentActive(scope)) return;
                if (error != null || entries == null) {report(R.string.chat_attach_error);return;}
                try { confirmSharedData(scope,kind,ChatShareData.schedule(entries),entries,List.of()); }
                catch (JSONException invalid) { report(R.string.chat_attach_data_limit); }
            });
        } else {
            transfer(scope,()->new ExamStore(ctx,scope.session.uid).read(),exams->{
                try { confirmSharedData(scope,kind,ChatShareData.exams(exams),List.of(),exams); }
                catch (JSONException invalid) { report(R.string.chat_attach_data_limit); }
            });
        }
    }

    private void confirmSharedData(AttachmentScope scope, String kind, JSONArray rows,
                                   List<ScheduleImport.Entry> schedule, List<ExamSchedule.Exam> exams) {
        ChatApi client = api;
        ChatAttachmentMenu.preview(requireContext(),kind,schedule,exams,true,()->
                transfer(scope,()->client.share(scope.session,"send_data",args("id",scope.room,"kind",kind,"rows",rows)),
                        ignored->attachmentSent(scope)));
    }

    private void previewReceivedData(AttachmentScope scope, String kind, long sequence) {
        ChatApi client = api;
        transfer(scope,()->{
            JSONObject shared = client.share(scope.session,"get_data",args("id",scope.room,"sequence",sequence));
            if (!kind.equals(shared.getString("kind"))) throw new IOException("Unexpected attachment type");
            JSONArray rows = shared.getJSONArray("rows");
            return ChatShareData.SCHEDULE.equals(kind)
                    ? new SharedPreview(ChatShareData.decodeSchedule(rows),List.of())
                    : new SharedPreview(List.of(),ChatShareData.decodeExams(rows));
        }, preview->ChatAttachmentMenu.preview(requireContext(),kind,preview.schedule,preview.exams,false,
                ()->addReceivedData(scope,kind,preview)));
    }

    private record SharedPreview(List<ScheduleImport.Entry> schedule, List<ExamSchedule.Exam> exams) {}

    private void addReceivedData(AttachmentScope scope, String kind, SharedPreview data) {
        if (!attachmentActive(scope) || attaching) return;
        Context ctx = requireContext();
        if (ChatShareData.SCHEDULE.equals(kind)) {
            attaching = true;
            report(R.string.chat_attach_loading);
            UniPlanApp.get(ctx).data().importSharedSchedule(scope.session,data.schedule,(outcome,error)->{
                if (!attachmentActive(scope)) return;
                attaching = false;
                if (error != null || outcome == null) report(R.string.chat_attach_error);
                else reportAttachmentCount(outcome.added,outcome.duplicates);
            });
        } else {
            try {
                ExamStore store = new ExamStore(ctx,scope.session.uid);
                List<ExamSchedule.Exam> existing = store.read();
                // Existing records win if time and title match, preserving the destination's room.
                List<ExamSchedule.Exam> merged = ExamSchedule.merge(data.exams, existing);
                if (!attachmentActive(scope)) return;
                if (merged.size() > existing.size()) store.write(merged);
                int added = Math.max(0,merged.size() - existing.size());
                reportAttachmentCount(added,data.exams.size()-added);
            } catch (IllegalArgumentException full) { report(R.string.chat_attach_exam_full); }
            catch (RuntimeException failed) { report(R.string.chat_attach_error); }
        }
    }

    private void reportAttachmentCount(int added,int repeats) {
        report(0);
        Toast.makeText(requireContext(),getString(R.string.chat_attach_count,added,repeats),Toast.LENGTH_LONG).show();
    }

    private void chooseSaveAttachment(FileToSave file) {
        if (!attachmentActive(file.scope) || attaching || pendingFileSave != null || pendingFileSource != null) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.chat_attach_title)
                .setMessage(getString(R.string.chat_attach_save_confirm,file.name))
                .setNegativeButton(R.string.chat_attach_cancel,null)
                .setPositiveButton(R.string.chat_attach_save,(d,w)->{
                    if (!attachmentActive(file.scope)) return;
                    pendingFileSave = file;
                    try { saveFilePicker.launch(file.name); }
                    catch (android.content.ActivityNotFoundException missing) {
                        pendingFileSave = null;report(R.string.chat_attach_error);
                    }
                }).show();
    }

    private void saveAttachment(Uri uri) {
        FileToSave file = pendingFileSave;
        pendingFileSave = null;
        if (file == null || uri == null || !"content".equals(uri.getScheme()) || !attachmentActive(file.scope)) return;
        ChatApi client = api;
        Context ctx = requireContext().getApplicationContext();
        transfer(file.scope,()->{
            File local = File.createTempFile("chat-in-", ".part", ctx.getCacheDir());
            try {
                client.download(file.scope.session,file.scope.room,file.path,file.size,local);
                if (auth.current() != file.scope.session) throw new IOException("Session changed");
                try (InputStream in = new FileInputStream(local);
                     OutputStream out = ctx.getContentResolver().openOutputStream(uri,"wt")) {
                    if (out == null) throw new IOException("Cannot save");
                    if (ChatAttachmentFiles.copy(in,out,file.size) != file.size) throw new IOException("Download changed");
                }
                return true;
            } catch (Exception failure) {
                // ACTION_CREATE_DOCUMENT just created this file; best effort remove an incomplete result.
                try { android.provider.DocumentsContract.deleteDocument(ctx.getContentResolver(),uri); }
                catch (Exception ignored) {}
                throw failure;
            } finally { local.delete(); }
        }, ignored -> Toast.makeText(requireContext(),R.string.chat_attach_saved,Toast.LENGTH_SHORT).show());
    }

    private void setupComposer(String id) {
        Context context = requireContext();
        boolean glass = ChatBubble.glass(context);
        composer.setBackgroundColor(surface());
        composer.addView(separator());
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.BOTTOM);
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams paperclip = new LinearLayout.LayoutParams(dp(48), dp(48));
        paperclip.setMarginEnd(dp(4));
        row.addView(action(R.drawable.ic_chat_attach, R.string.chat_attach_title, Color.TRANSPARENT, ink(), this::attachMenu), paperclip);
        compose = new EditText(context);
        compose.setHint(R.string.chat_message_hint);
        compose.setTextColor(ink());
        compose.setHintTextColor(glass ? ChatBubble.glassMuted(context) : MaterialColors.layer(surface(), ink(), .76f));
        compose.setTextSize(16);
        compose.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        compose.setMaxLines(5);
        compose.setMinHeight(dp(48));
        compose.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        compose.setPadding(dp(15), dp(11), dp(15), dp(11));
        GradientDrawable fieldBackground = ChatBubble.shape(context, MaterialColors.layer(surface(), ink(), .05f), 23);
        fieldBackground.setStroke(dp(1), glass ? ChatBubble.glassBorder(context) : MaterialColors.layer(surface(), ink(), .20f));
        compose.setBackground(fieldBackground);
        compose.setText(memory.draft(session, id));
        compose.setSelection(compose.length());
        compose.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                if (auth.current() == session) memory.saveDraft(session, id, s.toString());
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        row.addView(compose, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams send = new LinearLayout.LayoutParams(dp(48), dp(48));
        send.setMarginStart(dp(8));
        row.addView(action(R.drawable.ic_chat_send, R.string.chat_send,
                theme(com.google.android.material.R.attr.colorPrimary),
                theme(com.google.android.material.R.attr.colorOnPrimary), () -> {
                    String raw = compose.getText().toString();
                    String value = raw.trim();
                    if (value.isEmpty()) { compose.setError(getString(R.string.chat_required)); return; }
                    AuthRepository.Session sendingSession = session;
                    request("send", args("id", id, "text", value), true, () -> {
                        memory.clearDraftIfSame(sendingSession, id, raw);
                        memory.invalidateLobby(sendingSession);
                        memory.invalidateLatest(sendingSession, id);
                    }, result -> {
                        if (compose.getText().toString().equals(raw)) compose.setText("");
                        fetchPage(0, true, true);
                    });
                }), send);
        composer.addView(row);
        composer.setVisibility(View.VISIBLE);
    }

    private void open(String id,String name) {
        if (auth.current() != session) return;
        room=id;roomName=name;before=0;hasMore=false;layout();
        body.setPadding(dp(12), dp(4), dp(12), dp(10));
        conversationBar(id, name);
        readWallpaper(id);
        Button older = button(body, R.string.chat_older, this::loadOlder);
        older.setVisibility(View.GONE);
        setupComposer(id);
        messages=new LinearLayout(requireContext());messages.setOrientation(LinearLayout.VERTICAL);messages.setTag(older);
        body.addView(messages);
        ChatMemory.Page cached = memory.latest(session, id);
        if (cached != null) {
            try { renderMessages(new JSONArray(cached.payload), 0, true); }
            catch (JSONException failure) { memory.evict(session, id); cached = null; }
        }
        if (cached == null) fetchPage(0, true, false);
        else refreshLatestIfDue();
    }

    private long anchor;
    private String rendered = "";
    private void loadOlder() {
        if (!busy && hasMore && anchor > 0) fetchPage(anchor, true, false);
    }

    private void refreshLatestIfDue() {
        if (room == null || body == null || before != 0 || busy || auth.current() != session) return;
        ChatMemory.Page cached = memory.latest(session, room);
        if (cached == null || !cached.isFresh(SystemClock.elapsedRealtime(), REFRESH_MS))
            fetchPage(0, false, false);
    }

    /** Reads cannot block composer actions or navigation. A send refresh supersedes earlier reads. */
    private void fetchPage(long requestedBefore, boolean indicate, boolean supersede) {
        if (room == null || body == null || (pageLoading && !supersede)) return;
        pageLoading = true;
        if (indicate && messages.getChildCount() == 0) report(R.string.chat_loading);
        final int epoch = generation;
        final long version = ++pageVersion;
        final String id = room;
        final AuthRepository.Session expected = session;
        final ChatApi client = api;
        pageWorker.execute(() -> {
            JSONArray values = null;
            Exception error = null;
            try { values = client.messages(expected, args("id", id, "before", requestedBefore)).getJSONArray("messages"); }
            catch (Exception failure) { error = failure; }
            final JSONArray response = values;
            final Exception problem = error;
            ui.post(() -> {
                if (body == null || generation != epoch || version != pageVersion || auth.current() != expected) return;
                pageLoading = false;
                if (problem != null) {
                    if (accessDenied(problem)) forgetRoom();
                    else if (!busy && !attaching) reportError(problem);
                    return;
                }
                try {
                    renderMessages(response, requestedBefore, indicate);
                    before = requestedBefore;
                    if (requestedBefore == 0) memory.saveLatest(expected, id, response.toString(), SystemClock.elapsedRealtime());
                    if (!busy && !attaching) report(0);
                } catch (JSONException failure) { if (!busy && !attaching) report(R.string.chat_error); }
            });
        });
    }

    private void renderMessages(JSONArray values, long cursor, boolean navigate) throws JSONException {
        String digest=room + ":" + cursor + ":" + values.toString();
        if (!navigate && digest.equals(rendered)) return;
        boolean followLatest = cursor == 0 && (navigate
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
            String text = value.getString("text");
            Runnable openAttachment = null;
            JSONObject attachment = value.optJSONObject("attachment");
            if (attachment != null) {
                String kind = attachment.optString("kind");
                AttachmentScope scope = attachmentScope();
                long sequence = value.getLong("sequence");
                if (ChatAttachmentMenu.known(kind)) {
                    text = getString(ChatAttachmentMenu.label(kind));
                    openAttachment = () -> previewReceivedData(scope,kind,sequence);
                } else if (ChatShareData.FILE.equals(kind)) {
                    String path = attachment.optString("path");
                    int size = attachment.optInt("size",-1);
                    if (size > 0 && size <= ChatShareData.FILE_LIMIT && ChatAttachmentFiles.validPath(scope.room,path)) {
                        text = ChatShareData.filename(attachment.optString("name"));
                        FileToSave file = new FileToSave(scope,text,path,size);
                        openAttachment = () -> chooseSaveAttachment(file);
                    }
                }
            }
            messages.addView(ChatBubble.message(context, mine, author, text,
                    instant == null ? "" : clock.format(instant),openAttachment));
        }
        rendered=digest;
        ((Button)messages.getTag()).setVisibility(hasMore ? View.VISIBLE : View.GONE);
        if (followLatest) {
            int pageEpoch=generation;
            scroller.post(()->{
                if (scroller!=null && pageEpoch==generation)
                    scroller.scrollTo(0, Math.max(0, body.getHeight()-scroller.getHeight()));
            });
        } else if (navigate && cursor > 0) {
            scroller.scrollTo(0, 0);
        }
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
                    .setPositiveButton(R.string.chat_leave,(d,w)->{dialog.dismiss();request("leave",args("id",id),true,r->{memory.evict(session,id);home();});}).show());
            dialog.show();
        });
    }
}
