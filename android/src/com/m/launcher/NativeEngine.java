package com.m.launcher;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Direct JNI bridge to the Rust engine compiled in libmlauncher.so.
 */
public final class NativeEngine {
    static {
        System.loadLibrary("mlauncher");
    }

    private static final String CONFIG_FILE = "mlauncher_config.json";

    public static native String nativeInit(String configJson);
    public static native String nativeGetConfigJson();
    public static native boolean nativeUpdateConfigJson(String configJson);
    public static native String nativeGetPaletteJson();

    public static native int nativeSetAppsJson(String appsJson);
    public static native void nativeSetNotificationsJson(String notifsJson);
    public static native void nativeSetCalendarJson(String eventsJson);
    public static native void nativeSetContactsJson(String contactsJson);
    public static native void nativeSetShortcutsJson(String shortcutsJson);
    public static native void nativeSetWeatherJson(String weatherJson);
    public static native void nativeSetMediaJson(String mediaJson);
    public static native void nativeSetWallpaperColors(int primaryArgb, boolean isDark);
    public static native void nativeSetAudioConnected(boolean connected);
    public static native void nativeSetLocale(String langCode);
    public static native void nativeSetTimeInfo(int hour24, int minute, int second, String dateLabel, int batteryPct, boolean isCharging);
    public static native void nativeSyncUsageStatsJson(String usageJson);

    public static native byte[] nativeRenderFrame(float width, float height, float density, float insetTop, float insetBottom, long frameTimeNs, long nowMs);
    public static native String nativeHandleTouch(int actionType, float x, float y, long nowMs);
    public static native void nativeOnHomePressed();
    public static native boolean nativeOnBackPressed();

    public static native String nativeSearchJson(String query);
    public static native String nativeRequestLaunchApp(String pkg, String act, long nowMs, boolean bypassBreaker);

    public static native boolean nativeToggleFavorite(String key);
    public static native void nativeMoveFavorite(int from, int to);
    public static native boolean nativeToggleHidden(String pkg);
    public static native void nativeRenameApp(String pkg, String newName);
    public static native boolean nativeToggleMusicApp(String pkg);
    public static native boolean nativeToggleSummaryBatched(String pkg);
    public static native void nativeSetUsageBreaker(String pkg, int limitMinutes, boolean enabled);
    public static native void nativeRemoveUsageBreaker(String pkg);

    public static native String nativeGetUsageRecapJson();
    public static native String nativeGetNotificationDigestJson();
    public static native String nativeCreateBackupJson(long nowMs);
    public static native boolean nativeRestoreBackupJson(String backupJson);

    public static native int nativeExtractDominantColor(byte[] rgba);

    public static void loadConfigFromDisk(Context ctx) {
        String raw = readTextFile(new File(ctx.getFilesDir(), CONFIG_FILE));
        if (!isValidConfig(raw)) {
            String backup = readTextFile(new File(ctx.getFilesDir(), CONFIG_FILE + ".bak"));
            if (isValidConfig(backup)) {
                raw = backup;
            }
        }
        nativeInit(isValidConfig(raw) ? raw : "");
    }

    public static void saveConfigToDisk(Context ctx) {
        try {
            String json = nativeGetConfigJson();
            if (!isValidConfig(json)) return;
            File dir = ctx.getFilesDir();
            File target = new File(dir, CONFIG_FILE);
            File tmp = new File(dir, CONFIG_FILE + ".tmp");
            File backup = new File(dir, CONFIG_FILE + ".bak");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            if (target.exists() && isValidConfig(readTextFile(target))) {
                backup.delete();
                if (!target.renameTo(backup)) {
                    if (!tmp.renameTo(target)) tmp.delete();
                    return;
                }
            }
            if (!tmp.renameTo(target)) {
                if (backup.exists() && !target.exists()) backup.renameTo(target);
                tmp.delete();
            }
        } catch (Throwable ignored) {}
    }

    private static String readTextFile(File f) {
        try {
            if (!f.exists()) return "";
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] data = new byte[(int) f.length()];
                int read = fis.read(data);
                return read > 0 ? new String(data, 0, read, StandardCharsets.UTF_8) : "";
            }
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean isValidConfig(String raw) {
        if (raw == null || raw.trim().isEmpty()) return false;
        try {
            new JSONObject(raw);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
