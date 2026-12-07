package kz.uniplan.app.ui.chat;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.test.core.app.ApplicationProvider;
import java.time.LocalDate;
import java.time.ZoneId;
import kz.uniplan.app.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = 28, qualifiers = "en-rUS")
public final class ChatBubbleTest {
    @Test public void incomingAndOutgoingAreCompactAndAlignToOppositeEdges() {
        Context context = themed(false);
        FrameLayout incoming = (FrameLayout) ChatBubble.message(context, false, "Айша", "Сәлем!", "08:05");
        FrameLayout outgoing = (FrameLayout) ChatBubble.message(context, true, "Ибраһим", "Сәлем!", "08:06");
        measure(context, incoming, 320);
        measure(context, outgoing, 320);
        LinearLayout other = bubble(incoming);
        LinearLayout own = bubble(outgoing);
        assertEquals(0, other.getLeft());
        assertEquals(outgoing.getWidth(), own.getRight());
        assertTrue(own.getWidth() < outgoing.getWidth() * .70);
        assertEquals("Айша", ((TextView) other.getChildAt(0)).getText().toString());
        assertEquals("Сәлем!", ((TextView) own.getChildAt(0)).getText().toString());
        assertEquals("08:06", ((TextView) own.getChildAt(1)).getText().toString());
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void longUnbrokenMessageWrapsAtNarrowWidthWithLargerText() {
        Context context = themed(false);
        String message = "https://" + "long-url-fragment".repeat(60);
        FrameLayout row = (FrameLayout) ChatBubble.message(context, true, "", message, "23:59");
        LinearLayout bubble = bubble(row);
        TextView content = (TextView) bubble.getChildAt(0);
        content.setTextSize(23);
        measure(context, row, 280);
        assertTrue(bubble.getWidth() <= Math.round(row.getWidth() * .82f));
        assertTrue(content.getLineCount() > 1);
        assertEquals(message.length(), content.getLayout().getLineEnd(content.getLineCount() - 1));
        assertEquals(message, content.getText().toString());
    }

    @Test public void messageAndTimestampAreReadableInBothThemes() {
        for (boolean night : new boolean[] {false, true}) {
            for (boolean mine : new boolean[] {false, true}) {
                FrameLayout row = (FrameLayout) ChatBubble.message(themed(night), mine, "Айша", "Сәлем!", "08:05");
                LinearLayout bubble = bubble(row);
                int fill = ((GradientDrawable) bubble.getBackground()).getColor().getDefaultColor();
                TextView message = (TextView) bubble.getChildAt(mine ? 0 : 1);
                TextView timestamp = (TextView) bubble.getChildAt(mine ? 1 : 2);
                assertTrue(ColorUtils.calculateContrast(message.getCurrentTextColor(), fill) >= 4.5);
                assertTrue(ColorUtils.calculateContrast(timestamp.getCurrentTextColor(), fill) >= 4.5);
                if (!mine) assertTrue(ColorUtils.calculateContrast(
                        ((TextView) bubble.getChildAt(0)).getCurrentTextColor(), fill) >= 4.5);
            }
        }
    }

    @Test public void attachmentIsAnAccessibleButtonAndOpensOnlyWhenTapped() {
        Context context = themed(false);
        java.util.concurrent.atomic.AtomicInteger taps = new java.util.concurrent.atomic.AtomicInteger();
        FrameLayout row = (FrameLayout) ChatBubble.message(context, false, "Айша", "Кесте",
                "08:05", taps::incrementAndGet);
        measure(context,row,280);
        View action = bubble(row).getChildAt(1);
        assertTrue(action instanceof android.widget.Button);
        assertEquals("Кесте",((TextView)action).getText().toString());
        assertTrue(action.isClickable());
        assertTrue(action.getWidth() < row.getWidth());
        assertEquals(0,taps.get());
        assertTrue(action.performClick());
        assertEquals(1,taps.get());
    }

    @Test public void serverDateIsConvertedToLocalDayAndInvalidValuesAreIgnored() {
        ZoneId zone = ZoneId.of("Asia/Almaty");
        assertEquals(LocalDate.of(2026, 12, 5),
                ChatBubble.localTimestamp("2026-12-04T20:15:00.295123+00:00", zone).toLocalDate());
        assertNull(ChatBubble.localTimestamp("", zone));
    }

    private static Context themed(boolean night) {
        Context app = ApplicationProvider.getApplicationContext();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return new ContextThemeWrapper(app.createConfigurationContext(config), R.style.Theme_UniPlan);
    }

    private static LinearLayout bubble(FrameLayout row) { return (LinearLayout) row.getChildAt(0); }

    private static void measure(Context context, FrameLayout row, int widthDp) {
        int width = ChatBubble.dp(context, widthDp);
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, width, row.getMeasuredHeight());
    }
}
