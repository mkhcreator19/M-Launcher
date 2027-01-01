package com.m.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shared UI primitives, WCAG palette helpers, API-safe inset/version utilities,
 * real-time Android 12+ glass blur, and Predictive Back DismissibleDialog.
 */
final class SheetUiKit {
    static final PathInterpolator ENTER_INTERP = new PathInterpolator(0.18f, 0.90f, 0.20f, 1.0f);
    static final PathInterpolator EXIT_INTERP = new PathInterpolator(0.40f, 0.0f, 1.0f, 1.0f);

    private SheetUiKit() {}

    static final class Pal {
        int surface = 0xF2161B24;
        int elevated = 0xFF202735;
        int text = 0xFFF8FAFC;
        int sub = 0xC8CBD5E1;
        int accent = 0xFF64B5F6;
        int accentText = 0xFF64B5F6;
        int accentOn = 0xFF0F172A;
        int divider = 0x26FFFFFF;
    }

    static String tr(String en, String vi) {
        return I18n.t(en, vi);
    }

    static int dp(Activity activity, float v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    static Typeface weightTypeface(int weight) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Typeface.create(Typeface.SANS_SERIF, weight, false);
        }
        return weight >= 650
                ? Typeface.create("sans-serif", Typeface.BOLD)
                : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    static boolean jsonArrayContains(JSONArray arr, String val) {
        if (arr == null || val == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            if (val.equals(arr.optString(i))) return true;
        }
        return false;
    }

