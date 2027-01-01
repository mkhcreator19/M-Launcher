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
        void onRequestExportBackupFile();
        void onRequestImportBackupFile();
        void onDialogVisibilityChanged(boolean visible);
        void saveConfigAsync();
    }

    final Activity activity;
    final AndroidBridge bridge;
    final Host host;
    private Dialog activeDialog;
    private final java.util.ArrayDeque<Runnable> backStack = new java.util.ArrayDeque<>();
    private int lastSettingsScrollY = 0;
    private boolean isNavigatingSheets = false;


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

    void openSubSheet(Runnable parentReopen, Runnable openChild) {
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
                if (activeDialog instanceof SheetUiKit.DismissibleDialog) {
                    ((SheetUiKit.DismissibleDialog) activeDialog).dismissImmediate();
                } else {
                    activeDialog.dismiss();
                }
            } catch (Throwable ignored) {}
        }
        activeDialog = null;
        if (d instanceof SheetUiKit.DismissibleDialog) {
            SheetUiKit.DismissibleDialog dd = (SheetUiKit.DismissibleDialog) d;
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
            if (activeDialog == null) {
                host.onDialogVisibilityChanged(false);
            }
            host.onSheetDismissed();
        });
        activeDialog = d;
        host.onDialogVisibilityChanged(true);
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

    static String tr(String en, String vi) {
        return SheetUiKit.tr(en, vi);
    }

    int dp(float v) {
        return SheetUiKit.dp(activity, v);
    }


    SheetUiKit.Pal palette() { return SheetUiKit.palette(); }

    JSONObject readConfig() {
        try {
            return new JSONObject(NativeEngine.nativeGetConfigJson());
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    void commitConfigLive(JSONObject cfg) {
        NativeEngine.nativeUpdateConfigJson(cfg.toString());
        SheetUiKit.invalidateGlassCache();
        host.onStateMutated(false);
    }

    void commitConfig(JSONObject cfg, boolean iconsChanged) {
        NativeEngine.nativeUpdateConfigJson(cfg.toString());
        SheetUiKit.invalidateGlassCache();
        host.saveConfigAsync();
        host.onStateMutated(iconsChanged);
    }

    private void configureDialogWindow(Dialog d, Window w, boolean lightSurface, boolean showSoftKeyboard, boolean isFloatingCard) {
        SheetUiKit.configureDialogWindow(
                activity, d, w, lightSurface, showSoftKeyboard, isFloatingCard,
                () -> HomeActivity.applyStatusBarVisibility(w, isHideStatusBarEnabled()));
    }

    Dialog buildSheetDialog(View content, boolean topAligned) {
        SheetUiKit.Pal p = palette();
        FrameLayout backdrop = SheetUiKit.createBackdrop(activity, 12, 14, 14);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                topAligned ? Gravity.TOP : Gravity.CENTER);
        backdrop.addView(content, cardLp);

        SheetUiKit.DismissibleDialog d = new SheetUiKit.DismissibleDialog(activity, R.style.MLauncherGlassDialogTheme);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(backdrop);
        d.setAnimatedRoot(content);
        Dialog tracked = trackDialog(d);
        backdrop.setOnClickListener(v -> tracked.dismiss());
        final boolean lightSurface = SheetUiKit.relativeLuminance(p.surface | 0xFF000000) > 0.5;
        configureDialogWindow(tracked, tracked.getWindow(), lightSurface, false, true);
        return tracked;
    }

    LinearLayout cardContainer(SheetUiKit.Pal p) {
        final int maxSheetH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.80f);
        LinearLayout root = new LinearLayout(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int hMode = MeasureSpec.getMode(heightMeasureSpec);
                int cap = maxSheetH;
                if (hMode != MeasureSpec.UNSPECIFIED) {
                    cap = Math.min(maxSheetH, MeasureSpec.getSize(heightMeasureSpec));
                }
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(SheetUiKit.makeFloatingCardBg(activity, p));
        root.setElevation(dp(10));
        root.setClickable(true);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setPadding(dp(14), dp(10), dp(14), dp(12));
        root.addView(SheetUiKit.createDragPill(activity, p));
        return root;
    }

    ScrollView compactSheetScroll(LinearLayout inner, int reserveDp) {
        final int screenCap = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.66f);
        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                int maxH = screenCap;
                if (mode != MeasureSpec.UNSPECIFIED) {
                    maxH = Math.min(screenCap, Math.max(dp(100), MeasureSpec.getSize(heightMeasureSpec) - dp(reserveDp)));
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

    ScrollView fullHeightScroll(LinearLayout inner) {
        return compactSheetScroll(inner, 110);
    }

    SheetUiKit.FloatingCardSheet createFloatingCard(SheetUiKit.Pal p) {
        FrameLayout backdrop = SheetUiKit.createBackdrop(activity, 14, 16, 16);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(SheetUiKit.makeFloatingCardBg(activity, p));
        card.setElevation(dp(10));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setClickable(true);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        backdrop.addView(card, cardLp);

        SheetUiKit.DismissibleDialog dd = new SheetUiKit.DismissibleDialog(activity, R.style.MLauncherGlassDialogTheme);
        dd.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dd.setContentView(backdrop);
        dd.setAnimatedRoot(card);
        Dialog dlg = trackDialog(dd);
        backdrop.setOnClickListener(v -> dlg.dismiss());
        final boolean lightSurface = SheetUiKit.relativeLuminance(p.surface | 0xFF000000) > 0.5;
        configureDialogWindow(dlg, dlg.getWindow(), lightSurface, false, true);
        return new SheetUiKit.FloatingCardSheet(dlg, card);
    }

    ScrollView cappedWrapScroll(LinearLayout inner, int reserveDp) {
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

    static Typeface weightTypeface(int weight) {
        return SheetUiKit.weightTypeface(weight);
    }

    View headerTitle(String text, SheetUiKit.Pal p) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(6));

        TextView backBtn = new TextView(activity);
        backBtn.setText("←");
        backBtn.setTextColor(p.text);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(4), dp(4), dp(10), dp(4));
        backBtn.setOnClickListener(v -> navigateBack());
        bar.addView(backBtn);

        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(p.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tv.setTypeface(weightTypeface(800));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(tv);
        return bar;
    }

    TextView sectionLabel(String text, SheetUiKit.Pal p) {
        TextView tv = new TextView(activity);
        tv.setText(text.toUpperCase(Locale.getDefault()));
        tv.setTextColor(p.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setLetterSpacing(0.06f);
        tv.setTypeface(weightTypeface(800));
        tv.setPadding(dp(6), dp(12), dp(6), dp(3));
        return tv;
    }

    TextView pillButton(String label, int bgColor, int fgColor, View.OnClickListener onClick) {
        TextView btn = new TextView(activity);
        btn.setText(label);
        btn.setTextColor(fgColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(13), dp(8), dp(13), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(12));
        if (SheetUiKit.relativeLuminance(bgColor | 0xFF000000) > 0.85) {
            bg.setStroke(dp(1), 0x330F172A);
        }
        btn.setBackground(bg);
        btn.setOnClickListener(onClick);
        return btn;
    }

    LinearLayout actionRow(String title, String subtitle, SheetUiKit.Pal p, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(6), dp(7), dp(6), dp(7));
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextColor(p.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        t.setTypeface(weightTypeface(600));
        row.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(activity);
            s.setText(subtitle);
            s.setTextColor(p.sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            row.addView(s);
        }
        row.setOnClickListener(onClick);
        return row;
    }

    LinearLayout appItemRow(String pkg, String label, String sub, SheetUiKit.Pal p, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(6), dp(6), dp(6));
        ImageView iv = new ImageView(activity);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(30), dp(30));
        ilp.rightMargin = dp(10);
        iv.setLayoutParams(ilp);
        Bitmap bmp = bridge.getProcessedIcon(pkg);
        if (bmp != null) iv.setImageBitmap(bmp);
        row.addView(iv);

        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextColor(p.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        col.addView(tv);
        if (sub != null && !sub.isEmpty()) {
            TextView sv = new TextView(activity);
            sv.setText(sub);
            sv.setTextColor(p.sub);
            sv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            col.addView(sv);
        }
        row.addView(col);
        row.setOnClickListener(onClick);
        return row;
    }

    LinearLayout toggleRow(String title, String subtitle, boolean checked, SheetUiKit.Pal p, ToggleListener listener) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(6), dp(6), dp(6));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextColor(p.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        t.setTypeface(weightTypeface(600));
        textCol.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(activity);
            s.setText(subtitle);
            s.setTextColor(p.sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            textCol.addView(s);
        }
        row.addView(textCol);

        Switch sw = new Switch(activity);
        sw.setChecked(checked);
        sw.setScaleX(0.88f);
        sw.setScaleY(0.88f);
        int[][] states = new int[][] {
                new int[] { android.R.attr.state_checked },
                new int[] {}
        };
        int onCol = SheetUiKit.switchCheckedColor(p);
        int trackOff = SheetUiKit.relativeLuminance(p.surface | 0xFF000000) > 0.5 ? 0x330F172A : 0x33FFFFFF;
        int thumbOff = SheetUiKit.relativeLuminance(p.surface | 0xFF000000) > 0.5 ? 0xFFCBD5E1 : 0xFF94A3B8;
        sw.setThumbTintList(new ColorStateList(states, new int[] { onCol, thumbOff }));
        sw.setTrackTintList(new ColorStateList(states, new int[] { (onCol & 0x00FFFFFF) | 0x66000000, trackOff }));
        sw.setOnCheckedChangeListener((btn, isChecked) -> listener.onChanged(isChecked));
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return row;
    }

    interface ToggleListener {
        void onChanged(boolean checked);
    }

    // =========================================================================
    // 1. SMART SEARCH OVERLAY (Dynamic Auto-Expanding: Apps, Shortcuts, Contacts, Calc, Web)
    // =========================================================================
    public void showSmartSearch() {
        backStack.clear();
        SheetUiKit.Pal p = SheetUiKit.palette();
        FrameLayout backdrop = SheetUiKit.createBackdrop(activity, 14, 12, 16);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(SheetUiKit.makeFloatingCardBg(activity, p));
        card.setElevation(dp(10));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setClickable(true);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        backdrop.addView(card, cardLp);

        SheetUiKit.DismissibleDialog dd = new SheetUiKit.DismissibleDialog(activity, R.style.MLauncherGlassDialogTheme);
        dd.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dd.setContentView(backdrop);
        dd.setAnimatedRoot(card);
        Dialog dlg = trackDialog(dd);
        backdrop.setOnClickListener(v -> dlg.dismiss());
        final boolean lightSurface = SheetUiKit.relativeLuminance(p.surface | 0xFF000000) > 0.5;
        configureDialogWindow(dlg, dlg.getWindow(), lightSurface, true, true);

        LinearLayout searchBar = new LinearLayout(activity);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(SheetUiKit.makeInnerCardBg(activity, p, 18f));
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

        final JSONObject[] topHitRef = new JSONObject[1];
        final boolean[] enterConsumed = new boolean[] { false };
        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            String raw = input.getText().toString();
            String q = raw.trim();
            clearBtn.setVisibility(raw.isEmpty() ? View.GONE : View.VISIBLE);
            topHitRef[0] = null;

            if (card.isLaidOut()) {
                TransitionManager.beginDelayedTransition(
                        card, new ChangeBounds().setDuration(180).setInterpolator(SheetUiKit.ENTER_INTERP));
            }

            list.removeAllViews();
            if (q.isEmpty()) {
                scroll.setVisibility(View.GONE);
                return;
            }

            try {
                JSONArray arr = new JSONArray(NativeEngine.nativeSearchJson(q));
                if (arr.length() > 0) {
                    topHitRef[0] = arr.getJSONObject(0);
                }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.getJSONObject(i);
                    String kind = item.optString("kind");
                    View addedRow = null;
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
                            LinearLayout topLine = new LinearLayout(activity);
                            topLine.setOrientation(LinearLayout.HORIZONTAL);
                            topLine.setGravity(Gravity.CENTER_VERTICAL);
                            TextView tvRes = new TextView(activity);
                            tvRes.setText("= " + res);
                            tvRes.setTextColor(p.accentText);
                            tvRes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                            tvRes.setTypeface(Typeface.DEFAULT_BOLD);
                            tvRes.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                            topLine.addView(tvRes);
                            if (i == 0) topLine.addView(makeEnterBadge(p));
                            TextView tvExpr = new TextView(activity);
                            tvExpr.setText(expr + "  ·  " + tr("Tap to copy", "Chạm để sao chép"));
                            tvExpr.setTextColor(p.sub);
                            tvExpr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                            box.addView(topLine);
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
                            addedRow = row;
                            break;
                        }
                        case "Shortcut": {
                            String sid = item.optString("id");
                            String pkg = item.optString("package_name");
                            String lbl = item.optString("label");
                            LinearLayout row = actionRow(lbl, tr("App shortcut · ", "Lối tắt · ") + pkg, p, v -> {
                                dd.dismissImmediate();
                                bridge.launchShortcut(pkg, sid);
                            });
                            list.addView(row);
                            addedRow = row;
                            break;
                        }
                        case "Contact": {
                            String name = item.optString("name");
                            String phone = item.optString("phone");
                            LinearLayout row = actionRow(name, phone + " · " + tr("Tap to call", "Chạm để gọi"), p, v -> {
                                dd.dismissImmediate();
                                bridge.dialContact(phone);
                            });
                            list.addView(row);
                            addedRow = row;
                            break;
                        }
                        case "WebSearch": {
                            String engine = item.optString("engine_name");
                            String query = item.optString("query");
                            String url = item.optString("url");
                            String lbl = I18n.isVi()
                                    ? "⌕  Tìm \"" + query + "\" trên " + engine
                                    : "⌕  Search \"" + query + "\" on " + engine;
                            LinearLayout row = actionRow(lbl, url, p, v -> {
                                dd.dismissImmediate();
                                bridge.openUrl(url);
                            });
                            list.addView(row);
                            addedRow = row;
                            break;
                        }
                    }
                    if (i == 0 && addedRow instanceof LinearLayout) {
                        LinearLayout top = (LinearLayout) addedRow;
                        GradientDrawable hi = new GradientDrawable();
                        hi.setColor((p.accent & 0x00FFFFFF) | 0x20000000);
                        hi.setCornerRadius(dp(12));
                        hi.setStroke(dp(1), (p.accentText & 0x00FFFFFF) | 0x44000000);
                        top.setBackground(hi);
                        if (top.getOrientation() == LinearLayout.HORIZONTAL) {
                            View textChild = top.getChildCount() > 1 ? top.getChildAt(1) : null;
                            if (textChild != null) {
                                textChild.setLayoutParams(new LinearLayout.LayoutParams(
                                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                            }
                            top.addView(makeEnterBadge(p));
                        } else {
                            // Wrap vertical action row content beside the Enter badge
                            LinearLayout wrap = new LinearLayout(activity);
                            wrap.setOrientation(LinearLayout.HORIZONTAL);
                            wrap.setGravity(Gravity.CENTER_VERTICAL);
                            LinearLayout textCol = new LinearLayout(activity);
                            textCol.setOrientation(LinearLayout.VERTICAL);
                            textCol.setLayoutParams(new LinearLayout.LayoutParams(
                                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                            while (top.getChildCount() > 0) {
                                View c = top.getChildAt(0);
                                top.removeViewAt(0);
                                textCol.addView(c);
                            }
                            wrap.addView(textCol);
                            wrap.addView(makeEnterBadge(p));
                            top.addView(wrap);
                        }
                    }
                }
            } catch (Throwable ignored) {}
            scroll.setVisibility(list.getChildCount() > 0 ? View.VISIBLE : View.GONE);
            scroll.scrollTo(0, 0);
        };

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                enterConsumed[0] = false;
                renderRef[0].run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSubmit = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_NULL
                    || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER);
            if (!isSubmit) return false;
            if (event != null && event.getAction() == android.view.KeyEvent.ACTION_UP) return true;
            if (enterConsumed[0]) return true;
            JSONObject first = topHitRef[0];
            if (first == null) {
                String q = input.getText().toString().trim();
                if (q.isEmpty()) return false;
                try {
                    JSONArray arr = new JSONArray(NativeEngine.nativeSearchJson(q));
                    if (arr.length() > 0) first = arr.getJSONObject(0);
                } catch (Throwable ignored) {}
            }
            if (first != null && launchSearchResult(dd, first)) {
                enterConsumed[0] = true;
                return true;
            }
            return false;
        });
        input.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                if (enterConsumed[0]) return true;
                JSONObject first = topHitRef[0];
                if (first != null && launchSearchResult(dd, first)) {
                    enterConsumed[0] = true;
                    return true;
                }
            }
            return false;
        });

        renderRef[0].run();
        dlg.show();
        input.requestFocus();
    }

    private TextView makeEnterBadge(SheetUiKit.Pal p) {
        TextView badge = new TextView(activity);
        badge.setText("↵");
        badge.setTextColor(p.accentText);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setTypeface(SheetUiKit.weightTypeface(700));
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(7), dp(2), dp(7), dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((p.accent & 0x00FFFFFF) | 0x26000000);
        bg.setCornerRadius(dp(6));
        badge.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        badge.setLayoutParams(lp);
        return badge;
    }

    private boolean launchSearchResult(SheetUiKit.DismissibleDialog dd, JSONObject first) {
        String k = first.optString("kind");
        switch (k) {
            case "App":
                dd.dismissImmediate();
                host.requestLaunchAppChecked(first.optString("package_name"), first.optString("activity_name"), false);
                return true;
            case "Calculator": {
                String res = first.optString("result");
                ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("calc", res));
                Toast.makeText(activity, tr("Copied: ", "Đã sao chép: ") + res, Toast.LENGTH_SHORT).show();
                return true;
            }
            case "Shortcut":
                dd.dismissImmediate();
                bridge.launchShortcut(first.optString("package_name"), first.optString("id"));
                return true;
            case "Contact":
                dd.dismissImmediate();
                bridge.dialContact(first.optString("phone"));
                return true;
            case "WebSearch":
                dd.dismissImmediate();
                bridge.openUrl(first.optString("url"));
                return true;
            default:
                return false;
        }
    }

    // =========================================================================
    // 2. APP POP-UP CARD (Swipe-Right / Long-Press on Any App)
    // =========================================================================
    public void showAppPopup(String pkg) {
        backStack.clear();
        showAppPopupInternal(pkg);
    }

    private void showAppPopupInternal(String pkg) {
        SheetUiKit.Pal p = SheetUiKit.palette();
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

        boolean isFav = SheetUiKit.jsonArrayContains(cfg.optJSONArray("favorites"), pkg);
        boolean isHidden = SheetUiKit.jsonArrayContains(cfg.optJSONArray("hidden_apps"), pkg);
        boolean isBatched = SheetUiKit.jsonArrayContains(cfg.optJSONArray("summary_batched_apps"), pkg);

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);

        LinearLayout headerBar = new LinearLayout(activity);
        headerBar.setOrientation(LinearLayout.HORIZONTAL);
        headerBar.setGravity(Gravity.CENTER_VERTICAL);
        headerBar.setPadding(0, 0, 0, dp(4));

        TextView backBtn = new TextView(activity);
        backBtn.setText("←");
        backBtn.setTextColor(p.text);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setPadding(dp(4), dp(4), dp(8), dp(4));
        backBtn.setOnClickListener(v -> dlg.dismiss());
        headerBar.addView(backBtn);

        LinearLayout header = appItemRow(pkg, displayName, pkg, p, v -> {
            dlg.dismiss();
            host.requestLaunchAppChecked(pkg, activityName, false);
        });
        header.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerBar.addView(header);
        card.addView(headerBar);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(compactSheetScroll(body, 140));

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
            int count = 0;
            for (ShortcutInfo si : shortcuts) {
                if (count >= 5) break;
                if (!si.isEnabled()) continue;
                CharSequence lbl = si.getShortLabel() != null ? si.getShortLabel() : si.getLongLabel();
                if (lbl == null) continue;
                count++;
                LinearLayout sRow = new LinearLayout(activity);
                sRow.setOrientation(LinearLayout.HORIZONTAL);
                sRow.setGravity(Gravity.CENTER_VERTICAL);
                sRow.setPadding(dp(6), dp(6), dp(6), dp(6));
                Bitmap iconBmp = bridge.getShortcutIconBitmap(si, dp(22));
                if (iconBmp != null) {
                    ImageView iv = new ImageView(activity);
                    iv.setImageBitmap(iconBmp);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
                    ilp.rightMargin = dp(10);
                    sRow.addView(iv, ilp);
                } else {
                    TextView dot = new TextView(activity);
                    dot.setText("↗");
                    dot.setTextColor(p.accentText);
                    dot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    dot.setGravity(Gravity.CENTER);
                    GradientDrawable dbg = new GradientDrawable();
                    dbg.setColor((p.accent & 0x00FFFFFF) | 0x22000000);
                    dbg.setCornerRadius(dp(11));
                    dot.setBackground(dbg);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
                    ilp.rightMargin = dp(10);
                    sRow.addView(dot, ilp);
                }
                TextView tv = new TextView(activity);
                tv.setText(lbl.toString());
                tv.setTextColor(p.text);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tv.setTypeface(SheetUiKit.weightTypeface(600));
                sRow.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                final String shortcutId = si.getId();
                sRow.setOnClickListener(v -> {
                    dlg.dismiss();
                    bridge.launchShortcut(pkg, shortcutId);
                });
                body.addView(sRow);
            }
        }

        boolean isOrigIcon = SheetUiKit.jsonArrayContains(cfg.optJSONArray("original_icon_apps"), pkg);
        body.addView(sectionLabel(tr("Actions", "Thao tác"), p));
        body.addView(toggleRow(
                tr("Use original icon", "Dùng icon gốc"),
                tr("Keep system icon for this app", "Giữ biểu tượng gốc của hệ thống cho ứng dụng này"),
                isOrigIcon, p, checked -> {
                    try {
                        JSONObject c = readConfig();
                        JSONArray arr = c.optJSONArray("original_icon_apps");
                        JSONArray next = new JSONArray();
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                String item = arr.optString(i, "");
                                if (!item.isEmpty() && !item.equals(pkg)) next.put(item);
                            }
                        }
                        if (checked) next.put(pkg);
                        c.put("original_icon_apps", next);
                        NativeEngine.nativeUpdateConfigJson(c.toString());
                        NativeEngine.saveConfigToDisk(activity);
                        bridge.invalidateSingleIcon(pkg);
                        host.onStateMutated(false);
                        // Refresh header icon immediately inside popup
                        Bitmap refreshed = bridge.getProcessedIcon(pkg);
                        if (refreshed != null && header.getChildCount() > 0 && header.getChildAt(0) instanceof ImageView) {
                            ((ImageView) header.getChildAt(0)).setImageBitmap(refreshed);
                        }
                    } catch (Throwable ignored) {}
                }));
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
        LinearLayout footBtns = new LinearLayout(activity);
        footBtns.setOrientation(LinearLayout.HORIZONTAL);
        footBtns.setPadding(dp(4), dp(8), dp(4), dp(2));
        TextView infoBtn = pillButton(tr("App Info", "Thông tin ứng dụng"),
                SheetUiKit.elevatedSurfaceColor(p.elevated), p.text, v -> {
                    dlg.dismiss();
                    bridge.openAppInfo(pkg);
                });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.rightMargin = dp(6);
        footBtns.addView(infoBtn, ilp);
        TextView uninstallBtn = pillButton(tr("Uninstall", "Gỡ cài đặt"),
                SheetUiKit.elevatedSurfaceColor(p.elevated), 0xFFFF6B6B, v -> {
                    dlg.dismiss();
                    bridge.requestUninstall(pkg);
                });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ulp.leftMargin = dp(6);
        footBtns.addView(uninstallBtn, ulp);
        body.addView(footBtns);

        dlg.show();
    }

    // =========================================================================
    // 3. USAGE BREAKER MINDFUL PAUSE DIALOG
    // =========================================================================
    public void showUsageBreakerPrompt(String pkg, String appLabel, int usedMins, int limitMins, int launches) {
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);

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
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
        card.addView(headerTitle(tr("Your Agenda", "Lịch trình của bạn"), p));

        boolean hidePreview = !readConfig().optBoolean("show_calendar_preview", true);
        LinearLayout hidePreviewRow = toggleRow(
                tr("Hide preview on Home", "Ẩn xem trước trên màn hình chính"),
                tr("Hide upcoming event line under the date", "Tắt dòng sự kiện sắp tới dưới ngày tháng"),
                hidePreview, p, checked -> {
                    try {
                        JSONObject c = readConfig();
                        c.put("show_calendar_preview", !checked);
                        commitConfig(c, false);
                    } catch (Throwable ignored) {}
                });

        boolean granted = activity.checkSelfPermission(Manifest.permission.READ_CALENDAR)
                == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            card.addView(actionRow(tr("Calendar access not granted", "Chưa cấp quyền Lịch"),
                    tr("Grant permission to show upcoming events on Home", "Cấp quyền để hiển thị sự kiện sắp tới trên màn hình chính"), p, null));
            card.addView(hidePreviewRow);
            LinearLayout permBtns = new LinearLayout(activity);
            permBtns.setOrientation(LinearLayout.HORIZONTAL);
            permBtns.setPadding(0, dp(8), 0, 0);
            permBtns.addView(pillButton(tr("Grant Calendar Access", "Cấp quyền đọc Lịch"), p.accent, p.accentOn, v -> {
                dlg.dismiss();
                host.requestRuntimePermission(Manifest.permission.READ_CALENDAR, 101);
            }));
            TextView openCalBtn = pillButton(tr("Open Calendar App", "Mở ứng dụng Lịch"),
                    SheetUiKit.elevatedSurfaceColor(p.elevated), p.text, v -> {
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
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = compactSheetScroll(body, 140);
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
        card.addView(scroll);

        View sep = new View(activity);
        sep.setBackgroundColor(p.divider);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f)));
        slp.topMargin = dp(6);
        slp.bottomMargin = dp(4);
        card.addView(sep, slp);
        card.addView(hidePreviewRow);

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, dp(8), 0, 0);
        footer.addView(pillButton(tr("+ New Event", "+ Thêm sự kiện"), p.accent, p.accentOn, v -> {
            dlg.dismiss();
            bridge.openCreateCalendarEvent();
        }));
        TextView openCalBtn = pillButton(tr("Open Calendar App", "Mở ứng dụng Lịch"),
                SheetUiKit.elevatedSurfaceColor(p.elevated), p.text, v -> {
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
        if (dlg instanceof SheetUiKit.DismissibleDialog) {
            ((SheetUiKit.DismissibleDialog) dlg).dismissImmediate();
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
        SheetUiKit.Pal p = SheetUiKit.palette();
        SheetUiKit.FloatingCardSheet sheet = createFloatingCard(p);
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
        SheetUiKit.Pal p = SheetUiKit.palette();
        String appLabel = findAppLabel(pkg);
        String appAct = findAppActivity(pkg);
        List<MLauncherNotificationListener.NotificationDetail> items =
                MLauncherNotificationListener.getNotificationsForPackage(pkg, primaryKey);
        final List<MLauncherNotificationListener.NotificationDetail> liveItems = new ArrayList<>(items);

        SheetUiKit.FloatingCardSheet sheet = createFloatingCard(p);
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
            if (dlg instanceof SheetUiKit.DismissibleDialog) {
                ((SheetUiKit.DismissibleDialog) dlg).dismissImmediate();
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
                box.setBackground(SheetUiKit.makeInnerCardBg(activity, p, 16f));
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
                                card, new ChangeBounds().setDuration(180).setInterpolator(SheetUiKit.ENTER_INTERP));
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
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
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
        SheetUiKit.Pal p = SheetUiKit.palette();
        JSONObject cfg = readConfig();
        JSONObject theme = cfg.optJSONObject("theme");
        if (theme == null) theme = new JSONObject();
        final JSONObject themeObj = theme;

        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
        card.addView(headerTitle(tr("M Launcher Settings", "Cài đặt M Launcher"), p));

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = compactSheetScroll(body, 110);
        card.addView(scroll);

        // --- APP ORGANIZATION ---
        body.addView(sectionLabel(tr("App Organization", "Sắp xếp ứng dụng"), p));
        body.addView(actionRow(tr("Edit Favorites", "Chỉnh sửa Yêu thích"),
                tr("Pin, unpin & reorder home screen apps", "Ghim, bỏ ghim ứng dụng trên màn hình chính"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> FavoritesSheet.showEditFavoritesSheet(this));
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
        body.addView(sliderRow(
                tr("Clock Size (%)", "Kích thước đồng hồ (%)"),
                (int) Math.round(cfg.optDouble("clock_scale", 1.0) * 100.0),
                60, 180, p, val -> {
                    try {
                        cfg.put("clock_scale", val / 100.0);
                        commitConfigLive(cfg);
                    } catch (Throwable ignored) {}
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
        String curAppColorLabel = AppearanceSheets.describeAppNameColor(curAppColor);
        body.addView(actionRow(tr("Interface & Text Color", "Màu chữ & Giao diện"),
                tr("Current: ", "Hiện tại: ") + curAppColorLabel + tr(" · Synced everywhere", " · Đồng bộ toàn bộ"), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> AppearanceSheets.showAppNameColorPicker(this, cfg, themeObj));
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
                    openSubSheet(() -> showSettingsInternal(true), () -> AppearanceSheets.showIconPackPicker(this, cfg, themeObj));
                }));
        int curIconColor = (int) themeObj.optLong("icon_color", 0L);
        body.addView(actionRow(tr("Icon Color", "Màu biểu tượng"),
                tr("Current: ", "Hiện tại: ") + AppearanceSheets.describeIconColor(curIconColor) + " · M Linear Gradient", p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> AppearanceSheets.showIconColorPicker(this, cfg, themeObj));
                }));
        String curShape = themeObj.optString("icon_shape", "System");
        body.addView(actionRow(tr("Icon Shape", "Hình dạng biểu tượng"),
                tr("Current: ", "Hiện tại: ") + I18n.optionLabel(curShape), p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> AppearanceSheets.showIconShapePicker(this, cfg, themeObj));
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
                commitConfigLive(cfg);
            } catch (Throwable ignored) {}
        }));
        body.addView(sliderRow(tr("Font Scale (%)", "Cỡ chữ (%)"), (int) (themeObj.optDouble("font_scale", 1.0) * 100), 80, 120, p, val -> {
            try {
                themeObj.put("font_scale", val / 100.0);
                cfg.put("theme", themeObj);
                commitConfigLive(cfg);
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
                        openSubSheet(() -> showSettingsInternal(true), () -> AppearanceSheets.showUnderlayWallpaperOptions(this));
                    }
                }));
        body.addView(sliderRow(tr("Dim Wallpaper (%)", "Làm tối hình nền (%)"), (int) (themeObj.optDouble("wallpaper_dim_alpha", 0.36) * 100), 0, 80, p, val -> {
            try {
                themeObj.put("wallpaper_dim_alpha", val / 100.0);
                cfg.put("theme", themeObj);
                commitConfigLive(cfg);
            } catch (Throwable ignored) {}
        }));
        body.addView(toggleRow(
                tr("Liquid Glass Effect", "Hiệu ứng kính lỏng (Liquid Glass)"),
                tr("Translucent specular glass with real-time blur", "Kính mờ phản chiếu ánh sáng & làm mờ nền thời gian thực"),
                themeObj.optBoolean("liquid_glass", true), p, checked -> {
                    try {
                        float curTr = (float) themeObj.optDouble("dialog_transparency", 0.18);
                        themeObj.put("liquid_glass", checked);
                        cfg.put("theme", themeObj);
                        SheetUiKit.syncGlassCache(checked, curTr);
                        NativeEngine.nativeUpdateConfigJson(cfg.toString());
                        host.saveConfigAsync();
                        host.onStateMutated(false);
                        card.setBackground(SheetUiKit.makeFloatingCardBg(activity, p));
                    } catch (Throwable ignored) {}
                }));
        body.addView(sliderRow(
                tr("Dialog Transparency (%)", "Độ trong suốt hộp thoại (%)"),
                (int) Math.round(themeObj.optDouble("dialog_transparency", 0.18) * 100.0),
                0, 75, p, val -> {
                    try {
                        float trVal = val / 100.0f;
                        boolean lg = themeObj.optBoolean("liquid_glass", true);
                        themeObj.put("dialog_transparency", trVal);
                        cfg.put("theme", themeObj);
                        SheetUiKit.syncGlassCache(lg, trVal);
                        NativeEngine.nativeUpdateConfigJson(cfg.toString());
                        host.onStateMutated(false);
                        // Live real-time preview directly on the active Settings sheet (0 JNI, 0 disk I/O)
                        card.setBackground(SheetUiKit.makeFloatingCardBg(activity, p));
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
        String hzLabel = AppearanceSheets.describeRefreshRate(curHz, hwMaxHz);
        body.addView(actionRow(tr("Display Refresh Rate", "Tần số quét màn hình"),
                hzLabel, p, v -> {
                    lastSettingsScrollY = scroll.getScrollY();
                    openSubSheet(() -> showSettingsInternal(true), () -> AppearanceSheets.showRefreshRatePicker(this, cfg));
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
            long vCode = SheetUiKit.getPackageVersionCode(pi);
            verLabel = "M Launcher v" + pi.versionName + " (Build " + vCode + ")";
        } catch (Throwable ignored) {}
        body.addView(actionRow(tr("Version", "Phiên bản"), verLabel, p, null));

        if (restoreScroll && lastSettingsScrollY > 0) {
            final int targetY = lastSettingsScrollY;
            scroll.post(() -> scroll.scrollTo(0, targetY));
        }

        dlg.show();
    }

    private void showHiddenAppsSheet() {
        SheetUiKit.Pal p = SheetUiKit.palette();
        JSONObject cfg = readConfig();
        JSONArray hidden = cfg.optJSONArray("hidden_apps");
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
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
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
        card.addView(headerTitle(tr("Usage Recap (Today)", "Thống kê hôm nay"), p));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = compactSheetScroll(body, 120);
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
        card.addView(scroll);
        dlg.show();
    }

    private void showBackupRestoreSheet() {
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
        card.addView(headerTitle(tr("Backup & Restore", "Sao lưu & Khôi phục"), p));

        LinearLayout fileBtns = new LinearLayout(activity);
        fileBtns.setOrientation(LinearLayout.HORIZONTAL);
        fileBtns.setPadding(0, dp(4), 0, dp(14));
        fileBtns.addView(pillButton(tr("Export .json File", "Xuất tệp .json"), p.accent, p.accentOn, v -> {
            dlg.dismiss();
            host.onRequestExportBackupFile();
        }));
        TextView importFileBtn = pillButton(tr("Import .json File", "Nhập tệp .json"), p.elevated, p.text, v -> {
            dlg.dismiss();
            host.onRequestImportBackupFile();
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = dp(10);
        fileBtns.addView(importFileBtn, flp);
        card.addView(fileBtns);

        TextView clipLabel = sectionLabel(tr("Or Clipboard JSON", "Hoặc sao chép / dán JSON"), p);
        clipLabel.setPadding(dp(2), dp(2), dp(2), dp(6));
        card.addView(clipLabel);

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
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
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
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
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

    private interface ChoiceListener { void onPick(String choice); }
    private void showChoiceSheet(String title, String[] choices, ChoiceListener listener) {
        SheetUiKit.Pal p = SheetUiKit.palette();
        LinearLayout card = cardContainer(p);
        Dialog dlg = buildSheetDialog(card, false);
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

    interface SliderListener { void onChanged(int val); }
    LinearLayout sliderRow(String title, int current, int min, int max, SheetUiKit.Pal p, SliderListener listener) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        TextView lbl = new TextView(activity);
        lbl.setText(title + ": " + current);
        lbl.setTextColor(p.text);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lbl.setTypeface(weightTypeface(600));
        box.addView(lbl);

        SeekBar sb = new SeekBar(activity);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        int accentTint = SheetUiKit.switchCheckedColor(p);
        sb.setProgressTintList(ColorStateList.valueOf(accentTint));
        sb.setThumbTintList(ColorStateList.valueOf(accentTint));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                lbl.setText(title + ": " + v);
                if (fromUser) listener.onChanged(v);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                host.saveConfigAsync();
            }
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

}
