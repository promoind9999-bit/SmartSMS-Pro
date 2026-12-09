package com.smartsms.pro.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class IosBubbleDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final boolean isSent;
    private final boolean showTail;
    private final float radius;
    private final float tailWidth;
    private final int topColor;
    private final int bottomColor;

    public IosBubbleDrawable(int topColor, int bottomColor, boolean isSent, boolean showTail, float density) {
        this.topColor = topColor;
        this.bottomColor = bottomColor;
        this.paint.setStyle(Paint.Style.FILL);
        this.isSent = isSent;
        this.showTail = showTail;
        this.radius = 18f * density;
        this.tailWidth = 7f * density;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;

        if (topColor != bottomColor) {
            paint.setShader(new LinearGradient(
                    0, b.top, 0, b.bottom,
                    topColor, bottomColor, Shader.TileMode.CLAMP
            ));
        } else {
            paint.setShader(null);
            paint.setColor(topColor);
        }

        path.reset();
        float left = isSent ? b.left : b.left + tailWidth;
        float right = isSent ? b.right - tailWidth : b.right;
        float top = b.top;
        float bottom = b.bottom;

        RectF rect = new RectF(left, top, right, bottom);
        path.addRoundRect(rect, radius, radius, Path.Direction.CW);

        if (showTail) {
            if (isSent) {
                path.moveTo(right - (radius * 0.4f), bottom);
                path.quadTo(right + (tailWidth * 0.2f), bottom, b.right, bottom);
                path.quadTo(right, bottom - (tailWidth * 1.1f), right, bottom - (radius * 0.7f));
                path.close();
            } else {
                path.moveTo(left + (radius * 0.4f), bottom);
                path.quadTo(left - (tailWidth * 0.2f), bottom, b.left, bottom);
                path.quadTo(left, bottom - (tailWidth * 1.1f), left, bottom - (radius * 0.7f));
                path.close();
            }
        }

        canvas.drawPath(path, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
