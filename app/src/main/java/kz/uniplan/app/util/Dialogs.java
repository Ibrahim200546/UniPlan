package kz.uniplan.app.util;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** UniPlan-owned dialogs follow saved appearance; Android permission and picker windows are system-owned. */
public final class Dialogs {
    private Dialogs() {}

    public static MaterialAlertDialogBuilder builder(Context context) {
        return new Builder(context);
    }

    private static final class Builder extends MaterialAlertDialogBuilder {
        private final Skin skin;

        Builder(Context context) {
            super(context);
            skin = new Skin(context);
            setBackground(skin.background(context, true));
        }

        @Override public AlertDialog create() {
            AlertDialog dialog = super.create();
            Window window = dialog.getWindow();
            if (window != null && skin.glass) window.setDimAmount(Skin.GLASS_DIM);
            dialog.setOnShowListener(ignored -> {
                if (window != null) Appearance.applyDialogContent(window.getDecorView(), skin.colors.surface());
                for (int action : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE,
                        AlertDialog.BUTTON_NEUTRAL}) {
                    Button button = dialog.getButton(action);
                    if (button != null) button.setTextColor(new ColorStateList(
                            new int[][]{new int[]{-android.R.attr.state_enabled}, new int[0]},
                            new int[]{skin.colors.muted(), skin.colors.accent()}));
                }
            });
            return dialog;
        }
    }

    /** Style rows created after the dialog was shown with the same contrast surface. */
    public static void styleContent(View view) {
        Appearance.applyDialogContent(view, new Skin(view.getContext()).colors.surface());
    }

    /** Style a true full-screen app-owned dialog without changing system window flags. */
    public static void styleFullScreen(Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) return;
        Context context = dialog.getContext();
        Skin skin = new Skin(context);
        window.setBackgroundDrawable(skin.background(context, false));
        if (skin.glass) window.setDimAmount(Skin.GLASS_DIM);
        int systemSurface = skin.glass ? GlassColors.gradient(skin.night)[1] : skin.colors.surface();
        window.setStatusBarColor(systemSurface);
        window.setNavigationBarColor(systemSurface);
        boolean darkIcons = AppearancePalette.ink(systemSurface) == Color.BLACK;
        androidx.core.view.WindowInsetsControllerCompat controller =
                androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView());
        controller.setAppearanceLightStatusBars(darkIcons);
        controller.setAppearanceLightNavigationBars(darkIcons);
        Appearance.applyDialogContent(window.getDecorView(), skin.colors.surface());
    }

    static final class Skin {
        static final float GLASS_DIM = 0.12f;
        final AppearancePalette palette;
        final boolean glass, night;
        final DialogColors colors;

        Skin(Context context) {
            this(Appearance.palette(context), Appearance.glass(context) != null, Appearance.isNight(context));
        }

        Skin(AppearancePalette palette, boolean glass, boolean night) {
            this.palette = palette;
            this.glass = glass;
            this.night = night;
            colors = DialogColors.from(palette, glass, night);
        }

        GradientDrawable background(Context context, boolean rounded) {
            float density = context.getResources().getDisplayMetrics().density;
            GradientDrawable drawable = new GradientDrawable();
            drawable.setColor(colors.fill());
            if (rounded) {
                drawable.setCornerRadius(palette.cornerDp * density);
                drawable.setStroke(Math.max(1, Math.round(density)),
                        glass ? GlassColors.border(night) : AppearancePalette.blend(colors.surface(), colors.accent(), 0.17));
            }
            return drawable;
        }
    }
}
