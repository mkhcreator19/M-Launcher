package com.m.launcher;

import android.Manifest;
import android.app.ActivityOptions;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Process;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.util.Log;
import android.util.LruCache;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Memory-optimized Android OS bridge with bounded LruCache + PNG disk icon cache
 * to avoid mmap'ing all installed APKs on startup.
 */
public final class AndroidBridge {
    public static final String BUILTIN_LINEAR_GRADIENT_PACK = "builtin:linear_gradient";
    private static final int ICON_PROC_SIZE = 96;
    private static final int MAX_MEMORY_ICONS = 28; // ~1 MB total Bitmap RAM

    public static final class LoadedApp {
        public final String packageName;
        public final String activityName;
        public final String label;
        public final int dominantColor;

        public LoadedApp(String pkg, String act, String label, int dominantColor) {
            this.packageName = pkg;
            this.activityName = act;
            this.label = label;
            this.dominantColor = dominantColor;
        }
    }

    public static final class InstalledIconPack {
        public final String packageName;
        public final String label;
        public final Drawable icon;

        public InstalledIconPack(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }

    private final class ExternalIconPack {
        final String packageName;
        final Resources resources;
        final Map<String, String> componentMap = new HashMap<>();
        final Map<String, String> packageMap = new HashMap<>();
        final Map<String, String> calendarComponentMap = new HashMap<>();
        final Map<String, String> calendarPackageMap = new HashMap<>();
        final List<String> iconBacks = new ArrayList<>();
        String iconMask = null;
        String iconUpon = null;
        float scaleFactor = 1.0f;

        ExternalIconPack(String packageName, Resources resources) {
            this.packageName = packageName;
            this.resources = resources;
            parseAppFilter();
        }

        private void parseAppFilter() {
            XmlPullParser parser = null;
            InputStream stream = null;
            try {
                int xmlId = resources.getIdentifier("appfilter", "xml", packageName);
                if (xmlId != 0) {
                    parser = resources.getXml(xmlId);
                } else {
                    try {
                        stream = resources.getAssets().open("appfilter.xml");
                    } catch (Throwable ignored) {
                        int rawId = resources.getIdentifier("appfilter", "raw", packageName);
                        if (rawId != 0) {
                            stream = resources.openRawResource(rawId);
                        }
                    }
                    if (stream != null) {
                        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
                        factory.setNamespaceAware(false);
                        parser = factory.newPullParser();
                        parser.setInput(stream, "UTF-8");
                    }
                }
                if (parser == null) return;

                int event = parser.getEventType();
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        String tag = parser.getName();
                        if ("item".equals(tag)) {
                            String comp = parser.getAttributeValue(null, "component");
                            String drawable = parser.getAttributeValue(null, "drawable");
                            if (comp != null && drawable != null && !drawable.isEmpty()) {
                                String key = extractComponentKey(comp);
                                if (key != null) {
                                    componentMap.put(key, drawable);
                                    int slash = key.indexOf('/');
                                    if (slash > 0) {
                                        String pkg = key.substring(0, slash);
                                        String act = key.substring(slash + 1);
                                        if (act.startsWith(".")) {
                                            componentMap.put(pkg + "/" + pkg + act, drawable);
                                        }
                                        if (!packageMap.containsKey(pkg)) {
                                            packageMap.put(pkg, drawable);
                                        }
                                    }
                                }
                            }
                        } else if ("calendar".equals(tag)) {
                            String comp = parser.getAttributeValue(null, "component");
                            String prefix = parser.getAttributeValue(null, "prefix");
                            if (comp != null && prefix != null && !prefix.isEmpty()) {
                                String key = extractComponentKey(comp);
                                if (key != null) {
                                    calendarComponentMap.put(key, prefix);
                                    int slash = key.indexOf('/');
                                    if (slash > 0) {
                                        String pkg = key.substring(0, slash);
                                        String act = key.substring(slash + 1);
                                        if (act.startsWith(".")) {
                                            calendarComponentMap.put(pkg + "/" + pkg + act, prefix);
                                        }
                                        if (!calendarPackageMap.containsKey(pkg)) {
                                            calendarPackageMap.put(pkg, prefix);
                                        }
                                    }
                                }
                            }
                        } else if ("iconback".equals(tag)) {
                            for (int i = 0; i < parser.getAttributeCount(); i++) {
                                String v = parser.getAttributeValue(i);
                                if (v != null && !v.isEmpty()) iconBacks.add(v);
                            }
                        } else if ("iconmask".equals(tag)) {
                            String v = parser.getAttributeValue(null, "img1");
                            if (v == null && parser.getAttributeCount() > 0) v = parser.getAttributeValue(0);
                            if (v != null && !v.isEmpty()) iconMask = v;
                        } else if ("iconupon".equals(tag)) {
                            String v = parser.getAttributeValue(null, "img1");
                            if (v == null && parser.getAttributeCount() > 0) v = parser.getAttributeValue(0);
                            if (v != null && !v.isEmpty()) iconUpon = v;
                        } else if ("scale".equals(tag)) {
                            String f = parser.getAttributeValue(null, "factor");
                            if (f != null) {
                                try {
                                    float parsed = Float.parseFloat(f.trim());
                                    scaleFactor = Math.max(0.45f, Math.min(1.25f, parsed));
                                } catch (Throwable ignored) {}
                            }
                        }
                    }
                    event = parser.next();
                }
            } catch (Throwable t) {
                android.util.Log.w("MLauncher", "parseAppFilter failed for " + packageName, t);
            } finally {
                if (stream != null) {
                    try { stream.close(); } catch (Throwable ignored) {}
                }
            }
        }

        private String extractComponentKey(String comp) {
            if (comp == null) return null;
            String s = comp.trim();
            int open = s.indexOf('{');
            int close = s.lastIndexOf('}');
            if (open >= 0 && close > open) {
                s = s.substring(open + 1, close).trim();
            }
            return s.contains("/") ? s : null;
        }

        private Drawable loadResDrawable(String name, int dpi) {
            if (name == null || name.isEmpty()) return null;
            int id = resources.getIdentifier(name, "drawable", packageName);
            if (id == 0) {
                id = resources.getIdentifier(name, "mipmap", packageName);
            }
            if (id == 0) return null;
            try {
                Drawable d = resources.getDrawableForDensity(id, dpi, null);
                if (d != null) return d;
            } catch (Throwable ignored) {}
            try {
                return resources.getDrawable(id, null);
            } catch (Throwable ignored) {
                return null;
            }
        }

        Drawable loadDrawableForApp(String pkg, ComponentName cn, Drawable systemFallback, int size, int dpi) {
            String key = cn != null ? (pkg + "/" + cn.getClassName()) : null;

            // 1. Dynamic calendar icons
            String calPrefix = key != null ? calendarComponentMap.get(key) : null;
            if (calPrefix == null) calPrefix = calendarPackageMap.get(pkg);
            if (calPrefix != null) {
                int day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH);
                Drawable d = loadResDrawable(calPrefix + day, dpi);
                if (d == null) d = loadResDrawable(calPrefix + "1", dpi);
                if (d != null) return d;
            }

            // 2. Direct mapped drawable
            String drawableName = key != null ? componentMap.get(key) : null;
            if (drawableName == null) drawableName = packageMap.get(pkg);
            if (drawableName != null) {
                Drawable d = loadResDrawable(drawableName, dpi);
                if (d != null) return d;
            }

