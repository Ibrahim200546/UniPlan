package kz.uniplan.app.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class DialogsTest {
    @Test public void shownDialogStylesBodyAndButtonsFromSavedPalette() {
        verify(false);
    }

    @Test @Config(qualifiers = "night")
    public void glassDialogUsesNeutralSavedNightAppearance() {
        verify(true);
    }

    private static void verify(boolean glass) {
        UniPlanApp app = ApplicationProvider.getApplicationContext();
        ActivityController<Activity> host = Robolectric.buildActivity(Activity.class);
        Activity context = host.get();
        context.setTheme(R.style.Theme_UniPlan);
        host.setup().visible();
        boolean night = Appearance.isNight(context);
        AppearancePalette chosen = new AppearancePalette(0xfff0f4fd, 0xffe1ebfa, 0xff16325c, 22);
        app.prefs().saveAppearance(night, chosen);
        app.prefs().setGlassmorphism(glass);
        DialogColors colors = DialogColors.from(chosen, glass, night);
        AlertDialog dialog = null;
        try {
            TextView body = new TextView(context);
            body.setText("Preview");
            com.google.android.material.dialog.MaterialAlertDialogBuilder builder = Dialogs.builder(context);
            assertEquals(colors.fill(), ((GradientDrawable) builder.getBackground()).getColor().getDefaultColor());
            dialog = builder.setTitle(R.string.about_title).setView(body)
                    .setPositiveButton(R.string.ok, null).show();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(dialog.isShowing());
            assertEquals(colors.foreground(), body.getCurrentTextColor());
            assertEquals(colors.accent(), dialog.getButton(AlertDialog.BUTTON_POSITIVE).getCurrentTextColor());
        } finally {
            if (dialog != null) dialog.dismiss();
            app.prefs().setGlassmorphism(false);
            app.prefs().resetAppearance(night);
            host.pause().stop().destroy();
        }
    }
}
