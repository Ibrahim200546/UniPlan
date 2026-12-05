package kz.uniplan.app.widgets;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import kz.uniplan.app.util.AppearancePalette;

/** Launcher-compatible snapshot of the 60-tick countdown face used on the Exams screen. */
final class ExamRingGraphic {
    private ExamRingGraphic() {}

    static int filled(long count, int scale) {
        return count <= 0 ? 0 : (int) Math.max(1, Math.min(60, count * 60.0 / scale));
    }

    static Bitmap draw(String value, long count, int scale, int background, int accent) {
        int size = 96;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float center = size / 2f, radius = size * .43f;
        int lit = filled(count, scale);
        int muted = AppearancePalette.blend(background, accent, .24);
        paint.setStrokeWidth(radius * .042f);
        for (int i = 0; i < 60; i++) {
            double angle = (i * 6 - 90) * Math.PI / 180;
            float dx = (float) Math.cos(angle) * radius;
            float dy = (float) Math.sin(angle) * radius;
            paint.setColor(i < lit ? accent : muted);
            canvas.drawLine(center + dx * .82f, center + dy * .82f, center + dx, center + dy, paint);
        }
        paint.setColor(accent);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        paint.setTextSize(radius * .95f);
        float width = paint.measureText(value);
        if (width > radius * 1.5f) paint.setTextSize(paint.getTextSize() * radius * 1.5f / width);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(value, center, center - (paint.ascent() + paint.descent()) / 2, paint);
        return bitmap;
    }
}