            // 3. Fallback iconback / iconmask / iconupon composition for unmapped icons
            if (systemFallback != null && (!iconBacks.isEmpty() || iconMask != null || iconUpon != null)) {
                try {
                    Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    Canvas outCanvas = new Canvas(out);

                    if (!iconBacks.isEmpty()) {
                        int idx = Math.abs(pkg.hashCode()) % iconBacks.size();
                        Drawable back = loadResDrawable(iconBacks.get(idx), dpi);
                        if (back != null) {
                            back.setBounds(0, 0, size, size);
                            back.draw(outCanvas);
                        }
                    }

                    Bitmap appBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    Canvas appCanvas = new Canvas(appBmp);
                    float scaled = size * scaleFactor;
                    float off = (size - scaled) * 0.5f;
                    int l = Math.round(off);
                    int t = Math.round(off);
                    int r = Math.round(off + scaled);
                    int b = Math.round(off + scaled);
                    systemFallback.setBounds(l, t, r, b);
                    systemFallback.draw(appCanvas);

                    if (iconMask != null) {
                        Drawable mask = loadResDrawable(iconMask, dpi);
                        if (mask != null) {
                            Bitmap maskBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                            Canvas maskCanvas = new Canvas(maskBmp);
                            mask.setBounds(0, 0, size, size);
                            mask.draw(maskCanvas);
                            Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                            appCanvas.drawBitmap(maskBmp, 0f, 0f, maskPaint);
                            maskBmp.recycle();
                        }
                    }

                    outCanvas.drawBitmap(appBmp, 0f, 0f, null);
                    appBmp.recycle();

                    if (iconUpon != null) {
                        Drawable upon = loadResDrawable(iconUpon, dpi);
                        if (upon != null) {
                            upon.setBounds(0, 0, size, size);
                            upon.draw(outCanvas);
                        }
                    }
                    return new BitmapDrawable(ctx.getResources(), out);
                } catch (Throwable ignored) {}
            }
            return null;
        }
    }

    private final Context ctx;
    private final File iconCacheDir;
    private final File domColorCacheFile;
    private final File iconSigFile;
    private final File underlayWallpaperFile;
    private volatile Bitmap underlayWallpaper = null;
    private volatile Integer underlayPrimaryColor = null;
    private volatile Boolean underlayIsDark = null;
    private volatile String lastIconSig = "";
    private volatile String cachedIconShape = null;
    private volatile String cachedIconPackPackage = null;
    private volatile Integer cachedIconColor = null;
    private volatile Set<String> cachedOriginalIconApps = null;
    private volatile ExternalIconPack cachedExternalPack = null;

    // Bounded LRU cache in RAM (prevents unbounded Bitmap memory growth)
    private final LruCache<String, Bitmap> memoryIconCache = new LruCache<>(MAX_MEMORY_ICONS);
    private final Set<String> inFlightIcons = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final ExecutorService iconExecutor = Executors.newSingleThreadExecutor();
    private volatile Runnable onIconLoadedCallback;

    private final Map<String, ComponentName> componentByPkg = new ConcurrentHashMap<>();
    private final Map<String, Integer> dominantColorCache = new ConcurrentHashMap<>();

    public volatile List<LoadedApp> cachedApps = Collections.emptyList();
    private volatile int lastBatteryPct = -1;
    private volatile boolean lastBatteryCharging = false;

    public AndroidBridge(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.iconCacheDir = new File(this.ctx.getCacheDir(), "mlauncher_icons_v2");
        if (!iconCacheDir.exists()) {
            iconCacheDir.mkdirs();
        }
        // Remove legacy processed-icon-pack cache directory so stale icons are discarded immediately
        File legacyDir = new File(this.ctx.getCacheDir(), "mlauncher_icons_v1");
        if (legacyDir.exists()) {
            File[] old = legacyDir.listFiles();
            if (old != null) {
                for (File f : old) f.delete();
            }
            legacyDir.delete();
        }
        this.domColorCacheFile = new File(this.ctx.getCacheDir(), "mlauncher_dom_colors.json");
        this.iconSigFile = new File(this.ctx.getCacheDir(), "mlauncher_icon_sig.txt");
        this.underlayWallpaperFile = new File(this.ctx.getFilesDir(), "mlauncher_underlay_wallpaper.jpg");
        loadDominantColorCache();
        loadIconSignature();
    }

    private void loadIconSignature() {
        try {
            if (!iconSigFile.exists()) return;
            try (FileInputStream fis = new FileInputStream(iconSigFile)) {
                byte[] buf = new byte[(int) iconSigFile.length()];
                int n = fis.read(buf);
                if (n > 0) lastIconSig = new String(buf, 0, n, StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {}
    }

    private void saveIconSignature(String sig) {
        try (FileOutputStream fos = new FileOutputStream(iconSigFile)) {
            fos.write(sig.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {}
    }

    public String computeSystemIconFingerprint() {
        StringBuilder sb = new StringBuilder();
        sb.append("lgr=").append(LinearGradientIconRenderer.RENDERER_VERSION).append('|');
        sb.append("ic=").append(String.format(Locale.US, "%08X", getConfiguredIconColor())).append('|');
        try {
            int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            sb.append("night=").append(night).append('|');
        } catch (Throwable ignored) {}
        try {
            android.content.ContentResolver cr = ctx.getContentResolver();
            sb.append("overlay=").append(safeStr(Settings.Secure.getString(cr, "theme_customization_overlay_packages"))).append('|');
            sb.append("tname=").append(safeStr(Settings.Secure.getString(cr, "custom_theme_name"))).append('|');
            sb.append("ttype=").append(safeStr(Settings.Secure.getString(cr, "custom_theme_type"))).append('|');
            sb.append("wpt=").append(safeStr(Settings.Secure.getString(cr, "launcher_wallpaper_burial_point_main"))).append('|');
            sb.append("ti=").append(safeStr(Settings.System.getString(cr, "themed_icons_state"))).append('|');
            sb.append("rad=").append(safeStr(Settings.System.getString(cr, "explore_launcher_icons_radius_style"))).append('|');
            sb.append("liq=").append(safeStr(Settings.Global.getString(cr, "launcher_icon_style_liquid_effect_status"))).append('|');
            // Vivo OriginOS Theme Store keys
            sb.append("vtce=").append(safeStr(Settings.System.getString(cr, "theme_changed_explore"))).append('|');
            sb.append("vtid=").append(safeStr(Settings.System.getString(cr, "theme_id"))).append('|');
            sb.append("v3rd=").append(safeStr(Settings.System.getString(cr, "isThirdThemeIcon"))).append('|');
            sb.append("vis=").append(safeStr(Settings.System.getString(cr, "theme_icons_style"))).append('|');
            sb.append("vise=").append(safeStr(Settings.System.getString(cr, "theme_icons_style_explore"))).append('|');
            sb.append("vfil=").append(safeStr(Settings.System.getString(cr, "theme_custom_fillet"))).append('|');
            sb.append("vfill=").append(safeStr(Settings.System.getString(cr, "theme_custom_fillet_level"))).append('|');
            sb.append("vtie=").append(safeStr(Settings.System.getString(cr, "themed_icon_enabled"))).append('|');
            sb.append("vrec=").append(safeStr(Settings.System.getString(cr, "all_icon_style_sub_style_record"))).append('|');
            // TECNO HiOS keys
            sb.append("tnotif=").append(safeStr(Settings.Global.getString(cr, "icon_style_change_notify_launcher"))).append('|');
            sb.append("tdyn=").append(safeStr(Settings.System.getString(cr, "trans_dynamic_applied_json"))).append('|');
        } catch (Throwable ignored) {}
        try {
            Resources sysRes = Resources.getSystem();
            int maskId = sysRes.getIdentifier("config_icon_mask", "string", "android");
            if (maskId != 0) {
                sb.append("mask=").append(safeStr(sysRes.getString(maskId))).append('|');
            }
        } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                sb.append("a1_500=").append(ctx.getColor(android.R.color.system_accent1_500)).append('|');
                sb.append("a1_100=").append(ctx.getColor(android.R.color.system_accent1_100)).append('|');
            } catch (Throwable ignored) {}
        }
        return sb.toString();
    }

    private static String safeStr(String s) {
        return s != null ? s : "";
    }

    public boolean syncSystemIconSettingsIfChanged() {
        String sig = computeSystemIconFingerprint();
        if (!sig.equals(lastIconSig)) {
            lastIconSig = sig;
            saveIconSignature(sig);
            dominantColorCache.clear();
            invalidateIconCache();
            android.util.Log.i("MLauncher", "System icon settings changed; invalidated icon cache");
            return true;
        }
        return false;
    }

    public void invalidateSinglePackageIcon(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        memoryIconCache.remove(pkg);
        inFlightIcons.remove(pkg);
        dominantColorCache.remove(pkg);
        try {
            File f = iconDiskFile(pkg);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) {}
    }

    public boolean isSystemThemedIconsEnabled() {
        try {
            android.content.ContentResolver cr = ctx.getContentResolver();
            if (Settings.System.getInt(cr, "themed_icons_state", 0) == 1
                    || Settings.System.getInt(cr, "themed_icon_enabled", 0) == 1) {
                return true;
            }
            String overlay = Settings.Secure.getString(cr, "theme_customization_overlay_packages");
            if (overlay != null && !overlay.isEmpty()) {
                if (overlay.contains("\"themed_icon\":true")
                        || overlay.contains("\"themed_icons\":true")
                        || overlay.contains("\"themed_icons\":\"1\"")
                        || overlay.contains("android.theme.customization.themed_icon")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public String getSystemIconSyncSummary() {
        String themeName = "";
        try {
            android.content.ContentResolver cr = ctx.getContentResolver();
            String tn = Settings.Secure.getString(cr, "custom_theme_name");
            if (tn != null && !tn.trim().isEmpty()) {
                themeName = tn.trim();
            } else {
                String vTid = Settings.System.getString(cr, "theme_id");
                int is3rd = Settings.System.getInt(cr, "isThirdThemeIcon", 0);
                if (vTid != null && !vTid.trim().isEmpty() && (is3rd == 1 || !"0".equals(vTid.trim()))) {
                    themeName = "#" + vTid.trim();
                }
            }
        } catch (Throwable ignored) {}
        boolean themed = isSystemThemedIconsEnabled();
        boolean night = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        String modeLbl = night ? I18n.t("Dark mode", "Chế độ tối") : I18n.t("Light mode", "Chế độ sáng");
        String themedLbl = themed
                ? I18n.t("Themed icons: On", "Biểu tượng chủ đề: Bật")
                : I18n.t("Themed icons: Off", "Biểu tượng chủ đề: Tắt");
        if (!themeName.isEmpty()) {
            return I18n.t("Theme ", "Chủ đề ") + themeName + " · " + themedLbl + " · " + modeLbl;
        }
        return themedLbl + " · " + modeLbl;
    }

    public void setOnIconLoadedCallback(Runnable cb) {
        this.onIconLoadedCallback = cb;
    }

    public void shutdown() {
        iconExecutor.shutdownNow();
    }

    public int getConfiguredIconColor() {
        Integer c = cachedIconColor;
        if (c != null) return c;
        int col = 0;
        try {
            JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
            JSONObject theme = cfg.optJSONObject("theme");
            if (theme != null) {
                col = (int) theme.optLong("icon_color", 0L);
            }
        } catch (Throwable ignored) {}
        cachedIconColor = col;
        return col;
    }

    public String getConfiguredIconShape() {
        String s = cachedIconShape;
        if (s != null) return s;
        String shape = "System";
        try {
            JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
            JSONObject theme = cfg.optJSONObject("theme");
            if (theme != null) {
                shape = theme.optString("icon_shape", "System");
            }
        } catch (Throwable ignored) {}
        if (shape == null || shape.isEmpty()) shape = "System";
        cachedIconShape = shape;
        return shape;
    }

    public static Path buildIconShapePath(String shapeName, float size) {
        Path path = new Path();
        float inset = size * 0.02f;
        float s = size - 2f * inset;
        RectF rect = new RectF(inset, inset, size - inset, size - inset);
        String name = shapeName != null ? shapeName : "System";
        switch (name) {
            case "Circle":
                path.addOval(rect, Path.Direction.CW);
                break;
            case "Square": {
                float r = s * 0.06f;
                path.addRoundRect(rect, r, r, Path.Direction.CW);
                break;
            }
            case "RoundedSquare": {
                float r = s * 0.24f;
                path.addRoundRect(rect, r, r, Path.Direction.CW);
                break;
            }
            case "Squircle": {
                float cx = size * 0.5f;
                float cy = size * 0.5f;
                float rad = s * 0.5f;
                double exp = 2.0 / 4.2;
                int steps = 64;
                for (int i = 0; i <= steps; i++) {
                    double t = (2.0 * Math.PI * i) / steps;
                    double ct = Math.cos(t);
                    double st = Math.sin(t);
                    float x = (float) (cx + rad * Math.signum(ct) * Math.pow(Math.abs(ct), exp));
                    float y = (float) (cy + rad * Math.signum(st) * Math.pow(Math.abs(st), exp));
                    if (i == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                path.close();
                break;
            }
            case "Teardrop": {
                float r = s * 0.5f;
                float br = s * 0.14f;
                path.addRoundRect(rect, new float[]{ r, r, r, r, br, br, r, r }, Path.Direction.CW);
                break;
            }
            case "Hexagon": {
                float cx = size * 0.5f;
                float cy = size * 0.5f;
                float rad = s * 0.5f;
                float[] vx = new float[6];
                float[] vy = new float[6];
                for (int i = 0; i < 6; i++) {
                    double angle = Math.toRadians(-90.0 + i * 60.0);
                    vx[i] = cx + (float) Math.cos(angle) * rad;
                    vy[i] = cy + (float) Math.sin(angle) * rad;
                }
                float cornerFrac = 0.16f;
                for (int i = 0; i < 6; i++) {
                    int prev = (i + 5) % 6;
                    int next = (i + 1) % 6;
                    float sx = vx[i] + (vx[prev] - vx[i]) * cornerFrac;
                    float sy = vy[i] + (vy[prev] - vy[i]) * cornerFrac;
                    float ex = vx[i] + (vx[next] - vx[i]) * cornerFrac;
                    float ey = vy[i] + (vy[next] - vy[i]) * cornerFrac;
                    if (i == 0) path.moveTo(sx, sy);
                    else path.lineTo(sx, sy);
                    path.quadTo(vx[i], vy[i], ex, ey);
                }
                path.close();
                break;
            }
            default: {
                float r = s * 0.28f;
                path.addRoundRect(rect, r, r, Path.Direction.CW);
                break;
            }
        }
        return path;
    }

    private Bitmap renderIconWithShape(Drawable d, int size, String shapeName) {
        if (shapeName == null || shapeName.isEmpty() || "System".equals(shapeName)) {
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, size, size);
            d.draw(c);
            return bmp;
        }

        Bitmap srcBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas srcCanvas = new Canvas(srcBmp);
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable aid = (AdaptiveIconDrawable) d.mutate();
            int extra = Math.round(size * 0.25f);
            Drawable bg = aid.getBackground();
            if (bg != null) {
                bg.setBounds(-extra, -extra, size + extra, size + extra);
                bg.draw(srcCanvas);
            }
            Drawable fg = aid.getForeground();
            if (fg != null) {
                fg.setBounds(-extra, -extra, size + extra, size + extra);
                fg.draw(srcCanvas);
            }
        } else {
            d.setBounds(0, 0, size, size);
            d.draw(srcCanvas);
        }

        Bitmap maskBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas maskCanvas = new Canvas(maskBmp);
        Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        maskPaint.setColor(Color.WHITE);
        maskPaint.setStyle(Paint.Style.FILL);
        maskCanvas.drawPath(buildIconShapePath(shapeName, size), maskPaint);

        Bitmap outBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas outCanvas = new Canvas(outBmp);
        outCanvas.drawBitmap(srcBmp, 0f, 0f, null);
        Paint xferPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        xferPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        outCanvas.drawBitmap(maskBmp, 0f, 0f, xferPaint);

        srcBmp.recycle();
        maskBmp.recycle();
        return outBmp;
    }

    public String getConfiguredIconPackPackage() {
        String p = cachedIconPackPackage;
        if (p != null) return p;
        String pkg = "";
        try {
            JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
            JSONObject theme = cfg.optJSONObject("theme");
            if (theme != null && !theme.isNull("icon_pack_package")) {
                pkg = theme.optString("icon_pack_package", "");
                if ("null".equals(pkg)) pkg = "";
            }
        } catch (Throwable ignored) {}
        cachedIconPackPackage = pkg != null ? pkg.trim() : "";
        return cachedIconPackPackage;
    }

    public String getIconPackLabel(String packPkg) {
        if (packPkg == null || packPkg.isEmpty() || "null".equals(packPkg)) {
            return I18n.t("System Default", "Mặc định hệ thống");
        }
        if (BUILTIN_LINEAR_GRADIENT_PACK.equals(packPkg)) {
            return "M Linear Gradient";
        }
        try {
            PackageManager pm = ctx.getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(packPkg, 0);
            CharSequence lbl = pm.getApplicationLabel(ai);
            if (lbl != null && lbl.length() > 0) return lbl.toString();
        } catch (Throwable ignored) {}
        return packPkg;
    }

    public List<InstalledIconPack> listInstalledIconPacks() {
        String[] actions = new String[] {
                "org.adw.launcher.THEMES",
                "org.adw.launcher.icons.ACTION_PICK_ICON",
                "com.novalauncher.THEME",
                "com.anddoes.launcher.THEME",
                "com.gau.go.launcherex.theme",
                "com.teslacoilsw.launcher.THEME",
                "com.fede.launcher.THEME_ICONPACK",
                "com.dlto.atom.launcher.THEME",
                "com.phonemetra.turbo.launcher.icons.ACTION_PICK_ICON",
                "ginlemon.smartlauncher.THEMES"
        };
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();
        Map<String, InstalledIconPack> found = new HashMap<>();
        for (String action : actions) {
            try {
                List<ResolveInfo> ris = pm.queryIntentActivities(new Intent(action), 0);
                if (ris == null) continue;
                for (ResolveInfo ri : ris) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || pkg.isEmpty() || selfPkg.equals(pkg) || found.containsKey(pkg)) continue;
                    String lbl = pkg;
                    Drawable icon = null;
                    try {
                        CharSequence cs = ri.loadLabel(pm);
                        if (cs != null && cs.length() > 0) lbl = cs.toString();
                    } catch (Throwable ignored) {}
                    try {
                        icon = pm.getApplicationIcon(pkg);
                    } catch (Throwable ignored) {}
                    found.put(pkg, new InstalledIconPack(pkg, lbl, icon));
                }
            } catch (Throwable ignored) {}
        }
        List<InstalledIconPack> list = new ArrayList<>(found.values());
        Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return list;
    }

    public void openPlayStoreIconPackSearch() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=icon+pack&c=apps"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Throwable ignored) {}
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=icon+pack&c=apps"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    private ExternalIconPack getOrLoadExternalIconPack(String packPkg) {
        if (packPkg == null || packPkg.isEmpty()) return null;
        ExternalIconPack cur = cachedExternalPack;
        if (cur != null && packPkg.equals(cur.packageName)) return cur;
        synchronized (this) {
            cur = cachedExternalPack;
            if (cur != null && packPkg.equals(cur.packageName)) return cur;
            try {
                Resources res = ctx.getPackageManager().getResourcesForApplication(packPkg);
                ExternalIconPack loaded = new ExternalIconPack(packPkg, res);
                cachedExternalPack = loaded;
                return loaded;
            } catch (Throwable t) {
                android.util.Log.w("MLauncher", "Failed to load icon pack " + packPkg, t);
                return null;
            }
        }
    }

    public void invalidateSingleIcon(String pkg) {
        cachedOriginalIconApps = null;
        invalidateSinglePackageIcon(pkg);
    }

    public boolean isOriginalIconApp(String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        Set<String> set = cachedOriginalIconApps;
        if (set == null) {
            java.util.HashSet<String> parsed = new java.util.HashSet<>();
            try {
                JSONObject cfg = new JSONObject(NativeEngine.nativeGetConfigJson());
                JSONArray arr = cfg.optJSONArray("original_icon_apps");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        String s = arr.optString(i, "").trim();
                        if (!s.isEmpty()) parsed.add(s);
                    }
                }
            } catch (Throwable ignored) {}
            set = Collections.unmodifiableSet(parsed);
            cachedOriginalIconApps = set;
        }
        return set.contains(packageName);
    }

    public void invalidateIconCache() {
        cachedIconShape = null;
        cachedIconPackPackage = null;
        cachedIconColor = null;
        cachedOriginalIconApps = null;
        cachedExternalPack = null;
        memoryIconCache.evictAll();
        inFlightIcons.clear();
        File[] files = iconCacheDir.listFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
    }

    private void loadDominantColorCache() {
        try {
            if (!domColorCacheFile.exists()) return;
            try (FileInputStream fis = new FileInputStream(domColorCacheFile)) {
                byte[] buf = new byte[(int) domColorCacheFile.length()];
                int n = fis.read(buf);
                if (n <= 0) return;
                JSONObject obj = new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8));
                Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    dominantColorCache.put(k, (int) obj.optLong(k, 0xFF64B5F6L));
                }
            }
        } catch (Throwable ignored) {}
    }

    private void saveDominantColorCache() {
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, Integer> e : dominantColorCache.entrySet()) {
                obj.put(e.getKey(), e.getValue() & 0xFFFFFFFFL);
            }
            try (FileOutputStream fos = new FileOutputStream(domColorCacheFile)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    private File iconDiskFile(String pkg) {
        String safe = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
        return new File(iconCacheDir, safe + ".png");
    }

    /**
     * Ultra-lightweight startup scan: reads ONLY LauncherActivityInfo metadata (0 icon decodes,
     * 0 external APK mmaps!) so Cold Start stays ~200ms and RAM stays minimal.
     */
    public List<LoadedApp> loadInstalledAppsAndPushToRust() {
        List<LoadedApp> list = new ArrayList<>();
        JSONArray arr = new JSONArray();
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            PackageManager pm = ctx.getPackageManager();
            String selfPkg = ctx.getPackageName();
            List<LauncherActivityInfo> infos = la != null
                    ? la.getActivityList(null, Process.myUserHandle())
                    : Collections.emptyList();

            Map<String, Boolean> seen = new HashMap<>();
            for (LauncherActivityInfo info : infos) {
                ComponentName cn = info.getComponentName();
                String pkg = cn.getPackageName();
                if (selfPkg.equals(pkg) || seen.containsKey(pkg)) continue;
                seen.put(pkg, true);
                componentByPkg.put(pkg, cn);
                String act = cn.getClassName();
                String label = info.getLabel() != null ? info.getLabel().toString() : pkg;
                int domColor = dominantColorCache.getOrDefault(pkg, 0xFF64B5F6);

                list.add(new LoadedApp(pkg, act, label, domColor));
                JSONObject obj = new JSONObject();
                obj.put("package_name", pkg);
                obj.put("activity_name", act);
                obj.put("label", label);
                obj.put("is_music_app", isLikelyMusicPackage(pkg));
                obj.put("dominant_color", domColor & 0xFFFFFFFFL);
                obj.put("install_time_ms", 0);
                arr.put(obj);
            }

            if (list.isEmpty()) {
                Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
                mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);
                for (ResolveInfo ri : resolved) {
                    String pkg = ri.activityInfo.packageName;
                    if (selfPkg.equals(pkg) || seen.containsKey(pkg)) continue;
                    seen.put(pkg, true);
                    String act = ri.activityInfo.name;
                    componentByPkg.put(pkg, new ComponentName(pkg, act));
                    String label = ri.loadLabel(pm).toString();
                    int domColor = dominantColorCache.getOrDefault(pkg, 0xFF64B5F6);
                    list.add(new LoadedApp(pkg, act, label, domColor));
                    JSONObject obj = new JSONObject();
                    obj.put("package_name", pkg);
                    obj.put("activity_name", act);
                    obj.put("label", label);
                    obj.put("is_music_app", isLikelyMusicPackage(pkg));
                    obj.put("dominant_color", domColor & 0xFFFFFFFFL);
                    obj.put("install_time_ms", 0);
                    arr.put(obj);
                }
            }
        } catch (Throwable t) {
            android.util.Log.e("MLauncher", "loadInstalledApps failed", t);
        }

        cachedApps = list;
        int rustAccepted = NativeEngine.nativeSetAppsJson(arr.toString());
        android.util.Log.i("MLauncher", "Loaded " + list.size() + " apps (lazy icons), Rust accepted=" + rustAccepted);
        return list;
    }

    private static boolean isLikelyMusicPackage(String pkg) {
        String p = pkg.toLowerCase(Locale.ROOT);
        return p.contains("spotify") || p.contains("music") || p.contains("soundcloud")
                || p.contains("zingmp3") || p.contains("nhaccuatui") || p.contains("podcast")
                || p.contains("deezer") || p.contains("tidal") || p.contains("audible");
    }

    /**
     * Non-blocking O(1) lookup for Canvas onDraw: returns cached Bitmap immediately or queues
     * a single-threaded async load from PNG disk cache / Rust processor without janking UI.
     */
    public Bitmap getIconNonBlocking(String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        Bitmap cached = memoryIconCache.get(packageName);
        if (cached != null && !cached.isRecycled()) return cached;

        if (inFlightIcons.add(packageName)) {
            iconExecutor.execute(() -> {
                try {
                    Bitmap bmp = loadFromDiskOrProcess(packageName);
                    if (bmp != null) {
                        memoryIconCache.put(packageName, bmp);
                        Runnable cb = onIconLoadedCallback;
                        if (cb != null) cb.run();
                    }
                } finally {
                    inFlightIcons.remove(packageName);
                }
            });
        }
        return null;
    }

    /**
     * Synchronous lookup for small dialogs (Search / Pop-Up): hits LruCache -> disk PNG -> PM fallback.
     */
    public Bitmap getProcessedIcon(String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        Bitmap cached = memoryIconCache.get(packageName);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap bmp = loadFromDiskOrProcess(packageName);
        if (bmp != null) {
            memoryIconCache.put(packageName, bmp);
        }
        return bmp;
    }

    private Bitmap loadFromDiskOrProcess(String packageName) {
        // 1. Ultra-fast disk PNG cache (touches ZERO external APKs!)
        File disk = iconDiskFile(packageName);
        if (disk.exists()) {
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap decoded = BitmapFactory.decodeFile(disk.getAbsolutePath(), opts);
                if (decoded != null) return decoded;
            } catch (Throwable ignored) {}
        }

        // 2. Load per-app original override, built-in vector pack, Play Store icon pack, or device default system icon (+ Android 13+ Themed Icon)
        try {
            Drawable sysDrawable = loadSystemLauncherDrawable(packageName);
            if (isOriginalIconApp(packageName)) {
                if (sysDrawable == null) return null;
                Bitmap bmp = renderIconWithShape(sysDrawable, ICON_PROC_SIZE, getConfiguredIconShape());
                try (FileOutputStream fos = new FileOutputStream(disk)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                } catch (Throwable ignored) {}
                return bmp;
            }
            String packPkg = getConfiguredIconPackPackage();

            if (BUILTIN_LINEAR_GRADIENT_PACK.equals(packPkg)) {
                String label = packageName;
                int domColor = 0;
                for (LoadedApp app : cachedApps) {
                    if (packageName.equals(app.packageName)) {
                        label = app.label;
                        domColor = app.dominantColor;
                        break;
                    }
                }
                if (label.equals(packageName)) {
                    try {
                        PackageManager pm = ctx.getPackageManager();
                        CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0));
                        if (cs != null && cs.length() > 0) label = cs.toString();
                    } catch (Throwable ignored) {}
                }
                Bitmap bmp = LinearGradientIconRenderer.render(
                        packageName, label, sysDrawable, domColor, getConfiguredIconColor(),
                        LinearGradientIconRenderer.VECTOR_SIZE, getConfiguredIconShape());
                try (FileOutputStream fos = new FileOutputStream(disk)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                } catch (Throwable ignored) {}
                return bmp;
            }

            Drawable d = null;
            if (!packPkg.isEmpty()) {
                ExternalIconPack pack = getOrLoadExternalIconPack(packPkg);
                if (pack != null) {
                    int dpi = ctx.getResources().getDisplayMetrics().densityDpi;
                    d = pack.loadDrawableForApp(packageName, componentByPkg.get(packageName), sysDrawable, ICON_PROC_SIZE, dpi);
                }
            }

            if (d == null) {
                d = sysDrawable;
                if (d == null) return null;
                if (packPkg.isEmpty() && isSystemThemedIconsEnabled()) {
                    Drawable themedDrawable = tryBuildSystemThemedDrawable(d);
                    if (themedDrawable != null) {
                        d = themedDrawable;
                    }
                }
            }

            Bitmap bmp = renderIconWithShape(d, ICON_PROC_SIZE, getConfiguredIconShape());
            try (FileOutputStream fos = new FileOutputStream(disk)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            } catch (Throwable ignored) {}
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Drawable tryBuildSystemThemedDrawable(Drawable d) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (!(d instanceof AdaptiveIconDrawable)) return null;
        try {
            Drawable mono = ((AdaptiveIconDrawable) d).getMonochrome();
            if (mono == null) return null;
            Drawable monoCopy = mono.getConstantState() != null
                    ? mono.getConstantState().newDrawable(ctx.getResources()).mutate()
                    : mono.mutate();
            boolean isNight = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            int bgCol;
            int fgCol;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                bgCol = ctx.getColor(isNight ? android.R.color.system_neutral1_800 : android.R.color.system_accent1_100);
                fgCol = ctx.getColor(isNight ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
            } else {
                bgCol = isNight ? 0xFF1F2937 : 0xFFE0F2FE;
                fgCol = isNight ? 0xFFBAE6FD : 0xFF0369A1;
            }
            monoCopy.setTint(fgCol);
            return new AdaptiveIconDrawable(new ColorDrawable(bgCol), monoCopy);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Drawable loadSystemLauncherDrawable(String pkg) {
        // Prefer LauncherApps.getBadgedIcon so OEM Theme Store packs, dynamic icons, and RRO masks apply!
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            ComponentName cn = componentByPkg.get(pkg);
            if (la != null && cn != null) {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setComponent(cn);
                LauncherActivityInfo lai = la.resolveActivity(intent, Process.myUserHandle());
                if (lai != null) {
                    int dpi = ctx.getResources().getDisplayMetrics().densityDpi;
                    Drawable d = lai.getBadgedIcon(dpi);
                    if (d != null) return d;
                }
            }
        } catch (Throwable ignored) {}
        try {
            ComponentName cn = componentByPkg.get(pkg);
            if (cn != null) {
                Drawable d = ctx.getPackageManager().getActivityIcon(cn);
                if (d != null) return d;
            }
        } catch (Throwable ignored) {}
        try {
            return ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean hasShortcutHostPermission() {
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            return la != null && la.hasShortcutHostPermission();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public Bitmap getShortcutIconBitmap(ShortcutInfo si, int sizePx) {
        if (si == null) return null;
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) return null;
            int dpi = ctx.getResources().getDisplayMetrics().densityDpi;
            Drawable d = la.getShortcutIconDrawable(si, dpi);
            if (d == null) return null;
            int s = Math.max(24, sizePx);
            Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, s, s);
            d.draw(c);
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public List<ShortcutInfo> getAppShortcuts(String packageName) {
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) return Collections.emptyList();
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
            q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            if (packageName != null) {
                q.setPackage(packageName);
            }
            List<ShortcutInfo> list = la.getShortcuts(q, Process.myUserHandle());
            return list != null ? list : Collections.emptyList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    public void syncAllShortcutsToRust() {
        try {
            List<ShortcutInfo> list = getAppShortcuts(null);
            JSONArray arr = new JSONArray();
            for (ShortcutInfo si : list) {
                if (!si.isEnabled()) continue;
                CharSequence lbl = si.getShortLabel();
                if (lbl == null) lbl = si.getLongLabel();
                if (lbl == null) continue;
                JSONObject obj = new JSONObject();
                obj.put("id", si.getId());
                obj.put("package_name", si.getPackage());
                obj.put("label", lbl.toString());
                arr.put(obj);
            }
            NativeEngine.nativeSetShortcutsJson(arr.toString());
        } catch (Throwable ignored) {}
    }

    public void launchShortcut(String pkg, String shortcutId) {
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la != null && la.hasShortcutHostPermission()) {
                la.startShortcut(pkg, shortcutId, null, null, Process.myUserHandle());
            }
        } catch (Throwable ignored) {}
    }

    public void launchApp(String packageName, String activityName) {
        launchApp(packageName, activityName, null, 0, 0);
    }

    public void launchApp(String packageName, String activityName, android.view.View anchor, int tapX, int tapY) {
        android.os.Bundle opts = null;
        Rect bounds = null;
        if (anchor != null) {
            try {
                int box = Math.round(48f * ctx.getResources().getDisplayMetrics().density);
                int sx = Math.max(0, tapX - box / 2);
                int sy = Math.max(0, tapY - box / 2);
                opts = ActivityOptions.makeClipRevealAnimation(anchor, sx, sy, box, box).toBundle();
                int[] loc = new int[2];
                anchor.getLocationOnScreen(loc);
                bounds = new Rect(loc[0] + sx, loc[1] + sy, loc[0] + sx + box, loc[1] + sy + box);
            } catch (Throwable ignored) {}
        }
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la != null && activityName != null && !activityName.isEmpty()) {
                la.startMainActivity(new ComponentName(packageName, activityName), Process.myUserHandle(), bounds, opts);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            Intent intent = ctx.getPackageManager().getLaunchIntentForPackage(packageName);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (opts != null) {
                    try {
                        ctx.startActivity(intent, opts);
                        return;
                    } catch (Throwable ignored) {}
                }
                ctx.startActivity(intent);
            }
        } catch (Throwable ignored) {}
    }

    public void openAppInfo(String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void requestUninstall(String pkg) {
        try {
            Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void syncTimeFastToRust() {
        Calendar cal = Calendar.getInstance();
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        int s = cal.get(Calendar.SECOND);
        String dateStr = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(cal.getTime());

        NativeEngine.nativeSetLocale(I18n.langCode());
        NativeEngine.nativeSetTimeInfo(h, m, s, dateStr, lastBatteryPct, lastBatteryCharging);
    }

    public void syncTimeAndBatteryToRust() {
        Calendar cal = Calendar.getInstance();
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        int s = cal.get(Calendar.SECOND);
        String dateStr = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(cal.getTime());

        int pct = -1;
        boolean charging = false;
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) {
                pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                charging = bm.isCharging();
            }
        } catch (Throwable ignored) {}

        lastBatteryPct = pct;
        lastBatteryCharging = charging;
        NativeEngine.nativeSetLocale(I18n.langCode());
        NativeEngine.nativeSetTimeInfo(h, m, s, dateStr, pct, charging);
    }

    public boolean hasUnderlayWallpaper() {
        return (underlayWallpaper != null && !underlayWallpaper.isRecycled()) || underlayWallpaperFile.exists();
    }

    public Bitmap getUnderlayWallpaper() {
        return underlayWallpaper;
    }

    public void loadUnderlayWallpaperAsync(Runnable onLoaded) {
        if (!underlayWallpaperFile.exists()) return;
        iconExecutor.execute(() -> {
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap bmp = BitmapFactory.decodeFile(underlayWallpaperFile.getAbsolutePath(), opts);
                if (bmp != null) {
                    underlayWallpaper = bmp;
                    extractUnderlayThemeColors(bmp);
                    if (onLoaded != null) {
                        onLoaded.run();
                    }
                }
            } catch (Throwable t) {
                Log.w("MLauncher", "Failed to load underlay wallpaper", t);
            }
        });
    }

    public boolean saveUnderlayWallpaperFromUri(Uri uri, int reqW, int reqH) {
        if (uri == null) return false;
        int targetW = reqW > 0 ? reqW : 1080;
        int targetH = reqH > 0 ? reqH : 2400;
        float maxScale = 1.0f;
        if (targetW > 1600) maxScale = Math.min(maxScale, 1600f / targetW);
        if (targetH > 3200) maxScale = Math.min(maxScale, 3200f / targetH);
        targetW = Math.max(480, Math.round(targetW * maxScale));
        targetH = Math.max(800, Math.round(targetH * maxScale));

        Bitmap decoded = null;
        Bitmap oriented = null;
        Bitmap cropped = null;
        try {
            // A. Read EXIF orientation
            int orientation = ExifInterface.ORIENTATION_NORMAL;
            try (InputStream exifStream = ctx.getContentResolver().openInputStream(uri)) {
                if (exifStream != null) {
                    ExifInterface exif = new ExifInterface(exifStream);
                    orientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                }
            } catch (Throwable ignored) {}

            // B. Pass 1 bounds check
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                if (is == null) return false;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            int rawW = bounds.outWidth;
            int rawH = bounds.outHeight;
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90
                    || orientation == ExifInterface.ORIENTATION_ROTATE_270
                    || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                    || orientation == ExifInterface.ORIENTATION_TRANSVERSE) {
                rawW = bounds.outHeight;
                rawH = bounds.outWidth;
            }
            int sampleSize = 1;
            while ((rawW / (sampleSize * 2)) >= targetW && (rawH / (sampleSize * 2)) >= targetH) {
                sampleSize *= 2;
            }

            // C. Pass 2 decode safely
            BitmapFactory.Options decOpts = new BitmapFactory.Options();
            decOpts.inSampleSize = sampleSize;
            decOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                if (is == null) return false;
                decoded = BitmapFactory.decodeStream(is, null, decOpts);
            }
            if (decoded == null) return false;

            // D. Apply EXIF orientation
            Matrix m = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    m.setScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    m.setRotate(180f);
                    break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    m.setRotate(180f);
                    m.postScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_TRANSPOSE:
                    m.setRotate(90f);
                    m.postScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_90:
                    m.setRotate(90f);
                    break;
                case ExifInterface.ORIENTATION_TRANSVERSE:
                    m.setRotate(-90f);
                    m.postScale(-1f, 1f);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    m.setRotate(-90f);
                    break;
                default:
                    break;
            }
            if (!m.isIdentity()) {
                oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), m, true);
                if (oriented != decoded) {
                    decoded.recycle();
                    decoded = null;
                }
            } else {
                oriented = decoded;
                decoded = null;
            }

            // E. Center-crop & scale into RGB_565 screen-sized buffer
            cropped = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(cropped);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            float srcW = oriented.getWidth();
            float srcH = oriented.getHeight();
            float scale = Math.max((float) targetW / srcW, (float) targetH / srcH);
            float drawW = srcW * scale;
            float drawH = srcH * scale;
            float dx = (targetW - drawW) * 0.5f;
            float dy = (targetH - drawH) * 0.5f;
            RectF dst = new RectF(dx, dy, dx + drawW, dy + drawH);
            c.drawBitmap(oriented, null, dst, p);
            oriented.recycle();
            oriented = null;

            // F. Write atomically
            File tmp = new File(ctx.getFilesDir(), "mlauncher_underlay_wallpaper.tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                if (!cropped.compress(Bitmap.CompressFormat.JPEG, 94, fos)) {
                    tmp.delete();
                    cropped.recycle();
                    return false;
                }
                fos.flush();
            }
            if (!tmp.renameTo(underlayWallpaperFile)) {
                if (underlayWallpaperFile.exists()) {
                    underlayWallpaperFile.delete();
                }
                if (!tmp.renameTo(underlayWallpaperFile)) {
                    tmp.delete();
                    cropped.recycle();
                    return false;
                }
            }

            // G. Publish and sync theme colors
            underlayWallpaper = cropped;
            extractUnderlayThemeColors(cropped);
            return true;
        } catch (Throwable t) {
            Log.w("MLauncher", "Failed to save underlay wallpaper", t);
            if (decoded != null && !decoded.isRecycled()) decoded.recycle();
            if (oriented != null && !oriented.isRecycled()) oriented.recycle();
            if (cropped != null && !cropped.isRecycled() && cropped != underlayWallpaper) cropped.recycle();
            return false;
        }
    }

    public void clearUnderlayWallpaper() {
        underlayWallpaper = null;
        underlayPrimaryColor = null;
        underlayIsDark = null;
        try {
            if (underlayWallpaperFile.exists()) {
                underlayWallpaperFile.delete();
            }
        } catch (Throwable ignored) {}
        syncWallpaperColorsToRust();
    }

    private void extractUnderlayThemeColors(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) return;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w <= 0 || h <= 0) return;
        long sumR = 0, sumG = 0, sumB = 0;
        int count = 0;
        int steps = 24;
        for (int iy = 0; iy < steps; iy++) {
            int py = Math.min(h - 1, (iy * h) / steps);
            for (int ix = 0; ix < steps; ix++) {
                int px = Math.min(w - 1, (ix * w) / steps);
                int c = bmp.getPixel(px, py);
                sumR += Color.red(c);
                sumG += Color.green(c);
                sumB += Color.blue(c);
                count++;
            }
        }
        if (count > 0) {
            int avgR = (int) (sumR / count);
            int avgG = (int) (sumG / count);
            int avgB = (int) (sumB / count);
            int primary = Color.rgb(avgR, avgG, avgB);
            double luma = (0.299 * avgR + 0.587 * avgG + 0.114 * avgB) / 255.0;
            boolean isDark = luma < 0.65;
            underlayPrimaryColor = primary;
            underlayIsDark = isDark;
            NativeEngine.nativeSetWallpaperColors(primary, isDark);
        }
    }

    public void syncWallpaperColorsToRust() {
        Integer uPrimary = underlayPrimaryColor;
        Boolean uDark = underlayIsDark;
        if (uPrimary != null && uDark != null) {
            NativeEngine.nativeSetWallpaperColors(uPrimary, uDark);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                WallpaperManager wm = WallpaperManager.getInstance(ctx);
                WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                if (wc != null) {
                    int primary = wc.getPrimaryColor().toArgb();
                    int hints = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? wc.getColorHints() : 0;
                    boolean supportsDarkText = (hints & WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0;
                    double luma = (0.299 * Color.red(primary) + 0.587 * Color.green(primary) + 0.114 * Color.blue(primary)) / 255.0;
                    boolean isDark = !supportsDarkText && luma < 0.65;
                    NativeEngine.nativeSetWallpaperColors(primary, isDark);
                }
            }
        } catch (Throwable ignored) {}
    }

    public void syncAudioConnectedToRust() {
        boolean connected = false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                for (AudioDeviceInfo dev : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = dev.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                            || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == AudioDeviceInfo.TYPE_USB_HEADSET
                            || t == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                        connected = true;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        NativeEngine.nativeSetAudioConnected(connected);
    }

    public void syncCalendarToRust() {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            long end = now + 7L * 24L * 3600L * 1000L;
            Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
            ContentUris.appendId(builder, now - 3600_000L);
            ContentUris.appendId(builder, end);
            String[] proj = new String[] {
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.EVENT_LOCATION,
                    CalendarContract.Instances.DISPLAY_COLOR
            };
            JSONArray arr = new JSONArray();
            try (Cursor c = ctx.getContentResolver().query(builder.build(), proj, null, null,
                    CalendarContract.Instances.BEGIN + " ASC")) {
                if (c != null) {
                    int count = 0;
                    while (c.moveToNext() && count < 20) {
                        JSONObject obj = new JSONObject();
                        obj.put("id", c.getLong(0));
                        obj.put("title", c.getString(1) != null ? c.getString(1) : I18n.t("(No title)", "(Không tiêu đề)"));
                        obj.put("start_ms", c.getLong(2));
                        obj.put("end_ms", c.getLong(3));
                        obj.put("all_day", c.getInt(4) != 0);
                        obj.put("location", c.getString(5) != null ? c.getString(5) : "");
                        obj.put("color", c.getInt(6) & 0xFFFFFFFFL);
                        arr.put(obj);
                        count++;
                    }
                }
            }
            NativeEngine.nativeSetCalendarJson(arr.toString());
        } catch (Throwable ignored) {}
    }

    public List<JSONObject> readCalendarEventsLocal() {
        List<JSONObject> res = new ArrayList<>();
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return res;
        }
        try {
            long now = System.currentTimeMillis();
            long end = now + 14L * 24L * 3600L * 1000L;
            Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
            ContentUris.appendId(builder, now);
            ContentUris.appendId(builder, end);
            String[] proj = new String[] {
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.EVENT_LOCATION
            };
            try (Cursor c = ctx.getContentResolver().query(builder.build(), proj, null, null,
                    CalendarContract.Instances.BEGIN + " ASC")) {
                if (c != null) {
                    while (c.moveToNext() && res.size() < 25) {
                        JSONObject o = new JSONObject();
                        o.put("title", c.getString(0) != null ? c.getString(0) : I18n.t("(No title)", "(Không tiêu đề)"));
                        o.put("start_ms", c.getLong(1));
                        o.put("end_ms", c.getLong(2));
                        o.put("location", c.getString(3) != null ? c.getString(3) : "");
                        res.add(o);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return res;
    }

    public void syncContactsToRust() {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            String[] proj = new String[] {
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
            };
            JSONArray arr = new JSONArray();
            try (Cursor c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
                if (c != null) {
                    int count = 0;
                    while (c.moveToNext() && count < 400) {
                        String name = c.getString(1);
                        String phone = c.getString(2);
                        if (name == null || phone == null) continue;
                        JSONObject obj = new JSONObject();
                        obj.put("id", c.getString(0));
                        obj.put("name", name);
                        obj.put("phone", phone);
                        arr.put(obj);
                        count++;
                    }
                }
            }
            NativeEngine.nativeSetContactsJson(arr.toString());
        } catch (Throwable ignored) {}
    }

    public void syncUsageStatsToRust() {
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return;
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            long start = cal.getTimeInMillis();
            long end = System.currentTimeMillis();
            List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end);
            if (stats == null || stats.isEmpty()) return;
            JSONObject map = new JSONObject();
            for (UsageStats us : stats) {
                long mins = us.getTotalTimeInForeground() / 60_000L;
                if (mins > 0) {
                    map.put(us.getPackageName(), (int) mins);
                }
            }
            NativeEngine.nativeSyncUsageStatsJson(map.toString());
        } catch (Throwable ignored) {}
    }

    public JSONObject fetchWeatherOpenMeteo(double lat, double lon, String locationName) {
        try {
            String urlStr = String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                            + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m"
                            + "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=7",
                    lat, lon);
            String body = httpGet(urlStr);
            if (body == null) return null;
            JSONObject root = new JSONObject(body);
            JSONObject cur = root.getJSONObject("current");
            JSONObject daily = root.getJSONObject("daily");
            JSONArray dates = daily.getJSONArray("time");
            JSONArray codes = daily.getJSONArray("weather_code");
            JSONArray maxs = daily.getJSONArray("temperature_2m_max");
            JSONArray mins = daily.getJSONArray("temperature_2m_min");

            JSONArray outDays = new JSONArray();
            for (int i = 0; i < dates.length(); i++) {
                int wc = codes.getInt(i);
                JSONObject d = new JSONObject();
                d.put("day_label", dates.getString(i));
                d.put("temp_max_c", maxs.getDouble(i));
                d.put("temp_min_c", mins.getDouble(i));
                d.put("weather_code", wc);
                d.put("condition", describeWmoCode(wc));
                outDays.put(d);
            }

            int curCode = cur.getInt("weather_code");
            JSONObject w = new JSONObject();
            w.put("location_name", locationName);
            w.put("temp_c", cur.getDouble("temperature_2m"));
            w.put("feels_like_c", cur.optDouble("apparent_temperature", cur.getDouble("temperature_2m")));
            w.put("weather_code", curCode);
            w.put("condition", describeWmoCode(curCode));
            w.put("humidity", cur.optInt("relative_humidity_2m", 0));
            w.put("wind_kph", cur.optDouble("wind_speed_10m", 0.0));
            w.put("updated_ms", System.currentTimeMillis());
            w.put("daily", outDays);
            NativeEngine.nativeSetWeatherJson(w.toString());
            return w;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public JSONObject geocodeCity(String cityQuery) {
        try {
            String lang = I18n.isVi() ? "vi" : "en";
            String urlStr = "https://geocoding-api.open-meteo.com/v1/search?name="
                    + URLEncoder.encode(cityQuery.trim(), "UTF-8") + "&count=1&language=" + lang + "&format=json";
            String body = httpGet(urlStr);
            if (body == null) return null;
            JSONObject root = new JSONObject(body);
            JSONArray results = root.optJSONArray("results");
            if (results != null && results.length() > 0) {
                return results.getJSONObject(0);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public double[] getLastCoarseLocation() {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            for (String p : lm.getProviders(true)) {
                Location loc = lm.getLastKnownLocation(p);
                if (loc != null) {
                    return new double[] { loc.getLatitude(), loc.getLongitude() };
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "M-Launcher/1.0");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static String describeWmoCode(int code) {
        if (code == 0) return I18n.t("Clear sky", "Trời quang");
        if (code <= 3) return I18n.t("Partly cloudy", "Ít mây");
        if (code == 45 || code == 48) return I18n.t("Foggy", "Có sương mù");
        if (code >= 51 && code <= 67) return I18n.t("Rain", "Có mưa");
        if (code >= 71 && code <= 77) return I18n.t("Snow", "Có tuyết");
        if (code >= 80 && code <= 82) return I18n.t("Rain showers", "Mưa rào");
        if (code >= 95) return I18n.t("Thunderstorm", "Có dông");
        return I18n.t("Cloudy", "Nhiều mây");
    }

    public void expandNotificationShade() {
        try {
            Object sb = ctx.getSystemService("statusbar");
            Class<?> cls = Class.forName("android.app.StatusBarManager");
            Method m = cls.getMethod("expandNotificationsPanel");
            m.invoke(sb);
        } catch (Throwable ignored) {}
    }

    public void openClockApp() {
        final String tag = "MLauncher";
        // 1. Primary: system Alarms screen
        try {
            Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Throwable t) {
            Log.w(tag, "openClockApp ACTION_SHOW_ALARMS failed: " + t);
        }

        // 2. Fallback: ACTION_SET_ALARM
        try {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Throwable t) {
            Log.w(tag, "openClockApp ACTION_SET_ALARM failed: " + t);
        }

        // 3. Fallback: known OEM / stock clock packages
        PackageManager pm = ctx.getPackageManager();
        String[] knownPackages = new String[] {
            "com.android.BBKClock",
            "com.transsion.deskclock",
            "com.google.android.deskclock",
            "com.android.deskclock",
            "com.sec.android.app.clockpackage",
            "com.coloros.alarmclock",
            "com.oneplus.deskclock",
            "com.miui.clock",
            "com.huawei.deskclock",
            "com.android.alarmclock"
        };
        for (String pkg : knownPackages) {
            try {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return;
                }
            } catch (Throwable t) {
                Log.w(tag, "openClockApp launch package " + pkg + " failed: " + t);
            }
        }

        // 4. Fallback: query launcher activities matching clock packages
        try {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null || ri.activityInfo.packageName == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    String lower = pkg.toLowerCase(Locale.ROOT);
                    if (lower.contains("deskclock")
                            || lower.contains("alarmclock")
                            || lower.contains("clockpackage")
                            || lower.endsWith(".clock")) {
                        Intent launch = new Intent(Intent.ACTION_MAIN);
                        launch.addCategory(Intent.CATEGORY_LAUNCHER);
                        launch.setComponent(new ComponentName(pkg, ri.activityInfo.name));
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(launch);
                        return;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(tag, "openClockApp launcher query fallback failed: " + t);
        }
    }

    public void openCreateCalendarEvent() {
        try {
            Intent i = new Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void openCalendarApp() {
        final String tag = "MLauncher";
        // 1. Primary: system Calendar category selector
        try {
            Intent i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Throwable t) {
            Log.w(tag, "openCalendarApp selector failed: " + t);
        }
        // 2. Fallback: CalendarContract time view
        try {
            Uri uri = CalendarContract.CONTENT_URI.buildUpon()
                    .appendPath("time")
                    .appendPath(String.valueOf(System.currentTimeMillis()))
                    .build();
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Throwable t) {
            Log.w(tag, "openCalendarApp time URI failed: " + t);
        }
        // 3. Fallback: known OEM / stock calendar packages
        PackageManager pm = ctx.getPackageManager();
        String[] knownPackages = new String[] {
            "com.google.android.calendar",
            "com.bbk.calendar",
            "com.vivo.calendar",
            "com.transsion.calendar",
            "com.android.calendar",
            "com.samsung.android.calendar"
        };
        for (String pkg : knownPackages) {
            try {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return;
                }
            } catch (Throwable t) {
                Log.w(tag, "openCalendarApp launch " + pkg + " failed: " + t);
            }
        }
    }

    public boolean openWeatherApp() {
        final String tag = "MLauncher";
        PackageManager pm = ctx.getPackageManager();
        String[] knownPackages = new String[] {
            "com.vivo.weather",
            "com.rlk.weathers",
            "com.transsion.weather",
            "com.google.android.apps.weather",
            "com.sec.android.daemonapp",
            "com.miui.weather2",
            "com.coloros.weather2",
            "com.oppo.weather",
            "com.heytap.weather",
            "net.oneplus.weather",
            "com.huawei.android.totemweather",
            "com.hihonor.android.totemweather",
            "com.motorola.timeweatherwidget",
            "com.sonyericsson.weather",
            "com.asus.weathertime",
            "org.breezyweather",
            "com.accuweather.android",
            "com.weather.Weather"
        };
        for (String pkg : knownPackages) {
            try {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return true;
                }
            } catch (Throwable t) {
                Log.w(tag, "openWeatherApp launch " + pkg + " failed: " + t);
            }
        }

        // Explicit OEM main activities if installed and enabled
        String[][] explicitActivities = new String[][] {
            { "com.vivo.weather", "com.vivo.weather.WeatherMain" },
            { "com.rlk.weathers", "com.rlk.weathers.ui.main.MainActivity" },
            { "com.sec.android.daemonapp", "com.sec.android.daemonapp.app.MainActivity" }
        };
        for (String[] entry : explicitActivities) {
            String pkg = entry[0];
            String cls = entry[1];
            try {
                if (!pm.getApplicationInfo(pkg, 0).enabled) continue;
                Intent launch = new Intent(Intent.ACTION_MAIN);
                launch.addCategory(Intent.CATEGORY_LAUNCHER);
                launch.setComponent(new ComponentName(pkg, cls));
                if (pm.resolveActivity(launch, 0) != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return true;
                }
            } catch (Throwable t) {
                Log.w(tag, "openWeatherApp explicit " + pkg + "/" + cls + " failed: " + t);
            }
        }

        // Tier 2: query launcher activities matching weather package name or label
        String selfPkg = ctx.getPackageName();
        try {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null || ri.activityInfo.packageName == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (selfPkg.equals(pkg)) continue;
                    String pkgLow = pkg.toLowerCase(Locale.ROOT);
                    CharSequence lblCs = ri.loadLabel(pm);
                    String lblLow = lblCs != null ? lblCs.toString().toLowerCase(Locale.ROOT) : "";
                    if (pkgLow.contains("weather") || pkgLow.contains("meteo") || pkgLow.contains("thoitiet")
                            || lblLow.contains("weather") || lblLow.contains("thời tiết")) {
                        Intent launch = new Intent(Intent.ACTION_MAIN);
                        launch.addCategory(Intent.CATEGORY_LAUNCHER);
                        launch.setComponent(new ComponentName(pkg, ri.activityInfo.name));
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(launch);
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(tag, "openWeatherApp query fallback failed: " + t);
        }

        // Tier 3: if a stock weather app is installed but disabled, open its App Info so user can re-enable it
        for (String pkg : knownPackages) {
            try {
                android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                if (ai != null && !ai.enabled) {
                    android.widget.Toast.makeText(
                            ctx,
                            I18n.t("Default Weather app is disabled — tap Enable",
                                    "Ứng dụng Thời tiết mặc định đang bị tắt — hãy bật lại"),
                            android.widget.Toast.LENGTH_LONG).show();
                    openAppInfo(pkg);
                    return true;
                }
            } catch (Throwable ignored) {}
        }

        return false;
    }

    public void openUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void dialContact(String phone) {
        try {
            Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void openDefaultLauncherSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_HOME_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void openNotificationAccessSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void openAccessibilitySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    public void openUsageAccessSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }
}
