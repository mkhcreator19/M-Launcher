use crate::model::{ThemeConfig, ThemePreset};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq)]
pub struct ResolvedPalette {
    pub bg_scrim: u32,
    pub surface: u32,
    pub surface_elevated: u32,
    pub text_primary: u32,
    pub text_secondary: u32,
    pub accent: u32,
    pub accent_on: u32,
    pub divider: u32,
    pub badge: u32,
}

pub fn relative_luminance(argb: u32) -> f32 {
    let r = ((argb >> 16) & 0xFF) as f32 / 255.0;
    let g = ((argb >> 8) & 0xFF) as f32 / 255.0;
    let b = (argb & 0xFF) as f32 / 255.0;
    0.2126 * r + 0.7152 * g + 0.0722 * b
}

pub fn with_alpha(argb: u32, alpha: f32) -> u32 {
    let a = (alpha.clamp(0.0, 1.0) * 255.0).round() as u32;
    (a << 24) | (argb & 0x00FF_FFFF)
}

pub fn resolve_palette(cfg: &ThemeConfig, wallpaper_primary: u32, wallpaper_is_dark: bool) -> ResolvedPalette {
    let dim = cfg.wallpaper_dim_alpha.clamp(0.0, 0.85);
    let mut pal = match cfg.preset {
        ThemePreset::PitchBlackOled => ResolvedPalette {
            bg_scrim: 0xF0000000,
            surface: 0xEB0A0A0C,
            surface_elevated: 0xF5141418,
            text_primary: 0xFFF5F7FA,
            text_secondary: 0xB8C4CCD6,
            accent: 0xFF7DD3FC,
            accent_on: 0xFF04131C,
            divider: 0x26FFFFFF,
            badge: 0xFF38BDF8,
        },
        ThemePreset::NordFrost => ResolvedPalette {
            bg_scrim: with_alpha(0xFF1A202C, dim.max(0.32)),
            surface: 0xE62E3440,
            surface_elevated: 0xF23B4252,
            text_primary: 0xFFECEFF4,
            text_secondary: 0xC8D8DEE9,
            accent: 0xFF88C0D0,
            accent_on: 0xFF1D232C,
            divider: 0x2EECEFF4,
            badge: 0xFF81A1C1,
        },
        ThemePreset::SakuraPastel => ResolvedPalette {
            bg_scrim: with_alpha(0xFF281822, dim.max(0.28)),
            surface: 0xE835202E,
            surface_elevated: 0xF2472B3E,
            text_primary: 0xFFFFF0F5,
            text_secondary: 0xCCF5C8D8,
            accent: 0xFFF9A8D4,
            accent_on: 0xFF3A1026,
            divider: 0x2EFFE4EF,
            badge: 0xFFF472B6,
        },
        ThemePreset::ForestCalm => ResolvedPalette {
            bg_scrim: with_alpha(0xFF0F1F18, dim.max(0.30)),
            surface: 0xE8162B22,
            surface_elevated: 0xF21F3B2E,
            text_primary: 0xFFECFDF5,
            text_secondary: 0xC4A7F3D0,
            accent: 0xFF6EE7B7,
            accent_on: 0xFF06281D,
            divider: 0x2ED1FAE5,
            badge: 0xFF34D399,
        },
        ThemePreset::AmberSunset => ResolvedPalette {
            bg_scrim: with_alpha(0xFF24160E, dim.max(0.30)),
            surface: 0xE8331E12,
            surface_elevated: 0xF2452919,
            text_primary: 0xFFFFF7ED,
            text_secondary: 0xCCFCD9B6,
            accent: 0xFFFBBF24,
            accent_on: 0xFF2D1604,
            divider: 0x2EFFE8CC,
            badge: 0xFFF59E0B,
        },
        ThemePreset::MLauncherPure | ThemePreset::AutoWallpaper => {
            let accent = if cfg.preset == ThemePreset::AutoWallpaper && wallpaper_primary != 0 {
                boost_saturation_for_accent(wallpaper_primary)
            } else {
                cfg.custom_accent
            };
            let use_light_text = if cfg.auto_text_color {
                wallpaper_is_dark || dim >= 0.25
            } else {
                cfg.dark_mode
            };
            let bg_scrim = if cfg.pitch_black {
                0xEE000000
            } else if use_light_text {
                with_alpha(0xFF0B0E14, dim)
            } else {
                with_alpha(0xFFF4F6FA, dim * 0.7)
            };
            let (surface, surface_elevated, text_primary, text_secondary, divider) = if use_light_text {
                (0xE8161B24, 0xF2202735, 0xFFF8FAFC, 0xC4CBD5E1, 0x26FFFFFF)
            } else {
                (0xECFFFFFF, 0xF5F1F5F9, 0xFF0F172A, 0xB8334155, 0x260F172A)
            };
            let accent_on = if relative_luminance(accent) > 0.55 {
                0xFF0F172A
            } else {
                0xFFFFFFFF
            };
            ResolvedPalette {
                bg_scrim,
                surface,
                surface_elevated,
                text_primary,
                text_secondary,
                accent,
                accent_on,
                divider,
                badge: accent,
            }
        }
    };
    if cfg.app_name_color != 0 {
        let synced = cfg.app_name_color | 0xFF00_0000;
        pal.accent = synced;
        pal.badge = synced;
        pal.accent_on = if relative_luminance(synced) > 0.55 {
            0xFF0F172A
        } else {
            0xFFFFFFFF
        };
    }
    pal
}

