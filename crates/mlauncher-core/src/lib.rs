pub mod layout;
pub mod model;
pub mod notifications;
pub mod search;
pub mod storage;
pub mod theme;
pub mod wave;
pub mod wellbeing;

use crate::layout::{SceneState, ScreenMode, TimeInfo};
use crate::model::{
    AppInfo, CalendarEvent, ContactItem, LauncherAction, LauncherConfig, LocaleLang, MediaState,
    NotificationItem, ShortcutItem, UsageBreakerRule, WeatherData,
};
use crate::notifications::{build_notification_digest, NotificationDigest};
use crate::search::{run_smart_search, SearchResultItem};
use crate::theme::{resolve_palette, ResolvedPalette};
use crate::wave::{build_app_sections, AppListSection};
use crate::wellbeing::{UsageRecapEntry, WellbeingTracker};
use std::collections::{HashMap, HashSet};

pub struct LauncherEngine {
    pub config: LauncherConfig,
    pub apps: Vec<AppInfo>,
    pub shortcuts: Vec<ShortcutItem>,
    pub contacts: Vec<ContactItem>,
    pub notifications: Vec<NotificationItem>,
    pub calendar_events: Vec<CalendarEvent>,
    pub weather: Option<WeatherData>,
    pub media: MediaState,
    pub audio_device_connected: bool,
    pub wallpaper_primary: u32,
    pub wallpaper_is_dark: bool,
    pub lang: LocaleLang,
    pub time: TimeInfo,
    pub wellbeing: WellbeingTracker,
    pub scene: SceneState,

    // Derived caches
    pub sections: Vec<AppListSection>,
    pub digest: NotificationDigest,
}

impl Default for LauncherEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl LauncherEngine {
    pub fn new() -> Self {
        Self {
            config: LauncherConfig::default(),
            apps: Vec::new(),
            shortcuts: Vec::new(),
            contacts: Vec::new(),
            notifications: Vec::new(),
            calendar_events: Vec::new(),
            weather: None,
            media: MediaState::default(),
            audio_device_connected: false,
            wallpaper_primary: 0xFF64B5F6,
            wallpaper_is_dark: true,
            lang: LocaleLang::En,
            time: TimeInfo::default(),
            wellbeing: WellbeingTracker::default(),
            scene: SceneState::default(),
            sections: Vec::new(),
            digest: NotificationDigest::default(),
        }
    }

    pub fn load_config_json(&mut self, json: &str) -> Result<(), String> {
        self.config = storage::deserialize_config(json)?;
        self.config.favorites.retain(|f| !f.starts_with("folder:"));
        if !self.config.favorites.is_empty() {
            self.config.favorites_initialized = true;
        }
        self.rebuild_derived();
        Ok(())
    }

    pub fn export_config_json(&self) -> Result<String, String> {
        storage::serialize_config(&self.config)
    }

    pub fn create_backup(&self, now_ms: i64) -> Result<String, String> {
        storage::create_backup_json(&self.config, &self.wellbeing.launch_counts, now_ms)
    }

    pub fn restore_backup(&mut self, json: &str) -> Result<(), String> {
        let bundle = storage::restore_backup_json(json)?;
        self.config = bundle.config;
        self.config.favorites.retain(|f| !f.starts_with("folder:"));
        self.config.favorites_initialized = true;
        self.wellbeing.launch_counts = bundle.launch_counts;
        self.rebuild_derived();
        Ok(())
    }

    pub fn set_apps(&mut self, mut apps: Vec<AppInfo>) {
        // Apply custom renames & music flags from config
        for app in &mut apps {
            if let Some(custom) = self.config.renamed_apps.get(&app.package_name) {
                app.custom_label = Some(custom.clone());
            }
            if self.config.music_apps.contains(&app.package_name) {
                app.is_music_app = true;
            }
        }
        self.apps = apps;

        // First-launch sensible defaults if user hasn't picked favorites yet
        if !self.config.favorites_initialized && !self.apps.is_empty() {
            let defaults = [
                "dialer", "phone", "contacts", "messaging", "mms", "chrome", "browser",
                "camera", "gallery", "photos", "settings", "youtube", "zalo", "whatsapp",
            ];
            let mut picked = Vec::new();
            for kw in defaults {
                if let Some(a) = self.apps.iter().find(|a| {
                    let p = a.package_name.to_lowercase();
                    p.contains(kw) && !picked.contains(&a.package_name)
                }) {
                    picked.push(a.package_name.clone());
                    if picked.len() >= 6 {
                        break;
                    }
                }
            }
            if picked.is_empty() {
                for a in self.apps.iter().take(6) {
                    picked.push(a.package_name.clone());
                }
            }
            self.config.favorites = picked;
            self.config.favorites_initialized = true;
        }
        self.rebuild_derived();
    }

    pub fn set_notifications(&mut self, items: Vec<NotificationItem>) {
        self.notifications = items;
        self.rebuild_notifications();
    }

    pub fn set_calendar_events(&mut self, events: Vec<CalendarEvent>) {
        self.calendar_events = events;
    }

    pub fn set_contacts(&mut self, contacts: Vec<ContactItem>) {
        self.contacts = contacts;
    }

    pub fn set_shortcuts(&mut self, shortcuts: Vec<ShortcutItem>) {
        self.shortcuts = shortcuts;
    }

    pub fn set_weather(&mut self, weather: Option<WeatherData>) {
        self.weather = weather;
    }

    pub fn set_media(&mut self, media: MediaState) {
        self.media = media;
    }

    pub fn set_wallpaper_colors(&mut self, primary_argb: u32, is_dark: bool) {
        self.wallpaper_primary = primary_argb;
        self.wallpaper_is_dark = is_dark;
    }

    pub fn set_audio_connected(&mut self, connected: bool) {
        self.audio_device_connected = connected;
    }

    pub fn set_locale(&mut self, lang_code: &str) {
        self.lang = LocaleLang::from_code(lang_code);
    }

    pub fn set_time_info(&mut self, time: TimeInfo) {
        self.time = time;
    }

    pub fn sync_usage_stats(&mut self, usage_minutes_today: HashMap<String, u32>) {
        self.wellbeing.sync_usage_minutes(usage_minutes_today);
        self.rebuild_derived();
    }

    pub fn resolved_palette(&self) -> ResolvedPalette {
        resolve_palette(&self.config.theme, self.wallpaper_primary, self.wallpaper_is_dark)
    }

