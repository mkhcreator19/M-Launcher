package com.m.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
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
    private static final int SAMPLE_SIZE = 32;
    private static final int HUE_BINS = 24;
    private static final float BIN_DEGREES = 360f / HUE_BINS;

    private LinearGradientIconRenderer() {}

    private static final int[] GRAD_TRI         = { 0xFFFBBF24, 0xFF34D399, 0xFF38BDF8 };
    private static final int[] GRAD_MONO_SILVER = { 0xFFF8FAFC, 0xFFCBD5E1 };
    private static final int[] GRAD_DEFAULT     = { 0xFFC084FC, 0xFF38BDF8 };

    /**
     * Dual-pass vector drawer: paints a soft dark underlay beneath every stroke/dot
     * so luminous thin lines stay razor-sharp over both dark AMOLED and bright anime wallpapers.
     */
    private static final class DrawCtx {
        final Canvas c;
        final Paint shadowStroke;
        final Paint stroke;
        final Paint shadowFill;
        final Paint fill;
        final float pad;
        final float unit;
        final float shadowDy;

        DrawCtx(Canvas c, int sizePx, int[] grad) {
            this.c = c;
            this.pad = sizePx * 0.135f;
            this.unit = (sizePx - 2f * pad) / 24f;
            float sw = Math.max(2.0f, sizePx * 0.044f);
            this.shadowDy = Math.max(0.8f, sizePx * 0.009f);

            Shader shader = makeDiagonalShader(sizePx, grad);

            double lumSum = 0.0;
            for (int col : grad) {
                int r = (col >> 16) & 0xFF;
                int g = (col >> 8) & 0xFF;
                int b = col & 0xFF;
                lumSum += (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
            }
            double avgLum = grad.length > 0 ? lumSum / grad.length : 0.5;
            int underlayColor = avgLum < 0.14 ? 0x38FFFFFF : 0x52000000;

            this.stroke = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            this.stroke.setStyle(Paint.Style.STROKE);
            this.stroke.setStrokeCap(Paint.Cap.ROUND);
            this.stroke.setStrokeJoin(Paint.Join.ROUND);
            this.stroke.setStrokeWidth(sw);
            this.stroke.setShader(shader);

            this.shadowStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.shadowStroke.setStyle(Paint.Style.STROKE);
            this.shadowStroke.setStrokeCap(Paint.Cap.ROUND);
            this.shadowStroke.setStrokeJoin(Paint.Join.ROUND);
            this.shadowStroke.setStrokeWidth(sw + Math.max(1.2f, sizePx * 0.015f));
            this.shadowStroke.setColor(underlayColor);

            this.fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            this.fill.setStyle(Paint.Style.FILL);
            this.fill.setShader(shader);

            this.shadowFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            this.shadowFill.setStyle(Paint.Style.FILL);
            this.shadowFill.setColor(underlayColor);
        }

        float px(float vx) { return pad + vx * unit; }
        float py(float vy) { return pad + vy * unit; }
        float sz(float v)  { return v * unit; }

        void line(float x1, float y1, float x2, float y2) {
            c.drawLine(px(x1), py(y1) + shadowDy, px(x2), py(y2) + shadowDy, shadowStroke);
            c.drawLine(px(x1), py(y1), px(x2), py(y2), stroke);
        }

        void circle(float cx, float cy, float r) {
            c.drawCircle(px(cx), py(cy) + shadowDy, sz(r), shadowStroke);
            c.drawCircle(px(cx), py(cy), sz(r), stroke);
        }

        void dot(float cx, float cy, float r) {
            c.drawCircle(px(cx), py(cy) + shadowDy, sz(r) + 0.6f, shadowFill);
            c.drawCircle(px(cx), py(cy), sz(r), fill);
        }

        void rrect(float l, float t, float r, float b, float rad) {
            RectF sr = new RectF(px(l), py(t) + shadowDy, px(r), py(b) + shadowDy);
            RectF fr = new RectF(px(l), py(t), px(r), py(b));
            c.drawRoundRect(sr, sz(rad), sz(rad), shadowStroke);
            c.drawRoundRect(fr, sz(rad), sz(rad), stroke);
        }

        void arc(float l, float t, float r, float b, float startDeg, float sweepDeg) {
            RectF sr = new RectF(px(l), py(t) + shadowDy, px(r), py(b) + shadowDy);
            RectF fr = new RectF(px(l), py(t), px(r), py(b));
            c.drawArc(sr, startDeg, sweepDeg, false, shadowStroke);
            c.drawArc(fr, startDeg, sweepDeg, false, stroke);
        }

        void path(Path p) {
            Path sp = new Path(p);
            sp.offset(0f, shadowDy);
            c.drawPath(sp, shadowStroke);
            c.drawPath(p, stroke);
        }
    }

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
            grad = GRAD_TRI;
        }
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        DrawCtx d = new DrawCtx(c, s, grad);
        drawSparkleIcon(d);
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
            grad = extractOriginalIconGradient(sysDrawable, dominantColor);
        }
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        DrawCtx d = new DrawCtx(c, s, grad);

        if (drawBespokeGlyph(d, p, l)) {
            return bmp;
        }

        drawOpenSquircleMonogram(d, s, label, iconShape);
        return bmp;
    }

    private static void drawOpenSquircleMonogram(DrawCtx d, int s, String label, String iconShape) {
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

    private static Shader makeDiagonalShader(int sizePx, int[] colors) {
        float edge = sizePx * 0.12f;
        return new LinearGradient(edge, edge, sizePx - edge, sizePx - edge, colors, null, Shader.TileMode.CLAMP);
    }

    private static boolean has(String p, String l, String... tokens) {
        for (String t : tokens) {
            if (p.contains(t) || l.contains(t)) return true;
        }
        return false;
    }

    private static int[] extractOriginalIconGradient(Drawable sysDrawable, int fallbackColor) {
        if (sysDrawable == null) {
            return boostDominantGradient(fallbackColor);
        }

        Bitmap sample = Bitmap.createBitmap(SAMPLE_SIZE, SAMPLE_SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sample);
        int[] pixels = new int[SAMPLE_SIZE * SAMPLE_SIZE];
        float[] hsv = new float[3];

        float[] binWeight = new float[HUE_BINS];
        float[] binSin = new float[HUE_BINS];
        float[] binCos = new float[HUE_BINS];
        float[] binSat = new float[HUE_BINS];
        float[] binVal = new float[HUE_BINS];
        float[] totals = new float[2]; // [0] = opaqueWeight, [1] = chromaticWeight

        try {
            sampleDrawableIntoBins(
                    sysDrawable, sample, canvas, pixels, hsv, 1.0f, false,
                    binWeight, binSin, binCos, binSat, binVal, totals);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && sysDrawable instanceof AdaptiveIconDrawable) {
                Drawable fg = ((AdaptiveIconDrawable) sysDrawable).getForeground();
                if (fg != null) {
                    sampleDrawableIntoBins(
                            fg, sample, canvas, pixels, hsv, 1.4f, true,
                            binWeight, binSin, binCos, binSat, binVal, totals);
                }
            }
        } catch (Throwable ignored) {
            return boostDominantGradient(fallbackColor);
        } finally {
            sample.recycle();
        }

        if (totals[0] <= 0f) {
            return boostDominantGradient(fallbackColor);
        }
        if (totals[1] < totals[0] * 0.035f) {
            return GRAD_MONO_SILVER;
        }

        float[] smooth = new float[HUE_BINS];
        for (int b = 0; b < HUE_BINS; b++) {
            int prev = (b + HUE_BINS - 1) % HUE_BINS;
            int next = (b + 1) % HUE_BINS;
            smooth[b] = binWeight[b] + 0.22f * binWeight[prev] + 0.22f * binWeight[next];
        }

        int peak1Bin = -1;
        float best1 = 0f;
        for (int b = 0; b < HUE_BINS; b++) {
            if (smooth[b] > best1) {
                best1 = smooth[b];
                peak1Bin = b;
            }
        }
        if (peak1Bin < 0 || best1 <= 0f) {
            return boostDominantGradient(fallbackColor);
        }

        float[] p1 = mergePeakAround(peak1Bin, binWeight, binSin, binCos, binSat, binVal);
        if (p1[3] <= 0f) {
            return boostDominantGradient(fallbackColor);
        }

        // Peak 2: distinct hue >= 34 deg from Peak 1, meaningful weight >= 14% of Peak 1
        int peak2Bin = -1;
        float best2 = 0f;
        float[] p2 = null;
        for (int b = 0; b < HUE_BINS; b++) {
            if (smooth[b] <= 0f) continue;
            float[] cand = mergePeakAround(b, binWeight, binSin, binCos, binSat, binVal);
            if (cand[3] < 0.14f * p1[3]) continue;
            if (hueDistance(cand[0], p1[0]) < 34f) continue;
            if (smooth[b] > best2) {
                best2 = smooth[b];
                peak2Bin = b;
                p2 = cand;
            }
        }

        // Peak 3: distinct hue >= 38 deg from both Peak 1 and Peak 2, weight >= 12% of Peak 1
        float[] p3 = null;
        if (peak2Bin >= 0 && p2 != null) {
            float best3 = 0f;
            for (int b = 0; b < HUE_BINS; b++) {
                if (smooth[b] <= 0f) continue;
                float[] cand = mergePeakAround(b, binWeight, binSin, binCos, binSat, binVal);
                if (cand[3] < 0.12f * p1[3]) continue;
                if (hueDistance(cand[0], p1[0]) < 38f) continue;
                if (hueDistance(cand[0], p2[0]) < 38f) continue;
                if (smooth[b] > best3) {
                    best3 = smooth[b];
                    p3 = cand;
                }
            }
        }

        if (p3 != null) {
            float[] second = p2;
            float[] third = p3;
            float d2 = hueDistance(p1[0], p2[0]);
            float d3 = hueDistance(p1[0], p3[0]);
            if (d3 < d2) {
                second = p3;
                third = p2;
            }
            return new int[] {
                    normalizeForLinearStroke(p1[0], p1[1], p1[2]),
                    normalizeForLinearStroke(second[0], second[1], second[2]),
                    normalizeForLinearStroke(third[0], third[1], third[2])
            };
        }

        if (p2 != null) {
            int c1 = normalizeForLinearStroke(p1[0], p1[1], p1[2]);
            int c2 = normalizeForLinearStroke(p2[0], p2[1], p2[2]);
            if (hueDistance(p1[0], p2[0]) > 145f) {
                float midHue = shorterArcMidHue(p1[0], p2[0]);
                int cMid = Color.HSVToColor(new float[] { midHue, 0.70f, 0.99f });
                return new int[] { c1, cMid, c2 };
            }
            return new int[] { c1, c2 };
        }

        return makeSingleHuePair(p1[0], p1[1], p1[2]);
    }

    private static void sampleDrawableIntoBins(
            Drawable d,
            Bitmap bmp,
            Canvas canvas,
            int[] pixels,
            float[] hsv,
            float layerWeight,
            boolean insetAdaptiveFg,
            float[] binWeight,
            float[] binSin,
            float[] binCos,
            float[] binSat,
            float[] binVal,
            float[] totals) {
        Rect savedBounds = d.copyBounds();
        try {
            bmp.eraseColor(Color.TRANSPARENT);
            if (insetAdaptiveFg) {
                // Map Android's 108dp adaptive foreground safe zone onto the 32x32 sample bitmap
                d.setBounds(-8, -8, SAMPLE_SIZE + 8, SAMPLE_SIZE + 8);
            } else {
                d.setBounds(0, 0, SAMPLE_SIZE, SAMPLE_SIZE);
            }
            d.draw(canvas);
            bmp.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE);

            for (int px : pixels) {
                if (Color.alpha(px) < 128) continue;
                totals[0] += layerWeight;
                Color.colorToHSV(px, hsv);
                float h = hsv[0];
                float s = hsv[1];
                float v = hsv[2];
                if (s < 0.17f || v < 0.17f || (s < 0.22f && v > 0.93f)) continue;

                float w = layerWeight * (0.25f + 0.75f * s * s) * (0.35f + 0.65f * v);
                int b = (int) Math.floor(h / BIN_DEGREES);
                if (b < 0) b = 0;
                if (b >= HUE_BINS) b = HUE_BINS - 1;

                double rad = Math.toRadians(h);
                binWeight[b] += w;
                binSin[b] += (float) Math.sin(rad) * w;
                binCos[b] += (float) Math.cos(rad) * w;
                binSat[b] += s * w;
                binVal[b] += v * w;
                totals[1] += w;
            }
        } finally {
            d.setBounds(savedBounds);
        }
    }

    private static float[] mergePeakAround(
            int centerBin,
            float[] binWeight,
            float[] binSin,
            float[] binCos,
            float[] binSat,
            float[] binVal) {
        float wSum = 0f;
        float sinSum = 0f;
        float cosSum = 0f;
        float satSum = 0f;
        float valSum = 0f;
        for (int off = -1; off <= 1; off++) {
            int b = (centerBin + off + HUE_BINS) % HUE_BINS;
            wSum += binWeight[b];
            sinSum += binSin[b];
            cosSum += binCos[b];
            satSum += binSat[b];
            valSum += binVal[b];
        }
        if (wSum <= 0f) {
            return new float[] { 0f, 0f, 0f, 0f };
        }
        float hue = (float) Math.toDegrees(Math.atan2(sinSum, cosSum));
        if (hue < 0f) hue += 360f;
        return new float[] { hue % 360f, satSum / wSum, valSum / wSum, wSum };
    }

    private static float hueDistance(float h1, float h2) {
        float diff = Math.abs(h1 - h2) % 360f;
        return diff > 180f ? 360f - diff : diff;
    }

    private static float shorterArcMidHue(float h1, float h2) {
        float diff = ((h2 - h1) + 540f) % 360f - 180f;
        float mid = (h1 + diff * 0.5f) % 360f;
        return mid < 0f ? mid + 360f : mid;
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    private static int normalizeForLinearStroke(float hue, float avgSat, float avgVal) {
        float h = ((hue % 360f) + 360f) % 360f;
        float s;
        if (avgSat < 0.45f) {
            s = clamp(avgSat * 1.25f, 0.48f, 0.84f);
        } else {
            s = clamp(avgSat * 1.12f, 0.64f, 0.94f);
        }
        float v = clamp(Math.max(avgVal * 1.15f, 0.91f), 0.91f, 1.00f);

        // Perceptual lift so deep blues/indigos and pure reds glow vibrantly instead of looking muddy
        if (h >= 218f && h <= 282f) {
            s = Math.min(s, 0.78f);
            v = 1.0f;
        } else if (h <= 14f || h >= 346f) {
            s = Math.min(s, 0.84f);
            v = 1.0f;
        }
        return Color.HSVToColor(new float[] { h, s, v });
    }

    private static int[] makeSingleHuePair(float hue, float avgSat, float avgVal) {
        float h1 = ((hue % 360f) + 360f) % 360f;
        int c1 = normalizeForLinearStroke(h1, avgSat, avgVal);
        float[] normHsv = new float[3];
        Color.colorToHSV(c1, normHsv);

        // Shift blues toward bright sky-cyan and yellows toward warm amber; others gently +22 deg
        boolean shiftNegative = (h1 >= 38f && h1 <= 72f) || (h1 >= 188f && h1 <= 245f);
        float h2 = (h1 + (shiftNegative ? -22f : 22f) + 360f) % 360f;
        float s2 = Math.max(0.54f, normHsv[1] - 0.08f);
        int c2 = Color.HSVToColor(new float[] { h2, s2, 1.0f });
        return new int[] { c1, c2 };
    }

    private static int[] boostDominantGradient(int color) {
        if ((color & 0x00FFFFFF) == 0) return GRAD_DEFAULT;
        float[] hsv = new float[3];
        Color.colorToHSV(color | 0xFF000000, hsv);
        if (hsv[1] < 0.14f) return GRAD_MONO_SILVER;
        return makeSingleHuePair(hsv[0], hsv[1], hsv[2]);
    }

    private static void drawSparkleIcon(DrawCtx d) {
        Path sp = new Path();
        sp.moveTo(d.px(12f), d.py(2.8f));
        sp.cubicTo(d.px(12.2f), d.py(9.4f), d.px(14.6f), d.py(11.8f), d.px(21.2f), d.py(12f));
        sp.cubicTo(d.px(14.6f), d.py(12.2f), d.px(12.2f), d.py(14.6f), d.px(12f), d.py(21.2f));
        sp.cubicTo(d.px(11.8f), d.py(14.6f), d.px(9.4f), d.py(12.2f), d.px(2.8f), d.py(12f));
        sp.cubicTo(d.px(9.4f), d.py(11.8f), d.px(11.8f), d.py(9.4f), d.px(12f), d.py(2.8f));
        sp.close();
        d.path(sp);
        d.dot(18.5f, 5.5f, 1.0f);
    }

    private static void drawMiniHandset(DrawCtx d, float cx, float cy, float s) {
        Path h = new Path();
        h.moveTo(d.px(cx - 2.8f * s), d.py(cy - 3.6f * s));
        h.cubicTo(d.px(cx - 4.2f * s), d.py(cy - 2.2f * s), d.px(cx - 1.5f * s), d.py(cy + 2.5f * s), d.px(cx + 2.2f * s), d.py(cy + 3.6f * s));
        h.quadTo(d.px(cx + 3.4f * s), d.py(cy + 3.4f * s), d.px(cx + 3.5f * s), d.py(cy + 2.2f * s));
        h.lineTo(d.px(cx + 1.8f * s), d.py(cy + 1.1f * s));
        h.lineTo(d.px(cx + 0.9f * s), d.py(cy + 1.9f * s));
        h.quadTo(d.px(cx - 0.8f * s), d.py(cy + 0.9f * s), d.px(cx - 1.8f * s), d.py(cy - 0.8f * s));
        h.lineTo(d.px(cx - 1.0f * s), d.py(cy - 1.7f * s));
        h.lineTo(d.px(cx - 1.9f * s), d.py(cy - 3.4f * s));
        h.close();
        d.path(h);
    }

    private static void drawFluffyCloud(DrawCtx d, float ox, float oy, float scale) {
        Path cloud = new Path();
        cloud.moveTo(d.px(ox + 6.5f * scale), d.py(oy + 17.6f * scale));
        cloud.lineTo(d.px(ox + 17.8f * scale), d.py(oy + 17.6f * scale));
        cloud.cubicTo(
                d.px(ox + 21.4f * scale), d.py(oy + 17.6f * scale),
                d.px(ox + 21.6f * scale), d.py(oy + 11.4f * scale),
                d.px(ox + 17.4f * scale), d.py(oy + 11.2f * scale));
        cloud.cubicTo(
                d.px(ox + 16.6f * scale), d.py(oy + 6.2f * scale),
                d.px(ox + 8.8f * scale), d.py(oy + 5.8f * scale),
                d.px(ox + 7.6f * scale), d.py(oy + 11.0f * scale));
        cloud.cubicTo(
                d.px(ox + 3.0f * scale), d.py(oy + 11.2f * scale),
                d.px(ox + 2.8f * scale), d.py(oy + 17.6f * scale),
                d.px(ox + 6.5f * scale), d.py(oy + 17.6f * scale));
        cloud.close();
        d.path(cloud);
    }

    private static void drawMoRow(DrawCtx d, float topY, float botY) {
        Path m = new Path();
        float archCtrlY = topY - 1.2f;
        float legTopY = topY + 2.1f;
        m.moveTo(d.px(3.2f), d.py(botY));
        m.lineTo(d.px(3.2f), d.py(topY + 0.5f));
        m.moveTo(d.px(3.2f), d.py(legTopY));
        m.quadTo(d.px(5.2f), d.py(archCtrlY), d.px(7.2f), d.py(legTopY));
        m.lineTo(d.px(7.2f), d.py(botY));
        m.moveTo(d.px(7.2f), d.py(legTopY));
        m.quadTo(d.px(9.2f), d.py(archCtrlY), d.px(11.2f), d.py(legTopY));
        m.lineTo(d.px(11.2f), d.py(botY));
        d.path(m);
        d.circle(17.2f, (topY + botY) * 0.5f, 3.05f);
    }

    private static boolean drawBespokeGlyph(DrawCtx d, String p, String l) {
        // 1. M Launcher own emblem
        if (has(p, l, "com.m.launcher", "m launcher")) {
            Path m = new Path();
            m.moveTo(d.px(4f), d.py(18.6f));
            m.lineTo(d.px(4f), d.py(6.4f));
            m.lineTo(d.px(12f), d.py(13.8f));
            m.lineTo(d.px(20f), d.py(6.4f));
            m.lineTo(d.px(20f), d.py(18.6f));
            d.path(m);
            return true;
        }

        // 2a. Antigravity (sleek aerodynamic arch / A-ribbon)
        if (has(p, l, "antigravity")) {
            Path arch = new Path();
            arch.moveTo(d.px(3.6f), d.py(20.0f));
            arch.cubicTo(d.px(7.2f), d.py(13.6f), d.px(8.8f), d.py(4.0f), d.px(12.0f), d.py(4.0f));
            arch.cubicTo(d.px(15.2f), d.py(4.0f), d.px(16.8f), d.py(13.6f), d.px(20.4f), d.py(20.0f));
            d.path(arch);
            Path innerArch = new Path();
            innerArch.moveTo(d.px(6.6f), d.py(20.0f));
            innerArch.cubicTo(d.px(8.6f), d.py(15.2f), d.px(9.9f), d.py(12.6f), d.px(12.0f), d.py(12.6f));
            innerArch.cubicTo(d.px(14.1f), d.py(12.6f), d.px(15.4f), d.py(15.2f), d.px(17.4f), d.py(20.0f));
            d.path(innerArch);
            return true;
        }

        // 2b. AI Assistants (Gemini / Bard / ChatGPT / Claude)
        if (has(p, l, "bard", "gemini", "chatgpt", "openai", "claude", "perplexity", "deepseek", "copilot")) {
            drawSparkleIcon(d);
            return true;
        }

        // 2c. MicroG / GmsCore (screen-cast frame + corner broadcast waves)
        if (has(p, l, "android.gms", "microg")) {
            Path frame = new Path();
            frame.moveTo(d.px(2.8f), d.py(10.0f));
            frame.lineTo(d.px(2.8f), d.py(6.6f));
            frame.quadTo(d.px(2.8f), d.py(4.6f), d.px(4.8f), d.py(4.6f));
            frame.lineTo(d.px(19.2f), d.py(4.6f));
            frame.quadTo(d.px(21.2f), d.py(4.6f), d.px(21.2f), d.py(6.6f));
            frame.lineTo(d.px(21.2f), d.py(17.4f));
            frame.quadTo(d.px(21.2f), d.py(19.4f), d.px(19.2f), d.py(19.4f));
            frame.lineTo(d.px(13.6f), d.py(19.4f));
            d.path(frame);
            d.arc(-1.8f, 14.8f, 7.6f, 24.2f, -90f, 90f);
            d.arc(-1.8f, 11.4f, 11.0f, 24.2f, -90f, 90f);
            d.dot(3.8f, 18.6f, 1.0f);
            return true;
        }

        // 3. Phone / Dialer / Truecaller (ergonomic symmetric handset + dual call waves)
        if (has(p, l, "dialer", "telecom", "incallui", "smart.caller", "truecaller", "điện thoại") || p.endsWith(".phone") || l.equals("phone")) {
            Path ph = new Path();
            ph.moveTo(d.px(6.6f), d.py(3.6f));
            ph.quadTo(d.px(8.2f), d.py(3.4f), d.px(9.2f), d.py(4.6f));
            ph.lineTo(d.px(10.8f), d.py(7.4f));
            ph.quadTo(d.px(11.3f), d.py(8.5f), d.px(10.3f), d.py(9.3f));
            ph.lineTo(d.px(8.8f), d.py(10.3f));
            ph.cubicTo(d.px(9.8f), d.py(12.4f), d.px(11.6f), d.py(14.2f), d.px(13.7f), d.py(15.2f));
            ph.lineTo(d.px(14.7f), d.py(13.7f));
            ph.quadTo(d.px(15.5f), d.py(12.7f), d.px(16.6f), d.py(13.2f));
            ph.lineTo(d.px(19.4f), d.py(14.8f));
            ph.quadTo(d.px(20.6f), d.py(15.8f), d.px(20.4f), d.py(17.4f));
            ph.cubicTo(d.px(20.1f), d.py(19.8f), d.px(18.0f), d.py(20.9f), d.px(15.4f), d.py(20.4f));
            ph.cubicTo(d.px(9.2f), d.py(19.1f), d.px(4.9f), d.py(14.8f), d.px(3.6f), d.py(8.6f));
            ph.cubicTo(d.px(3.1f), d.py(6.0f), d.px(4.2f), d.py(3.9f), d.px(6.6f), d.py(3.6f));
            ph.close();
            d.path(ph);
            d.arc(10.6f, 6.6f, 17.4f, 13.4f, -84f, 76f);
            d.arc(7.6f, 3.6f, 20.4f, 16.4f, -84f, 76f);
            return true;
        }

        // 4a. Timelapse by MKH (circle framing crisp hourglass, before generic Camera!)
        if (has(p, l, "timelapse")) {
            d.circle(12.0f, 12.0f, 9.0f);
            Path hg = new Path();
            hg.moveTo(d.px(8.2f), d.py(6.8f));
            hg.lineTo(d.px(15.8f), d.py(6.8f));
            hg.lineTo(d.px(12.0f), d.py(12.0f));
            hg.lineTo(d.px(15.8f), d.py(17.2f));
            hg.lineTo(d.px(8.2f), d.py(17.2f));
            hg.lineTo(d.px(12.0f), d.py(12.0f));
            hg.close();
            d.path(hg);
            return true;
        }

        // 4b. Timemark (camera body with clock hands inside circular lens, before generic Camera!)
        if (has(p, l, "oceangalaxy", "timemark")) {
            Path body = new Path();
            body.moveTo(d.px(6.8f), d.py(8.4f));
            body.lineTo(d.px(8.4f), d.py(5.8f));
            body.quadTo(d.px(8.9f), d.py(5.2f), d.px(9.8f), d.py(5.2f));
            body.lineTo(d.px(14.2f), d.py(5.2f));
            body.quadTo(d.px(15.1f), d.py(5.2f), d.px(15.6f), d.py(5.8f));
            body.lineTo(d.px(17.2f), d.py(8.4f));
            body.lineTo(d.px(19.6f), d.py(8.4f));
            body.quadTo(d.px(21.6f), d.py(8.4f), d.px(21.6f), d.py(10.4f));
            body.lineTo(d.px(21.6f), d.py(17.8f));
            body.quadTo(d.px(21.6f), d.py(19.8f), d.px(19.6f), d.py(19.8f));
            body.lineTo(d.px(4.4f), d.py(19.8f));
            body.quadTo(d.px(2.4f), d.py(19.8f), d.px(2.4f), d.py(17.8f));
            body.lineTo(d.px(2.4f), d.py(10.4f));
            body.quadTo(d.px(2.4f), d.py(8.4f), d.px(4.4f), d.py(8.4f));
            body.close();
            d.path(body);
            d.circle(12.0f, 14.0f, 4.2f);
            d.line(12.0f, 14.0f, 12.0f, 11.4f);
            d.line(12.0f, 14.0f, 14.1f, 14.0f);
            return true;
        }

        // 4c. vivo Photography (concentric camera aperture rings + offset shutter dot)
        if (has(p, l, "vivo.symmetry", "vivo photography")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.circle(12.0f, 12.0f, 5.2f);
            d.dot(18.0f, 5.8f, 1.15f);
            return true;
        }

        // 4. Camera
        if (has(p, l, "camera", "máy ảnh", "gcam")) {
            Path body = new Path();
            body.moveTo(d.px(6.8f), d.py(8.4f));
            body.lineTo(d.px(8.4f), d.py(5.8f));
            body.quadTo(d.px(8.9f), d.py(5.2f), d.px(9.8f), d.py(5.2f));
            body.lineTo(d.px(14.2f), d.py(5.2f));
            body.quadTo(d.px(15.1f), d.py(5.2f), d.px(15.6f), d.py(5.8f));
            body.lineTo(d.px(17.2f), d.py(8.4f));
            body.lineTo(d.px(19.6f), d.py(8.4f));
            body.quadTo(d.px(21.6f), d.py(8.4f), d.px(21.6f), d.py(10.4f));
            body.lineTo(d.px(21.6f), d.py(17.8f));
            body.quadTo(d.px(21.6f), d.py(19.8f), d.px(19.6f), d.py(19.8f));
            body.lineTo(d.px(4.4f), d.py(19.8f));
            body.quadTo(d.px(2.4f), d.py(19.8f), d.px(2.4f), d.py(17.8f));
            body.lineTo(d.px(2.4f), d.py(10.4f));
            body.quadTo(d.px(2.4f), d.py(8.4f), d.px(4.4f), d.py(8.4f));
            body.close();
            d.path(body);
            d.circle(12f, 14f, 3.8f);
            d.dot(18.4f, 11.4f, 0.85f);
            return true;
        }

        // 5. Zalo (continuous non-intersecting speech bubble + sharp Z)
        if (has(p, l, "zalo") && !has(p, l, "zalopay")) {
            Path b = new Path();
            RectF oval = new RectF(d.px(3.2f), d.py(3.0f), d.px(20.8f), d.py(20.2f));
            b.addArc(oval, 145f, 298f);
            b.lineTo(d.px(3.8f), d.py(20.6f));
            b.close();
            d.path(b);
            Path z = new Path();
            z.moveTo(d.px(8.8f), d.py(8.4f));
            z.lineTo(d.px(15.2f), d.py(8.4f));
            z.lineTo(d.px(8.8f), d.py(14.8f));
            z.lineTo(d.px(15.2f), d.py(14.8f));
            d.path(z);
            return true;
        }

        // 6. Messenger (continuous open bubble + sleek bolt; exclude Telegram!)
        if (has(p, l, "messenger", "orca") && !has(p, l, "telegram")) {
            Path b = new Path();
            RectF oval = new RectF(d.px(3.0f), d.py(3.0f), d.px(21.0f), d.py(19.6f));
            b.addArc(oval, 138f, 314f);
            b.lineTo(d.px(4.6f), d.py(21.0f));
            b.close();
            d.path(b);
            Path bolt = new Path();
            bolt.moveTo(d.px(7.6f), d.py(13.2f));
            bolt.lineTo(d.px(10.8f), d.py(9.2f));
            bolt.lineTo(d.px(13.0f), d.py(11.6f));
            bolt.lineTo(d.px(16.4f), d.py(9.2f));
            bolt.lineTo(d.px(13.2f), d.py(13.4f));
            bolt.lineTo(d.px(11.0f), d.py(11.0f));
            bolt.close();
            d.path(bolt);
            return true;
        }

        // 7. WhatsApp (continuous bubble + mini handset)
        if (has(p, l, "whatsapp")) {
            Path b = new Path();
            RectF oval = new RectF(d.px(3.2f), d.py(3.0f), d.px(20.8f), d.py(20.2f));
            b.addArc(oval, 146f, 298f);
            b.lineTo(d.px(3.8f), d.py(20.8f));
            b.close();
            d.path(b);
            drawMiniHandset(d, 12.1f, 11.6f, 0.92f);
            return true;
        }

        // 8. Telegram
        if (has(p, l, "telegram")) {
            Path plane = new Path();
            plane.moveTo(d.px(21.2f), d.py(4.0f));
            plane.lineTo(d.px(2.8f), d.py(11.2f));
            plane.lineTo(d.px(9.4f), d.py(13.8f));
            plane.lineTo(d.px(17.8f), d.py(20.4f));
            plane.close();
            d.path(plane);
            d.line(9.4f, 13.8f, 20.8f, 4.4f);
            d.line(9.4f, 13.8f, 10.6f, 19.0f);
            return true;
        }

        // 9. SMS / Messages (continuous non-intersecting rounded chat bubble + 3 dots)
        if (has(p, l, "messaging", "smartmessage", "sms", "mms", "tin nhắn")) {
            Path b = new Path();
            b.moveTo(d.px(6.6f), d.py(4.2f));
            b.lineTo(d.px(17.4f), d.py(4.2f));
            b.quadTo(d.px(21.2f), d.py(4.2f), d.px(21.2f), d.py(8.0f));
            b.lineTo(d.px(21.2f), d.py(13.6f));
            b.quadTo(d.px(21.2f), d.py(17.4f), d.px(17.4f), d.py(17.4f));
            b.lineTo(d.px(9.6f), d.py(17.4f));
            b.lineTo(d.px(4.2f), d.py(20.6f));
            b.lineTo(d.px(4.2f), d.py(16.6f));
            b.quadTo(d.px(2.8f), d.py(15.6f), d.px(2.8f), d.py(13.6f));
            b.lineTo(d.px(2.8f), d.py(8.0f));
            b.quadTo(d.px(2.8f), d.py(4.2f), d.px(6.6f), d.py(4.2f));
            b.close();
            d.path(b);
            d.dot(8.4f, 10.8f, 0.95f);
            d.dot(12f, 10.8f, 0.95f);
            d.dot(15.6f, 10.8f, 0.95f);
            return true;
        }

        // 10. Discord
        if (has(p, l, "discord")) {
            Path ds = new Path();
            ds.moveTo(d.px(8.0f), d.py(6.4f));
            ds.quadTo(d.px(12f), d.py(5.4f), d.px(16.0f), d.py(6.4f));
            ds.quadTo(d.px(20.0f), d.py(7.6f), d.px(20.8f), d.py(15.8f));
            ds.quadTo(d.px(18.6f), d.py(18.4f), d.px(15.6f), d.py(18.8f));
            ds.lineTo(d.px(14.6f), d.py(16.8f));
            ds.quadTo(d.px(12f), d.py(17.4f), d.px(9.4f), d.py(16.8f));
            ds.lineTo(d.px(8.4f), d.py(18.8f));
            ds.quadTo(d.px(5.4f), d.py(18.4f), d.px(3.2f), d.py(15.8f));
            ds.quadTo(d.px(4.0f), d.py(7.6f), d.px(8.0f), d.py(6.4f));
            ds.close();
            d.path(ds);
            d.dot(9.4f, 12.6f, 1.2f);
            d.dot(14.6f, 12.6f, 1.2f);
            return true;
        }

        // 11. YouTube Music
        if (has(p, l, "youtube.music", "yt music")) {
            d.circle(12f, 12f, 9.2f);
            d.circle(12f, 12f, 5.4f);
            Path play = new Path();
            play.moveTo(d.px(10.8f), d.py(9.7f));
            play.lineTo(d.px(14.6f), d.py(12.0f));
            play.lineTo(d.px(10.8f), d.py(14.3f));
            play.close();
            d.path(play);
            return true;
        }

        // 12. YouTube / Video / Netflix
        if (has(p, l, "youtube", "netflix")) {
            d.rrect(2.4f, 5.4f, 21.6f, 18.6f, 4.6f);
            Path play = new Path();
            play.moveTo(d.px(10.2f), d.py(9.2f));
            play.lineTo(d.px(15.9f), d.py(12.0f));
            play.lineTo(d.px(10.2f), d.py(14.8f));
            play.close();
            d.path(play);
            return true;
        }

        // 13. TikTok (accurate concave upper-right flag + open 270deg circular note head)
        if (has(p, l, "tiktok", "musically", "trill")) {
            Path note = new Path();
            RectF head = new RectF(d.px(5.2f), d.py(12.4f), d.px(13.2f), d.py(20.4f));
            note.addArc(head, -50f, -265f);
            d.path(note);
            Path stem = new Path();
            stem.moveTo(d.px(13.2f), d.py(16.4f));
            stem.lineTo(d.px(13.2f), d.py(3.4f));
            stem.cubicTo(d.px(13.6f), d.py(6.6f), d.px(15.8f), d.py(8.6f), d.px(19.0f), d.py(8.8f));
            d.path(stem);
            return true;
        }

        // 14. Facebook
        if (has(p, l, "facebook", "katana")) {
            d.rrect(3.0f, 3.0f, 21.0f, 21.0f, 5.4f);
            Path f = new Path();
            f.moveTo(d.px(13.2f), d.py(21.0f));
            f.lineTo(d.px(13.2f), d.py(10.2f));
            f.quadTo(d.px(13.2f), d.py(7.2f), d.px(16.2f), d.py(7.2f));
            f.lineTo(d.px(17.4f), d.py(7.2f));
            d.path(f);
            d.line(10.4f, 13.0f, 16.4f, 13.0f);
            return true;
        }

        // 15. Instagram
        if (has(p, l, "instagram") && !has(p, l, "barcelona", "threads")) {
            d.rrect(3.0f, 3.0f, 21.0f, 21.0f, 5.4f);
            d.circle(12f, 12f, 4.2f);
            d.dot(17.2f, 6.8f, 0.95f);
            return true;
        }

        // 16. Threads (sleek swirl @)
        if (has(p, l, "barcelona", "threads")) {
            d.arc(3.6f, 2.8f, 20.4f, 21.2f, 40f, 295f);
            d.circle(12.0f, 12.2f, 3.6f);
            d.arc(12.2f, 9.2f, 19.6f, 15.8f, -15f, 190f);
            return true;
        }

        // 17. Chrome (mathematically exact tangent spokes!)
        if (has(p, l, "chrome")) {
            float rOut = 9.0f;
            float rIn = 3.6f;
            float cx = 12f, cy = 12f;
            d.circle(cx, cy, rOut);
            d.circle(cx, cy, rIn);
            float chord = (float) Math.sqrt(rOut * rOut - rIn * rIn);
            double[] angles = { -90.0, 30.0, 150.0 };
            for (double deg : angles) {
                double rad = Math.toRadians(deg);
                float nx = (float) Math.cos(rad);
                float ny = (float) Math.sin(rad);
                // Tangent point on inner circle
                float x1 = cx + rIn * nx;
                float y1 = cy + rIn * ny;
                // Tangent direction clockwise (+90 deg)
                float tx = -ny;
                float ty = nx;
                float x2 = x1 + chord * tx;
                float y2 = y1 + chord * ty;
                d.line(x1, y1, x2, y2);
            }
            return true;
        }

        // 18. Google (exact circular G + flush crossbar)
        if (has(p, l, "googlequicksearchbox") || l.equals("google")) {
            Path g = new Path();
            RectF oval = new RectF(d.px(3.2f), d.py(3.2f), d.px(20.8f), d.py(20.8f));
            g.addArc(oval, 10f, 306f);
            d.path(g);
            float endX = 12f + 8.8f * (float) Math.cos(Math.toRadians(10.0));
            float barY = 12f + 8.8f * (float) Math.sin(Math.toRadians(10.0));
            d.line(12.2f, 12.0f, endX, 12.0f);
            d.line(endX, 12.0f, endX, barY);
            return true;
        }

        // 19. Gmail / Email (exact endsWith(".gm") so revanced.android.gms never collides)
        if (has(p, l, "gmail", "email", "mail", "outlook") || p.endsWith(".gm")) {
            d.rrect(2.8f, 5.2f, 21.2f, 18.8f, 2.8f);
            Path v = new Path();
            v.moveTo(d.px(3.6f), d.py(6.6f));
            v.lineTo(d.px(12f), d.py(13.2f));
            v.lineTo(d.px(20.4f), d.py(6.6f));
            d.path(v);
            return true;
        }

        // 20a. Green SM / Xanh SM (curved aerodynamic "V" swoosh ribbon)
        if (has(p, l, "gsm.customer", "green sm", "xanh sm")) {
            Path vRibbon = new Path();
            vRibbon.moveTo(d.px(3.6f), d.py(5.8f));
            vRibbon.cubicTo(d.px(6.8f), d.py(5.8f), d.px(8.8f), d.py(11.4f), d.px(10.6f), d.py(16.6f));
            vRibbon.cubicTo(d.px(11.1f), d.py(17.9f), d.px(12.2f), d.py(18.0f), d.px(13.0f), d.py(16.6f));
            vRibbon.cubicTo(d.px(15.6f), d.py(11.8f), d.px(18.4f), d.py(7.0f), d.px(21.0f), d.py(5.6f));
            vRibbon.cubicTo(d.px(18.0f), d.py(11.2f), d.px(15.0f), d.py(17.2f), d.px(12.6f), d.py(19.6f));
            vRibbon.cubicTo(d.px(11.0f), d.py(21.2f), d.px(8.6f), d.py(20.6f), d.px(7.4f), d.py(18.2f));
            vRibbon.cubicTo(d.px(5.8f), d.py(14.8f), d.px(4.2f), d.py(10.2f), d.px(3.6f), d.py(5.8f));
            vRibbon.close();
            d.path(vRibbon);
            return true;
        }

        // 20a2. VinFast E-Scooter (iconic double-stroke winged "V" emblem)
        if (has(p, l, "vinfast")) {
            Path vOuter = new Path();
            vOuter.moveTo(d.px(2.4f), d.py(4.2f));
            vOuter.lineTo(d.px(12.0f), d.py(20.4f));
            vOuter.lineTo(d.px(21.6f), d.py(4.2f));
            d.path(vOuter);
            Path vInner = new Path();
            vInner.moveTo(d.px(6.6f), d.py(4.2f));
            vInner.lineTo(d.px(12.0f), d.py(13.8f));
            vInner.lineTo(d.px(17.4f), d.py(4.2f));
            d.path(vInner);
            d.line(2.4f, 4.2f, 6.6f, 4.2f);
            d.line(17.4f, 4.2f, 21.6f, 4.2f);
            return true;
        }

        // 20a3. Ahamove (speedy forward-leaning "A" + motion bars)
        if (has(p, l, "ahamove")) {
            Path a = new Path();
            a.moveTo(d.px(7.6f), d.py(19.0f));
            a.lineTo(d.px(13.2f), d.py(5.0f));
            a.lineTo(d.px(16.6f), d.py(5.0f));
            a.lineTo(d.px(19.8f), d.py(19.0f));
            d.path(a);
            d.line(10.0f, 14.2f, 18.6f, 14.2f);
            d.line(3.2f, 9.4f, 8.6f, 9.4f);
            d.line(2.2f, 13.0f, 7.2f, 13.0f);
            d.line(4.4f, 16.6f, 6.2f, 16.6f);
            return true;
        }

        // 20a4. Vietmap REC (dashcam circular lens + REC dot)
        if (has(p, l, "vietmap")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.circle(12.0f, 12.0f, 5.2f);
            d.dot(12.0f, 12.0f, 1.8f);
            d.dot(18.0f, 6.0f, 1.15f);
            return true;
        }

        // 20b. Waze (smiling ghost-car mascot + twin wheels)
        if (has(p, l, "waze")) {
            Path ghost = new Path();
            ghost.moveTo(d.px(3.2f), d.py(14.8f));
            ghost.cubicTo(d.px(4.8f), d.py(14.6f), d.px(5.2f), d.py(13.0f), d.px(5.2f), d.py(11.2f));
            ghost.cubicTo(d.px(5.2f), d.py(6.2f), d.px(8.6f), d.py(4.0f), d.px(12.8f), d.py(4.0f));
            ghost.cubicTo(d.px(17.6f), d.py(4.0f), d.px(20.6f), d.py(7.0f), d.px(20.6f), d.py(11.2f));
            ghost.cubicTo(d.px(20.6f), d.py(15.6f), d.px(17.8f), d.py(17.2f), d.px(13.6f), d.py(17.2f));
            ghost.lineTo(d.px(7.4f), d.py(17.2f));
            ghost.cubicTo(d.px(5.2f), d.py(17.2f), d.px(3.8f), d.py(16.0f), d.px(3.2f), d.py(14.8f));
            ghost.close();
            d.path(ghost);
            d.dot(11.4f, 9.6f, 0.95f);
            d.dot(15.6f, 9.6f, 0.95f);
            d.arc(10.6f, 10.4f, 16.4f, 14.6f, 20f, 140f);
            d.arc(7.4f, 15.4f, 11.0f, 19.0f, 0f, 180f);
            d.arc(14.4f, 15.4f, 18.0f, 19.0f, 0f, 180f);
            return true;
        }

        // 20c. Maps / Ahamove / Grab / Navigation
        if (has(p, l, "maps", "grab", "ahamove", "vietmap", "fakegps", "bản đồ")) {
            Path pin = new Path();
            pin.moveTo(d.px(12f), d.py(21.2f));
            pin.cubicTo(d.px(7.0f), d.py(16.2f), d.px(5.0f), d.py(13.0f), d.px(5.0f), d.py(9.6f));
            pin.arcTo(new RectF(d.px(5.0f), d.py(2.6f), d.px(19.0f), d.py(16.6f)), 180f, 180f, false);
            pin.cubicTo(d.px(19.0f), d.py(13.0f), d.px(17.0f), d.py(16.2f), d.px(12f), d.py(21.2f));
            pin.close();
            d.path(pin);
            d.circle(12f, 9.6f, 2.7f);
            return true;
        }

        // 21. Clock / Alarm
        if (has(p, l, "clock", "bbkclock", "deskclock", "alarm", "đồng hồ")) {
            d.circle(12f, 12.8f, 7.6f);
            d.line(12f, 8.8f, 12f, 12.8f);
            d.line(12f, 12.8f, 15.0f, 14.6f);
            d.arc(3.0f, 2.8f, 8.2f, 8.0f, 195f, 85f);
            d.arc(15.8f, 2.8f, 21.0f, 8.0f, -100f, 85f);
            return true;
        }

        // 22. Calendar
        if (has(p, l, "calendar", "lịch")) {
            d.rrect(3.0f, 5.2f, 21.0f, 20.6f, 3.2f);
            d.line(3.0f, 10.0f, 21.0f, 10.0f);
            d.line(8.0f, 2.8f, 8.0f, 6.8f);
            d.line(16.0f, 2.8f, 16.0f, 6.8f);
            d.dot(8.2f, 14.0f, 0.9f);
            d.dot(12.0f, 14.0f, 0.9f);
            d.dot(15.8f, 14.0f, 0.9f);
            d.dot(8.2f, 17.4f, 0.9f);
            d.dot(12.0f, 17.4f, 0.9f);
            return true;
        }

        // 23a. Google Photos (exact 4-petal semicircular pinwheel, before Gallery & Morphe)
        if (has(p, l, "apps.photos", "google photos")) {
            d.line(3.2f, 12.0f, 20.8f, 12.0f);
            d.line(12.0f, 3.2f, 12.0f, 20.8f);
            d.arc(3.2f, 7.6f, 12.0f, 16.4f, 180f, 180f);   // Left petal bulging up
            d.arc(7.6f, 3.2f, 16.4f, 12.0f, -90f, 180f);   // Top petal bulging right
            d.arc(12.0f, 7.6f, 20.8f, 16.4f, 0f, 180f);    // Right petal bulging down
            d.arc(7.6f, 12.0f, 16.4f, 20.8f, 90f, 180f);   // Bottom petal bulging left
            return true;
        }

        // 23b. Gallery / Photos
        if (has(p, l, "gallery", "photos", "gallery20", "ảnh", "album")) {
            d.rrect(3.0f, 3.6f, 21.0f, 20.4f, 3.8f);
            d.circle(8.4f, 8.8f, 1.5f);
            Path mtn = new Path();
            mtn.moveTo(d.px(3.6f), d.py(17.8f));
            mtn.lineTo(d.px(9.2f), d.py(12.8f));
            mtn.lineTo(d.px(13.0f), d.py(16.0f));
            mtn.lineTo(d.px(16.8f), d.py(11.4f));
            mtn.lineTo(d.px(20.4f), d.py(17.8f));
            d.path(mtn);
            return true;
        }

        // 24a. ibisPaint X (stylized "i" + circular color-wheel petal ring)
        if (has(p, l, "ibispaint")) {
            d.line(5.2f, 10.6f, 5.2f, 18.4f);
            d.dot(5.2f, 6.4f, 1.25f);
            d.circle(14.8f, 12.2f, 6.2f);
            d.circle(14.8f, 12.2f, 2.2f);
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(i * 60.0);
                d.line(14.8f + 2.2f * (float) Math.cos(a), 12.2f + 2.2f * (float) Math.sin(a),
                       14.8f + 6.2f * (float) Math.cos(a), 12.2f + 6.2f * (float) Math.sin(a));
            }
            return true;
        }

        // 24b. Snapseed (clean geometric veined leaf with diagonal central rib)
        if (has(p, l, "snapseed")) {
            Path leaf = new Path();
            leaf.moveTo(d.px(4.8f), d.py(19.6f));
            leaf.cubicTo(d.px(3.2f), d.py(10.8f), d.px(8.8f), d.py(4.0f), d.px(19.6f), d.py(4.4f));
            leaf.cubicTo(d.px(20.0f), d.py(15.2f), d.px(13.2f), d.py(20.8f), d.px(4.8f), d.py(19.6f));
            leaf.close();
            d.path(leaf);
            d.line(4.8f, 19.6f, 17.8f, 6.2f);
            d.line(9.4f, 14.8f, 10.4f, 9.6f);
            d.line(12.2f, 12.0f, 16.8f, 11.4f);
            return true;
        }

        // 24c. KineMaster (circular film reel + bold "K" + surrounding sprocket dots)
        if (has(p, l, "kinemaster")) {
            d.circle(12.0f, 12.0f, 9.0f);
            for (int i = 0; i < 5; i++) {
                double a = Math.toRadians(-90.0 + i * 72.0);
                d.dot(12.0f + 6.4f * (float) Math.cos(a), 12.0f + 6.4f * (float) Math.sin(a), 0.85f);
            }
            d.line(9.6f, 8.2f, 9.6f, 15.8f);
            d.line(14.8f, 8.6f, 9.6f, 12.0f);
            d.line(11.4f, 11.0f, 15.0f, 15.8f);
            return true;
        }

        // 24d. AutoColor (3 overlapping RGB color-grading circles)
        if (has(p, l, "autocolor")) {
            d.circle(12.0f, 8.4f, 5.2f);
            d.circle(8.4f, 14.8f, 5.2f);
            d.circle(15.6f, 14.8f, 5.2f);
            return true;
        }

        // 25. Settings (true 8-tooth cogwheel!)
        if (has(p, l, "settings", "cài đặt")) {
            d.circle(12f, 12f, 3.2f);
            Path gear = new Path();
            int teeth = 8;
            float rOuter = 9.0f;
            float rInner = 6.6f;
            int steps = teeth * 4;
            for (int i = 0; i < steps; i++) {
                double angle = Math.toRadians((i * 360.0) / steps - 90.0);
                float r = (i % 4 == 0 || i % 4 == 1) ? rOuter : rInner;
                float gx = 12f + (float) Math.cos(angle) * r;
                float gy = 12f + (float) Math.sin(angle) * r;
                if (i == 0) gear.moveTo(d.px(gx), d.py(gy));
                else gear.lineTo(d.px(gx), d.py(gy));
            }
            gear.close();
            d.path(gear);
            return true;
        }

        // 26. Google Drive (exact 3-ribbon truncated equilateral triangle)
        if (has(p, l, "apps.docs") && !has(p, l, "editors")) {
            Path outer = new Path();
            outer.moveTo(d.px(9.6f), d.py(3.6f));
            outer.lineTo(d.px(14.4f), d.py(3.6f));
            outer.lineTo(d.px(21.2f), d.py(15.4f));
            outer.lineTo(d.px(18.8f), d.py(19.6f));
            outer.lineTo(d.px(5.2f), d.py(19.6f));
            outer.lineTo(d.px(2.8f), d.py(15.4f));
            outer.close();
            d.path(outer);
            d.line(9.6f, 3.6f, 16.4f, 15.4f);
            d.line(5.2f, 19.6f, 12.0f, 7.8f);
            d.line(21.2f, 15.4f, 7.6f, 15.4f);
            return true;
        }

        // 27a. Google One (sculptural outlined numeral "1")
        if (has(p, l, "subscriptions.red", "google one")) {
            Path one = new Path();
            one.moveTo(d.px(12.0f), d.py(10.0f));
            one.lineTo(d.px(12.0f), d.py(18.4f));
            one.cubicTo(d.px(12.0f), d.py(21.0f), d.px(16.4f), d.py(21.0f), d.px(16.4f), d.py(18.4f));
            one.lineTo(d.px(16.4f), d.py(5.6f));
            one.cubicTo(d.px(16.4f), d.py(2.8f), d.px(13.4f), d.py(2.6f), d.px(11.8f), d.py(4.2f));
            one.lineTo(d.px(7.8f), d.py(8.2f));
            one.cubicTo(d.px(6.2f), d.py(9.8f), d.px(8.6f), d.py(12.4f), d.px(10.4f), d.py(10.8f));
            one.lineTo(d.px(12.0f), d.py(10.0f));
            one.close();
            d.path(one);
            return true;
        }

        // 27b. Cloud (OneDrive / Dropbox)
        if (has(p, l, "cloud", "onedrive", "dropbox")) {
            drawFluffyCloud(d, 0f, 0.2f, 1.0f);
            return true;
        }

        // 28. Weather (clean cloud + partial sun & rays)
        if (has(p, l, "weather", "thời tiết")) {
            d.arc(12.2f, 3.6f, 19.2f, 10.6f, -155f, 225f);
            d.line(15.7f, 1.8f, 15.7f, 2.6f);
            d.line(20.2f, 4.2f, 19.6f, 4.8f);
            d.line(21.2f, 8.0f, 20.4f, 8.0f);
            drawFluffyCloud(d, -1.0f, 2.4f, 0.88f);
            return true;
        }

        // 29a. Files by Google (folder with folded top-left yellow flap)
        if (has(p, l, "nbu.files")) {
            Path body = new Path();
            body.moveTo(d.px(2.8f), d.py(9.4f));
            body.lineTo(d.px(8.8f), d.py(4.0f));
            body.lineTo(d.px(10.8f), d.py(6.4f));
            body.lineTo(d.px(19.2f), d.py(6.4f));
            body.quadTo(d.px(21.2f), d.py(6.4f), d.px(21.2f), d.py(8.4f));
            body.lineTo(d.px(21.2f), d.py(17.8f));
            body.quadTo(d.px(21.2f), d.py(19.8f), d.px(19.2f), d.py(19.8f));
            body.lineTo(d.px(4.8f), d.py(19.8f));
            body.quadTo(d.px(2.8f), d.py(19.8f), d.px(2.8f), d.py(17.8f));
            body.close();
            d.path(body);
            Path flap = new Path();
            flap.moveTo(d.px(2.8f), d.py(10.0f));
            flap.lineTo(d.px(8.6f), d.py(10.0f));
            flap.quadTo(d.px(9.8f), d.py(10.0f), d.px(9.8f), d.py(8.8f));
            flap.lineTo(d.px(9.8f), d.py(4.6f));
            d.path(flap);
            return true;
        }

        // 29a2. Total Commander (classic 3.5" floppy disk)
        if (has(p, l, "totalcommander")) {
            Path disk = new Path();
            disk.moveTo(d.px(5.0f), d.py(3.0f));
            disk.lineTo(d.px(16.8f), d.py(3.0f));
            disk.lineTo(d.px(21.0f), d.py(7.2f));
            disk.lineTo(d.px(21.0f), d.py(19.2f));
            disk.quadTo(d.px(21.0f), d.py(21.0f), d.px(19.2f), d.py(21.0f));
            disk.lineTo(d.px(5.0f), d.py(21.0f));
            disk.quadTo(d.px(3.2f), d.py(21.0f), d.px(3.2f), d.py(19.2f));
            disk.lineTo(d.px(3.2f), d.py(4.8f));
            disk.quadTo(d.px(3.2f), d.py(3.0f), d.px(5.0f), d.py(3.0f));
            disk.close();
            d.path(disk);
            Path shutter = new Path();
            shutter.moveTo(d.px(7.4f), d.py(3.0f));
            shutter.lineTo(d.px(7.4f), d.py(8.8f));
            shutter.lineTo(d.px(15.6f), d.py(8.8f));
            shutter.lineTo(d.px(15.6f), d.py(3.0f));
            d.path(shutter);
            d.line(13.2f, 4.8f, 13.2f, 7.2f);
            d.rrect(6.4f, 13.0f, 17.6f, 21.0f, 1.4f);
            return true;
        }

        // 29b. Files / File Manager
        if (has(p, l, "filemanager", "documentsui", "tệp")) {
            Path folder = new Path();
            folder.moveTo(d.px(2.8f), d.py(7.4f));
            folder.quadTo(d.px(2.8f), d.py(5.4f), d.px(4.8f), d.py(5.4f));
            folder.lineTo(d.px(9.2f), d.py(5.4f));
            folder.lineTo(d.px(11.4f), d.py(8.0f));
            folder.lineTo(d.px(19.2f), d.py(8.0f));
            folder.quadTo(d.px(21.2f), d.py(8.0f), d.px(21.2f), d.py(10.0f));
            folder.lineTo(d.px(21.2f), d.py(17.8f));
            folder.quadTo(d.px(21.2f), d.py(19.8f), d.px(19.2f), d.py(19.8f));
            folder.lineTo(d.px(4.8f), d.py(19.8f));
            folder.quadTo(d.px(2.8f), d.py(19.8f), d.px(2.8f), d.py(17.8f));
            folder.close();
            d.path(folder);
            return true;
        }

        // 30. Google Sheets
        if (has(p, l, "editors.sheets", "excel", "sheets")) {
            d.rrect(3.4f, 3.6f, 20.6f, 20.4f, 3.0f);
            d.line(3.4f, 9.2f, 20.6f, 9.2f);
            d.line(3.4f, 14.8f, 20.6f, 14.8f);
            d.line(9.6f, 3.6f, 9.6f, 20.4f);
            return true;
        }

        // 31a. Google Docs (folded-corner document + 3 text lines)
        if (has(p, l, "editors.docs")) {
            Path doc = new Path();
            doc.moveTo(d.px(6.4f), d.py(2.8f));
            doc.lineTo(d.px(14.4f), d.py(2.8f));
            doc.lineTo(d.px(19.6f), d.py(8.0f));
            doc.lineTo(d.px(19.6f), d.py(19.0f));
            doc.quadTo(d.px(19.6f), d.py(21.2f), d.px(17.4f), d.py(21.2f));
            doc.lineTo(d.px(6.4f), d.py(21.2f));
            doc.quadTo(d.px(4.4f), d.py(21.2f), d.px(4.4f), d.py(19.0f));
            doc.lineTo(d.px(4.4f), d.py(5.0f));
            doc.quadTo(d.px(4.4f), d.py(2.8f), d.px(6.4f), d.py(2.8f));
            doc.close();
            d.path(doc);
            Path fold = new Path();
            fold.moveTo(d.px(14.4f), d.py(2.8f));
            fold.lineTo(d.px(14.4f), d.py(8.0f));
            fold.lineTo(d.px(19.6f), d.py(8.0f));
            d.path(fold);
            d.line(8.0f, 11.4f, 16.0f, 11.4f);
            d.line(8.0f, 14.6f, 16.0f, 14.6f);
            d.line(8.0f, 17.8f, 13.0f, 17.8f);
            return true;
        }

        // 31b. Google Keep Notes (glowing lightbulb)
        if (has(p, l, "android.keep", "keep notes")) {
            Path bulb = new Path();
            bulb.moveTo(d.px(9.2f), d.py(15.2f));
            bulb.cubicTo(d.px(6.0f), d.py(13.4f), d.px(5.2f), d.py(9.2f), d.px(7.4f), d.py(6.0f));
            bulb.cubicTo(d.px(9.8f), d.py(2.6f), d.px(14.2f), d.py(2.6f), d.px(16.6f), d.py(6.0f));
            bulb.cubicTo(d.px(18.8f), d.py(9.2f), d.px(18.0f), d.py(13.4f), d.px(14.8f), d.py(15.2f));
            bulb.lineTo(d.px(14.8f), d.py(17.2f));
            bulb.quadTo(d.px(14.8f), d.py(18.4f), d.px(13.6f), d.py(18.4f));
            bulb.lineTo(d.px(10.4f), d.py(18.4f));
            bulb.quadTo(d.px(9.2f), d.py(18.4f), d.px(9.2f), d.py(17.2f));
            bulb.close();
            d.path(bulb);
            d.line(9.6f, 15.0f, 14.4f, 15.0f);
            d.line(10.0f, 21.0f, 14.0f, 21.0f);
            return true;
        }

        // 31c. Notion (3D isometric cube + bold serif "N")
        if (has(p, l, "notion")) {
            Path cube = new Path();
            cube.moveTo(d.px(4.2f), d.py(5.8f));
            cube.lineTo(d.px(16.2f), d.py(3.4f));
            cube.lineTo(d.px(20.2f), d.py(6.0f));
            cube.lineTo(d.px(20.2f), d.py(19.0f));
            cube.lineTo(d.px(7.4f), d.py(20.8f));
            cube.lineTo(d.px(4.2f), d.py(18.2f));
            cube.close();
            d.path(cube);
            Path spine = new Path();
            spine.moveTo(d.px(4.2f), d.py(5.8f));
            spine.lineTo(d.px(7.4f), d.py(8.0f));
            spine.lineTo(d.px(20.2f), d.py(6.0f));
            d.path(spine);
            d.line(7.4f, 8.0f, 7.4f, 20.8f);
            Path n = new Path();
            n.moveTo(d.px(10.8f), d.py(17.8f));
            n.lineTo(d.px(10.8f), d.py(10.6f));
            n.lineTo(d.px(16.8f), d.py(16.8f));
            n.lineTo(d.px(16.8f), d.py(9.8f));
            d.path(n);
            return true;
        }

        // 31d. Google Authenticator (bold 6-ray asterisk)
        if (has(p, l, "authenticator")) {
            for (int i = 0; i < 6; i++) {
                double ang = Math.toRadians(-90.0 + i * 60.0);
                float x1 = 12.0f + (float) Math.cos(ang) * 2.2f;
                float y1 = 12.0f + (float) Math.sin(ang) * 2.2f;
                float x2 = 12.0f + (float) Math.cos(ang) * 8.6f;
                float y2 = 12.0f + (float) Math.sin(ang) * 8.6f;
                d.line(x1, y1, x2, y2);
            }
            d.dot(12.0f, 12.0f, 1.8f);
            return true;
        }

        // 31e. Gboard (sleek rounded keyboard + key matrix + spacebar)
        if (has(p, l, "inputmethod.latin", "gboard")) {
            d.rrect(2.4f, 5.2f, 21.6f, 18.8f, 3.2f);
            for (int col = 0; col < 5; col++) {
                d.dot(6.0f + col * 3.0f, 9.0f, 0.9f);
            }
            for (int col = 0; col < 4; col++) {
                d.dot(7.5f + col * 3.0f, 12.2f, 0.9f);
            }
            d.line(7.4f, 15.6f, 16.6f, 15.6f);
            return true;
        }

        // 31f. Ghi chú Origin (rounded notepad with bold "N")
        if (has(p, l, "android.notes", "ghi chú origin")) {
            d.rrect(4.2f, 2.8f, 19.8f, 21.2f, 3.0f);
            Path n = new Path();
            n.moveTo(d.px(8.4f), d.py(16.6f));
            n.lineTo(d.px(8.4f), d.py(7.4f));
            n.lineTo(d.px(15.6f), d.py(16.6f));
            n.lineTo(d.px(15.6f), d.py(7.4f));
            d.path(n);
            return true;
        }

        // 31g. Notes (generic)
        if (has(p, l, "notes", "ghi chú")) {
            d.rrect(4.4f, 2.8f, 19.6f, 21.2f, 2.8f);
            d.line(8.2f, 8.4f, 15.8f, 8.4f);
            d.line(8.2f, 12.2f, 15.8f, 12.2f);
            d.line(8.2f, 16.0f, 12.8f, 16.0f);
            return true;
        }

        // 32. Translate
        if (has(p, l, "translate", "dịch")) {
            d.line(4.4f, 6.2f, 12.4f, 6.2f);
            d.line(8.4f, 4.0f, 8.4f, 6.2f);
            d.arc(4.2f, 6.2f, 12.2f, 14.6f, 0f, 88f);
            d.arc(4.6f, 6.2f, 12.6f, 14.6f, 92f, 88f);
            Path a = new Path();
            a.moveTo(d.px(12.8f), d.py(20.0f));
            a.lineTo(d.px(16.6f), d.py(10.8f));
            a.lineTo(d.px(20.4f), d.py(20.0f));
            d.path(a);
            d.line(14.1f, 16.8f, 19.1f, 16.8f);
            return true;
        }

        // 33. Calculator
        if (has(p, l, "calculator", "máy tính")) {
            d.rrect(3.8f, 2.8f, 20.2f, 21.2f, 3.2f);
            d.line(7.2f, 7.2f, 16.8f, 7.2f);
            d.line(8.8f, 12.2f, 8.8f, 15.4f);
            d.line(7.2f, 13.8f, 10.4f, 13.8f);
            d.line(14.0f, 13.8f, 16.8f, 13.8f);
            d.line(7.5f, 18.2f, 10.1f, 18.2f);
            d.line(14.0f, 17.2f, 16.8f, 17.2f);
            d.line(14.0f, 18.8f, 16.8f, 18.8f);
            return true;
        }

        // 34. Contacts
        if (has(p, l, "contacts", "danh bạ")) {
            d.circle(12f, 8.0f, 3.5f);
            d.arc(4.4f, 14.2f, 19.6f, 25.0f, 190f, 160f);
            return true;
        }

        // 35. Spotify / Music
        if (has(p, l, "spotify", "music", "zingmp3", "soundcloud", "âm nhạc")) {
            d.line(8.8f, 16.6f, 8.8f, 6.2f);
            d.line(8.8f, 6.2f, 19.2f, 4.0f);
            d.line(19.2f, 4.0f, 19.2f, 14.6f);
            d.circle(6.6f, 16.8f, 2.2f);
            d.circle(17.0f, 14.8f, 2.2f);
            return true;
        }

        // 36a. V-Appstore (rounded shopping bag with smiling U handle, before Play Store!)
        if (has(p, l, "bbk.appstore", "v-appstore")) {
            Path bag = new Path();
            bag.moveTo(d.px(4.6f), d.py(6.6f));
            bag.lineTo(d.px(19.4f), d.py(6.6f));
            bag.quadTo(d.px(20.8f), d.py(6.6f), d.px(20.6f), d.py(8.4f));
            bag.lineTo(d.px(19.8f), d.py(18.2f));
            bag.quadTo(d.px(19.6f), d.py(20.6f), d.px(17.2f), d.py(20.6f));
            bag.lineTo(d.px(6.8f), d.py(20.6f));
            bag.quadTo(d.px(4.4f), d.py(20.6f), d.px(4.2f), d.py(18.2f));
            bag.lineTo(d.px(3.4f), d.py(8.4f));
            bag.quadTo(d.px(3.2f), d.py(6.6f), d.px(4.6f), d.py(6.6f));
            bag.close();
            d.path(bag);
            d.arc(8.2f, 6.6f, 15.8f, 14.4f, 0f, 180f);
            d.dot(8.2f, 9.6f, 0.9f);
            d.dot(15.8f, 9.6f, 0.9f);
            return true;
        }

        // 36b1. ReVanced Manager (sharp "V" chevron with inner floating wing, distinct from Play Store)
        if (has(p, l, "revanced")) {
            Path vOuter = new Path();
            vOuter.moveTo(d.px(3.6f), d.py(4.2f));
            vOuter.lineTo(d.px(12.0f), d.py(20.4f));
            vOuter.lineTo(d.px(20.4f), d.py(4.2f));
            d.path(vOuter);
            Path wing = new Path();
            wing.moveTo(d.px(7.8f), d.py(4.2f));
            wing.lineTo(d.px(12.0f), d.py(12.6f));
            wing.lineTo(d.px(16.2f), d.py(4.2f));
            d.path(wing);
            d.line(3.6f, 4.2f, 7.8f, 4.2f);
            d.line(16.2f, 4.2f, 20.4f, 4.2f);
            return true;
        }

        // 36b2. Morphe Manager (layered rounded hexagon + wave stroke)
        if (has(p, l, "morphe")) {
            Path hex = new Path();
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(-90.0 + i * 60.0);
                float hx = 12.0f + 9.0f * (float) Math.cos(a);
                float hy = 12.0f + 9.0f * (float) Math.sin(a);
                if (i == 0) hex.moveTo(d.px(hx), d.py(hy));
                else hex.lineTo(d.px(hx), d.py(hy));
            }
            hex.close();
            d.path(hex);
            Path wave = new Path();
            wave.moveTo(d.px(6.8f), d.py(14.8f));
            wave.lineTo(d.px(9.4f), d.py(9.2f));
            wave.lineTo(d.px(12.0f), d.py(14.0f));
            wave.lineTo(d.px(14.6f), d.py(9.2f));
            wave.lineTo(d.px(17.2f), d.py(14.8f));
            d.path(wave);
            return true;
        }

        // 36b. Play Store / App Store
        if (has(p, l, "vending", "play store", "ch play", "appstore")) {
            Path tri = new Path();
            tri.moveTo(d.px(5.0f), d.py(3.6f));
            tri.lineTo(d.px(19.8f), d.py(12.0f));
            tri.lineTo(d.px(5.0f), d.py(20.4f));
            tri.close();
            d.path(tri);
            d.line(5.0f, 3.6f, 14.2f, 15.2f);
            d.line(5.0f, 20.4f, 14.2f, 8.8f);
            return true;
        }

        // 37a. Shopee (tote bag + smooth "S")
        if (has(p, l, "shopee")) {
            Path bag = new Path();
            bag.moveTo(d.px(4.4f), d.py(6.6f));
            bag.lineTo(d.px(19.6f), d.py(6.6f));
            bag.lineTo(d.px(20.6f), d.py(19.2f));
            bag.quadTo(d.px(20.7f), d.py(20.8f), d.px(19.0f), d.py(20.8f));
            bag.lineTo(d.px(5.0f), d.py(20.8f));
            bag.quadTo(d.px(3.3f), d.py(20.8f), d.px(3.4f), d.py(19.2f));
            bag.close();
            d.path(bag);
            d.arc(8.6f, 2.6f, 15.4f, 10.2f, 180f, 180f);
            Path s = new Path();
            s.moveTo(d.px(14.5f), d.py(10.8f));
            s.cubicTo(d.px(14.3f), d.py(9.2f), d.px(9.5f), d.py(9.2f), d.px(9.5f), d.py(11.4f));
            s.cubicTo(d.px(9.5f), d.py(13.5f), d.px(14.7f), d.py(13.7f), d.px(14.7f), d.py(16.0f));
            s.cubicTo(d.px(14.7f), d.py(18.3f), d.px(9.5f), d.py(18.3f), d.px(9.3f), d.py(16.6f));
            d.path(s);
            return true;
        }

        // 37b. Lazada (3D origami heart with isometric Y-fold)
        if (has(p, l, "lazada")) {
            Path heart = new Path();
            heart.moveTo(d.px(12.0f), d.py(7.6f));
            heart.cubicTo(d.px(9.4f), d.py(3.6f), d.px(3.0f), d.py(4.6f), d.px(3.2f), d.py(9.8f));
            heart.cubicTo(d.px(3.4f), d.py(14.6f), d.px(8.2f), d.py(17.4f), d.px(12.0f), d.py(20.4f));
            heart.cubicTo(d.px(15.8f), d.py(17.4f), d.px(20.6f), d.py(14.6f), d.px(20.8f), d.py(9.8f));
            heart.cubicTo(d.px(21.0f), d.py(4.6f), d.px(14.6f), d.py(3.6f), d.px(12.0f), d.py(7.6f));
            heart.close();
            d.path(heart);
            Path fold = new Path();
            fold.moveTo(d.px(6.8f), d.py(10.6f));
            fold.lineTo(d.px(12.0f), d.py(14.4f));
            fold.lineTo(d.px(17.2f), d.py(10.6f));
            d.path(fold);
            d.line(12.0f, 14.4f, 12.0f, 20.4f);
            return true;
        }

        // 37c1. UrBox / Toqua (isometric 3D stacked gift chevrons)
        if (has(p, l, "toqua", "urbox")) {
            Path top = new Path();
            top.moveTo(d.px(12.0f), d.py(3.0f));
            top.lineTo(d.px(19.6f), d.py(7.2f));
            top.lineTo(d.px(12.0f), d.py(11.4f));
            top.lineTo(d.px(4.4f), d.py(7.2f));
            top.close();
            d.path(top);
            Path mid = new Path();
            mid.moveTo(d.px(4.4f), d.py(11.4f));
            mid.lineTo(d.px(12.0f), d.py(15.6f));
            mid.lineTo(d.px(19.6f), d.py(11.4f));
            d.path(mid);
            Path bot = new Path();
            bot.moveTo(d.px(4.4f), d.py(15.6f));
            bot.lineTo(d.px(12.0f), d.py(19.8f));
            bot.lineTo(d.px(19.6f), d.py(15.6f));
            d.path(bot);
            d.line(12.0f, 11.4f, 12.0f, 19.8f);
            return true;
        }

        // 37c. Quà tặng VIP / Thế Giới Di Động (dynamic tilted pixel-runner)
        if (has(p, l, "tgdd", "quà tặng vip")) {
            d.dot(14.8f, 5.2f, 1.85f);
            Path body = new Path();
            body.moveTo(d.px(13.2f), d.py(9.2f));
            body.lineTo(d.px(10.2f), d.py(14.2f));
            body.lineTo(d.px(14.4f), d.py(16.2f));
            body.lineTo(d.px(13.0f), d.py(20.6f));
            d.path(body);
            d.line(10.2f, 14.2f, 6.2f, 19.6f);
            Path arms = new Path();
            arms.moveTo(d.px(7.4f), d.py(11.4f));
            arms.lineTo(d.px(12.6f), d.py(9.4f));
            arms.lineTo(d.px(18.0f), d.py(11.6f));
            d.path(arms);
            return true;
        }

        // 37d. Shopping (Tiki, generic)
        if (has(p, l, "tiki", "amazon", "mua sắm")) {
            Path bag = new Path();
            bag.moveTo(d.px(5.0f), d.py(8.0f));
            bag.lineTo(d.px(19.0f), d.py(8.0f));
            bag.lineTo(d.px(20.2f), d.py(19.2f));
            bag.quadTo(d.px(20.3f), d.py(20.6f), d.px(18.8f), d.py(20.6f));
            bag.lineTo(d.px(5.2f), d.py(20.6f));
            bag.quadTo(d.px(3.7f), d.py(20.6f), d.px(3.8f), d.py(19.2f));
            bag.close();
            d.path(bag);
            d.arc(8.4f, 3.2f, 15.6f, 12.2f, 180f, 180f);
            return true;
        }

        // 38a. Techcombank (interlocking double rotated squares)
        if (has(p, l, "techcombank")) {
            Path leftDia = new Path();
            leftDia.moveTo(d.px(8.4f), d.py(6.2f));
            leftDia.lineTo(d.px(14.2f), d.py(12.0f));
            leftDia.lineTo(d.px(8.4f), d.py(17.8f));
            leftDia.lineTo(d.px(2.6f), d.py(12.0f));
            leftDia.close();
            d.path(leftDia);

            Path rightDia = new Path();
            rightDia.moveTo(d.px(15.6f), d.py(6.2f));
            rightDia.lineTo(d.px(21.4f), d.py(12.0f));
            rightDia.lineTo(d.px(15.6f), d.py(17.8f));
            rightDia.lineTo(d.px(9.8f), d.py(12.0f));
            rightDia.close();
            d.path(rightDia);
            return true;
        }

        // 38b. Vietcombank / VCB Digibank (3D twisted Möbius rounded-triangle V-loop ribbon)
        if (has(p, l, "com.vcb", "vietcombank", "vcb digibank")) {
            Path outer = new Path();
            outer.moveTo(d.px(12.6f), d.py(2.5f));
            outer.cubicTo(d.px(17.8f), d.py(2.5f), d.px(22.0f), d.py(3.7f), d.px(22.0f), d.py(6.8f));
            outer.cubicTo(d.px(22.0f), d.py(11.4f), d.px(17.7f), d.py(17.8f), d.px(15.0f), d.py(20.6f));
            outer.cubicTo(d.px(14.0f), d.py(21.6f), d.px(12.6f), d.py(21.7f), d.px(11.3f), d.py(20.7f));
            outer.cubicTo(d.px(7.3f), d.py(17.5f), d.px(2.0f), d.py(11.6f), d.px(2.0f), d.py(7.1f));
            outer.cubicTo(d.px(2.0f), d.py(3.9f), d.px(6.6f), d.py(2.5f), d.px(12.6f), d.py(2.5f));
            outer.close();
            d.path(outer);

            Path inner = new Path();
            inner.moveTo(d.px(8.9f), d.py(8.6f));
            inner.cubicTo(d.px(12.1f), d.py(8.1f), d.px(16.0f), d.py(8.1f), d.px(19.3f), d.py(8.6f));
            inner.cubicTo(d.px(19.6f), d.py(9.5f), d.px(17.9f), d.py(13.0f), d.px(15.6f), d.py(15.5f));
            inner.cubicTo(d.px(15.2f), d.py(15.9f), d.px(14.7f), d.py(15.8f), d.px(14.3f), d.py(15.3f));
            inner.cubicTo(d.px(12.2f), d.py(12.8f), d.px(9.2f), d.py(9.4f), d.px(8.9f), d.py(8.6f));
            inner.close();
            d.path(inner);

            Path seamL = new Path();
            seamL.moveTo(d.px(8.9f), d.py(8.6f));
            seamL.cubicTo(d.px(7.7f), d.py(6.5f), d.px(7.4f), d.py(4.4f), d.px(8.5f), d.py(3.0f));
            d.path(seamL);

            Path seamR = new Path();
            seamR.moveTo(d.px(19.3f), d.py(8.6f));
            seamR.cubicTo(d.px(20.0f), d.py(7.1f), d.px(20.4f), d.py(5.9f), d.px(19.9f), d.py(4.7f));
            d.path(seamR);
            return true;
        }

        // 38c. MB Bank (5-petal diamond star)
        if (has(p, l, "mbmobile", "mbbank", "mb bank")) {
            float cx = 12.0f, cy = 12.2f;
            float rIn = 2.0f, rMid = 5.4f, rOut = 9.4f;
            for (int i = 0; i < 5; i++) {
                double a = Math.toRadians(-90.0 + i * 72.0);
                double aL = Math.toRadians(-90.0 + i * 72.0 - 20.0);
                double aR = Math.toRadians(-90.0 + i * 72.0 + 20.0);
                Path petal = new Path();
                petal.moveTo(d.px(cx + (float) Math.cos(a) * rIn), d.py(cy + (float) Math.sin(a) * rIn));
                petal.lineTo(d.px(cx + (float) Math.cos(aL) * rMid), d.py(cy + (float) Math.sin(aL) * rMid));
                petal.lineTo(d.px(cx + (float) Math.cos(a) * rOut), d.py(cy + (float) Math.sin(a) * rOut));
                petal.lineTo(d.px(cx + (float) Math.cos(aR) * rMid), d.py(cy + (float) Math.sin(aR) * rMid));
                petal.close();
                d.path(petal);
            }
            return true;
        }

        // 38d. MoMo (2x2 stacked "mo / mo" lettermark)
        if (has(p, l, "momo")) {
            drawMoRow(d, 3.6f, 9.8f);
            drawMoRow(d, 14.2f, 20.4f);
            return true;
        }

        // 38e. Liobank (minimalist geometric "lio" wordmark)
        if (has(p, l, "liobank", "lio bank")) {
            d.line(4.4f, 5.4f, 4.4f, 17.6f);
            d.line(9.2f, 10.4f, 9.2f, 17.6f);
            d.dot(9.2f, 6.8f, 1.15f);
            d.circle(16.6f, 14.0f, 3.8f);
            return true;
        }

        // 38f. MyVIB (3-petal 120-degree rotational knot + center dot)
        if (has(p, l, "myvib", "com.vib")) {
            float cx = 12.0f, cy = 12.0f;
            double[] dirs = { -150.0, -30.0, 90.0 };
            for (double deg : dirs) {
                double a = Math.toRadians(deg);
                double aL = Math.toRadians(deg - 34.0);
                double aR = Math.toRadians(deg + 34.0);
                float bx = cx + 2.2f * (float) Math.cos(a);
                float by = cy + 2.2f * (float) Math.sin(a);
                float tx = cx + 9.2f * (float) Math.cos(a);
                float ty = cy + 9.2f * (float) Math.sin(a);
                float lx = cx + 7.8f * (float) Math.cos(aL);
                float ly = cy + 7.8f * (float) Math.sin(aL);
                float rx = cx + 7.8f * (float) Math.cos(aR);
                float ry = cy + 7.8f * (float) Math.sin(aR);
                Path wing = new Path();
                wing.moveTo(d.px(bx), d.py(by));
                wing.cubicTo(d.px(lx), d.py(ly), d.px(lx), d.py(ly), d.px(tx), d.py(ty));
                wing.cubicTo(d.px(rx), d.py(ry), d.px(rx), d.py(ry), d.px(bx), d.py(by));
                wing.close();
                d.path(wing);
            }
            d.dot(12.0f, 12.0f, 1.0f);
            return true;
        }

        // 38g. Google Wallet (stacked cards + front pocket U-scoop)
        if (has(p, l, "walletnfcrel", "google wallet")) {
            d.rrect(3.0f, 5.2f, 21.0f, 19.6f, 3.2f);
            d.line(3.0f, 8.6f, 21.0f, 8.6f);
            Path pocket = new Path();
            pocket.moveTo(d.px(3.0f), d.py(12.2f));
            pocket.lineTo(d.px(8.4f), d.py(12.2f));
            pocket.arcTo(new RectF(d.px(8.4f), d.py(8.6f), d.px(15.6f), d.py(15.8f)), 180f, -180f, false);
            pocket.lineTo(d.px(21.0f), d.py(12.2f));
            d.path(pocket);
            return true;
        }

        // 38h. eTax Mobile (circular national emblem badge + 5-pointed star + arc)
        if (has(p, l, "etax", "icanhan")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.arc(5.4f, 5.4f, 18.6f, 18.6f, 130f, 280f);
            Path star = new Path();
            float cx = 12.0f, cy = 10.6f, rOut = 4.2f, rIn = 1.75f;
            for (int i = 0; i < 10; i++) {
                double a = Math.toRadians(-90.0 + i * 36.0);
                float r = (i % 2 == 0) ? rOut : rIn;
                float sx = cx + r * (float) Math.cos(a);
                float sy = cy + r * (float) Math.sin(a);
                if (i == 0) star.moveTo(d.px(sx), d.py(sy));
                else star.lineTo(d.px(sx), d.py(sy));
            }
            star.close();
            d.path(star);
            d.line(8.2f, 17.4f, 15.8f, 17.4f);
            return true;
        }

        // 38h2. VETC (highway toll wordmark "VETC" rendered crisply as v + ETC arcs / toll badge)
        if (has(p, l, "vetc")) {
            Path v = new Path();
            v.moveTo(d.px(2.6f), d.py(9.4f));
            v.lineTo(d.px(5.0f), d.py(15.2f));
            v.lineTo(d.px(7.4f), d.py(9.4f));
            d.path(v);
            d.line(9.6f, 9.4f, 9.6f, 15.2f);
            d.line(9.6f, 9.4f, 12.8f, 9.4f);
            d.line(9.6f, 12.3f, 12.2f, 12.3f);
            d.line(9.6f, 15.2f, 12.8f, 15.2f);
            d.line(14.4f, 9.4f, 17.8f, 9.4f);
            d.line(16.1f, 9.4f, 16.1f, 15.2f);
            d.arc(18.6f, 9.4f, 22.8f, 15.2f, 52f, 256f);
            return true;
        }

        // 38i. Banking / Finance / Wallets / VETC
        if (has(p, l, "bank", "com.vcb", "techcombank", "mbmobile", "momo",
                "zalopay", "vnpay", "wallet", "vetc", "ngân hàng", "ví")) {
            d.rrect(2.6f, 5.4f, 21.4f, 18.6f, 3.0f);
            d.line(2.6f, 10.2f, 21.4f, 10.2f);
            d.line(6.4f, 14.8f, 10.8f, 14.8f);
            return true;
        }

        // 39a. Mật khẩu / Google Password Manager (classic horizontal key)
        if (has(p, l, "credentialmanager", "password", "mật khẩu")) {
            d.circle(7.6f, 11.8f, 4.6f);
            d.circle(7.0f, 11.8f, 1.4f);
            d.line(12.2f, 11.8f, 21.2f, 11.8f);
            d.line(16.6f, 11.8f, 16.6f, 15.2f);
            d.line(20.0f, 11.8f, 20.0f, 16.0f);
            return true;
        }

        // 39b. VNeID (shield framing 5-pointed star)
        if (has(p, l, "com.vnid", "vneid")) {
            Path sh = new Path();
            sh.moveTo(d.px(12.0f), d.py(2.8f));
            sh.lineTo(d.px(19.6f), d.py(6.0f));
            sh.lineTo(d.px(19.0f), d.py(13.0f));
            sh.cubicTo(d.px(18.6f), d.py(17.2f), d.px(15.6f), d.py(19.8f), d.px(12.0f), d.py(21.2f));
            sh.cubicTo(d.px(8.4f), d.py(19.8f), d.px(5.4f), d.py(17.2f), d.px(5.0f), d.py(13.0f));
            sh.lineTo(d.px(4.4f), d.py(6.0f));
            sh.close();
            d.path(sh);
            Path star = new Path();
            float cx = 12.0f, cy = 11.4f, rOut = 4.5f, rIn = 1.9f;
            for (int i = 0; i < 10; i++) {
                double a = Math.toRadians(-90.0 + i * 36.0);
                float r = (i % 2 == 0) ? rOut : rIn;
                float sx = cx + r * (float) Math.cos(a);
                float sy = cy + r * (float) Math.sin(a);
                if (i == 0) star.moveTo(d.px(sx), d.py(sy));
                else star.lineTo(d.px(sx), d.py(sy));
            }
            star.close();
            d.path(star);
            return true;
        }

        // 39b2. VNeTraffic (shield framing vertical 3-light traffic signal)
        if (has(p, l, "vnetraffic")) {
            Path sh = new Path();
            sh.moveTo(d.px(12.0f), d.py(2.8f));
            sh.lineTo(d.px(19.6f), d.py(6.0f));
            sh.lineTo(d.px(19.0f), d.py(13.0f));
            sh.cubicTo(d.px(18.6f), d.py(17.2f), d.px(15.6f), d.py(19.8f), d.px(12.0f), d.py(21.2f));
            sh.cubicTo(d.px(8.4f), d.py(19.8f), d.px(5.4f), d.py(17.2f), d.px(5.0f), d.py(13.0f));
            sh.lineTo(d.px(4.4f), d.py(6.0f));
            sh.close();
            d.path(sh);
            d.rrect(9.4f, 6.8f, 14.6f, 16.8f, 2.4f);
            d.dot(12.0f, 9.2f, 0.95f);
            d.dot(12.0f, 11.8f, 0.95f);
            d.dot(12.0f, 14.4f, 0.95f);
            return true;
        }

        // 39b3. Khóa / Lock Screen (closed padlock + keyhole)
        if (has(p, l, "lockscreen")) {
            d.rrect(4.6f, 10.6f, 19.4f, 21.0f, 3.0f);
            d.arc(7.4f, 3.2f, 16.6f, 13.4f, 180f, 180f);
            d.line(7.4f, 8.3f, 7.4f, 10.6f);
            d.line(16.6f, 8.3f, 16.6f, 10.6f);
            d.dot(12.0f, 15.0f, 1.25f);
            d.line(12.0f, 16.0f, 12.0f, 17.8f);
            return true;
        }

        // 39b4. Quản lý điện thoại / iQOO Secure (3D faceted shield prism)
        if (has(p, l, "iqoo.secure")) {
            Path sh = new Path();
            sh.moveTo(d.px(12.0f), d.py(2.8f));
            sh.lineTo(d.px(19.8f), d.py(6.2f));
            sh.lineTo(d.px(19.2f), d.py(13.2f));
            sh.cubicTo(d.px(18.6f), d.py(17.2f), d.px(15.6f), d.py(19.8f), d.px(12.0f), d.py(21.2f));
            sh.cubicTo(d.px(8.4f), d.py(19.8f), d.px(5.4f), d.py(17.2f), d.px(4.8f), d.py(13.2f));
            sh.lineTo(d.px(4.2f), d.py(6.2f));
            sh.close();
            d.path(sh);
            d.line(12.0f, 2.8f, 12.0f, 21.2f);
            d.line(4.5f, 9.2f, 12.0f, 12.0f);
            d.line(19.5f, 9.2f, 12.0f, 12.0f);
            return true;
        }

        // 39b5. Bitwarden (vertical split shield with right half accent bars)
        if (has(p, l, "bitwarden")) {
            Path sh = new Path();
            sh.moveTo(d.px(4.2f), d.py(3.6f));
            sh.lineTo(d.px(19.8f), d.py(3.6f));
            sh.lineTo(d.px(19.8f), d.py(12.0f));
            sh.cubicTo(d.px(19.8f), d.py(16.6f), d.px(16.2f), d.py(19.8f), d.px(12.0f), d.py(21.2f));
            sh.cubicTo(d.px(7.8f), d.py(19.8f), d.px(4.2f), d.py(16.6f), d.px(4.2f), d.py(12.0f));
            sh.close();
            d.path(sh);
            d.line(12.0f, 3.6f, 12.0f, 21.0f);
            d.line(12.0f, 7.6f, 19.6f, 7.6f);
            d.line(12.0f, 11.4f, 19.6f, 11.4f);
            d.line(12.0f, 15.2f, 18.0f, 15.2f);
            return true;
        }

        // 39c1. Find Hub (concentric radar arcs + location pin center)
        if (has(p, l, "apps.adm", "find hub")) {
            d.arc(3.0f, 3.0f, 21.0f, 21.0f, 150f, 240f);
            d.arc(6.6f, 6.6f, 17.4f, 17.4f, 165f, 210f);
            d.circle(12.0f, 12.0f, 2.4f);
            d.line(12.0f, 14.4f, 12.0f, 20.6f);
            return true;
        }

        // 39c2. Personal Safety / An toàn cá nhân (shield framing medical cross)
        if (has(p, l, "safetyhub", "an toàn cá nhân")) {
            Path sh = new Path();
            sh.moveTo(d.px(12.0f), d.py(2.8f));
            sh.lineTo(d.px(19.6f), d.py(6.0f));
            sh.lineTo(d.px(19.0f), d.py(13.0f));
            sh.cubicTo(d.px(18.6f), d.py(17.2f), d.px(15.6f), d.py(19.8f), d.px(12.0f), d.py(21.2f));
            sh.cubicTo(d.px(8.4f), d.py(19.8f), d.px(5.4f), d.py(17.2f), d.px(5.0f), d.py(13.0f));
            sh.lineTo(d.px(4.4f), d.py(6.0f));
            sh.close();
            d.path(sh);
            d.line(12.0f, 8.2f, 12.0f, 15.8f);
            d.line(8.2f, 12.0f, 15.8f, 12.0f);
            return true;
        }

        // 39c. Security / VPN
        if (has(p, l, "vpn", "security", "bảo mật")) {
            Path sh = new Path();
            sh.moveTo(d.px(12f), d.py(2.8f));
            sh.lineTo(d.px(19.6f), d.py(6.0f));
            sh.lineTo(d.px(19.0f), d.py(13.0f));
            sh.cubicTo(d.px(18.6f), d.py(17.2f), d.px(15.6f), d.py(19.8f), d.px(12f), d.py(21.2f));
            sh.cubicTo(d.px(8.4f), d.py(19.8f), d.px(5.4f), d.py(17.2f), d.px(5.0f), d.py(13.0f));
            sh.lineTo(d.px(4.4f), d.py(6.0f));
            sh.close();
            d.path(sh);
            Path chk = new Path();
            chk.moveTo(d.px(8.8f), d.py(12.2f));
            chk.lineTo(d.px(11.1f), d.py(14.6f));
            chk.lineTo(d.px(15.6f), d.py(9.6f));
            d.path(chk);
            return true;
        }

        // 40a. Long Châu Pharmacy (clean medical cross inside rounded badge)
        if (has(p, l, "longchau", "long châu")) {
            d.rrect(3.0f, 3.0f, 21.0f, 21.0f, 5.2f);
            Path cross = new Path();
            cross.moveTo(d.px(10.0f), d.py(6.2f));
            cross.lineTo(d.px(14.0f), d.py(6.2f));
            cross.lineTo(d.px(14.0f), d.py(10.0f));
            cross.lineTo(d.px(17.8f), d.py(10.0f));
            cross.lineTo(d.px(17.8f), d.py(14.0f));
            cross.lineTo(d.px(14.0f), d.py(14.0f));
            cross.lineTo(d.px(14.0f), d.py(17.8f));
            cross.lineTo(d.px(10.0f), d.py(17.8f));
            cross.lineTo(d.px(10.0f), d.py(14.0f));
            cross.lineTo(d.px(6.2f), d.py(14.0f));
            cross.lineTo(d.px(6.2f), d.py(10.0f));
            cross.lineTo(d.px(10.0f), d.py(10.0f));
            cross.close();
            d.path(cross);
            return true;
        }

        // 40a2. Huawei Health (heart with dual diagonal ribbon stripes)
        if (has(p, l, "huawei.health")) {
            Path heart = new Path();
            heart.moveTo(d.px(12f), d.py(20.4f));
            heart.cubicTo(d.px(4.0f), d.py(15.0f), d.px(2.4f), d.py(9.8f), d.px(5.4f), d.py(6.2f));
            heart.cubicTo(d.px(7.6f), d.py(3.6f), d.px(10.8f), d.py(4.6f), d.px(12f), d.py(7.2f));
            heart.cubicTo(d.px(13.2f), d.py(4.6f), d.px(16.4f), d.py(3.6f), d.px(18.6f), d.py(6.2f));
            heart.cubicTo(d.px(21.6f), d.py(9.8f), d.px(20.0f), d.py(15.0f), d.px(12f), d.py(20.4f));
            heart.close();
            d.path(heart);
            d.line(6.8f, 10.6f, 13.8f, 17.6f);
            d.line(10.4f, 7.6f, 17.4f, 14.6f);
            return true;
        }

        // 40a3. Mi Fitness (bold double concentric activity ring)
        if (has(p, l, "xiaomi.wearable", "mi fitness")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.circle(12.0f, 12.0f, 5.2f);
            return true;
        }

        // 40b. Health / Wearable
        if (has(p, l, "health", "wearable", "sức khoẻ")) {
            Path heart = new Path();
            heart.moveTo(d.px(12f), d.py(20.4f));
            heart.cubicTo(d.px(4.2f), d.py(15.2f), d.px(2.4f), d.py(10.0f), d.px(5.4f), d.py(6.2f));
            heart.cubicTo(d.px(7.6f), d.py(3.6f), d.px(10.8f), d.py(4.6f), d.px(12f), d.py(7.0f));
            heart.cubicTo(d.px(13.2f), d.py(4.6f), d.px(16.4f), d.py(3.6f), d.px(18.6f), d.py(6.2f));
            heart.cubicTo(d.px(21.6f), d.py(10.0f), d.px(19.8f), d.py(15.2f), d.px(12f), d.py(20.4f));
            heart.close();
            d.path(heart);
            Path pulse = new Path();
            pulse.moveTo(d.px(6.6f), d.py(12.2f));
            pulse.lineTo(d.px(9.4f), d.py(12.2f));
            pulse.lineTo(d.px(10.8f), d.py(9.4f));
            pulse.lineTo(d.px(13.0f), d.py(15.0f));
            pulse.lineTo(d.px(14.4f), d.py(12.2f));
            pulse.lineTo(d.px(17.4f), d.py(12.2f));
            d.path(pulse);
            return true;
        }

        // 41a. Xiaomi Home (official rounded U-shield with top M-notch + center stem)
        if (has(p, l, "smarthome")) {
            Path sh = new Path();
            sh.moveTo(d.px(4.0f), d.py(5.8f));
            sh.quadTo(d.px(4.0f), d.py(3.6f), d.px(6.2f), d.py(4.4f));
            sh.lineTo(d.px(12.0f), d.py(8.4f));
            sh.lineTo(d.px(17.8f), d.py(4.4f));
            sh.quadTo(d.px(20.0f), d.py(3.6f), d.px(20.0f), d.py(5.8f));
            sh.lineTo(d.px(20.0f), d.py(12.8f));
            sh.cubicTo(d.px(20.0f), d.py(18.0f), d.px(16.6f), d.py(20.8f), d.px(12.0f), d.py(20.8f));
            sh.cubicTo(d.px(7.4f), d.py(20.8f), d.px(4.0f), d.py(18.0f), d.px(4.0f), d.py(12.8f));
            sh.close();
            d.path(sh);
            d.line(12.0f, 11.4f, 12.0f, 17.6f);
            d.arc(8.0f, 11.0f, 16.0f, 17.8f, 12f, 156f);
            return true;
        }

        // 41b. EZVIZ (4 fuller swirling teardrop petals around aperture dot)
        if (has(p, l, "ezviz")) {
            for (int i = 0; i < 4; i++) {
                double a = Math.toRadians(-45.0 + i * 90.0);
                double a1 = Math.toRadians(-45.0 + i * 90.0 - 46.0);
                double a2 = Math.toRadians(-45.0 + i * 90.0 + 18.0);
                double aTip = Math.toRadians(-45.0 + i * 90.0 - 12.0);
                float sx = 12.0f + 2.6f * (float) Math.cos(a);
                float sy = 12.0f + 2.6f * (float) Math.sin(a);
                float c1x = 12.0f + 7.4f * (float) Math.cos(a1);
                float c1y = 12.0f + 7.4f * (float) Math.sin(a1);
                float tx = 12.0f + 9.8f * (float) Math.cos(aTip);
                float ty = 12.0f + 9.8f * (float) Math.sin(aTip);
                float c2x = 12.0f + 7.8f * (float) Math.cos(a2);
                float c2y = 12.0f + 7.8f * (float) Math.sin(a2);
                Path petal = new Path();
                petal.moveTo(d.px(sx), d.py(sy));
                petal.quadTo(d.px(c1x), d.py(c1y), d.px(tx), d.py(ty));
                petal.quadTo(d.px(c2x), d.py(c2y), d.px(sx), d.py(sy));
                petal.close();
                d.path(petal);
            }
            d.dot(12.0f, 12.0f, 1.3f);
            return true;
        }

        // 41c. BroadLink (dotted matrix wave chevron ">")
        if (has(p, l, "broadlink")) {
            float[] ys = { 5.4f, 8.7f, 12.0f, 15.3f, 18.6f };
            float[] maxX = { 12.2f, 15.8f, 19.2f, 15.8f, 12.2f };
            for (int r = 0; r < ys.length; r++) {
                for (float x = 5.2f; x <= maxX[r] + 0.1f; x += 3.5f) {
                    float rad = (x + 0.1f >= maxX[r]) ? 1.25f : 0.95f;
                    d.dot(x, ys[r], rad);
                }
            }
            return true;
        }

        // 41d. Hunonic (hexagonal smart-home badge + roof + wave)
        if (has(p, l, "hunonic")) {
            Path hex = new Path();
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(-90.0 + i * 60.0);
                float hx = 12.0f + 9.0f * (float) Math.cos(a);
                float hy = 12.0f + 9.0f * (float) Math.sin(a);
                if (i == 0) hex.moveTo(d.px(hx), d.py(hy));
                else hex.lineTo(d.px(hx), d.py(hy));
            }
            hex.close();
            d.path(hex);
            Path home = new Path();
            home.moveTo(d.px(7.6f), d.py(12.4f));
            home.lineTo(d.px(12.0f), d.py(8.4f));
            home.lineTo(d.px(16.4f), d.py(12.4f));
            d.path(home);
            d.line(9.2f, 12.0f, 9.2f, 16.4f);
            d.line(14.8f, 12.0f, 14.8f, 16.4f);
            d.line(9.2f, 16.4f, 14.8f, 16.4f);
            return true;
        }

        // 41e. Kabe View / KBVISION (circular dome CCTV camera lens)
        if (has(p, l, "kbvision")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.circle(12.0f, 11.4f, 4.4f);
            d.dot(12.0f, 11.4f, 1.5f);
            d.arc(6.0f, 6.0f, 18.0f, 18.0f, 48f, 84f);
            return true;
        }

        // 41f. Điều khiển thông minh / Smart Remote (D-pad ring + 4 directional dots)
        if (has(p, l, "smartremote")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.circle(12.0f, 12.0f, 3.0f);
            d.dot(12.0f, 6.2f, 1.0f);
            d.dot(12.0f, 17.8f, 1.0f);
            d.dot(6.2f, 12.0f, 1.0f);
            d.dot(17.8f, 12.0f, 1.0f);
            return true;
        }

        // 41g. Jovi InLife / VHome (smooth infinity loop "∞")
        if (has(p, l, "vhome")) {
            Path inf = new Path();
            inf.moveTo(d.px(12.0f), d.py(12.0f));
            inf.cubicTo(d.px(9.4f), d.py(7.0f), d.px(3.2f), d.py(7.0f), d.px(3.2f), d.py(12.0f));
            inf.cubicTo(d.px(3.2f), d.py(17.0f), d.px(9.4f), d.py(17.0f), d.px(12.0f), d.py(12.0f));
            inf.cubicTo(d.px(14.6f), d.py(7.0f), d.px(20.8f), d.py(7.0f), d.px(20.8f), d.py(12.0f));
            inf.cubicTo(d.px(20.8f), d.py(17.0f), d.px(14.6f), d.py(17.0f), d.px(12.0f), d.py(12.0f));
            inf.close();
            d.path(inf);
            return true;
        }

        // 42a. Vivo Game Center (geometric 3-peak crown)
        if (has(p, l, "vivo.game", "game center")) {
            Path crown = new Path();
            crown.moveTo(d.px(3.2f), d.py(17.2f));
            crown.lineTo(d.px(4.6f), d.py(7.4f));
            crown.lineTo(d.px(8.8f), d.py(11.6f));
            crown.lineTo(d.px(12.0f), d.py(4.8f));
            crown.lineTo(d.px(15.2f), d.py(11.6f));
            crown.lineTo(d.px(19.4f), d.py(7.4f));
            crown.lineTo(d.px(20.8f), d.py(17.2f));
            crown.close();
            d.path(crown);
            d.line(4.4f, 19.8f, 19.6f, 19.8f);
            return true;
        }

        // 42b. LMHT: Tốc Chiến / Wild Rift (angular "W" crest emblem)
        if (has(p, l, "wildrift", "riotgames", "tốc chiến")) {
            Path crest = new Path();
            crest.moveTo(d.px(12.0f), d.py(2.8f));
            crest.lineTo(d.px(19.8f), d.py(6.6f));
            crest.lineTo(d.px(18.6f), d.py(15.2f));
            crest.lineTo(d.px(12.0f), d.py(21.2f));
            crest.lineTo(d.px(5.4f), d.py(15.2f));
            crest.lineTo(d.px(4.2f), d.py(6.6f));
            crest.close();
            d.path(crest);
            Path w = new Path();
            w.moveTo(d.px(7.2f), d.py(9.4f));
            w.lineTo(d.px(9.4f), d.py(15.2f));
            w.lineTo(d.px(12.0f), d.py(10.6f));
            w.lineTo(d.px(14.6f), d.py(15.2f));
            w.lineTo(d.px(16.8f), d.py(9.4f));
            d.path(w);
            return true;
        }

        // 42c. Games
        if (has(p, l, "game", "pubg", "garena", "genshin")) {
            d.rrect(2.4f, 7.2f, 21.6f, 17.8f, 5.2f);
            d.line(7.4f, 10.6f, 7.4f, 14.4f);
            d.line(5.5f, 12.5f, 9.3f, 12.5f);
            d.dot(15.6f, 11.2f, 0.9f);
            d.dot(17.8f, 13.8f, 0.9f);
            return true;
        }

        // 43a. DevCheck (clean circular italic "i" info badge)
        if (has(p, l, "devcheck")) {
            d.circle(12.0f, 12.0f, 8.8f);
            d.dot(13.2f, 7.2f, 1.15f);
            Path stem = new Path();
            stem.moveTo(d.px(10.6f), d.py(11.0f));
            stem.lineTo(d.px(12.4f), d.py(11.0f));
            stem.lineTo(d.px(11.2f), d.py(17.2f));
            stem.lineTo(d.px(13.4f), d.py(17.2f));
            d.path(stem);
            return true;
        }

        // 43b. Terminal / PhoneBox
        if (has(p, l, "termux", "phonebox")) {
            d.rrect(3.0f, 4.4f, 21.0f, 19.6f, 3.2f);
            Path prompt = new Path();
            prompt.moveTo(d.px(7.0f), d.py(9.4f));
            prompt.lineTo(d.px(10.6f), d.py(12.2f));
            prompt.lineTo(d.px(7.0f), d.py(15.0f));
            d.path(prompt);
            d.line(12.6f, 15.0f, 16.8f, 15.0f);
            return true;
        }

        // 44. Speedtest
        if (has(p, l, "speedtest")) {
            d.arc(3.0f, 4.8f, 21.0f, 22.8f, 160f, 220f);
            d.line(12f, 14.2f, 16.6f, 9.6f);
            d.dot(12f, 14.2f, 1.2f);
            return true;
        }

        // 45. Sound Recorder
        if (has(p, l, "soundrecorder", "recorder", "ghi âm")) {
            d.rrect(9.0f, 3.0f, 15.0f, 13.4f, 3.0f);
            d.arc(5.8f, 8.2f, 18.2f, 16.8f, 0f, 180f);
            d.line(12f, 16.8f, 12f, 20.6f);
            d.line(8.8f, 20.6f, 15.2f, 20.6f);
            return true;
        }

        // 46a. LocalSend (iconic dashed segmented circle ring)
        if (has(p, l, "localsend")) {
            int segs = 10;
            float gap = 14f;
            float sweep = (360f / segs) - gap;
            for (int i = 0; i < segs; i++) {
                float start = -90f + i * (360f / segs) + gap * 0.5f;
                d.arc(3.4f, 3.4f, 20.6f, 20.6f, start, sweep);
            }
            return true;
        }

        // 46b. EasyShare (overlapping dual Venn transfer circles)
        if (has(p, l, "easyshare")) {
            d.circle(9.0f, 12.0f, 6.2f);
            d.circle(15.0f, 12.0f, 6.2f);
            return true;
        }

        // 46c. AnyViewer (connected geometric "AV" mark: left A rising to peak, down into V rising right)
        if (has(p, l, "anyviewer")) {
            Path av = new Path();
            av.moveTo(d.px(3.0f), d.py(18.2f));
            av.lineTo(d.px(8.0f), d.py(5.8f));
            av.lineTo(d.px(13.2f), d.py(18.2f));
            av.lineTo(d.px(21.0f), d.py(5.8f));
            d.path(av);
            d.line(5.2f, 13.4f, 11.0f, 13.4f);
            return true;
        }

        // 46d. TeamViewer / QuickSupport (circle framing opposing horizontal arrows)
        if (has(p, l, "teamviewer", "quicksupport")) {
            d.circle(12.0f, 12.0f, 9.0f);
            d.line(6.2f, 12.0f, 17.8f, 12.0f);
            Path leftArr = new Path();
            leftArr.moveTo(d.px(9.2f), d.py(8.8f));
            leftArr.lineTo(d.px(5.8f), d.py(12.0f));
            leftArr.lineTo(d.px(9.2f), d.py(15.2f));
            d.path(leftArr);
            Path rightArr = new Path();
            rightArr.moveTo(d.px(14.8f), d.py(8.8f));
            rightArr.lineTo(d.px(18.2f), d.py(12.0f));
            rightArr.lineTo(d.px(14.8f), d.py(15.2f));
            d.path(rightArr);
            return true;
        }

        // 46e. Ricoh Connector (rounded sheet with folded top-right corner)
        if (has(p, l, "smartdeviceconnector")) {
            Path sheet = new Path();
            sheet.moveTo(d.px(6.4f), d.py(3.2f));
            sheet.lineTo(d.px(14.8f), d.py(3.2f));
            sheet.lineTo(d.px(19.8f), d.py(8.2f));
            sheet.lineTo(d.px(19.8f), d.py(18.6f));
            sheet.quadTo(d.px(19.8f), d.py(20.8f), d.px(17.6f), d.py(20.8f));
            sheet.lineTo(d.px(6.4f), d.py(20.8f));
            sheet.quadTo(d.px(4.2f), d.py(20.8f), d.px(4.2f), d.py(18.6f));
            sheet.lineTo(d.px(4.2f), d.py(5.4f));
            sheet.quadTo(d.px(4.2f), d.py(3.2f), d.px(6.4f), d.py(3.2f));
            sheet.close();
            d.path(sheet);
            Path fold = new Path();
            fold.moveTo(d.px(14.8f), d.py(3.2f));
            fold.lineTo(d.px(14.8f), d.py(8.2f));
            fold.lineTo(d.px(19.8f), d.py(8.2f));
            d.path(fold);
            d.dot(17.0f, 5.9f, 0.95f);
            return true;
        }

        // 46f. DevSync / Remote
        if (has(p, l, "devsync")) {
            d.line(4.4f, 9.2f, 19.6f, 9.2f);
            d.line(16.0f, 5.8f, 19.6f, 9.2f);
            d.line(16.0f, 12.6f, 19.6f, 9.2f);
            d.line(19.6f, 15.4f, 4.4f, 15.4f);
            d.line(8.0f, 12.0f, 4.4f, 15.4f);
            d.line(8.0f, 18.8f, 4.4f, 15.4f);
            return true;
        }

        // 47. Cinema (CGV filmstrip + sprocket dots + star emblem)
        if (has(p, l, "cgv", "cinema")) {
            d.rrect(2.8f, 4.6f, 21.2f, 19.4f, 2.8f);
            for (int i = 0; i < 5; i++) {
                d.dot(6.0f + i * 3.0f, 7.0f, 0.8f);
                d.dot(6.0f + i * 3.0f, 17.0f, 0.8f);
            }
            Path star = new Path();
            float cx = 12.0f, cy = 12.0f, rOut = 3.6f, rIn = 1.5f;
            for (int i = 0; i < 10; i++) {
                double a = Math.toRadians(-90.0 + i * 36.0);
                float r = (i % 2 == 0) ? rOut : rIn;
                float sx = cx + r * (float) Math.cos(a);
                float sy = cy + r * (float) Math.sin(a);
                if (i == 0) star.moveTo(d.px(sx), d.py(sy));
                else star.lineTo(d.px(sx), d.py(sy));
            }
            star.close();
            d.path(star);
            return true;
        }

        // 47b1. VNPT Money (overlapping dual-lobe heart emblem)
        if (has(p, l, "vnptpay", "vnpt money")) {
            Path heart = new Path();
            heart.moveTo(d.px(12.0f), d.py(19.8f));
            heart.cubicTo(d.px(5.2f), d.py(15.2f), d.px(3.2f), d.py(10.4f), d.px(6.0f), d.py(6.8f));
            heart.cubicTo(d.px(8.0f), d.py(4.4f), d.px(11.0f), d.py(5.2f), d.px(12.0f), d.py(7.8f));
            heart.cubicTo(d.px(13.0f), d.py(5.2f), d.px(16.0f), d.py(4.4f), d.px(18.0f), d.py(6.8f));
            heart.cubicTo(d.px(20.8f), d.py(10.4f), d.px(18.8f), d.py(15.2f), d.px(12.0f), d.py(19.8f));
            heart.close();
            d.path(heart);
            d.line(9.0f, 10.6f, 15.0f, 16.4f);
            d.line(15.0f, 10.6f, 12.0f, 13.5f);
            return true;
        }

        // 47b2. My VNPT / VNPT (globe + tilted orbital ring + satellite dot)
        if (has(p, l, "myvinaphone", "my vnpt", "vnpt")) {
            d.circle(12.0f, 12.0f, 6.4f);
            d.arc(5.8f, 9.6f, 18.2f, 14.4f, 18f, 144f);
            Path orbit = new Path();
            double tilt = Math.toRadians(-32.0);
            double cosT = Math.cos(tilt);
            double sinT = Math.sin(tilt);
            for (int i = 0; i <= 36; i++) {
                double t = Math.toRadians(i * 10.0);
                double ex = 9.5 * Math.cos(t);
                double ey = 3.3 * Math.sin(t);
                float ox = 12.0f + (float) (ex * cosT - ey * sinT);
                float oy = 12.0f + (float) (ex * sinT + ey * cosT);
                if (i == 0) orbit.moveTo(d.px(ox), d.py(oy));
                else orbit.lineTo(d.px(ox), d.py(oy));
            }
            orbit.close();
            d.path(orbit);
            d.dot(18.6f, 5.8f, 1.05f);
            return true;
        }

        // 47c. Bộ đàm / Walkie-Talkie (antenna, RF waves, PTT side button, speaker slits)
        if (has(p, l, "walkietalkie", "walkie", "bộ đàm", "bodam", "zello", "intercom")) {
            d.line(8.8f, 8.6f, 8.8f, 3.0f);
            d.arc(6.4f, 2.0f, 12.0f, 7.6f, -38f, 76f);
            d.arc(4.4f, 0.0f, 14.0f, 9.6f, -30f, 60f);
            d.rrect(6.4f, 8.6f, 17.6f, 21.0f, 2.4f);
            d.line(4.6f, 11.6f, 4.6f, 15.2f);
            d.line(9.4f, 12.2f, 14.6f, 12.2f);
            d.line(9.4f, 15.6f, 14.6f, 15.6f);
            d.line(9.4f, 18.2f, 14.6f, 18.2f);
            return true;
        }

        // 48a. Cốc Cốc (concentric double-"C" emblem + center dot)
        if (has(p, l, "coccoc", "cốc cốc")) {
            d.arc(3.0f, 3.0f, 21.0f, 21.0f, 38f, 284f);
            d.arc(6.8f, 6.8f, 17.2f, 17.2f, 44f, 272f);
            d.dot(12.2f, 12.0f, 1.35f);
            return true;
        }

        // 48b. Browsers (Nova, M Browser, Vivo Browser) & Compass
        if (has(p, l, "browser", "trinhduyet", "compass", "la bàn", "firefox", "edge", "brave")) {
            d.circle(12f, 12f, 9.0f);
            Path dia = new Path();
            dia.moveTo(d.px(16.2f), d.py(7.8f));
            dia.lineTo(d.px(13.6f), d.py(13.6f));
            dia.lineTo(d.px(7.8f), d.py(16.2f));
            dia.lineTo(d.px(10.4f), d.py(10.4f));
            dia.close();
            d.path(dia);
            return true;
        }

        // 49a. Vivo Themes (wide paint roller / brush)
        if (has(p, l, "bbk.theme")) {
            d.rrect(5.2f, 3.2f, 18.8f, 10.6f, 2.2f);
            Path handle = new Path();
            handle.moveTo(d.px(18.8f), d.py(6.9f));
            handle.lineTo(d.px(20.6f), d.py(6.9f));
            handle.quadTo(d.px(21.4f), d.py(6.9f), d.px(21.4f), d.py(8.4f));
            handle.lineTo(d.px(21.4f), d.py(12.0f));
            handle.quadTo(d.px(21.4f), d.py(13.6f), d.px(19.6f), d.py(13.6f));
            handle.lineTo(d.px(12.0f), d.py(13.6f));
            handle.lineTo(d.px(12.0f), d.py(16.0f));
            d.path(handle);
            d.rrect(10.2f, 16.0f, 13.8f, 21.0f, 1.4f);
            return true;
        }

        // 49b. TECNO Themes (curved feather quill with center vein)
        if (has(p, l, "transsion.theme")) {
            Path quill = new Path();
            quill.moveTo(d.px(5.0f), d.py(19.6f));
            quill.cubicTo(d.px(5.0f), d.py(10.8f), d.px(10.8f), d.py(4.0f), d.px(19.6f), d.py(3.6f));
            quill.cubicTo(d.px(19.6f), d.py(12.4f), d.px(14.0f), d.py(17.8f), d.px(5.0f), d.py(19.6f));
            quill.close();
            d.path(quill);
            d.line(4.0f, 20.6f, 15.8f, 7.6f);
            return true;
        }

        // 49c. Vivo Quét / Scanner (4 viewfinder corner brackets + center diamond)
        if (has(p, l, "vivo.vtouch")) {
            float m = 3.2f, s = 7.4f, e = 20.8f, r = 2.0f;
            Path tl = new Path(); tl.moveTo(d.px(m), d.py(s)); tl.lineTo(d.px(m), d.py(m + r)); tl.quadTo(d.px(m), d.py(m), d.px(m + r), d.py(m)); tl.lineTo(d.px(s), d.py(m)); d.path(tl);
            Path tr = new Path(); tr.moveTo(d.px(e - s + m), d.py(m)); tr.lineTo(d.px(e - r), d.py(m)); tr.quadTo(d.px(e), d.py(m), d.px(e), d.py(m + r)); tr.lineTo(d.px(e), d.py(s)); d.path(tr);
            Path bl = new Path(); bl.moveTo(d.px(m), d.py(e - s + m)); bl.lineTo(d.px(m), d.py(e - r)); bl.quadTo(d.px(m), d.py(e), d.px(m + r), d.py(e)); bl.lineTo(d.px(s), d.py(e)); d.path(bl);
            Path br = new Path(); br.moveTo(d.px(e - s + m), d.py(e)); br.lineTo(d.px(e - r), d.py(e)); br.quadTo(d.px(e), d.py(e), d.px(e), d.py(e - r)); br.lineTo(d.px(e), d.py(e - s + m)); d.path(br);
            Path dia = new Path();
            dia.moveTo(d.px(12.0f), d.py(7.4f));
            dia.lineTo(d.px(16.6f), d.py(12.0f));
            dia.lineTo(d.px(12.0f), d.py(16.6f));
            dia.lineTo(d.px(7.4f), d.py(12.0f));
            dia.close();
            d.path(dia);
            return true;
        }

        // 49d. Auto Clicker (concentric target rings + diagonal pointer cursor)
        if (has(p, l, "autoclicker")) {
            d.arc(3.0f, 3.0f, 17.8f, 17.8f, 110f, 250f);
            d.arc(6.2f, 6.2f, 14.6f, 14.6f, 110f, 250f);
            Path cur = new Path();
            cur.moveTo(d.px(11.0f), d.py(11.0f));
            cur.lineTo(d.px(21.0f), d.py(14.8f));
            cur.lineTo(d.px(16.6f), d.py(16.6f));
            cur.lineTo(d.px(14.8f), d.py(21.0f));
            cur.close();
            d.path(cur);
            return true;
        }

        // 49e. TPlay Auto (bold forward-slanted "T" emblem with speed notch)
        if (has(p, l, "trungplay.auto", "tplay auto")) {
            Path tTop = new Path();
            tTop.moveTo(d.px(5.2f), d.py(6.2f));
            tTop.lineTo(d.px(20.6f), d.py(6.2f));
            tTop.lineTo(d.px(19.2f), d.py(10.0f));
            tTop.lineTo(d.px(14.4f), d.py(10.0f));
            tTop.lineTo(d.px(11.4f), d.py(19.4f));
            tTop.lineTo(d.px(7.4f), d.py(19.4f));
            tTop.lineTo(d.px(10.4f), d.py(10.0f));
            tTop.lineTo(d.px(3.8f), d.py(10.0f));
            tTop.close();
            d.path(tTop);
            return true;
        }

        // 49f. DJI Mimo (sleek italic geometric "dji" wordmark)
        if (has(p, l, "mimo.sz", "dji mimo")) {
            d.line(9.6f, 6.2f, 7.6f, 16.4f);
            d.arc(3.0f, 10.6f, 8.6f, 16.4f, 60f, 240f);
            d.line(13.8f, 10.6f, 12.2f, 18.2f);
            d.arc(8.6f, 15.0f, 12.6f, 19.8f, 0f, 140f);
            d.dot(14.6f, 7.4f, 1.0f);
            d.line(18.6f, 10.6f, 17.4f, 16.4f);
            d.dot(19.4f, 7.4f, 1.0f);
            return true;
        }

        // 49g. Vera Icon Pack (bold rounded double-stroke "V" chevron)
        if (has(p, l, "iconpack.vera")) {
            Path vOut = new Path();
            vOut.moveTo(d.px(4.2f), d.py(5.4f));
            vOut.lineTo(d.px(12.0f), d.py(19.8f));
            vOut.lineTo(d.px(19.8f), d.py(5.4f));
            d.path(vOut);
            Path vIn = new Path();
            vIn.moveTo(d.px(8.4f), d.py(5.4f));
            vIn.lineTo(d.px(12.0f), d.py(12.8f));
            vIn.lineTo(d.px(15.6f), d.py(5.4f));
            d.path(vIn);
            return true;
        }

        // 49h. Studio14 Linear Icon Pack (3 concentric open "C" arcs)
        if (has(p, l, "studio14.application")) {
            d.arc(3.2f, 3.2f, 20.8f, 20.8f, 42f, 276f);
            d.arc(6.6f, 6.6f, 17.4f, 17.4f, 44f, 272f);
            d.arc(10.0f, 10.0f, 14.0f, 14.0f, 48f, 264f);
            return true;
        }

        return false;
    }
}
