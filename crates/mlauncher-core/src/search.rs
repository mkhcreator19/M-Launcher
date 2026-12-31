use crate::model::{AppInfo, ContactItem, SearchEngine, ShortcutItem};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(tag = "kind")]
pub enum SearchResultItem {
    Calculator {
        expression: String,
        result: String,
    },
    App {
        package_name: String,
        activity_name: String,
        label: String,
        score: i32,
        is_hidden: bool,
    },
    Shortcut {
        id: String,
        package_name: String,
        label: String,
        score: i32,
    },
    Contact {
        id: String,
        name: String,
        phone: String,
        score: i32,
    },
    WebSearch {
        engine_name: String,
        query: String,
        url: String,
    },
}

/// Folds Latin + Vietnamese diacritics to lowercase ASCII for fast intuitive search.
pub fn fold_diacritics(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        let lower = ch.to_lowercase().next().unwrap_or(ch);
        let mapped = match lower {
            'à' | 'á' | 'ạ' | 'ả' | 'ã' | 'â' | 'ầ' | 'ấ' | 'ậ' | 'ẩ' | 'ẫ' | 'ă' | 'ằ' | 'ắ'
            | 'ặ' | 'ẳ' | 'ẵ' | 'ä' | 'å' | 'ā' => 'a',
            'è' | 'é' | 'ẹ' | 'ẻ' | 'ẽ' | 'ê' | 'ề' | 'ế' | 'ệ' | 'ể' | 'ễ' | 'ë' | 'ē' => 'e',
            'ì' | 'í' | 'ị' | 'ỉ' | 'ĩ' | 'ï' | 'ī' => 'i',
            'ò' | 'ó' | 'ọ' | 'ỏ' | 'õ' | 'ô' | 'ồ' | 'ố' | 'ộ' | 'ổ' | 'ỗ' | 'ơ' | 'ờ' | 'ớ'
            | 'ợ' | 'ở' | 'ỡ' | 'ö' | 'ø' | 'ō' => 'o',
            'ù' | 'ú' | 'ụ' | 'ủ' | 'ũ' | 'ư' | 'ừ' | 'ứ' | 'ự' | 'ử' | 'ữ' | 'ü' | 'ū' => 'u',
            'ỳ' | 'ý' | 'ỵ' | 'ỷ' | 'ỹ' | 'ÿ' => 'y',
            'đ' => 'd',
            'ñ' => 'n',
            'ç' => 'c',
            _ => lower,
        };
        out.push(mapped);
    }
    out
}

/// Scores how well `query` matches `target`. Higher = better; None = no match.
pub fn fuzzy_score(query: &str, target: &str) -> Option<i32> {
    let q = fold_diacritics(query.trim());
    if q.is_empty() {
        return Some(0);
    }
    let t = fold_diacritics(target);
    if t == q {
        return Some(1000);
    }
    if t.starts_with(&q) {
        return Some(850 - (t.len() as i32 - q.len() as i32).min(100));
    }
    // Word-start substring match
    if let Some(pos) = t.find(&q) {
        let at_word_boundary = pos == 0
            || t.as_bytes()
                .get(pos.saturating_sub(1))
                .map(|b| !b.is_ascii_alphanumeric())
                .unwrap_or(false);
        if at_word_boundary {
            return Some(700 - pos as i32);
        }
        return Some(520 - pos as i32);
    }
    // Acronym match ("yt" -> "YouTube", "zl" -> "Zalo", "gm" -> "Google Maps")
    let initials: String = t
        .split(|c: char| !c.is_alphanumeric())
        .filter_map(|w| w.chars().next())
        .collect();
    if initials.starts_with(&q) {
        return Some(620);
    }
    // Ordered subsequence match
    let mut t_chars = t.chars().enumerate();
    let mut last_idx = 0usize;
    let mut streak = 0i32;
    let mut score = 300i32;
    for qc in q.chars() {
        let mut found = false;
        for (idx, tc) in t_chars.by_ref() {
            if tc == qc {
                if idx == last_idx + 1 {
                    streak += 1;
                    score += 18 + streak * 6;
                } else {
                    streak = 0;
                    score -= (idx.saturating_sub(last_idx) as i32).min(20);
                }
                last_idx = idx;
                found = true;
                break;
            }
        }
        if !found {
            return None;
        }
    }
    Some(score.max(10))
}

