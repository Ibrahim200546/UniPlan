package kz.uniplan.app.data.chat;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.util.AtomicFile;

import androidx.annotation.RequiresApi;
import android.media.ExifInterface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/** User-picked images only. Wallpaper files never leave the account's no-backup directory. */
public final class ChatPhotos {
    public static final int AVATAR_LIMIT = 24 * 1024;
    private static final int WALLPAPER_LIMIT = 750 * 1024;
    private static final int MAX_SOURCE_EDGE = 32_768;

    public enum Kind {
        AVATAR(160, AVATAR_LIMIT), WALLPAPER(1280, WALLPAPER_LIMIT);
        final int edge, limit;
        Kind(int edge, int limit) { this.edge = edge; this.limit = limit; }
    }

    private ChatPhotos() {}

    public static byte[] picked(ContentResolver resolver, Uri uri, Kind kind) throws IOException {
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))
            throw new IOException("Expected a selected document");
        Bitmap bitmap = Build.VERSION.SDK_INT >= 28
                ? decodeModern(resolver, uri, kind.edge)
                : decodeLegacy(resolver, uri, kind.edge);
        if (bitmap == null) throw new IOException("Unreadable image");
        try {
            // Crop the portrait before encoding so other clients never receive off-crop pixels.
            int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
            Bitmap cropped = kind == Kind.AVATAR ? Bitmap.createBitmap(bitmap,
                    (bitmap.getWidth() - side) / 2, (bitmap.getHeight() - side) / 2, side, side) : bitmap;
            try {
                for (int quality = 88; quality >= 28; quality -= 15) {
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    if (cropped.compress(Bitmap.CompressFormat.JPEG, quality, output)
                            && output.size() <= kind.limit) return output.toByteArray();
                }
                throw new IOException("Photo too large");
            } finally {
                if (cropped != bitmap) cropped.recycle();
            }
        } finally {
            bitmap.recycle();
        }
    }

    @RequiresApi(28)
    private static Bitmap decodeModern(ContentResolver resolver, Uri uri, int edge) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            if (!validSource(width, height)) throw new IllegalArgumentException("Invalid image size");
            int max = Math.max(width, height);
            if (max > edge) decoder.setTargetSize(Math.max(1, width * edge / max),
                    Math.max(1, height * edge / max));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    private static Bitmap decodeLegacy(ContentResolver resolver, Uri uri, int edge) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = open(resolver, uri)) { BitmapFactory.decodeStream(input, null, bounds); }
        if (!validSource(bounds.outWidth, bounds.outHeight)) throw new IOException("Invalid image size");
        BitmapFactory.Options sampled = new BitmapFactory.Options();
        sampled.inSampleSize = 1;
        int max = Math.max(bounds.outWidth, bounds.outHeight);
        while (max / sampled.inSampleSize > edge) sampled.inSampleSize *= 2;
        Bitmap result;
        try (InputStream input = open(resolver, uri)) { result = BitmapFactory.decodeStream(input, null, sampled); }
        if (result == null) throw new IOException("Unreadable image");
        android.graphics.Matrix orient = new android.graphics.Matrix();
        try (InputStream input = open(resolver, uri)) {
            ExifInterface exif = new ExifInterface(input);
            switch (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: orient.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: orient.postRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: orient.postScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: orient.postScale(-1, 1); orient.postRotate(270); break;
                case ExifInterface.ORIENTATION_ROTATE_90: orient.postRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: orient.postScale(-1, 1); orient.postRotate(90); break;
                case ExifInterface.ORIENTATION_ROTATE_270: orient.postRotate(270); break;
                default: break;
            }
        } catch (IOException | RuntimeException ignored) { /* Format has no readable EXIF orientation. */ }
        if (orient.isIdentity()) return result;
        Bitmap rotated = Bitmap.createBitmap(result, 0, 0, result.getWidth(), result.getHeight(), orient, true);
        if (rotated != result) result.recycle();
        return rotated;
    }

    private static InputStream open(ContentResolver resolver, Uri uri) throws IOException {
        InputStream input = resolver.openInputStream(uri);
        if (input == null) throw new IOException("Unreadable image");
        return input;
    }

    private static boolean validSource(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_SOURCE_EDGE && height <= MAX_SOURCE_EDGE;
    }

    /** Validate remote bytes and dimensions before allocating; no URI or network image loader. */
    public static Bitmap avatar(byte[] jpeg) {
        if (jpeg == null || jpeg.length < 4 || jpeg.length > AVATAR_LIMIT
                || jpeg[0] != (byte) 0xff || jpeg[1] != (byte) 0xd8
                || jpeg[jpeg.length - 2] != (byte) 0xff || jpeg[jpeg.length - 1] != (byte) 0xd9) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
        if (options.outWidth < 1 || options.outHeight < 1
                || options.outWidth > Kind.AVATAR.edge || options.outHeight > Kind.AVATAR.edge
                || !"image/jpeg".equals(options.outMimeType)) return null;
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
    }

    public static Bitmap wallpaper(Context context, String uid, String room) {
        AtomicFile file = new AtomicFile(wallpaperFile(context, uid, room));
        if (file.getBaseFile().length() > WALLPAPER_LIMIT) return null;
        try (InputStream input = file.openRead()) {
            Bitmap bitmap = BitmapFactory.decodeStream(input);
            if (bitmap == null) return null;
            if (bitmap.getWidth() <= Kind.WALLPAPER.edge && bitmap.getHeight() <= Kind.WALLPAPER.edge)
                return bitmap;
            bitmap.recycle();
        } catch (IOException | RuntimeException ignored) { /* A missing file means the default wallpaper. */ }
        return null;
    }

    public static void saveWallpaper(Context context, String uid, String room, byte[] jpeg) throws IOException {
        File destination = wallpaperFile(context, uid, room);
        if (jpeg == null) {
            new AtomicFile(destination).delete();
            if (destination.exists()) throw new IOException("Could not remove wallpaper");
            return;
        }
        if (jpeg.length == 0 || jpeg.length > WALLPAPER_LIMIT) throw new IOException("Invalid wallpaper size");
        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new IOException("No photo directory");
        AtomicFile file = new AtomicFile(destination);
        FileOutputStream output = file.startWrite();
        try {
            output.write(jpeg);
            file.finishWrite(output);
        } catch (IOException | RuntimeException problem) {
            file.failWrite(output);
            throw problem;
        }
    }

    static File wallpaperFile(Context context, String uid, String room) {
        return new File(new File(new File(context.getNoBackupFilesDir(), "chat-wallpapers"),
                UUID.fromString(uid).toString()), UUID.fromString(room).toString() + ".jpg");
    }
}
