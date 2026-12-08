package kz.uniplan.app.util;

/** Shared tokens for a modal, including text contrast against its translucent surface. */
record DialogColors(int fill, int surface, int foreground, int accent, int muted) {
    static DialogColors from(AppearancePalette palette, boolean glass, boolean night) {
        if (!glass) {
            int surface = palette.card;
            return new DialogColors(surface, surface, palette.foregroundOn(surface),
                    palette.accentOn(surface), palette.mutedOn(surface));
        }
        // Stronger neutral veil for modal text over potentially busy underlying screens.
        int fill = GlassColors.neutral(night, night ? 171 : 169);
        int surface = GlassColors.composite(night ? 0xffffffff : 0xff000000, fill);
        return new DialogColors(fill, surface, GlassColors.foreground(night),
                GlassColors.emphasized(night), GlassColors.muted(night));
    }
}
