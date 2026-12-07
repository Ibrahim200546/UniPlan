package kz.uniplan.app.ui.chat;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.view.ViewCompat;
import com.google.android.material.color.MaterialColors;
import java.text.BreakIterator;
import kz.uniplan.app.R;
import kz.uniplan.app.util.Appearance;

/** The chat entry screen. Uses the same theme tokens as the conversation bubbles. */
final class ChatLobby {
    private final Context context;
    private final int surface;
    private final int ink;
    private final int primaryContainer;
    private final int onPrimaryContainer;
    private final int muted;
    private final Appearance.Glass glass;

    ChatLobby(Context context) {
        this.context = context;
        glass = Appearance.glass(context);
        surface = ChatBubble.token(context, com.google.android.material.R.attr.colorSurface);
        ink = ChatBubble.token(context, com.google.android.material.R.attr.colorOnSurface);
        primaryContainer = ChatBubble.token(context, com.google.android.material.R.attr.colorPrimaryContainer);
        onPrimaryContainer = ChatBubble.token(context, com.google.android.material.R.attr.colorOnPrimaryContainer);
        muted = glass == null ? MaterialColors.layer(surface, ink, .80f) : glass.muted;
    }

    static final class Header {
        final LinearLayout view;
        final EditText search;
        final ImageButton clear, profile;
        final Button group;
        final ToggleGlyph glyph;
        private ValueAnimator morph;

        Header(LinearLayout view, EditText search, ImageButton clear, ImageButton profile,
               Button group, ToggleGlyph glyph) {
            this.view = view;
            this.search = search;
            this.clear = clear;
            this.profile = profile;
            this.group = group;
            this.glyph = glyph;
        }

        void setPanels(boolean groupOpen, boolean profileOpen, boolean animate) {
            if (morph != null) morph.cancel();
            float target = groupOpen ? 1f : 0f;
            if (animate && glyph.progress != target) {
                morph = ValueAnimator.ofFloat(glyph.progress, target);
                morph.setDuration(190);
                morph.addUpdateListener(animator -> glyph.update((float) animator.getAnimatedValue()));
                morph.start();
            } else glyph.update(target);
            Context context = view.getContext();
            ViewCompat.setStateDescription(group, context.getString(groupOpen
                    ? R.string.chat_panel_expanded : R.string.chat_panel_collapsed));
            ViewCompat.setStateDescription(profile, context.getString(profileOpen
                    ? R.string.chat_panel_expanded : R.string.chat_panel_collapsed));
            profile.setSelected(profileOpen);
        }

        void close() { if (morph != null) morph.cancel(); }
    }

    static final class ToggleGlyph extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int size;
        float progress;

