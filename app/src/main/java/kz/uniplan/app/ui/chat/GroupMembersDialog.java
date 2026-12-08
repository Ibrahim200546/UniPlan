package kz.uniplan.app.ui.chat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import kz.uniplan.app.util.Dialogs;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;
import kz.uniplan.app.R;

final class GroupMembersDialog {
    interface Actions { void call(String operation, String parameter, Consumer<JSONObject> complete); }

    private final Context context;
    private final boolean owner;
    private final Actions actions;
    private final Map<String,String> members = new LinkedHashMap<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AlertDialog dialog;
    private AlertDialog confirmation;
    private EditText name;
    private LinearLayout results, memberList;
    private TextView feedback;
    private Runnable pending;
    private int revision;
    private boolean mutating;

    GroupMembersDialog(Context context, String id, boolean owner, JSONArray initialMembers,
                       Runnable copyId, Runnable leave, Actions actions) {
        this.context = context;
        this.owner = owner;
        this.actions = actions;
        for (int i = 0; i < initialMembers.length(); i++) {
            JSONObject member = initialMembers.optJSONObject(i);
            if (member != null && !member.optString("id").isEmpty())
                members.put(member.optString("id"), member.optString("name"));
        }

        LinearLayout content = column();
        content.setPadding(dp(24), dp(8), dp(24), dp(12));
        content.setFocusableInTouchMode(true);
        if (owner) {
            name = new EditText(context);
            name.setSingleLine();
            name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            name.setHint(R.string.chat_invite_name_hint);
            name.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(GroupMemberSearch.MAX_QUERY)});
            content.addView(name);
            feedback = text("");
            feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            content.addView(feedback);
            results = column();
            content.addView(results);
            memberList = column();
            content.addView(memberList);
            refreshMemberList();
            showFeedback(R.string.chat_invite_name_help);
            name.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { queueSearch(false); }
                @Override public void afterTextChanged(Editable s) {}
            });
            name.setOnEditorActionListener((v, action, event) -> {
                if (action != EditorInfo.IME_ACTION_SEARCH) return false;
                queueSearch(true);
                return true;
            });
        }
        content.addView(text(context.getString(R.string.chat_id,id)));
        button(content, context.getString(R.string.chat_copy_id), copyId);
        if (!owner) button(content, context.getString(R.string.chat_leave), () -> confirm(null, leave));
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(content);
        dialog = Dialogs.builder(context).setTitle(R.string.chat_group_info).setView(scroll)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.setOnDismissListener(d -> {
            cancelSearch();
            if (confirmation != null) confirmation.dismiss();
        });
    }

    AlertDialog show() {
        if (dialog.getWindow() != null)
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        return dialog;
    }
    void dismiss() { dialog.dismiss(); }

    private void cancelSearch() {
        revision++;
        if (pending != null) ui.removeCallbacks(pending);
        pending = null;
    }

    private void queueSearch(boolean immediate) {
        cancelSearch();
        results.removeAllViews();
        if (mutating || !dialog.isShowing()) return;
        String query = name.getText().toString().trim();
        if (!GroupMemberSearch.valid(query)) {showFeedback(R.string.chat_invite_name_help);return;}
        int expected = revision;
        showFeedback(R.string.chat_loading);
        pending = () -> actions.call("search", query, response -> {
            if (!dialog.isShowing() || expected != revision || mutating) return;
            if (response == null) { showFeedback(R.string.chat_group_action_error); return; }
            var candidates = GroupMemberSearch.candidates(response.optJSONArray("results"), members.keySet(), query);
            if (candidates.isEmpty()) { showFeedback(R.string.chat_invite_name_empty); return; }
            showFeedback(0);
            for (GroupMemberSearch.Person person : candidates) {
                // Show an ID only when name and study group don't already distinguish the results.
                boolean ambiguous = candidates.stream().anyMatch(other -> !person.id().equals(other.id())
                        && person.name().equalsIgnoreCase(other.name())
                        && person.studyGroup().equalsIgnoreCase(other.studyGroup()));
                String details = person.studyGroup();
                if (ambiguous) details = details.isEmpty() ? person.id()
                        : context.getString(R.string.chat_member_row, details, person.id());
                String label = details.isEmpty() ? person.name() : person.name() + "\n" + details;
                button(results, label, () -> confirm(label,
                        () -> change("invite", person.id(), person.name())));
            }
        });
        ui.postDelayed(pending, immediate ? 0 : 260);
    }

    private void refreshMemberList() {
        if (!owner) return;
        memberList.removeAllViews();
        if (members.isEmpty()) return;
        memberList.addView(text(context.getString(R.string.chat_members)));
        members.forEach((id, member) -> {
            boolean sameName = members.entrySet().stream().anyMatch(other -> !id.equals(other.getKey())
                    && member.equalsIgnoreCase(other.getValue()));
            String identity = sameName ? context.getString(R.string.chat_member_row, member, id) : member;
            button(memberList, context.getString(R.string.chat_member_row, identity,
                    context.getString(R.string.chat_member_remove_short)),
                    () -> confirmRemoval(identity, () -> change("remove",id,member)));
        });
    }

    private void confirm(String person, Runnable accepted) {
        if (mutating) return;
        boolean leave = person == null;
        openConfirmation(leave ? context.getString(R.string.chat_leave_confirm)
                        : context.getString(R.string.chat_invite_person_confirm,person),
                leave ? R.string.chat_leave : R.string.chat_invite, accepted);
    }

    private void confirmRemoval(String person, Runnable accepted) {
        if (mutating) return;
        openConfirmation(context.getString(R.string.chat_remove_person_confirm,person),
                R.string.chat_remove_member,accepted);
    }

    private void openConfirmation(String message, @StringRes int label, Runnable accepted) {
        if (confirmation != null && confirmation.isShowing()) return;
        confirmation = Dialogs.builder(context).setMessage(message)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(label,(d,w) -> { if (dialog.isShowing()) accepted.run(); }).show();
    }

    private void change(String operation, String id, String display) {
        if (mutating) return;
        mutating = true;
        cancelSearch();
        results.removeAllViews();
        name.setEnabled(false);
        showFeedback(R.string.chat_loading);
        actions.call(operation, id, response -> {
            if (!dialog.isShowing()) return;
            mutating = false;
            name.setEnabled(true);
            if (response == null || !response.optBoolean("ok")) {
                showFeedback(R.string.chat_group_action_error);
                return;
            }
            boolean inviting = "invite".equals(operation);
            if (inviting) members.put(id,display);
            else members.remove(id);
            name.setText("");
            refreshMemberList();
            showFeedback(inviting ? R.string.chat_invited : R.string.chat_member_removed);
        });
    }

    private void showFeedback(@StringRes int label) {
        feedback.setVisibility(label == 0 ? View.GONE : View.VISIBLE);
        if (label != 0) feedback.setText(label);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private TextView text(CharSequence value) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setPadding(0, dp(6), 0, dp(6));
        return view;
    }
    private void button(LinearLayout parent, String label, Runnable action) {
        Button button = new MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        parent.addView(button);
        Dialogs.styleContent(button);
    }
    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
}