    pub fn rebuild_derived(&mut self) {
        for app in &mut self.apps {
            app.custom_label = self.config.renamed_apps.get(&app.package_name).cloned();
            app.is_music_app = self.config.music_apps.contains(&app.package_name);
        }
        self.sections = build_app_sections(
            &self.apps,
            &self.config.hidden_apps,
            &self.wellbeing.launch_counts,
            self.config.smart_sort_by_usage,
        );
        self.scene.wave.rebuild_available_letters(&self.sections);
        self.rebuild_notifications();
    }

    fn rebuild_notifications(&mut self) {
        let fav_pkgs: HashSet<String> = self.config.favorites.iter().cloned().collect();
        self.digest = build_notification_digest(
            &self.notifications,
            &fav_pkgs,
            &self.config.summary_batched_apps,
            self.config.inline_notifications_enabled,
            self.config.notification_summary_enabled,
        );
    }

    // === USER MUTATIONS ===
    pub fn toggle_favorite(&mut self, key: &str) -> bool {
        self.config.favorites_initialized = true;
        if let Some(pos) = self.config.favorites.iter().position(|x| x == key) {
            self.config.favorites.remove(pos);
            self.rebuild_notifications();
            false
        } else {
            self.config.favorites.push(key.to_string());
            self.rebuild_notifications();
            true
        }
    }

    pub fn move_favorite(&mut self, from: usize, to: usize) {
        if from < self.config.favorites.len() && to < self.config.favorites.len() {
            let item = self.config.favorites.remove(from);
            self.config.favorites.insert(to, item);
        }
    }

    pub fn toggle_hidden(&mut self, pkg: &str) -> bool {
        let hidden = if self.config.hidden_apps.contains(pkg) {
            self.config.hidden_apps.remove(pkg);
            false
        } else {
            self.config.hidden_apps.insert(pkg.to_string());
            self.config.favorites.retain(|x| x != pkg);
            true
        };
        self.rebuild_derived();
        hidden
    }

    pub fn rename_app(&mut self, pkg: &str, new_name: &str) {
        let trimmed = new_name.trim();
        if trimmed.is_empty() {
            self.config.renamed_apps.remove(pkg);
        } else {
            self.config.renamed_apps.insert(pkg.to_string(), trimmed.to_string());
        }
        self.rebuild_derived();
    }

    pub fn toggle_music_app(&mut self, pkg: &str) -> bool {
        let added = if self.config.music_apps.contains(pkg) {
            self.config.music_apps.remove(pkg);
            false
        } else {
            self.config.music_apps.insert(pkg.to_string());
            true
        };
        self.rebuild_derived();
        added
    }

    pub fn toggle_summary_batched(&mut self, pkg: &str) -> bool {
        let added = if self.config.summary_batched_apps.contains(pkg) {
            self.config.summary_batched_apps.remove(pkg);
            false
        } else {
            self.config.summary_batched_apps.insert(pkg.to_string());
            true
        };
        self.rebuild_notifications();
        added
    }

    pub fn set_usage_breaker(&mut self, pkg: &str, limit_minutes: u32, enabled: bool) {
        if let Some(r) = self
            .config
            .usage_breaker_rules
            .iter_mut()
            .find(|r| r.package_name == pkg)
        {
            r.daily_limit_minutes = limit_minutes;
            r.enabled = enabled;
        } else {
            self.config.usage_breaker_rules.push(UsageBreakerRule {
                package_name: pkg.to_string(),
                daily_limit_minutes: limit_minutes,
                enabled,
            });
        }
    }

    pub fn remove_usage_breaker(&mut self, pkg: &str) {
        self.config.usage_breaker_rules.retain(|r| r.package_name != pkg);
    }

    /// Evaluates Usage Breaker before launching an app!
    pub fn request_launch_app(&mut self, package_name: &str, activity_name: &str, now_ms: i64, bypass_breaker: bool) -> LauncherAction {
        if bypass_breaker {
            self.wellbeing.snooze_breaker(package_name, now_ms, 5);
        } else {
            let decision =
                self.wellbeing
                    .check_usage_breaker(package_name, &self.config.usage_breaker_rules, now_ms);
            if decision.should_pause {
                let label = self
                    .apps
                    .iter()
                    .find(|a| a.package_name == package_name)
                    .map(|a| a.display_name().to_string())
                    .unwrap_or_else(|| package_name.to_string());
                return LauncherAction::ShowUsageBreakerPrompt {
                    package_name: package_name.to_string(),
                    app_label: label,
                    used_minutes: decision.used_minutes,
                    limit_minutes: decision.limit_minutes,
                    launches_today: decision.launches_today,
                };
            }
        }
        self.wellbeing.record_launch(package_name, now_ms);
        self.rebuild_derived();
        let resolved_act = if activity_name.is_empty() {
            self.apps
                .iter()
                .find(|a| a.package_name == package_name)
                .map(|a| a.activity_name.clone())
                .unwrap_or_default()
        } else {
            activity_name.to_string()
        };
        LauncherAction::LaunchApp {
            package_name: package_name.to_string(),
            activity_name: resolved_act,
        }
    }

    pub fn search(&self, query: &str) -> Vec<SearchResultItem> {
        run_smart_search(
            query,
            &self.apps,
            &self.shortcuts,
            &self.contacts,
            &self.config.hidden_apps,
            &self.wellbeing.launch_counts,
            self.config.search_engine,
        )
    }

    pub fn usage_recap(&self) -> Vec<UsageRecapEntry> {
        self.wellbeing.build_recap(&self.apps)
    }

    pub fn on_home_pressed(&mut self) {
        self.scene.set_mode(ScreenMode::Home);
    }

    pub fn on_back_pressed(&mut self) -> bool {
        if self.scene.mode == ScreenMode::AllApps {
            self.scene.set_mode(ScreenMode::Home);
            true
        } else {
            false
        }
    }

    pub fn handle_touch(
        &mut self,
        action_type: i32, // 0=DOWN, 1=MOVE, 2=UP, 3=LONG_PRESS
        x: f32,
        y: f32,
        now_ms: i64,
    ) -> Vec<LauncherAction> {
        let raw = match action_type {
            0 => self.scene.on_touch_down(x, y, now_ms, &self.config),
            1 => self.scene.on_touch_move(x, y, now_ms, &self.config),
            2 => self.scene.on_touch_up(x, y, now_ms, &self.config),
            3 => self.scene.on_long_press(x, y),
            _ => Vec::new(),
        };

        // Intercept LaunchApp (Usage Breaker) and DismissNotification (instant optimistic removal)
        let mut final_actions = Vec::with_capacity(raw.len());
        for act in raw {
            match act {
                LauncherAction::LaunchApp { package_name, activity_name } => {
                    final_actions.push(self.request_launch_app(&package_name, &activity_name, now_ms, false));
                }
                LauncherAction::DismissNotification { key } => {
                    self.notifications.retain(|n| n.key != key);
                    self.rebuild_notifications();
                    final_actions.push(LauncherAction::DismissNotification { key });
                }
                other => final_actions.push(other),
            }
        }
        final_actions
    }