    static double relativeLuminance(int argb) {
        double r = ((argb >> 16) & 0xFF) / 255.0;
        double g = ((argb >> 8) & 0xFF) / 255.0;
        double b = (argb & 0xFF) / 255.0;
        r = r <= 0.03928 ? r / 12.92 : Math.pow((r + 0.055) / 1.055, 2.4);
        g = g <= 0.03928 ? g / 12.92 : Math.pow((g + 0.055) / 1.055, 2.4);
        b = b <= 0.03928 ? b / 12.92 : Math.pow((b + 0.055) / 1.055, 2.4);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    static double contrastRatio(int c1, int c2) {
        double l1 = relativeLuminance(c1);
        double l2 = relativeLuminance(c2);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    static int blendRgb(int c1, int c2, float t) {
        int r = Math.round(((c1 >> 16) & 0xFF) * (1f - t) + ((c2 >> 16) & 0xFF) * t);
        int g = Math.round(((c1 >> 8) & 0xFF) * (1f - t) + ((c2 >> 8) & 0xFF) * t);
        int b = Math.round((c1 & 0xFF) * (1f - t) + (c2 & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static int ensureContrast(int accent, int bgSurface) {
        int solidBg = bgSurface | 0xFF000000;
        int solidAccent = accent | 0xFF000000;
        if (contrastRatio(solidAccent, solidBg) >= 3.2) {
            return solidAccent;
        }
        int target = relativeLuminance(solidBg) > 0.5 ? 0xFF0F172A : 0xFFF8FAFC;
        for (int step = 1; step <= 20; step++) {
            int candidate = blendRgb(solidAccent, target, step / 20f);
            if (contrastRatio(candidate, solidBg) >= 4.2) {
                return candidate;
            }
        }
        return target;
    }

    static Pal palette() {
        Pal p = new Pal();
        try {
            JSONObject o = new JSONObject(NativeEngine.nativeGetPaletteJson());
            p.surface = (int) o.optLong("surface", p.surface);
            p.elevated = (int) o.optLong("surface_elevated", p.elevated);
            p.text = (int) o.optLong("text_primary", p.text);
            p.sub = (int) o.optLong("text_secondary", p.sub);
            p.accent = (int) o.optLong("accent", p.accent);
            p.accentOn = (int) o.optLong("accent_on", p.accentOn);
            p.divider = (int) o.optLong("divider", p.divider);
            p.accentText = ensureContrast(p.accent, p.surface);
        } catch (Throwable ignored) {}
        return p;
    }

    static int getSystemTopInset(WindowInsets insets) {
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).top;
        }
        return getLegacySystemTopInset(insets);
    }

    static int getSystemBottomInset(WindowInsets insets) {
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom;
        }
        return getLegacySystemBottomInset(insets);
    }

    @SuppressWarnings("deprecation")
    private static int getLegacySystemTopInset(WindowInsets insets) {
        return insets.getSystemWindowInsetTop();
    }

    @SuppressWarnings("deprecation")
    private static int getLegacySystemBottomInset(WindowInsets insets) {
        return insets.getSystemWindowInsetBottom();
    }

    static long getPackageVersionCode(PackageInfo pi) {
        if (pi == null) return 0L;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return pi.getLongVersionCode();
        }
        return getLegacyVersionCode(pi);
    }

    @SuppressWarnings("deprecation")
    private static long getLegacyVersionCode(PackageInfo pi) {
        return pi.versionCode;
    }

    static boolean isGlassBlurSupported(Activity act) {
        if (act == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
        try {
            WindowManager wm = act.getWindowManager();
            return wm != null && wm.isCrossWindowBlurEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static volatile Boolean cachedLiquidGlass = null;
    private static volatile Float cachedDialogTransparency = null;

    static void syncGlassCache(boolean liquidGlass, float transparency) {
        cachedLiquidGlass = liquidGlass;
        cachedDialogTransparency = Math.max(0f, Math.min(0.75f, transparency));
    }

    static void invalidateGlassCache() {
        cachedLiquidGlass = null;
        cachedDialogTransparency = null;
    }

    static boolean isLiquidGlassEnabled() {
        Boolean c = cachedLiquidGlass;
        if (c != null) return c;
        boolean val = true;
        try {
            JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
            JSONObject theme = cfg.optJSONObject("theme");
            if (theme != null && theme.has("liquid_glass")) {
                val = theme.optBoolean("liquid_glass", true);
            }
        } catch (Throwable ignored) {}
        cachedLiquidGlass = val;
        return val;
    }

    static float getDialogTransparency() {
        Float c = cachedDialogTransparency;
        if (c != null) return c;
        float val = 0.18f;
        try {
            JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
            JSONObject theme = cfg.optJSONObject("theme");
            if (theme != null) {
                double raw = theme.optDouble("dialog_transparency", 0.18);
                val = Math.max(0f, Math.min(0.75f, (float) raw));
            }
        } catch (Throwable ignored) {}
        cachedDialogTransparency = val;
        return val;
    }

    static int switchCheckedColor(Pal p) {
        boolean light = relativeLuminance(p.surface | 0xFF000000) > 0.5;
        if (light) {
            float[] hsv = new float[3];
            Color.colorToHSV(p.accentText | 0xFF000000, hsv);
            if (hsv[1] < 0.28f) {
                return 0xFF0284C7;
            }
        }
        return p.accentText;
    }

    static View createDragPill(Activity activity, Pal p) {
        View pill = new View(activity);
        GradientDrawable bg = new GradientDrawable();
        boolean light = relativeLuminance(p.surface | 0xFF000000) > 0.5;
        bg.setColor(light ? 0x330F172A : 0x44FFFFFF);
        bg.setCornerRadius(dp(activity, 2));
        pill.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(activity, 8);
        pill.setLayoutParams(lp);
        return pill;
    }

    static int sheetSurfaceColor(Activity act, int baseSurface, boolean isFloatingCard) {
        float t = getDialogTransparency();
        float opacity = 1.0f - t;
        if (isFloatingCard) {
            opacity = Math.min(1.0f, opacity + 0.03f);
        }
        int alpha = Math.max(64, Math.min(255, Math.round(opacity * 255f)));
        return (baseSurface & 0x00FFFFFF) | (alpha << 24);
    }

    static int elevatedSurfaceColor(int baseElevated) {
        float t = getDialogTransparency();
        float opacity = Math.min(1.0f, Math.max(0.28f, (1.0f - t) * 1.08f));
        int alpha = Math.max(72, Math.min(255, Math.round(opacity * 255f)));
        return (baseElevated & 0x00FFFFFF) | (alpha << 24);
    }

    static int glassStrokeColor(Activity act, Pal p) {
        if (isGlassBlurSupported(act)) {
            boolean light = relativeLuminance(p.surface | 0xFF000000) > 0.5;
            return light ? 0x22000000 : 0x2AFFFFFF;
        }
        return p.divider;
    }

    static void applySystemBarInsetsPadding(View v, int extraTopDp, int extraBotDp, int sideDp, Activity activity) {
        v.setOnApplyWindowInsetsListener((view, insets) -> {
            int topPad;
            int botPad;
            int leftPad = dp(activity, sideDp);
            int rightPad = dp(activity, sideDp);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                topPad = sys.top + dp(activity, extraTopDp);
                botPad = sys.bottom + dp(activity, extraBotDp);
                leftPad = sys.left + dp(activity, sideDp);
                rightPad = sys.right + dp(activity, sideDp);
            } else {
                topPad = getLegacySystemTopInset(insets) + dp(activity, extraTopDp);
                botPad = getLegacySystemBottomInset(insets) + dp(activity, extraBotDp);
            }
            view.setPadding(leftPad, topPad, rightPad, botPad);
            return insets;
        });
    }

    @SuppressWarnings("deprecation")
    static void configureDialogWindow(
            Activity activity,
            Dialog d,
            Window w,
            boolean lightSurface,
            boolean showSoftKeyboard,
            boolean isFloatingCard,
            Runnable onShowHideStatusApply) {
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);

        WindowManager.LayoutParams lp = w.getAttributes();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (isGlassBlurSupported(activity)) {
            float t = getDialogTransparency();
            boolean liquid = isLiquidGlassEnabled();
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            lp.setBlurBehindRadius(dp(activity, liquid ? (isFloatingCard ? 32 : 36) : (isFloatingCard ? 22 : 26)));
            lp.dimAmount = liquid
                    ? (isFloatingCard ? (0.10f + (1f - t) * 0.10f) : (0.12f + (1f - t) * 0.12f))
                    : (isFloatingCard ? (0.16f + (1f - t) * 0.14f) : (0.18f + (1f - t) * 0.16f));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            if (!isFloatingCard && liquid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    w.setBackgroundBlurRadius(dp(activity, 28));
                } catch (Throwable ignored) {}
            }
        }
        w.setAttributes(lp);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
        }
        int softInput = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        if (showSoftKeyboard) {
            softInput |= WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
        }
        w.setWindowAnimations(0);
        w.setSoftInputMode(softInput);
        d.setOnShowListener(dialog -> {
            if (onShowHideStatusApply != null) {
                onShowHideStatusApply.run();
                w.getDecorView().post(onShowHideStatusApply);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(lightSurface ? mask : 0, mask);
                }
            }
            if (dialog instanceof DismissibleDialog) {
                ((DismissibleDialog) dialog).playEnterAnimation();
            }
        });
    }

    static android.graphics.drawable.Drawable makeFloatingCardBg(Activity activity, Pal p) {
        if (isLiquidGlassEnabled()) {
            return LiquidGlassDrawable.forFloatingCard(activity, p);
        }
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(sheetSurfaceColor(activity, p.surface, true));
        cardBg.setCornerRadius(dp(activity, 22));
        cardBg.setStroke(dp(activity, 1), glassStrokeColor(activity, p));
        return cardBg;
    }

    static android.graphics.drawable.Drawable makeInnerCardBg(Activity activity, Pal p, float cornerDp) {
        if (isLiquidGlassEnabled()) {
            return LiquidGlassDrawable.forRecessedPill(activity, p, cornerDp);
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(elevatedSurfaceColor(p.elevated));
        bg.setCornerRadius(dp(activity, cornerDp));
        bg.setStroke(dp(activity, 1), p.divider);
        return bg;
    }

    static FrameLayout createBackdrop(Activity activity, int topExtraDp, int botExtraDp, int sideDp) {
        FrameLayout backdrop = new FrameLayout(activity);
        float t = getDialogTransparency();
        int dimAlpha = isGlassBlurSupported(activity)
                ? Math.round(0x24 + (1f - t) * 0x24)
                : Math.round(0x30 + (1f - t) * 0x36);
        backdrop.setBackgroundColor(Math.max(0x18, Math.min(0x70, dimAlpha)) << 24);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setPadding(dp(activity, sideDp), dp(activity, 42), dp(activity, sideDp), dp(activity, botExtraDp));
        applySystemBarInsetsPadding(backdrop, topExtraDp, botExtraDp, sideDp, activity);
        return backdrop;
    }

    static final class FloatingCardSheet {
        final Dialog dialog;
        final LinearLayout card;

        FloatingCardSheet(Dialog dialog, LinearLayout card) {
            this.dialog = dialog;
            this.card = card;
        }
    }

    static final class DismissibleDialog extends Dialog {
        private final float density;
        private final int screenHeightPx;
        private final int bottomEdgePx;
        private final int swipeUpThresholdPx;
        private final int swipeDownThresholdPx;
        private final int topHandleBandPx;
        private float downRawY;
        private float downRawX;
        private boolean startedAtBottomEdge;
        private boolean startedOnTopHandle;
        private boolean draggingTopHandle;
        private boolean isDismissing;
        private View animatedRoot;
        private Runnable onBackAction;
        private Runnable onHomeSwipeAction;
        private Object backInvokedCallback;

        DismissibleDialog(Activity activity, int themeResId) {
            super(activity, themeResId);
            this.density = activity.getResources().getDisplayMetrics().density;
            this.screenHeightPx = activity.getResources().getDisplayMetrics().heightPixels;
            this.bottomEdgePx = Math.round(44f * density);
            this.swipeUpThresholdPx = Math.round(36f * density);
            this.swipeDownThresholdPx = Math.round(56f * density);
            this.topHandleBandPx = Math.round(64f * density);
        }

        void setAnimatedRoot(View v) {
            this.animatedRoot = v;
        }

        void setOnBackAction(Runnable action) {
            this.onBackAction = action;
        }

        void setOnHomeSwipeAction(Runnable action) {
            this.onHomeSwipeAction = action;
        }

        private void handleDialogBack() {
            if (isDismissing) return;
            if (onBackAction != null) {
                onBackAction.run();
            } else {
                dismiss();
            }
        }

        @Override
        protected void onStart() {
            super.onStart();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    android.window.OnBackInvokedCallback cb = this::handleDialogBack;
                    backInvokedCallback = cb;
                    getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                } catch (Throwable ignored) {}
            }
        }

        @Override
        protected void onStop() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
                try {
                    getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                            (android.window.OnBackInvokedCallback) backInvokedCallback);
                } catch (Throwable ignored) {}
                backInvokedCallback = null;
            }
            super.onStop();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onBackPressed() {
            handleDialogBack();
        }

        void playEnterAnimation() {
            if (animatedRoot == null || isDismissing) return;
            boolean liquid = isLiquidGlassEnabled();
            animatedRoot.animate().cancel();
            animatedRoot.setAlpha(0f);
            animatedRoot.setTranslationY((liquid ? 28f : 34f) * density);
            animatedRoot.setScaleX(liquid ? 0.955f : 0.975f);
            animatedRoot.setScaleY(liquid ? 0.955f : 0.975f);
            animatedRoot.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(liquid ? 250 : 235)
                    .setInterpolator(ENTER_INTERP)
                    .withLayer()
                    .start();
        }

        void dismissImmediate() {
            isDismissing = true;
            if (animatedRoot != null) {
                animatedRoot.animate().cancel();
            }
            try {
                super.dismiss();
            } catch (Throwable ignored) {}
        }

        @Override
        public void dismiss() {
            if (isDismissing) return;
            if (animatedRoot == null || !isShowing()) {
                isDismissing = true;
                try {
                    super.dismiss();
                } catch (Throwable ignored) {}
                return;
            }
            isDismissing = true;
            animatedRoot.animate().cancel();
            animatedRoot.animate()
                    .alpha(0f)
                    .translationY(28f * density)
                    .scaleX(0.98f)
                    .scaleY(0.98f)
                    .setDuration(165)
                    .setInterpolator(EXIT_INTERP)
                    .withLayer()
                    .withEndAction(() -> {
                        try {
                            super.dismiss();
                        } catch (Throwable ignored) {}
                    })
                    .start();
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            super.onWindowFocusChanged(hasFocus);
            if (hasFocus) {
                boolean hideStatus = false;
                try {
                    JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
                    hideStatus = cfg.optBoolean("hide_status_bar", false);
                } catch (Throwable ignored) {}
                HomeActivity.applyStatusBarVisibility(getWindow(), hideStatus);
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (isDismissing) return true;
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                startedAtBottomEdge = downRawY >= (screenHeightPx - bottomEdgePx);
                startedOnTopHandle = false;
                draggingTopHandle = false;
                View handleTarget = animatedRoot != null ? animatedRoot : (getWindow() != null ? getWindow().getDecorView() : null);
                if (handleTarget != null) {
                    int[] loc = new int[2];
                    handleTarget.getLocationOnScreen(loc);
                    int localY = Math.round(downRawY) - loc[1];
                    int localX = Math.round(downRawX) - loc[0];
                    startedOnTopHandle = localX >= 0 && localX <= handleTarget.getWidth()
                            && localY >= 0 && localY <= topHandleBandPx;
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dy = ev.getRawY() - downRawY;
                float dx = Math.abs(ev.getRawX() - downRawX);
                if (startedAtBottomEdge && dy < -swipeUpThresholdPx && Math.abs(dy) > dx * 1.15f) {
                    startedAtBottomEdge = false;
                    if (onHomeSwipeAction != null) {
                        onHomeSwipeAction.run();
                    } else {
                        dismiss();
                    }
                    return true;
                }
                if (startedOnTopHandle && dy > 8f * density && dy > dx * 1.15f && animatedRoot != null) {
                    draggingTopHandle = true;
                    animatedRoot.setTranslationY(dy * 0.52f);
                    animatedRoot.setAlpha(1f - Math.min(0.32f, dy / (screenHeightPx * 0.55f)));
                }
                if (startedOnTopHandle && dy > swipeDownThresholdPx && Math.abs(dy) > dx * 1.25f) {
                    startedOnTopHandle = false;
                    draggingTopHandle = false;
                    dismiss();
                    return true;
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (draggingTopHandle && animatedRoot != null && !isDismissing) {
                    animatedRoot.animate()
                            .translationY(0f)
                            .alpha(1f)
                            .setDuration(200)
                            .setInterpolator(ENTER_INTERP)
                            .start();
                }
                startedAtBottomEdge = false;
                startedOnTopHandle = false;
                draggingTopHandle = false;
            }
            return super.dispatchTouchEvent(ev);
        }
    }
}
