package kz.uniplan.app.ui.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.ColorInt;
import com.google.android.material.color.MaterialColors;
import kz.uniplan.app.util.Appearance;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

final class ChatBubble {
    private ChatBubble() {}

    static TextView text(Context context, CharSequence value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    static View message(Context context, boolean mine, String author, String message, String time) {
        return message(context, mine, author, message, time, null);
    }

    static View message(Context context, boolean mine, String author, String message, String time, Runnable onTap) {
        FrameLayout row = new FrameLayout(context);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        LinearLayout bubble = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                    int available = MeasureSpec.getSize(widthSpec);
                    int limit = Math.min(dp(context, 520), Math.round(available * .82f));
                    widthSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setMinimumWidth(dp(context, 64));
        bubble.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 7));
        boolean smallRight = mine != (context.getResources().getConfiguration().getLayoutDirection()
                == View.LAYOUT_DIRECTION_RTL);
        int surface = token(context, com.google.android.material.R.attr.colorSurface);
        int ink = token(context, mine ? com.google.android.material.R.attr.colorOnPrimaryContainer
                : com.google.android.material.R.attr.colorOnSurface);
        Appearance.Glass glass = Appearance.glass(context);
        int fill = glass != null ? (mine ? glass.chrome : glass.panel)
                : mine ? token(context, com.google.android.material.R.attr.colorPrimaryContainer)
                : MaterialColors.layer(surface, ink, .055f);
        GradientDrawable background = shape(context, fill, 17);
        float large = dp(context, 17), small = dp(context, 5);
        float right = smallRight ? small : large, left = smallRight ? large : small;
        background.setCornerRadii(new float[]{large, large, large, large, right, right, left, left});
        if (glass != null) background.setStroke(dp(context, 1), glass.border);
        else if (!mine) background.setStroke(dp(context, 1), MaterialColors.layer(fill, ink, .13f));
        bubble.setBackground(background);
        bubble.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);

        if (!mine && !author.isEmpty()) {
            TextView name = text(context, author, 12, glass == null
                    ? MaterialColors.layer(token(context, com.google.android.material.R.attr.colorPrimary), ink, .28f)
                    : glass.accent);
            name.setTypeface(null, Typeface.BOLD);
            name.setPadding(0, 0, 0, dp(context, 2));
            bubble.addView(name, new LinearLayout.LayoutParams(-2, -2));
        }
        TextView content;
        if (onTap == null) {
            content = text(context, message, 16, ink);
            content.setTextIsSelectable(true);
        } else {
            Button attachment = new Button(context);
            attachment.setAllCaps(false);
            attachment.setMinHeight(dp(context, 48));
            attachment.setText(message);
            attachment.setTextColor(ink);
            attachment.setTextSize(16);
            attachment.setMaxLines(3);
            attachment.setEllipsize(android.text.TextUtils.TruncateAt.END);
            attachment.setBackground(ripple(context, MaterialColors.layer(fill, ink, .10f), ink, 13));
            attachment.setOnClickListener(v -> onTap.run());
            content = attachment;
        }
        if (mine) androidx.core.view.ViewCompat.setStateDescription(content,
                context.getString(kz.uniplan.app.R.string.chat_you));
        content.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        content.setGravity(Gravity.START);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            content.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        }
        bubble.addView(content, new LinearLayout.LayoutParams(-2, -2));
        if (!time.isEmpty()) {
            TextView metadata = text(context, time, 12, glass == null ? MaterialColors.layer(fill, ink, .82f) : glass.muted);
            LinearLayout.LayoutParams meta = new LinearLayout.LayoutParams(-2, -2);
            meta.gravity = Gravity.END;
            metadata.setPadding(0, dp(context, 3), 0, 0);
            bubble.addView(metadata, meta);
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2, mine ? Gravity.END : Gravity.START);
        params.topMargin = dp(context, 3);
        params.bottomMargin = dp(context, 3);
        row.addView(bubble, params);
        return row;
    }

    static View day(Context context, String date) {
        FrameLayout row = new FrameLayout(context);
        int surface = token(context, com.google.android.material.R.attr.colorSurface);
        int ink = token(context, com.google.android.material.R.attr.colorOnSurface);
        TextView chip = text(context, date, 12, ink);
        chip.setTypeface(null, Typeface.BOLD);
        chip.setPadding(dp(context, 12), dp(context, 4), dp(context, 12), dp(context, 4));
        Appearance.Glass glass = Appearance.glass(context);
        chip.setBackground(shape(context, glass == null ? MaterialColors.layer(surface, ink, .09f) : glass.chrome, 20));
        androidx.core.view.ViewCompat.setAccessibilityHeading(chip, true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL);
        lp.topMargin = dp(context, 10);
        lp.bottomMargin = dp(context, 7);
        row.addView(chip, lp);
        return row;
    }

    static ZonedDateTime localTimestamp(String value, ZoneId zone) {
        try { return OffsetDateTime.parse(value).atZoneSameInstant(zone); }
        catch (DateTimeParseException invalid) { return null; }
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    @ColorInt static int token(Context context, int attr) {
        Appearance.Glass colors = Appearance.glass(context);
        if (colors != null) {
            if (attr == com.google.android.material.R.attr.colorSurface
                    || attr == com.google.android.material.R.attr.colorPrimary) return colors.chrome;
            if (attr == com.google.android.material.R.attr.colorPrimaryContainer) return colors.panel;
            if (attr == com.google.android.material.R.attr.colorOnSurface
                    || attr == com.google.android.material.R.attr.colorOnPrimary
                    || attr == com.google.android.material.R.attr.colorOnPrimaryContainer) return colors.ink;
        }
        return MaterialColors.getColor(context, attr, Color.TRANSPARENT);
    }

    static boolean glass(Context context) { return Appearance.glass(context) != null; }
    static int glassMuted(Context context) { return Appearance.glass(context).muted; }
    static int glassBorder(Context context) { return Appearance.glass(context).border; }
    static int glassWallpaperBase(Context context) { return Appearance.glass(context).wallpaperBase; }
    static int glassWallpaperAlpha(Context context) { return Appearance.glass(context).wallpaperAlpha; }

    static GradientDrawable shape(Context context, int fill, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, radius));
        return drawable;
    }

    static RippleDrawable ripple(Context context, int fill, int ink, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(MaterialColors.layer(Color.TRANSPARENT, ink, .16f)),
                shape(context, fill, radius), shape(context, Color.WHITE, radius));
    }
}
