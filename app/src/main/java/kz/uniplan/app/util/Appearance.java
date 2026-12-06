package kz.uniplan.app.util;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.WindowCompat;
import androidx.core.widget.CompoundButtonCompat;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputLayout;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.ui.MainActivity;

/** Applies saved colors to Views without replacing activities or losing their forms. */
public final class Appearance {
    private Appearance() { }
    public static String subjectTone(int color) {
        float[] hsv=new float[3];Color.colorToHSV(color,hsv);
        if(hsv[0]<45||hsv[0]>=340)return "peach";
        if(hsv[0]<180)return "mint";
        if(hsv[0]<280)return "lavender";
        return "rose";
    }
    public static boolean isNight(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    public static AppearancePalette palette(Context context) { return UniPlanApp.get(context).prefs().appearance(isNight(context)); }
    public static void applyRoot(View root) {
        root.setTag(R.id.appearance_screen_root,Boolean.TRUE);
        AppearancePalette p=palette(root.getContext());
        walk(root,p,p.background,false,glass(root),null);
    }
    /** Adapter hook: call after binding. Subject color strips and ImageView tints are preserved. */
    public static void applyCard(MaterialCardView card) { AppearancePalette p=palette(card.getContext());walk(card,p,p.card,false,glass(card),null); }
    public static void applyCard(MaterialCardView card,String tone) {
        card.setTag(R.id.appearance_card_tone,tone);applyCard(card);
    }
    public static void applyRow(View row) { AppearancePalette p=palette(row.getContext());walk(row,p,p.background,false,glass(row),null); }
    public static void applyActivity(Activity activity) {
        View content=activity.findViewById(android.R.id.content);
        if(content==null)return;
        AppearancePalette p=palette(activity);
        View decor=activity.getWindow().getDecorView();
        UniPlanApp app=UniPlanApp.get(activity);
        Bitmap photo=activity instanceof MainActivity?app.backdrop().current(activity):null;
        Object saved=decor.getTag(R.id.appearance_window_palette);
        WindowSkin skin=saved instanceof WindowSkin?(WindowSkin)saved:null;
        if(skin==null||!p.equals(skin.palette)||skin.photo!=photo){
            skin=new WindowSkin(p,photo);
            decor.setTag(R.id.appearance_window_palette,skin);
            activity.getWindow().setBackgroundDrawable(photo==null
                    ? new ColorDrawable(p.background) : new PhotoBackdropDrawable(photo,skin.tint.fill));
            activity.getWindow().setStatusBarColor(p.background);activity.getWindow().setNavigationBarColor(p.background);
            boolean light=AppearancePalette.ink(skin.surface())==Color.BLACK;
            WindowCompat.getInsetsController(activity.getWindow(),decor).setAppearanceLightStatusBars(light);
            WindowCompat.getInsetsController(activity.getWindow(),decor).setAppearanceLightNavigationBars(light);
        }
        SettingsStore settings=app.prefs();
        walk(content,p,skin.surface(),false,settings.glassmorphism(),skin.tint==null?null:skin.tint.textSurface);
        if(content instanceof FrameLayout)syncSnowfall((FrameLayout)content,p,settings.snowfall());
    }
    /** A draft preview is excluded from the global pass until the user presses Apply. */
    private static final class WindowSkin {
        final AppearancePalette palette;
        final Bitmap photo;
        final GlassColors.Card tint;
        WindowSkin(AppearancePalette palette,Bitmap photo){
            this.palette=palette;this.photo=photo;this.tint=photo==null?null:GlassColors.photo(palette);
        }
        int surface(){return tint==null?palette.background:tint.textSurface;}
    }
    private static boolean glass(View view) {
        return UniPlanApp.get(view.getContext()).prefs().glassmorphism();
    }
    private static void syncSnowfall(FrameLayout content,AppearancePalette p,boolean enabled) {
        SnowfallView snow=(SnowfallView)content.getTag(R.id.appearance_snow_overlay);
        if(snow!=null&&snow.getParent()!=content){content.setTag(R.id.appearance_snow_overlay,null);snow=null;}
        if(!enabled){
            if(snow!=null){content.removeView(snow);content.setTag(R.id.appearance_snow_overlay,null);}
            return;
        }
        if(snow==null){
            snow=new SnowfallView(content.getContext());
            content.setTag(R.id.appearance_snow_overlay,snow);
            content.addView(snow,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        }
        snow.updateColors(p);
    }
    public static void preview(View root,AppearancePalette palette,boolean glass) {
        root.setTag(R.id.appearance_preview_root,Boolean.TRUE);
        root.setTag(R.id.appearance_screen_root,Boolean.TRUE);
        walk(root,palette,palette.background,true,glass,null);
    }
    private static ColorStateList colors(int enabled,int disabled) {
        return new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{disabled,enabled});
    }
    private static ColorStateList checked(int chosen,int normal) {
        return new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{chosen,normal});
    }
    private static final class Applied {
        final AppearancePalette palette;
        final int source, surface, fill, foreground, muted, accent;
        final boolean glass, photo;
        Applied(AppearancePalette palette,int source,boolean glass,boolean card,boolean photo){
            this.palette=palette;this.source=source;this.glass=glass;this.photo=photo;
            GlassColors.Card glaze=glass&&card?GlassColors.card(source,palette):null;
            this.surface=glaze==null?source:glaze.textSurface;
            this.fill=glaze==null?source:glaze.fill;
            this.foreground=palette.foregroundOn(surface);this.muted=palette.mutedOn(surface);this.accent=palette.accentOn(surface);
        }
        boolean same(AppearancePalette other,int background,boolean glass,boolean photo){return source==background&&this.glass==glass&&this.photo==photo&&palette.equals(other);}
    }
    private static void walk(View view,AppearancePalette p,int inherited,boolean preview,boolean glass,Integer photoSurface) {
        if(view instanceof SnowfallView)return;
        if(!preview&&Boolean.TRUE.equals(view.getTag(R.id.appearance_preview_root)))return;
        int surface=inherited;
        boolean screen=Boolean.TRUE.equals(view.getTag(R.id.appearance_screen_root));
        boolean photo=screen&&photoSurface!=null;
        if(screen)surface=photo?photoSurface:p.background;
        else if(view instanceof BottomNavigationView)surface=0xff1d302c;
        else if(view instanceof MaterialCardView){
            Object tone=view.getTag(R.id.appearance_card_tone);
            if(tone==null&&view.getTag() instanceof String)tone=view.getTag();
            surface=tone instanceof String?p.tone((String)tone):p.card;
        }
        else if(view instanceof Toolbar||view instanceof TabLayout)surface=p.background;
        else if(view.getId()==R.id.demoBanner)surface=AppearancePalette.blend(p.background,p.accent,0.13);
        else if(view instanceof MaterialButton||view instanceof TextInputLayout||view instanceof EditText||view instanceof CompoundButton||view instanceof ProgressBar)surface=inherited;
        else surface=opaqueBackground(view.getBackground(),inherited);
        Object previous=view.getTag(R.id.appearance_palette_tag);
        boolean changed=!(previous instanceof Applied)||!((Applied)previous).same(p,surface,glass,photo);
        Applied applied=changed?new Applied(p,surface,glass,view instanceof MaterialCardView,photo):(Applied)previous;
        surface=applied.surface;
        int foreground=applied.foreground,muted=applied.muted,accent=applied.accent;
        if(changed) {
            view.setTag(R.id.appearance_palette_tag,applied);
            if(screen){
                if(photo)view.setBackgroundColor(Color.TRANSPARENT);
                else if(glass){
                    int tint=GlassColors.backdropTint(surface,p);
                    view.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{tint,surface,tint}));
                } else view.setBackgroundColor(surface);
            }
            if(view.getId()==R.id.demoBanner)view.setBackgroundColor(surface);
            if(view instanceof MaterialCardView){
                MaterialCardView card=(MaterialCardView)view;card.setCardBackgroundColor(applied.fill);
                float density=view.getResources().getDisplayMetrics().density;
                card.setRadius(p.cornerDp*density);
                card.setStrokeWidth(glass?Math.max(1,Math.round(density)):0);card.setCardElevation(0);
                if(glass)card.setStrokeColor(AppearancePalette.blend(surface,foreground,0.22));
            }
            if(view instanceof Toolbar){
                Toolbar toolbar=(Toolbar)view;toolbar.setBackgroundColor(surface);toolbar.setTitleTextColor(foreground);toolbar.setSubtitleTextColor(muted);
            }
            if(view instanceof BottomNavigationView){
                BottomNavigationView nav=(BottomNavigationView)view;
                GradientDrawable background=new GradientDrawable();background.setColor(surface);
                background.setCornerRadius(26*view.getResources().getDisplayMetrics().density);
                nav.setBackground(background);nav.setBackgroundTintList(ColorStateList.valueOf(surface));nav.setElevation(0);
                int indicator=0xff36574f;
                nav.setItemIconTintList(checked(0xffbcf2df,0xffb9c9c3));nav.setItemTextColor(checked(0xffbcf2df,0xffb9c9c3));
                nav.setItemActiveIndicatorColor(ColorStateList.valueOf(indicator));
            }
            if(view instanceof TabLayout){
                TabLayout tabs=(TabLayout)view;tabs.setBackgroundColor(surface);tabs.setTabTextColors(muted,accent);tabs.setSelectedTabIndicatorColor(accent);
            }
            if(view instanceof TextInputLayout){
                TextInputLayout input=(TextInputLayout)view;
                if(input.getBoxBackgroundMode()!=TextInputLayout.BOX_BACKGROUND_NONE)input.setBoxBackgroundColor(AppearancePalette.blend(surface,p.card,0.7));
                input.setBoxStrokeColorStateList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_focused},new int[]{}},new int[]{accent,AppearancePalette.blend(surface,foreground,0.22)}));
                input.setDefaultHintTextColor(ColorStateList.valueOf(muted));input.setHintTextColor(ColorStateList.valueOf(accent));
                input.setHelperTextColor(ColorStateList.valueOf(muted));input.setCounterTextColor(ColorStateList.valueOf(muted));
                int error=AppearancePalette.legible(0xffb3261e,surface);input.setErrorTextColor(ColorStateList.valueOf(error));input.setCounterOverflowTextColor(ColorStateList.valueOf(error));
                input.setEndIconTintList(ColorStateList.valueOf(foreground));input.setStartIconTintList(ColorStateList.valueOf(foreground));
            }
            if(view instanceof MaterialButton)styleButton((MaterialButton)view,p,surface);
            else if(view instanceof TextView){
                TextView text=(TextView)view;
                int ink="muted".equals(view.getTag())?muted:"accent".equals(view.getTag())?accent:foreground;
                text.setTextColor(colors(ink,muted));text.setHintTextColor(muted);
                if(view instanceof EditText){
                    text.setHighlightColor((p.accent&0xffffff)|0x55000000);
                    if(Build.VERSION.SDK_INT>=29&&((EditText)view).getTextCursorDrawable()!=null)((EditText)view).getTextCursorDrawable().mutate().setTint(accent);
                }
            }
            if(view instanceof CompoundButton){
                CompoundButtonCompat.setButtonTintList((CompoundButton)view,checked(accent,muted));
                if(view instanceof MaterialSwitch) {
                    MaterialSwitch toggle=(MaterialSwitch)view;
                    toggle.setThumbTintList(checked(AppearancePalette.ink(accent),muted));
                    toggle.setTrackTintList(checked(accent,AppearancePalette.blend(surface,foreground,0.22)));
                }
                if(view instanceof MaterialCheckBox)((MaterialCheckBox)view).setButtonIconTintList(ColorStateList.valueOf(AppearancePalette.ink(accent)));
            }
            if(view instanceof ProgressBar){
                ProgressBar progress=(ProgressBar)view;progress.setIndeterminateTintList(ColorStateList.valueOf(accent));progress.setProgressTintList(ColorStateList.valueOf(accent));
                progress.setProgressBackgroundTintList(ColorStateList.valueOf(AppearancePalette.blend(surface,foreground,0.2)));
                if(view instanceof SeekBar)((SeekBar)view).setThumbTintList(ColorStateList.valueOf(accent));
            }
        }
        // NavigationUI may replace the Up icon without changing the toolbar's palette.
        if(view instanceof Toolbar){Toolbar toolbar=(Toolbar)view;if(toolbar.getNavigationIcon()!=null)toolbar.getNavigationIcon().mutate().setTint(foreground);if(toolbar.getOverflowIcon()!=null)toolbar.getOverflowIcon().mutate().setTint(foreground);}
        // These components already manage selected, focused, and error text states.
        if(view instanceof BottomNavigationView||view instanceof TabLayout)return;
        if(view instanceof TextInputLayout){EditText edit=((TextInputLayout)view).getEditText();if(edit!=null)walk(edit,p,surface,preview,glass,photoSurface);return;}
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int index=0;index<group.getChildCount();index++)walk(group.getChildAt(index),p,surface,preview,glass,photoSurface);}
    }
    private static int opaqueBackground(Drawable drawable,int fallback) {
        Integer color=null;
        if(drawable instanceof ColorDrawable)color=((ColorDrawable)drawable).getColor();
        else if(drawable instanceof MaterialShapeDrawable&&((MaterialShapeDrawable)drawable).getFillColor()!=null)color=((MaterialShapeDrawable)drawable).getFillColor().getDefaultColor();
        return color!=null&&Color.alpha(color)==255?color:fallback;
    }
    private static void styleButton(MaterialButton button,AppearancePalette p,int surface){
        // The Google sign-in button keeps its brand colors and full-color icon.
        if(button.getId()==R.id.google)return;
        Object stored=button.getTag(R.id.appearance_button_kind);
        int kind;
        if(stored instanceof Integer)kind=(Integer)stored;
        else{ColorStateList tint=button.getBackgroundTintList();kind=button.getStrokeWidth()>0?1:tint!=null&&Color.alpha(tint.getDefaultColor())==0?2:0;button.setTag(R.id.appearance_button_kind,kind);}
        int accent=p.accentOn(surface);
        int background=kind==0?p.accent:Color.TRANSPARENT;
        int foreground=kind==0?AppearancePalette.ink(p.accent):accent;
        int disabledBackground=kind==0?AppearancePalette.blend(p.accent,surface,0.55):Color.TRANSPARENT;
        int disabledText=kind==0?AppearancePalette.ink(disabledBackground):p.mutedOn(surface);
        button.setBackgroundTintList(colors(background,disabledBackground));button.setTextColor(colors(foreground,disabledText));
        button.setIconTint(colors(foreground,disabledText));if(kind==1)button.setStrokeColor(colors(accent,p.mutedOn(surface)));
        button.setCornerRadius(Math.round(p.cornerDp*button.getResources().getDisplayMetrics().density));
        button.setRippleColor(ColorStateList.valueOf((foreground&0xffffff)|0x26000000));
    }
}
