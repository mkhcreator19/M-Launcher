package com.m.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Full-screen Smart Search & modular M Launcher sheets (Pop-Up Cards, Weather,
 * Calendar, Notification Summary, Usage Breaker, Settings) with automatic system locale (Vi/En).
 */
public final class SheetsController {
    public interface Host {
        void onStateMutated(boolean iconsChanged);
        void onSheetDismissed();
        void requestRuntimePermission(String perm, int reqCode);
        void requestPickUnderlayWallpaper();
        void refreshWeatherAsync(boolean force);
        void requestLaunchAppChecked(String pkg, String act, boolean bypassBreaker);
        JSONObject getCachedWeather();
        int getHardwareMaxRefreshRateHz();
    }

    private final Activity activity;
    private final AndroidBridge bridge;
    private final Host host;
    private Dialog activeDialog;
    private final java.util.ArrayDeque<Runnable> backStack = new java.util.ArrayDeque<>();
    private int lastSettingsScrollY = 0;
    private boolean isNavigatingSheets = false;

    private static final PathInterpolator ENTER_INTERP = new PathInterpolator(0.18f, 0.90f, 0.20f, 1.0f);
    private static final PathInterpolator EXIT_INTERP = new PathInterpolator(0.40f, 0.0f, 1.0f, 1.0f);

    private static final class DismissibleDialog extends Dialog {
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

        DismissibleDialog(Activity activity, int themeResId) {
            super(activity, themeResId);
            this.density = activity.getResources().getDisplayMetrics().density;
            this.screenHeightPx = activity.getResources().getDisplayMetrics().heightPixels;
            this.bottomEdgePx = Math.round(44f * density);
            this.swipeUpThresholdPx = Math.round(36f * density);
            this.swipeDownThresholdPx = Math.round(56f * density);
            this.topHandleBandPx = Math.round(96f * density);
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

        @Override
        public void onBackPressed() {
            if (isDismissing) return;
            if (onBackAction != null) {
                onBackAction.run();
            } else {
                dismiss();
            }
        }

        void playEnterAnimation() {
            if (animatedRoot == null || isDismissing) return;
            animatedRoot.animate().cancel();
            animatedRoot.setAlpha(0f);
            animatedRoot.setTranslationY(34f * density);
            animatedRoot.setScaleX(0.975f);
            animatedRoot.setScaleY(0.975f);
            animatedRoot.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(235)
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
                Window w = getWindow();
                if (w != null) {
                    View decor = w.getDecorView();
                    int[] loc = new int[2];
                    decor.getLocationOnScreen(loc);
                    int localY = Math.round(downRawY) - loc[1];
                    startedOnTopHandle = localY >= 0 && localY <= topHandleBandPx;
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

    public boolean dismissActiveSheet() {
        backStack.clear();
        if (activeDialog != null && activeDialog.isShowing()) {
            try {
                activeDialog.dismiss();
            } catch (Throwable ignored) {}
            activeDialog = null;
            return true;
        }
        activeDialog = null;
        return false;
    }

    private void navigateBack() {
        if (!backStack.isEmpty()) {
            isNavigatingSheets = true;
            try {
                Runnable parent = backStack.pop();
                parent.run();
            } finally {
                isNavigatingSheets = false;
            }
        } else {
            dismissActiveSheet();
        }
    }

    private void openSubSheet(Runnable parentReopen, Runnable openChild) {
        backStack.push(parentReopen);
        isNavigatingSheets = true;
        try {
            openChild.run();
        } finally {
            isNavigatingSheets = false;
        }
    }

    private Dialog trackDialog(Dialog d) {
        if (activeDialog != null && activeDialog.isShowing()) {
            try {
                if (activeDialog instanceof DismissibleDialog) {
                    ((DismissibleDialog) activeDialog).dismissImmediate();
                } else {
                    activeDialog.dismiss();
                }
            } catch (Throwable ignored) {}
        }
        activeDialog = null;
        if (d instanceof DismissibleDialog) {
            DismissibleDialog dd = (DismissibleDialog) d;
            dd.setOnBackAction(this::navigateBack);
            dd.setOnHomeSwipeAction(this::dismissActiveSheet);
        }
        d.setCanceledOnTouchOutside(true);
        d.setOnDismissListener(dialog -> {
            if (activeDialog == dialog) {
                activeDialog = null;
                if (!isNavigatingSheets) {
                    backStack.clear();
                }
            }
            host.onSheetDismissed();
        });
        activeDialog = d;
        return d;
    }

    private boolean isHideStatusBarEnabled() {
        return readConfig().optBoolean("hide_status_bar", false);
    }

    public void applyStatusBarVisibilityToActiveDialog(boolean hideStatus) {
        if (activeDialog != null && activeDialog.isShowing()) {
            HomeActivity.applyStatusBarVisibility(activeDialog.getWindow(), hideStatus);
        }
    }

    public SheetsController(Activity activity, AndroidBridge bridge, Host host) {
        this.activity = activity;
        this.bridge = bridge;
        this.host = host;
    }

    private static String tr(String en, String vi) {
        return I18n.t(en, vi);
    }

    private int dp(float v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    private static final class Pal {
        int surface = 0xF2161B24;
        int elevated = 0xFF202735;
        int text = 0xFFF8FAFC;
        int sub = 0xC8CBD5E1;
        int accent = 0xFF64B5F6;
        int accentText = 0xFF64B5F6;
        int accentOn = 0xFF0F172A;
        int divider = 0x26FFFFFF;
    }

    private static double relativeLuminance(int argb) {
        double r = ((argb >> 16) & 0xFF) / 255.0;
        double g = ((argb >> 8) & 0xFF) / 255.0;
        double b = (argb & 0xFF) / 255.0;
        r = r <= 0.03928 ? r / 12.92 : Math.pow((r + 0.055) / 1.055, 2.4);
        g = g <= 0.03928 ? g / 12.92 : Math.pow((g + 0.055) / 1.055, 2.4);
        b = b <= 0.03928 ? b / 12.92 : Math.pow((b + 0.055) / 1.055, 2.4);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double contrastRatio(int c1, int c2) {
        double l1 = relativeLuminance(c1);
        double l2 = relativeLuminance(c2);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static int blendRgb(int c1, int c2, float t) {
        int r = Math.round(((c1 >> 16) & 0xFF) * (1f - t) + ((c2 >> 16) & 0xFF) * t);
        int g = Math.round(((c1 >> 8) & 0xFF) * (1f - t) + ((c2 >> 8) & 0xFF) * t);
        int b = Math.round((c1 & 0xFF) * (1f - t) + (c2 & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int ensureContrast(int accent, int bgSurface) {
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

    private Pal palette() {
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

    private JSONObject readConfig() {
        try {
            return new JSONObject(NativeEngine.nativeGetConfigJson());
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    private void commitConfig(JSONObject cfg, boolean iconsChanged) {
        NativeEngine.nativeUpdateConfigJson(cfg.toString());
        NativeEngine.saveConfigToDisk(activity);
        host.onStateMutated(iconsChanged);
    }

    @SuppressWarnings("deprecation")
    private void configureDialogWindow(Dialog d, Window w, boolean lightSurface, boolean showSoftKeyboard) {
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
        }
        int softInput = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        if (showSoftKeyboard) {
            softInput |= WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
        }
        w.setWindowAnimations(0);
        w.setSoftInputMode(softInput);
        d.setOnShowListener(dialog -> {
            boolean hideStatus = isHideStatusBarEnabled();
            HomeActivity.applyStatusBarVisibility(w, hideStatus);
            w.getDecorView().post(() -> HomeActivity.applyStatusBarVisibility(w, isHideStatusBarEnabled()));
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.view.WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(lightSurface ? mask : 0, mask);
                }
            }
            if (dialog instanceof DismissibleDialog) {
                ((DismissibleDialog) dialog).playEnterAnimation();
            }
        });
    }

    private Dialog buildSheetDialog(View content, boolean topAligned) {
        Pal p = palette();
        DismissibleDialog d = new DismissibleDialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        d.setAnimatedRoot(content);
        final boolean lightSurface = relativeLuminance(p.surface | 0xFF000000) > 0.5;
        configureDialogWindow(d, d.getWindow(), lightSurface, false);
        return trackDialog(d);
    }

    private LinearLayout cardContainer(Pal p) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor((p.surface & 0x00FFFFFF) | 0xF4000000);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setPadding(dp(20), dp(44), dp(20), dp(20));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int topPad = dp(16);
            int botPad = dp(16);
            int leftPad = dp(20);
            int rightPad = dp(20);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout()
                                | android.view.WindowInsets.Type.ime());
                topPad = sys.top + dp(12);
                botPad = sys.bottom + dp(16);
                leftPad = sys.left + dp(20);
                rightPad = sys.right + dp(20);
            } else {
                topPad = insets.getSystemWindowInsetTop() + dp(12);
                botPad = insets.getSystemWindowInsetBottom() + dp(16);
            }
            v.setPadding(leftPad, topPad, rightPad, botPad);
            return insets;
        });
        return root;
    }

    private View wrapInMarginFrame(View inner) {
        return inner;
    }

    private ScrollView fullHeightScroll(LinearLayout inner) {
        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.setFillViewport(false);
        scroll.addView(inner);
        return scroll;
    }

    private static final class FloatingCardSheet {
        final Dialog dialog;
        final LinearLayout card;

        FloatingCardSheet(Dialog dialog, LinearLayout card) {
            this.dialog = dialog;
            this.card = card;
        }
    }

    private FloatingCardSheet createFloatingCard(Pal p) {
        FrameLayout backdrop = new FrameLayout(activity);
        backdrop.setBackgroundColor(0x66000000);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setPadding(dp(16), dp(42), dp(16), dp(16));
        backdrop.setOnApplyWindowInsetsListener((v, insets) -> {
            int topPad = dp(16);
            int botPad = dp(16);
            int leftPad = dp(16);
            int rightPad = dp(16);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout()
                                | android.view.WindowInsets.Type.ime());
                topPad = sys.top + dp(14);
                botPad = sys.bottom + dp(16);
                leftPad = sys.left + dp(16);
                rightPad = sys.right + dp(16);
            } else {
                topPad = insets.getSystemWindowInsetTop() + dp(14);
                botPad = insets.getSystemWindowInsetBottom() + dp(16);
            }
            v.setPadding(leftPad, topPad, rightPad, botPad);
            return insets;
        });

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor((p.surface & 0x00FFFFFF) | 0xF5000000);
        cardBg.setCornerRadius(dp(22));
        cardBg.setStroke(dp(1), p.divider);
        card.setBackground(cardBg);
        card.setElevation(dp(10));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setClickable(true);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        backdrop.addView(card, cardLp);

        DismissibleDialog dd = new DismissibleDialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        dd.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dd.setContentView(backdrop);
        dd.setAnimatedRoot(card);
        Dialog dlg = trackDialog(dd);
        backdrop.setOnClickListener(v -> dlg.dismiss());
        final boolean lightSurface = relativeLuminance(p.surface | 0xFF000000) > 0.5;
        configureDialogWindow(dlg, dlg.getWindow(), lightSurface, false);
        return new FloatingCardSheet(dlg, card);
    }

    private ScrollView cappedWrapScroll(LinearLayout inner, int reserveDp) {
        final int screenCap = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.68f);
        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                int maxH = screenCap;
                if (mode != MeasureSpec.UNSPECIFIED) {
                    maxH = Math.min(screenCap, Math.max(dp(120), MeasureSpec.getSize(heightMeasureSpec) - dp(reserveDp)));
                }
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
            }
        };
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setFillViewport(false);
        scroll.addView(inner);
        return scroll;
    }

