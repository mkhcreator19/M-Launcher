use serde::{Deserialize, Deserializer, Serialize};
use std::collections::{HashMap, HashSet};

fn de_argb_u32<'de, D>(deserializer: D) -> Result<u32, D::Error>
where
    D: Deserializer<'de>,
{
    #[derive(Deserialize)]
    #[serde(untagged)]
    enum IntOrUint {
        U(u64),
        I(i64),
    }
    match IntOrUint::deserialize(deserializer)? {
        IntOrUint::U(v) => Ok(v as u32),
        IntOrUint::I(v) => Ok(v as u32),
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum LocaleLang {
    En,
    Vi,
}

impl Default for LocaleLang {
    fn default() -> Self {
        LocaleLang::En
    }
}

impl LocaleLang {
    pub fn from_code(code: &str) -> Self {
        let lower = code.trim().to_lowercase();
        if lower.starts_with("vi") {
            LocaleLang::Vi
        } else {
            LocaleLang::En
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct AppInfo {
    pub package_name: String,
    pub activity_name: String,
    pub label: String,
    #[serde(default)]
    pub custom_label: Option<String>,
    #[serde(default)]
    pub is_music_app: bool,
    #[serde(default, deserialize_with = "de_argb_u32")]
    pub dominant_color: u32, // ARGB
    #[serde(default)]
    pub install_time_ms: i64,
}

impl AppInfo {
    pub fn display_name(&self) -> &str {
        self.custom_label
            .as_deref()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or(&self.label)
    }

    pub fn key(&self) -> String {
        if self.activity_name.is_empty() {
            self.package_name.clone()
        } else {
            format!("{}/{}", self.package_name, self.activity_name)
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct ShortcutItem {
    pub id: String,
    pub package_name: String,
    pub label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct ContactItem {
    pub id: String,
    pub name: String,
    pub phone: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct NotificationItem {
    pub key: String,
    pub package_name: String,
    pub title: String,
    pub text: String,
    pub timestamp_ms: i64,
    #[serde(default)]
    pub can_reply: bool,
    #[serde(default)]
    pub is_ongoing: bool,
    #[serde(default)]
    pub is_messaging: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct CalendarEvent {
    pub id: i64,
    pub title: String,
    pub start_ms: i64,
    pub end_ms: i64,
    #[serde(default)]
    pub all_day: bool,
    #[serde(default)]
    pub location: String,
    #[serde(default, deserialize_with = "de_argb_u32")]
    pub color: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct WeatherDay {
    pub day_label: String,
    pub temp_max_c: f32,
    pub temp_min_c: f32,
    pub weather_code: i32,
    pub condition: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct WeatherData {
    pub location_name: String,
    pub temp_c: f32,
    pub feels_like_c: f32,
    pub weather_code: i32,
    pub condition: String,
    pub humidity: i32,
    pub wind_kph: f32,
    pub updated_ms: i64,
    #[serde(default)]
    pub daily: Vec<WeatherDay>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Default)]
pub struct MediaState {
    pub active: bool,
    pub playing: bool,
    pub package_name: String,
    pub title: String,
    pub artist: String,
    pub position_ms: i64,
    pub duration_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct UsageBreakerRule {
    pub package_name: String,
    pub daily_limit_minutes: u32,
    pub enabled: bool,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum ClockStyle {
    Classic,
    MinimalLight,
    BoldModern,
    AnalogDot,
    Hidden,
}

impl Default for ClockStyle {
    fn default() -> Self {
        ClockStyle::Classic
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum ThemePreset {
    MLauncherPure,
    PitchBlackOled,
    NordFrost,
    SakuraPastel,
    ForestCalm,
    AmberSunset,
    AutoWallpaper,
}

impl Default for ThemePreset {
    fn default() -> Self {
        ThemePreset::AutoWallpaper
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum SearchEngine {
    Google,
    DuckDuckGo,
    Bing,
    Brave,
    Perplexity,
    Kagi,
    Startpage,
}

impl Default for SearchEngine {
    fn default() -> Self {
        SearchEngine::Google
    }
}

impl SearchEngine {
    pub fn name(&self) -> &'static str {
        match self {
            SearchEngine::Google => "Google",
            SearchEngine::DuckDuckGo => "DuckDuckGo",
            SearchEngine::Bing => "Bing",
            SearchEngine::Brave => "Brave Search",
            SearchEngine::Perplexity => "Perplexity",
            SearchEngine::Kagi => "Kagi",
            SearchEngine::Startpage => "Startpage",
        }
    }

    pub fn search_url(&self, query: &str) -> String {
        let encoded = url_encode(query);
        match self {
            SearchEngine::Google => format!("https://www.google.com/search?q={}", encoded),
            SearchEngine::DuckDuckGo => format!("https://duckduckgo.com/?q={}", encoded),
            SearchEngine::Bing => format!("https://www.bing.com/search?q={}", encoded),
            SearchEngine::Brave => format!("https://search.brave.com/search?q={}", encoded),
            SearchEngine::Perplexity => format!("https://www.perplexity.ai/search?q={}", encoded),
            SearchEngine::Kagi => format!("https://kagi.com/search?q={}", encoded),
            SearchEngine::Startpage => format!("https://www.startpage.com/do/search?q={}", encoded),
        }
    }
}

pub fn url_encode(input: &str) -> String {
    let mut out = String::with_capacity(input.len() * 2);
    for b in input.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char);
            }
            b' ' => out.push('+'),
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub enum ActionButtonMode {
    SmartSearch,
    VoiceSearch,
    LaunchApp(String),
    CalendarAgenda,
    NotificationSummary,
    Hidden,
}

impl Default for ActionButtonMode {
    fn default() -> Self {
        ActionButtonMode::SmartSearch
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum SwipeDownAction {
    NotificationShade,
    SmartSearch,
    None,
}

impl Default for SwipeDownAction {
    fn default() -> Self {
        SwipeDownAction::NotificationShade
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum SwipeUpAction {
    SmartSearch,
    AllApps,
    NotificationShade,
    Settings,
    QuickLock,
    None,
}

impl Default for SwipeUpAction {
    fn default() -> Self {
        SwipeUpAction::SmartSearch
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum IconShape {
    Circle,
    Square,
    RoundedSquare,
    Squircle,
    Teardrop,
    Hexagon,
    #[serde(other)]
    System,
}

impl Default for IconShape {
    fn default() -> Self {
        IconShape::System
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct ThemeConfig {
    #[serde(default)]
    pub preset: ThemePreset,
    #[serde(default)]
    pub dark_mode: bool,
    #[serde(default)]
    pub pitch_black: bool,
    #[serde(default = "default_true")]
    pub auto_text_color: bool,
    #[serde(default = "default_dim")]
    pub wallpaper_dim_alpha: f32, // 0.0..=0.85
    #[serde(default = "default_dialog_transparency")]
    pub dialog_transparency: f32, // 0.0..=0.75
    #[serde(default = "default_true")]
    pub liquid_glass: bool,
    #[serde(default = "default_accent", deserialize_with = "de_argb_u32")]
    pub custom_accent: u32, // ARGB
    #[serde(default, deserialize_with = "de_argb_u32")]
    pub app_name_color: u32, // ARGB, 0 = Auto (follow theme)
    #[serde(default, deserialize_with = "de_argb_u32")]
    pub icon_color: u32, // ARGB, 0 = Original icon colors
    #[serde(default = "default_one")]
    pub icon_scale: f32, // 0.75..=1.35
    #[serde(default = "default_one")]
    pub font_scale: f32, // 0.8..=1.2
    #[serde(default)]
    pub icon_shape: IconShape,
    #[serde(default)]
    pub icon_pack_package: Option<String>,
}

fn default_true() -> bool {
    true
}
fn default_dim() -> f32 {
    0.36
}
fn default_dialog_transparency() -> f32 {
    0.18
}
fn default_accent() -> u32 {
    0xFF64B5F6
}
fn default_one() -> f32 {
    1.0
}
fn default_widget_top() -> f32 {
    44.0
}
fn default_max_refresh_rate() -> u32 {
    144
}

impl Default for ThemeConfig {
    fn default() -> Self {
        Self {
            preset: ThemePreset::AutoWallpaper,
            dark_mode: true,
            pitch_black: false,
            auto_text_color: true,
            wallpaper_dim_alpha: 0.36,
            dialog_transparency: 0.18,
            liquid_glass: true,
            custom_accent: 0xFF64B5F6,
            app_name_color: 0,
            icon_color: 0,
            icon_scale: 1.0,
            font_scale: 1.0,
            icon_shape: IconShape::System,
            icon_pack_package: None,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct LauncherConfig {
    #[serde(default)]
    pub favorites: Vec<String>, // package_name
    #[serde(default)]
    pub favorites_initialized: bool,
    #[serde(default)]
    pub hidden_apps: HashSet<String>,
    #[serde(default)]
    pub renamed_apps: HashMap<String, String>,
    #[serde(default)]
    pub original_icon_apps: HashSet<String>,
    #[serde(default)]
    pub music_apps: HashSet<String>,
    #[serde(default)]
    pub summary_batched_apps: HashSet<String>,
    #[serde(default)]
    pub usage_breaker_rules: Vec<UsageBreakerRule>,

    // Home Widget settings
    #[serde(default)]
    pub clock_style: ClockStyle,
    #[serde(default = "default_one")]
    pub clock_scale: f32, // 0.60..=1.80
    #[serde(default = "default_true")]
    pub use_24h_clock: bool,
    #[serde(default = "default_true")]
    pub show_date: bool,
    #[serde(default = "default_true")]
    pub show_battery: bool,
    #[serde(default = "default_true")]
    pub show_weather: bool,
    #[serde(default)]
    pub weather_fahrenheit: bool,
    #[serde(default)]
    pub weather_location_name: String,
    #[serde(default)]
    pub weather_lat: Option<f64>,
    #[serde(default)]
    pub weather_lon: Option<f64>,
    #[serde(default = "default_true")]
    pub show_calendar_preview: bool,
    #[serde(default = "default_true")]
    pub show_media_player: bool,
    #[serde(default = "default_widget_top")]
    pub home_widget_top_dp: f32,

    // Navigation & List settings
    #[serde(default)]
    pub hide_favorites_labels: bool,
    #[serde(default)]
    pub hide_alphabet_on_home: bool,
    #[serde(default)]
    pub left_handed_alphabet: bool,
    #[serde(default = "default_true")]
    pub smart_sort_by_usage: bool,
    #[serde(default = "default_true")]
    pub suggest_often_used: bool,
    #[serde(default)]
    pub auto_suggest_music_on_audio: bool,
    #[serde(default = "default_true")]
    pub inline_notifications_enabled: bool,
    #[serde(default = "default_true")]
    pub notification_summary_enabled: bool,
    #[serde(default = "default_true")]
    pub haptic_feedback: bool,
    #[serde(default)]
    pub hide_status_bar: bool,
    #[serde(default)]
    pub allow_rotation: bool,
    #[serde(default)]
    pub two_column_large_screen: bool,
    #[serde(default = "default_max_refresh_rate")]
    pub max_refresh_rate_hz: u32, // 0 = System Auto, 60 / 90 / 120 / 144 Hz

    // Gestures & Search
    #[serde(default = "default_true")]
    pub double_tap_quick_lock: bool,
    #[serde(default = "default_true")]
    pub swipe_up_search: bool,
    #[serde(default)]
    pub swipe_up_action: SwipeUpAction,
    #[serde(default)]
    pub swipe_down_action: SwipeDownAction,
    #[serde(default)]
    pub action_button: ActionButtonMode,
    #[serde(default)]
    pub search_engine: SearchEngine,

    #[serde(default)]
    pub theme: ThemeConfig,
}

impl Default for LauncherConfig {
    fn default() -> Self {
        Self {
            favorites: Vec::new(),
            favorites_initialized: false,
            hidden_apps: HashSet::new(),
            renamed_apps: HashMap::new(),
            original_icon_apps: HashSet::new(),
            music_apps: HashSet::new(),
            summary_batched_apps: HashSet::new(),
            usage_breaker_rules: Vec::new(),
            clock_style: ClockStyle::Classic,
            clock_scale: 1.0,
            use_24h_clock: true,
            show_date: true,
            show_battery: true,
            show_weather: true,
            weather_fahrenheit: false,
            weather_location_name: String::new(),
            weather_lat: None,
            weather_lon: None,
            show_calendar_preview: true,
            show_media_player: true,
            home_widget_top_dp: 44.0,
            hide_favorites_labels: false,
            hide_alphabet_on_home: false,
            left_handed_alphabet: false,
            smart_sort_by_usage: true,
            suggest_often_used: true,
            auto_suggest_music_on_audio: true,
            inline_notifications_enabled: true,
            notification_summary_enabled: true,
            haptic_feedback: true,
            hide_status_bar: false,
            allow_rotation: false,
            two_column_large_screen: false,
            max_refresh_rate_hz: 144,
            double_tap_quick_lock: true,
            swipe_up_search: true,
            swipe_up_action: SwipeUpAction::SmartSearch,
            swipe_down_action: SwipeDownAction::NotificationShade,
            action_button: ActionButtonMode::SmartSearch,
            search_engine: SearchEngine::Google,
            theme: ThemeConfig::default(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct BackupBundle {
    pub version: u32,
    pub exported_at_ms: i64,
    pub config: LauncherConfig,
    pub launch_counts: HashMap<String, u32>,
}

/// Actions emitted by the Rust engine for the thin Android shell to execute.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(tag = "type")]
pub enum LauncherAction {
    None,
    LaunchApp { package_name: String, activity_name: String },
    ShowUsageBreakerPrompt {
        package_name: String,
        app_label: String,
        used_minutes: u32,
        limit_minutes: u32,
        launches_today: u32,
    },
    OpenPopupForApp { package_name: String },
    OpenSmartSearch,
    OpenVoiceSearch,
    OpenSettings,
    OpenCalendarAgenda,
    OpenWeatherForecast,
    OpenNotificationSummary,
    OpenClockApp,
    ExpandNotificationShade,
    QuickLockScreen,
    HapticTick,
    MediaControl { command: String }, // "prev" | "play_pause" | "next" | "open"
    OpenNotification { key: String },
    ViewNotificationDetail { key: String, package_name: String },
    DismissNotification { key: String },
    ReplyNotification { key: String },
    ConfigChanged,
}
