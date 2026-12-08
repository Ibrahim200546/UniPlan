package kz.uniplan.app.ui.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import kz.uniplan.app.R;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class GroupMembersDialogTest {
    record Call(String operation, String argument, Consumer<JSONObject> finish) {}

    @Test public void ownerSearchesByNameAndConfirmsTheChosenPublicId() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_UniPlan);
            List<Call> calls = new ArrayList<>();
            var group = new GroupMembersDialog(activity,"room",true,new JSONArray(),
                    () -> {}, () -> {}, (op,arg,finish) -> calls.add(new Call(op,arg,finish)));
            AlertDialog shown = group.show();
            View root = shown.getWindow().getDecorView();
            EditText search = find(root, EditText.class, null);
            assertNotNull(search);
            search.setText("Әсел");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));
            assertEquals("Әсел",calls.get(0).argument());
            search.setText("Әлия");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));
            calls.get(0).finish().accept(matches("Әсел", "stale", ""));
            assertNull(find(root,TextView.class,"Әсел\nstale"));
            calls.get(1).finish().accept(new JSONObject().put("results",new JSONArray()
                    .put(GroupMemberSearchTest.row("person","first-id","Әлия","АЖҚ-321"))
                    .put(GroupMemberSearchTest.row("person","second-id","Әлия","АЖҚ-221"))));
            TextView candidate = find(root,TextView.class,"Әлия\nАЖҚ-221");
            assertNotNull(candidate);
            assertTrue(candidate.performClick());
            assertEquals(2,calls.size());
            ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("invite",calls.get(2).operation());
            assertEquals("second-id",calls.get(2).argument());
            calls.get(2).finish().accept(new JSONObject().put("ok",true));
            assertNotNull(find(root,TextView.class,activity.getString(R.string.chat_member_row, "Әлия",
                    activity.getString(R.string.chat_member_remove_short))));
            group.dismiss();
        }
    }
    @Test public void nonOwnerHasNoInviteField() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            activity.setTheme(R.style.Theme_UniPlan);
            var group = new GroupMembersDialog(activity,"room",false,new JSONArray(),
                    () -> {}, () -> {}, (op,arg,finish) -> {throw new AssertionError(op);});
            AlertDialog shown = group.show();
            assertNull(find(shown.getWindow().getDecorView(), EditText.class, null));
            group.dismiss();
        }
    }
    private static JSONObject matches(String name, String id, String studyGroup) throws Exception {
        return new JSONObject().put("results",new JSONArray().put(GroupMemberSearchTest.row("person",id,name,studyGroup)));
    }
    private static <T extends View> T find(View view, Class<T> type, String text) {
        if (type.isInstance(view) && (text == null || (view instanceof TextView &&
                text.contentEquals(((TextView)view).getText())))) return type.cast(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0; i<group.getChildCount(); i++) {
                T value=find(group.getChildAt(i),type,text);
                if (value!=null) return value;
            }
        }
        return null;
    }
}
