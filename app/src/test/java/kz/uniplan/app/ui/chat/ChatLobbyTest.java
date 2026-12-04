package kz.uniplan.app.ui.chat;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import kz.uniplan.app.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = 28)
public final class ChatLobbyTest {
    @Test public void inlineSearchAndThreeActionsFitNarrowLargeTextScreen() {
        Context context = themed(false);
        List<String> opened = new ArrayList<>();
        ChatLobby.Header controls = new ChatLobby(context).header(
                () -> opened.add("profile"), () -> opened.add("group"), () -> opened.add("reload"));
        LinearLayout header = controls.view;
        measure(context, header, 248); // 280dp phone minus the fragment's side padding.
        LinearLayout top = (LinearLayout) header.getChildAt(0);
        View profile = top.getChildAt(1);
        View reload = top.getChildAt(2);
        for (View action : new View[]{profile, reload, controls.group}) {
            assertTrue(action.getMeasuredWidth() >= ChatBubble.dp(context, 48));
            assertTrue(action.getMeasuredHeight() >= ChatBubble.dp(context, 48));
            assertTrue(action.performClick());
        }
        assertTrue(controls.search.getParent() instanceof LinearLayout);
        assertEquals(context.getString(R.string.chat_lobby_search), controls.search.getHint());
        assertEquals(EditorInfo.IME_ACTION_SEARCH, controls.search.getImeOptions());
        assertTrue(controls.search.isFocusable());
        assertFalse(controls.search.isSaveEnabled());
        for (String value : List.of("Айша", "АЖҚ-321", "cdc46b05-7b2f-4c37-c2b9-81379aa588fb")) {
            controls.search.setText(value);
            assertEquals(value, controls.search.getText().toString());
        }
        assertTrue(controls.clear.performClick());
        assertEquals(0, controls.search.length());
        assertEquals(context.getString(R.string.chat_profile), profile.getContentDescription());
        assertEquals(context.getString(R.string.chat_reload), reload.getContentDescription());
        assertEquals(List.of("profile", "reload", "group"), opened);

        controls.setPanels(true, false, false);
        assertEquals(1f, controls.glyph.progress, 0f);
        controls.setPanels(false, true, false);
        assertEquals(0f, controls.glyph.progress, 0f);
        assertTrue(controls.profile.isSelected());
    }

    @Test public void inlineProfileAndGroupControlsReuseThemeAndValidationFields() {
        Context context = themed(true);
        ChatLobby lobby = new ChatLobby(context);
        List<String> sent = new ArrayList<>();
        LinearLayout profile = lobby.panel(R.string.chat_profile);
        EditText name = lobby.field(profile, R.string.chat_display_name, 80);
        EditText studyGroup = lobby.field(profile, R.string.chat_study_group, 60);
        CheckBox listed = lobby.checkbox(profile, R.string.chat_list_profile, false);
        Button save = lobby.panelAction(profile, R.string.chat_save, true,
                () -> sent.add(name.getText() + "/" + studyGroup.getText() + "/" + listed.isChecked()));
        name.setText("Айша");
        studyGroup.setText("АЖҚ-321");
        listed.performClick();
        assertTrue(save.performClick());
        assertEquals(List.of("Айша/АЖҚ-321/true"), sent);

        LinearLayout group = lobby.panel(R.string.chat_create_group);
        EditText groupName = lobby.field(group, R.string.chat_group_name, 80);
        CheckBox groupListed = lobby.checkbox(group, R.string.chat_list_group, false);
        Button create = lobby.panelAction(group, R.string.chat_create_group, true,
                () -> sent.add(groupName.getText() + "/" + groupListed.isChecked()));
        groupName.setText("Желілер");
        assertTrue(create.performClick());
        assertEquals(List.of("Айша/АЖҚ-321/true", "Желілер/false"), sent);
    }

    @Test public void lobbyHasPurposefulEmptyAndSignedOutStatesInBothThemes() {
        for (boolean night : new boolean[]{false, true}) {
            Context context = themed(night);
            ChatLobby lobby = new ChatLobby(context);
            LinearLayout empty = (LinearLayout) lobby.empty(false);
            LinearLayout signedOut = (LinearLayout) lobby.empty(true);
            TextView title = (TextView) empty.getChildAt(1);
            TextView detail = (TextView) empty.getChildAt(2);
            int surface = ((GradientDrawable) empty.getBackground()).getColor().getDefaultColor();
            assertEquals(context.getString(R.string.chat_lobby_empty), title.getText().toString());
            assertEquals(context.getString(R.string.chat_lobby_empty_detail), detail.getText().toString());
            assertEquals(context.getString(R.string.chat_sign_in), ((TextView) signedOut.getChildAt(2)).getText().toString());
            assertTrue(ColorUtils.calculateContrast(title.getCurrentTextColor(), surface) >= 4.5);
            assertTrue(ColorUtils.calculateContrast(detail.getCurrentTextColor(), surface) >= 4.5);
        }
    }

    @Test public void roomRowPreservesFullTitleAndActivatesOriginalAction() {
        Context context = themed(true);
        String name = "Желілер · Дүйсенбі күнгі зертханалық жұмыс тобы";
        List<String> opened = new ArrayList<>();
        LinearLayout row = (LinearLayout) new ChatLobby(context).room(name, () -> opened.add(name));
        measure(context, row, 248);
        TextView title = (TextView) row.getChildAt(1);
        assertEquals(name, row.getContentDescription());
        assertEquals(name, title.getText().toString());
        assertEquals(2, title.getMaxLines());
        assertEquals("Ж", ((TextView) row.getChildAt(0)).getText().toString());
        assertTrue(title.getWidth() < row.getWidth());
        assertTrue(row.isFocusable());
        assertTrue(row.getBackground() instanceof RippleDrawable);
        assertTrue(row.performClick());
        assertEquals(List.of(name), opened);
    }

    private static Context themed(boolean dark) {
        Context app = ApplicationProvider.getApplicationContext();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        config.fontScale = 1.35f;
        return new ContextThemeWrapper(app.createConfigurationContext(config), R.style.Theme_UniPlan);
    }

    private static void measure(Context context, LinearLayout layout, int widthDp) {
        int width = ChatBubble.dp(context, widthDp);
        layout.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        layout.layout(0, 0, width, layout.getMeasuredHeight());
    }
}
