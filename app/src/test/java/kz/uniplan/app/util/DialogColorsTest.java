package kz.uniplan.app.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DialogColorsTest {
    @Test public void savedPresetsAndCustomPaletteDriveNormalDialogs() {
        for (boolean night : new boolean[]{false, true}) {
            for (int preset = 0; preset < 4; preset++) {
                checkStandard(AppearancePalette.preset(preset, night), night);
            }
            checkStandard(new AppearancePalette(0xff448baa, 0xff798182, 0xff818281, 32), night);
        }
    }

    @Test public void glassDialogIsNeutralAndReadableEvenAboveExtremeColors() {
        for (boolean night : new boolean[]{false, true}) {
            DialogColors tokens = DialogColors.from(AppearancePalette.preset(2, night), true, night);
            assertEquals(night ? 0 : 0xffffff, tokens.fill() & 0xffffff);
            assertTrue((tokens.fill() >>> 24) < 255);
            for (int background : new int[]{0xff000000, 0xffffffff, 0xfff24726, 0xff173684}) {
                checkInk(tokens, GlassColors.composite(background, tokens.fill()));
            }
        }
    }

    private static void checkStandard(AppearancePalette palette, boolean night) {
        DialogColors tokens = DialogColors.from(palette, false, night);
        assertEquals(palette.card, tokens.fill());
        assertEquals(palette.accentOn(palette.card), tokens.accent());
        checkInk(tokens, tokens.surface());
    }

    private static void checkInk(DialogColors tokens, int surface) {
        for (int ink : new int[]{tokens.foreground(), tokens.muted(), tokens.accent()}) {
            assertTrue(AppearancePalette.contrast(ink, surface) >= 4.5);
        }
    }
}