    pub fn render_frame(
        &mut self,
        width: f32,
        height: f32,
        density: f32,
        inset_top: f32,
        inset_bottom: f32,
        frame_time_ns: i64,
        now_ms: i64,
    ) -> Vec<u8> {
        let palette = self.resolved_palette();
        let apps_by_pkg: HashMap<&str, &AppInfo> = self
            .apps
            .iter()
            .map(|a| (a.package_name.as_str(), a))
            .collect();

        let fav_pkgs: HashSet<String> = self.config.favorites.iter().cloned().collect();

        // Music app suggestions removed per user preference (Integrated Media Player remains).
        let music_suggestions: Vec<&AppInfo> = Vec::new();

        let often_used = if self.config.suggest_often_used {
            self.wellbeing
                .suggest_often_used(&self.apps, &fav_pkgs, &self.config.hidden_apps, 3)
        } else {
            Vec::new()
        };

        let next_event = self
            .calendar_events
            .iter()
            .filter(|e| e.end_ms >= now_ms)
            .min_by_key(|e| e.start_ms);

        self.scene.render_frame(
            width,
            height,
            density,
            inset_top,
            inset_bottom,
            frame_time_ns,
            now_ms,
            self.lang,
            &self.config,
            &palette,
            &self.time,
            self.weather.as_ref(),
            next_event,
            &self.media,
            &apps_by_pkg,
            &self.digest,
            &music_suggestions,
            &often_used,
            &self.sections,
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_apps() -> Vec<AppInfo> {
        vec![
            AppInfo {
                package_name: "com.android.chrome".into(),
                activity_name: "Main".into(),
                label: "Chrome".into(),
                custom_label: None,
                is_music_app: false,
                dominant_color: 0xFF4285F4,
                install_time_ms: 0,
            },
            AppInfo {
                package_name: "com.zing.zalo".into(),
                activity_name: "Main".into(),
                label: "Zalo".into(),
                custom_label: None,
                is_music_app: false,
                dominant_color: 0xFF0068FF,
                install_time_ms: 0,
            },
            AppInfo {
                package_name: "com.spotify.music".into(),
                activity_name: "Main".into(),
                label: "Spotify".into(),
                custom_label: None,
                is_music_app: true,
                dominant_color: 0xFF1DB954,
                install_time_ms: 0,
            },
        ]
    }

    #[test]
    fn test_full_engine_render_search_and_breaker() {
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        assert!(!engine.config.favorites.is_empty());

        // Render frame produces valid binary command stream
        let frame = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
        assert!(frame.len() > 30);
        let cmd_count = u32::from_le_bytes(frame[22..26].try_into().unwrap());
        assert!(cmd_count >= 5, "expected draw commands, got {}", cmd_count);

        // Smart search returns calculator + apps + web search
        let res = engine.search("zal");
        assert!(matches!(res.first(), Some(SearchResultItem::App { package_name, .. }) if package_name == "com.zing.zalo"));

        let calc = engine.search("12 * 8");
        assert!(matches!(calc.first(), Some(SearchResultItem::Calculator { result, .. }) if result == "96"));

        // Usage breaker blocks launch then allows after snooze
        engine.set_usage_breaker("com.zing.zalo", 10, true);
        let mut usage = HashMap::new();
        usage.insert("com.zing.zalo".into(), 15);
        engine.sync_usage_stats(usage);

        let act1 = engine.request_launch_app("com.zing.zalo", "Main", 2000, false);
        assert!(matches!(act1, LauncherAction::ShowUsageBreakerPrompt { .. }));

        let act2 = engine.request_launch_app("com.zing.zalo", "Main", 2000, true);
        assert!(matches!(act2, LauncherAction::LaunchApp { .. }));
    }

    #[test]
    fn test_java_signed_argb_json_deserialization() {
        let json = r#"[{"package_name":"com.test","activity_name":"Main","label":"Test","is_music_app":false,"dominant_color":-10177034,"install_time_ms":0}]"#;
        let apps: Vec<AppInfo> = serde_json::from_str(json).expect("negative Java int ARGB must deserialize");
        assert_eq!(apps.len(), 1);
        assert_eq!(apps[0].dominant_color, 0xFF64B5F6);
    }

    #[test]
    fn test_locale_auto_switching_vi_and_en() {
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.set_locale("vi");
        assert_eq!(engine.lang, LocaleLang::Vi);
        engine.scene.set_mode(ScreenMode::AllApps);
        let frame_vi = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
        let needle_vi = "Cài đặt M Launcher".as_bytes();
        assert!(frame_vi.windows(needle_vi.len()).any(|w| w == needle_vi));

        engine.set_locale("en");
        assert_eq!(engine.lang, LocaleLang::En);
        let frame_en = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_006_944_444, 1016);
        let needle_en = "M Launcher Settings".as_bytes();
        assert!(frame_en.windows(needle_en.len()).any(|w| w == needle_en));
    }

    fn parse_text_draw_cmds(frame: &[u8]) -> Vec<(u32, String)> {
        let mut out = Vec::new();
        if frame.len() < 26 {
            return out;
        }
        let cmd_count = u32::from_le_bytes(frame[22..26].try_into().unwrap());
        let mut i = 26usize;
        for _ in 0..cmd_count {
            if i >= frame.len() {
                break;
            }
            let op = frame[i];
            i += 1;
            match op {
                1 => i += 20, // FillRect
                2 => i += 32, // RoundRect
                3 => i += 24, // Circle
                4 => i += 24, // Line
                5 => {
                    // Text: x(4), y(4), sz(4), argb(4), align(1), weight(1), max_w(4), len(2), utf8
                    let argb = u32::from_le_bytes(frame[i + 12..i + 16].try_into().unwrap());
                    let len = u16::from_le_bytes(frame[i + 22..i + 24].try_into().unwrap()) as usize;
                    let s = std::str::from_utf8(&frame[i + 24..i + 24 + len]).unwrap_or("").to_string();
                    out.push((argb, s));
                    i += 24 + len;
                }
                6 => {
                    let len = u16::from_le_bytes(frame[i + 13..i + 15].try_into().unwrap()) as usize;
                    i += 15 + len;
                }
                7 => i += 24,
                8 => {}
                _ => break,
            }
        }
        out
    }

    #[test]
    fn test_custom_app_name_color_applied_to_render_frame() {
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.set_locale("vi");
        engine.set_wallpaper_colors(0xFF4285F4, false);
        engine.config.theme.preset = crate::model::ThemePreset::MLauncherPure;
        engine.config.theme.wallpaper_dim_alpha = 0.0;
        engine.set_time_info(TimeInfo {
            hour_24: 18,
            minute: 38,
            second: 0,
            date_label: "Th 4, thg 12 30".into(),
            battery_pct: 100,
            is_charging: true,
        });
        engine.set_weather(Some(WeatherData {
            location_name: "TP. Hồ Chí Minh".into(),
            temp_c: 29.0,
            feels_like_c: 31.0,
            weather_code: 2,
            condition: "Có mây".into(),
            humidity: 60,
            wind_kph: 10.0,
            updated_ms: 1000,
            daily: Vec::new(),
        }));
        engine.wellbeing.record_launch("com.spotify.music", 1000);
        engine.rebuild_derived();

        let custom_gold: u32 = 0xFFFACC15;
        engine.config.theme.app_name_color = custom_gold;
        let pal = engine.resolved_palette();
        assert_eq!(pal.accent, custom_gold);
        assert_eq!(pal.badge, custom_gold);
        assert_eq!(pal.accent_on, 0xFF0F172A);

        // Home screen: EVERY text DrawCmd must use custom_gold RGB
        let frame_home = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
        let texts_home = parse_text_draw_cmds(&frame_home);
        assert!(texts_home.iter().any(|(_, s)| s == "18:38"), "missing clock");
        assert!(texts_home.iter().any(|(_, s)| s == "Th 4, thg 12 30"), "missing date");
        assert!(texts_home.iter().any(|(_, s)| s.contains("29°")), "missing weather temp");
        assert!(texts_home.iter().any(|(_, s)| s.contains("100%")), "missing battery");
        assert!(texts_home.iter().any(|(_, s)| s == "DÙNG THƯỜNG XUYÊN"), "missing frequent header");
        assert!(texts_home.iter().any(|(_, s)| s == "⌕"), "missing action button");
        for (argb, s) in &texts_home {
            assert_eq!(
                argb & 0x00FF_FFFF,
                custom_gold & 0x00FF_FFFF,
                "home text '{}' leaked unsynced color 0x{:08X}",
                s,
                argb
            );
        }

        // All Apps screen: EVERY text DrawCmd must use custom_gold RGB
        engine.scene.set_mode(ScreenMode::AllApps);
        let frame_apps = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_006_944_444, 1016);
        let texts_apps = parse_text_draw_cmds(&frame_apps);
        assert!(texts_apps.iter().any(|(_, s)| s.contains("Cài đặt M Launcher")), "missing settings footer");
        for (argb, s) in &texts_apps {
            assert_eq!(
                argb & 0x00FF_FFFF,
                custom_gold & 0x00FF_FFFF,
                "all-apps text '{}' leaked unsynced color 0x{:08X}",
                s,
                argb
            );
        }

        // Auto mode (0) reverts palette accent to preset default
        engine.config.theme.app_name_color = 0;
        assert_ne!(engine.resolved_palette().accent, custom_gold);
    }

