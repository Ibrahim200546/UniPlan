package kz.uniplan.app.ui.chat;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.test.core.app.ApplicationProvider;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = 28)
public final class ChatGlassTest {
    @Test public void chatKeepsNeutralTransparentBubblesAndReadableMetadataOnPhotos() {
        UniPlanApp app = ApplicationProvider.getApplicationContext();
        app.prefs().setGlassmorphism(true);
        try {
            for (boolean night : new boolean[]{false, true}) {
                Configuration config = new Configuration(app.getResources().getConfiguration());
                config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                Context context = new ContextThemeWrapper(app.createConfigurationContext(config), R.style.Theme_UniPlan);
                int rawPhoto = night ? 0x00ffffff : 0;
                int safePhoto = ColorUtils.compositeColors((ChatBubble.glassWallpaperAlpha(context) << 24) | rawPhoto,
                        ChatBubble.glassWallpaperBase(context));
                for (boolean own : new boolean[]{false, true}) {
                    FrameLayout row = (FrameLayout) ChatBubble.message(context, own, "Айша", "Сәлем!", "08:05");
                    LinearLayout bubble = (LinearLayout) row.getChildAt(0);
                    int fill = ((GradientDrawable) bubble.getBackground()).getColor().getDefaultColor();
                    assertEquals(night ? 0 : 0xffffff, fill & 0xffffff);
                    assertTrue((fill >>> 24) <= 64);
                    int background = ColorUtils.compositeColors(fill, safePhoto);
                    for (int i = 0; i < bubble.getChildCount(); i++) {
                        int foreground = ((TextView) bubble.getChildAt(i)).getCurrentTextColor();
                        assertTrue(ColorUtils.calculateContrast(foreground, background) >= 4.5);
                    }
                }
            }
        } finally {
            app.prefs().setGlassmorphism(false);
        }
    }
}
