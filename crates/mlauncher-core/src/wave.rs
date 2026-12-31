use crate::model::AppInfo;
use crate::search::fold_diacritics;
use std::collections::{HashMap, HashSet};

pub const SPECIAL_FAVORITES: char = '★';
pub const SPECIAL_NUMERIC: char = '#';
pub const SPECIAL_SEARCH: char = '⌕';

#[derive(Debug, Clone, PartialEq)]
pub struct WaveSlot {
    pub letter: char,
    pub center_x: f32,
    pub center_y: f32,
    pub wave_x_offset: f32,
    pub scale: f32,
    pub alpha: f32,
    pub is_active: bool,
}

#[derive(Debug, Clone)]
pub struct AppListSection {
    pub letter: char,
    pub entries: Vec<AppListEntry>,
}

#[derive(Debug, Clone, PartialEq)]
pub enum AppListEntry {
    App {
        package_name: String,
        activity_name: String,
        display_name: String,
        usage_score: u32,
    },
}

/// Computes M Launcher's signature Gaussian wave alphabet layout & spring animation.
#[derive(Debug, Clone)]
pub struct WaveAlphabetEngine {
    pub letters: Vec<char>,
    pub active_touch_y: Option<f32>,
    pub smoothed_touch_y: f32,
    pub wave_intensity: f32, // 0.0 -> 1.0 spring-interpolated
    pub bubble_scale: f32,   // 0.0 -> 1.0 bouncy tactile bubble spring
    bubble_vel: f32,
    pub active_letter: Option<char>,
    pub bar_top: f32,
    pub bar_bottom: f32,
    pub bar_anchor_x: f32,
    pub left_handed: bool,
}

impl Default for WaveAlphabetEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl WaveAlphabetEngine {
    pub fn new() -> Self {
        Self {
            letters: Self::default_letters(),
            active_touch_y: None,
            smoothed_touch_y: 0.0,
            wave_intensity: 0.0,
            bubble_scale: 0.0,
            bubble_vel: 0.0,
            active_letter: None,
            bar_top: 120.0,
            bar_bottom: 700.0,
            bar_anchor_x: 340.0,
            left_handed: false,
        }
    }

    pub fn default_letters() -> Vec<char> {
        let mut v = Vec::with_capacity(28);
        v.push(SPECIAL_FAVORITES);
        for c in 'A'..='Z' {
            v.push(c);
        }
        v.push(SPECIAL_NUMERIC);
        v
    }

    pub fn rebuild_available_letters(&mut self, sections: &[AppListSection]) {
        let mut v = Vec::with_capacity(sections.len() + 1);
        v.push(SPECIAL_FAVORITES);
        for sec in sections {
            if !v.contains(&sec.letter) {
                v.push(sec.letter);
            }
        }
        self.letters = v;
    }

    pub fn update_geometry(&mut self, screen_w: f32, top: f32, bottom: f32, dp: f32, left_handed: bool) {
        self.bar_top = top;
        self.bar_bottom = bottom.max(top + 100.0);
        self.left_handed = left_handed;
        self.bar_anchor_x = if left_handed {
            22.0 * dp
        } else {
            screen_w - 22.0 * dp
        };
    }

    pub fn is_in_hit_zone(&self, x: f32, y: f32, dp: f32) -> bool {
        let hit_width = 44.0 * dp;
        let in_y = y >= (self.bar_top - 24.0 * dp) && y <= (self.bar_bottom + 24.0 * dp);
        if !in_y {
            return false;
        }
        if self.left_handed {
            x <= hit_width
        } else {
            x >= (self.bar_anchor_x - (hit_width - 22.0 * dp))
        }
    }

    /// Returns `Some(letter)` if the active letter changed (so caller triggers haptic tick).
    pub fn on_touch(&mut self, y: f32) -> Option<char> {
        let clamped = y.clamp(self.bar_top, self.bar_bottom);
        if self.active_touch_y.is_none() {
            self.smoothed_touch_y = clamped;
        }
        self.active_touch_y = Some(clamped);
        let idx = self.letter_index_for_y(clamped);
        let next = self.letters.get(idx).copied();
        if next != self.active_letter {
            self.active_letter = next;
            return next;
        }
        None
    }

