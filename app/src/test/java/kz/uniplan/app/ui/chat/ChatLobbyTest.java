package kz.uniplan.app.ui.chat;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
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
    @Test public void allFourActionsAreWiredOnNarrowLargeTextScreen() {
        Context context = themed(false);
        List<String> opened = new ArrayList<>();
        LinearLayout header = (LinearLayout) new ChatLobby(context).header(
                () -> opened.add("profile"), () -> opened.add("search"),
                () -> opened.add("group"), () -> opened.add("reload"));
        measure(context, header, 248); // 280dp phone minus the fragment's side padding.
        LinearLayout top = (LinearLayout) header.getChildAt(0);
        View profile = top.getChildAt(1);
        View reload = top.getChildAt(2);
        View search = header.getChildAt(2);
        View group = header.getChildAt(3);
        for (View action : new View[]{profile, reload, search, group}) {
            assertTrue(action.getMeasuredWidth() >= ChatBubble.dp(context, 48));
            assertTrue(action.getMeasuredHeight() >= ChatBubble.dp(context, 48));
            assertTrue(action.performClick());
        }
        assertEquals(context.getString(R.string.chat_profile), profile.getContentDescription());
        assertEquals(context.getString(R.string.chat_reload), reload.getContentDescription());
        assertEquals(List.of("profile", "reload", "search", "group"), opened);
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
