package com.m.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import java.util.Locale;

/**
 * 100% original supersampled (192x192) linear-gradient outline icon pack ("M Linear Gradient").
 * Every glyph uses mathematically exact vector geometry, crisp rounded stroke joins,
 * dual-pass dark readability underlay, and dynamic multi-stop gradients extracted directly
 * from each app's original system icon.
 */
public final class LinearGradientIconRenderer {
    public static final int VECTOR_SIZE = 192;
    public static final String RENDERER_VERSION = "v9";

    private LinearGradientIconRenderer() {}

    public static Bitmap renderPreviewIcon(int sizePx) {
        return renderPreviewIcon(sizePx, 0);
    }

    public static Bitmap renderPreviewIcon(int sizePx, int customIconColor) {
        int s = Math.max(36, sizePx);
        int[] grad;
        if (customIconColor != 0) {
            int solid = customIconColor | 0xFF000000;
            grad = new int[] { solid, solid };
        } else {
            grad = IconGradientExtractor.GRAD_TRI;
        }
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        IconGlyphCatalog.DrawCtx d = new IconGlyphCatalog.DrawCtx(c, s, grad);
        IconGlyphCatalog.drawSparkleIcon(d);
        return bmp;
    }

    public static Bitmap render(String pkg, String label, Drawable sysDrawable, int dominantColor, int customIconColor, int sizePx, String iconShape) {
        int s = Math.max(64, sizePx);
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT);

        int[] grad;
        if (customIconColor != 0) {
            int solid = customIconColor | 0xFF000000;
            grad = new int[] { solid, solid };
        } else {
            grad = IconGradientExtractor.extractOriginalIconGradient(sysDrawable, dominantColor);
        }
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        IconGlyphCatalog.DrawCtx d = new IconGlyphCatalog.DrawCtx(c, s, grad);

        if (IconGlyphCatalog.drawBespokeGlyph(d, p, l)) {
            return bmp;
        }

        drawOpenSquircleMonogram(d, s, label, iconShape);
        return bmp;
    }

    private static void drawOpenSquircleMonogram(IconGlyphCatalog.DrawCtx d, int s, String label, String iconShape) {
        String shape = (iconShape == null || iconShape.isEmpty() || "System".equals(iconShape))
                ? "Squircle"
                : iconShape;
        if ("Circle".equals(shape)) {
            d.arc(2.8f, 2.8f, 21.2f, 21.2f, -12f, 306f);
            d.dot(18.6f, 5.4f, 1.0f);
        } else if ("Square".equals(shape) || "RoundedSquare".equals(shape) || "Squircle".equals(shape)) {
            // Designer open-corner frame with luminous top-right corner accent dot
            float rad = "Square".equals(shape) ? 2.2f : ("RoundedSquare".equals(shape) ? 5.2f : 6.6f);
            Path frame = new Path();
            frame.moveTo(d.px(14.5f), d.py(2.8f));
            frame.lineTo(d.px(2.8f + rad), d.py(2.8f));
            frame.quadTo(d.px(2.8f), d.py(2.8f), d.px(2.8f), d.py(2.8f + rad));
            frame.lineTo(d.px(2.8f), d.py(21.2f - rad));
            frame.quadTo(d.px(2.8f), d.py(21.2f), d.px(2.8f + rad), d.py(21.2f));
            frame.lineTo(d.px(21.2f - rad), d.py(21.2f));
            frame.quadTo(d.px(21.2f), d.py(21.2f), d.px(21.2f), d.py(21.2f - rad));
            frame.lineTo(d.px(21.2f), d.py(9.5f));
            d.path(frame);
            d.dot(19.2f, 4.8f, 1.05f);
        } else {
            float framePad = s * 0.135f;
            float inner = s - 2f * framePad;
            Path framePath = AndroidBridge.buildIconShapePath(shape, inner);
            framePath.offset(framePad, framePad);
            d.path(framePath);
        }

        String ch = extractMonogramChar(label);
        float textSize = s * 0.37f;
        Paint tpShadow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tpShadow.setColor(d.shadowFill.getColor());
        tpShadow.setTextAlign(Paint.Align.CENTER);
        tpShadow.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tpShadow.setTextSize(textSize);

        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tp.setShader(d.fill.getShader());
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tp.setTextSize(textSize);

        Paint.FontMetrics fm = tp.getFontMetrics();
        float baseline = s * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        d.c.drawText(ch, s * 0.5f, baseline + d.shadowDy, tpShadow);
        d.c.drawText(ch, s * 0.5f, baseline, tp);
    }

    private static String extractMonogramChar(String label) {
        if (label != null) {
            String t = label.trim();
            for (int i = 0; i < t.length(); ) {
                int cp = t.codePointAt(i);
                if (Character.isLetterOrDigit(cp)) {
                    return new String(Character.toChars(Character.toUpperCase(cp)));
                }
                i += Character.charCount(cp);
            }
        }
        return "M";
    }

}
