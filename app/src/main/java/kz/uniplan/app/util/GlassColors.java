package kz.uniplan.app.util;

/** Colors for an optional frosted-glass look; no GPU blur or opaque backdrop assumptions. */
final class GlassColors {
    static final class Card {
        final int fill, textSurface;
        Card(int fill, int textSurface) { this.fill = fill; this.textSurface = textSurface; }
    }

    private GlassColors() {}

    static int backdropTint(int surface, AppearancePalette palette) {
        int foreground = palette.foregroundOn(surface);
        int muted = palette.mutedOn(surface);
        int accent = palette.accentOn(surface);
        int toward = AppearancePalette.ink(surface) == 0xff000000 ? 0xffffffff : 0xff000000;
        int highlight = AppearancePalette.blend(palette.accent, toward, 0.58);
        for (int percent = 16; percent > 0; percent--) {
            int tint = AppearancePalette.blend(surface, highlight, percent / 100.0);
            if (readable(tint, foreground, muted, accent)) return tint;
        }
        return surface;
    }

    static Card card(int surface, AppearancePalette palette) {
        return safeTint(surface, palette, 226, 4);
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
