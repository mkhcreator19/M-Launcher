package com.m.launcher;

import java.util.Locale;

/**
 * Lightweight zero-overhead localization following Android's current system locale.
 */
public final class I18n {
    private I18n() {}

    public static String langCode() {
        String lang = Locale.getDefault().getLanguage();
        return lang != null ? lang.toLowerCase(Locale.ROOT) : "en";
    }

    public static boolean isVi() {
        return langCode().startsWith("vi");
    }

    public static String t(String en, String vi) {
        return isVi() ? vi : en;
    }

    public static String optionLabel(String key) {
        switch (key) {
            case "Classic": return t("Classic", "Cổ điển");
            case "MinimalLight": return t("Minimal Light", "Tối giản mảnh");
            case "BoldModern": return t("Bold Modern", "Hiện đại đậm");
            case "AnalogDot": return t("Analog Clock", "Đồng hồ kim");
            case "Hidden": return t("Hidden", "Ẩn");

            case "AutoWallpaper": return t("Auto Wallpaper", "Tự động theo hình nền");
            case "MLauncherPure": return t("M Launcher Pure", "M Launcher Thuần khiết");
            case "PitchBlackOled": return t("Pitch-Black OLED", "Đen tuyền OLED");
            case "NordFrost": return t("Nord Frost", "Bắc Âu (Nord Frost)");
            case "SakuraPastel": return t("Sakura Pastel", "Hoa anh đào (Sakura)");
            case "ForestCalm": return t("Forest Calm", "Rừng tĩnh lặng (Forest)");
            case "AmberSunset": return t("Amber Sunset", "Hoàng hôn hổ phách");

            case "System": return t("System Default", "Mặc định hệ thống");
            case "Circle": return t("Circle", "Hình tròn");
            case "Square": return t("Square", "Hình vuông");
            case "RoundedSquare": return t("Rounded Square", "Vuông bo góc");
            case "Squircle": return t("Squircle", "Vuông bo mềm (Squircle)");
            case "Teardrop": return t("Teardrop", "Giọt nước");
            case "Hexagon": return t("Hexagon", "Lục giác");

            case "NotificationShade": return t("Notification Shade", "Kéo thanh thông báo");
            case "SmartSearch": return t("Smart Search", "Tìm kiếm thông minh");
            case "AllApps": return t("Open All Apps", "Mở tất cả ứng dụng");
            case "Settings": return t("M Launcher Settings", "Cài đặt M Launcher");
            case "QuickLock": return t("Lock Screen", "Khóa màn hình");
            case "None": return t("None", "Không làm gì");
            case "CalendarAgenda": return t("Calendar Agenda", "Lịch trình hôm nay");
            case "NotificationSummary": return t("Notification Summary", "Tóm tắt thông báo");
            default: return key;
        }
    }
}
