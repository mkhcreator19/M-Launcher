package com.m.launcher;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Multi-layer optical Liquid Glass drawable for M Launcher dialogs, sheets, and pills.
 * Shaders are cached in onBoundsChange() so 120/144 Hz scrolling/animations allocate zero bytes per frame.
 */
final class LiquidGlassDrawable extends Drawable {
    private static final int MODE_FLOATING_CARD = 0;
    private static final int MODE_FULL_SHEET = 1;
    private static final int MODE_RECESSED_PILL = 2;

    private final int mode;
    private final int baseSurfaceRgb;
    private final int accentRgb;
    private final boolean lightSurface;
    private final float transparency;
    private final float cornerPx;
    private final float density;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint topCausticPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint accentBouncePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint innerHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF cardRect = new RectF();
    private final RectF innerRect = new RectF();

    private LiquidGlassDrawable(Activity activity, SheetUiKit.Pal p, int mode, float cornerDp) {
        this.mode = mode;
        this.baseSurfaceRgb = p.surface & 0x00FFFFFF;
        this.accentRgb = p.accent & 0x00FFFFFF;
        this.lightSurface = SheetUiKit.relativeLuminance(p.surface | 0xFF000000) > 0.5;
        this.transparency = SheetUiKit.getDialogTransparency();
        this.density = activity.getResources().getDisplayMetrics().density;
        this.cornerPx = cornerDp * density;

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(mode == MODE_RECESSED_PILL ? 1.0f * density : 1.35f * density);

        innerHighlightPaint.setStyle(Paint.Style.STROKE);
        innerHighlightPaint.setStrokeWidth(0.9f * density);
    }

    static LiquidGlassDrawable forFloatingCard(Activity activity, SheetUiKit.Pal p) {
        return new LiquidGlassDrawable(activity, p, MODE_FLOATING_CARD, 24f);
    }

    static LiquidGlassDrawable forFullSheet(Activity activity, SheetUiKit.Pal p) {
        return new LiquidGlassDrawable(activity, p, MODE_FULL_SHEET, 0f);
    }

    static LiquidGlassDrawable forRecessedPill(Activity activity, SheetUiKit.Pal p, float cornerDp) {
        return new LiquidGlassDrawable(activity, p, MODE_RECESSED_PILL, cornerDp);
    }

