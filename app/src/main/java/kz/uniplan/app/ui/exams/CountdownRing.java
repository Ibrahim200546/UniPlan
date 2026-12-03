package kz.uniplan.app.ui.exams;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import java.util.Locale;
import kz.uniplan.app.R;
import kz.uniplan.app.util.Appearance;
import kz.uniplan.app.util.AppearancePalette;

/** Scale-independent tick marks and centered decimal number. */
final class CountdownRing extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String label;
    private String value = "";
    private int lit;
    CountdownRing(Context context, int labelId) {
        super(context);
        label = context.getString(labelId);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    void update(long n, int scale) {
        String formatted = n < 0 ? getContext().getString(R.string.exam_dash)
                : String.format(Locale.getDefault(), "%02d", n);
        int filled = n <= 0 ? 0 : (int) Math.max(1, Math.min(60, n * 60 / scale));
        if (formatted.equals(value) && lit == filled) return;
        value = formatted;
        lit = filled;
        setContentDescription(getContext().getString(R.string.exam_count_unit, label, value));
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float radius = Math.min(getWidth(), getHeight()) * .43f;
        float x = getWidth() / 2f, y = getHeight() / 2f;
        AppearancePalette p = Appearance.palette(getContext());
        int accent = p.accentOn(p.background);
        paint.setStrokeWidth(radius * .032f);
        for (int i = 0; i < 60; i++) {
            double angle = (i * 6 - 90) * Math.PI / 180;
            float dx = (float) Math.cos(angle) * radius, dy = (float) Math.sin(angle) * radius;
            paint.setColor(i < lit ? accent : AppearancePalette.blend(p.background, accent, .22));
            canvas.drawLine(x + dx * .82f, y + dy * .82f, x + dx, y + dy, paint);
        }
        paint.setColor(accent);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        paint.setTextSize(radius * .95f);
        float width = paint.measureText(value);
        if (width > radius * 1.5f) paint.setTextSize(paint.getTextSize() * radius * 1.5f / width);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(value, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }
}
