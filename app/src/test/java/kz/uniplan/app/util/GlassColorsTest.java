package kz.uniplan.app.util;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

public class GlassColorsTest {
    @Test public void presetsHaveTranslucentCardsAndReadableBackdrop() {
        for (int i = 0; i < 4; i++) for (boolean night : new boolean[]{false, true}) {
            AppearancePalette p = AppearancePalette.preset(i, night);
            GlassColors.Card card = GlassColors.card(p.card, p);
            assertTrue((card.fill >>> 24) < 255);
            assertReadable(p, p.background, GlassColors.backdropTint(p.background, p));
            checkCard(p, p.card, card, 0xff000000);
            checkCard(p, p.card, card, 0xffffffff);
        }
    }

    @Test public void unusualUserPalettesStayReadableAgainstPhotos() {
        Random colors = new Random(1264);
        for (int i = 0; i < 150; i++) {
            AppearancePalette p = new AppearancePalette(colors.nextInt(), colors.nextInt(), colors.nextInt(), 18);
            GlassColors.Card card = GlassColors.card(p.card, p);
            for (int bg : new int[]{0xff000000, 0xffffffff, 0xff173c62, 0xfffc9d22}) {
                checkCard(p, p.card, card, bg);
            }
        }
    }

    @Test public void wallpaperIsVisibleAndReadableInLightDarkAndMidToneThemes() {
        for (AppearancePalette p : new AppearancePalette[]{
                AppearancePalette.defaults(false), AppearancePalette.defaults(true),
                new AppearancePalette(0xff777777,0xff9b9b9b,0xff6a585d,18),
                new AppearancePalette(0xff008d74,0xff167969,0xff737361,18)}) {
            GlassColors.Card tint = GlassColors.photo(p);
            int alpha = tint.fill >>> 24;
            assertTrue("Keep at least some photo visible",alpha < 240);
            for (int bg : new int[]{0xff000000,0xffffffff,0xfff54712,0xff0075cd}) {
                assertReadable(p, tint.textSurface, AppearancePalette.blend(bg,tint.fill,alpha/255.0));
            }
        }
    }

    private static void checkCard(AppearancePalette palette, int surface, GlassColors.Card card, int backdrop) {
        assertReadable(palette, card.textSurface, AppearancePalette.blend(backdrop, surface, (card.fill >>> 24) / 255.0));
    }

    private static void assertReadable(AppearancePalette p, int reference, int displayed) {
        assertTrue(AppearancePalette.contrast(p.foregroundOn(reference), displayed) >= 4.5);
        assertTrue(AppearancePalette.contrast(p.mutedOn(reference), displayed) >= 4.5);
        assertTrue(AppearancePalette.contrast(p.accentOn(reference), displayed) >= 4.5);
    }
}