/// Evaluates math expressions and unit conversions ("25*4+10", "20% of 450", "10km to mi", "30c to f").
pub fn evaluate_instant_answer(raw: &str) -> Option<(String, String)> {
    let s = raw.trim();
    if s.is_empty() {
        return None;
    }
    if let Some(conv) = evaluate_unit_conversion(s) {
        return Some((s.to_string(), conv));
    }
    if let Some(pct) = evaluate_percentage_of(s) {
        return Some((s.to_string(), format_number(pct)));
    }
    // Only evaluate as calculator if it contains at least one operator or function
    let has_op = s.contains('+')
        || s.contains('-')
        || s.contains('*')
        || s.contains('/')
        || s.contains('^')
        || s.contains('×')
        || s.contains('÷')
        || s.to_lowercase().starts_with("sqrt(");
    if !has_op {
        return None;
    }
    let normalized = s.replace('×', "*").replace('÷', "/").replace(',', "");
    let mut parser = MathParser::new(&normalized);
    let val = parser.parse_expr()?;
    parser.skip_ws();
    if parser.pos != parser.bytes.len() || !val.is_finite() {
        return None;
    }
    Some((s.to_string(), format_number(val)))
}

fn format_number(v: f64) -> String {
    if (v - v.round()).abs() < 1e-9 && v.abs() < 1e15 {
        format!("{}", v.round() as i64)
    } else {
        let s = format!("{:.6}", v);
        s.trim_end_matches('0').trim_end_matches('.').to_string()
    }
}

fn evaluate_percentage_of(s: &str) -> Option<f64> {
    let lower = s.to_lowercase();
    let idx = lower.find("% of ")?;
    let lhs: f64 = lower[..idx].trim().parse().ok()?;
    let rhs: f64 = lower[idx + 5..].trim().parse().ok()?;
    Some((lhs / 100.0) * rhs)
}

fn evaluate_unit_conversion(s: &str) -> Option<String> {
    let lower = s.to_lowercase();
    let parts: Vec<&str> = if lower.contains(" to ") {
        lower.splitn(2, " to ").collect()
    } else if lower.contains(" in ") {
        lower.splitn(2, " in ").collect()
    } else {
        return None;
    };
    if parts.len() != 2 {
        return None;
    }
    let lhs = parts[0].trim();
    let to_unit = parts[1].trim();
    let num_end = lhs
        .find(|c: char| !(c.is_ascii_digit() || c == '.' || c == '-'))
        .unwrap_or(lhs.len());
    if num_end == 0 {
        return None;
    }
    let val: f64 = lhs[..num_end].trim().parse().ok()?;
    let from_unit = lhs[num_end..].trim();
    let (res, label) = convert_units(val, from_unit, to_unit)?;
    Some(format!("{} {}", format_number(res), label))
}

fn convert_units(val: f64, from: &str, to: &str) -> Option<(f64, &'static str)> {
    // Temperature
    match (from, to) {
        ("c" | "°c" | "celsius", "f" | "°f" | "fahrenheit") => return Some((val * 9.0 / 5.0 + 32.0, "°F")),
        ("f" | "°f" | "fahrenheit", "c" | "°c" | "celsius") => return Some(((val - 32.0) * 5.0 / 9.0, "°C")),
        ("c" | "°c" | "celsius", "k" | "kelvin") => return Some((val + 273.15, "K")),
        ("k" | "kelvin", "c" | "°c" | "celsius") => return Some((val - 273.15, "°C")),
        _ => {}
    }
    // Length (meters)
    let len = |u: &str| -> Option<(f64, &'static str)> {
        match u {
            "km" | "kilometer" | "kilometers" => Some((1000.0, "km")),
            "m" | "meter" | "meters" => Some((1.0, "m")),
            "cm" => Some((0.01, "cm")),
            "mm" => Some((0.001, "mm")),
            "mi" | "mile" | "miles" => Some((1609.344, "mi")),
            "ft" | "feet" | "foot" => Some((0.3048, "ft")),
            "in" | "inch" | "inches" => Some((0.0254, "in")),
            _ => None,
        }
    };
    if let (Some((f_mul, _)), Some((t_mul, t_lbl))) = (len(from), len(to)) {
        return Some((val * f_mul / t_mul, t_lbl));
    }
    // Mass (grams)
    let mass = |u: &str| -> Option<(f64, &'static str)> {
        match u {
            "kg" => Some((1000.0, "kg")),
            "g" => Some((1.0, "g")),
            "lb" | "lbs" => Some((453.59237, "lb")),
            "oz" => Some((28.349523125, "oz")),
            _ => None,
        }
    };
    if let (Some((f_mul, _)), Some((t_mul, t_lbl))) = (mass(from), mass(to)) {
        return Some((val * f_mul / t_mul, t_lbl));
    }
    // Data (bytes)
    let data = |u: &str| -> Option<(f64, &'static str)> {
        match u {
            "kb" => Some((1024.0, "KB")),
            "mb" => Some((1024.0 * 1024.0, "MB")),
            "gb" => Some((1024.0 * 1024.0 * 1024.0, "GB")),
            "tb" => Some((1024.0_f64.powi(4), "TB")),
            _ => None,
        }
    };
    if let (Some((f_mul, _)), Some((t_mul, t_lbl))) = (data(from), data(to)) {
        return Some((val * f_mul / t_mul, t_lbl));
    }
    None
}

