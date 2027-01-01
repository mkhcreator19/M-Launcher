package com.m.launcher;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Main CATEGORY_HOME Launcher Activity for M Launcher.
 * Hosts the Rust-driven MLauncherCanvasView.
 */
public class HomeActivity extends Activity implements MLauncherCanvasView.ActionCallback, SheetsController.Host {
    private static final int REQ_PICK_UNDERLAY_WALLPAPER = 4091;
    private static final int REQ_EXPORT_BACKUP_JSON = 1002;
    private static final int REQ_IMPORT_BACKUP_JSON = 1003;
    private static final int MAX_BACKUP_IMPORT_BYTES = 4 * 1024 * 1024;
    private AndroidBridge bridge;
    private MLauncherCanvasView canvasView;
    private SheetsController sheets;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Object backInvokedCallback;
    private Object wallpaperColorsListener;

    private volatile JSONObject cachedWeather = null;
    private long lastWeatherFetchMs = 0L;
    private volatile boolean weatherFetchInFlight = false;
    private int hardwareMaxRefreshRateHz = 60;
    private Boolean appliedAllowRotation = null;
    private Boolean appliedHideStatusBar = null;
    private Integer appliedMaxRefreshHz = null;
    private boolean wallpaperOffsetsInitialized = false;

    private final BroadcastReceiver systemReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String act = intent.getAction();
            if (Intent.ACTION_TIME_TICK.equals(act)
                    || Intent.ACTION_TIME_CHANGED.equals(act)
                    || Intent.ACTION_DATE_CHANGED.equals(act)
                    || Intent.ACTION_BATTERY_CHANGED.equals(act)) {
                bridge.syncTimeFastToRust();
                canvasView.invalidate();
                bg.execute(() -> {
                    bridge.syncTimeAndBatteryToRust();
                    main.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            canvasView.invalidate();
                        }
                    });
                });
            } else if (Intent.ACTION_HEADSET_PLUG.equals(act)) {
                bg.execute(() -> {
                    bridge.syncAudioConnectedToRust();
                    main.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            canvasView.invalidate();
                        }
                    });
                });
            } else if (Intent.ACTION_PACKAGE_ADDED.equals(act)
                    || Intent.ACTION_PACKAGE_REMOVED.equals(act)
                    || Intent.ACTION_PACKAGE_CHANGED.equals(act)) {
                if (intent.getData() != null && intent.getData().getSchemeSpecificPart() != null) {
                    String changedPkg = intent.getData().getSchemeSpecificPart();
                    if (changedPkg.equals(bridge.getConfiguredIconPackPackage())) {
                        bridge.invalidateIconCache();
                    } else {
                        bridge.invalidateSinglePackageIcon(changedPkg);
                    }
                }
                reloadAppsAsync();
            } else if (isLegacyWallpaperChangedAction(act)
                    || Intent.ACTION_CONFIGURATION_CHANGED.equals(act)
                    || "intent.action.theme.changed".equals(act)
                    || "vivo.intent.action.ICON_RADUIS_CHANGE".equals(act)) {
                bg.execute(() -> {
                    bridge.syncWallpaperColorsToRust();
                    bridge.syncSystemIconSettingsIfChanged();
                    main.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            canvasView.invalidate();
                        }
                    });
                });
            } else if (Intent.ACTION_USER_PRESENT.equals(act)) {
                main.postDelayed(HomeActivity.this::syncWallpaperPositionSafe, 80L);
                bg.execute(() -> {
                    bridge.syncWallpaperColorsToRust();
                    main.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            canvasView.invalidate();
                        }
                    });
                });
            } else if (Intent.ACTION_LOCALE_CHANGED.equals(act)) {
                bridge.syncTimeFastToRust();
                reloadAppsAsync();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        bridge = new AndroidBridge(this);
        NativeEngine.loadConfigFromDisk(this);
        bridge.syncSystemIconSettingsIfChanged();
        sheets = new SheetsController(this, bridge, this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        canvasView = new MLauncherCanvasView(this, bridge, this);
        canvasView.setBackgroundColor(Color.TRANSPARENT);
        bridge.setOnIconLoadedCallback(() -> canvasView.postInvalidate());
        root.addView(canvasView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
        Window w = getWindow();
        if (w != null) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
            View decor = w.getDecorView();
            if (decor != null) {
                decor.setBackgroundColor(Color.TRANSPARENT);
            }
        }
        applyWindowConfigFromRust(true);
        bridge.loadUnderlayWallpaperAsync(() -> main.post(() -> {
            if (!isFinishing() && !isDestroyed() && canvasView != null) {
                canvasView.invalidate();
            }
        }));

        bridge.syncTimeFastToRust();
        bg.execute(() -> {
            bridge.syncTimeAndBatteryToRust();
            bridge.syncWallpaperColorsToRust();
            bridge.syncAudioConnectedToRust();
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    canvasView.invalidate();
                }
            });
        });

        MLauncherNotificationListener.setUiListener(new MLauncherNotificationListener.Listener() {
            @Override public void onNotificationsUpdated() { main.post(() -> canvasView.invalidate()); }
            @Override public void onMediaUpdated() { main.post(() -> canvasView.invalidate()); }
        });

        registerReceivers();
        registerModernCallbacks();
        reloadAppsAsync();
        syncExternalDataAsync();
        refreshWeatherAsync(false);
    }

    private void registerModernCallbacks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                android.window.OnBackInvokedCallback cb = this::handleBackPressed;
                backInvokedCallback = cb;
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            } catch (Throwable ignored) {}
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(this);
                android.app.WallpaperManager.OnColorsChangedListener listener = (colors, which) -> {
                    bg.execute(() -> {
                        bridge.syncWallpaperColorsToRust();
                        main.post(() -> {
                            if (!isFinishing() && !isDestroyed() && canvasView != null) {
                                canvasView.invalidate();
                            }
                        });
                    });
                };
                wallpaperColorsListener = listener;
                wm.addOnColorsChangedListener(listener, main);
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (sheets != null) {
            sheets.dismissActiveSheet();
        }
        NativeEngine.nativeOnHomePressed();
        if (Boolean.TRUE.equals(appliedHideStatusBar)) {
            reapplyHiddenStatusBarIfVisible();
        }
        canvasView.invalidate();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (sheets != null) {
            sheets.dismissActiveSheet();
        }
        NativeEngine.nativeOnHomePressed();
        if (canvasView != null) {
            canvasView.invalidate();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyWindowConfigFromRust(false);
        bg.execute(() -> {
            bridge.syncTimeAndBatteryToRust();
            bridge.syncWallpaperColorsToRust();
            bridge.syncSystemIconSettingsIfChanged();
            main.post(() -> {
                if (!isFinishing() && !isDestroyed() && canvasView != null) {
                    canvasView.invalidate();
                }
            });
        });
        if (canvasView != null) {
            canvasView.invalidate();
        }
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!wallpaperOffsetsInitialized) {
            Window w = getWindow();
            if (w != null && w.getDecorView() != null) {
                w.getDecorView().post(this::syncWallpaperPositionSafe);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        bridge.syncTimeFastToRust();
        canvasView.invalidate();
        if (Boolean.TRUE.equals(appliedHideStatusBar)) {
            reapplyHiddenStatusBarIfVisible();
        }
        setBackdropBlurActive(false);
        bg.execute(() -> {
            bridge.syncTimeAndBatteryToRust();
            bridge.syncAudioConnectedToRust();
            bridge.syncWallpaperColorsToRust();
            bridge.syncSystemIconSettingsIfChanged();
            bridge.syncUsageStatsToRust();
            bridge.syncCalendarToRust();
            main.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    canvasView.invalidate();
                }
            });
        });
        refreshWeatherAsync(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && Boolean.TRUE.equals(appliedHideStatusBar)) {
            reapplyHiddenStatusBarIfVisible();
        }
    }

    @Override
    public void onSheetDismissed() {
        setBackdropBlurActive(false);
        if (Boolean.TRUE.equals(appliedHideStatusBar)) {
            getWindow().getDecorView().post(this::reapplyHiddenStatusBarIfVisible);
        }
    }

    @Override
    public void onDialogVisibilityChanged(boolean visible) {
        setBackdropBlurActive(visible);
    }

    @Override
    public void saveConfigAsync() {
        bg.execute(() -> NativeEngine.saveConfigToDisk(HomeActivity.this));
    }

    private void setBackdropBlurActive(boolean active) {
        if (canvasView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            if (active && SheetUiKit.isLiquidGlassEnabled() && !SheetUiKit.isGlassBlurSupported(this)) {
                canvasView.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                        22f, 22f, android.graphics.Shader.TileMode.CLAMP));
            } else {
                canvasView.setRenderEffect(null);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (sheets != null) {
            sheets.dismissActiveSheet();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) backInvokedCallback);
            } catch (Throwable ignored) {}
            backInvokedCallback = null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && wallpaperColorsListener != null) {
            try {
                android.app.WallpaperManager.getInstance(this).removeOnColorsChangedListener(
                        (android.app.WallpaperManager.OnColorsChangedListener) wallpaperColorsListener);
            } catch (Throwable ignored) {}
            wallpaperColorsListener = null;
        }
        try { unregisterReceiver(systemReceiver); } catch (Throwable ignored) {}
        MLauncherNotificationListener.setUiListener(null);
        bridge.shutdown();
        bg.shutdownNow();
    }

    private void syncWallpaperPositionSafe() {
        if (isFinishing() || isDestroyed()) return;
        Window w = getWindow();
        if (w == null) return;
        View decor = w.getDecorView();
        if (decor == null) return;
        IBinder token = decor.getWindowToken();
        if (token == null) return;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(this);
            wm.setWallpaperOffsetSteps(0f, 0f);
            wm.setWallpaperOffsets(token, 0.5f, 0.5f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WallpaperManager.class
                        .getMethod("setWallpaperZoomOut", IBinder.class, float.class)
                        .invoke(wm, token, 0f);
            }
            wallpaperOffsetsInitialized = true;
        } catch (Throwable ignored) {}
    }

    private void reapplyHiddenStatusBarIfVisible() {
        Window w = getWindow();
        if (w == null) return;
        View decor = w.getDecorView();
        if (decor == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsets rootInsets = decor.getRootWindowInsets();
            if (rootInsets == null || rootInsets.isVisible(WindowInsets.Type.statusBars())) {
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl == null) {
                    ctrl = decor.getWindowInsetsController();
                }
                if (ctrl != null) {
                    ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    ctrl.hide(WindowInsets.Type.statusBars());
                }
            }
        } else {
            applyStatusBarVisibility(w, true);
        }
    }

    private void handleBackPressed() {
        if (NativeEngine.nativeOnBackPressed()) {
            canvasView.invalidate();
        }
        // Launchers intentionally stay on Home instead of exiting on Back
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBackPressed();
    }

    @SuppressWarnings("deprecation")
    private static void addLegacyWallpaperAction(IntentFilter filter) {
        filter.addAction(Intent.ACTION_WALLPAPER_CHANGED);
    }

    @SuppressWarnings("deprecation")
    private static boolean isLegacyWallpaperChangedAction(String action) {
        return Intent.ACTION_WALLPAPER_CHANGED.equals(action);
    }

    private void registerReceivers() {
        IntentFilter sys = new IntentFilter();
        sys.addAction(Intent.ACTION_TIME_TICK);
        sys.addAction(Intent.ACTION_TIME_CHANGED);
        sys.addAction(Intent.ACTION_DATE_CHANGED);
        sys.addAction(Intent.ACTION_BATTERY_CHANGED);
        sys.addAction(Intent.ACTION_HEADSET_PLUG);
        addLegacyWallpaperAction(sys);
        sys.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        sys.addAction("intent.action.theme.changed");
        sys.addAction("vivo.intent.action.ICON_RADUIS_CHANGE");
        sys.addAction(Intent.ACTION_USER_PRESENT);
        sys.addAction(Intent.ACTION_LOCALE_CHANGED);
        IntentFilter pkg = new IntentFilter();
        pkg.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkg.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkg.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkg.addDataScheme("package");

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, sys, Context.RECEIVER_EXPORTED);
            registerReceiver(systemReceiver, pkg, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(systemReceiver, sys);
            registerReceiver(systemReceiver, pkg);
        }
    }

    private void reloadAppsAsync() {
        bg.execute(() -> {
            bridge.loadInstalledAppsAndPushToRust();
            NativeEngine.saveConfigToDisk(this);
            bridge.syncAllShortcutsToRust();
            main.post(() -> canvasView.invalidate());
        });
    }

    private void syncExternalDataAsync() {
        bg.execute(() -> {
            bridge.syncCalendarToRust();
            bridge.syncContactsToRust();
            bridge.syncUsageStatsToRust();
            main.post(() -> canvasView.invalidate());
        });
    }

    @Override
    public void refreshWeatherAsync(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && cachedWeather != null && (now - lastWeatherFetchMs) < 30 * 60_000L) {
            return;
        }
        if (weatherFetchInFlight) return;
        weatherFetchInFlight = true;
        bg.execute(() -> {
            try {
                JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
                if (!cfg.optBoolean("show_weather", true)) {
                    lastWeatherFetchMs = System.currentTimeMillis();
                    return;
                }
                String locName = cfg.optString("weather_location_name", "");
                double lat = cfg.optDouble("weather_lat", Double.NaN);
                double lon = cfg.optDouble("weather_lon", Double.NaN);
                if (Double.isNaN(lat) || Double.isNaN(lon)) {
                    double[] gps = bridge.getLastCoarseLocation();
                    if (gps != null) {
                        lat = gps[0];
                        lon = gps[1];
                        if (locName.isEmpty()) locName = "Local";
                    } else {
                        // Sensible default (Ho Chi Minh City) until user chooses a city or grants location
                        lat = 10.8231;
                        lon = 106.6297;
                        locName = I18n.t("Ho Chi Minh City", "TP. Hồ Chí Minh");
                    }
                }
                JSONObject w = bridge.fetchWeatherOpenMeteo(lat, lon, locName);
                if (w != null) {
                    cachedWeather = w;
                    lastWeatherFetchMs = System.currentTimeMillis();
                    main.post(() -> {
                        if (!isFinishing() && !isDestroyed() && canvasView != null) canvasView.invalidate();
                    });
                }
            } catch (Throwable ignored) {
            } finally {
                weatherFetchInFlight = false;
            }
        });
    }

    @Override
    public JSONObject getCachedWeather() {
        return cachedWeather;
    }

    @SuppressWarnings("deprecation")
    static void applyStatusBarVisibility(Window w, boolean hideStatus) {
        if (w == null) return;
        View decor = w.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = w.getAttributes();
            int targetCutout = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            if (lp.layoutInDisplayCutoutMode != targetCutout) {
                lp.layoutInDisplayCutoutMode = targetCutout;
                w.setAttributes(lp);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl == null && decor != null) {
                ctrl = decor.getWindowInsetsController();
            }
            if (ctrl != null) {
                if (hideStatus) {
                    ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    ctrl.hide(WindowInsets.Type.statusBars());
                } else {
                    ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
                    ctrl.show(WindowInsets.Type.statusBars());
                }
            }
            if (decor != null) {
                decor.requestApplyInsets();
            }
        } else if (decor != null) {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (hideStatus) {
                flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            }
            decor.setSystemUiVisibility(flags);
            decor.requestApplyInsets();
        }
    }

    private void applyWindowConfigFromRust(boolean force) {
        try {
            JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
            boolean allowRot = cfg.optBoolean("allow_rotation", false);
            if (force || appliedAllowRotation == null || appliedAllowRotation != allowRot) {
                appliedAllowRotation = allowRot;
                setRequestedOrientation(allowRot
                        ? ActivityInfo.SCREEN_ORIENTATION_USER
                        : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            }

            boolean hideStatus = cfg.optBoolean("hide_status_bar", false);
            if (force || appliedHideStatusBar == null || appliedHideStatusBar != hideStatus) {
                appliedHideStatusBar = hideStatus;
                applyStatusBarVisibility(getWindow(), hideStatus);
                if (sheets != null) {
                    sheets.applyStatusBarVisibilityToActiveDialog(hideStatus);
                }
            }

            int maxHz = cfg.optInt("max_refresh_rate_hz", 144);
            if (force || appliedMaxRefreshHz == null || appliedMaxRefreshHz != maxHz) {
                appliedMaxRefreshHz = maxHz;
                applyRefreshRateFromRust(maxHz);
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private void applyRefreshRateFromRust(int maxHz) {
        try {
            Display display = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? getDisplay() : null;
            if (display == null) {
                display = getWindowManager().getDefaultDisplay();
            }
            if (display == null) return;

            Display.Mode curMode = display.getMode();
            int curW = curMode.getPhysicalWidth();
            int curH = curMode.getPhysicalHeight();
            Display.Mode[] modes = display.getSupportedModes();

            float maxSupportedFps = curMode.getRefreshRate();
            Display.Mode bestMode = null;
            float bestFps = 0f;

            for (Display.Mode m : modes) {
                if (m.getPhysicalWidth() == curW && m.getPhysicalHeight() == curH) {
                    float fps = m.getRefreshRate();
                    if (fps > maxSupportedFps) {
                        maxSupportedFps = fps;
                    }
                    if (maxHz > 0 && fps <= maxHz + 0.5f && fps > bestFps) {
                        bestFps = fps;
                        bestMode = m;
                    }
                }
            }
            hardwareMaxRefreshRateHz = Math.round(maxSupportedFps);

            WindowManager.LayoutParams lp = getWindow().getAttributes();
            int targetModeId = 0;
            float targetFps = 0f;
            float viewRate = 0f;

            if (maxHz == 0) {
                targetModeId = 0;
                targetFps = 0f;
                viewRate = 0f;
            } else if (bestMode != null) {
                // On API 30+, avoid hard preferredDisplayModeId so OEM LTPO/UDFPS mode groups don't clash
                targetModeId = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? 0 : bestMode.getModeId();
                targetFps = bestMode.getRefreshRate();
                viewRate = bestMode.getRefreshRate();
            }

            if (lp.preferredDisplayModeId != targetModeId || Math.abs(lp.preferredRefreshRate - targetFps) > 0.01f) {
                lp.preferredDisplayModeId = targetModeId;
                lp.preferredRefreshRate = targetFps;
                lp.flags |= WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER;
                getWindow().setAttributes(lp);
                android.util.Log.i("MLauncher", "Display refresh target=" + maxHz + "Hz, hwMax="
                        + hardwareMaxRefreshRateHz + "Hz, selectedMode=" + targetModeId + " (" + targetFps + "Hz)");
            }
            if (canvasView != null) {
                canvasView.setTargetRefreshRate(viewRate);
            }
        } catch (Throwable t) {
            android.util.Log.w("MLauncher", "applyRefreshRateFromRust failed", t);
        }
    }

    @Override
    public int getHardwareMaxRefreshRateHz() {
        return hardwareMaxRefreshRateHz;
    }

    // =========================================================================
    // RUST ACTION DISPATCHER
    // =========================================================================
    @Override
    public void onRustActions(String actionsJson) {
        if (actionsJson == null || actionsJson.isEmpty() || "[]".equals(actionsJson)) return;
        try {
            JSONArray arr = new JSONArray(actionsJson);
            for (int i = 0; i < arr.length(); i++) {
                dispatchSingleAction(arr.getJSONObject(i));
            }
        } catch (Throwable ignored) {}
    }

    private void dispatchSingleAction(JSONObject act) {
        String type = act.optString("type");
        switch (type) {
            case "HapticTick":
                canvasView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                break;
            case "LaunchApp":
                bridge.launchApp(
                        act.optString("package_name"),
                        act.optString("activity_name"),
                        canvasView,
                        Math.round(canvasView.getLastTapX()),
                        Math.round(canvasView.getLastTapY()));
                break;
            case "ShowUsageBreakerPrompt":
                sheets.showUsageBreakerPrompt(
                        act.optString("package_name"),
                        act.optString("app_label"),
                        act.optInt("used_minutes"),
                        act.optInt("limit_minutes"),
                        act.optInt("launches_today"));
                break;
            case "OpenPopupForApp":
                sheets.showAppPopup(act.optString("package_name"));
                break;
            case "OpenSmartSearch":
                sheets.showSmartSearch();
                break;
            case "OpenVoiceSearch":
                try {
                    Intent vi = new Intent("android.speech.action.WEB_SEARCH");
                    vi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(vi);
                } catch (Throwable t) {
                    sheets.showSmartSearch();
                }
                break;
            case "OpenSettings":
                sheets.showSettings();
                break;
            case "OpenCalendarAgenda":
                sheets.showCalendarAgenda();
                break;
            case "OpenWeatherForecast":
                if (!bridge.openWeatherApp()) {
                    Toast.makeText(this, I18n.t(
                            "No enabled Weather app found on this device",
                            "Không tìm thấy ứng dụng Thời tiết đang bật trên máy"), Toast.LENGTH_SHORT).show();
                }
                break;
            case "OpenNotificationSummary":
                sheets.showNotificationSummary();
                break;
            case "OpenClockApp":
                bridge.openClockApp();
                break;
            case "ExpandNotificationShade":
                bridge.expandNotificationShade();
                break;
            case "QuickLockScreen":
                if (!MLauncherAccessibilityService.lockScreen()) {
                    Toast.makeText(this, I18n.t(
                            "Enable M Launcher Quick Lock in Accessibility Settings",
                            "Hãy bật Khóa nhanh M Launcher trong Trợ năng (Accessibility)"), Toast.LENGTH_SHORT).show();
                    bridge.openAccessibilitySettings();
                }
                break;
            case "MediaControl":
                MLauncherNotificationListener.controlMedia(this, act.optString("command"));
                break;
            case "OpenNotification":
                String notifKey = act.optString("key");
                if (!MLauncherNotificationListener.isWeatherNotification(notifKey, null) || !bridge.openWeatherApp()) {
                    MLauncherNotificationListener.openNotification(this, notifKey);
                }
                break;
            case "ViewNotificationDetail":
                sheets.showNotificationDetail(act.optString("key"), act.optString("package_name"));
                break;
            case "DismissNotification":
                MLauncherNotificationListener.dismissNotification(act.optString("key"));
                break;
            case "ReplyNotification":
                sheets.showDirectReplyDialog(act.optString("key"));
                break;
        }
    }

    @Override
    public void requestLaunchAppChecked(String pkg, String act, boolean bypassBreaker) {
        try {
            String res = NativeEngine.nativeRequestLaunchApp(pkg, act, System.currentTimeMillis(), bypassBreaker);
            dispatchSingleAction(new JSONObject(res));
        } catch (Throwable ignored) {}
    }

    @Override
    public void onStateMutated(boolean iconsChanged) {
        if (iconsChanged) bridge.invalidateIconCache();
        applyWindowConfigFromRust(true);
        canvasView.invalidate();
    }

    @Override
    public void requestRuntimePermission(String perm, int reqCode) {
        requestPermissions(new String[]{ perm }, reqCode);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void requestPickUnderlayWallpaper() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Intent pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
                pick.setType("image/*");
                startActivityForResult(pick, REQ_PICK_UNDERLAY_WALLPAPER);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            Intent doc = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            doc.addCategory(Intent.CATEGORY_OPENABLE);
            doc.setType("image/*");
            startActivityForResult(doc, REQ_PICK_UNDERLAY_WALLPAPER);
            return;
        } catch (Throwable ignored) {}
        try {
            Intent get = new Intent(Intent.ACTION_GET_CONTENT);
            get.setType("image/*");
            startActivityForResult(get, REQ_PICK_UNDERLAY_WALLPAPER);
        } catch (Throwable t) {
            Toast.makeText(this, I18n.t(
                    "Could not open image picker",
                    "Không thể mở bộ chọn ảnh"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRequestExportBackupFile() {
        try {
            String dateTag = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    .format(new java.util.Date());
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "mlauncher-backup-" + dateTag + ".json");
            startActivityForResult(intent, REQ_EXPORT_BACKUP_JSON);
        } catch (Throwable t) {
            Toast.makeText(this, I18n.t(
                    "Could not open file saver",
                    "Không thể mở trình lưu tệp"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRequestImportBackupFile() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                    "application/json", "text/plain", "application/octet-stream"
            });
            startActivityForResult(intent, REQ_IMPORT_BACKUP_JSON);
        } catch (Throwable t) {
            Toast.makeText(this, I18n.t(
                    "Could not open file picker",
                    "Không thể mở trình chọn tệp"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();

        if (requestCode == REQ_EXPORT_BACKUP_JSON) {
            bg.execute(() -> {
                boolean ok = false;
                try {
                    String json = NativeEngine.nativeCreateBackupJson(System.currentTimeMillis());
                    try (java.io.OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                        if (os != null) {
                            os.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            os.flush();
                            ok = true;
                        }
                    }
                } catch (Throwable ignored) {}
                final boolean saved = ok;
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this,
                            saved ? I18n.t("Backup .json exported!", "Đã xuất tệp sao lưu .json!")
                                  : I18n.t("Failed to export backup file", "Xuất tệp sao lưu thất bại"),
                            Toast.LENGTH_SHORT).show();
                });
            });
            return;
        }

        if (requestCode == REQ_IMPORT_BACKUP_JSON) {
            bg.execute(() -> {
                boolean ok = false;
                try (java.io.InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is != null) {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int total = 0;
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            total += n;
                            if (total > MAX_BACKUP_IMPORT_BYTES) {
                                bos = null;
                                break;
                            }
                            bos.write(buf, 0, n);
                        }
                        if (bos != null) {
                            String json = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                            if (NativeEngine.nativeRestoreBackupJson(json)) {
                                NativeEngine.saveConfigToDisk(this);
                                ok = true;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
                final boolean restored = ok;
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (restored) {
                        SheetUiKit.invalidateGlassCache();
                        bridge.invalidateIconCache();
                        applyWindowConfigFromRust(true);
                        if (canvasView != null) canvasView.invalidate();
                        Toast.makeText(this,
                                I18n.t("Backup restored from file!", "Đã khôi phục cấu hình từ tệp!"),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this,
                                I18n.t("Invalid or oversized backup JSON file", "Tệp JSON sao lưu không hợp lệ hoặc quá lớn"),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            });
            return;
        }

        if (requestCode == REQ_PICK_UNDERLAY_WALLPAPER) {
            int targetW = canvasView != null ? canvasView.getWidth() : 0;
            int targetH = canvasView != null ? canvasView.getHeight() : 0;
            if (targetW <= 0 || targetH <= 0) {
                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                targetW = dm.widthPixels;
                targetH = dm.heightPixels;
            }
            final int fw = targetW;
            final int fh = targetH;
            bg.execute(() -> {
                boolean ok = bridge.saveUnderlayWallpaperFromUri(uri, fw, fh);
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this,
                            ok ? I18n.t("Anti-black wallpaper enabled", "Đã bật ảnh nền chống chớp đen")
                               : I18n.t("Could not load selected image", "Không thể đọc ảnh đã chọn"),
                            Toast.LENGTH_SHORT).show();
                    if (ok && canvasView != null) {
                        canvasView.invalidate();
                    }
                });
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            syncExternalDataAsync();
        }
    }
}
