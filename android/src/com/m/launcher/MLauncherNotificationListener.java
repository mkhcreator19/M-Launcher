package com.m.launcher;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MLauncherNotificationListener extends NotificationListenerService {
    public interface Listener {
        void onNotificationsUpdated();
        void onMediaUpdated();
    }

    public static final class NotificationDetail {
        public final String key;
        public final String packageName;
        public final String title;
        public final String fullText;
        public final long postTimeMs;
        public final boolean canReply;
        public final boolean hasContentIntent;

        public NotificationDetail(String key, String packageName, String title, String fullText,
                                  long postTimeMs, boolean canReply, boolean hasContentIntent) {
            this.key = key;
            this.packageName = packageName;
            this.title = title;
            this.fullText = fullText;
            this.postTimeMs = postTimeMs;
            this.canReply = canReply;
            this.hasContentIntent = hasContentIntent;
        }
    }

    private static volatile MLauncherNotificationListener sInstance;
    private static volatile Listener sUiListener;

    private final Map<String, StatusBarNotification> activeMap = new ConcurrentHashMap<>();
    private final Map<String, Notification.Action> replyActionMap = new ConcurrentHashMap<>();
    private MediaController activeMediaController;

    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            pushMediaToRust();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            pushMediaToRust();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            controllers -> bindPrimaryMediaController(controllers);

    public static void setUiListener(Listener listener) {
        sUiListener = listener;
        if (listener == null) return;
        MLauncherNotificationListener inst = sInstance;
        if (inst != null) {
            inst.syncAll();
        }
    }

    public static boolean isConnected() {
        return sInstance != null;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        sInstance = this;
        registerMediaSessions();
        syncAll();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        unregisterMediaSessions();
        if (sInstance == this) {
            sInstance = null;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        syncNotifications();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        syncNotifications();
    }

    public void syncAll() {
        syncNotifications();
        pushMediaToRust();
    }

    private void registerMediaSessions() {
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                ComponentName cn = new ComponentName(this, MLauncherNotificationListener.class);
                msm.addOnActiveSessionsChangedListener(sessionsListener, cn);
                bindPrimaryMediaController(msm.getActiveSessions(cn));
            }
        } catch (Throwable ignored) {}
    }

    private void unregisterMediaSessions() {
        try {
            if (activeMediaController != null) {
                activeMediaController.unregisterCallback(mediaCallback);
                activeMediaController = null;
            }
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                msm.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Throwable ignored) {}
    }

    private void bindPrimaryMediaController(List<MediaController> controllers) {
        try {
            if (activeMediaController != null) {
                activeMediaController.unregisterCallback(mediaCallback);
                activeMediaController = null;
            }
            if (controllers != null && !controllers.isEmpty()) {
                MediaController chosen = controllers.get(0);
                for (MediaController mc : controllers) {
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                        chosen = mc;
                        break;
                    }
                }
                activeMediaController = chosen;
                activeMediaController.registerCallback(mediaCallback);
            }
            pushMediaToRust();
        } catch (Throwable ignored) {}
    }

    private void syncNotifications() {
        try {
            StatusBarNotification[] list = getActiveNotifications();
            activeMap.clear();
            replyActionMap.clear();
            JSONArray arr = new JSONArray();
            if (list != null) {
                for (StatusBarNotification sbn : list) {
                    if (sbn == null) continue;
                    String pkg = sbn.getPackageName();
                    if (getPackageName().equals(pkg)) continue;
                    Notification n = sbn.getNotification();
                    if (n == null) continue;
                    // Skip group summary duplicates
                    if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;

                    Bundle extras = n.extras;
                    String title = extras != null ? charSeq(extras.getCharSequence(Notification.EXTRA_TITLE)) : "";
                    String text = extras != null ? charSeq(extras.getCharSequence(Notification.EXTRA_TEXT)) : "";
                    String bigText = extras != null ? charSeq(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)) : "";
                    if (!bigText.isEmpty() && bigText.length() > text.length()) {
                        text = bigText;
                    }
                    if (title.isEmpty() && text.isEmpty()) continue;

                    boolean canReply = false;
                    if (n.actions != null) {
                        for (Notification.Action act : n.actions) {
                            if (act != null && act.getRemoteInputs() != null && act.getRemoteInputs().length > 0) {
                                canReply = true;
                                replyActionMap.put(sbn.getKey(), act);
                                break;
                            }
                        }
                    }

                    activeMap.put(sbn.getKey(), sbn);
                    JSONObject obj = new JSONObject();
                    obj.put("key", sbn.getKey());
                    obj.put("package_name", pkg);
                    obj.put("title", title);
                    obj.put("text", text);
                    obj.put("timestamp_ms", sbn.getPostTime());
                    obj.put("can_reply", canReply);
                    obj.put("is_ongoing", sbn.isOngoing());
                    obj.put("is_messaging", Notification.CATEGORY_MESSAGE.equals(n.category) || canReply);
                    arr.put(obj);
                }
            }
            NativeEngine.nativeSetNotificationsJson(arr.toString());
            Listener l = sUiListener;
            if (l != null) l.onNotificationsUpdated();
        } catch (Throwable ignored) {}
    }

    private void pushMediaToRust() {
        try {
            JSONObject obj = new JSONObject();
            MediaController mc = activeMediaController;
            if (mc == null) {
                obj.put("active", false);
                obj.put("playing", false);
                obj.put("package_name", "");
                obj.put("title", "");
                obj.put("artist", "");
                obj.put("position_ms", 0);
                obj.put("duration_ms", 0);
            } else {
                MediaMetadata md = mc.getMetadata();
                PlaybackState ps = mc.getPlaybackState();
                String title = md != null ? safeStr(md.getString(MediaMetadata.METADATA_KEY_TITLE)) : "";
                String artist = md != null ? safeStr(md.getString(MediaMetadata.METADATA_KEY_ARTIST)) : "";
                boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
                boolean active = !title.isEmpty() || playing;
                obj.put("active", active);
                obj.put("playing", playing);
                obj.put("package_name", safeStr(mc.getPackageName()));
                obj.put("title", title.isEmpty() ? "Now Playing" : title);
                obj.put("artist", artist);
                obj.put("position_ms", ps != null ? ps.getPosition() : 0);
                obj.put("duration_ms", md != null ? md.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0);
            }
            NativeEngine.nativeSetMediaJson(obj.toString());
            Listener l = sUiListener;
            if (l != null) l.onMediaUpdated();
        } catch (Throwable ignored) {}
    }

    public static List<NotificationDetail> getNotificationsForPackage(String packageName, String priorityKey) {
        MLauncherNotificationListener inst = sInstance;
        if (inst == null || packageName == null || packageName.isEmpty()) {
            return Collections.emptyList();
        }
        List<NotificationDetail> out = new ArrayList<>();
        for (StatusBarNotification sbn : inst.activeMap.values()) {
            if (sbn == null || !packageName.equals(sbn.getPackageName())) continue;
            if (sbn.isOngoing()) continue;
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
            Bundle extras = n.extras;
            String title = extras != null ? charSeq(extras.getCharSequence(Notification.EXTRA_TITLE)) : "";
            String fullText = extractFullText(n);
            if (title.isEmpty() && fullText.isEmpty()) continue;
            boolean canReply = inst.replyActionMap.containsKey(sbn.getKey());
            out.add(new NotificationDetail(
                    sbn.getKey(),
                    packageName,
                    title,
                    fullText,
                    sbn.getPostTime(),
                    canReply,
                    n.contentIntent != null));
        }
        Collections.sort(out, (a, b) -> {
            if (priorityKey != null && !priorityKey.isEmpty()) {
                boolean aPrio = priorityKey.equals(a.key);
                boolean bPrio = priorityKey.equals(b.key);
                if (aPrio != bPrio) return aPrio ? -1 : 1;
            }
            return Long.compare(b.postTimeMs, a.postTimeMs);
        });
        return out;
    }

    @SuppressWarnings("deprecation")
    private static String extractFullText(Notification n) {
        Bundle extras = n.extras;
        if (extras == null) return "";

        // 1. MessagingStyle conversation lines
        try {
            Parcelable[] msgs = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0) {
                StringBuilder sb = new StringBuilder();
                for (Parcelable p : msgs) {
                    if (!(p instanceof Bundle)) continue;
                    Bundle mb = (Bundle) p;
                    String sender = charSeq(mb.getCharSequence("sender"));
                    String text = charSeq(mb.getCharSequence("text"));
                    if (text.isEmpty()) continue;
                    if (sb.length() > 0) sb.append('\n');
                    if (!sender.isEmpty()) sb.append(sender).append(": ");
                    sb.append(text);
                }
                if (sb.length() > 0) return sb.toString();
            }
        } catch (Throwable ignored) {}

        // 2. InboxStyle multi-line text
        try {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null && lines.length > 0) {
                StringBuilder sb = new StringBuilder();
                for (CharSequence cs : lines) {
                    String line = charSeq(cs);
                    if (line.isEmpty()) continue;
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(line);
                }
                if (sb.length() > 0) return sb.toString();
            }
        } catch (Throwable ignored) {}

        // 3. BigTextStyle expanded text
        String bigText = charSeq(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (!bigText.isEmpty()) return bigText;

        // 4. Standard notification body
        return charSeq(extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    private static Bundle buildBalAllowedOptions() {
        ActivityOptions opts = ActivityOptions.makeBasic();
        if (Build.VERSION.SDK_INT >= 34) {
            opts.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        }
        return opts.toBundle();
    }

    public static boolean isWeatherNotification(String key, String fallbackPkg) {
        MLauncherNotificationListener inst = sInstance;
        StatusBarNotification sbn = (inst != null && key != null) ? inst.activeMap.get(key) : null;
        String pkg = sbn != null ? sbn.getPackageName() : fallbackPkg;
        if (!"com.google.android.googlequicksearchbox".equals(pkg)) {
            return false;
        }
        String lowerKey = key != null ? key.toLowerCase(java.util.Locale.ROOT) : "";
        if (containsWeatherToken(lowerKey)) return true;
        if (sbn != null) {
            String tag = sbn.getTag() != null ? sbn.getTag().toLowerCase(java.util.Locale.ROOT) : "";
            String groupKey = sbn.getGroupKey() != null ? sbn.getGroupKey().toLowerCase(java.util.Locale.ROOT) : "";
            Notification n = sbn.getNotification();
            String channelId = (n != null && n.getChannelId() != null)
                    ? n.getChannelId().toLowerCase(java.util.Locale.ROOT) : "";
            if (containsWeatherToken(tag) || containsWeatherToken(groupKey) || containsWeatherToken(channelId)) {
                return true;
            }
            if (n != null && n.extras != null) {
                String title = charSeq(n.extras.getCharSequence(Notification.EXTRA_TITLE)).toLowerCase(java.util.Locale.ROOT);
                String text = charSeq(n.extras.getCharSequence(Notification.EXTRA_TEXT)).toLowerCase(java.util.Locale.ROOT);
                String combined = title + " " + text;
                if (combined.contains("thời tiết")
                        || combined.contains("dự báo")
                        || combined.contains("weather")
                        || combined.contains("forecast")
                        || hasDegreeNumber(combined)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsWeatherToken(String s) {
        return s.contains("::wx") || s.contains("wx.f") || s.contains("wx_") || s.contains("weather");
    }

    private static boolean hasDegreeNumber(String s) {
        for (int i = 1; i < s.length(); i++) {
            if (s.charAt(i) == '°' && Character.isDigit(s.charAt(i - 1))) {
                return true;
            }
        }
        return false;
    }

    public static boolean openNotification(String key) {
        return openNotification(sInstance, key);
    }

    public static boolean openNotification(Context ctx, String key) {
        MLauncherNotificationListener inst = sInstance;
        if (inst == null || key == null || key.isEmpty()) return false;
        StatusBarNotification sbn = inst.activeMap.get(key);
        if (sbn == null || sbn.getNotification() == null || sbn.getNotification().contentIntent == null) return false;
        PendingIntent pi = sbn.getNotification().contentIntent;
        if (Build.VERSION.SDK_INT >= 31 && !pi.isActivity()) {
            Log.w("MLauncher", "openNotification skipped non-activity trampoline PendingIntent for " + sbn.getPackageName());
            return false;
        }
        try {
            Context sendCtx = ctx != null ? ctx : inst;
            pi.send(sendCtx, 0, null, null, null, null, buildBalAllowedOptions());
            return true;
        } catch (Throwable t) {
            Log.w("MLauncher", "openNotification PendingIntent failed: " + t);
            return false;
        }
    }

    public static void dismissNotification(String key) {
        MLauncherNotificationListener inst = sInstance;
        if (inst == null) return;
        try {
            inst.cancelNotification(key);
        } catch (Throwable ignored) {}
    }

    public static boolean sendDirectReply(Context ctx, String key, String replyText) {
        MLauncherNotificationListener inst = sInstance;
        if (inst == null || replyText == null || replyText.trim().isEmpty()) return false;
        Notification.Action act = inst.replyActionMap.get(key);
        if (act == null || act.getRemoteInputs() == null || act.getRemoteInputs().length == 0) return false;
        try {
            Intent fill = new Intent();
            Bundle bundle = new Bundle();
            for (RemoteInput ri : act.getRemoteInputs()) {
                bundle.putCharSequence(ri.getResultKey(), replyText.trim());
            }
            RemoteInput.addResultsToIntent(act.getRemoteInputs(), fill, bundle);
            act.actionIntent.send(ctx, 0, fill);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void controlMedia(Context ctx, String command) {
        MLauncherNotificationListener inst = sInstance;
        if (inst == null || inst.activeMediaController == null) return;
        MediaController mc = inst.activeMediaController;
        try {
            switch (command) {
                case "prev":
                    mc.getTransportControls().skipToPrevious();
                    break;
                case "next":
                    mc.getTransportControls().skipToNext();
                    break;
                case "play_pause":
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                        mc.getTransportControls().pause();
                    } else {
                        mc.getTransportControls().play();
                    }
                    break;
                case "open":
                    PendingIntent pi = mc.getSessionActivity();
                    if (pi != null) {
                        try {
                            pi.send(ctx, 0, null, null, null, null, buildBalAllowedOptions());
                            return;
                        } catch (Throwable t) {
                            Log.w("MLauncher", "controlMedia sessionActivity send failed: " + t);
                        }
                    }
                    if (mc.getPackageName() != null) {
                        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(mc.getPackageName());
                        if (launch != null) {
                            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            ctx.startActivity(launch);
                        }
                    }
                    break;
            }
        } catch (Throwable ignored) {}
    }

    private static String charSeq(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }

    private static String safeStr(String s) {
        return s == null ? "" : s;
    }
}
