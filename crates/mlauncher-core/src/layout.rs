use crate::model::{
    ActionButtonMode, AppInfo, CalendarEvent, ClockStyle, LauncherAction, LauncherConfig,
    LocaleLang, MediaState, SwipeDownAction, SwipeUpAction, WeatherData,
};
use crate::notifications::{AppNotificationPreview, NotificationDigest};
use crate::theme::{with_alpha, ResolvedPalette};
use crate::wave::{AppListEntry, AppListSection, WaveAlphabetEngine, SPECIAL_FAVORITES, SPECIAL_SEARCH};
use std::collections::HashMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ScreenMode {
    Home,
    AllApps,
}

#[derive(Debug, Clone, Copy)]
pub struct Rect {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
}

impl Rect {
    pub fn contains(&self, px: f32, py: f32) -> bool {
        px >= self.x && px <= self.x + self.w && py >= self.y && py <= self.y + self.h
    }
}

#[derive(Debug, Clone)]
pub enum HitTarget {
    Clock,
    DateAgenda,
    Weather,
    MediaPrev,
    MediaPlayPause,
    MediaNext,
    MediaOpen,
    AppRow {
        package_name: String,
        activity_name: String,
        row_key: String,
    },
    NotificationRow {
        key: String,
        package_name: String,
    },
    NotificationReply {
        key: String,
    },
    NotificationDismiss {
        key: String,
    },
    NotificationSummary,
    ActionButton,
    OpenSettingsRow,
}

#[derive(Debug, Clone)]
pub struct HitBox {
    pub rect: Rect,
    pub target: HitTarget,
}

#[derive(Debug, Clone)]
pub struct TimeInfo {
    pub hour_24: u32,
    pub minute: u32,
    pub second: u32,
    pub date_label: String,
    pub battery_pct: i32,
    pub is_charging: bool,
}

