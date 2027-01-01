package com.m.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Hardware-accelerated View that executes the Rust engine's binary DrawCmd frame buffer at up to 144Hz.
 */
public class MLauncherCanvasView extends View {
    public interface ActionCallback {
        void onRustActions(String actionsJson);
    }

    private final AndroidBridge bridge;
    private final ActionCallback callback;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint wpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Rect tmpSrcRect = new Rect();
    private final RectF tmpRect = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Typeface tfLight = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final Typeface tfReg = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface tfMed = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface tfBold = Typeface.create("sans-serif", Typeface.BOLD);

    private float insetTop = 80f;
    private float insetBottom = 80f;
    private float downX, downY;
    private boolean longPressTriggered = false;
    private boolean trackingPointer = false;

    private float targetRefreshRateHz = 144f;
    private long choreographerFrameNs = 0L;
    private boolean frameCallbackScheduled = false;

    private final int[] layerSaves = new int[16];
    private int layerDepth = 0;
    private byte[] strBuf = new byte[256];
    private boolean shadowLayerActive = false;
    private float lastTapX = 0f;
    private float lastTapY = 0f;

    private String readUtf8(ByteBuffer bb, int len) {
        if (len <= 0) return "";
        if (len > strBuf.length) {
            strBuf = new byte[Math.max(len, strBuf.length * 2)];
        }
        bb.get(strBuf, 0, len);
        return new String(strBuf, 0, len, StandardCharsets.UTF_8);
    }

    public float getLastTapX() {
        return lastTapX;
    }