        ToggleGlyph(int size, int color) {
            this.size = size;
            paint.setColor(color);
            paint.setStrokeWidth(size / 12f);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void update(float value) { progress = value; invalidateSelf(); }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float x = bounds.exactCenterX(), y = bounds.exactCenterY();
            float arm = bounds.width() * .28f;
            int saved = canvas.save();
            canvas.rotate(90f * progress, x, y);
            canvas.drawLine(x, y-arm, x, y+arm, paint);
            if (progress < 1f) {
                float secondary = arm * (1f-progress);
                canvas.drawLine(x-secondary, y, x+secondary, y, paint);
            }
            canvas.restoreToCount(saved);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    Header header(Runnable profile, Runnable group, Runnable reload) {
        LinearLayout header = column();
        LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = label(context.getString(R.string.chat_lobby_title), 24, ink, true);
        ViewCompat.setAccessibilityHeading(heading, true);
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton profileButton = iconAction(R.drawable.ic_profile, R.string.chat_profile, profile);
        top.addView(profileButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams trailing = new LinearLayout.LayoutParams(dp(48), dp(48));
        trailing.setMarginStart(dp(4));
        top.addView(iconAction(R.drawable.ic_chat_refresh, R.string.chat_reload, reload), trailing);
        header.addView(top, block(0));

        TextView subtitle = label(context.getString(R.string.chat_lobby_subtitle), 14, muted, false);
        header.addView(subtitle, block(4));

        LinearLayout searchRow = new LinearLayout(context);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPaddingRelative(dp(14), 0, dp(4), 0);
        searchRow.setBackground(surfaceShape(primaryContainer, 18));
        searchRow.addView(icon(R.drawable.ic_chat_search, onPrimaryContainer),
                new LinearLayout.LayoutParams(dp(24), dp(24)));
        EditText searchField = new EditText(context);
        searchField.setSingleLine(true);
        searchField.setInputType(InputType.TYPE_CLASS_TEXT);
        searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchField.setSelectAllOnFocus(false);
        searchField.setSaveEnabled(false);
        searchField.setHint(R.string.chat_lobby_search);
        searchField.setTextColor(onPrimaryContainer);
        searchField.setHintTextColor(glass == null ? MaterialColors.layer(primaryContainer, onPrimaryContainer, .84f) : glass.muted);
        searchField.setBackground(null);
        searchField.setTextSize(15);
        searchField.setPaddingRelative(dp(10), dp(10), dp(8), dp(10));
        searchField.setMinimumHeight(dp(52));
        searchField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        searchRow.addView(searchField, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton clear = iconAction(R.drawable.ic_chat_close, R.string.chat_search_clear,
                () -> searchField.setText(""));
        clear.setImageTintList(ColorStateList.valueOf(onPrimaryContainer));
        clear.setBackground(ChatBubble.ripple(context, Color.TRANSPARENT, onPrimaryContainer, 20));
        clear.setVisibility(View.GONE);
        searchRow.addView(clear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(searchRow, block(16));
        LinearLayout.LayoutParams secondary = block(8);
        secondary.width = -2;
        secondary.gravity = Gravity.START;
        Button groupButton = action(0, R.string.chat_create_group, false, group);
        ToggleGlyph glyph = new ToggleGlyph(dp(24), ink);
        groupButton.setCompoundDrawablesRelativeWithIntrinsicBounds(glyph, null, null, null);
        header.addView(groupButton, secondary);

        LinearLayout.LayoutParams headerLayout = block(0);
        headerLayout.bottomMargin = dp(18);
        header.setLayoutParams(headerLayout);
        return new Header(header, searchField, clear, profileButton, groupButton, glyph);
    }

    View empty(boolean signedOut) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(20), dp(26), dp(20), dp(26));
        card.setBackground(surfaceShape(softSurface(), 24));
        ImageView symbol = icon(R.drawable.ic_chat_lobby, onPrimaryContainer);
        symbol.setBackground(ChatBubble.shape(context, primaryContainer, 19));
        card.addView(symbol, new LinearLayout.LayoutParams(dp(58), dp(58)));
        TextView title = label(context.getString(signedOut ? R.string.chat : R.string.chat_lobby_empty), 19, ink, true);
        title.setGravity(Gravity.CENTER);
        ViewCompat.setAccessibilityHeading(title, true);
        card.addView(title, block(12));
        TextView detail = label(context.getString(signedOut ? R.string.chat_sign_in : R.string.chat_lobby_empty_detail),
                15, ink, false);
        detail.setGravity(Gravity.CENTER);
        card.addView(detail, block(5));
        card.setLayoutParams(block(0));
        return card;
    }

    View room(String name, Runnable open) { return room(name, name, open); }

    View room(String name, String avatarName, Runnable open) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(68));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setBackground(ChatBubble.ripple(context, surface, ink, 14));
        row.setFocusable(true);
        row.setOnClickListener(v -> open.run());
        row.setContentDescription(name);
        ViewCompat.setAccessibilityDelegate(row, new androidx.core.view.AccessibilityDelegateCompat() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    androidx.core.view.accessibility.AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });

        TextView avatar = label(initial(avatarName), 18, onPrimaryContainer, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(ChatBubble.shape(context, primaryContainer, 23));
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(avatar, new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView title = label(name, 16, ink, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams titleLayout = new LinearLayout.LayoutParams(0, -2, 1);
        titleLayout.setMarginStart(dp(12));
        titleLayout.setMarginEnd(dp(10));
        row.addView(title, titleLayout);
        row.addView(icon(R.drawable.ic_chat_chevron, muted), new LinearLayout.LayoutParams(dp(24), dp(24)));
        row.setLayoutParams(block(0));
        return row;
    }

    View divider() {
        View separator = new View(context);
        separator.setBackgroundColor(glass == null ? MaterialColors.layer(surface, ink, .13f) : glass.border);
        separator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMarginStart(dp(70));
        params.setMarginEnd(dp(12));
        separator.setLayoutParams(params);
        return separator;
    }

    private String initial(String name) {
        if (name.isEmpty()) return "";
        BreakIterator character = BreakIterator.getCharacterInstance(context.getResources().getConfiguration().getLocales().get(0));
        character.setText(name);
        int end = character.next();
        return end == BreakIterator.DONE ? name : name.substring(0, end);
    }

    LinearLayout panel(int title) {
        LinearLayout content = column();
        content.setPadding(dp(14), dp(14), dp(14), dp(14));
        content.setBackground(surfaceShape(softSurface(), 18));
        TextView heading = label(context.getString(title), 18, ink, true);
        ViewCompat.setAccessibilityHeading(heading, true);
        content.addView(heading);
        LinearLayout.LayoutParams params = block(0);
        params.bottomMargin = dp(12);
        content.setLayoutParams(params);
        return content;
    }

    EditText field(LinearLayout panel, int hint, int maxLength) {
        EditText input = new EditText(context);
        input.setHint(hint);
        input.setTextSize(15);
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setSingleLine(true);
        input.setSaveEnabled(false);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        input.setPaddingRelative(dp(14), dp(10), dp(14), dp(10));
        input.setMinimumHeight(dp(52));
        GradientDrawable bg = ChatBubble.shape(context, surface, 13);
        bg.setStroke(dp(1), glass == null ? MaterialColors.layer(surface, ink, .22f) : glass.border);
        input.setBackground(bg);
        panel.addView(input, block(10));
        return input;
    }

    CheckBox checkbox(LinearLayout panel, int title, boolean checked) {
        CheckBox view = new CheckBox(context);
        view.setText(title);
        view.setTextColor(ink);
        view.setTextSize(14);
        view.setChecked(checked);
        view.setMinimumHeight(dp(48));
        panel.addView(view, block(6));
        return view;
    }

    void panelLabel(LinearLayout panel, String title) {
        TextView detail = label(title, 14, ink, false);
        detail.setTextIsSelectable(true);
        panel.addView(detail, block(10));
    }

    Button panelAction(LinearLayout panel, int title, boolean primary, Runnable open) {
        Button button = action(0, title, primary, open);
        panel.addView(button, block(8));
        return button;
    }

    View summary(int title) {
        TextView message = label(context.getString(title), 14, ink, false);
        message.setPadding(dp(12), dp(12), dp(12), dp(12));
        return message;
    }

    private Button action(int icon, int title, boolean main, Runnable open) {
        Button button = new Button(context);
        int foreground = main ? onPrimaryContainer : ink;
        button.setAllCaps(false);
        button.setText(title);
        button.setTextSize(15);
        button.setTypeface(null, Typeface.BOLD);
        button.setTextColor(foreground);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (icon != 0) {
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
            button.setCompoundDrawableTintList(ColorStateList.valueOf(foreground));
            button.setCompoundDrawablePadding(dp(12));
        } else {
            button.setCompoundDrawablePadding(dp(10));
        }
        button.setPaddingRelative(dp(16), dp(10), dp(16), dp(10));
        button.setMinHeight(dp(52));
        button.setStateListAnimator(null);
        button.setBackground(ChatBubble.ripple(context, main ? primaryContainer : softSurface(), foreground, 18));
        button.setOnClickListener(v -> open.run());
        return button;
    }

    private ImageButton iconAction(int resource, int description, Runnable open) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(resource);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageTintList(ColorStateList.valueOf(ink));
        button.setBackground(ChatBubble.ripple(context, softSurface(), ink, 17));
        String label = context.getString(description);
        button.setContentDescription(label);
        TooltipCompat.setTooltipText(button, label);
        button.setOnClickListener(v -> open.run());
        return button;
    }

    private ImageView icon(int resource, int tint) {
        ImageView icon = new ImageView(context);
        icon.setImageResource(resource);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setImageTintList(ColorStateList.valueOf(tint));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    private TextView label(String value, float size, int color, boolean bold) {
        TextView text = ChatBubble.text(context, value, size, color);
        if (bold) text.setTypeface(null, Typeface.BOLD);
        return text;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout.LayoutParams block(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private GradientDrawable surfaceShape(int fill, int radius) {
        GradientDrawable drawable = ChatBubble.shape(context, fill, radius);
        if (glass != null) drawable.setStroke(dp(1), glass.border);
        return drawable;
    }

    private int softSurface() { return glass == null ? MaterialColors.layer(surface, ink, .065f) : glass.panel; }
    private int dp(int value) { return ChatBubble.dp(context, value); }
}
