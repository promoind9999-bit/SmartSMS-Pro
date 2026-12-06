package com.smartsms.pro.parser;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.MediaStore;

public class BrandHelper {

    public static class BrandStyle {
        public final String tag;
        public final int bgColor;
        public final int textColor;

        public BrandStyle(String tag, int bgColor, int textColor) {
            this.tag = tag;
            this.bgColor = bgColor;
            this.textColor = textColor;
        }
    }

    // ලංකාවේ බැංකු සහ Telco ආයතනවල Official Brand Colors
    public static BrandStyle detectBrand(String sender) {
        if (sender == null) return null;
        String s = sender.toLowerCase().trim();

        if (s.contains("boc")) return new BrandStyle("BOC", Color.parseColor("#FACC15"), Color.parseColor("#111827"));
        if (s.contains("combank") || s.contains("commercial")) return new BrandStyle("CB", Color.parseColor("#0057B8"), Color.WHITE);
        if (s.contains("sampath")) return new BrandStyle("SB", Color.parseColor("#EA580C"), Color.WHITE);
        if (s.contains("hnb")) return new BrandStyle("HNB", Color.parseColor("#1D4ED8"), Color.parseColor("#FDE047"));
        if (s.contains("peoples") || s.contains("pb")) return new BrandStyle("PB", Color.parseColor("#B91C1C"), Color.parseColor("#FDE047"));
        if (s.contains("nsb")) return new BrandStyle("NSB", Color.parseColor("#CA8A04"), Color.WHITE);
        if (s.contains("seylan")) return new BrandStyle("SEY", Color.parseColor("#DC2626"), Color.WHITE);
        if (s.contains("ndb")) return new BrandStyle("NDB", Color.parseColor("#991B1B"), Color.WHITE);
        if (s.contains("frimi")) return new BrandStyle("FriMi", Color.parseColor("#0D9488"), Color.WHITE);
        if (s.contains("ezcash") || s.contains("ez cash")) return new BrandStyle("eZ", Color.parseColor("#E11D48"), Color.WHITE);
        if (s.contains("genie")) return new BrandStyle("genie", Color.parseColor("#7C3AED"), Color.WHITE);
        if (s.contains("dialog") || s.contains("dpay")) return new BrandStyle("Dialog", Color.parseColor("#BE123C"), Color.parseColor("#FDE047"));
        if (s.contains("mobitel") || s.contains("slt")) return new BrandStyle("SLT", Color.parseColor("#0284C7"), Color.parseColor("#A3E635"));
        if (s.contains("hutch")) return new BrandStyle("Hutch", Color.parseColor("#F97316"), Color.WHITE);
        if (s.contains("airtel")) return new BrandStyle("airtel", Color.parseColor("#DC2626"), Color.WHITE);

        return null;
    }

    // Contact Photo එක Circular Bitmap එකක් විදියට Load කිරීම
    public static Drawable loadCircularContactPhoto(Context context, String photoUriStr) {
        if (photoUriStr == null || photoUriStr.isEmpty()) return null;
        try {
            Bitmap src = MediaStore.Images.Media.getBitmap(context.getContentResolver(), Uri.parse(photoUriStr));
            if (src == null) return null;

            int size = Math.min(src.getWidth(), src.getHeight());
            Bitmap squared = Bitmap.createBitmap(src, (src.getWidth() - size) / 2, (src.getHeight() - size) / 2, size, size);
            Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);

            Canvas canvas = new Canvas(output);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new BitmapShader(squared, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            float r = size / 2f;
            canvas.drawCircle(r, r, r, paint);

            return new BitmapDrawable(context.getResources(), output);
        } catch (Exception e) {
            return null;
        }
    }

    // Bank / Telco Brand Badge Drawable එකක් නිර්මාණය කිරීම
    public static Drawable createBrandLogoDrawable(Context context, BrandStyle style) {
        int size = (int) (48 * context.getResources().getDisplayMetrics().density);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(style.bgColor);
        canvas.drawOval(new RectF(0, 0, size, size), bgPaint);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(style.textColor);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(style.tag.length() > 4 ? size * 0.26f : (style.tag.length() > 2 ? size * 0.32f : size * 0.40f));

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float y = (size / 2f) - ((fm.ascent + fm.descent) / 2f);
        canvas.drawText(style.tag, size / 2f, y, textPaint);

        return new BitmapDrawable(context.getResources(), bmp);
    }
}