    public float getLastTapY() {
        return lastTapY;
    }

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            frameCallbackScheduled = false;
            choreographerFrameNs = frameTimeNanos;
            invalidate();
        }
    };

    private final Runnable longPressRunnable;

    public MLauncherCanvasView(Context context, AndroidBridge bridge, ActionCallback callback) {
        super(context);
        this.bridge = bridge;
        this.callback = callback;
        this.longPressRunnable = () -> {
            if (!trackingPointer) return;
            longPressTriggered = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            String json = NativeEngine.nativeHandleTouch(3, downX, downY, System.currentTimeMillis());
            this.callback.onRustActions(json);
            invalidate();
        };
        strokePaint.setStyle(Paint.Style.STROKE);
        fillPaint.setStyle(Paint.Style.FILL);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    public void setTargetRefreshRate(float hz) {
        this.targetRefreshRateHz = hz;
        updateSurfaceFrameRate();
    }

    private void updateSurfaceFrameRate() {
        if (Build.VERSION.SDK_INT >= 35) {
            if (targetRefreshRateHz > 0f) {
                setRequestedFrameRate(targetRefreshRateHz);
            } else {
                setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateSurfaceFrameRate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(longPressRunnable);
        if (frameCallbackScheduled) {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
            frameCallbackScheduled = false;
        }
    }

    private void scheduleNextFrame() {
        if (!frameCallbackScheduled) {
            frameCallbackScheduled = true;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        insetTop = SheetUiKit.getSystemTopInset(insets);
        insetBottom = SheetUiKit.getSystemBottomInset(insets);
        invalidate();
        return super.onApplyWindowInsets(insets);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        long now = System.currentTimeMillis();
        float slop = 12f * getResources().getDisplayMetrics().density;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                lastTapX = x;
                lastTapY = y;
                longPressTriggered = false;
                trackingPointer = true;
                handler.removeCallbacks(longPressRunnable);
                handler.postDelayed(longPressRunnable, 430);
                String downJson = NativeEngine.nativeHandleTouch(0, x, y, now);
                callback.onRustActions(downJson);
                invalidate();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (trackingPointer && (Math.hypot(x - downX, y - downY) > slop)) {
                    handler.removeCallbacks(longPressRunnable);
                }
                if (!longPressTriggered) {
                    String moveJson = NativeEngine.nativeHandleTouch(1, x, y, now);
                    callback.onRustActions(moveJson);
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                lastTapX = x;
                lastTapY = y;
                handler.removeCallbacks(longPressRunnable);
                trackingPointer = false;
                if (!longPressTriggered) {
                    String upJson = NativeEngine.nativeHandleTouch(2, x, y, now);
                    callback.onRustActions(upJson);
                }
                invalidate();
                return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        Bitmap underlay = bridge.getUnderlayWallpaper();
        if (underlay != null && !underlay.isRecycled()) {
            drawUnderlayCenterCrop(canvas, underlay, w, h);
        }

        float density = getResources().getDisplayMetrics().density;
        long frameTimeNs = choreographerFrameNs > 0L ? choreographerFrameNs : System.nanoTime();
        choreographerFrameNs = 0L;
        long nowMs = System.currentTimeMillis();
        byte[] raw = NativeEngine.nativeRenderFrame(w, h, density, insetTop, insetBottom, frameTimeNs, nowMs);
        if (raw == null || raw.length < 26) return;

        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        boolean animating = bb.get() != 0;
        bb.position(22);
        int cmdCount = bb.getInt();
        layerDepth = 0;

        for (int i = 0; i < cmdCount && bb.hasRemaining(); i++) {
            int op = bb.get() & 0xFF;
            switch (op) {
                case 1: { // FillRect
                    float rx = bb.getFloat(), ry = bb.getFloat(), rw = bb.getFloat(), rh = bb.getFloat();
                    int argb = bb.getInt();
                    fillPaint.setColor(argb);
                    canvas.drawRect(rx, ry, rx + rw, ry + rh, fillPaint);
                    break;
                }
                case 2: { // RoundRect
                    float rx = bb.getFloat(), ry = bb.getFloat(), rw = bb.getFloat(), rh = bb.getFloat();
                    float rad = bb.getFloat();
                    int fill = bb.getInt();
                    int stroke = bb.getInt();
                    float sw = bb.getFloat();
                    tmpRect.set(rx, ry, rx + rw, ry + rh);
                    if ((fill >>> 24) > 0) {
                        fillPaint.setColor(fill);
                        canvas.drawRoundRect(tmpRect, rad, rad, fillPaint);
                    }
                    if ((stroke >>> 24) > 0 && sw > 0f) {
                        strokePaint.setColor(stroke);
                        strokePaint.setStrokeWidth(sw);
                        canvas.drawRoundRect(tmpRect, rad, rad, strokePaint);
                    }
                    break;
                }
                case 3: { // Circle
                    float cx = bb.getFloat(), cy = bb.getFloat(), r = bb.getFloat();
                    int fill = bb.getInt();
                    int stroke = bb.getInt();
                    float sw = bb.getFloat();
                    if ((fill >>> 24) > 0) {
                        fillPaint.setColor(fill);
                        canvas.drawCircle(cx, cy, r, fillPaint);
                    }
                    if ((stroke >>> 24) > 0 && sw > 0f) {
                        strokePaint.setColor(stroke);
                        strokePaint.setStrokeWidth(sw);
                        canvas.drawCircle(cx, cy, r, strokePaint);
                    }
                    break;
                }
                case 4: { // Line
                    float x1 = bb.getFloat(), y1 = bb.getFloat(), x2 = bb.getFloat(), y2 = bb.getFloat();
                    int argb = bb.getInt();
                    float sw = bb.getFloat();
                    strokePaint.setColor(argb);
                    strokePaint.setStrokeWidth(sw);
                    strokePaint.setStrokeCap(Paint.Cap.ROUND);
                    canvas.drawLine(x1, y1, x2, y2, strokePaint);
                    break;
                }
                case 5: { // Text
                    float tx = bb.getFloat(), ty = bb.getFloat(), sz = bb.getFloat();
                    int argb = bb.getInt();
                    int align = bb.get() & 0xFF;
                    int weight = bb.get() & 0xFF;
                    float maxW = bb.getFloat();
                    int len = bb.getShort() & 0xFFFF;
                    String str = readUtf8(bb, len);

                    textPaint.setTextSize(sz);
                    textPaint.setColor(argb);
                    textPaint.setTypeface(weight == 0 ? tfLight : weight == 2 ? tfMed : weight == 3 ? tfBold : tfReg);
                    textPaint.setTextAlign(align == 1 ? Paint.Align.CENTER : align == 2 ? Paint.Align.RIGHT : Paint.Align.LEFT);
                    // Crisp readability shadow over wallpaper (only toggle layer when state flips)
                    int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
                    boolean needShadow = (r + g + b) > 260;
                    if (needShadow != shadowLayerActive) {
                        shadowLayerActive = needShadow;
                        if (needShadow) {
                            textPaint.setShadowLayer(2.5f * density, 0f, 1.0f * density, 0x88000000);
                        } else {
                            textPaint.clearShadowLayer();
                        }
                    }
                    CharSequence drawStr = (maxW > 0f && textPaint.measureText(str) > maxW)
                            ? TextUtils.ellipsize(str, textPaint, maxW, TextUtils.TruncateAt.END)
                            : str;
                    canvas.drawText(drawStr, 0, drawStr.length(), tx, ty, textPaint);
                    break;
                }
                case 6: { // AppIcon
                    float ix = bb.getFloat(), iy = bb.getFloat(), size = bb.getFloat();
                    int alpha = bb.get() & 0xFF;
                    int len = bb.getShort() & 0xFFFF;
                    String pkg = readUtf8(bb, len);
                    Bitmap bmp = bridge.getIconNonBlocking(pkg);
                    if (bmp != null) {
                        bmpPaint.setAlpha(alpha);
                        tmpRect.set(ix, iy, ix + size, iy + size);
                        canvas.drawBitmap(bmp, null, tmpRect, bmpPaint);
                    }
                    break;
                }
                case 7: { // PushLayer
                    float alpha = bb.getFloat();
                    float tx = bb.getFloat();
                    float ty = bb.getFloat();
                    float scale = bb.getFloat();
                    float px = bb.getFloat();
                    float py = bb.getFloat();
                    if (layerDepth < layerSaves.length) {
                        float clamped = Math.max(0f, Math.min(1f, alpha));
                        int saveCount = clamped < 0.996f
                                ? canvas.saveLayerAlpha(0f, 0f, w, h, Math.round(clamped * 255f))
                                : canvas.save();
                        layerSaves[layerDepth++] = saveCount;
                        canvas.translate(tx, ty);
                        canvas.scale(scale, scale, px, py);
                    }
                    break;
                }
                case 8: { // PopLayer
                    if (layerDepth > 0) {
                        canvas.restoreToCount(layerSaves[--layerDepth]);
                    }
                    break;
                }
                default:
                    while (layerDepth > 0) {
                        canvas.restoreToCount(layerSaves[--layerDepth]);
                    }
                    return;
            }
        }

        while (layerDepth > 0) {
            canvas.restoreToCount(layerSaves[--layerDepth]);
        }

        if (animating) {
            scheduleNextFrame();
        }
    }

    private void drawUnderlayCenterCrop(Canvas canvas, Bitmap bmp, int viewW, int viewH) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float viewRatio = (float) viewW / (float) viewH;
        float bmpRatio = (float) bw / (float) bh;
        int srcL, srcT, srcR, srcB;
        if (bmpRatio > viewRatio) {
            int cropW = Math.round(bh * viewRatio);
            srcL = (bw - cropW) / 2;
            srcT = 0;
            srcR = srcL + cropW;
            srcB = bh;
        } else {
            int cropH = Math.round(bw / viewRatio);
            srcL = 0;
            srcT = (bh - cropH) / 2;
            srcR = bw;
            srcB = srcT + cropH;
        }
        tmpSrcRect.set(srcL, srcT, srcR, srcB);
        tmpRect.set(0f, 0f, viewW, viewH);
        canvas.drawBitmap(bmp, tmpSrcRect, tmpRect, wpPaint);
    }
}