fn boost_saturation_for_accent(argb: u32) -> u32 {
    let r = ((argb >> 16) & 0xFF) as f32;
    let g = ((argb >> 8) & 0xFF) as f32;
    let b = (argb & 0xFF) as f32;
    let avg = (r + g + b) / 3.0;
    let nr = (avg + (r - avg) * 1.35 + 22.0).clamp(60.0, 255.0) as u32;
    let ng = (avg + (g - avg) * 1.35 + 22.0).clamp(60.0, 255.0) as u32;
    let nb = (avg + (b - avg) * 1.35 + 22.0).clamp(60.0, 255.0) as u32;
    0xFF00_0000 | (nr << 16) | (ng << 8) | nb
}

/// Extracts dominant vibrant ARGB color from raw RGBA8888 icon pixels (computed in Rust).
pub fn extract_dominant_color_rgba(rgba: &[u8]) -> u32 {
    let mut r_sum = 0f64;
    let mut g_sum = 0f64;
    let mut b_sum = 0f64;
    let mut w_sum = 0f64;

    for px in rgba.chunks_exact(4) {
        let (r, g, b, a) = (px[0] as f64, px[1] as f64, px[2] as f64, px[3] as f64);
        if a < 120.0 {
            continue;
        }
        let max_c = r.max(g).max(b);
        let min_c = r.min(g).min(b);
        let sat = if max_c > 1.0 { (max_c - min_c) / max_c } else { 0.0 };
        // Prefer vibrant non-gray pixels
        let weight = (a / 255.0) * (0.25 + sat * sat * 4.0);
        r_sum += r * weight;
        g_sum += g * weight;
        b_sum += b * weight;
        w_sum += weight;
    }

    if w_sum <= 0.01 {
        return 0xFF64B5F6;
    }
    let r = (r_sum / w_sum).round().clamp(40.0, 255.0) as u32;
    let g = (g_sum / w_sum).round().clamp(40.0, 255.0) as u32;
    let b = (b_sum / w_sum).round().clamp(40.0, 255.0) as u32;
    0xFF00_0000 | (r << 16) | (g << 8) | b
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_dominant_color_and_palette() {
        let mut src = Vec::new();
        for _ in 0..16 {
            src.extend_from_slice(&[20, 210, 120, 255]);
        }
        let dom = extract_dominant_color_rgba(&src);
        assert_eq!((dom >> 8) & 0xFF, 210);
        let cfg = ThemeConfig::default();
        let pal = resolve_palette(&cfg, dom, true);
        assert_ne!(pal.accent, 0);
    }
}