    pub fn on_release(&mut self) {
        self.active_touch_y = None;
    }

    /// Advances spring smoothing; returns true if more animation frames are needed.
    pub fn step(&mut self, dt_sec: f32) -> bool {
        let dt = dt_sec.clamp(0.001, 0.05);
        let touching = self.active_touch_y.is_some();
        let target_intensity = if touching { 1.0 } else { 0.0 };
        let speed = if touching { 20.0 } else { 10.5 };
        let factor = 1.0 - (-speed * dt).exp();
        self.wave_intensity += (target_intensity - self.wave_intensity) * factor;

        let target_bubble = if touching { 1.0 } else { 0.0 };
        let acc = (target_bubble - self.bubble_scale) * 380.0 - self.bubble_vel * 30.0;
        self.bubble_vel += acc * dt;
        self.bubble_scale = (self.bubble_scale + self.bubble_vel * dt).max(0.0);

        if let Some(ty) = self.active_touch_y {
            let y_factor = 1.0 - (-24.0 * dt).exp();
            self.smoothed_touch_y += (ty - self.smoothed_touch_y) * y_factor;
        }

        let wave_done = (self.wave_intensity - target_intensity).abs() < 0.004;
        if wave_done {
            self.wave_intensity = target_intensity;
        }
        let bubble_done = (self.bubble_scale - target_bubble).abs() < 0.003 && self.bubble_vel.abs() < 0.02;
        if bubble_done {
            self.bubble_scale = target_bubble;
            self.bubble_vel = 0.0;
        }

        if wave_done && bubble_done {
            if self.wave_intensity == 0.0 && self.bubble_scale == 0.0 {
                self.active_letter = None;
            }
            false
        } else {
            true
        }
    }

    pub fn letter_index_for_y(&self, y: f32) -> usize {
        if self.letters.is_empty() {
            return 0;
        }
        let span = (self.bar_bottom - self.bar_top).max(1.0);
        let norm = ((y - self.bar_top) / span).clamp(0.0, 0.9999);
        ((norm * self.letters.len() as f32) as usize).min(self.letters.len() - 1)
    }

    pub fn compute_slots(&self, dp: f32, base_alpha: f32) -> Vec<WaveSlot> {
        let count = self.letters.len();
        if count == 0 {
            return Vec::new();
        }
        let span = (self.bar_bottom - self.bar_top).max(1.0);
        let step_y = span / count as f32;
        let sigma = 56.0 * dp;
        let amplitude = 48.0 * dp;
        let dir = if self.left_handed { 1.0 } else { -1.0 };

        let mut slots = Vec::with_capacity(count);
        for (i, &ch) in self.letters.iter().enumerate() {
            let cy = self.bar_top + (i as f32 + 0.5) * step_y;
            let dist = cy - self.smoothed_touch_y;
            let gauss = (-(dist * dist) / (2.0 * sigma * sigma)).exp();
            let wave = gauss * self.wave_intensity;
            let x_off = dir * amplitude * wave;
            let scale = 1.0 + 0.78 * wave;
            let is_active = self.active_letter == Some(ch) && self.wave_intensity > 0.05;
            let alpha = (base_alpha + (1.0 - base_alpha) * wave).clamp(0.0, 1.0);
            slots.push(WaveSlot {
                letter: ch,
                center_x: self.bar_anchor_x + x_off,
                center_y: cy,
                wave_x_offset: x_off,
                scale,
                alpha,
                is_active,
            });
        }
        slots
    }
}

pub fn section_letter_for_name(name: &str) -> char {
    let folded = fold_diacritics(name);
    for ch in folded.chars() {
        if ch.is_ascii_alphabetic() {
            return ch.to_ascii_uppercase();
        }
        if ch.is_ascii_digit() {
            return SPECIAL_NUMERIC;
        }
    }
    SPECIAL_NUMERIC
}