    private static Typeface weightTypeface(int weight) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            return Typeface.create(Typeface.SANS_SERIF, weight, false);
        }
        return weight >= 650
                ? Typeface.create("sans-serif", Typeface.BOLD)
                : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    private View headerTitle(String text, Pal p) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(2), 0, dp(12));

        TextView backBtn = new TextView(activity);
        backBtn.setText("←");
        backBtn.setTextColor(p.text);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(4), dp(6), dp(14), dp(6));
        backBtn.setOnClickListener(v -> navigateBack());
        bar.addView(backBtn);

        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(p.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        tv.setTypeface(weightTypeface(800));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(tv);
        return bar;
    }

    private TextView sectionLabel(String text, Pal p) {
        TextView tv = new TextView(activity);
        tv.setText(text.toUpperCase(Locale.getDefault()));
        tv.setTextColor(p.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setLetterSpacing(0.04f);
        tv.setTypeface(weightTypeface(800));
        tv.setPadding(dp(8), dp(20), dp(8), dp(6));
        return tv;
    }

    private TextView pillButton(String label, int bgColor, int fgColor, View.OnClickListener onClick) {
        TextView btn = new TextView(activity);
        btn.setText(label);
        btn.setTextColor(fgColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(14));
        if (relativeLuminance(bgColor | 0xFF000000) > 0.85) {
            bg.setStroke(dp(1), 0x330F172A);
        }
        btn.setBackground(bg);
        btn.setOnClickListener(onClick);
        return btn;
    }

    private LinearLayout actionRow(String title, String subtitle, Pal p, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(8), dp(11), dp(8), dp(11));
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextColor(p.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTypeface(weightTypeface(600));
        row.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(activity);
            s.setText(subtitle);
            s.setTextColor(p.sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            row.addView(s);
        }
        row.setOnClickListener(onClick);
        return row;
    }

    private LinearLayout appItemRow(String pkg, String label, String sub, Pal p, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(9), dp(6), dp(9));
        ImageView iv = new ImageView(activity);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ilp.rightMargin = dp(12);
        iv.setLayoutParams(ilp);
        Bitmap bmp = bridge.getProcessedIcon(pkg);
        if (bmp != null) iv.setImageBitmap(bmp);
        row.addView(iv);

        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextColor(p.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        col.addView(tv);
        if (sub != null && !sub.isEmpty()) {
            TextView sv = new TextView(activity);
            sv.setText(sub);
            sv.setTextColor(p.sub);
            sv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            col.addView(sv);
        }
        row.addView(col);
        row.setOnClickListener(onClick);
        return row;
    }

    private LinearLayout toggleRow(String title, String subtitle, boolean checked, Pal p, ToggleListener listener) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(11), dp(8), dp(11));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextColor(p.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTypeface(weightTypeface(600));
        textCol.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(activity);
            s.setText(subtitle);
            s.setTextColor(p.sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            textCol.addView(s);
        }
        row.addView(textCol);

        Switch sw = new Switch(activity);
        sw.setChecked(checked);
        int[][] states = new int[][] {
                new int[] { android.R.attr.state_checked },
                new int[] {}
        };
        int trackOff = relativeLuminance(p.surface | 0xFF000000) > 0.5 ? 0x330F172A : 0x33FFFFFF;
        int thumbOff = relativeLuminance(p.surface | 0xFF000000) > 0.5 ? 0xFFCBD5E1 : 0xFF94A3B8;
        sw.setThumbTintList(new ColorStateList(states, new int[] { p.accentText, thumbOff }));
        sw.setTrackTintList(new ColorStateList(states, new int[] { (p.accentText & 0x00FFFFFF) | 0x66000000, trackOff }));
        sw.setOnCheckedChangeListener((btn, isChecked) -> listener.onChanged(isChecked));
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return row;
    }

    private interface ToggleListener {
        void onChanged(boolean checked);
    }

    // =========================================================================
    // 1. SMART SEARCH OVERLAY (Dynamic Auto-Expanding: Apps, Shortcuts, Contacts, Calc, Web)
    // =========================================================================
    public void showSmartSearch() {
        backStack.clear();
        Pal p = palette();
        FrameLayout backdrop = new FrameLayout(activity);
        backdrop.setBackgroundColor(0x66000000);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setPadding(dp(16), dp(42), dp(16), dp(12));
        backdrop.setOnApplyWindowInsetsListener((v, insets) -> {
            int topPad = dp(16);
            int botPad = dp(12);
            int leftPad = dp(16);
            int rightPad = dp(16);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout()
                                | android.view.WindowInsets.Type.ime());
                topPad = sys.top + dp(14);
                botPad = sys.bottom + dp(12);
                leftPad = sys.left + dp(16);
                rightPad = sys.right + dp(16);
            } else {
                topPad = insets.getSystemWindowInsetTop() + dp(14);
                botPad = insets.getSystemWindowInsetBottom() + dp(12);
            }
            v.setPadding(leftPad, topPad, rightPad, botPad);
            return insets;
        });

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor((p.surface & 0x00FFFFFF) | 0xF5000000);
        cardBg.setCornerRadius(dp(22));
        cardBg.setStroke(dp(1), p.divider);
        card.setBackground(cardBg);
        card.setElevation(dp(10));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setClickable(true);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        backdrop.addView(card, cardLp);

        DismissibleDialog dd = new DismissibleDialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        dd.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dd.setContentView(backdrop);
        dd.setAnimatedRoot(card);
        Dialog dlg = trackDialog(dd);
        backdrop.setOnClickListener(v -> dlg.dismiss());
        final boolean lightSurface = relativeLuminance(p.surface | 0xFF000000) > 0.5;
        configureDialogWindow(dlg, dlg.getWindow(), lightSurface, true);

        LinearLayout searchBar = new LinearLayout(activity);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(p.elevated);
        inBg.setCornerRadius(dp(16));
        inBg.setStroke(dp(1), p.divider);
        searchBar.setBackground(inBg);
        searchBar.setPadding(dp(4), dp(2), dp(4), dp(2));

        TextView backBtn = new TextView(activity);
        backBtn.setText("←");
        backBtn.setTextColor(p.text);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(12), dp(8), dp(10), dp(8));
        backBtn.setOnClickListener(v -> dlg.dismiss());
        searchBar.addView(backBtn);

        EditText input = new EditText(activity);
        input.setHint(tr("Search apps, contacts, 25*4, 10km to mi...", "Tìm ứng dụng, danh bạ, 25*4, 10km to mi..."));
        input.setHintTextColor(p.sub);
        input.setTextColor(p.text);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(null);
        input.setPadding(dp(6), dp(10), dp(6), dp(10));
        input.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchBar.addView(input);

        TextView clearBtn = new TextView(activity);
        clearBtn.setText("✕");
        clearBtn.setTextColor(p.sub);
        clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(v -> input.setText(""));
        searchBar.addView(clearBtn);

        card.addView(searchBar);

        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                if (mode != MeasureSpec.UNSPECIFIED) {
                    int maxH = Math.max(dp(120), MeasureSpec.getSize(heightMeasureSpec) - dp(92));
                    heightMeasureSpec = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        scroll.setLayoutParams(slp);
        scroll.setFillViewport(false);
        scroll.setVisibility(View.GONE);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(2), dp(2), dp(2), dp(4));
        scroll.addView(list);
        card.addView(scroll);

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            String raw = input.getText().toString();
            String q = raw.trim();
            clearBtn.setVisibility(raw.isEmpty() ? View.GONE : View.VISIBLE);

            if (card.isLaidOut()) {
                TransitionManager.beginDelayedTransition(
                        card, new ChangeBounds().setDuration(180).setInterpolator(ENTER_INTERP));
            }

            list.removeAllViews();
            if (q.isEmpty()) {
                scroll.setVisibility(View.GONE);
                return;
            }

            try {
                JSONArray arr = new JSONArray(NativeEngine.nativeSearchJson(q));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.getJSONObject(i);
                    String kind = item.optString("kind");
                    switch (kind) {
                        case "Calculator": {
                            String expr = item.optString("expression");
                            String res = item.optString("result");
                            LinearLayout box = new LinearLayout(activity);
                            box.setOrientation(LinearLayout.VERTICAL);
                            GradientDrawable bg = new GradientDrawable();
                            bg.setColor((p.accent & 0x00FFFFFF) | 0x33000000);
                            bg.setCornerRadius(dp(14));
                            box.setBackground(bg);
                            box.setPadding(dp(14), dp(12), dp(14), dp(12));
                            TextView tvRes = new TextView(activity);
                            tvRes.setText("= " + res);
                            tvRes.setTextColor(p.accentText);
                            tvRes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                            tvRes.setTypeface(Typeface.DEFAULT_BOLD);
                            TextView tvExpr = new TextView(activity);
                            tvExpr.setText(expr + "  ·  " + tr("Tap to copy", "Chạm để sao chép"));
                            tvExpr.setTextColor(p.sub);
                            tvExpr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                            box.addView(tvRes);
                            box.addView(tvExpr);
                            box.setOnClickListener(v -> {
                                ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("calc", res));
                                Toast.makeText(activity, tr("Copied: ", "Đã sao chép: ") + res, Toast.LENGTH_SHORT).show();
                            });
                            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                            blp.bottomMargin = dp(8);
                            list.addView(box, blp);
                            break;
                        }
                        case "App": {
                            String pkg = item.optString("package_name");
                            String act = item.optString("activity_name");
                            String lbl = item.optString("label");
                            boolean hidden = item.optBoolean("is_hidden");
                            LinearLayout row = appItemRow(pkg, lbl, hidden ? tr("Hidden app", "Ứng dụng đã ẩn") : null, p, v -> {
                                dd.dismissImmediate();
                                host.requestLaunchAppChecked(pkg, act, false);
                            });
                            row.setOnLongClickListener(v -> {
                                dd.dismissImmediate();
                                showAppPopup(pkg);
                                return true;
                            });
                            list.addView(row);
                            break;
                        }
                        case "Shortcut": {
                            String sid = item.optString("id");
                            String pkg = item.optString("package_name");
                            String lbl = item.optString("label");
                            list.addView(actionRow(lbl, tr("App shortcut · ", "Lối tắt · ") + pkg, p, v -> {
                                dd.dismissImmediate();
                                bridge.launchShortcut(pkg, sid);
                            }));
                            break;
                        }
                        case "Contact": {
                            String name = item.optString("name");
                            String phone = item.optString("phone");
                            list.addView(actionRow(name, phone + " · " + tr("Tap to call", "Chạm để gọi"), p, v -> {
                                dd.dismissImmediate();
                                bridge.dialContact(phone);
                            }));
                            break;
                        }
                        case "WebSearch": {
                            String engine = item.optString("engine_name");
                            String query = item.optString("query");
                            String url = item.optString("url");
                            String lbl = I18n.isVi()
                                    ? "⌕  Tìm \"" + query + "\" trên " + engine
                                    : "⌕  Search \"" + query + "\" on " + engine;
                            list.addView(actionRow(lbl, url, p, v -> {
                                dd.dismissImmediate();
                                bridge.openUrl(url);
                            }));
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {}
            scroll.setVisibility(list.getChildCount() > 0 ? View.VISIBLE : View.GONE);
            scroll.scrollTo(0, 0);
        };

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderRef[0].run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            String q = input.getText().toString().trim();
            if (q.isEmpty()) return false;
            try {
                JSONArray arr = new JSONArray(NativeEngine.nativeSearchJson(q));
                if (arr.length() > 0) {
                    JSONObject first = arr.getJSONObject(0);
                    String k = first.optString("kind");
                    if ("App".equals(k)) {
                        dd.dismissImmediate();
                        host.requestLaunchAppChecked(first.optString("package_name"), first.optString("activity_name"), false);
                        return true;
                    } else if ("WebSearch".equals(k)) {
                        dd.dismissImmediate();
                        bridge.openUrl(first.optString("url"));
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
            return false;
        });

        renderRef[0].run();
        dlg.show();
        input.requestFocus();
    }

    // =========================================================================
    // 2. APP POP-UP CARD (Swipe-Right / Long-Press on Any App)
    // =========================================================================
    public void showAppPopup(String pkg) {
        backStack.clear();
        showAppPopupInternal(pkg);
    }

    private void showAppPopupInternal(String pkg) {
        Pal p = palette();
        JSONObject cfg = readConfig();
        AndroidBridge.LoadedApp found = null;
        for (AndroidBridge.LoadedApp a : bridge.cachedApps) {
            if (a.packageName.equals(pkg)) {
                found = a;
                break;
            }
        }
        String customName = cfg.optJSONObject("renamed_apps") != null
                ? cfg.optJSONObject("renamed_apps").optString(pkg, "") : "";
        String displayName = !customName.isEmpty() ? customName : (found != null ? found.label : pkg);
        String activityName = found != null ? found.activityName : "";

        boolean isFav = jsonArrayContains(cfg.optJSONArray("favorites"), pkg);
        boolean isHidden = jsonArrayContains(cfg.optJSONArray("hidden_apps"), pkg);
        boolean isBatched = jsonArrayContains(cfg.optJSONArray("summary_batched_apps"), pkg);

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);

        LinearLayout headerBar = new LinearLayout(activity);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setPadding(0, dp(2), 0, dp(8));

        TextView backBtn = new TextView(activity);
        backBtn.setText("←");
        backBtn.setTextColor(p.text);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(4), dp(6), dp(10), dp(6));
        backBtn.setOnClickListener(v -> dlg.dismiss());
        headerBar.addView(backBtn);

        LinearLayout header = appItemRow(pkg, displayName, pkg, p, v -> {
            dlg.dismiss();
            host.requestLaunchAppChecked(pkg, activityName, false);
        });
        header.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerBar.addView(header);
        card.addView(headerBar);

        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        card.addView(scroll);

        try {
            JSONObject digest = new JSONObject(NativeEngine.nativeGetNotificationDigestJson());
            JSONObject inlineMap = digest.optJSONObject("inline_by_package");
            if (inlineMap != null && inlineMap.has(pkg)) {
                JSONObject prev = inlineMap.getJSONObject(pkg);
                body.addView(sectionLabel(tr("Active Notification", "Thông báo hiện có"), p));
                String key = prev.optString("primary_key");
                body.addView(actionRow(prev.optString("title"), prev.optString("summary_text"), p, v -> {
                    dlg.dismiss();
                    MLauncherNotificationListener.openNotification(key);
                }));
                LinearLayout nBtns = new LinearLayout(activity);
                nBtns.setOrientation(LinearLayout.HORIZONTAL);
                if (prev.optBoolean("can_reply")) {
                    nBtns.addView(pillButton(tr("Reply", "Trả lời"), p.accent, p.accentOn, v -> {
                        dlg.dismiss();
                        showDirectReplyDialog(key);
                    }));
                }
                TextView dismissBtn = pillButton(tr("Dismiss", "Bỏ qua"), p.elevated, p.text, v -> {
                    MLauncherNotificationListener.dismissNotification(key);
                    dlg.dismiss();
                });
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = dp(8);
                nBtns.addView(dismissBtn, dlp);
                body.addView(nBtns);
            }
        } catch (Throwable ignored) {}

        List<ShortcutInfo> shortcuts = bridge.getAppShortcuts(pkg);
        if (!shortcuts.isEmpty()) {
            body.addView(sectionLabel(tr("App Shortcuts", "Lối tắt ứng dụng"), p));
            int max = Math.min(4, shortcuts.size());
            for (int i = 0; i < max; i++) {
                ShortcutInfo si = shortcuts.get(i);
                CharSequence lbl = si.getShortLabel() != null ? si.getShortLabel() : si.getLongLabel();
                if (lbl == null) continue;
                body.addView(actionRow(lbl.toString(), null, p, v -> {
                    dlg.dismiss();
                    bridge.launchShortcut(pkg, si.getId());
                }));
            }
        }

        body.addView(sectionLabel(tr("Actions", "Thao tác"), p));
        body.addView(actionRow(
                isFav ? tr("Remove from Favorites", "Bỏ khỏi Yêu thích")
                        : tr("Add to Favorites", "Thêm vào Yêu thích"),
                null, p, v -> {
                    NativeEngine.nativeToggleFavorite(pkg);
                    NativeEngine.saveConfigToDisk(activity);
                    host.onStateMutated(false);
                    dlg.dismiss();
                }));
        body.addView(actionRow(
                tr("Rename App", "Đổi tên ứng dụng"),
                customName.isEmpty() ? tr("Set a custom label", "Đặt tên hiển thị tùy chỉnh")
                        : tr("Current: ", "Hiện tại: ") + customName, p, v ->
                        openSubSheet(() -> showAppPopupInternal(pkg), () -> showRenameDialog(pkg, displayName))));
        body.addView(actionRow(
                tr("Usage Breaker Timer", "Hẹn giờ Usage Breaker"),
                tr("Set mindful screen-time reminder for this app", "Đặt nhắc nhở thời gian dùng cho ứng dụng này"), p, v ->
                        openSubSheet(() -> showAppPopupInternal(pkg), () -> showUsageBreakerPicker(pkg, displayName))));
        body.addView(actionRow(
                isBatched ? tr("Remove from Notification Summary", "Gỡ khỏi Tóm tắt thông báo")
                        : tr("Batch in Notification Summary", "Gộp vào Tóm tắt thông báo"),
                tr("Quietly collect alerts in Notification Summary", "Gom thông báo gọn gàng để tránh làm phiền"), p, v -> {
                    NativeEngine.nativeToggleSummaryBatched(pkg);
                    NativeEngine.saveConfigToDisk(activity);
                    host.onStateMutated(false);
                    dlg.dismiss();
                }));
        body.addView(actionRow(
                isHidden ? tr("Unhide App", "Hiện lại ứng dụng")
                        : tr("Hide from App List", "Ẩn khỏi danh sách ứng dụng"),
                null, p, v -> {
                    NativeEngine.nativeToggleHidden(pkg);
                    NativeEngine.saveConfigToDisk(activity);
                    host.onStateMutated(false);
                    dlg.dismiss();
                }));
        body.addView(actionRow(tr("App Info", "Thông tin ứng dụng"), null, p, v -> {
            dlg.dismiss();
            bridge.openAppInfo(pkg);
        }));
        body.addView(actionRow(tr("Uninstall", "Gỡ cài đặt"), null, p, v -> {
            dlg.dismiss();
            bridge.requestUninstall(pkg);
        }));

        dlg.show();
    }

    // =========================================================================
    // 3. USAGE BREAKER MINDFUL PAUSE DIALOG
    // =========================================================================
    public void showUsageBreakerPrompt(String pkg, String appLabel, int usedMins, int limitMins, int launches) {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);

        card.addView(headerTitle(tr("Take a Mindful Moment", "Dừng lại một chút"), p));
        TextView msg = new TextView(activity);
        String bodyText = I18n.isVi()
                ? String.format(Locale.getDefault(),
                        "Bạn đã dùng %s được %d phút hôm nay (giới hạn: %d phút · %d lần mở).\nBạn có thực sự cần mở lúc này không?",
                        appLabel, usedMins, limitMins, launches)
                : String.format(Locale.getDefault(),
                        "You've used %s for %d min today (limit: %d min · %d opens).\nDo you really want to open it right now?",
                        appLabel, usedMins, limitMins, launches);
        msg.setText(bodyText);
        msg.setTextColor(p.sub);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        msg.setPadding(dp(4), 0, dp(4), dp(16));
        card.addView(msg);

        LinearLayout btns = new LinearLayout(activity);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.addView(pillButton(tr("Stay Focused", "Giữ tập trung"), p.accent, p.accentOn, v -> dlg.dismiss()));
        TextView cont = pillButton(tr("Continue 5 min", "Tiếp tục 5 phút"), p.elevated, p.text, v -> {
            dlg.dismiss();
            host.requestLaunchAppChecked(pkg, findAppActivity(pkg), true);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        btns.addView(cont, lp);
        card.addView(btns);
        dlg.show();
    }

    // =========================================================================
    // 5. CALENDAR AGENDA SHEET
    // =========================================================================
    public void showCalendarAgenda() {
        backStack.clear();
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Your Agenda", "Lịch trình của bạn"), p));

        boolean granted = activity.checkSelfPermission(Manifest.permission.READ_CALENDAR)
                == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            card.addView(actionRow(tr("Calendar access not granted", "Chưa cấp quyền Lịch"),
                    tr("Grant permission to show upcoming events on Home", "Cấp quyền để hiển thị sự kiện sắp tới trên màn hình chính"), p, null));
            LinearLayout permBtns = new LinearLayout(activity);
            permBtns.setOrientation(LinearLayout.HORIZONTAL);
            permBtns.setPadding(0, dp(8), 0, 0);
            permBtns.addView(pillButton(tr("Grant Calendar Access", "Cấp quyền đọc Lịch"), p.accent, p.accentOn, v -> {
                dlg.dismiss();
                host.requestRuntimePermission(Manifest.permission.READ_CALENDAR, 101);
            }));
            TextView openCalBtn = pillButton(tr("Open Calendar App", "Mở ứng dụng Lịch"), p.elevated, p.text, v -> {
                dlg.dismiss();
                bridge.openCalendarApp();
            });
            LinearLayout.LayoutParams ocp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ocp.leftMargin = dp(10);
            permBtns.addView(openCalBtn, ocp);
            card.addView(permBtns);
            dlg.show();
            return;
        }

        List<JSONObject> events = bridge.readCalendarEventsLocal();
        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        SimpleDateFormat fmt = new SimpleDateFormat("EEE, MMM d · HH:mm", Locale.getDefault());
        if (events.isEmpty()) {
            body.addView(actionRow(tr("No upcoming events", "Không có sự kiện sắp tới"),
                    tr("Your next 14 days look clear.", "14 ngày tới lịch của bạn đang trống."), p, null));
        } else {
            for (JSONObject ev : events) {
                String when = fmt.format(new Date(ev.optLong("start_ms")));
                String loc = ev.optString("location");
                String sub = loc.isEmpty() ? when : when + " · " + loc;
                body.addView(actionRow(ev.optString("title"), sub, p, null));
            }
        }
        scroll.addView(body);
        card.addView(scroll);

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, dp(10), 0, 0);
        footer.addView(pillButton(tr("+ New Event", "+ Thêm sự kiện"), p.accent, p.accentOn, v -> {
            dlg.dismiss();
            bridge.openCreateCalendarEvent();
        }));
        TextView openCalBtn = pillButton(tr("Open Calendar App", "Mở ứng dụng Lịch"), p.elevated, p.text, v -> {
            dlg.dismiss();
            bridge.openCalendarApp();
        });
        LinearLayout.LayoutParams ocp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ocp.leftMargin = dp(10);
        footer.addView(openCalBtn, ocp);
        card.addView(footer);
        dlg.show();
    }

    private void openNotificationOrLaunchApp(Dialog dlg, String key, String pkg) {
        if (dlg instanceof DismissibleDialog) {
            ((DismissibleDialog) dlg).dismissImmediate();
        } else if (dlg != null) {
            dlg.dismiss();
        }
        if (MLauncherNotificationListener.isWeatherNotification(key, pkg) && bridge.openWeatherApp()) {
            return;
        }
        String appAct = findAppActivity(pkg);
        boolean sent = key != null && !key.isEmpty() && MLauncherNotificationListener.openNotification(activity, key);
        if (!sent) {
            host.requestLaunchAppChecked(pkg, appAct, false);
            return;
        }
        // Safeguard fallback if Android 14+/OEM silently blocks the PendingIntent BAL start
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (decor != null) {
            decor.postDelayed(() -> {
                if (!activity.isFinishing() && activity.hasWindowFocus()) {
                    host.requestLaunchAppChecked(pkg, appAct, false);
                }
            }, 380);
        }
    }

    // =========================================================================
    // 7. NOTIFICATION SUMMARY & DIRECT REPLY
    // =========================================================================
    public void showNotificationSummary() {
        backStack.clear();
        showNotificationSummaryInternal();
    }

    private void showNotificationSummaryInternal() {
        Pal p = palette();
        FloatingCardSheet sheet = createFloatingCard(p);
        Dialog dlg = sheet.dialog;
        LinearLayout card = sheet.card;
        card.addView(headerTitle(tr("Notification Summary", "Tóm tắt thông báo"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);

        final List<String> keys = new ArrayList<>();
        try {
            JSONObject digest = new JSONObject(NativeEngine.nativeGetNotificationDigestJson());
            JSONArray batched = digest.optJSONArray("batched_items");
            if (batched == null || batched.length() == 0) {
                body.addView(actionRow(tr("All caught up", "Không còn thông báo tồn đọng"),
                        tr("Add apps to Notification Summary via swipe-right -> Batch in Summary.",
                                "Vuốt phải trên ứng dụng bất kỳ → Gộp vào Tóm tắt thông báo."), p, null));
            } else {
                for (int i = 0; i < batched.length(); i++) {
                    JSONObject n = batched.getJSONObject(i);
                    String key = n.optString("key");
                    String pkg = n.optString("package_name");
                    keys.add(key);
                    body.addView(appItemRow(pkg, n.optString("title"), n.optString("text"), p, v ->
                            openNotificationOrLaunchApp(dlg, key, pkg)));
                }
            }
        } catch (Throwable ignored) {}
        card.addView(cappedWrapScroll(body, 140));

        if (!keys.isEmpty()) {
            LinearLayout f = new LinearLayout(activity);
            f.setPadding(0, dp(10), 0, 0);
            f.addView(pillButton(tr("Clear All Summary", "Xóa tất cả tóm tắt"), p.accent, p.accentOn, v -> {
                for (String k : keys) MLauncherNotificationListener.dismissNotification(k);
                dlg.dismiss();
            }));
            card.addView(f);
        }
        dlg.show();
    }

    public void showNotificationDetail(String primaryKey, String pkg) {
        backStack.clear();
        showNotificationDetailInternal(primaryKey, pkg);
    }

    private void showNotificationDetailInternal(String primaryKey, String pkg) {
        Pal p = palette();
        String appLabel = findAppLabel(pkg);
        String appAct = findAppActivity(pkg);
        List<MLauncherNotificationListener.NotificationDetail> items =
                MLauncherNotificationListener.getNotificationsForPackage(pkg, primaryKey);
        final List<MLauncherNotificationListener.NotificationDetail> liveItems = new ArrayList<>(items);

        FloatingCardSheet sheet = createFloatingCard(p);
        Dialog dlg = sheet.dialog;
        LinearLayout card = sheet.card;

        LinearLayout headerBar = new LinearLayout(activity);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setPadding(0, dp(2), 0, dp(10));

        TextView backBtn = new TextView(activity);
        backBtn.setText("←");
        backBtn.setTextColor(p.text);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(4), dp(6), dp(10), dp(6));
        backBtn.setOnClickListener(v -> dlg.dismiss());
        headerBar.addView(backBtn);

        LinearLayout headerApp = new LinearLayout(activity);
        headerApp.setOrientation(LinearLayout.HORIZONTAL);
        headerApp.setGravity(Gravity.CENTER_VERTICAL);
        headerApp.setPadding(dp(4), dp(6), dp(4), dp(6));
        headerApp.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView headerIcon = new ImageView(activity);
        LinearLayout.LayoutParams hilp = new LinearLayout.LayoutParams(dp(34), dp(34));
        hilp.rightMargin = dp(12);
        headerIcon.setLayoutParams(hilp);
        Bitmap appBmp = bridge.getProcessedIcon(pkg);
        if (appBmp != null) headerIcon.setImageBitmap(appBmp);
        headerApp.addView(headerIcon);

        LinearLayout headerCol = new LinearLayout(activity);
        headerCol.setOrientation(LinearLayout.VERTICAL);
        TextView headerTitleTv = new TextView(activity);
        headerTitleTv.setText(appLabel);
        headerTitleTv.setTextColor(p.text);
        headerTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        headerTitleTv.setTypeface(weightTypeface(700));
        headerCol.addView(headerTitleTv);

        final TextView countSubTv = new TextView(activity);
        countSubTv.setTextColor(p.sub);
        countSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        headerCol.addView(countSubTv);
        headerApp.addView(headerCol);

        headerApp.setOnClickListener(v -> {
            if (dlg instanceof DismissibleDialog) {
                ((DismissibleDialog) dlg).dismissImmediate();
            } else {
                dlg.dismiss();
            }
            if (MLauncherNotificationListener.isWeatherNotification(primaryKey, pkg) && bridge.openWeatherApp()) {
                return;
            }
            host.requestLaunchAppChecked(pkg, appAct, false);
        });
        headerBar.addView(headerApp);
        card.addView(headerBar);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);

        final LinearLayout footer = new LinearLayout(activity);
        footer.setPadding(0, dp(10), 0, 0);
        footer.addView(pillButton(tr("Clear All", "Xoá tất cả"), p.elevated, 0xFFFF7A7A, v -> {
            for (MLauncherNotificationListener.NotificationDetail it : liveItems) {
                MLauncherNotificationListener.dismissNotification(it.key);
            }
            dlg.dismiss();
        }));

        final Runnable updateMeta = () -> {
            int n = liveItems.size();
            if (n <= 0) {
                countSubTv.setText(tr("Notifications", "Thông báo"));
            } else if (I18n.isVi()) {
                countSubTv.setText(n + " thông báo đang hoạt động");
            } else {
                countSubTv.setText(n + " active notification" + (n > 1 ? "s" : ""));
            }
            footer.setVisibility(n > 1 ? View.VISIBLE : View.GONE);
        };
        updateMeta.run();

        if (liveItems.isEmpty()) {
            body.addView(actionRow(
                    tr("No active notifications", "Không còn thông báo nào"),
                    tr("This notification has already been dismissed.", "Thông báo này đã được xoá."),
                    p, null));
        } else {
            SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm · dd/MM", Locale.getDefault());
            for (final MLauncherNotificationListener.NotificationDetail item : items) {
                final LinearLayout box = new LinearLayout(activity);
                box.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(p.elevated);
                bg.setCornerRadius(dp(14));
                bg.setStroke(dp(1), p.divider);
                box.setBackground(bg);
                box.setPadding(dp(14), dp(14), dp(14), dp(14));

                LinearLayout topRow = new LinearLayout(activity);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                TextView titleTv = new TextView(activity);
                titleTv.setText(item.title.isEmpty() ? appLabel : item.title);
                titleTv.setTextColor(p.text);
                titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                titleTv.setTypeface(weightTypeface(700));
                titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                topRow.addView(titleTv);

                if (item.postTimeMs > 0) {
                    TextView timeTv = new TextView(activity);
                    timeTv.setText(timeFmt.format(new Date(item.postTimeMs)));
                    timeTv.setTextColor(p.sub);
                    timeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    timeTv.setPadding(dp(8), 0, 0, 0);
                    topRow.addView(timeTv);
                }
                box.addView(topRow);

                if (!item.fullText.isEmpty()) {
                    TextView bodyTv = new TextView(activity);
                    bodyTv.setText(item.fullText);
                    bodyTv.setTextColor(p.text);
                    bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                    bodyTv.setLineSpacing(0f, 1.28f);
                    bodyTv.setTextIsSelectable(true);
                    bodyTv.setPadding(0, dp(8), 0, 0);
                    box.addView(bodyTv);
                }

                LinearLayout btnRow = new LinearLayout(activity);
                btnRow.setOrientation(LinearLayout.HORIZONTAL);
                btnRow.setPadding(0, dp(12), 0, 0);

                TextView openBtn = pillButton(tr("Open App", "Mở ứng dụng"), p.accent, p.accentOn, v ->
                        openNotificationOrLaunchApp(dlg, item.key, pkg));
                btnRow.addView(openBtn);

                if (item.canReply) {
                    TextView replyBtn = pillButton(tr("Reply", "Trả lời"), p.surface, p.accentText, v -> {
                        dlg.dismiss();
                        showDirectReplyDialog(item.key);
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.leftMargin = dp(8);
                    btnRow.addView(replyBtn, rlp);
                }

                TextView dismissBtn = pillButton(tr("Dismiss", "Xoá"), p.surface, 0xFFFF7A7A, v -> {
                    MLauncherNotificationListener.dismissNotification(item.key);
                    liveItems.remove(item);
                    if (liveItems.isEmpty()) {
                        dlg.dismiss();
                        return;
                    }
                    if (card.isLaidOut()) {
                        TransitionManager.beginDelayedTransition(
                                card, new ChangeBounds().setDuration(180).setInterpolator(ENTER_INTERP));
                    }
                    body.removeView(box);
                    updateMeta.run();
                });
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = dp(8);
                btnRow.addView(dismissBtn, dlp);

                box.addView(btnRow);

                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.bottomMargin = dp(10);
                body.addView(box, blp);
            }
        }

        card.addView(cappedWrapScroll(body, 165));
        card.addView(footer);
        dlg.show();
    }

    public void showDirectReplyDialog(String notificationKey) {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Quick Reply", "Trả lời nhanh"), p));
        EditText et = new EditText(activity);
        et.setHint(tr("Type reply...", "Nhập nội dung trả lời..."));
        et.setTextColor(p.text);
        et.setHintTextColor(p.sub);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(p.elevated);
        inBg.setCornerRadius(dp(12));
        et.setBackground(inBg);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.addView(et);
        LinearLayout f = new LinearLayout(activity);
        f.setPadding(0, dp(12), 0, 0);
        f.addView(pillButton(tr("Send Reply", "Gửi trả lời"), p.accent, p.accentOn, v -> {
            boolean ok = MLauncherNotificationListener.sendDirectReply(activity, notificationKey, et.getText().toString());
            Toast.makeText(activity, ok ? tr("Reply sent", "Đã gửi trả lời") : tr("Could not send reply", "Không thể gửi trả lời"), Toast.LENGTH_SHORT).show();
            dlg.dismiss();
        }));
        card.addView(f);
        dlg.show();
    }

    // =========================================================================
    // 8. FULL M LAUNCHER SETTINGS SHEET
    // =========================================================================
    public void showSettings() {
        backStack.clear();
        lastSettingsScrollY = 0;
        showSettingsInternal(false);
    }

    private void showSettingsInternal(boolean restoreScroll) {
        Pal p = palette();
        JSONObject cfg = readConfig();
        JSONObject theme = cfg.optJSONObject("theme");
        if (theme == null) theme = new JSONObject();
        final JSONObject themeObj = theme;

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("M Launcher Settings", "Cài đặt M Launcher"), p));

        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        card.addView(scroll);

        // --- APP ORGANIZATION ---
        body.addView(sectionLabel(tr("App Organization", "Sắp xếp ứng dụng"), p));
        body.addView(actionRow(tr("Edit Favorites", "Chỉnh sửa Yêu thích"),
                tr("Pin, unpin & reorder home screen apps", "Ghim, bỏ ghim ứng dụng trên màn hình chính"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), this::showEditFavoritesSheet);
                }));
        body.addView(actionRow(tr("Hidden Apps", "Ứng dụng đã ẩn"),
                tr("Manage apps hidden from your list", "Quản lý các ứng dụng ẩn khỏi danh sách"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), this::showHiddenAppsSheet);
                }));
        body.addView(toggleRow(tr("Suggest Often-Used Apps", "Gợi ý ứng dụng hay dùng"),
                tr("Surface frequent apps below favorites", "Hiển thị ứng dụng thường mở bên dưới Yêu thích"),
                cfg.optBoolean("suggest_often_used", true), p, checked -> {
                    try { cfg.put("suggest_often_used", checked); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));

        // --- WIDGETS ---
        body.addView(sectionLabel(tr("Home Widget", "Tiện ích màn hình chính"), p));
        body.addView(actionRow(tr("Clock Style", "Kiểu đồng hồ"),
                tr("Current: ", "Hiện tại: ") + I18n.optionLabel(cfg.optString("clock_style", "Classic")), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () ->
                            showChoiceSheet(tr("Clock Style", "Kiểu đồng hồ"),
                                    new String[]{"Classic", "MinimalLight", "BoldModern", "AnalogDot", "Hidden"}, choice -> {
                                        try { cfg.put("clock_style", choice); commitConfig(cfg, false); } catch (Throwable ignored) {}
                                    }));
                }));
        body.addView(toggleRow(tr("24-Hour Clock", "Định dạng 24 giờ"), null, cfg.optBoolean("use_24h_clock", true), p, c -> {
            try { cfg.put("use_24h_clock", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
        }));
        body.addView(toggleRow(tr("Show Date & Calendar Preview", "Hiện Ngày & Xem trước Lịch"),
                tr("Tap date for Agenda", "Chạm vào ngày để mở Lịch trình"),
                cfg.optBoolean("show_calendar_preview", true), p, c -> {
                    try { cfg.put("show_calendar_preview", c); cfg.put("show_date", true); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Show Battery Percentage", "Hiện phần trăm Pin"), null, cfg.optBoolean("show_battery", true), p, c -> {
            try { cfg.put("show_battery", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
        }));
        body.addView(toggleRow(tr("Show Weather", "Hiện Thời tiết"),
                tr("Show current temperature · Tap to open Weather app", "Hiển thị nhiệt độ hiện tại · Chạm để mở ứng dụng Thời tiết"),
                cfg.optBoolean("show_weather", true), p, c -> {
                    try { cfg.put("show_weather", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Integrated Media Player", "Trình phát nhạc tích hợp"),
                tr("Show music controls on Home when playing", "Hiện điều khiển nhạc trên màn hình chính khi phát"),
                cfg.optBoolean("show_media_player", true), p, c -> {
                    try { cfg.put("show_media_player", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));

        // --- LOOK & THEMES ---
        body.addView(sectionLabel(tr("Look & Themes", "Giao diện & Chủ đề"), p));
        int curAppColor = (int) themeObj.optLong("app_name_color", 0L);
        String curAppColorLabel = describeAppNameColor(curAppColor);
        body.addView(actionRow(tr("Interface & Text Color", "Màu chữ & Giao diện"),
                tr("Current: ", "Hiện tại: ") + curAppColorLabel + tr(" · Synced everywhere", " · Đồng bộ toàn bộ"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> showAppNameColorPicker(cfg, themeObj));
                }));
        body.addView(actionRow(tr("Ready-Made Themes", "Chủ đề dựng sẵn"),
                tr("Current: ", "Hiện tại: ") + I18n.optionLabel(themeObj.optString("preset", "AutoWallpaper")), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () ->
                            showChoiceSheet(tr("Ready-Made Themes", "Chủ đề dựng sẵn"), new String[]{
                                    "AutoWallpaper", "MLauncherPure", "PitchBlackOled", "NordFrost", "SakuraPastel", "ForestCalm", "AmberSunset"
                            }, choice -> {
                                try {
                                    themeObj.put("preset", choice);
                                    cfg.put("theme", themeObj);
                                    commitConfig(cfg, false);
                                } catch (Throwable ignored) {}
                            }));
                }));
        String curPackPkg = themeObj.optString("icon_pack_package", "");
        if ("null".equals(curPackPkg)) curPackPkg = "";
        body.addView(actionRow(tr("Icon Pack (Play Store)", "Gói biểu tượng (CH Play)"),
                tr("Current: ", "Hiện tại: ") + bridge.getIconPackLabel(curPackPkg), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> showIconPackPicker(cfg, themeObj));
                }));
        int curIconColor = (int) themeObj.optLong("icon_color", 0L);
        body.addView(actionRow(tr("Icon Color", "Màu biểu tượng"),
                tr("Current: ", "Hiện tại: ") + describeIconColor(curIconColor) + " · M Linear Gradient", p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> showIconColorPicker(cfg, themeObj));
                }));
        String curShape = themeObj.optString("icon_shape", "System");
        body.addView(actionRow(tr("Icon Shape", "Hình dạng biểu tượng"),
                tr("Current: ", "Hiện tại: ") + I18n.optionLabel(curShape), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> showIconShapePicker(cfg, themeObj));
                }));
        body.addView(actionRow(tr("Sync System Icons", "Đồng bộ biểu tượng hệ thống"),
                bridge.getSystemIconSyncSummary() + tr(" · Tap to refresh", " · Chạm để làm mới"), p, v -> {
                    bridge.invalidateIconCache();
                    bridge.syncSystemIconSettingsIfChanged();
                    host.onStateMutated(true);
                    Toast.makeText(activity,
                            tr("Synced icons from system", "Đã đồng bộ lại biểu tượng mặc định của máy"),
                            Toast.LENGTH_SHORT).show();
                    dlg.dismiss();
                }));

        body.addView(sliderRow(tr("App Icon Size", "Cỡ biểu tượng"), (int) (themeObj.optDouble("icon_scale", 1.0) * 100), 75, 135, p, val -> {
            try {
                themeObj.put("icon_scale", val / 100.0);
                cfg.put("theme", themeObj);
                commitConfig(cfg, false);
            } catch (Throwable ignored) {}
        }));
        body.addView(sliderRow(tr("Font Scale (%)", "Cỡ chữ (%)"), (int) (themeObj.optDouble("font_scale", 1.0) * 100), 80, 120, p, val -> {
            try {
                themeObj.put("font_scale", val / 100.0);
                cfg.put("theme", themeObj);
                commitConfig(cfg, false);
            } catch (Throwable ignored) {}
        }));
        boolean hasUnderlay = bridge.hasUnderlayWallpaper();
        body.addView(actionRow(
                tr("Anti-Black Wallpaper (Vivo / OriginOS)", "Ảnh nền chống chớp đen (Vivo / OriginOS)"),
                hasUnderlay
                        ? tr("Active · 0ms instant wallpaper on unlock · Tap to change or disable",
                                "Đang bật · Hiện nền 0ms khi mở khoá · Chạm để đổi hoặc tắt")
                        : tr("Off (System wallpaper) · Pick image to prevent black flash on unlock",
                                "Đang tắt (Nền hệ thống) · Chọn ảnh để hết chớp đen khi mở khoá"),
                p, v -> {
                    if (!bridge.hasUnderlayWallpaper()) {
                        dlg.dismiss();
                        host.requestPickUnderlayWallpaper();
                    } else {
                        lastSettingsScrollY = scroll.getScrollY();
                        openSubSheet(() -> showSettingsInternal(true), this::showUnderlayWallpaperOptions);
                    }
                }));
        body.addView(sliderRow(tr("Dim Wallpaper (%)", "Làm tối hình nền (%)"), (int) (themeObj.optDouble("wallpaper_dim_alpha", 0.36) * 100), 0, 80, p, val -> {
            try {
                themeObj.put("wallpaper_dim_alpha", val / 100.0);
                cfg.put("theme", themeObj);
                commitConfig(cfg, false);
            } catch (Throwable ignored) {}
        }));

        body.addView(toggleRow(tr("Hide Favorite App Labels", "Ẩn tên ứng dụng Yêu thích"),
                tr("Ultra-minimal icon-only favorites", "Chỉ hiện biểu tượng tối giản"),
                cfg.optBoolean("hide_favorites_labels", false), p, c -> {
                    try { cfg.put("hide_favorites_labels", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Hide Status Bar", "Ẩn thanh trạng thái"),
                tr("Immersive clean top edge", "Mở rộng không gian cạnh trên"),
                cfg.optBoolean("hide_status_bar", false), p, c -> {
                    try { cfg.put("hide_status_bar", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));

        // --- WAVE ALPHABET & LAYOUT ---
        body.addView(sectionLabel(tr("Wave Alphabet & Layout", "Thanh chữ cái & Bố cục"), p));
        body.addView(toggleRow(tr("Sort App List by Usage", "Sắp xếp theo tần suất dùng"),
                tr("Prioritize most-used apps within each letter", "Ưu tiên ứng dụng mở nhiều lên đầu mỗi chữ cái"),
                cfg.optBoolean("smart_sort_by_usage", true), p, c -> {
                    try { cfg.put("smart_sort_by_usage", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Left-Handed Wave Alphabet", "Thanh chữ cái bên trái"),
                tr("Move alphabet scrollbar to left edge", "Chuyển thanh chữ cái sang cạnh trái cho tay trái"),
                cfg.optBoolean("left_handed_alphabet", false), p, c -> {
                    try { cfg.put("left_handed_alphabet", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Hide Wave Alphabet on Home", "Ẩn thanh chữ cái ở màn hình chính"),
                tr("Still interactive & visible in All Apps", "Vẫn vuốt được và hiện đầy đủ trong danh sách ứng dụng"),
                cfg.optBoolean("hide_alphabet_on_home", false), p, c -> {
                    try { cfg.put("hide_alphabet_on_home", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Two-Column Layout (Large Screens)", "Bố cục 2 cột (Màn hình lớn)"),
                tr("Dual columns on tablets & landscape", "Hiển thị 2 cột khi xoay ngang hoặc máy tính bảng"),
                cfg.optBoolean("two_column_large_screen", false), p, c -> {
                    try { cfg.put("two_column_large_screen", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Allow Home Screen Rotation", "Cho phép xoay màn hình chính"), null,
                cfg.optBoolean("allow_rotation", false), p, c -> {
                    try { cfg.put("allow_rotation", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(toggleRow(tr("Haptic Feedback", "Phản hồi rung"),
                tr("Crisp ticks when scrubbing Wave Alphabet", "Rung nhẹ khi lướt thanh chữ cái"),
                cfg.optBoolean("haptic_feedback", true), p, c -> {
                    try { cfg.put("haptic_feedback", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        int curHz = cfg.optInt("max_refresh_rate_hz", 144);
        int hwMaxHz = host.getHardwareMaxRefreshRateHz();
        String hzLabel = describeRefreshRate(curHz, hwMaxHz);
        body.addView(actionRow(tr("Display Refresh Rate", "Tần số quét màn hình"),
                hzLabel, p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> showRefreshRatePicker(cfg));
                }));

        // --- NOTIFICATIONS & DIGITAL WELLBEING ---
        body.addView(sectionLabel(tr("Notifications & Digital Wellbeing", "Thông báo & Sức khỏe số"), p));
        body.addView(actionRow(tr("Notification Access", "Quyền đọc thông báo"),
                MLauncherNotificationListener.isConnected()
                        ? tr("Connected · Inline notifications & Media active", "Đã bật · Thông báo trực tiếp & Điều khiển nhạc hoạt động")
                        : tr("Tap to enable Notification Access", "Chạm để cấp quyền đọc thông báo"),
                p, v -> bridge.openNotificationAccessSettings()));
        body.addView(toggleRow(tr("Inline Notifications", "Thông báo trực tiếp"),
                tr("Read & reply directly under favorites", "Đọc và trả lời ngay dưới ứng dụng Yêu thích"),
                cfg.optBoolean("inline_notifications_enabled", true), p, c -> {
                    try { cfg.put("inline_notifications_enabled", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(actionRow(tr("Open Notification Summary", "Mở Tóm tắt thông báo"),
                tr("Review quietly batched alerts", "Xem lại các thông báo đã gom gọn"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), this::showNotificationSummaryInternal);
                }));
        body.addView(actionRow(tr("Usage Access Permission", "Quyền truy cập sử dụng"),
                tr("Enable for accurate Usage Breaker & Recap", "Cấp quyền để Usage Breaker & Thống kê chính xác"),
                p, v -> bridge.openUsageAccessSettings()));
        body.addView(actionRow(tr("Usage Recap", "Thống kê sử dụng"),
                tr("View today's screen time & most-launched apps", "Xem thời lượng dùng và ứng dụng mở nhiều hôm nay"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), this::showUsageRecapSheet);
                }));

        // --- GESTURES, SEARCH & BUTTON ---
        body.addView(sectionLabel(tr("Gestures, Search & Action Button", "Cử chỉ, Tìm kiếm & Nút thao tác"), p));
        body.addView(toggleRow(tr("Double-Tap Quick Lock", "Chạm đúp để khóa màn hình"),
                MLauncherAccessibilityService.isConnected()
                        ? tr("Accessibility active · Double-tap alphabet/blank area", "Đã bật Trợ năng · Chạm đúp thanh chữ cái/vùng trống")
                        : tr("Enable Accessibility Service below", "Hãy bật dịch vụ Trợ năng ở mục bên dưới"),
                cfg.optBoolean("double_tap_quick_lock", true), p, c -> {
                    try { cfg.put("double_tap_quick_lock", c); commitConfig(cfg, false); } catch (Throwable ignored) {}
                }));
        body.addView(actionRow(tr("Enable Quick Lock Accessibility Service", "Bật dịch vụ Trợ năng khóa nhanh"),
                MLauncherAccessibilityService.isConnected() ? tr("Enabled", "Đã bật") : tr("Tap to open Accessibility Settings", "Chạm để mở cài đặt Trợ năng"),
                p, v -> bridge.openAccessibilitySettings()));
        String curSwipeUp = cfg.optString("swipe_up_action",
                cfg.optBoolean("swipe_up_search", true) ? "SmartSearch" : "None");
        body.addView(actionRow(tr("Swipe Up Action", "Thao tác vuốt lên"),
                tr("Current: ", "Hiện tại: ") + I18n.optionLabel(curSwipeUp), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () ->
                            showChoiceSheet(tr("Swipe Up Action", "Thao tác vuốt lên"),
                                    new String[]{"SmartSearch", "AllApps", "NotificationShade", "Settings", "QuickLock", "None"},
                                    choice -> {
                                        try {
                                            cfg.put("swipe_up_action", choice);
                                            cfg.put("swipe_up_search", !"None".equals(choice));
                                            commitConfig(cfg, false);
                                        } catch (Throwable ignored) {}
                                    }));
                }));
        body.addView(actionRow(tr("Swipe Down Action", "Thao tác vuốt xuống"),
                tr("Current: ", "Hiện tại: ") + I18n.optionLabel(cfg.optString("swipe_down_action", "NotificationShade"))
                        + tr(" · Lower half of screen", " · Nửa màn hình dưới"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () ->
                            showChoiceSheet(tr("Swipe Down Action", "Thao tác vuốt xuống"),
                                    new String[]{"NotificationShade", "SmartSearch", "None"}, choice -> {
                                        try { cfg.put("swipe_down_action", choice); commitConfig(cfg, false); } catch (Throwable ignored) {}
                                    }));
                }));
        body.addView(actionRow(tr("Default Web Search Engine", "Công cụ tìm kiếm web"),
                tr("Current: ", "Hiện tại: ") + cfg.optString("search_engine", "Google"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () ->
                            showChoiceSheet(tr("Search Engine", "Công cụ tìm kiếm"),
                                    new String[]{"Google", "DuckDuckGo", "Bing", "Brave", "Perplexity", "Kagi", "Startpage"}, choice -> {
                                        try { cfg.put("search_engine", choice); commitConfig(cfg, false); } catch (Throwable ignored) {}
                                    }));
                }));
        body.addView(actionRow(tr("Floating Action Button", "Nút thao tác nổi"),
                tr("Configure bottom-right floating button", "Tùy chỉnh nút tròn ở góc dưới phải"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () ->
                            showChoiceSheet(tr("Floating Action Button", "Nút thao tác nổi"),
                                    new String[]{"SmartSearch", "CalendarAgenda", "NotificationSummary", "Hidden"}, choice -> {
                                        try { cfg.put("action_button", choice); commitConfig(cfg, false); } catch (Throwable ignored) {}
                                    }));
                }));
        body.addView(actionRow(tr("Grant Contacts Access", "Cấp quyền Danh bạ"),
                tr("Search contacts directly in Smart Search", "Tìm kiếm danh bạ ngay trong ô tìm kiếm"), p, v ->
                        host.requestRuntimePermission(Manifest.permission.READ_CONTACTS, 102)));

        // --- SYSTEM & BACKUP ---
        body.addView(sectionLabel(tr("System & Backup", "Hệ thống & Sao lưu"), p));
        body.addView(actionRow(tr("Set as Default Home Launcher", "Đặt làm Trình khởi chạy mặc định"),
                tr("Choose M Launcher in Android Default Apps", "Chọn M Launcher trong Ứng dụng mặc định của Android"), p, v ->
                        bridge.openDefaultLauncherSettings()));
        body.addView(actionRow(tr("Backup & Restore Setup", "Sao lưu & Khôi phục"),
                tr("Export or import full JSON backup", "Xuất hoặc nhập bản sao lưu cấu hình JSON"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), this::showBackupRestoreSheet);
                }));

        String verLabel = "M Launcher";
        try {
            android.content.pm.PackageInfo pi = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            long vCode = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P
                    ? pi.getLongVersionCode()
                    : pi.versionCode;
            verLabel = "M Launcher v" + pi.versionName + " (Build " + vCode + ")";
        } catch (Throwable ignored) {}
        body.addView(actionRow(tr("Version", "Phiên bản"), verLabel, p, null));

        if (restoreScroll && lastSettingsScrollY > 0) {
            final int targetY = lastSettingsScrollY;
            scroll.post(() -> scroll.scrollTo(0, targetY));
        }

        dlg.show();
    }

    private void showIconPackPicker(JSONObject cfg, JSONObject themeObj) {
        Pal p = palette();
        String curPackPkg = themeObj.optString("icon_pack_package", "");
        if ("null".equals(curPackPkg)) curPackPkg = "";

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Icon Pack", "Gói biểu tượng"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(sectionLabel(tr("Default", "Mặc định"), p));
        boolean isSysDefault = curPackPkg.isEmpty();
        LinearLayout defRow = actionRow(
                tr("System Default", "Mặc định hệ thống") + (isSysDefault ? "  ✓" : ""),
                tr("Use your device's built-in app icons", "Dùng biểu tượng mặc định của máy"),
                p, v -> {
                    try {
                        themeObj.put("icon_pack_package", JSONObject.NULL);
                        cfg.put("theme", themeObj);
                        commitConfig(cfg, true);
                    } catch (Throwable ignored) {}
                    dlg.dismiss();
                });
        if (isSysDefault && defRow.getChildCount() > 0 && defRow.getChildAt(0) instanceof TextView) {
            TextView t = (TextView) defRow.getChildAt(0);
            t.setTextColor(p.accentText);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }
        body.addView(defRow);

        // Built-in procedural vector icon pack
        body.addView(sectionLabel(tr("Built-in", "Tích hợp sẵn"), p));
        boolean isLinearGrad = AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK.equals(curPackPkg);
        LinearLayout lgRow = new LinearLayout(activity);
        lgRow.setOrientation(LinearLayout.HORIZONTAL);
        lgRow.setGravity(Gravity.CENTER_VERTICAL);
        lgRow.setPadding(dp(6), dp(10), dp(6), dp(10));

        ImageView lgIcon = new ImageView(activity);
        LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lglp.rightMargin = dp(12);
        lgIcon.setLayoutParams(lglp);
        lgIcon.setImageBitmap(LinearGradientIconRenderer.renderPreviewIcon(dp(34)));
        lgRow.addView(lgIcon);

        LinearLayout lgCol = new LinearLayout(activity);
        lgCol.setOrientation(LinearLayout.VERTICAL);
        lgCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView lgTitle = new TextView(activity);
        lgTitle.setText("M Linear Gradient" + (isLinearGrad ? "  ✓" : ""));
        lgTitle.setTextColor(isLinearGrad ? p.accentText : p.text);
        lgTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        if (isLinearGrad) lgTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        lgCol.addView(lgTitle);
        TextView lgSub = new TextView(activity);
        lgSub.setText(tr(
                "Minimalist vector outline icons — dynamic colors from original app icons",
                "Biểu tượng vector nét mảnh — tự trích xuất dải màu từ icon gốc của ứng dụng"));
        lgSub.setTextColor(p.sub);
        lgSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lgCol.addView(lgSub);
        lgRow.addView(lgCol);

        lgRow.setOnClickListener(v -> {
            try {
                themeObj.put("icon_pack_package", AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK);
                cfg.put("theme", themeObj);
                commitConfig(cfg, true);
            } catch (Throwable ignored) {}
            dlg.dismiss();
        });
        body.addView(lgRow);

        body.addView(sectionLabel(tr("Installed Play Store Packs", "Gói đã cài từ CH Play"), p));
        List<AndroidBridge.InstalledIconPack> packs = bridge.listInstalledIconPacks();
        if (packs.isEmpty()) {
            body.addView(actionRow(
                    tr("No Icon Packs installed yet", "Chưa có gói biểu tượng nào được cài"),
                    tr("Install any standard Android Icon Pack from Google Play (e.g. Delta, Whicons, LineX, Pixel Icon Pack) then return here to apply it.",
                            "Hãy cài gói biểu tượng chuẩn Android từ CH Play (vd: Delta, Whicons, LineX, Pixel Icon Pack) rồi quay lại đây để áp dụng."),
                    p, null));
        } else {
            for (AndroidBridge.InstalledIconPack pack : packs) {
                boolean selected = pack.packageName.equals(curPackPkg);
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(6), dp(10), dp(6), dp(10));

                ImageView iv = new ImageView(activity);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
                ilp.rightMargin = dp(12);
                iv.setLayoutParams(ilp);
                if (pack.icon != null) iv.setImageDrawable(pack.icon);
                row.addView(iv);

                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView tv = new TextView(activity);
                tv.setText(pack.label + (selected ? "  ✓" : ""));
                tv.setTextColor(selected ? p.accentText : p.text);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                if (selected) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                col.addView(tv);
                TextView sv = new TextView(activity);
                sv.setText(pack.packageName);
                sv.setTextColor(p.sub);
                sv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                col.addView(sv);
                row.addView(col);

                final String pickedPkg = pack.packageName;
                row.setOnClickListener(v -> {
                    try {
                        themeObj.put("icon_pack_package", pickedPkg);
                        cfg.put("theme", themeObj);
                        commitConfig(cfg, true);
                    } catch (Throwable ignored) {}
                    dlg.dismiss();
                });
                body.addView(row);
            }
        }

        card.addView(fullHeightScroll(body));

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, dp(12), 0, 0);
        footer.addView(pillButton(
                tr("Browse Icon Packs on Play Store", "Tìm gói biểu tượng trên CH Play"),
                p.accent, p.accentOn, v -> {
                    dlg.dismiss();
                    bridge.openPlayStoreIconPackSearch();
                }));
        card.addView(footer);
        dlg.show();
    }

    private static final class ShapePreviewView extends View {
        private final String shapeName;
        private final int fillColor;
        private final int strokeColor;
        private final float strokeWidthPx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ShapePreviewView(Context ctx, String shapeName, int fillColor, int strokeColor, float strokeWidthPx) {
            super(ctx);
            this.shapeName = shapeName;
            this.fillColor = fillColor;
            this.strokeColor = strokeColor;
            this.strokeWidthPx = strokeWidthPx;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0f) return;
            Path path = AndroidBridge.buildIconShapePath(shapeName, size);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fillColor);
            canvas.drawPath(path, paint);
            if (strokeColor != 0 && strokeWidthPx > 0f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokeWidthPx);
                paint.setColor(strokeColor);
                canvas.drawPath(path, paint);
            }
        }
    }

    private void showIconShapePicker(JSONObject cfg, JSONObject themeObj) {
        Pal p = palette();
        String current = themeObj.optString("icon_shape", "System");
        String[] shapes = new String[] {
                "System", "Circle", "Square", "RoundedSquare", "Squircle", "Teardrop", "Hexagon"
        };
        String[] subs = new String[] {
                tr("Keep device's native icon mask", "Giữ nguyên khung biểu tượng gốc của máy"),
                tr("Smooth full circle icons", "Biểu tượng hình tròn gọn gàng"),
                tr("Crisp flat square edges", "Biểu tượng vuông sắc nét"),
                tr("Modern soft rounded corners", "Biểu tượng vuông bo góc hiện đại"),
                tr("Continuous superellipse curve", "Đường cong siêu elip mượt mà"),
                tr("Rounded top-left/right, subtle corner", "Bo tròn kết hợp góc nhọn tinh tế"),
                tr("Geometric 6-sided honeycomb shape", "Biểu tượng lục giác 6 cạnh cá tính")
        };

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Icon Shape", "Hình dạng biểu tượng"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < shapes.length; i++) {
            final String picked = shapes[i];
            boolean selected = picked.equals(current);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(12), dp(8), dp(12));

            int previewFill = selected ? p.accentText : p.elevated;
            int previewStroke = selected ? p.accentText : (picked.equals("System") ? p.sub : p.divider);
            float sw = selected ? dp(1.5f) : dp(1.2f);
            ShapePreviewView preview = new ShapePreviewView(activity, picked, previewFill, previewStroke, sw);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(30), dp(30));
            plp.rightMargin = dp(14);
            row.addView(preview, plp);

            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tv = new TextView(activity);
            tv.setText(I18n.optionLabel(picked) + (selected ? "  ✓" : ""));
            tv.setTextColor(selected ? p.accentText : p.text);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            if (selected) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            col.addView(tv);
            TextView sv = new TextView(activity);
            sv.setText(subs[i]);
            sv.setTextColor(p.sub);
            sv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            col.addView(sv);
            row.addView(col);

            row.setOnClickListener(v -> {
                try {
                    themeObj.put("icon_shape", picked);
                    cfg.put("theme", themeObj);
                    commitConfig(cfg, true);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            });
            body.addView(row);
        }
        card.addView(fullHeightScroll(body));
        dlg.show();
    }

    private void showEditFavoritesSheet() {
        Pal p = palette();
        JSONObject initCfg = readConfig();
        Set<String> initFavs = new HashSet<>();
        JSONArray initArr = initCfg.optJSONArray("favorites");
        if (initArr != null) {
            for (int i = 0; i < initArr.length(); i++) initFavs.add(initArr.optString(i));
        }

        final java.util.Map<String, AndroidBridge.LoadedApp> appByPkg = new java.util.HashMap<>();
        for (AndroidBridge.LoadedApp app : bridge.cachedApps) {
            appByPkg.put(app.packageName, app);
        }
        final java.util.Map<String, CheckBox> checkBoxByPkg = new java.util.HashMap<>();
        final boolean[] suppressCheck = new boolean[]{false};

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Your Favorites", "Ứng dụng Yêu thích"), p));

        final ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, dp(16));
        scroll.addView(body);
        card.addView(scroll);

        // --- SECTION 1: PINNED FAVORITES (DRAG ≡ OR TAP ↑ ↓) ---
        TextView pinnedHeader = sectionLabel(tr("Pinned Favorites", "Đã ghim"), p);
        pinnedHeader.setPadding(dp(8), dp(6), dp(8), dp(2));
        body.addView(pinnedHeader);

        TextView pinnedHint = new TextView(activity);
        pinnedHint.setText(tr("Drag ≡ or tap ↑ ↓ to reorder on Home", "Kéo ≡ hoặc bấm ↑ ↓ để sắp xếp thứ tự hiển thị"));
        pinnedHint.setTextColor(p.sub);
        pinnedHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        pinnedHint.setPadding(dp(8), 0, dp(8), dp(8));
        body.addView(pinnedHint);

        final LinearLayout pinnedContainer = new LinearLayout(activity);
        pinnedContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(pinnedContainer);

        final Runnable[] rebuildRef = new Runnable[1];
        final Runnable[] rebuildImmediateRef = new Runnable[1];
        final java.util.function.Consumer<Boolean> rebuildPinned = animate -> {
            if (animate) {
                try {
                    ChangeBounds cb = new ChangeBounds();
                    cb.setDuration(140);
                    cb.setInterpolator(ENTER_INTERP);
                    TransitionManager.beginDelayedTransition(pinnedContainer, cb);
                } catch (Throwable ignored) {}
            }
            pinnedContainer.removeAllViews();

            JSONObject cfg = readConfig();
            JSONArray fa = cfg.optJSONArray("favorites");
            final List<String> pinnedPkgs = new ArrayList<>();
            final List<Integer> rawIndices = new ArrayList<>();
            if (fa != null) {
                for (int i = 0; i < fa.length(); i++) {
                    String pkg = fa.optString(i);
                    if (appByPkg.containsKey(pkg)) {
                        pinnedPkgs.add(pkg);
                        rawIndices.add(i);
                    }
                }
            }

            if (pinnedPkgs.isEmpty()) {
                TextView empty = new TextView(activity);
                empty.setText(tr("No favorites pinned yet. Pick apps below.", "Chưa ghim ứng dụng nào. Hãy chọn ở danh sách bên dưới."));
                empty.setTextColor(p.sub);
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                empty.setPadding(dp(12), dp(12), dp(12), dp(12));
                GradientDrawable ebg = new GradientDrawable();
                ebg.setColor(p.elevated);
                ebg.setCornerRadius(dp(14));
                empty.setBackground(ebg);
                pinnedContainer.addView(empty);
                return;
            }

            final int count = pinnedPkgs.size();
            for (int i = 0; i < count; i++) {
                final int idx = i;
                final String pkg = pinnedPkgs.get(i);
                final AndroidBridge.LoadedApp app = appByPkg.get(pkg);

                final LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(6), dp(6), dp(4), dp(6));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(4);
                rlp.bottomMargin = dp(4);
                row.setLayoutParams(rlp);

                final GradientDrawable rowBg = new GradientDrawable();
                rowBg.setColor(p.elevated);
                rowBg.setCornerRadius(dp(14));
                row.setBackground(rowBg);

                // Drag handle (≡)
                TextView handle = new TextView(activity);
                handle.setText("≡");
                handle.setTextColor(p.sub);
                handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
                handle.setGravity(Gravity.CENTER);
                handle.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
                handle.setOnTouchListener(new View.OnTouchListener() {
                    int startIdx = -1;
                    int curIdx = -1;
                    float startRawY = 0f;
                    float stepH = 1f;

                    @Override
                    public boolean onTouch(View hv, MotionEvent ev) {
                        int act = ev.getActionMasked();
                        if (act == MotionEvent.ACTION_DOWN) {
                            scroll.requestDisallowInterceptTouchEvent(true);
                            startIdx = pinnedContainer.indexOfChild(row);
                            curIdx = startIdx;
                            startRawY = ev.getRawY();
                            stepH = Math.max(1f, row.getHeight() + dp(8));
                            rowBg.setStroke(dp(1), p.accentText);
                            row.setTranslationZ(dp(8));
                            row.setElevation(dp(8));
                            row.animate().scaleX(1.02f).scaleY(1.02f).alpha(0.95f).setDuration(90).start();
                            return true;
                        } else if (act == MotionEvent.ACTION_MOVE) {
                            if (startIdx < 0) return false;
                            float dy = ev.getRawY() - startRawY;
                            row.setTranslationY(dy);

                            int curCount = pinnedContainer.getChildCount();
                            int targetIdx = startIdx + Math.round(dy / stepH);
                            if (targetIdx < 0) targetIdx = 0;
                            if (targetIdx >= curCount) targetIdx = curCount - 1;

                            if (targetIdx != curIdx) {
                                curIdx = targetIdx;
                                hv.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                                for (int k = 0; k < curCount; k++) {
                                    if (k == startIdx) continue;
                                    View sib = pinnedContainer.getChildAt(k);
                                    float shift = 0f;
                                    if (startIdx < curIdx && k > startIdx && k <= curIdx) {
                                        shift = -stepH;
                                    } else if (curIdx < startIdx && k >= curIdx && k < startIdx) {
                                        shift = stepH;
                                    }
                                    sib.animate().translationY(shift).setDuration(110).setInterpolator(ENTER_INTERP).start();
                                }
                            }
                            return true;
                        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                            scroll.requestDisallowInterceptTouchEvent(false);
                            rowBg.setStroke(0, 0);
                            row.setTranslationZ(0f);
                            row.setElevation(0f);

                            boolean didMove = act == MotionEvent.ACTION_UP
                                    && startIdx >= 0
                                    && curIdx >= 0
                                    && curIdx != startIdx
                                    && startIdx < rawIndices.size()
                                    && curIdx < rawIndices.size();

                            if (didMove) {
                                int rawFrom = rawIndices.get(startIdx);
                                int rawTo = rawIndices.get(curIdx);
                                NativeEngine.nativeMoveFavorite(rawFrom, rawTo);
                                NativeEngine.saveConfigToDisk(activity);
                                host.onStateMutated(false);
                                startIdx = -1;
                                curIdx = -1;
                                rebuildImmediateRef[0].run();
                            } else {
                                row.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start();
                                int curCount = pinnedContainer.getChildCount();
                                for (int k = 0; k < curCount; k++) {
                                    if (k == startIdx) continue;
                                    pinnedContainer.getChildAt(k).animate().translationY(0f).setDuration(120).start();
                                }
                                startIdx = -1;
                                curIdx = -1;
                            }
                            return true;
                        }
                        return false;
                    }
                });
                row.addView(handle);

                // App icon
                ImageView iv = new ImageView(activity);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(30), dp(30));
                ilp.rightMargin = dp(10);
                iv.setLayoutParams(ilp);
                Bitmap bmp = bridge.getProcessedIcon(pkg);
                if (bmp != null) iv.setImageBitmap(bmp);
                row.addView(iv);

                // App label
                TextView name = new TextView(activity);
                name.setText(app != null ? app.label : pkg);
                name.setTextColor(p.text);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                name.setTypeface(weightTypeface(600));
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(name);

                // Move Up (↑)
                TextView upBtn = new TextView(activity);
                upBtn.setText("↑");
                upBtn.setTextColor(p.text);
                upBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                upBtn.setTypeface(weightTypeface(700));
                upBtn.setGravity(Gravity.CENTER);
                upBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
                if (idx == 0) {
                    upBtn.setAlpha(0.26f);
                    upBtn.setEnabled(false);
                } else {
                    upBtn.setOnClickListener(v -> {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        NativeEngine.nativeMoveFavorite(rawIndices.get(idx), rawIndices.get(idx - 1));
                        NativeEngine.saveConfigToDisk(activity);
                        host.onStateMutated(false);
                        rebuildRef[0].run();
                    });
                }
                row.addView(upBtn);

                // Move Down (↓)
                TextView downBtn = new TextView(activity);
                downBtn.setText("↓");
                downBtn.setTextColor(p.text);
                downBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                downBtn.setTypeface(weightTypeface(700));
                downBtn.setGravity(Gravity.CENTER);
                downBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
                if (idx == count - 1) {
                    downBtn.setAlpha(0.26f);
                    downBtn.setEnabled(false);
                } else {
                    downBtn.setOnClickListener(v -> {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        NativeEngine.nativeMoveFavorite(rawIndices.get(idx), rawIndices.get(idx + 1));
                        NativeEngine.saveConfigToDisk(activity);
                        host.onStateMutated(false);
                        rebuildRef[0].run();
                    });
                }
                row.addView(downBtn);

                // Unpin (×)
                TextView removeBtn = new TextView(activity);
                removeBtn.setText("×");
                removeBtn.setTextColor(p.sub);
                removeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
                removeBtn.setGravity(Gravity.CENTER);
                removeBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
                removeBtn.setOnClickListener(v -> {
                    NativeEngine.nativeToggleFavorite(pkg);
                    NativeEngine.saveConfigToDisk(activity);
                    host.onStateMutated(false);
                    CheckBox cb = checkBoxByPkg.get(pkg);
                    if (cb != null) {
                        suppressCheck[0] = true;
                        cb.setChecked(false);
                        suppressCheck[0] = false;
                    }
                    rebuildRef[0].run();
                });
                row.addView(removeBtn);

                pinnedContainer.addView(row);
            }
        };
        rebuildRef[0] = () -> rebuildPinned.accept(true);
        rebuildImmediateRef[0] = () -> rebuildPinned.accept(false);
        rebuildPinned.accept(false);

        // --- SECTION 2: ALL APPS ---
        body.addView(sectionLabel(tr("All Apps", "Tất cả ứng dụng"), p));

        for (final AndroidBridge.LoadedApp app : bridge.cachedApps) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(7), dp(6), dp(7));

            ImageView iv = new ImageView(activity);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(28), dp(28));
            ilp.rightMargin = dp(12);
            iv.setLayoutParams(ilp);
            Bitmap bmp = bridge.getProcessedIcon(app.packageName);
            if (bmp != null) iv.setImageBitmap(bmp);
            row.addView(iv);

            TextView lbl = new TextView(activity);
            lbl.setText(app.label);
            lbl.setTextColor(p.text);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            lbl.setTypeface(weightTypeface(500));
            lbl.setSingleLine(true);
            lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(lbl);

            final CheckBox cb = new CheckBox(activity);
            cb.setButtonTintList(ColorStateList.valueOf(p.accentText));
            cb.setChecked(initFavs.contains(app.packageName));
            cb.setOnCheckedChangeListener((b, ch) -> {
                if (suppressCheck[0]) return;
                NativeEngine.nativeToggleFavorite(app.packageName);
                NativeEngine.saveConfigToDisk(activity);
                host.onStateMutated(false);
                rebuildRef[0].run();
            });
            checkBoxByPkg.put(app.packageName, cb);
            row.addView(cb);
            row.setOnClickListener(v -> cb.toggle());

            body.addView(row);
        }

        dlg.show();
    }

    private void showHiddenAppsSheet() {
        Pal p = palette();
        JSONObject cfg = readConfig();
        JSONArray hidden = cfg.optJSONArray("hidden_apps");
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Hidden Apps", "Ứng dụng đã ẩn"), p));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        if (hidden == null || hidden.length() == 0) {
            body.addView(actionRow(tr("No hidden apps", "Không có ứng dụng bị ẩn"),
                    tr("Swipe right on any app -> Hide from App List.", "Vuốt phải trên ứng dụng bất kỳ → Ẩn khỏi danh sách."), p, null));
        } else {
            for (int i = 0; i < hidden.length(); i++) {
                String pkg = hidden.optString(i);
                body.addView(appItemRow(pkg, findAppLabel(pkg), tr("Tap to unhide", "Chạm để hiện lại"), p, v -> {
                    NativeEngine.nativeToggleHidden(pkg);
                    NativeEngine.saveConfigToDisk(activity);
                    host.onStateMutated(false);
                    dlg.dismiss();
                    showHiddenAppsSheet();
                }));
            }
        }
        card.addView(fullHeightScroll(body));
        dlg.show();
    }

    private void showUsageRecapSheet() {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Usage Recap (Today)", "Thống kê hôm nay"), p));
        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        try {
            JSONArray arr = new JSONArray(NativeEngine.nativeGetUsageRecapJson());
            if (arr.length() == 0) {
                body.addView(actionRow(tr("No usage data yet", "Chưa có dữ liệu sử dụng"),
                        tr("Launch apps or grant Usage Access to see screen time.", "Mở ứng dụng hoặc cấp quyền truy cập sử dụng để xem thống kê."), p, null));
            } else {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.getJSONObject(i);
                    String pkg = e.optString("package_name");
                    String sub = I18n.isVi()
                            ? e.optInt("minutes_today") + " phút hôm nay · " + e.optInt("launches") + " lần mở"
                            : e.optInt("minutes_today") + " min today · " + e.optInt("launches") + " opens";
                    body.addView(appItemRow(pkg, e.optString("label"), sub, p, v ->
                            openSubSheet(this::showUsageRecapSheet, () -> showUsageBreakerPicker(pkg, e.optString("label")))));
                }
            }
        } catch (Throwable ignored) {}
        scroll.addView(body);
        card.addView(scroll);
        dlg.show();
    }

    private void showBackupRestoreSheet() {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Backup & Restore", "Sao lưu & Khôi phục"), p));

        EditText jsonBox = new EditText(activity);
        jsonBox.setText(NativeEngine.nativeCreateBackupJson(System.currentTimeMillis()));
        jsonBox.setTextColor(p.text);
        jsonBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        jsonBox.setTypeface(Typeface.MONOSPACE);
        jsonBox.setMaxLines(10);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(p.elevated);
        inBg.setCornerRadius(dp(12));
        jsonBox.setBackground(inBg);
        jsonBox.setPadding(dp(10), dp(10), dp(10), dp(10));
        card.addView(jsonBox);

        LinearLayout btns = new LinearLayout(activity);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(12), 0, 0);
        btns.addView(pillButton(tr("Copy Backup", "Sao chép bản lưu"), p.accent, p.accentOn, v -> {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("mlauncher_backup", jsonBox.getText().toString()));
            Toast.makeText(activity, tr("Backup JSON copied to clipboard", "Đã sao chép JSON sao lưu"), Toast.LENGTH_SHORT).show();
        }));
        TextView restoreBtn = pillButton(tr("Restore From Text", "Khôi phục từ JSON"), p.elevated, p.text, v -> {
            boolean ok = NativeEngine.nativeRestoreBackupJson(jsonBox.getText().toString());
            if (ok) {
                NativeEngine.saveConfigToDisk(activity);
                host.onStateMutated(true);
                Toast.makeText(activity, tr("Backup restored!", "Đã khôi phục thành công!"), Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            } else {
                Toast.makeText(activity, tr("Invalid backup JSON", "Dữ liệu JSON sao lưu không hợp lệ"), Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        btns.addView(restoreBtn, lp);
        card.addView(btns);
        dlg.show();
    }

    private void showRenameDialog(String pkg, String current) {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Rename App", "Đổi tên ứng dụng"), p));
        EditText et = new EditText(activity);
        et.setText(current);
        et.setHint(tr("Leave empty to reset", "Để trống để khôi phục tên gốc"));
        et.setTextColor(p.text);
        et.setHintTextColor(p.sub);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(p.elevated);
        inBg.setCornerRadius(dp(12));
        et.setBackground(inBg);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.addView(et);
        LinearLayout f = new LinearLayout(activity);
        f.setPadding(0, dp(12), 0, 0);
        f.addView(pillButton(tr("Save", "Lưu"), p.accent, p.accentOn, v -> {
            NativeEngine.nativeRenameApp(pkg, et.getText().toString());
            NativeEngine.saveConfigToDisk(activity);
            host.onStateMutated(false);
            dlg.dismiss();
        }));
        card.addView(f);
        dlg.show();
    }

    private void showUsageBreakerPicker(String pkg, String label) {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle("Usage Breaker: " + label, p));
        int[] presets = new int[]{0, 5, 15, 30, 60};
        String[] labels = I18n.isVi()
                ? new String[]{
                        "Luôn nhắc dừng trước khi mở (0 phút)",
                        "Nhắc sau 5 phút/ngày",
                        "Nhắc sau 15 phút/ngày",
                        "Nhắc sau 30 phút/ngày",
                        "Nhắc sau 60 phút/ngày"
                }
                : new String[]{
                        "Always pause before opening (0 min)",
                        "Remind after 5 min/day",
                        "Remind after 15 min/day",
                        "Remind after 30 min/day",
                        "Remind after 60 min/day"
                };
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < presets.length; i++) {
            final int mins = presets[i];
            body.addView(actionRow(labels[i], null, p, v -> {
                NativeEngine.nativeSetUsageBreaker(pkg, mins, true);
                NativeEngine.saveConfigToDisk(activity);
                Toast.makeText(activity, tr("Usage Breaker set for ", "Đã đặt Usage Breaker cho ") + label, Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            }));
        }
        body.addView(actionRow(tr("Disable Usage Breaker for this app", "Tắt Usage Breaker cho ứng dụng này"), null, p, v -> {
            NativeEngine.nativeRemoveUsageBreaker(pkg);
            NativeEngine.saveConfigToDisk(activity);
            dlg.dismiss();
        }));
        card.addView(fullHeightScroll(body));
        dlg.show();
    }

    private String describeAppNameColor(int argb) {
        if (argb == 0) return tr("Auto (Follow theme)", "Tự động (Theo chủ đề)");
        switch (argb) {
            case 0xFFFFFFFF: return tr("Pure White", "Trắng tinh");
            case 0xFF111827: return tr("Pitch Black", "Đen tuyền");
            case 0xFF38BDF8: return tr("Sky Blue", "Xanh bầu trời");
            case 0xFF2DD4BF: return tr("Aqua Teal", "Xanh ngọc");
            case 0xFF4ADE80: return tr("Mint Green", "Xanh bạc hà");
            case 0xFFFACC15: return tr("Sun Yellow", "Vàng nắng");
            case 0xFFFB923C: return tr("Coral Orange", "Cam san hô");
            case 0xFFFB7185: return tr("Rose Red", "Đỏ hoa hồng");
            case 0xFFF472B6: return tr("Sakura Pink", "Hồng phấn");
            case 0xFFC084FC: return tr("Lavender", "Tím oải hương");
            default: return String.format(Locale.US, "#%06X", argb & 0x00FFFFFF);
        }
    }

    private void showAppNameColorPicker(JSONObject cfg, JSONObject themeObj) {
        Pal p = palette();
        int current = (int) themeObj.optLong("app_name_color", 0L);

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Interface & Text Color", "Màu chữ & Giao diện"), p));

        int[] colors = new int[] {
                0,
                0xFFFFFFFF,
                0xFF111827,
                0xFF38BDF8,
                0xFF2DD4BF,
                0xFF4ADE80,
                0xFFFACC15,
                0xFFFB923C,
                0xFFFB7185,
                0xFFF472B6,
                0xFFC084FC
        };

        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);

        for (int col : colors) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(10), dp(8), dp(10));

            View dot = new View(activity);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(col == 0 ? p.text : col);
            dg.setStroke(dp(1.5f), p.divider);
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(24), dp(24));
            dlp.rightMargin = dp(14);
            row.addView(dot, dlp);

            TextView tv = new TextView(activity);
            String name = describeAppNameColor(col);
            if (col == current) name = name + "  ✓";
            tv.setText(name);
            tv.setTextColor(col == current ? p.accentText : p.text);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            row.addView(tv);

            final int picked = col;
            row.setOnClickListener(v -> {
                try {
                    themeObj.put("app_name_color", picked & 0xFFFFFFFFL);
                    cfg.put("theme", themeObj);
                    commitConfig(cfg, false);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            });
            list.addView(row);
        }
        scroll.addView(list);
        card.addView(scroll);

        // Custom Hex input row (#RRGGBB)
        card.addView(sectionLabel(tr("Custom Hex Color", "Mã màu Hex tùy chỉnh"), p));
        LinearLayout hexRow = new LinearLayout(activity);
        hexRow.setOrientation(LinearLayout.HORIZONTAL);
        hexRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText hexInput = new EditText(activity);
        hexInput.setHint("#FF6B6B");
        if (current != 0) {
            hexInput.setText(String.format(Locale.US, "#%06X", current & 0x00FFFFFF));
        }
        hexInput.setSingleLine(true);
        hexInput.setTextColor(p.text);
        hexInput.setHintTextColor(p.sub);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(p.elevated);
        inBg.setCornerRadius(dp(12));
        hexInput.setBackground(inBg);
        hexInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.rightMargin = dp(10);
        hexRow.addView(hexInput, hlp);

        hexRow.addView(pillButton(tr("Apply", "Áp dụng"), p.accent, p.accentOn, v -> {
            String raw = hexInput.getText().toString().trim();
            if (!raw.startsWith("#")) raw = "#" + raw;
            try {
                int parsed = Color.parseColor(raw) | 0xFF000000;
                themeObj.put("app_name_color", parsed & 0xFFFFFFFFL);
                cfg.put("theme", themeObj);
                commitConfig(cfg, false);
                dlg.dismiss();
            } catch (Throwable t) {
                Toast.makeText(activity, tr("Invalid hex color (use #RRGGBB)", "Mã màu không hợp lệ (dùng dạng #RRGGBB)"), Toast.LENGTH_SHORT).show();
            }
        }));
        card.addView(hexRow);
        dlg.show();
    }

    private String describeRefreshRate(int hz, int hwMaxHz) {
        String sel;
        switch (hz) {
            case 144: sel = tr("Up to 144 Hz (Ultra Smooth)", "Lên đến 144 Hz (Siêu mượt)"); break;
            case 120: sel = "120 Hz"; break;
            case 90: sel = "90 Hz"; break;
            case 60: sel = tr("60 Hz (Battery Saver)", "60 Hz (Tiết kiệm pin)"); break;
            case 0:
            default: sel = tr("System Default", "Tự động theo hệ thống"); break;
        }
        return I18n.isVi()
                ? ("Hiện tại: " + sel + " · Màn hình hỗ trợ tối đa " + hwMaxHz + " Hz")
                : ("Current: " + sel + " · Display max: " + hwMaxHz + " Hz");
    }

    private void showRefreshRatePicker(JSONObject cfg) {
        Pal p = palette();
        int current = cfg.optInt("max_refresh_rate_hz", 144);
        int hwMax = host.getHardwareMaxRefreshRateHz();
        int[] values = new int[] { 144, 120, 90, 60, 0 };
        String[] labels = new String[] {
                tr("Up to 144 Hz (Ultra Smooth)", "Lên đến 144 Hz (Siêu mượt)"),
                "120 Hz",
                "90 Hz",
                tr("60 Hz (Battery Saver)", "60 Hz (Tiết kiệm pin)"),
                tr("System Default", "Tự động theo hệ thống")
        };

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Display Refresh Rate", "Tần số quét màn hình"), p));
        TextView hint = new TextView(activity);
        hint.setText(I18n.isVi()
                ? ("Tần số quét tối đa phần cứng phát hiện được: " + hwMax + " Hz")
                : ("Detected hardware maximum refresh rate: " + hwMax + " Hz"));
        hint.setTextColor(p.sub);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        hint.setPadding(dp(8), 0, dp(8), dp(8));
        card.addView(hint);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < values.length; i++) {
            final int val = values[i];
            String title = labels[i] + (val == current ? "  ✓" : "");
            body.addView(actionRow(title, null, p, v -> {
                try {
                    cfg.put("max_refresh_rate_hz", val);
                    commitConfig(cfg, false);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            }));
        }
        card.addView(fullHeightScroll(body));
        dlg.show();
    }

    private void showUnderlayWallpaperOptions() {
        Pal p = palette();
        FloatingCardSheet sheet = createFloatingCard(p);
        Dialog dlg = sheet.dialog;
        LinearLayout card = sheet.card;
        card.addView(headerTitle(tr("Anti-Black Wallpaper", "Ảnh nền chống chớp đen"), p));
        card.addView(actionRow(
                tr("Pick another wallpaper image", "Chọn ảnh nền khác"),
                tr("Opens Photo Picker · No storage permission required",
                        "Mở bộ chọn ảnh hệ thống · Không cần quyền bộ nhớ"),
                p, v -> {
                    dlg.dismiss();
                    host.requestPickUnderlayWallpaper();
                }));
        card.addView(actionRow(
                tr("Turn off & restore system wallpaper", "Tắt & dùng lại hình nền hệ thống"),
                tr("Removes cached underlay image", "Xoá lớp ảnh nền đệm của M Launcher"),
                p, v -> {
                    bridge.clearUnderlayWallpaper();
                    host.onStateMutated(false);
                    Toast.makeText(activity,
                            tr("Anti-black wallpaper disabled", "Đã tắt ảnh nền đệm"),
                            Toast.LENGTH_SHORT).show();
                    dlg.dismiss();
                }));
        dlg.show();
    }

    private interface ChoiceListener { void onPick(String choice); }
    private void showChoiceSheet(String title, String[] choices, ChoiceListener listener) {
        Pal p = palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(title, p));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        for (String c : choices) {
            body.addView(actionRow(I18n.optionLabel(c), null, p, v -> {
                listener.onPick(c);
                dlg.dismiss();
            }));
        }
        card.addView(fullHeightScroll(body));
        dlg.show();
    }

    private interface SliderListener { void onChanged(int val); }
    private LinearLayout sliderRow(String title, int current, int min, int max, Pal p, SliderListener listener) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(10), dp(8), dp(10));
        TextView lbl = new TextView(activity);
        lbl.setText(title + ": " + current);
        lbl.setTextColor(p.text);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        lbl.setTypeface(weightTypeface(600));
        box.addView(lbl);

        SeekBar sb = new SeekBar(activity);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        sb.setProgressTintList(ColorStateList.valueOf(p.accentText));
        sb.setThumbTintList(ColorStateList.valueOf(p.accentText));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                lbl.setText(title + ": " + v);
                if (fromUser) listener.onChanged(v);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        box.addView(sb);
        return box;
    }

    private String findAppLabel(String pkg) {
        for (AndroidBridge.LoadedApp a : bridge.cachedApps) {
            if (a.packageName.equals(pkg)) return a.label;
        }
        return pkg;
    }

    private String findAppActivity(String pkg) {
        for (AndroidBridge.LoadedApp a : bridge.cachedApps) {
            if (a.packageName.equals(pkg)) return a.activityName;
        }
        return "";
    }

    private String describeIconColor(int argb) {
        if (argb == 0) return tr("Auto (Original icon colors)", "Tự động (Màu icon gốc)");
        return describeAppNameColor(argb);
    }

    private void showIconColorPicker(JSONObject cfg, JSONObject themeObj) {
        Pal p = palette();
        final int current = (int) themeObj.optLong("icon_color", 0L);

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(wrapInMarginFrame(card), false);
        card.addView(headerTitle(tr("Icon Color", "Màu biểu tượng"), p));

        // Live preview card
        LinearLayout previewCard = new LinearLayout(activity);
        previewCard.setOrientation(LinearLayout.HORIZONTAL);
        previewCard.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable prevBg = new GradientDrawable();
        prevBg.setColor(p.elevated);
        prevBg.setCornerRadius(dp(16));
        prevBg.setStroke(dp(1), p.divider);
        previewCard.setBackground(prevBg);
        previewCard.setPadding(dp(16), dp(12), dp(16), dp(12));

        ImageView previewIcon = new ImageView(activity);
        LinearLayout.LayoutParams pilp = new LinearLayout.LayoutParams(dp(52), dp(52));
        pilp.rightMargin = dp(16);
        previewIcon.setLayoutParams(pilp);
        previewIcon.setImageBitmap(LinearGradientIconRenderer.renderPreviewIcon(dp(52), current));
        previewCard.addView(previewIcon);

        LinearLayout prevCol = new LinearLayout(activity);
        prevCol.setOrientation(LinearLayout.VERTICAL);
        TextView prevLabel = new TextView(activity);
        prevLabel.setText(describeIconColor(current));
        prevLabel.setTextColor(p.text);
        prevLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        prevLabel.setTypeface(weightTypeface(700));
        prevCol.addView(prevLabel);
        TextView prevSub = new TextView(activity);
        prevSub.setText(tr("Applies to M Linear Gradient vector icons", "Áp dụng cho bộ biểu tượng vector M Linear Gradient"));
        prevSub.setTextColor(p.sub);
        prevSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        prevCol.addView(prevSub);
        previewCard.addView(prevCol);
        card.addView(previewCard);

        ScrollView scroll = new ScrollView(activity);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        card.addView(scroll);

        // Quick Presets
        body.addView(sectionLabel(tr("Quick Presets", "Màu nhanh"), p));
        int[] presets = new int[] {
                0,
                0xFFFFFFFF,
                0xFF111827,
                0xFF38BDF8,
                0xFF2DD4BF,
                0xFF4ADE80,
                0xFFFACC15,
                0xFFFB923C,
                0xFFFB7185,
                0xFFC084FC
        };
        for (int col : presets) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(10), dp(8), dp(10));

            View dot = new View(activity);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            if (col == 0) {
                dg.setColors(new int[] { 0xFFFBBF24, 0xFF34D399, 0xFF38BDF8 });
                dg.setOrientation(GradientDrawable.Orientation.TL_BR);
            } else {
                dg.setColor(col);
            }
            dg.setStroke(dp(1.5f), p.divider);
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(24), dp(24));
            dlp.rightMargin = dp(14);
            row.addView(dot, dlp);

            TextView tv = new TextView(activity);
            String name = describeIconColor(col);
            if (col == current) name = name + "  ✓";
            tv.setText(name);
            tv.setTextColor(col == current ? p.accentText : p.text);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            tv.setTypeface(weightTypeface(col == current ? 700 : 600));
            row.addView(tv);

            final int picked = col;
            row.setOnClickListener(v -> {
                try {
                    themeObj.put("icon_color", picked & 0xFFFFFFFFL);
                    if (picked != 0) {
                        themeObj.put("icon_pack_package", AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK);
                    }
                    cfg.put("theme", themeObj);
                    commitConfig(cfg, true);
                } catch (Throwable ignored) {}
                dlg.dismiss();
            });
            body.addView(row);
        }

        // Color Sliders (Hue / Saturation / Brightness)
        body.addView(sectionLabel(tr("Color Sliders", "Thanh trượt màu sắc"), p));
        final float[] hsv = new float[3];
        Color.colorToHSV((current != 0 ? current : 0xFF38BDF8) | 0xFF000000, hsv);
        final int[] customColor = new int[] { Color.HSVToColor(hsv) };

        final TextView hueLbl = new TextView(activity);
        hueLbl.setTextColor(p.text);
        hueLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        hueLbl.setTypeface(weightTypeface(600));
        hueLbl.setPadding(dp(8), dp(8), dp(8), dp(4));
        body.addView(hueLbl);

        SeekBar hueBar = new SeekBar(activity);
        hueBar.setMax(360);
        hueBar.setProgress(Math.round(hsv[0]));
        GradientDrawable rainbow = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { 0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000 });
        rainbow.setCornerRadius(dp(6));
        hueBar.setBackground(rainbow);
        hueBar.setProgressTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        hueBar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        hueBar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(28));
        hblp.setMargins(dp(8), dp(2), dp(8), dp(8));
        body.addView(hueBar, hblp);

        final TextView satLbl = new TextView(activity);
        satLbl.setTextColor(p.text);
        satLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        satLbl.setTypeface(weightTypeface(600));
        satLbl.setPadding(dp(8), dp(6), dp(8), dp(2));
        body.addView(satLbl);

        SeekBar satBar = new SeekBar(activity);
        satBar.setMax(100);
        satBar.setProgress(Math.round(hsv[1] * 100f));
        satBar.setProgressTintList(ColorStateList.valueOf(p.accentText));
        satBar.setThumbTintList(ColorStateList.valueOf(p.accentText));
        body.addView(satBar);

        final TextView valLbl = new TextView(activity);
        valLbl.setTextColor(p.text);
        valLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        valLbl.setTypeface(weightTypeface(600));
        valLbl.setPadding(dp(8), dp(6), dp(8), dp(2));
        body.addView(valLbl);

        SeekBar valBar = new SeekBar(activity);
        valBar.setMax(100);
        valBar.setProgress(Math.round(hsv[2] * 100f));
        valBar.setProgressTintList(ColorStateList.valueOf(p.accentText));
        valBar.setThumbTintList(ColorStateList.valueOf(p.accentText));
        body.addView(valBar);

        Runnable syncSliderLabels = () -> {
            hueLbl.setText(tr("Hue: ", "Sắc độ: ") + Math.round(hsv[0]) + "°");
            satLbl.setText(tr("Saturation: ", "Độ bão hòa: ") + Math.round(hsv[1] * 100f) + "%");
            valLbl.setText(tr("Brightness: ", "Độ sáng: ") + Math.round(hsv[2] * 100f) + "%");
        };
        syncSliderLabels.run();

        Runnable updateCustomPreview = () -> {
            customColor[0] = Color.HSVToColor(hsv) | 0xFF000000;
            previewIcon.setImageBitmap(LinearGradientIconRenderer.renderPreviewIcon(dp(52), customColor[0]));
            prevLabel.setText(String.format(Locale.US, "#%06X", customColor[0] & 0x00FFFFFF));
            syncSliderLabels.run();
        };

        SeekBar.OnSeekBarChangeListener sliderChange = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (seekBar == hueBar) hsv[0] = progress;
                else if (seekBar == satBar) hsv[1] = progress / 100f;
                else if (seekBar == valBar) hsv[2] = progress / 100f;
                updateCustomPreview.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
        hueBar.setOnSeekBarChangeListener(sliderChange);
        satBar.setOnSeekBarChangeListener(sliderChange);
        valBar.setOnSeekBarChangeListener(sliderChange);

        LinearLayout btns = new LinearLayout(activity);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(12), 0, 0);
        btns.addView(pillButton(tr("Apply Color", "Áp dụng màu này"), p.accent, p.accentOn, v -> {
            try {
                themeObj.put("icon_color", customColor[0] & 0xFFFFFFFFL);
                themeObj.put("icon_pack_package", AndroidBridge.BUILTIN_LINEAR_GRADIENT_PACK);
                cfg.put("theme", themeObj);
                commitConfig(cfg, true);
            } catch (Throwable ignored) {}
            dlg.dismiss();
        }));
        TextView resetBtn = pillButton(tr("Original Colors", "Màu icon gốc"), p.elevated, p.text, v -> {
            try {
                themeObj.put("icon_color", 0L);
                cfg.put("theme", themeObj);
                commitConfig(cfg, true);
            } catch (Throwable ignored) {}
            dlg.dismiss();
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = dp(10);
        btns.addView(resetBtn, rlp);
        card.addView(btns);
        dlg.show();
    }

    private static boolean jsonArrayContains(JSONArray arr, String val) {
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            if (val.equals(arr.optString(i))) return true;
        }
        return false;
    }
}
