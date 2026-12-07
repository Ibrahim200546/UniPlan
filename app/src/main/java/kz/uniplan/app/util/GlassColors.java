package kz.uniplan.app.util;

/** Neutral glass surfaces and separately computed contrast for arbitrary wallpapers. */
final class GlassColors {
    static final class Card {
        final int fill, textSurface;
        Card(int fill, int textSurface) { this.fill = fill; this.textSurface = textSurface; }
    }

    private GlassColors() {}

    // A neutral base scrim keeps every label readable even over the worst possible photo.
    // Each panel only adds a light veil, rather than re-applying a solid card color.
    static int scrim(boolean night) { return neutral(night, night ? 150 : 140); }

    static int textSurface(boolean night) {
        return composite(night ? 0xffffffff : 0xff000000, scrim(night));
    }

    static int neutral(boolean night, int alpha) {
        return (alpha << 24) | (night ? 0 : 0xffffff);
    }

    static int card(boolean night) { return neutral(night, night ? 29 : 47); }

    static int chrome(boolean night) { return neutral(night, night ? 37 : 63); }

    static int border(boolean night) { return night ? 0x55ffffff : 0xd0ffffff; }

    static int foreground(boolean night) { return night ? 0xfffafafa : 0xff151515; }

    static int muted(boolean night) {
        return AppearancePalette.legible(night ? 0xffe5e5e5 : 0xff3f3f3f, textSurface(night));
    }

    static int emphasized(boolean night) { return night ? 0xffffffff : 0xff000000; }

    static int composite(int backdrop, int overlay) {
        return AppearancePalette.blend(backdrop, overlay, (overlay >>> 24) / 255.0);
    }

    static int[] gradient(boolean night) {
        int veil = scrim(night);
        return new int[]{composite(0xff7862f2, veil), composite(0xff168fdf, veil),
                composite(0xff4e8cdb, veil), composite(0xff9975e9, veil)};
    }

    static Card photo(AppearancePalette palette) {
        int surface = palette.background;
        Card selected = safeTint(surface, palette, 176, 8);
        if ((selected.fill >>> 24) < 240) return selected;
        // A mid-tone custom palette may otherwise leave too little contrast to show the photo.
        int toward = AppearancePalette.ink(surface) == 0xff000000 ? 0xffffffff : 0xff000000;
        return safeTint(AppearancePalette.blend(surface, toward, 0.36), palette, 176, 8);
    }

    private static Card safeTint(int surface, AppearancePalette palette, int first, int step) {
        for (int opacity = first; opacity < 255; opacity += step) {
            // An arbitrary photo may be behind the surface. Check both extreme backdrops.
            int dark = AppearancePalette.blend(0xff000000, surface, opacity / 255.0);
            int light = AppearancePalette.blend(0xffffffff, surface, opacity / 255.0);
            int worst = AppearancePalette.ink(surface) == 0xff000000 ? dark : light;
            int fg = palette.foregroundOn(worst), muted = palette.mutedOn(worst), accent = palette.accentOn(worst);
            if (readable(dark, fg, muted, accent) && readable(light, fg, muted, accent)) {
                return new Card((surface & 0xffffff) | (opacity << 24), worst);
            }
        }
        return new Card(surface, surface);
    }

    private static boolean readable(int bg, int fg, int muted, int accent) {
        return AppearancePalette.contrast(fg, bg) >= 4.5
                && AppearancePalette.contrast(muted, bg) >= 4.5
                && AppearancePalette.contrast(accent, bg) >= 4.5;
    }
}