/// Builds M Launcher's alphabetical sections with optional Smart Sort by usage within each letter.
pub fn build_app_sections(
    apps: &[AppInfo],
    hidden_apps: &HashSet<String>,
    usage_scores: &HashMap<String, u32>,
    smart_sort: bool,
) -> Vec<AppListSection> {
    let mut map: HashMap<char, Vec<AppListEntry>> = HashMap::new();

    for app in apps {
        if hidden_apps.contains(&app.package_name) {
            continue;
        }
        let name = app.display_name().to_string();
        let letter = section_letter_for_name(&name);
        let score = usage_scores.get(&app.package_name).copied().unwrap_or(0);
        map.entry(letter).or_default().push(AppListEntry::App {
            package_name: app.package_name.clone(),
            activity_name: app.activity_name.clone(),
            display_name: name,
            usage_score: score,
        });
    }

    let mut keys: Vec<char> = map.keys().copied().collect();
    keys.sort_by(|a, b| {
        if *a == SPECIAL_NUMERIC && *b != SPECIAL_NUMERIC {
            std::cmp::Ordering::Greater
        } else if *b == SPECIAL_NUMERIC && *a != SPECIAL_NUMERIC {
            std::cmp::Ordering::Less
        } else {
            a.cmp(b)
        }
    });

    keys.into_iter()
        .map(|letter| {
            let mut entries = map.remove(&letter).unwrap_or_default();
            entries.sort_by(|a, b| {
                if smart_sort {
                    let sa = match a {
                        AppListEntry::App { usage_score, .. } => *usage_score,
                    };
                    let sb = match b {
                        AppListEntry::App { usage_score, .. } => *usage_score,
                    };
                    if sa != sb {
                        return sb.cmp(&sa);
                    }
                }
                let na = match a {
                    AppListEntry::App { display_name, .. } => fold_diacritics(display_name),
                };
                let nb = match b {
                    AppListEntry::App { display_name, .. } => fold_diacritics(display_name),
                };
                na.cmp(&nb)
            });
            AppListSection { letter, entries }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_wave_curve_magnification_and_displacement() {
        let mut wave = WaveAlphabetEngine::new();
        wave.update_geometry(1080.0, 200.0, 2000.0, 3.0, false);
        let changed = wave.on_touch(1100.0);
        assert!(changed.is_some());
        for _ in 0..30 {
            wave.step(0.016);
        }
        let slots = wave.compute_slots(3.0, 0.7);
        let active = slots.iter().find(|s| s.is_active).expect("active slot");
        assert!(active.scale > 1.5, "active letter should magnify");
        assert!(active.wave_x_offset < -80.0, "right-handed wave curves left");
    }

    #[test]
    fn test_vietnamese_section_letter_and_smart_sort() {
        assert_eq!(section_letter_for_name("Điện thoại"), 'D');
        assert_eq!(section_letter_for_name("Ảnh"), 'A');
        assert_eq!(section_letter_for_name("1Password"), '#');

        let apps = vec![
            AppInfo {
                package_name: "com.alpha".into(),
                activity_name: String::new(),
                label: "Alpha".into(),
                custom_label: None,
                is_music_app: false,
                dominant_color: 0,
                install_time_ms: 0,
            },
            AppInfo {
                package_name: "com.atlas".into(),
                activity_name: String::new(),
                label: "Atlas".into(),
                custom_label: None,
                is_music_app: false,
                dominant_color: 0,
                install_time_ms: 0,
            },
        ];
        let mut usage = HashMap::new();
        usage.insert("com.atlas".into(), 25);
        let sections = build_app_sections(&apps, &HashSet::new(), &usage, true);
        assert_eq!(sections.len(), 1);
        match &sections[0].entries[0] {
            AppListEntry::App { package_name, .. } => assert_eq!(package_name, "com.atlas"),
        }
    }
}