    private int argb(int alpha, int rgb) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (rgb & 0x00FFFFFF);
    }

    private int mixRgb(int rgbA, int rgbB, float t) {
        int r = Math.round(((rgbA >> 16) & 0xFF) * (1f - t) + ((rgbB >> 16) & 0xFF) * t);
        int g = Math.round(((rgbA >> 8) & 0xFF) * (1f - t) + ((rgbB >> 8) & 0xFF) * t);
        int b = Math.round((rgbA & 0xFF) * (1f - t) + (rgbB & 0xFF) * t);
        return (r << 16) | (g << 8) | b;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuildShaders(bounds);
    }

    private void rebuildShaders(Rect bounds) {
        float w = bounds.width();
        float h = bounds.height();
        if (w <= 0f || h <= 0f) return;

        float inset = mode == MODE_FULL_SHEET ? 0f : rimPaint.getStrokeWidth() * 0.5f;
        cardRect.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset);
        float innerInset = inset + 1.15f * density;
        innerRect.set(bounds.left + innerInset, bounds.top + innerInset, bounds.right - innerInset, bounds.bottom - innerInset);

        // 1. Luminous crystal body gradient driven by user's Dialog Transparency slider
        float opacity = 1.0f - transparency;
        if (mode == MODE_FLOATING_CARD) {
            opacity = Math.min(0.96f, Math.max(0.22f, opacity * 0.96f));
        } else if (mode == MODE_RECESSED_PILL) {
            opacity = Math.min(0.94f, Math.max(0.20f, opacity * 0.84f));
        } else {
            opacity = Math.min(0.96f, Math.max(0.24f, opacity * 0.92f));
        }
        int baseAlpha = Math.round(opacity * 255f);
        int topTint = lightSurface
                ? mixRgb(baseSurfaceRgb, 0xFFFFFF, mode == MODE_RECESSED_PILL ? 0.14f : 0.22f)
                : mixRgb(baseSurfaceRgb, 0xDCEEFF, mode == MODE_RECESSED_PILL ? 0.08f : 0.14f);
        int midTint = baseSurfaceRgb;
        int botTint = lightSurface
                ? mixRgb(baseSurfaceRgb, accentRgb, 0.06f)
                : mixRgb(baseSurfaceRgb, accentRgb, 0.05f);

        int topAlpha = Math.min(255, baseAlpha + (mode == MODE_RECESSED_PILL ? 6 : 16));
        int botAlpha = Math.max(40, baseAlpha - (mode == MODE_RECESSED_PILL ? 10 : 14));
        bodyPaint.setShader(new LinearGradient(
                cardRect.left, cardRect.top,
                cardRect.right, cardRect.bottom,
                new int[] { argb(topAlpha, topTint), argb(baseAlpha, midTint), argb(botAlpha, botTint) },
                new float[] { 0f, 0.48f, 1f },
                Shader.TileMode.CLAMP));

        // 2. Top optical caustic sheen (soft catchlight refracting through curved glass)
        float sheenRadius = Math.max(w * 0.72f, h * 0.42f);
        int sheenAlpha = lightSurface
                ? (mode == MODE_RECESSED_PILL ? 0x42 : 0x58)
                : (mode == MODE_RECESSED_PILL ? 0x1D : (mode == MODE_FULL_SHEET ? 0x22 : 0x2E));
        topCausticPaint.setShader(new RadialGradient(
                cardRect.left + w * 0.28f,
                cardRect.top - h * 0.04f,
                sheenRadius,
                new int[] { argb(sheenAlpha, 0xFFFFFF), argb(sheenAlpha / 3, 0xE6F4FF), 0x00FFFFFF },
                new float[] { 0f, 0.45f, 1f },
                Shader.TileMode.CLAMP));

        // 3. Opposite-corner prismatic accent bounce
        float bounceRadius = Math.max(w * 0.65f, h * 0.45f);
        int bounceAlpha = lightSurface ? 0x22 : (mode == MODE_RECESSED_PILL ? 0x16 : 0x24);
        accentBouncePaint.setShader(new RadialGradient(
                cardRect.right - w * 0.10f,
                cardRect.bottom - h * 0.05f,
                bounceRadius,
                new int[] { argb(bounceAlpha, accentRgb), 0x00000000 },
                new float[] { 0f, 1f },
                Shader.TileMode.CLAMP));

        // 4. Fresnel specular bevel rim (icy highlight TL -> clear mid -> soft prismatic glow BR)
        if (lightSurface) {
            rimPaint.setShader(new LinearGradient(
                    cardRect.left, cardRect.top,
                    cardRect.right, cardRect.bottom,
                    new int[] { 0xD8FFFFFF, 0x44FFFFFF, argb(0x66, accentRgb) },
                    new float[] { 0f, 0.52f, 1f },
                    Shader.TileMode.CLAMP));
            innerHighlightPaint.setShader(new LinearGradient(
                    innerRect.left, innerRect.top,
                    innerRect.left, innerRect.top + Math.min(h * 0.30f, 120f * density),
                    new int[] { 0x88FFFFFF, 0x00FFFFFF },
                    null,
                    Shader.TileMode.CLAMP));
        } else {
            int tlRim = mode == MODE_RECESSED_PILL ? 0x6EFFFFFF : 0x9EFFFFFF;
            int midRim = mode == MODE_RECESSED_PILL ? 0x1CFFFFFF : 0x28FFFFFF;
            int brRim = mode == MODE_RECESSED_PILL ? argb(0x3D, accentRgb) : argb(0x62, mixRgb(0xFFFFFF, accentRgb, 0.58f));
            rimPaint.setShader(new LinearGradient(
                    cardRect.left, cardRect.top,
                    cardRect.right, cardRect.bottom,
                    new int[] { tlRim, midRim, brRim },
                    new float[] { 0f, 0.46f, 1f },
                    Shader.TileMode.CLAMP));
            innerHighlightPaint.setShader(new LinearGradient(
                    innerRect.left, innerRect.top,
                    innerRect.left, innerRect.top + Math.min(h * 0.28f, 96f * density),
                    new int[] { mode == MODE_RECESSED_PILL ? 0x22FFFFFF : 0x36FFFFFF, 0x00FFFFFF },
                    null,
                    Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (cardRect.isEmpty()) {
            rebuildShaders(getBounds());
            if (cardRect.isEmpty()) return;
        }
        if (mode == MODE_FULL_SHEET) {
            canvas.drawRect(cardRect, bodyPaint);
            canvas.drawRect(cardRect, topCausticPaint);
            canvas.drawRect(cardRect, accentBouncePaint);
            // Crisp specular top hairline across the sheet edge
            canvas.drawLine(cardRect.left, cardRect.top + 0.6f * density,
                    cardRect.right, cardRect.top + 0.6f * density, innerHighlightPaint);
        } else {
            canvas.drawRoundRect(cardRect, cornerPx, cornerPx, bodyPaint);
            canvas.drawRoundRect(cardRect, cornerPx, cornerPx, topCausticPaint);
            canvas.drawRoundRect(cardRect, cornerPx, cornerPx, accentBouncePaint);
            canvas.drawRoundRect(cardRect, cornerPx, cornerPx, rimPaint);
            if (mode == MODE_FLOATING_CARD) {
                float ir = Math.max(0f, cornerPx - 1.15f * density);
                canvas.drawRoundRect(innerRect, ir, ir, innerHighlightPaint);
            }
        }
    }

    @Override
    public void setAlpha(int alpha) {
        bodyPaint.setAlpha(alpha);
        topCausticPaint.setAlpha(alpha);
        accentBouncePaint.setAlpha(alpha);
        rimPaint.setAlpha(alpha);
        innerHighlightPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        bodyPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