struct MathParser<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> MathParser<'a> {
    fn new(s: &'a str) -> Self {
        Self { bytes: s.as_bytes(), pos: 0 }
    }
    fn skip_ws(&mut self) {
        while self.pos < self.bytes.len() && self.bytes[self.pos].is_ascii_whitespace() {
            self.pos += 1;
        }
    }
    fn peek(&self) -> Option<u8> {
        self.bytes.get(self.pos).copied()
    }
    fn parse_expr(&mut self) -> Option<f64> {
        let mut left = self.parse_term()?;
        loop {
            self.skip_ws();
            match self.peek() {
                Some(b'+') => {
                    self.pos += 1;
                    left += self.parse_term()?;
                }
                Some(b'-') => {
                    self.pos += 1;
                    left -= self.parse_term()?;
                }
                _ => break,
            }
        }
        Some(left)
    }
    fn parse_term(&mut self) -> Option<f64> {
        let mut left = self.parse_power()?;
        loop {
            self.skip_ws();
            match self.peek() {
                Some(b'*') => {
                    self.pos += 1;
                    left *= self.parse_power()?;
                }
                Some(b'/') => {
                    self.pos += 1;
                    let r = self.parse_power()?;
                    if r == 0.0 {
                        return None;
                    }
                    left /= r;
                }
                Some(b'%') => {
                    self.pos += 1;
                    let r = self.parse_power()?;
                    if r == 0.0 {
                        return None;
                    }
                    left %= r;
                }
                _ => break,
            }
        }
        Some(left)
    }
    fn parse_power(&mut self) -> Option<f64> {
        let base = self.parse_unary()?;
        self.skip_ws();
        if self.peek() == Some(b'^') {
            self.pos += 1;
            let exp = self.parse_power()?;
            return Some(base.powf(exp));
        }
        Some(base)
    }
    fn parse_unary(&mut self) -> Option<f64> {
        self.skip_ws();
        match self.peek() {
            Some(b'-') => {
                self.pos += 1;
                Some(-self.parse_unary()?)
            }
            Some(b'+') => {
                self.pos += 1;
                self.parse_unary()
            }
            _ => self.parse_primary(),
        }
    }
    fn parse_primary(&mut self) -> Option<f64> {
        self.skip_ws();
        if self.bytes[self.pos..].starts_with(b"sqrt(") || self.bytes[self.pos..].starts_with(b"SQRT(") {
            self.pos += 5;
            let inner = self.parse_expr()?;
            self.skip_ws();
            if self.peek() != Some(b')') {
                return None;
            }
            self.pos += 1;
            return if inner >= 0.0 { Some(inner.sqrt()) } else { None };
        }
        if self.peek() == Some(b'(') {
            self.pos += 1;
            let inner = self.parse_expr()?;
            self.skip_ws();
            if self.peek() != Some(b')') {
                return None;
            }
            self.pos += 1;
            return Some(inner);
        }
        let start = self.pos;
        let mut saw_dot = false;
        while let Some(b) = self.peek() {
            if b.is_ascii_digit() {
                self.pos += 1;
            } else if b == b'.' && !saw_dot {
                saw_dot = true;
                self.pos += 1;
            } else {
                break;
            }
        }
        if self.pos == start {
            return None;
        }
        std::str::from_utf8(&self.bytes[start..self.pos]).ok()?.parse().ok()
    }
}