impl Default for TimeInfo {
    fn default() -> Self {
        Self {
            hour_24: 12,
            minute: 0,
            second: 0,
            date_label: "Wed, Dec 30".into(),
            battery_pct: 100,
            is_charging: false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum GestureKind {
    None,
    WaveScrub,
    VerticalScroll,
    RowSwipeRight,
    NotificationSwipe,
}

pub struct SceneState {
    pub mode: ScreenMode,
    pub home_scroll_y: f32,
    pub home_max_scroll: f32,
    pub apps_scroll_y: f32,
    pub apps_max_scroll: f32,
    pub scroll_velocity: f32,
    pub mode_blend: f32, // 0.0 = Home, 1.0 = AllApps
    mode_blend_vel: f32,
    apps_target_scroll_y: Option<f32>,
    pub wave: WaveAlphabetEngine,

    // Cached letter -> Y scroll positions inside AllApps
    pub section_y_offsets: HashMap<char, f32>,
    pending_jump_letter: Option<char>,
    // Interactive hit boxes from latest frame
    pub hit_boxes: Vec<HitBox>,

    // Touch tracking
    gesture: GestureKind,
    touch_down_x: f32,
    touch_down_y: f32,
    last_touch_x: f32,
    last_touch_y: f32,
    last_touch_ms: i64,
    down_time_ms: i64,
    last_tap_ms: i64,
    last_tap_x: f32,
    last_tap_y: f32,
    swipe_row_key: Option<String>,
    pub swipe_row_offset_px: f32,
    releasing_row_key: Option<String>,
    releasing_row_offset: f32,
    releasing_row_vel: f32,
    swipe_notif_key: Option<String>,
    pub swipe_notif_offset_px: f32,
    releasing_notif_key: Option<String>,
    pub releasing_notif_offset: f32,
    releasing_notif_vel: f32,
    pressed_rect: Option<Rect>,
    pressed_is_action_btn: bool,
    press_alpha: f32,
    press_active: bool,
    action_btn_scale: f32,
    action_btn_vel: f32,
    last_frame_ns: i64,

    // Screen metrics
    pub width: f32,
    pub height: f32,
    pub density: f32,
    pub inset_top: f32,
    pub inset_bottom: f32,
}

impl Default for SceneState {
    fn default() -> Self {
        Self {
            mode: ScreenMode::Home,
            home_scroll_y: 0.0,
            home_max_scroll: 0.0,
            apps_scroll_y: 0.0,
            apps_max_scroll: 0.0,
            scroll_velocity: 0.0,
            mode_blend: 0.0,
            mode_blend_vel: 0.0,
            apps_target_scroll_y: None,
            wave: WaveAlphabetEngine::new(),
            section_y_offsets: HashMap::new(),
            pending_jump_letter: None,
            hit_boxes: Vec::new(),
            gesture: GestureKind::None,
            touch_down_x: 0.0,
            touch_down_y: 0.0,
            last_touch_x: 0.0,
            last_touch_y: 0.0,
            last_touch_ms: 0,
            down_time_ms: 0,
            last_tap_ms: 0,
            last_tap_x: 0.0,
            last_tap_y: 0.0,
            swipe_row_key: None,
            swipe_row_offset_px: 0.0,
            releasing_row_key: None,
            releasing_row_offset: 0.0,
            releasing_row_vel: 0.0,
            swipe_notif_key: None,
            swipe_notif_offset_px: 0.0,
            releasing_notif_key: None,
            releasing_notif_offset: 0.0,
            releasing_notif_vel: 0.0,
            pressed_rect: None,
            pressed_is_action_btn: false,
            press_alpha: 0.0,
            press_active: false,
            action_btn_scale: 1.0,
            action_btn_vel: 0.0,
            last_frame_ns: 0,
            width: 1080.0,
            height: 2400.0,
            density: 3.0,
            inset_top: 96.0,
            inset_bottom: 96.0,
        }
    }
}

impl SceneState {
    pub fn set_mode(&mut self, mode: ScreenMode) {
        self.mode = mode;
        self.scroll_velocity = 0.0;
        self.apps_target_scroll_y = None;
        if mode == ScreenMode::Home {
            self.home_scroll_y = 0.0;
        }
    }

    pub fn jump_to_letter(&mut self, letter: char) {
        if letter == SPECIAL_FAVORITES {
            self.pending_jump_letter = None;
            self.apps_target_scroll_y = None;
            self.set_mode(ScreenMode::Home);
            return;
        }
        if letter == SPECIAL_SEARCH {
            return;
        }
        self.mode = ScreenMode::AllApps;
        self.scroll_velocity = 0.0;
        if let Some(&y) = self.section_y_offsets.get(&letter) {
            let target = y.clamp(0.0, self.apps_max_scroll);
            if self.mode_blend > 0.25 {
                self.apps_target_scroll_y = Some(target);
            } else {
                self.apps_scroll_y = target;
                self.apps_target_scroll_y = None;
            }
            self.pending_jump_letter = None;
        } else {
            self.pending_jump_letter = Some(letter);
        }
    }

    pub fn on_touch_down(&mut self, x: f32, y: f32, now_ms: i64, cfg: &LauncherConfig) -> Vec<LauncherAction> {
        let mut actions = Vec::new();
        self.touch_down_x = x;
        self.touch_down_y = y;
        self.last_touch_x = x;
        self.last_touch_y = y;
        self.down_time_ms = now_ms;
        self.last_touch_ms = now_ms;
        self.scroll_velocity = 0.0;
        self.apps_target_scroll_y = None;
        self.swipe_row_key = None;
        self.swipe_row_offset_px = 0.0;
        self.swipe_notif_key = None;
        self.swipe_notif_offset_px = 0.0;
        self.press_active = false;
        self.pressed_is_action_btn = false;

        let dp = self.density.max(1.0);
        // Check Wave Alphabet zone first
        if self.wave.is_in_hit_zone(x, y, dp) {
            // Check double-tap on alphabet for Quick Lock
            let dt_tap = now_ms - self.last_tap_ms;
            let dist_tap = (x - self.last_tap_x).hypot(y - self.last_tap_y);
            if cfg.double_tap_quick_lock && dt_tap > 30 && dt_tap < 320 && dist_tap < 48.0 * dp {
                self.last_tap_ms = 0;
                self.gesture = GestureKind::None;
                actions.push(LauncherAction::QuickLockScreen);
                return actions;
            }
            self.gesture = GestureKind::WaveScrub;
            if let Some(ch) = self.wave.on_touch(y) {
                self.jump_to_letter(ch);
                if cfg.haptic_feedback {
                    actions.push(LauncherAction::HapticTick);
                }
            }
            return actions;
        }

        // Track potential swipe-right app row, horizontal-swipe notification card, and tactile press highlight
        for hb in self.hit_boxes.iter().rev() {
            if hb.rect.contains(x, y) {
                self.pressed_rect = Some(hb.rect);
                self.press_active = true;
                self.pressed_is_action_btn = matches!(hb.target, HitTarget::ActionButton);
                match &hb.target {
                    HitTarget::AppRow { row_key, .. } => {
                        if self.releasing_row_key.as_deref() == Some(row_key.as_str()) {
                            self.swipe_row_offset_px = self.releasing_row_offset;
                            self.releasing_row_key = None;
                            self.releasing_row_offset = 0.0;
                            self.releasing_row_vel = 0.0;
                        }
                        self.swipe_row_key = Some(row_key.clone());
                        break;
                    }
                    HitTarget::NotificationRow { key, .. }
                    | HitTarget::NotificationReply { key }
                    | HitTarget::NotificationDismiss { key } => {
                        if self.releasing_notif_key.as_deref() == Some(key.as_str()) {
                            self.swipe_notif_offset_px = self.releasing_notif_offset;
                            self.releasing_notif_key = None;
                            self.releasing_notif_offset = 0.0;
                            self.releasing_notif_vel = 0.0;
                        }
                        self.swipe_notif_key = Some(key.clone());
                        break;
                    }
                    _ => break,
                }
            }
        }
        self.gesture = GestureKind::None;
        actions
    }

    pub fn on_touch_move(&mut self, x: f32, y: f32, now_ms: i64, cfg: &LauncherConfig) -> Vec<LauncherAction> {
        let mut actions = Vec::new();
        let dp = self.density.max(1.0);
        let dx_total = x - self.touch_down_x;
        let dy_total = y - self.touch_down_y;
        let dy = y - self.last_touch_y;
        let dt_ms = (now_ms - self.last_touch_ms).max(1) as f32;

        if self.gesture == GestureKind::WaveScrub {
            if let Some(ch) = self.wave.on_touch(y) {
                self.jump_to_letter(ch);
                if cfg.haptic_feedback {
                    actions.push(LauncherAction::HapticTick);
                }
            }
            self.last_touch_x = x;
            self.last_touch_y = y;
            self.last_touch_ms = now_ms;
            return actions;
        }

        if self.gesture == GestureKind::None {
            let slop = 10.0 * dp;
            if self.swipe_notif_key.is_some() && dx_total.abs() > slop && dx_total.abs() > dy_total.abs() * 1.15 {
                self.gesture = GestureKind::NotificationSwipe;
                self.press_active = false;
                self.pressed_is_action_btn = false;
            } else if dx_total > slop && dx_total.abs() > dy_total.abs() * 1.25 && self.swipe_row_key.is_some() {
                self.gesture = GestureKind::RowSwipeRight;
                self.press_active = false;
                self.pressed_is_action_btn = false;
            } else if dy_total.abs() > slop {
                self.gesture = GestureKind::VerticalScroll;
                self.press_active = false;
                self.pressed_is_action_btn = false;
                self.swipe_row_key = None;
                self.swipe_row_offset_px = 0.0;
                self.swipe_notif_key = None;
                self.swipe_notif_offset_px = 0.0;
            }
        }

        match self.gesture {
            GestureKind::NotificationSwipe => {
                self.swipe_notif_offset_px = dx_total.clamp(-self.width * 0.85, self.width * 0.85);
            }
            GestureKind::RowSwipeRight => {
                self.swipe_row_offset_px = (dx_total.max(0.0)).min(92.0 * dp);
            }
            GestureKind::VerticalScroll => {
                let vel = (-dy / dt_ms) * 1000.0;
                self.scroll_velocity = self.scroll_velocity * 0.4 + vel * 0.6;
                match self.mode {
                    ScreenMode::Home => {
                        let resisting = (self.home_scroll_y <= 0.0 && dy > 0.0)
                            || (self.home_scroll_y >= self.home_max_scroll && dy < 0.0);
                        let step = if resisting { dy * 0.35 } else { dy };
                        self.home_scroll_y = (self.home_scroll_y - step).clamp(-96.0 * dp, self.home_max_scroll + 96.0 * dp);
                    }
                    ScreenMode::AllApps => {
                        let resisting = (self.apps_scroll_y <= 0.0 && dy > 0.0)
                            || (self.apps_scroll_y >= self.apps_max_scroll && dy < 0.0);
                        let step = if resisting { dy * 0.35 } else { dy };
                        self.apps_scroll_y = (self.apps_scroll_y - step).clamp(-96.0 * dp, self.apps_max_scroll + 96.0 * dp);
                    }
                }
            }
            _ => {}
        }

        self.last_touch_x = x;
        self.last_touch_y = y;
        self.last_touch_ms = now_ms;
        actions
    }

    pub fn on_touch_up(&mut self, x: f32, y: f32, now_ms: i64, cfg: &LauncherConfig) -> Vec<LauncherAction> {
        let mut actions = Vec::new();
        let dp = self.density.max(1.0);
        let dy_total = y - self.touch_down_y;
        let held_ms = now_ms - self.down_time_ms;

        self.press_active = false;
        self.pressed_is_action_btn = false;

        match self.gesture {
            GestureKind::WaveScrub => {
                self.wave.on_release();
                // Record tap time for quick double-tap lock on alphabet
                if held_ms < 220 && dy_total.abs() < 16.0 * dp {
                    self.last_tap_ms = now_ms;
                    self.last_tap_x = x;
                    self.last_tap_y = y;
                }
            }
            GestureKind::NotificationSwipe => {
                let threshold = (84.0 * dp).min(self.width * 0.28);
                if self.swipe_notif_offset_px.abs() > threshold {
                    if let Some(key) = self.swipe_notif_key.clone() {
                        actions.push(LauncherAction::DismissNotification { key });
                        if cfg.haptic_feedback {
                            actions.push(LauncherAction::HapticTick);
                        }
                    }
                } else if self.swipe_notif_offset_px.abs() > 1.0 {
                    if let Some(key) = self.swipe_notif_key.clone() {
                        self.releasing_notif_key = Some(key);
                        self.releasing_notif_offset = self.swipe_notif_offset_px;
                        self.releasing_notif_vel = 0.0;
                    }
                }
                self.swipe_notif_key = None;
                self.swipe_notif_offset_px = 0.0;
            }
            GestureKind::RowSwipeRight => {
                if self.swipe_row_offset_px > 42.0 * dp {
                    if let Some(key) = self.swipe_row_key.clone() {
                        actions.push(LauncherAction::OpenPopupForApp { package_name: key });
                        if cfg.haptic_feedback {
                            actions.push(LauncherAction::HapticTick);
                        }
                    }
                } else if self.swipe_row_offset_px > 1.0 {
                    if let Some(key) = self.swipe_row_key.clone() {
                        self.releasing_row_key = Some(key);
                        self.releasing_row_offset = self.swipe_row_offset_px;
                        self.releasing_row_vel = 0.0;
                    }
                }
                self.swipe_row_key = None;
                self.swipe_row_offset_px = 0.0;
            }
            GestureKind::VerticalScroll => {
                // Swipe-down starting in the lower half of Home -> Notification Shade or Smart Search
                // (avoids conflicting with top-half system/OEM swipe gestures)
                if self.mode == ScreenMode::Home
                    && self.home_scroll_y <= 2.0
                    && self.touch_down_y >= self.height * 0.5
                    && dy_total > 64.0 * dp
                {
                    match cfg.swipe_down_action {
                        SwipeDownAction::NotificationShade => actions.push(LauncherAction::ExpandNotificationShade),
                        SwipeDownAction::SmartSearch => actions.push(LauncherAction::OpenSmartSearch),
                        SwipeDownAction::None => {}
                    }
                } else if self.mode == ScreenMode::Home
                    && self.home_scroll_y >= self.home_max_scroll - 2.0
                    && dy_total < -72.0 * dp
                {
                    let effective = if !cfg.swipe_up_search && cfg.swipe_up_action == SwipeUpAction::SmartSearch {
                        SwipeUpAction::None
                    } else {
                        cfg.swipe_up_action
                    };
                    match effective {
                        SwipeUpAction::SmartSearch => actions.push(LauncherAction::OpenSmartSearch),
                        SwipeUpAction::AllApps => self.set_mode(ScreenMode::AllApps),
                        SwipeUpAction::NotificationShade => actions.push(LauncherAction::ExpandNotificationShade),
                        SwipeUpAction::Settings => actions.push(LauncherAction::OpenSettings),
                        SwipeUpAction::QuickLock => actions.push(LauncherAction::QuickLockScreen),
                        SwipeUpAction::None => {}
                    }
                } else if self.mode == ScreenMode::AllApps && self.apps_scroll_y <= -36.0 * dp && dy_total > 64.0 * dp {
                    // Pull down at top of All Apps smoothly returns to Home
                    self.set_mode(ScreenMode::Home);
                }
            }
            GestureKind::None => {
                // Tap or Long-Press
                let is_long_press = held_ms >= 420;
                let mut hit_handled = false;
                for hb in self.hit_boxes.iter().rev() {
                    if !hb.rect.contains(x, y) {
                        continue;
                    }
                    hit_handled = true;
                    match &hb.target {
                        HitTarget::Clock => {
                            actions.push(LauncherAction::OpenClockApp);
                            if cfg.haptic_feedback {
                                actions.push(LauncherAction::HapticTick);
                            }
                        }
                        HitTarget::DateAgenda => actions.push(LauncherAction::OpenCalendarAgenda),
                        HitTarget::Weather => actions.push(LauncherAction::OpenWeatherForecast),
                        HitTarget::MediaPrev => actions.push(LauncherAction::MediaControl { command: "prev".into() }),
                        HitTarget::MediaPlayPause => actions.push(LauncherAction::MediaControl { command: "play_pause".into() }),
                        HitTarget::MediaNext => actions.push(LauncherAction::MediaControl { command: "next".into() }),
                        HitTarget::MediaOpen => actions.push(LauncherAction::MediaControl { command: "open".into() }),
                        HitTarget::AppRow { package_name, activity_name, .. } => {
                            if is_long_press {
                                actions.push(LauncherAction::OpenPopupForApp {
                                    package_name: package_name.clone(),
                                });
                            } else {
                                actions.push(LauncherAction::LaunchApp {
                                    package_name: package_name.clone(),
                                    activity_name: activity_name.clone(),
                                });
                            }
                        }
                        HitTarget::NotificationRow { key, package_name } => {
                            actions.push(LauncherAction::ViewNotificationDetail {
                                key: key.clone(),
                                package_name: package_name.clone(),
                            });
                        }
                        HitTarget::NotificationReply { key } => {
                            actions.push(LauncherAction::ReplyNotification { key: key.clone() });
                        }
                        HitTarget::NotificationDismiss { key } => {
                            actions.push(LauncherAction::DismissNotification { key: key.clone() });
                        }
                        HitTarget::NotificationSummary => {
                            actions.push(LauncherAction::OpenNotificationSummary);
                        }
                        HitTarget::ActionButton => {
                            if is_long_press {
                                actions.push(LauncherAction::OpenSettings);
                            } else {
                                match &cfg.action_button {
                                    ActionButtonMode::SmartSearch => actions.push(LauncherAction::OpenSmartSearch),
                                    ActionButtonMode::VoiceSearch => actions.push(LauncherAction::OpenVoiceSearch),
                                    ActionButtonMode::LaunchApp(pkg) => actions.push(LauncherAction::LaunchApp {
                                        package_name: pkg.clone(),
                                        activity_name: String::new(),
                                    }),
                                    ActionButtonMode::CalendarAgenda => actions.push(LauncherAction::OpenCalendarAgenda),
                                    ActionButtonMode::NotificationSummary => {
                                        actions.push(LauncherAction::OpenNotificationSummary)
                                    }
                                    ActionButtonMode::Hidden => {}
                                }
                            }
                        }
                        HitTarget::OpenSettingsRow => actions.push(LauncherAction::OpenSettings),
                    }
                    break;
                }

                if !hit_handled {
                    if is_long_press {
                        actions.push(LauncherAction::OpenSettings);
                    } else {
                        // Double-tap empty home space -> Quick Lock
                        let dt_tap = now_ms - self.last_tap_ms;
                        let dist_tap = (x - self.last_tap_x).hypot(y - self.last_tap_y);
                        if cfg.double_tap_quick_lock && dt_tap > 30 && dt_tap < 320 && dist_tap < 64.0 * dp {
                            self.last_tap_ms = 0;
                            actions.push(LauncherAction::QuickLockScreen);
                        } else {
                            self.last_tap_ms = now_ms;
                            self.last_tap_x = x;
                            self.last_tap_y = y;
                        }
                    }
                }
            }
        }

        self.gesture = GestureKind::None;
        self.swipe_row_key = None;
        self.swipe_row_offset_px = 0.0;
        self.swipe_notif_key = None;
        self.swipe_notif_offset_px = 0.0;
        actions
    }

    pub fn on_long_press(&mut self, x: f32, y: f32) -> Vec<LauncherAction> {
        let mut actions = Vec::new();
        for hb in self.hit_boxes.iter().rev() {
            if !hb.rect.contains(x, y) {
                continue;
            }
            if let HitTarget::AppRow { package_name, .. } = &hb.target {
                actions.push(LauncherAction::OpenPopupForApp {
                    package_name: package_name.clone(),
                });
                return actions;
            }
        }
        actions.push(LauncherAction::OpenSettings);
        actions
    }

    /// Advances nanosecond-exact physics (up to 144Hz+) & encodes the frame into a compact binary DrawCmd stream.
    #[allow(clippy::too_many_arguments)]
    pub fn render_frame(
        &mut self,
        width: f32,
        height: f32,
        density: f32,
        inset_top: f32,
        inset_bottom: f32,
        frame_time_ns: i64,
        _now_ms: i64,
        lang: LocaleLang,
        cfg: &LauncherConfig,
        palette: &ResolvedPalette,
        time: &TimeInfo,
        weather: Option<&WeatherData>,
        next_event: Option<&CalendarEvent>,
        media: &MediaState,
        apps_by_pkg: &HashMap<&str, &AppInfo>,
        digest: &NotificationDigest,
        music_suggestions: &[&AppInfo],
        often_used: &[&AppInfo],
        sections: &[AppListSection],
    ) -> Vec<u8> {
        self.width = width.max(320.0);
        self.height = height.max(480.0);
        self.density = density.max(1.0);
        self.inset_top = inset_top;
        self.inset_bottom = inset_bottom;
        let dp = self.density;

        let dt = if self.last_frame_ns > 0 && frame_time_ns > self.last_frame_ns {
            ((frame_time_ns - self.last_frame_ns) as f64 / 1_000_000_000.0) as f32
        } else {
            1.0 / 144.0
        }
        .clamp(0.002, 0.05);
        self.last_frame_ns = frame_time_ns;

        let mut animating = self.wave.step(dt);

        // Smooth critically-damped spring for mode blend (Home 0.0 <-> AllApps 1.0)
        let target_blend = match self.mode {
            ScreenMode::Home => 0.0,
            ScreenMode::AllApps => 1.0,
        };
        let blend_acc = (target_blend - self.mode_blend) * 280.0 - self.mode_blend_vel * 33.47;
        self.mode_blend_vel += blend_acc * dt;
        self.mode_blend = (self.mode_blend + self.mode_blend_vel * dt).clamp(0.0, 1.0);
        if (self.mode_blend - target_blend).abs() > 0.002 || self.mode_blend_vel.abs() > 0.01 {
            animating = true;
        } else {
            self.mode_blend = target_blend;
            self.mode_blend_vel = 0.0;
        }

        // Smooth Wave-Alphabet scroll glide inside AllApps
        if let Some(target_y) = self.apps_target_scroll_y {
            let factor = 1.0 - (-22.0 * dt).exp();
            self.apps_scroll_y += (target_y - self.apps_scroll_y) * factor;
            if (target_y - self.apps_scroll_y).abs() < 0.5 {
                self.apps_scroll_y = target_y;
                self.apps_target_scroll_y = None;
            } else {
                animating = true;
            }
        }

        // Spring-back for partially swiped notification card
        if self.releasing_notif_key.is_some() {
            let acc = -self.releasing_notif_offset * 320.0 - self.releasing_notif_vel * 34.0;
            self.releasing_notif_vel += acc * dt;
            self.releasing_notif_offset += self.releasing_notif_vel * dt;
            if self.releasing_notif_offset.abs() < 0.4 && self.releasing_notif_vel.abs() < 8.0 {
                self.releasing_notif_key = None;
                self.releasing_notif_offset = 0.0;
                self.releasing_notif_vel = 0.0;
            } else {
                animating = true;
            }
        }

        // Spring-back for partially swiped app row
        if self.releasing_row_key.is_some() {
            let acc = -self.releasing_row_offset * 320.0 - self.releasing_row_vel * 34.0;
            self.releasing_row_vel += acc * dt;
            self.releasing_row_offset += self.releasing_row_vel * dt;
            if self.releasing_row_offset.abs() < 0.4 && self.releasing_row_vel.abs() < 8.0 {
                self.releasing_row_key = None;
                self.releasing_row_offset = 0.0;
                self.releasing_row_vel = 0.0;
            } else {
                animating = true;
            }
        }

        // Tactile press highlight fade
        let target_press = if self.press_active { 1.0 } else { 0.0 };
        let press_speed = if self.press_active { 28.0 } else { 14.0 };
        self.press_alpha += (target_press - self.press_alpha) * (1.0 - (-press_speed * dt).exp());
        if (self.press_alpha - target_press).abs() > 0.008 {
            animating = true;
        } else {
            self.press_alpha = target_press;
            if self.press_alpha < 0.01 {
                self.pressed_rect = None;
            }
        }

        // Floating Action Button tactile spring scale
        let target_btn_scale = if self.pressed_is_action_btn && self.press_active { 0.90 } else { 1.0 };
        let btn_acc = (target_btn_scale - self.action_btn_scale) * 420.0 - self.action_btn_vel * 30.0;
        self.action_btn_vel += btn_acc * dt;
        self.action_btn_scale += self.action_btn_vel * dt;
        if (self.action_btn_scale - target_btn_scale).abs() > 0.003 || self.action_btn_vel.abs() > 0.01 {
            animating = true;
        } else {
            self.action_btn_scale = target_btn_scale;
            self.action_btn_vel = 0.0;
        }

        // Scroll inertia & overscroll bounce-back
        if self.gesture != GestureKind::VerticalScroll && self.apps_target_scroll_y.is_none() {
            if self.scroll_velocity.abs() > 12.0 {
                let delta = self.scroll_velocity * dt;
                match self.mode {
                    ScreenMode::Home => self.home_scroll_y += delta,
                    ScreenMode::AllApps => self.apps_scroll_y += delta,
                }
                self.scroll_velocity *= (-4.2 * dt).exp();
                animating = true;
            } else {
                self.scroll_velocity = 0.0;
            }

            let (scroll_ref, max_s) = match self.mode {
                ScreenMode::Home => (&mut self.home_scroll_y, self.home_max_scroll),
                ScreenMode::AllApps => (&mut self.apps_scroll_y, self.apps_max_scroll),
            };
            if *scroll_ref < 0.0 {
                *scroll_ref *= (-14.0 * dt).exp();
                if scroll_ref.abs() < 0.25 {
                    *scroll_ref = 0.0;
                } else {
                    animating = true;
                }
            } else if *scroll_ref > max_s {
                let over = *scroll_ref - max_s;
                *scroll_ref = max_s + over * (-14.0 * dt).exp();
                if (*scroll_ref - max_s).abs() < 0.25 {
                    *scroll_ref = max_s;
                } else {
                    animating = true;
                }
            }
        }

        // Update wave alphabet geometry
        let wave_top = inset_top + 68.0 * dp;
        let wave_bottom = (self.height - inset_bottom - 92.0 * dp).max(wave_top + 200.0 * dp);
        self.wave
            .update_geometry(self.width, wave_top, wave_bottom, dp, cfg.left_handed_alphabet);

        self.hit_boxes.clear();

        let mut enc = FrameEncoder::new();

        // 1. Background wallpaper scrim (slightly deeper in All Apps for legibility)
        let base_a = ((palette.bg_scrim >> 24) & 0xFF) as f32 / 255.0;
        let scrim_a = (base_a + 0.34 * self.mode_blend).clamp(0.0, 0.94);
        if scrim_a > 0.002 {
            enc.fill_rect(0.0, 0.0, self.width, self.height, with_alpha(palette.bg_scrim, scrim_a));
        }

        let left_pad = if cfg.left_handed_alphabet { 56.0 * dp } else { 28.0 * dp };
        let right_pad = if cfg.left_handed_alphabet { 28.0 * dp } else { 58.0 * dp };
        let content_w = (self.width - left_pad - right_pad).max(180.0 * dp);
        let font_s = cfg.theme.font_scale.clamp(0.8, 1.25);
        let icon_px = (34.0 * cfg.theme.icon_scale.clamp(0.75, 1.35)) * dp;

        let cc = CanvasColors::from_palette(cfg, palette);

        // Soft tactile press highlight pill beneath active target
        if self.press_alpha > 0.01 && !self.pressed_is_action_btn {
            if let Some(pr) = self.pressed_rect {
                enc.round_rect(
                    pr.x,
                    pr.y,
                    pr.w,
                    pr.h,
                    14.0 * dp,
                    with_alpha(cc.primary, 0.11 * self.press_alpha),
                    0,
                    0.0,
                );
            }
        }

        // Cross-fade + parallax slide + subtle depth scale for Home <-> AllApps
        let render_home_layer = self.mode_blend < 0.995;
        let render_apps_layer = self.mode_blend > 0.005;

        if render_home_layer {
            let pushed = self.mode_blend > 0.003;
            if pushed {
                let t = self.mode_blend.clamp(0.0, 1.0);
                let alpha = (1.0 - t).powf(1.45);
                let ty = -26.0 * dp * t;
                let scale = 1.0 - 0.035 * t;
                enc.push_layer(alpha, 0.0, ty, scale, self.width * 0.5, self.height * 0.42);
            }
            self.render_home(
                &mut enc,
                left_pad,
                content_w,
                dp,
                font_s,
                icon_px,
                lang,
                cfg,
                cc,
                time,
                weather,
                next_event,
                media,
                apps_by_pkg,
                digest,
                music_suggestions,
                often_used,
            );
            if self.mode != ScreenMode::Home {
                self.hit_boxes.clear();
            }
            if pushed {
                enc.pop_layer();
            }
        }

        if render_apps_layer {
            let pushed = self.mode_blend < 0.997;
            if pushed {
                let t = self.mode_blend.clamp(0.0, 1.0);
                let alpha = t.powf(1.15);
                let ty = 30.0 * dp * (1.0 - t);
                let scale = 0.965 + 0.035 * t;
                enc.push_layer(alpha, 0.0, ty, scale, self.width * 0.5, self.height * 0.45);
            }
            let saved_hb = if self.mode != ScreenMode::AllApps {
                Some(std::mem::take(&mut self.hit_boxes))
            } else {
                None
            };
            self.render_all_apps(
                &mut enc,
                left_pad,
                content_w,
                dp,
                font_s,
                icon_px,
                lang,
                cfg,
                cc,
                sections,
                digest,
            );
            if let Some(hb) = saved_hb {
                self.hit_boxes = hb;
            }
            if pushed {
                enc.pop_layer();
            }
        }

        // 2. Signature Wave Alphabet Scrollbar
        let show_bar = self.mode == ScreenMode::AllApps
            || !cfg.hide_alphabet_on_home
            || self.wave.wave_intensity > 0.02
            || self.wave.bubble_scale > 0.04;
        if show_bar {
            let base_alpha = 0.62 + (0.85 - 0.62) * self.mode_blend;
            let slots = self.wave.compute_slots(dp, base_alpha);
            for slot in &slots {
                let text_size = (11.5 * slot.scale * font_s) * dp;
                let color = if slot.is_active {
                    cc.accent
                } else {
                    with_alpha(cc.primary, slot.alpha)
                };
                let weight = if slot.is_active { 3 } else { 2 };
                let mut buf = [0u8; 4];
                let s = slot.letter.encode_utf8(&mut buf);
                enc.text(
                    slot.center_x,
                    slot.center_y + text_size * 0.35,
                    text_size,
                    color,
                    1,
                    weight,
                    40.0 * dp,
                    s,
                );

                // Floating magnifying bubble with bouncy tactile spring pop-in/out
                if slot.is_active && self.wave.bubble_scale > 0.04 {
                    let bubble_dir = if cfg.left_handed_alphabet { 1.0 } else { -1.0 };
                    let bs = self.wave.bubble_scale;
                    let bx = slot.center_x + bubble_dir * 42.0 * dp;
                    let by = slot.center_y;
                    let br = 24.0 * dp * bs;
                    let ba = bs.clamp(0.0, 1.0);
                    enc.circle(bx, by, br, with_alpha(cc.accent, ba), with_alpha(cc.accent_on, 0.25 * ba), 1.0 * dp);
                    enc.text(
                        bx,
                        by + 9.0 * dp * bs,
                        22.0 * dp * bs,
                        with_alpha(cc.accent_on, ba),
                        1,
                        3,
                        44.0 * dp * bs.max(0.5),
                        s,
                    );
                }
            }
        }

        // 3. M Launcher Button (bottom corner floating pill with tactile spring scale)
        if cfg.action_button != ActionButtonMode::Hidden {
            let base_r = 26.0 * dp;
            let btn_r = base_r * self.action_btn_scale;
            let btn_cx = if cfg.left_handed_alphabet {
                36.0 * dp + base_r
            } else {
                self.width - 54.0 * dp - base_r
            };
            let btn_cy = self.height - inset_bottom - 30.0 * dp - base_r;
            enc.circle(
                btn_cx,
                btn_cy,
                btn_r,
                cc.surface_elevated,
                with_alpha(cc.accent, 0.78),
                1.5 * dp,
            );
            let glyph = match &cfg.action_button {
                ActionButtonMode::SmartSearch => "⌕",
                ActionButtonMode::VoiceSearch => "◎",
                ActionButtonMode::LaunchApp(_) => "▸",
                ActionButtonMode::CalendarAgenda => "◷",
                ActionButtonMode::NotificationSummary => "☰",
                ActionButtonMode::Hidden => "",
            };
            enc.text(
                btn_cx,
                btn_cy + 8.0 * dp * self.action_btn_scale,
                22.0 * dp * self.action_btn_scale,
                cc.accent,
                1,
                3,
                40.0 * dp,
                glyph,
            );
            self.hit_boxes.push(HitBox {
                rect: Rect {
                    x: btn_cx - base_r - 6.0 * dp,
                    y: btn_cy - base_r - 6.0 * dp,
                    w: (base_r + 6.0 * dp) * 2.0,
                    h: (base_r + 6.0 * dp) * 2.0,
                },
                target: HitTarget::ActionButton,
            });
        }

        enc.finish(animating)
    }

    #[allow(clippy::too_many_arguments)]
    fn render_home(
        &mut self,
        enc: &mut FrameEncoder,
        left_pad: f32,
        content_w: f32,
        dp: f32,
        font_s: f32,
        icon_px: f32,
        lang: LocaleLang,
        cfg: &LauncherConfig,
        cc: CanvasColors,
        time: &TimeInfo,
        weather: Option<&WeatherData>,
        next_event: Option<&CalendarEvent>,
        media: &MediaState,
        apps_by_pkg: &HashMap<&str, &AppInfo>,
        digest: &NotificationDigest,
        music_suggestions: &[&AppInfo],
        often_used: &[&AppInfo],
    ) {
        let mut y = self.inset_top + cfg.home_widget_top_dp * dp - self.home_scroll_y;

        // === AT-A-GLANCE M LAUNCHER WIDGET ===
        // 1. Clock
        let clock_s = cfg.clock_scale.clamp(0.60, 1.80);
        match cfg.clock_style {
            ClockStyle::Hidden => {}
            ClockStyle::AnalogDot => {
                let r = 44.0 * clock_s * dp;
                let sw_s = clock_s.sqrt();
                let cx = left_pad + r + 2.0 * dp;
                let cy = y + r + 2.0 * dp;
                enc.circle(cx, cy, r, with_alpha(cc.surface, 0.45), cc.primary, 1.8 * sw_s * dp);

                let num_r = r * 0.77;
                let num_sz = (10.5 * clock_s * dp).max(7.5 * dp);
                for n in 1..=12u32 {
                    let ang = (n as f32 / 12.0) * std::f32::consts::TAU - std::f32::consts::FRAC_PI_2;
                    let nx = cx + ang.cos() * num_r;
                    let ny = cy + ang.sin() * num_r + num_sz * 0.36;
                    let weight = if n % 3 == 0 { 3 } else { 2 };
                    enc.text(nx, ny, num_sz, cc.primary, 1, weight, 0.0, &n.to_string());
                }

                let h_angle = (((time.hour_24 % 12) as f32 + time.minute as f32 / 60.0) / 12.0) * std::f32::consts::TAU
                    - std::f32::consts::FRAC_PI_2;
                let m_angle = (time.minute as f32 / 60.0) * std::f32::consts::TAU - std::f32::consts::FRAC_PI_2;
                enc.line(cx, cy, cx + h_angle.cos() * r * 0.42, cy + h_angle.sin() * r * 0.42, cc.primary, 2.8 * sw_s * dp);
                enc.line(cx, cy, cx + m_angle.cos() * r * 0.60, cy + m_angle.sin() * r * 0.60, cc.accent, 2.0 * sw_s * dp);
                enc.circle(cx, cy, 3.2 * sw_s * dp, cc.primary, 0, 0.0);
                self.hit_boxes.push(HitBox {
                    rect: Rect {
                        x: (left_pad - 4.0 * dp).max(0.0),
                        y: y - 4.0 * dp,
                        w: r * 2.0 + 16.0 * dp,
                        h: r * 2.0 + 12.0 * dp,
                    },
                    target: HitTarget::Clock,
                });
                y += r * 2.0 + 12.0 * dp;
            }
            _ => {
                let (h_disp, suffix) = if cfg.use_24h_clock {
                    (time.hour_24, "")
                } else {
                    let h = time.hour_24 % 12;
                    (if h == 0 { 12 } else { h }, if time.hour_24 >= 12 { " PM" } else { " AM" })
                };
                let clock_str = format!("{:02}:{:02}{}", h_disp, time.minute, suffix);
                let (size_dp, weight) = match cfg.clock_style {
                    ClockStyle::Classic => (46.0, 1),
                    ClockStyle::MinimalLight => (52.0, 0),
                    ClockStyle::BoldModern => (50.0, 3),
                    _ => (46.0, 1),
                };
                let clock_px = size_dp * font_s * clock_s * dp;
                enc.text(left_pad, y + clock_px * 0.88, clock_px, cc.primary, 0, weight, content_w, &clock_str);
                let clock_hit_w = ((clock_str.chars().count() as f32 * clock_px * 0.65).max(190.0 * dp))
                    .min(content_w);
                self.hit_boxes.push(HitBox {
                    rect: Rect {
                        x: left_pad,
                        y: y - 6.0 * dp,
                        w: clock_hit_w,
                        h: clock_px + 14.0 * dp,
                    },
                    target: HitTarget::Clock,
                });
                y += clock_px + 10.0 * dp;
            }
        }

        // 2. Date + Weather + Battery status line
        let mut meta_x = left_pad;
        let meta_size = 15.0 * font_s * dp;
        let meta_h = 26.0 * dp;
        if cfg.show_date {
            enc.text(meta_x, y + 18.0 * dp, meta_size, cc.primary, 0, 2, content_w * 0.55, &time.date_label);
            let approx_w = (time.date_label.chars().count() as f32 * 8.0 * font_s * dp).min(content_w * 0.52);
            self.hit_boxes.push(HitBox {
                rect: Rect { x: meta_x, y: y - 4.0 * dp, w: approx_w + 8.0 * dp, h: meta_h + 8.0 * dp },
                target: HitTarget::DateAgenda,
            });
            meta_x += approx_w + 8.0 * dp;
        }
        if cfg.show_weather {
            if let Some(w) = weather {
                let t = if cfg.weather_fahrenheit {
                    (w.temp_c * 9.0 / 5.0 + 32.0).round() as i32
                } else {
                    w.temp_c.round() as i32
                };
                let unit = if cfg.weather_fahrenheit { "°F" } else { "°" };
                let temp_str = format!("· {}{}", t, unit);
                enc.text(meta_x, y + 18.0 * dp, meta_size, cc.primary, 0, 2, content_w * 0.30, &temp_str);
                let temp_w = (temp_str.chars().count() as f32 * 7.8 * font_s * dp).max(36.0 * dp);
                let icon_sz = 16.5 * font_s * dp;
                let icon_x = meta_x + temp_w + 2.0 * dp;
                let icon_cy = y + 18.0 * dp - meta_size * 0.36;
                draw_weather_icon(enc, icon_x, icon_cy, icon_sz, w.weather_code, cc.primary, dp);
                let total_w = temp_w + 2.0 * dp + icon_sz;
                self.hit_boxes.push(HitBox {
                    rect: Rect { x: meta_x, y: y - 4.0 * dp, w: total_w + 8.0 * dp, h: meta_h + 8.0 * dp },
                    target: HitTarget::Weather,
                });
                meta_x += total_w + 10.0 * dp;
            } else {
                let w_label = match lang {
                    LocaleLang::Vi => "· Thời tiết".to_string(),
                    LocaleLang::En => "· Weather".to_string(),
                };
                enc.text(meta_x, y + 18.0 * dp, meta_size, cc.primary, 0, 2, content_w * 0.35, &w_label);
                let approx_w = (w_label.chars().count() as f32 * 8.2 * font_s * dp).max(60.0 * dp);
                self.hit_boxes.push(HitBox {
                    rect: Rect { x: meta_x, y: y - 4.0 * dp, w: approx_w + 8.0 * dp, h: meta_h + 8.0 * dp },
                    target: HitTarget::Weather,
                });
                meta_x += approx_w + 10.0 * dp;
            }
        }
        if cfg.show_battery && time.battery_pct >= 0 {
            let bat_col = if cc.is_custom_synced { with_alpha(cc.primary, 0.90) } else { cc.secondary };
            let bat_size = meta_size * 0.92;
            if time.is_charging {
                enc.text(meta_x, y + 18.0 * dp, bat_size, bat_col, 0, 1, 12.0 * dp, "·");
                let bolt_cx = meta_x + 11.0 * font_s * dp;
                let bolt_cy = y + 18.0 * dp - meta_size * 0.36;
                draw_charging_bolt(enc, bolt_cx, bolt_cy, 12.5 * font_s * dp, bat_col, dp);
                let pct_str = format!("{}%", time.battery_pct);
                enc.text(meta_x + 18.0 * font_s * dp, y + 18.0 * dp, bat_size, bat_col, 0, 1, 64.0 * dp, &pct_str);
            } else {
                let b_str = format!("· {}%", time.battery_pct);
                enc.text(meta_x, y + 18.0 * dp, bat_size, bat_col, 0, 1, 80.0 * dp, &b_str);
            }
        }
        if cfg.show_date || cfg.show_weather || cfg.show_battery {
            y += meta_h + 6.0 * dp;
        }

        // 3. Calendar Preview (next upcoming event)
        if cfg.show_calendar_preview {
            if let Some(ev) = next_event {
                let pill_h = 26.0 * dp;
                let bar_color = if cc.is_custom_synced || ev.color == 0 { cc.accent } else { ev.color };
                enc.round_rect(left_pad, y + 4.0 * dp, 3.5 * dp, pill_h - 8.0 * dp, 2.0 * dp, bar_color, 0, 0.0);
                let label = if ev.location.is_empty() {
                    ev.title.clone()
                } else {
                    format!("{} · {}", ev.title, ev.location)
                };
                enc.text(
                    left_pad + 11.0 * dp,
                    y + 18.0 * dp,
                    14.0 * font_s * dp,
                    cc.secondary,
                    0,
                    1,
                    content_w - 16.0 * dp,
                    &label,
                );
                self.hit_boxes.push(HitBox {
                    rect: Rect { x: left_pad, y, w: content_w, h: pill_h + 4.0 * dp },
                    target: HitTarget::DateAgenda,
                });
                y += pill_h + 6.0 * dp;
            }
        }

        // 4. Integrated Media Player Card
        if cfg.show_media_player && media.active {
            let card_h = 66.0 * dp;
            enc.round_rect(
                left_pad,
                y + 4.0 * dp,
                content_w,
                card_h,
                16.0 * dp,
                cc.surface,
                with_alpha(cc.accent, 0.45),
                1.0 * dp,
            );
            let cy = y + 4.0 * dp + card_h * 0.5;
            if !media.package_name.is_empty() {
                enc.app_icon(left_pad + 12.0 * dp, cy - 18.0 * dp, 36.0 * dp, 255, &media.package_name);
            } else {
                enc.circle(left_pad + 30.0 * dp, cy, 18.0 * dp, with_alpha(cc.accent, 0.25), 0, 0.0);
                enc.text(left_pad + 30.0 * dp, cy + 6.0 * dp, 16.0 * dp, cc.accent, 1, 3, 28.0 * dp, "♪");
            }
            let text_x = left_pad + 58.0 * dp;
            let text_w = (content_w - 178.0 * dp).max(60.0 * dp);
            enc.text(text_x, y + 30.0 * dp, 14.5 * font_s * dp, cc.primary, 0, 2, text_w, &media.title);
            enc.text(text_x, y + 49.0 * dp, 12.5 * font_s * dp, cc.secondary, 0, 1, text_w, &media.artist);

            self.hit_boxes.push(HitBox {
                rect: Rect { x: left_pad, y: y + 4.0 * dp, w: content_w - 118.0 * dp, h: card_h },
                target: HitTarget::MediaOpen,
            });

            // Prev / Play-Pause / Next controls
            let ctrl_right = left_pad + content_w - 10.0 * dp;
            let btn_w = 34.0 * dp;
            let play_glyph = if media.playing { "❚❚" } else { "▶" };
            let controls = [
                (ctrl_right - btn_w * 3.0, "⏮", HitTarget::MediaPrev),
                (ctrl_right - btn_w * 2.0, play_glyph, HitTarget::MediaPlayPause),
                (ctrl_right - btn_w * 1.0, "⏭", HitTarget::MediaNext),
            ];
            for (bx, glyph, target) in controls {
                enc.text(bx + btn_w * 0.5, cy + 6.0 * dp, 15.0 * dp, cc.primary, 1, 2, btn_w, glyph);
                self.hit_boxes.push(HitBox {
                    rect: Rect { x: bx, y: y + 8.0 * dp, w: btn_w, h: card_h - 8.0 * dp },
                    target,
                });
            }
            y += card_h + 14.0 * dp;
        }

        y += 18.0 * dp;

        // === PINNED FAVORITES LIST ===
        let row_h = (icon_px + 18.0 * dp).max(48.0 * dp);
        let label_size = 16.5 * font_s * dp;

        for fav_key in &cfg.favorites {
            if let Some(app) = apps_by_pkg.get(fav_key.as_str()) {
                let row_id = app.package_name.clone();
                let swipe_x = if self.swipe_row_key.as_deref() == Some(row_id.as_str()) {
                    self.swipe_row_offset_px
                } else if self.releasing_row_key.as_deref() == Some(row_id.as_str()) {
                    self.releasing_row_offset
                } else {
                    0.0
                };
                let preview = digest.inline_by_package.get(&app.package_name);
                self.draw_app_row(
                    enc,
                    left_pad + swipe_x,
                    y,
                    content_w,
                    row_h,
                    icon_px,
                    label_size,
                    dp,
                    cfg.hide_favorites_labels,
                    app,
                    preview,
                    cc,
                    true,
                );
                y += row_h;
                if let Some(n) = preview {
                    y += self.draw_inline_notification(enc, left_pad, y + 2.0 * dp, content_w, dp, font_s, lang, app.display_name(), n, cc);
                }
            }
        }

        // Extra inline notifications from non-favorite apps
        for preview in &digest.extra_home_previews {
            if let Some(app) = apps_by_pkg.get(preview.package_name.as_str()) {
                self.draw_app_row(
                    enc,
                    left_pad,
                    y,
                    content_w,
                    row_h,
                    icon_px,
                    label_size,
                    dp,
                    false,
                    app,
                    Some(preview),
                    cc,
                    false,
                );
                y += row_h;
                y += self.draw_inline_notification(enc, left_pad, y + 2.0 * dp, content_w, dp, font_s, lang, app.display_name(), preview, cc);
            }
        }

        // Calm Notification Summary pill
        if cfg.notification_summary_enabled && !digest.batched_items.is_empty() {
            y += 6.0 * dp;
            let pill_h = 38.0 * dp;
            enc.round_rect(
                left_pad,
                y,
                content_w * 0.85,
                pill_h,
                19.0 * dp,
                cc.surface,
                with_alpha(cc.accent, 0.50),
                1.0 * dp,
            );
            enc.circle(left_pad + 18.0 * dp, y + pill_h * 0.5, 4.5 * dp, cc.accent, 0, 0.0);
            let txt = match lang {
                LocaleLang::Vi => format!("Tóm tắt thông báo · {} tin", digest.batched_items.len()),
                LocaleLang::En => format!("Notification Summary · {} alerts", digest.batched_items.len()),
            };
            enc.text(
                left_pad + 32.0 * dp,
                y + pill_h * 0.5 + 5.0 * dp,
                13.5 * font_s * dp,
                cc.primary,
                0,
                2,
                content_w * 0.72,
                &txt,
            );
            self.hit_boxes.push(HitBox {
                rect: Rect { x: left_pad, y, w: content_w * 0.85, h: pill_h },
                target: HitTarget::NotificationSummary,
            });
            y += pill_h + 10.0 * dp;
        }

        // Audio / Headphone Auto-Suggested Music Apps
        if !music_suggestions.is_empty() {
            y += 8.0 * dp;
            let hdr = match lang {
                LocaleLang::Vi => "ĐÃ KẾT NỐI ÂM THANH",
                LocaleLang::En => "AUDIO CONNECTED",
            };
            enc.text(left_pad, y + 12.0 * dp, 11.5 * font_s * dp, cc.accent, 0, 2, content_w, hdr);
            y += 20.0 * dp;
            for app in music_suggestions {
                self.draw_app_row(enc, left_pad, y, content_w, row_h * 0.9, icon_px * 0.9, label_size * 0.94, dp, false, app, None, cc, false);
                y += row_h * 0.9;
            }
        }

        // Often-Used Suggested Apps
        if cfg.suggest_often_used && !often_used.is_empty() {
            y += 10.0 * dp;
            let hdr = match lang {
                LocaleLang::Vi => "DÙNG THƯỜNG XUYÊN",
                LocaleLang::En => "FREQUENT",
            };
            enc.text(left_pad, y + 12.0 * dp, 11.5 * font_s * dp, cc.secondary, 0, 2, content_w, hdr);
            y += 20.0 * dp;
            for app in often_used {
                self.draw_app_row(enc, left_pad, y, content_w, row_h * 0.9, icon_px * 0.88, label_size * 0.92, dp, false, app, None, cc, false);
                y += row_h * 0.9;
            }
        }

        // Empty-favorites onboarding hint
        if cfg.favorites.is_empty() && apps_by_pkg.len() > 0 {
            y += 12.0 * dp;
            let hint = match lang {
                LocaleLang::Vi => "Trượt dãy chữ bên phải · Nhấn giữ để mở Cài đặt",
                LocaleLang::En => "Slide the alphabet on the right · Long-press for Settings",
            };
            enc.text(
                left_pad,
                y + 18.0 * dp,
                14.0 * font_s * dp,
                cc.secondary,
                0,
                1,
                content_w,
                hint,
            );
            y += 32.0 * dp;
        }

        let content_end = y + self.home_scroll_y + self.inset_bottom + 96.0 * dp;
        self.home_max_scroll = (content_end - self.height).max(0.0);
    }

    #[allow(clippy::too_many_arguments)]
    fn render_all_apps(
        &mut self,
        enc: &mut FrameEncoder,
        left_pad: f32,
        content_w: f32,
        dp: f32,
        font_s: f32,
        icon_px: f32,
        lang: LocaleLang,
        cfg: &LauncherConfig,
        cc: CanvasColors,
        sections: &[AppListSection],
        digest: &NotificationDigest,
    ) {
        self.section_y_offsets.clear();
        let start_y = self.inset_top + 28.0 * dp;
        let row_h = (icon_px + 16.0 * dp).max(46.0 * dp);
        let label_size = 16.0 * font_s * dp;
        let two_cols = cfg.two_column_large_screen && self.width > 600.0 * dp;
        let col_w = if two_cols { (content_w - 16.0 * dp) * 0.5 } else { content_w };

        // Precompute exact section Y offsets & total scroll height BEFORE drawing so jump_to_letter lands on frame 0!
        let mut measure_y = 0.0f32;
        for section in sections {
            self.section_y_offsets.insert(section.letter, measure_y);
            measure_y += 34.0 * dp;
            let rows = if two_cols {
                (section.entries.len() + 1) / 2
            } else {
                section.entries.len()
            };
            measure_y += rows as f32 * row_h + 10.0 * dp;
        }
        let total_measure_y = measure_y + 90.0 * dp + self.inset_bottom;
        self.apps_max_scroll = (start_y + total_measure_y - self.height).max(0.0);
        if let Some(target_ch) = self.pending_jump_letter.take() {
            if let Some(&target_y) = self.section_y_offsets.get(&target_ch) {
                self.apps_scroll_y = target_y.clamp(0.0, self.apps_max_scroll);
            }
        }

        let mut cursor_y = 0.0f32;
        for section in sections {
            let header_screen_y = start_y + cursor_y - self.apps_scroll_y;
            if header_screen_y > -60.0 * dp && header_screen_y < self.height + 60.0 * dp {
                let mut buf = [0u8; 4];
                let s = section.letter.encode_utf8(&mut buf);
                enc.text(left_pad, header_screen_y + 22.0 * dp, 18.0 * font_s * dp, cc.accent, 0, 3, 40.0 * dp, s);
            }
            cursor_y += 34.0 * dp;

            for (idx, entry) in section.entries.iter().enumerate() {
                let col = if two_cols { idx % 2 } else { 0 };
                let row_x = left_pad + col as f32 * (col_w + 16.0 * dp);
                let screen_y = start_y + cursor_y - self.apps_scroll_y;

                if screen_y > -row_h && screen_y < self.height + row_h {
                    match entry {
                        AppListEntry::App { package_name, activity_name, display_name, .. } => {
                            let swipe_x = if self.swipe_row_key.as_deref() == Some(package_name.as_str()) {
                                self.swipe_row_offset_px
                            } else if self.releasing_row_key.as_deref() == Some(package_name.as_str()) {
                                self.releasing_row_offset
                            } else {
                                0.0
                            };
                            let rx = row_x + swipe_x;
                            enc.app_icon(rx, screen_y + (row_h - icon_px) * 0.5, icon_px, 255, package_name);
                            enc.text(
                                rx + icon_px + 16.0 * dp,
                                screen_y + row_h * 0.5 + label_size * 0.34,
                                label_size,
                                cc.primary,
                                0,
                                1,
                                col_w - icon_px - 36.0 * dp,
                                display_name,
                            );
                            if digest.inline_by_package.contains_key(package_name) {
                                enc.circle(rx + icon_px - 2.0 * dp, screen_y + (row_h - icon_px) * 0.5 + 4.0 * dp, 4.5 * dp, cc.badge, 0, 0.0);
                            }
                            self.hit_boxes.push(HitBox {
                                rect: Rect { x: row_x, y: screen_y, w: col_w, h: row_h },
                                target: HitTarget::AppRow {
                                    package_name: package_name.clone(),
                                    activity_name: activity_name.clone(),
                                    row_key: package_name.clone(),
                                },
                            });
                        }
                    }
                }

                if !two_cols || col == 1 || idx == section.entries.len() - 1 {
                    cursor_y += row_h;
                }
            }
            cursor_y += 10.0 * dp;
        }

        // M Launcher Settings footer row at the bottom of the app list (just like real M Launcher!)
        cursor_y += 10.0 * dp;
        let settings_y = start_y + cursor_y - self.apps_scroll_y;
        if settings_y > -60.0 * dp && settings_y < self.height + 60.0 * dp {
            enc.round_rect(
                left_pad,
                settings_y,
                content_w,
                46.0 * dp,
                14.0 * dp,
                cc.surface,
                with_alpha(cc.accent, 0.45),
                1.0 * dp,
            );
            let settings_lbl = match lang {
                LocaleLang::Vi => "⚙  Cài đặt M Launcher",
                LocaleLang::En => "⚙  M Launcher Settings",
            };
            enc.text(
                left_pad + 18.0 * dp,
                settings_y + 29.0 * dp,
                15.0 * font_s * dp,
                cc.accent,
                0,
                2,
                content_w - 36.0 * dp,
                settings_lbl,
            );
            self.hit_boxes.push(HitBox {
                rect: Rect { x: left_pad, y: settings_y, w: content_w, h: 46.0 * dp },
                target: HitTarget::OpenSettingsRow,
            });
        }
        cursor_y += 80.0 * dp + self.inset_bottom;
        self.apps_max_scroll = (start_y + cursor_y - self.height).max(0.0);
    }

    #[allow(clippy::too_many_arguments)]
    fn draw_app_row(
        &mut self,
        enc: &mut FrameEncoder,
        x: f32,
        y: f32,
        w: f32,
        row_h: f32,
        icon_px: f32,
        label_size: f32,
        dp: f32,
        hide_label: bool,
        app: &AppInfo,
        preview: Option<&AppNotificationPreview>,
        cc: CanvasColors,
        show_swipe_hint: bool,
    ) {
        if y < -row_h || y > self.height + row_h {
            return;
        }
        enc.app_icon(x, y + (row_h - icon_px) * 0.5, icon_px, 255, &app.package_name);
        if preview.is_some() {
            enc.circle(x + icon_px - 2.0 * dp, y + (row_h - icon_px) * 0.5 + 3.0 * dp, 4.5 * dp, cc.badge, 0, 0.0);
        }
        if !hide_label {
            enc.text(
                x + icon_px + 16.0 * dp,
                y + row_h * 0.5 + label_size * 0.34,
                label_size,
                cc.primary,
                0,
                2,
                w - icon_px - 42.0 * dp,
                app.display_name(),
            );
        }
        let active_row_offset = if self.swipe_row_key.as_deref() == Some(app.package_name.as_str()) {
            self.swipe_row_offset_px
        } else if self.releasing_row_key.as_deref() == Some(app.package_name.as_str()) {
            self.releasing_row_offset
        } else {
            0.0
        };
        if show_swipe_hint && active_row_offset > 12.0 * dp {
            enc.text(
                x - 20.0 * dp,
                y + row_h * 0.5 + 5.0 * dp,
                16.0 * dp,
                cc.accent,
                1,
                3,
                24.0 * dp,
                "›",
            );
        }
        self.hit_boxes.push(HitBox {
            rect: Rect { x, y, w, h: row_h },
            target: HitTarget::AppRow {
                package_name: app.package_name.clone(),
                activity_name: app.activity_name.clone(),
                row_key: app.package_name.clone(),
            },
        });
    }

    #[allow(clippy::too_many_arguments)]
    fn draw_inline_notification(
        &mut self,
        enc: &mut FrameEncoder,
        x: f32,
        y: f32,
        w: f32,
        dp: f32,
        font_s: f32,
        lang: LocaleLang,
        app_label: &str,
        preview: &AppNotificationPreview,
        cc: CanvasColors,
    ) -> f32 {
        let dismiss_sz = 26.0 * dp;
        let reply_w = match lang {
            LocaleLang::Vi => 58.0 * dp,
            LocaleLang::En => 50.0 * dp,
        };
        let right_reserve = dismiss_sz + 14.0 * dp + if preview.can_reply { reply_w + 8.0 * dp } else { 0.0 };
        let text_w = (w - 18.0 * dp - right_reserve).max(80.0 * dp);

        let title_trimmed = preview.title.trim();
        let body_trimmed = preview.body.trim();
        let title_same_as_app = !title_trimmed.is_empty() && title_trimmed.eq_ignore_ascii_case(app_label.trim());
        let count_suffix = if preview.count > 1 {
            format!(" (+{})", preview.count - 1)
        } else {
            String::new()
        };

        let (line1, line2, line1_bold) = if !title_trimmed.is_empty() && !body_trimmed.is_empty() && !title_same_as_app {
            (
                format!("{}{}", title_trimmed, count_suffix),
                Some(body_trimmed.to_string()),
                true,
            )
        } else {
            let base = if !body_trimmed.is_empty() {
                body_trimmed
            } else {
                preview.summary_text.trim()
            };
            let combined = format!("{}{}", base, count_suffix);
            let approx_chars = ((text_w / (6.8 * font_s * dp)).floor() as usize).max(16);
            let (l1, l2) = wrap_two_lines(&combined, approx_chars);
            let bold = l2.is_none();
            (l1, l2, bold)
        };

        let card_h = if line2.is_some() { 54.0 * dp } else { 40.0 * dp };
        if y < -card_h || y > self.height + card_h {
            return card_h + 14.0 * dp;
        }

        let swipe_x = if self.swipe_notif_key.as_deref() == Some(preview.primary_key.as_str()) {
            self.swipe_notif_offset_px
        } else if self.releasing_notif_key.as_deref() == Some(preview.primary_key.as_str()) {
            self.releasing_notif_offset
        } else {
            0.0
        };
        let threshold = (84.0 * dp).min(self.width * 0.28);
        let fade = (1.0 - (swipe_x.abs() / (self.width * 0.50))).clamp(0.22, 1.0);
        let cx = x + swipe_x;

        // Revealed horizontal swipe-to-dismiss cue behind card
        if swipe_x.abs() > 20.0 * dp {
            let cue = match lang {
                LocaleLang::Vi => "✕ Xoá",
                LocaleLang::En => "✕ Dismiss",
            };
            let cue_col = if swipe_x.abs() > threshold {
                cc.accent
            } else {
                with_alpha(cc.primary, 0.72)
            };
            if swipe_x > 0.0 {
                enc.text(x + 14.0 * dp, y + card_h * 0.5 + 4.5 * dp, 12.5 * dp, cue_col, 0, 2, 120.0 * dp, cue);
            } else {
                enc.text(x + w - 14.0 * dp, y + card_h * 0.5 + 4.5 * dp, 12.5 * dp, cue_col, 2, 2, 120.0 * dp, cue);
            }
        }

        let card_text_left = cx + 18.0 * dp;
        let card_primary = with_alpha(cc.primary, fade);
        let card_accent = with_alpha(cc.accent, fade);

        // Frosted / Liquid Glass notification card + subtle border + left accent bar
        let card_border = if cc.liquid_glass {
            with_alpha(0xFFFFFFFF, 0.34 * fade)
        } else {
            with_alpha(cc.accent, 0.45 * fade)
        };
        enc.round_rect(
            cx,
            y,
            w,
            card_h,
            14.0 * dp,
            with_alpha(cc.surface_elevated, cc.dialog_alpha * fade),
            card_border,
            1.0 * dp,
        );
        if cc.liquid_glass {
            enc.round_rect(
                cx + 1.5 * dp,
                y + 1.0 * dp,
                w - 3.0 * dp,
                (card_h * 0.44).max(12.0 * dp),
                12.5 * dp,
                with_alpha(0xFFFFFFFF, 0.08 * fade),
                0x00000000,
                0.0,
            );
        }
        enc.round_rect(
            cx + 8.0 * dp,
            y + 10.0 * dp,
            3.0 * dp,
            card_h - 20.0 * dp,
            1.5 * dp,
            card_accent,
            0,
            0.0,
        );

        // Text content (1 or 2 crisp lines)
        if let Some(l2) = line2 {
            enc.text(
                card_text_left,
                y + 21.5 * dp,
                13.2 * font_s * dp,
                card_primary,
                0,
                if line1_bold { 2 } else { 1 },
                text_w,
                &line1,
            );
            enc.text(
                card_text_left,
                y + 40.5 * dp,
                12.8 * font_s * dp,
                with_alpha(cc.primary, 0.90 * fade),
                0,
                1,
                text_w,
                &l2,
            );
        } else {
            enc.text(
                card_text_left,
                y + card_h * 0.5 + 4.8 * dp,
                13.2 * font_s * dp,
                card_primary,
                0,
                2,
                text_w,
                &line1,
            );
        }

        // Card tap target (opens full notification detail)
        self.hit_boxes.push(HitBox {
            rect: Rect { x: cx, y, w: (w - right_reserve).max(40.0 * dp), h: card_h },
            target: HitTarget::NotificationRow {
                key: preview.primary_key.clone(),
                package_name: preview.package_name.clone(),
            },
        });

        let cy = y + card_h * 0.5;
        let rx = cx + w - 10.0 * dp - dismiss_sz;

        // Dismiss circle button
        enc.circle(
            rx + dismiss_sz * 0.5,
            cy,
            dismiss_sz * 0.5,
            with_alpha(cc.primary, 0.14 * fade),
            0,
            0.0,
        );
        enc.text(
            rx + dismiss_sz * 0.5,
            cy + 4.5 * dp,
            12.0 * dp,
            card_primary,
            1,
            2,
            dismiss_sz,
            "✕",
        );
        self.hit_boxes.push(HitBox {
            rect: Rect { x: rx - 4.0 * dp, y, w: dismiss_sz + 10.0 * dp, h: card_h },
            target: HitTarget::NotificationDismiss {
                key: preview.primary_key.clone(),
            },
        });

        // Direct Reply chip
        if preview.can_reply {
            let reply_h = 26.0 * dp;
            let reply_x = rx - 8.0 * dp - reply_w;
            let reply_lbl = match lang {
                LocaleLang::Vi => "Trả lời",
                LocaleLang::En => "Reply",
            };
            enc.round_rect(
                reply_x,
                cy - reply_h * 0.5,
                reply_w,
                reply_h,
                13.0 * dp,
                with_alpha(cc.accent, 0.22 * fade),
                with_alpha(cc.accent, 0.65 * fade),
                1.0 * dp,
            );
            enc.text(
                reply_x + reply_w * 0.5,
                cy + 4.2 * dp,
                11.5 * dp,
                card_accent,
                1,
                2,
                reply_w - 4.0 * dp,
                reply_lbl,
            );
            self.hit_boxes.push(HitBox {
                rect: Rect { x: reply_x, y, w: reply_w, h: card_h },
                target: HitTarget::NotificationReply {
                    key: preview.primary_key.clone(),
                },
            });
        }

        card_h + 14.0 * dp
    }
}

fn wrap_two_lines(text: &str, max_chars: usize) -> (String, Option<String>) {
    let chars: Vec<char> = text.chars().collect();
    if chars.len() <= max_chars {
        return (text.to_string(), None);
    }
    let split_idx = chars[..=max_chars.min(chars.len() - 1)]
        .iter()
        .rposition(|c| c.is_whitespace())
        .unwrap_or(max_chars);
    let line1: String = chars[..split_idx].iter().collect::<String>().trim_end().to_string();
    let line2: String = chars[split_idx..].iter().collect::<String>().trim_start().to_string();
    if line2.is_empty() {
        (line1, None)
    } else {
        (line1, Some(line2))
    }
}

#[derive(Clone, Copy)]
struct CanvasColors {
    primary: u32,
    secondary: u32,
    accent: u32,
    accent_on: u32,
    badge: u32,
    surface: u32,
    surface_elevated: u32,
    dialog_alpha: f32,
    liquid_glass: bool,
    is_custom_synced: bool,
}

impl CanvasColors {
    fn from_palette(cfg: &LauncherConfig, palette: &ResolvedPalette) -> Self {
        let dialog_alpha = (1.0 - cfg.theme.dialog_transparency.clamp(0.0, 0.75)).clamp(0.25, 1.0);
        let liquid_glass = cfg.theme.liquid_glass;
        if cfg.theme.app_name_color != 0 {
            let synced = cfg.theme.app_name_color | 0xFF00_0000;
            let luma = crate::theme::relative_luminance(synced);
            let is_bright = luma > 0.42;
            Self {
                primary: synced,
                secondary: with_alpha(synced, 0.85),
                accent: synced,
                accent_on: if luma > 0.55 { 0xFF0F172A } else { 0xFFFFFFFF },
                badge: synced,
                surface: if is_bright { 0xCC12161F } else { 0xE6F8FAFC },
                surface_elevated: if is_bright { 0xDC181E2A } else { 0xF2FFFFFF },
                dialog_alpha,
                liquid_glass,
                is_custom_synced: true,
            }
        } else {
            Self {
                primary: palette.text_primary,
                secondary: palette.text_secondary,
                accent: palette.accent,
                accent_on: palette.accent_on,
                badge: palette.badge,
                surface: palette.surface,
                surface_elevated: palette.surface_elevated,
                dialog_alpha,
                liquid_glass,
                is_custom_synced: false,
            }
        }
    }
}

fn needs_light_shadow(argb: u32) -> bool {
    let r = (argb >> 16) & 0xFF;
    let g = (argb >> 8) & 0xFF;
    let b = argb & 0xFF;
    r + g + b > 260
}

fn draw_cloud_shape(enc: &mut FrameEncoder, cx: f32, cy: f32, s: f32, col: u32) {
    let base_w = s * 0.92;
    let base_h = s * 0.34;
    let base_y = cy + s * 0.04;
    enc.round_rect(cx - base_w * 0.5, base_y, base_w, base_h, base_h * 0.5, col, 0, 0.0);
    enc.circle(cx - s * 0.24, base_y + s * 0.03, s * 0.20, col, 0, 0.0);
    enc.circle(cx + s * 0.02, base_y - s * 0.08, s * 0.26, col, 0, 0.0);
    enc.circle(cx + s * 0.26, base_y + s * 0.05, s * 0.18, col, 0, 0.0);
}

fn draw_weather_icon_pass(enc: &mut FrameEncoder, x: f32, cy: f32, s: f32, code: i32, col: u32, dp: f32) {
    let cx = x + s * 0.5;
    let sw = (1.35 * dp).max(1.2);
    match code {
        0 => {
            // Clear sun: center disc + 8 crisp rays
            let r = s * 0.23;
            enc.circle(cx, cy, r, col, 0, 0.0);
            for i in 0..8 {
                let a = (i as f32) * std::f32::consts::FRAC_PI_4;
                let r1 = s * 0.33;
                let r2 = s * 0.46;
                enc.line(cx + a.cos() * r1, cy + a.sin() * r1, cx + a.cos() * r2, cy + a.sin() * r2, col, sw);
            }
        }
        1..=3 => {
            // Partly cloudy: peeking sun upper-right + foreground cloud lower-left
            let sun_col = with_alpha(col, 0.80);
            let sx = cx + s * 0.18;
            let sy = cy - s * 0.18;
            enc.circle(sx, sy, s * 0.18, sun_col, 0, 0.0);
            for deg in [-90.0f32, -40.0, 10.0] {
                let a = deg.to_radians();
                enc.line(
                    sx + a.cos() * s * 0.25,
                    sy + a.sin() * s * 0.25,
                    sx + a.cos() * s * 0.35,
                    sy + a.sin() * s * 0.35,
                    sun_col,
                    sw * 0.85,
                );
            }
            draw_cloud_shape(enc, cx - s * 0.08, cy + s * 0.05, s * 0.84, col);
        }
        45 | 48 => {
            // Fog: 3 staggered horizontal lines
            enc.line(cx - s * 0.38, cy - s * 0.20, cx + s * 0.34, cy - s * 0.20, col, sw * 1.1);
            enc.line(cx - s * 0.30, cy, cx + s * 0.40, cy, col, sw * 1.1);
            enc.line(cx - s * 0.40, cy + s * 0.20, cx + s * 0.28, cy + s * 0.20, col, sw * 1.1);
        }
        51..=67 | 80..=82 => {
            // Rain: upper cloud + 3 slanted raindrops
            draw_cloud_shape(enc, cx, cy - s * 0.16, s * 0.82, col);
            for dx in [-0.22f32, 0.02, 0.26] {
                let rx = cx + s * dx;
                enc.line(rx, cy + s * 0.20, rx - s * 0.09, cy + s * 0.42, col, sw);
            }
        }
        71..=77 | 85..=86 => {
            // Snow: upper cloud + 3 snowflake dots
            draw_cloud_shape(enc, cx, cy - s * 0.16, s * 0.82, col);
            for (dx, dy) in [(-0.22f32, 0.28f32), (0.02, 0.38), (0.24, 0.28)] {
                enc.circle(cx + s * dx, cy + s * dy, (s * 0.075).max(1.2), col, 0, 0.0);
            }
        }
        95..=99 => {
            // Thunderstorm: upper cloud + zigzag bolt
            draw_cloud_shape(enc, cx, cy - s * 0.18, s * 0.82, col);
            enc.line(cx + s * 0.05, cy + s * 0.14, cx - s * 0.10, cy + s * 0.30, col, sw * 1.05);
            enc.line(cx - s * 0.10, cy + s * 0.30, cx + s * 0.07, cy + s * 0.30, col, sw * 1.05);
            enc.line(cx + s * 0.07, cy + s * 0.30, cx - s * 0.07, cy + s * 0.48, col, sw * 1.05);
        }
        _ => {
            // Overcast cloud
            draw_cloud_shape(enc, cx, cy, s * 0.90, col);
        }
    }
}

fn draw_weather_icon(enc: &mut FrameEncoder, x: f32, cy: f32, s: f32, code: i32, col: u32, dp: f32) {
    if needs_light_shadow(col) {
        draw_weather_icon_pass(enc, x, cy + 1.0 * dp, s, code, 0x5800_0000, dp);
    }
    draw_weather_icon_pass(enc, x, cy, s, code, col, dp);
}

fn draw_charging_bolt_pass(enc: &mut FrameEncoder, cx: f32, cy: f32, h: f32, col: u32, dp: f32) {
    let sw = (1.35 * dp).max(1.1);
    enc.line(cx + h * 0.12, cy - h * 0.48, cx - h * 0.24, cy + h * 0.03, col, sw);
    enc.line(cx - h * 0.24, cy + h * 0.03, cx + h * 0.22, cy + h * 0.03, col, sw);
    enc.line(cx + h * 0.22, cy + h * 0.03, cx - h * 0.12, cy + h * 0.48, col, sw);
}

fn draw_charging_bolt(enc: &mut FrameEncoder, cx: f32, cy: f32, h: f32, col: u32, dp: f32) {
    if needs_light_shadow(col) {
        draw_charging_bolt_pass(enc, cx, cy + 1.0 * dp, h, 0x5800_0000, dp);
    }
    draw_charging_bolt_pass(enc, cx, cy, h, col, dp);
}

pub fn weather_glyph(code: i32) -> &'static str {
    match code {
        0 => "☀",
        1..=3 => "⛅",
        45 | 48 => "🌫",
        51..=67 | 80..=82 => "🌧",
        71..=77 | 85..=86 => "❄",
        95..=99 => "⛈",
        _ => "☁",
    }
}

/// Compact little-endian binary command stream decoded directly by Android's Canvas renderer.
pub struct FrameEncoder {
    buf: Vec<u8>,
    cmd_count: u32,
}

impl FrameEncoder {
    pub fn new() -> Self {
        let mut buf = Vec::with_capacity(4096);
        // Reserve 26-byte header:
        // [0]: animating (u8)
        // [1]: has_widget (u8)
        // [2..18]: widget x,y,w,h (4x f32)
        // [18..22]: active_widget_idx (i32)
        // [22..26]: cmd_count (u32)
        buf.resize(26, 0);
        Self { buf, cmd_count: 0 }
    }

    fn push_f32(&mut self, v: f32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    fn push_u32(&mut self, v: u32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }
    fn push_u16(&mut self, v: u16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn fill_rect(&mut self, x: f32, y: f32, w: f32, h: f32, argb: u32) {
        self.buf.push(1);
        self.push_f32(x);
        self.push_f32(y);
        self.push_f32(w);
        self.push_f32(h);
        self.push_u32(argb);
        self.cmd_count += 1;
    }

    #[allow(clippy::too_many_arguments)]
    pub fn round_rect(&mut self, x: f32, y: f32, w: f32, h: f32, rx: f32, fill: u32, stroke: u32, stroke_w: f32) {
        self.buf.push(2);
        self.push_f32(x);
        self.push_f32(y);
        self.push_f32(w);
        self.push_f32(h);
        self.push_f32(rx);
        self.push_u32(fill);
        self.push_u32(stroke);
        self.push_f32(stroke_w);
        self.cmd_count += 1;
    }

    pub fn circle(&mut self, cx: f32, cy: f32, r: f32, fill: u32, stroke: u32, stroke_w: f32) {
        self.buf.push(3);
        self.push_f32(cx);
        self.push_f32(cy);
        self.push_f32(r);
        self.push_u32(fill);
        self.push_u32(stroke);
        self.push_f32(stroke_w);
        self.cmd_count += 1;
    }

    pub fn line(&mut self, x1: f32, y1: f32, x2: f32, y2: f32, argb: u32, stroke_w: f32) {
        self.buf.push(4);
        self.push_f32(x1);
        self.push_f32(y1);
        self.push_f32(x2);
        self.push_f32(y2);
        self.push_u32(argb);
        self.push_f32(stroke_w);
        self.cmd_count += 1;
    }

    #[allow(clippy::too_many_arguments)]
    pub fn text(&mut self, x: f32, y: f32, size_px: f32, argb: u32, align: u8, weight: u8, max_w: f32, text: &str) {
        let bytes = text.as_bytes();
        let len = bytes.len().min(u16::MAX as usize);
        self.buf.push(5);
        self.push_f32(x);
        self.push_f32(y);
        self.push_f32(size_px);
        self.push_u32(argb);
        self.buf.push(align);
        self.buf.push(weight);
        self.push_f32(max_w);
        self.push_u16(len as u16);
        self.buf.extend_from_slice(&bytes[..len]);
        self.cmd_count += 1;
    }

    pub fn app_icon(&mut self, x: f32, y: f32, size_px: f32, alpha: u8, pkg: &str) {
        let bytes = pkg.as_bytes();
        let len = bytes.len().min(u16::MAX as usize);
        self.buf.push(6);
        self.push_f32(x);
        self.push_f32(y);
        self.push_f32(size_px);
        self.buf.push(alpha);
        self.push_u16(len as u16);
        self.buf.extend_from_slice(&bytes[..len]);
        self.cmd_count += 1;
    }

    pub fn push_layer(&mut self, alpha: f32, tx: f32, ty: f32, scale: f32, pivot_x: f32, pivot_y: f32) {
        self.buf.push(7);
        self.push_f32(alpha);
        self.push_f32(tx);
        self.push_f32(ty);
        self.push_f32(scale);
        self.push_f32(pivot_x);
        self.push_f32(pivot_y);
        self.cmd_count += 1;
    }

    pub fn pop_layer(&mut self) {
        self.buf.push(8);
        self.cmd_count += 1;
    }

    pub fn finish(mut self, animating: bool) -> Vec<u8> {
        self.buf[0] = if animating { 1 } else { 0 };
        self.buf[22..26].copy_from_slice(&self.cmd_count.to_le_bytes());
        self.buf
    }
}