    #[test]
    fn test_144hz_submillisecond_physics_integration() {
        let mut engine = LauncherEngine::new();
        assert_eq!(engine.config.max_refresh_rate_hz, 144);
        engine.set_apps(sample_apps());
        let step_ns: i64 = 6_944_444; // exact 144 Hz frame interval (6.944 ms)
        let mut t_ns = 1_000_000_000i64;
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, t_ns, 1000);
        let _ = engine.handle_touch(0, 1040.0, 1100.0, 1005);
        for _ in 0..72 {
            t_ns += step_ns;
            let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, t_ns, 1000 + t_ns / 1_000_000);
        }
        assert!(engine.scene.wave.wave_intensity > 0.98, "wave should smoothly converge at 144Hz");
        assert!(engine.scene.mode_blend > 0.98, "mode transition should smoothly converge at 144Hz");
    }

    #[test]
    fn test_wave_alphabet_jumps_to_all_apps_and_back() {
        let mut engine = LauncherEngine::new();
        let mut apps = sample_apps();
        for ch in 'A'..='Z' {
            apps.push(AppInfo {
                package_name: format!("com.test.{}", ch),
                activity_name: "Main".into(),
                label: format!("{}App", ch),
                custom_label: None,
                is_music_app: false,
                dominant_color: 0xFF64B5F6,
                install_time_ms: 0,
            });
        }
        engine.set_apps(apps);
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
        // Touch lower-middle of right-edge alphabet bar -> jumps directly to a letter past A on frame 0
        let actions = engine.handle_touch(0, 1040.0, 1500.0, 1100);
        assert_eq!(engine.scene.mode, ScreenMode::AllApps);
        assert!(actions.iter().any(|a| matches!(a, LauncherAction::HapticTick)));
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_006_944_444, 1116);
        assert!(engine.scene.apps_scroll_y > 500.0, "expected instant jump down list on frame 0, got {}", engine.scene.apps_scroll_y);
        // Dragging all the way to the bottom of the alphabet bar must NOT trigger Smart Search
        let end_actions = engine.handle_touch(1, 1040.0, 2200.0, 1150);
        assert!(!end_actions.iter().any(|a| matches!(a, LauncherAction::OpenSmartSearch)));
        assert!(engine.on_back_pressed());
        assert_eq!(engine.scene.mode, ScreenMode::Home);
    }

    #[test]
    fn test_legacy_icon_pack_config_fields_ignored_cleanly() {
        use crate::model::{IconShape, ThemeConfig};
        let legacy_json = r#"{"icon_style":"GlassFrost","icon_shape":"Squircle","icon_pack_package":"com.example.pack","sync_system_icons":false,"app_name_color":0}"#;
        let parsed: ThemeConfig = serde_json::from_str(legacy_json).expect("legacy ThemeConfig must parse");
        assert_eq!(parsed.app_name_color, 0);
        assert_eq!(parsed.icon_shape, IconShape::Squircle);
        assert_eq!(parsed.icon_pack_package.as_deref(), Some("com.example.pack"));

        let unknown_json = r#"{"icon_shape":"Original"}"#;
        let parsed_unknown: ThemeConfig = serde_json::from_str(unknown_json).expect("unknown shape must fall back");
        assert_eq!(parsed_unknown.icon_shape, IconShape::System);
        assert!(parsed_unknown.icon_pack_package.is_none());
    }

    #[test]
    fn test_legacy_removed_features_config_deserializes_cleanly() {
        use crate::model::IconShape;
        let legacy_cfg = r#"{
            "favorites": ["folder:work", "com.zing.zalo"],
            "folders": [{"id": "work", "name": "Work", "app_packages": ["com.android.chrome"]}],
            "widget_stack": [{"app_widget_id": 7, "label": "Clock", "height_dp": 120.0}],
            "active_widget_index": 0,
            "theme": {
                "font_family": "Serif",
                "custom_font_path": "/tmp/a.ttf",
                "icon_shape": "Hexagon"
            }
        }"#;
        let mut engine = LauncherEngine::new();
        engine.load_config_json(legacy_cfg).expect("legacy config must deserialize");
        assert_eq!(engine.config.favorites, vec!["com.zing.zalo"]);
        assert_eq!(engine.config.theme.icon_shape, IconShape::Hexagon);
    }

    #[test]
    fn test_inline_notification_renders_frosted_box_and_hit_targets() {
        use crate::layout::HitTarget;
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.set_locale("vi");
        engine.set_notifications(vec![
            NotificationItem {
                key: "k_zalo".into(),
                package_name: "com.zing.zalo".into(),
                title: "Lan".into(),
                text: "Chiều nay đi cafe nhé?".into(),
                timestamp_ms: 2000,
                can_reply: true,
                is_ongoing: false,
                is_messaging: true,
            },
            NotificationItem {
                key: "k_bank".into(),
                package_name: "com.android.chrome".into(),
                title: "".into(),
                text: "- VND 5,556 Thẻ 4...7151 Chi tiêu siêu thị".into(),
                timestamp_ms: 1500,
                can_reply: false,
                is_ongoing: false,
                is_messaging: false,
            },
        ]);
        let frame = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 3000);
        let texts = parse_text_draw_cmds(&frame);
        assert!(texts.iter().any(|(_, s)| s == "Lan"), "missing notification title");
        assert!(texts.iter().any(|(_, s)| s.contains("Chiều nay")), "missing notification body");
        assert!(texts.iter().any(|(_, s)| s == "Trả lời"), "missing reply chip");

        // Count RoundRect ops (op == 2): expect at least 2 card boxes + 2 accent strips + 1 reply pill = 5
        let cmd_count = u32::from_le_bytes(frame[22..26].try_into().unwrap());
        let mut i = 26usize;
        let mut round_rects = 0usize;
        for _ in 0..cmd_count {
            if i >= frame.len() { break; }
            let op = frame[i];
            i += 1;
            match op {
                1 => i += 20,
                2 => { round_rects += 1; i += 32; }
                3 => i += 24,
                4 => i += 24,
                5 => {
                    let len = u16::from_le_bytes(frame[i + 22..i + 24].try_into().unwrap()) as usize;
                    i += 24 + len;
                }
                6 => {
                    let len = u16::from_le_bytes(frame[i + 13..i + 15].try_into().unwrap()) as usize;
                    i += 15 + len;
                }
                7 => i += 24,
                8 => {}
                _ => break,
            }
        }
        assert!(round_rects >= 5, "expected frosted card RoundRects, got {}", round_rects);
        assert!(engine.scene.hit_boxes.iter().any(|hb| matches!(hb.target, HitTarget::NotificationRow { .. })));
        assert!(engine.scene.hit_boxes.iter().any(|hb| matches!(hb.target, HitTarget::NotificationReply { .. })));
        assert!(engine.scene.hit_boxes.iter().any(|hb| matches!(hb.target, HitTarget::NotificationDismiss { .. })));
    }

    #[test]
    fn test_notification_tap_views_detail_and_swipe_dismisses() {
        use crate::layout::HitTarget;
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.set_locale("vi");
        engine.set_notifications(vec![
            NotificationItem {
                key: "k1".into(),
                package_name: "com.zing.zalo".into(),
                title: "Minh".into(),
                text: "Nội dung thông báo đầy đủ".into(),
                timestamp_ms: 2000,
                can_reply: true,
                is_ongoing: false,
                is_messaging: true,
            },
            NotificationItem {
                key: "k2".into(),
                package_name: "com.android.chrome".into(),
                title: "Chrome".into(),
                text: "Tải xuống hoàn tất".into(),
                timestamp_ms: 1500,
                can_reply: false,
                is_ongoing: false,
                is_messaging: false,
            },
        ]);
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 3000);
        let r1 = engine
            .scene
            .hit_boxes
            .iter()
            .find_map(|hb| match &hb.target {
                HitTarget::NotificationRow { key, .. } if key == "k1" => Some(hb.rect),
                _ => None,
            })
            .expect("k1 notification row");

        // 1. Tap opens full notification detail sheet
        let cx = r1.x + r1.w * 0.5;
        let cy = r1.y + r1.h * 0.5;
        let _ = engine.handle_touch(0, cx, cy, 4000);
        let tap_acts = engine.handle_touch(2, cx, cy, 4080);
        assert!(tap_acts.iter().any(|a| matches!(
            a,
            LauncherAction::ViewNotificationDetail { key, package_name }
            if key == "k1" && package_name == "com.zing.zalo"
        )));

        // 2. Short drag (+30dp = 90px) does NOT dismiss
        let _ = engine.handle_touch(0, cx, cy, 4200);
        let _ = engine.handle_touch(1, cx + 90.0, cy, 4250);
        let short_acts = engine.handle_touch(2, cx + 90.0, cy, 4300);
        assert!(!short_acts.iter().any(|a| matches!(a, LauncherAction::DismissNotification { .. })));
        assert_eq!(engine.notifications.len(), 2);

        // 3. Swipe LEFT (-150dp = -450px) dismisses k1 immediately
        let _ = engine.handle_touch(0, cx, cy, 4500);
        let _ = engine.handle_touch(1, cx - 450.0, cy, 4560);
        let left_acts = engine.handle_touch(2, cx - 450.0, cy, 4600);
        assert!(left_acts.iter().any(|a| matches!(a, LauncherAction::DismissNotification { key } if key == "k1")));
        assert!(left_acts.iter().any(|a| matches!(a, LauncherAction::HapticTick)));
        assert_eq!(engine.notifications.len(), 1);
        assert_eq!(engine.notifications[0].key, "k2");

        // 4. Re-render and swipe RIGHT (+150dp = +450px) dismisses k2 immediately
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_016_000_000, 4700);
        let r2 = engine
            .scene
            .hit_boxes
            .iter()
            .find_map(|hb| match &hb.target {
                HitTarget::NotificationRow { key, .. } if key == "k2" => Some(hb.rect),
                _ => None,
            })
            .expect("k2 notification row");
        let cx2 = r2.x + r2.w * 0.5;
        let cy2 = r2.y + r2.h * 0.5;
        let _ = engine.handle_touch(0, cx2, cy2, 4800);
        let _ = engine.handle_touch(1, cx2 + 450.0, cy2, 4860);
        let right_acts = engine.handle_touch(2, cx2 + 450.0, cy2, 4900);
        assert!(right_acts.iter().any(|a| matches!(a, LauncherAction::DismissNotification { key } if key == "k2")));
        assert!(engine.notifications.is_empty());
    }

    #[test]
    fn test_swipe_down_action_restricted_to_lower_half() {
        use crate::model::SwipeDownAction;
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);

        // NotificationShade mode: upper half ignored, lower half triggers
        engine.config.swipe_down_action = SwipeDownAction::NotificationShade;
        let _ = engine.handle_touch(0, 500.0, 500.0, 1100);
        let _ = engine.handle_touch(1, 500.0, 900.0, 1160);
        let upper_shade = engine.handle_touch(2, 500.0, 900.0, 1200);
        assert!(!upper_shade.iter().any(|a| matches!(a, LauncherAction::ExpandNotificationShade)));

        let _ = engine.handle_touch(0, 500.0, 1400.0, 1300);
        let _ = engine.handle_touch(1, 500.0, 1800.0, 1360);
        let lower_shade = engine.handle_touch(2, 500.0, 1800.0, 1400);
        assert!(lower_shade.iter().any(|a| matches!(a, LauncherAction::ExpandNotificationShade)));

        // SmartSearch mode: upper half ignored, lower half triggers
        engine.config.swipe_down_action = SwipeDownAction::SmartSearch;
        engine.scene.home_scroll_y = 0.0;
        let _ = engine.handle_touch(0, 500.0, 500.0, 1500);
        let _ = engine.handle_touch(1, 500.0, 900.0, 1560);
        let upper_search = engine.handle_touch(2, 500.0, 900.0, 1600);
        assert!(!upper_search.iter().any(|a| matches!(a, LauncherAction::OpenSmartSearch)));

        engine.scene.home_scroll_y = 0.0;
        let _ = engine.handle_touch(0, 500.0, 1400.0, 1700);
        let _ = engine.handle_touch(1, 500.0, 1800.0, 1760);
        let lower_search = engine.handle_touch(2, 500.0, 1800.0, 1800);
        assert!(lower_search.iter().any(|a| matches!(a, LauncherAction::OpenSmartSearch)));
    }

    #[test]
    fn tap_clock_opens_alarm_clock_app() {
        use crate::layout::HitTarget;
        use crate::model::ClockStyle;

        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.config.haptic_feedback = true;

        // Default digital clock
        engine.config.clock_style = ClockStyle::Classic;
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
        let digital_rect = engine
            .scene
            .hit_boxes
            .iter()
            .find_map(|hb| match hb.target {
                HitTarget::Clock => Some(hb.rect),
                _ => None,
            })
            .expect("digital clock hit box");
        let cx = digital_rect.x + digital_rect.w * 0.5;
        let cy = digital_rect.y + digital_rect.h * 0.5;
        let _ = engine.handle_touch(0, cx, cy, 1100);
        let digital_acts = engine.handle_touch(2, cx, cy, 1180);
        assert!(digital_acts.iter().any(|a| matches!(a, LauncherAction::OpenClockApp)));
        assert!(digital_acts.iter().any(|a| matches!(a, LauncherAction::HapticTick)));

        // Analog clock style
        engine.config.clock_style = ClockStyle::AnalogDot;
        engine.config.haptic_feedback = false;
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1200);
        let analog_rect = engine
            .scene
            .hit_boxes
            .iter()
            .find_map(|hb| match hb.target {
                HitTarget::Clock => Some(hb.rect),
                _ => None,
            })
            .expect("analog clock hit box");
        let acx = analog_rect.x + analog_rect.w * 0.5;
        let acy = analog_rect.y + analog_rect.h * 0.5;
        let _ = engine.handle_touch(0, acx, acy, 1300);
        let analog_acts = engine.handle_touch(2, acx, acy, 1380);
        assert!(analog_acts.iter().any(|a| matches!(a, LauncherAction::OpenClockApp)));
        assert!(!analog_acts.iter().any(|a| matches!(a, LauncherAction::HapticTick)));
    }

    #[test]
    fn test_smooth_mode_transition_and_notif_spring_back() {
        use crate::layout::{HitTarget, ScreenMode};

        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.config.favorites = vec!["com.zing.zalo".into()];
        engine.set_notifications(vec![NotificationItem {
            key: "k_spring".into(),
            package_name: "com.zing.zalo".into(),
            title: "Hello".into(),
            text: "Test spring back".into(),
            timestamp_ms: 1000,
            can_reply: false,
            is_ongoing: false,
            is_messaging: true,
        }]);

        // Initial settled Home frame
        let mut ns = 1_000_000_000i64;
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, ns, 1000);

        // Partial notification swipe (< threshold) should spring back across frames
        let notif_rect = engine
            .scene
            .hit_boxes
            .iter()
            .find_map(|hb| match &hb.target {
                HitTarget::NotificationRow { key, .. } if key == "k_spring" => Some(hb.rect),
                _ => None,
            })
            .expect("notification hit box");
        let nx = notif_rect.x + notif_rect.w * 0.5;
        let ny = notif_rect.y + notif_rect.h * 0.5;
        let _ = engine.handle_touch(0, nx, ny, 1100);
        let _ = engine.handle_touch(1, nx + 90.0, ny, 1140);
        let acts = engine.handle_touch(2, nx + 90.0, ny, 1160);
        assert!(acts.is_empty(), "partial swipe should not dismiss");
        assert!(engine.scene.releasing_notif_offset > 0.0);

        ns += 8_000_000;
        let mid_spring = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, ns, 1168);
        assert_eq!(mid_spring[0], 1, "animating flag must be true during spring-back");
        for _ in 0..80 {
            ns += 8_000_000;
            let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, ns, 1200);
        }
        assert!(engine.scene.releasing_notif_offset.abs() < 0.5);

        // Switch Home -> AllApps and confirm PushLayer (7) / PopLayer (8) emitted during cross-fade
        engine.scene.set_mode(ScreenMode::AllApps);
        ns += 8_000_000;
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, ns, 1300);
        ns += 16_000_000;
        let transition_frame = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, ns, 1316);
        assert_eq!(transition_frame[0], 1, "animating flag must be true during mode transition");
        assert!(transition_frame.len() > 26);

        // Decode commands to verify balanced PushLayer(7) and PopLayer(8)
        let cmd_count = u32::from_le_bytes(transition_frame[22..26].try_into().unwrap());
        let mut p = 26usize;
        let mut push_cnt = 0u32;
        let mut pop_cnt = 0u32;
        for _ in 0..cmd_count {
            let op = transition_frame[p];
            p += 1;
            match op {
                1 => p += 20,
                2 => p += 32,
                3 => p += 24,
                4 => p += 24,
                5 => {
                    p += 22;
                    let len = u16::from_le_bytes(transition_frame[p..p + 2].try_into().unwrap()) as usize;
                    p += 2 + len;
                }
                6 => {
                    p += 13;
                    let len = u16::from_le_bytes(transition_frame[p..p + 2].try_into().unwrap()) as usize;
                    p += 2 + len;
                }
                7 => {
                    push_cnt += 1;
                    p += 24;
                }
                8 => {
                    pop_cnt += 1;
                }
                other => panic!("unexpected opcode {other}"),
            }
        }
        assert!(push_cnt >= 2 && push_cnt == pop_cnt, "expected balanced PushLayer/PopLayer during cross-fade, got {push_cnt}/{pop_cnt}");

        // Settle completely
        for _ in 0..120 {
            ns += 8_000_000;
            let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, ns, 2000);
        }
        assert!((engine.scene.mode_blend - 1.0).abs() < 0.005);
    }

    #[test]
    fn test_analog_clock_renders_12_numbers() {
        use crate::model::ClockStyle;

        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.config.clock_style = ClockStyle::AnalogDot;
        let frame = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
        let cmd_count = u32::from_le_bytes(frame[22..26].try_into().unwrap());
        let mut p = 26usize;
        let mut texts = Vec::new();
        for _ in 0..cmd_count {
            let op = frame[p];
            p += 1;
            match op {
                1 => p += 20,
                2 => p += 32,
                3 => p += 24,
                4 => p += 24,
                5 => {
                    p += 22;
                    let len = u16::from_le_bytes(frame[p..p + 2].try_into().unwrap()) as usize;
                    p += 2;
                    let s = std::str::from_utf8(&frame[p..p + len]).unwrap().to_string();
                    p += len;
                    texts.push(s);
                }
                6 => {
                    p += 13;
                    let len = u16::from_le_bytes(frame[p..p + 2].try_into().unwrap()) as usize;
                    p += 2 + len;
                }
                7 => p += 24,
                8 => {}
                other => panic!("unexpected opcode {other}"),
            }
        }
        for n in 1..=12u32 {
            let s = n.to_string();
            assert!(texts.contains(&s), "expected analog clock dial to render number '{s}'");
        }
    }

    #[test]
    fn test_swipe_up_action_options() {
        use crate::layout::ScreenMode;
        use crate::model::SwipeUpAction;

        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        let _ = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);

        let cases = [
            SwipeUpAction::SmartSearch,
            SwipeUpAction::NotificationShade,
            SwipeUpAction::Settings,
            SwipeUpAction::QuickLock,
            SwipeUpAction::None,
        ];
        for action in cases {
            engine.scene.set_mode(ScreenMode::Home);
            engine.scene.home_scroll_y = engine.scene.home_max_scroll;
            engine.config.swipe_up_search = true;
            engine.config.swipe_up_action = action;
            let _ = engine.handle_touch(0, 500.0, 1600.0, 1100);
            let _ = engine.handle_touch(1, 500.0, 1100.0, 1160);
            let out = engine.handle_touch(2, 500.0, 1100.0, 1200);
            match action {
                SwipeUpAction::SmartSearch => assert!(out.iter().any(|a| matches!(a, LauncherAction::OpenSmartSearch))),
                SwipeUpAction::NotificationShade => assert!(out.iter().any(|a| matches!(a, LauncherAction::ExpandNotificationShade))),
                SwipeUpAction::Settings => assert!(out.iter().any(|a| matches!(a, LauncherAction::OpenSettings))),
                SwipeUpAction::QuickLock => assert!(out.iter().any(|a| matches!(a, LauncherAction::QuickLockScreen))),
                SwipeUpAction::None => assert!(out.is_empty()),
                SwipeUpAction::AllApps => unreachable!(),
            }
        }

        // AllApps switches ScreenMode
        engine.scene.set_mode(ScreenMode::Home);
        engine.scene.home_scroll_y = engine.scene.home_max_scroll;
        engine.config.swipe_up_action = SwipeUpAction::AllApps;
        let _ = engine.handle_touch(0, 500.0, 1600.0, 1300);
        let _ = engine.handle_touch(1, 500.0, 1100.0, 1360);
        let _ = engine.handle_touch(2, 500.0, 1100.0, 1400);
        assert_eq!(engine.scene.mode, ScreenMode::AllApps);

        // Legacy backwards compatibility: swipe_up_search=false + default SmartSearch -> None
        engine.scene.set_mode(ScreenMode::Home);
        engine.scene.home_scroll_y = engine.scene.home_max_scroll;
        engine.config.swipe_up_action = SwipeUpAction::SmartSearch;
        engine.config.swipe_up_search = false;
        let _ = engine.handle_touch(0, 500.0, 1600.0, 1500);
        let _ = engine.handle_touch(1, 500.0, 1100.0, 1560);
        let legacy_out = engine.handle_touch(2, 500.0, 1100.0, 1600);
        assert!(legacy_out.is_empty());
    }

    #[test]
    fn test_original_icon_apps_roundtrip_and_legacy_default() {
        let mut engine = LauncherEngine::new();
        // Legacy JSON without original_icon_apps must default to empty set
        engine.load_config_json(r#"{"favorites":["com.android.chrome"]}"#).expect("legacy config parses");
        assert!(engine.config.original_icon_apps.is_empty());

        // Roundtrip through export/load config JSON and create/restore backup JSON
        let updated = r#"{"favorites":["com.android.chrome"],"original_icon_apps":["com.example.game","com.zing.zalo"]}"#;
        engine.load_config_json(updated).expect("updated config parses");
        assert!(engine.config.original_icon_apps.contains("com.example.game"));
        assert!(engine.config.original_icon_apps.contains("com.zing.zalo"));

        let cfg_json = engine.export_config_json().expect("export config");
        assert!(cfg_json.contains("com.example.game"));

        let backup_json = engine.create_backup(1_700_000_000_000).expect("create backup");
        let mut engine2 = LauncherEngine::new();
        engine2.restore_backup(&backup_json).expect("restore backup");
        assert_eq!(engine2.config.original_icon_apps.len(), 2);
        assert!(engine2.config.original_icon_apps.contains("com.example.game"));
        assert!(engine2.config.original_icon_apps.contains("com.zing.zalo"));
    }

    #[test]
    fn test_dialog_transparency_default_and_inline_notif_alpha() {
        use crate::model::ThemeConfig;

        let legacy: ThemeConfig = serde_json::from_str(r#"{"dark_mode":true}"#).expect("legacy theme parses");
        assert!((legacy.dialog_transparency - 0.18).abs() < 1e-4);

        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        engine.set_locale("vi");
        engine.config.theme.dialog_transparency = 0.60; // expected fill alpha ~0.40 (0x66)
        engine.set_notifications(vec![NotificationItem {
            key: "k_tr".into(),
            package_name: "com.zing.zalo".into(),
            title: "Lan".into(),
            text: "Xin chào".into(),
            timestamp_ms: 2000,
            can_reply: false,
            is_ongoing: false,
            is_messaging: true,
        }]);
        let frame = engine.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 3000);
        // Inspect RoundRect ops (op == 2: x,y,w,h,r = 20B, fill ARGB = 4B, stroke ARGB = 4B, stroke_w = 4B)
        let cmd_count = u32::from_le_bytes(frame[22..26].try_into().unwrap());
        let mut i = 26usize;
        let mut found_translucent_card = false;
        for _ in 0..cmd_count {
            if i >= frame.len() { break; }
            let op = frame[i];
            i += 1;
            match op {
                1 => i += 20,
                2 => {
                    let w = f32::from_le_bytes(frame[i + 8..i + 12].try_into().unwrap());
                    let fill = u32::from_le_bytes(frame[i + 20..i + 24].try_into().unwrap());
                    let alpha = (fill >> 24) & 0xFF;
                    if w > 700.0 && (alpha as i32 - 0x66).abs() <= 2 {
                        found_translucent_card = true;
                    }
                    i += 32;
                }
                3 | 4 | 7 => i += 24,
                5 => {
                    let len = u16::from_le_bytes(frame[i + 22..i + 24].try_into().unwrap()) as usize;
                    i += 24 + len;
                }
                6 => {
                    let len = u16::from_le_bytes(frame[i + 13..i + 15].try_into().unwrap()) as usize;
                    i += 15 + len;
                }
                8 => {}
                _ => break,
            }
        }
        assert!(found_translucent_card, "expected inline notification card fill alpha near 0x66 (40% opaque)");
    }

    #[test]
    fn test_liquid_glass_default_and_roundtrip() {
        use crate::model::ThemeConfig;

        let legacy: ThemeConfig = serde_json::from_str(r#"{"dark_mode":true}"#).expect("legacy theme parses");
        assert!(legacy.liquid_glass, "liquid_glass must default to true");

        let mut engine = LauncherEngine::new();
        assert!(engine.config.theme.liquid_glass);
        engine.load_config_json(r#"{"theme":{"liquid_glass":false}}"#).expect("disable liquid_glass");
        assert!(!engine.config.theme.liquid_glass);
        let exported = engine.export_config_json().expect("export config");
        assert!(exported.contains("\"liquid_glass\"") && exported.contains("false"));

        let backup = engine.create_backup(1_700_000_000_000).expect("backup");
        let mut engine2 = LauncherEngine::new();
        engine2.restore_backup(&backup).expect("restore");
        assert!(!engine2.config.theme.liquid_glass);
    }

    #[test]
    fn test_clock_scale_affects_digital_and_analog_sizes() {
        use crate::layout::HitTarget;
        use crate::model::{ClockStyle, LauncherConfig};

        let legacy: LauncherConfig = serde_json::from_str(r#"{"favorites":[]}"#).expect("legacy config parses");
        assert!((legacy.clock_scale - 1.0).abs() < 1e-4);

        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        let get_clock_rect = |eng: &mut LauncherEngine| {
            let _ = eng.render_frame(1080.0, 2436.0, 3.0, 96.0, 96.0, 1_000_000_000, 1000);
            eng.scene.hit_boxes.iter().find_map(|hb| match hb.target {
                HitTarget::Clock => Some(hb.rect),
                _ => None,
            }).expect("clock hit box")
        };

        engine.config.clock_style = ClockStyle::Classic;
        engine.config.clock_scale = 1.0;
        let d_base = get_clock_rect(&mut engine);
        engine.config.clock_scale = 1.5;
        let d_big = get_clock_rect(&mut engine);
        assert!(d_big.h > d_base.h * 1.35, "expected bigger digital clock hit height: {} vs {}", d_big.h, d_base.h);

        engine.config.clock_style = ClockStyle::AnalogDot;
        engine.config.clock_scale = 1.0;
        let a_base = get_clock_rect(&mut engine);
        engine.config.clock_scale = 1.5;
        let a_big = get_clock_rect(&mut engine);
        assert!(a_big.w > a_base.w * 1.35 && a_big.h > a_base.h * 1.35, "expected bigger analog clock: {:?} vs {:?}", a_big, a_base);
    }

    #[test]
    fn test_removed_favorites_do_not_reseed_on_app_reload() {
        let mut engine = LauncherEngine::new();
        engine.set_apps(sample_apps());
        let seeded = engine.config.favorites.clone();
        assert!(!seeded.is_empty());

        for key in &seeded {
            engine.toggle_favorite(key);
        }
        assert!(engine.config.favorites.is_empty());

        engine.set_apps(sample_apps());
        assert!(engine.config.favorites.is_empty(), "defaults must not come back after the user cleared favorites");
    }
}
