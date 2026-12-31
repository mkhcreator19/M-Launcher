package com.m.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

/**
 * Dynamic multi-stop linear-gradient extractor for M Linear Gradient icons.
 * Samples original launcher drawables (and Android 8+ adaptive foreground safe zones)
 * in HSV hue bins to produce vibrant, high-contrast stroke gradients.
 */
final class IconGradientExtractor {
    private static final int SAMPLE_SIZE = 32;
    private static final int HUE_BINS = 24;
    private static final float BIN_DEGREES = 360f / HUE_BINS;

    static final int[] GRAD_TRI         = { 0xFFFBBF24, 0xFF34D399, 0xFF38BDF8 };
    static final int[] GRAD_MONO_SILVER = { 0xFFF8FAFC, 0xFFCBD5E1 };
    static final int[] GRAD_DEFAULT     = { 0xFFC084FC, 0xFF38BDF8 };

    private IconGradientExtractor() {}

    static Shader makeDiagonalShader(int sizePx, int[] colors) {
        float edge = sizePx * 0.12f;
        return new LinearGradient(edge, edge, sizePx - edge, sizePx - edge, colors, null, Shader.TileMode.CLAMP);
    }


    static int[] extractOriginalIconGradient(Drawable sysDrawable, int fallbackColor) {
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

}
