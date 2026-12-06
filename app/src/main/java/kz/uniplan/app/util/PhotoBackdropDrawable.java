package kz.uniplan.app.util;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Center-cropped wallpaper with a palette-specific contrast layer over it. */
final class PhotoBackdropDrawable extends Drawable {
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint tint = new Paint();
    private final Bitmap bitmap;
    private final BitmapShader shader;

    PhotoBackdropDrawable(Bitmap bitmap, int scrim) {
        this.bitmap = bitmap;
        shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        photo.setShader(shader);
        tint.setColor(scrim);
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float scale = Math.max(bounds.width() / (float) bitmap.getWidth(), bounds.height() / (float) bitmap.getHeight());
        Matrix transform = new Matrix();
        transform.setScale(scale, scale);
        transform.postTranslate(bounds.exactCenterX() - bitmap.getWidth() * scale / 2,
                bounds.exactCenterY() - bitmap.getHeight() * scale / 2);
        shader.setLocalMatrix(transform);
    }

    @Override public void draw(Canvas canvas) {
        canvas.drawRect(getBounds(), photo);
        canvas.drawRect(getBounds(), tint);
    }

    @Override public void setAlpha(int alpha) { photo.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { photo.setColorFilter(filter); invalidateSelf(); }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
