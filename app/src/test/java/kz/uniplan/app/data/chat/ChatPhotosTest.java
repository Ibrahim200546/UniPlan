package kz.uniplan.app.data.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.test.core.app.ApplicationProvider;

import java.io.ByteArrayOutputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ChatPhotosTest {
    private static final String A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    private static final String B = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String ROOM = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
    private static final String OTHER_ROOM = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";

    @Test public void validatesRemoteAvatarsBeforeAllocating() {
        assertNull(ChatPhotos.avatar(new byte[ChatPhotos.AVATAR_LIMIT + 1]));
        assertNull(ChatPhotos.avatar(encoded(161, Bitmap.CompressFormat.JPEG)));
        assertNull(ChatPhotos.avatar(encoded(160, Bitmap.CompressFormat.PNG)));
        Bitmap decoded = ChatPhotos.avatar(encoded(160, Bitmap.CompressFormat.JPEG));
        assertNotNull(decoded);
        assertEquals(160, decoded.getWidth());
        decoded.recycle();
    }

    @Test public void wallPhotoIsPrivatePerAccountAndRoomAndCanBeRemoved() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        ChatPhotos.saveWallpaper(context, A, ROOM, encoded(160, Bitmap.CompressFormat.JPEG));
        try {
            Bitmap decoded = ChatPhotos.wallpaper(context, A, ROOM);
            assertNotNull(decoded);
            decoded.recycle();
            assertNull(ChatPhotos.wallpaper(context, B, ROOM));
            assertNull(ChatPhotos.wallpaper(context, A, OTHER_ROOM));
            assertThrows(IllegalArgumentException.class,
                    () -> ChatPhotos.saveWallpaper(context, A, "../outside", new byte[]{1}));
        } finally {
            ChatPhotos.saveWallpaper(context, A, ROOM, null);
        }
        assertNull(ChatPhotos.wallpaper(context, A, ROOM));
    }

    private static byte[] encoded(int width, Bitmap.CompressFormat format) {
        Bitmap source = Bitmap.createBitmap(width, 20, Bitmap.Config.ARGB_8888);
        source.eraseColor(0xff8877ff);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        source.compress(format, 85, out);
        source.recycle();
        return out.toByteArray();
    }
}
