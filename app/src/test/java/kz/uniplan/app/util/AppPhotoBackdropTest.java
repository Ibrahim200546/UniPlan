package kz.uniplan.app.util;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.core.app.ApplicationProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppPhotoBackdropTest {
    @Test public void wallpaperIsScopedToLocalAccountAndCanBeReset() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File a = AppPhotoBackdrop.fileFor(context, "demo-1");
        File b = AppPhotoBackdrop.fileFor(context, "demo-2");
        assertNotEquals(a, b);
        assertEquals(context.getNoBackupFilesDir(), a.getParentFile().getParentFile());
        assertTrue(a.getName().matches("[0-9a-f]{64}\\.jpg"));
        AppPhotoBackdrop.write(a, encodedPhoto(36));
        try {
            Bitmap decoded = AppPhotoBackdrop.read(a);
            assertNotNull(decoded);
            assertEquals(36, decoded.getWidth());
            decoded.recycle();
            assertNull(AppPhotoBackdrop.read(b));
            AppPhotoBackdrop.write(a, encodedPhoto(1281));
            assertNull(AppPhotoBackdrop.read(a));
        } finally { AppPhotoBackdrop.write(a, null); }
        assertFalse(a.exists());
        assertNull(AppPhotoBackdrop.read(a));
    }

    @Test public void glassSoftensThePhotoWithoutChangingOrEnlargingTheOriginal() {
        Bitmap photo = Bitmap.createBitmap(720, 480, Bitmap.Config.ARGB_8888);
        Bitmap soft = PhotoBackdropDrawable.soften(photo);
        assertNotSame(photo, soft);
        assertEquals(144, soft.getWidth());
        assertEquals(96, soft.getHeight());
        assertEquals(720, photo.getWidth());
        assertFalse(photo.isRecycled());
        assertSame(soft, PhotoBackdropDrawable.soften(soft));
        soft.recycle();
        photo.recycle();
    }

    private static byte[] encodedPhoto(int width) {
        Bitmap sample = Bitmap.createBitmap(width, 20, Bitmap.Config.ARGB_8888);
        sample.eraseColor(0xff0c345d);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sample.compress(Bitmap.CompressFormat.JPEG, 85, out);
        sample.recycle();
        return out.toByteArray();
    }
}
