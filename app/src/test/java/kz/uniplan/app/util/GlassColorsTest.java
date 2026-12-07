package kz.uniplan.app.util;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

public class GlassColorsTest {
    @Test public void glassFillsAreNeutralAndLeaveMostOfTheBackdropVisible() {
        for (boolean night : new boolean[]{false, true}) {
            for (int fill : new int[]{GlassColors.card(night), GlassColors.chrome(night)}) {
                assertTrue((fill >>> 24) > 0);
                assertTrue((fill >>> 24) <= 64);
                assertEquals(night ? 0 : 0xffffff, fill & 0xffffff);
            }
            assertEquals(0xffffff, GlassColors.border(night) & 0xffffff);
            assertTrue((GlassColors.border(night) >>> 24) < 255);
        }
    }

    @Test public void glassInkRemainsReadableOnPhotosAndNestedPanels() {
        Random colors = new Random(1264);
        for (boolean night : new boolean[]{false, true}) {
            for (int bg : new int[]{0xff000000, 0xffffffff, 0xff173c62, 0xfffc9d22}) {
                checkGlass(night, bg);
            }
            for (int bg : GlassColors.gradient(night)) checkInk(night, bg);
            for (int i = 0; i < 200; i++) checkGlass(night, colors.nextInt() | 0xff000000);
        }
    }

    private static void checkGlass(boolean night, int backdrop) {
        int photo = GlassColors.composite(backdrop, GlassColors.scrim(night));
        int card = GlassColors.composite(photo, GlassColors.card(night));
        checkInk(night, photo);
        checkInk(night, card);
        checkInk(night, GlassColors.composite(card, GlassColors.chrome(night)));
    }

    private static void checkInk(boolean night, int displayed) {
        for (int ink : new int[]{GlassColors.foreground(night), GlassColors.muted(night),
                GlassColors.emphasized(night)}) {
            assertTrue(AppearancePalette.contrast(ink, displayed) >= 4.5);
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

    private static void assertReadable(AppearancePalette p, int reference, int displayed) {
        assertTrue(AppearancePalette.contrast(p.foregroundOn(reference), displayed) >= 4.5);
        assertTrue(AppearancePalette.contrast(p.mutedOn(reference), displayed) >= 4.5);
        assertTrue(AppearancePalette.contrast(p.accentOn(reference), displayed) >= 4.5);
    }
}
