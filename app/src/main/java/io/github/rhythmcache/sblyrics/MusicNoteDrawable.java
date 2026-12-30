package io.github.rhythmcache.sblyrics;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * Self-contained vector music note drawable that works in both SystemUI and the settings app
 * without cross-package resource lookups.
 */
final class MusicNoteDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path basePath = new Path();
    private final Path scaledPath = new Path();
    private final Matrix matrix = new Matrix();
    private final int sizePx;

    MusicNoteDrawable(int sizePx) {
        this.sizePx = Math.max(1, sizePx);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);

        // Material-style music note in 24x24 viewport:
        // M12,3 v10.55 c-0.59,-0.34 -1.27,-0.55 -2,-0.55 c-2.21,0 -4,1.79 -4,4
        // s1.79,4 4,4 s4,-1.79 4,-4 V7 h4 V3 h-6 z
        basePath.moveTo(12f, 3f);
        basePath.lineTo(12f, 13.55f);
        basePath.cubicTo(11.41f, 13.21f, 10.73f, 13f, 10f, 13f);
        basePath.cubicTo(7.79f, 13f, 6f, 14.79f, 6f, 17f);
        basePath.cubicTo(6f, 19.21f, 7.79f, 21f, 10f, 21f);
        basePath.cubicTo(12.21f, 21f, 14f, 19.21f, 14f, 17f);
        basePath.lineTo(14f, 7f);
        basePath.lineTo(18f, 7f);
        basePath.lineTo(18f, 3f);
        basePath.close();
    }

    void setColor(int color) {
        if (paint.getColor() != color) {
            paint.setColor(color);
            invalidateSelf();
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float sx = b.width() / 24f;
        float sy = b.height() / 24f;
        matrix.reset();
        matrix.setScale(sx, sy);
        matrix.postTranslate(b.left, b.top);
        basePath.transform(matrix, scaledPath);
        canvas.drawPath(scaledPath, paint);
    }

    @Override
    public int getIntrinsicWidth() {
        return sizePx;
    }

    @Override
    public int getIntrinsicHeight() {
        return sizePx;
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