pub fn run_smart_search(
    query: &str,
    apps: &[AppInfo],
    shortcuts: &[ShortcutItem],
    contacts: &[ContactItem],
    hidden_apps: &std::collections::HashSet<String>,
    usage_scores: &HashMap<String, u32>,
    engine: SearchEngine,
) -> Vec<SearchResultItem> {
    let q = query.trim();
    let mut results = Vec::new();

    if q.is_empty() {
        // Return top most-used apps for instant zero-keystroke access
        let mut top: Vec<&AppInfo> = apps.iter().filter(|a| !hidden_apps.contains(&a.package_name)).collect();
        top.sort_by(|a, b| {
            let sa = usage_scores.get(&a.package_name).copied().unwrap_or(0);
            let sb = usage_scores.get(&b.package_name).copied().unwrap_or(0);
            sb.cmp(&sa).then_with(|| a.display_name().cmp(b.display_name()))
        });
        for app in top.into_iter().take(8) {
            results.push(SearchResultItem::App {
                package_name: app.package_name.clone(),
                activity_name: app.activity_name.clone(),
                label: app.display_name().to_string(),
                score: usage_scores.get(&app.package_name).copied().unwrap_or(0) as i32,
                is_hidden: false,
            });
        }
        return results;
    }

    // 1. Instant Calculator / Unit Converter
    if let Some((expr, ans)) = evaluate_instant_answer(q) {
        results.push(SearchResultItem::Calculator {
            expression: expr,
            result: ans,
        });
    }

    // 2. Apps (searches both display_name and original label + package)
    let mut scored_items: Vec<(i32, SearchResultItem)> = Vec::new();
    for app in apps {
        let s1 = fuzzy_score(q, app.display_name());
        let s2 = if app.custom_label.is_some() {
            fuzzy_score(q, &app.label)
        } else {
            None
        };
        if let Some(base) = s1.max(s2) {
            let boost = (usage_scores.get(&app.package_name).copied().unwrap_or(0) as i32 * 4).min(120);
            let total = base + boost;
            scored_items.push((
                total,
                SearchResultItem::App {
                    package_name: app.package_name.clone(),
                    activity_name: app.activity_name.clone(),
                    label: app.display_name().to_string(),
                    score: total,
                    is_hidden: hidden_apps.contains(&app.package_name),
                },
            ));
        }
    }

    // 3. App Shortcuts
    for sc in shortcuts {
        if let Some(score) = fuzzy_score(q, &sc.label) {
            scored_items.push((
                score - 40,
                SearchResultItem::Shortcut {
                    id: sc.id.clone(),
                    package_name: sc.package_name.clone(),
                    label: sc.label.clone(),
                    score: score - 40,
                },
            ));
        }
    }

    // 5. Contacts
    for c in contacts {
        if let Some(score) = fuzzy_score(q, &c.name).or_else(|| fuzzy_score(q, &c.phone)) {
            scored_items.push((
                score - 60,
                SearchResultItem::Contact {
                    id: c.id.clone(),
                    name: c.name.clone(),
                    phone: c.phone.clone(),
                    score: score - 60,
                },
            ));
        }
    }

    scored_items.sort_by(|a, b| b.0.cmp(&a.0));
    for (_, item) in scored_items.into_iter().take(20) {
        results.push(item);
    }

    // 6. Web Search fallback
    results.push(SearchResultItem::WebSearch {
        engine_name: engine.name().to_string(),
        query: q.to_string(),
        url: engine.search_url(q),
    });

    results
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_vietnamese_fuzzy_search() {
        assert!(fuzzy_score("dien thoai", "Điện thoại").unwrap() >= 800);
        assert!(fuzzy_score("yt", "YouTube").is_some());
        assert!(fuzzy_score("gm", "Google Maps").unwrap() >= 600);
    }

    #[test]
    fn test_calculator_and_units() {
        assert_eq!(evaluate_instant_answer("25 * 4 + 10").unwrap().1, "110");
        assert_eq!(evaluate_instant_answer("20% of 450").unwrap().1, "90");
        assert_eq!(evaluate_instant_answer("sqrt(144) + 3").unwrap().1, "15");
        assert_eq!(evaluate_instant_answer("0c to f").unwrap().1, "32 °F");
        assert_eq!(evaluate_instant_answer("10km to m").unwrap().1, "10000 m");
    }
}
