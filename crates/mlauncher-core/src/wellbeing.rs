use crate::model::{AppInfo, UsageBreakerRule};
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct UsageBreakerDecision {
    pub should_pause: bool,
    pub used_minutes: u32,
    pub limit_minutes: u32,
    pub launches_today: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct UsageRecapEntry {
    pub package_name: String,
    pub label: String,
    pub launches: u32,
    pub minutes_today: u32,
}

#[derive(Debug, Clone, Default)]
pub struct WellbeingTracker {
    pub launch_counts: HashMap<String, u32>,
    pub launches_today: HashMap<String, u32>,
    pub usage_minutes_today: HashMap<String, u32>,
    /// UTC day index that `launches_today` belongs to.
    pub launches_day: i64,
    /// Package -> unix_ms until which the user snoozed Usage Breaker ("Continue 5 min").
    pub snoozed_until_ms: HashMap<String, i64>,
}

fn day_index(now_ms: i64) -> i64 {
    now_ms.div_euclid(86_400_000)
}

impl WellbeingTracker {
    pub fn record_launch(&mut self, package_name: &str, now_ms: i64) {
        let day = day_index(now_ms);
        if self.launches_day != day {
            self.launches_day = day;
            self.launches_today.clear();
        }
        *self.launch_counts.entry(package_name.to_string()).or_insert(0) += 1;
        *self.launches_today.entry(package_name.to_string()).or_insert(0) += 1;
    }

    pub fn sync_usage_minutes(&mut self, map: HashMap<String, u32>) {
        self.usage_minutes_today = map;
    }

    pub fn snooze_breaker(&mut self, package_name: &str, now_ms: i64, duration_minutes: i64) {
        self.snoozed_until_ms
            .insert(package_name.to_string(), now_ms + duration_minutes * 60_000);
    }

    pub fn check_usage_breaker(
        &self,
        package_name: &str,
        rules: &[UsageBreakerRule],
        now_ms: i64,
    ) -> UsageBreakerDecision {
        let launches = if self.launches_day == day_index(now_ms) {
            self.launches_today.get(package_name).copied().unwrap_or(0)
        } else {
            0
        };
        let used = self.usage_minutes_today.get(package_name).copied().unwrap_or(0);
        let rule = rules.iter().find(|r| r.enabled && r.package_name == package_name);
        let Some(rule) = rule else {
            return UsageBreakerDecision {
                should_pause: false,
                used_minutes: used,
                limit_minutes: 0,
                launches_today: launches,
            };
        };
        if let Some(&until) = self.snoozed_until_ms.get(package_name) {
            if now_ms < until {
                return UsageBreakerDecision {
                    should_pause: false,
                    used_minutes: used,
                    limit_minutes: rule.daily_limit_minutes,
                    launches_today: launches,
                };
            }
        }
        // Trigger mindful break when daily limit reached or when limit == 0 (always mindful pause)
        let should_pause = used >= rule.daily_limit_minutes || rule.daily_limit_minutes == 0;
        UsageBreakerDecision {
            should_pause,
            used_minutes: used,
            limit_minutes: rule.daily_limit_minutes,
            launches_today: launches,
        }
    }

    pub fn suggest_often_used<'a>(
        &self,
        apps: &'a [AppInfo],
        favorites: &HashSet<String>,
        hidden: &HashSet<String>,
        max_count: usize,
    ) -> Vec<&'a AppInfo> {
        let mut candidates: Vec<(&AppInfo, u32)> = apps
            .iter()
            .filter(|a| !favorites.contains(&a.package_name) && !hidden.contains(&a.package_name))
            .filter_map(|a| {
                let score = self.launch_counts.get(&a.package_name).copied().unwrap_or(0)
                    + self.usage_minutes_today.get(&a.package_name).copied().unwrap_or(0);
                if score > 0 {
                    Some((a, score))
                } else {
                    None
                }
            })
            .collect();
        candidates.sort_by(|a, b| b.1.cmp(&a.1));
        candidates.into_iter().take(max_count).map(|(a, _)| a).collect()
    }

    pub fn build_recap(&self, apps: &[AppInfo]) -> Vec<UsageRecapEntry> {
        let mut entries: Vec<UsageRecapEntry> = apps
            .iter()
            .filter_map(|a| {
                let launches = self.launch_counts.get(&a.package_name).copied().unwrap_or(0);
                let mins = self.usage_minutes_today.get(&a.package_name).copied().unwrap_or(0);
                if launches > 0 || mins > 0 {
                    Some(UsageRecapEntry {
                        package_name: a.package_name.clone(),
                        label: a.display_name().to_string(),
                        launches,
                        minutes_today: mins,
                    })
                } else {
                    None
                }
            })
            .collect();
        entries.sort_by(|a, b| {
            b.minutes_today
                .cmp(&a.minutes_today)
                .then_with(|| b.launches.cmp(&a.launches))
        });
        entries.truncate(15);
        entries
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_usage_breaker_pause_and_snooze() {
        let mut t = WellbeingTracker::default();
        t.usage_minutes_today.insert("com.tiktok".into(), 35);
        let rules = vec![UsageBreakerRule {
            package_name: "com.tiktok".into(),
            daily_limit_minutes: 30,
            enabled: true,
        }];
        let d1 = t.check_usage_breaker("com.tiktok", &rules, 1_000_000);
        assert!(d1.should_pause);
        t.snooze_breaker("com.tiktok", 1_000_000, 5);
        let d2 = t.check_usage_breaker("com.tiktok", &rules, 1_060_000);
        assert!(!d2.should_pause);
        let d3 = t.check_usage_breaker("com.tiktok", &rules, 1_400_000);
        assert!(d3.should_pause);
    }

    #[test]
    fn test_launch_counter_resets_each_day() {
        let mut t = WellbeingTracker::default();
        let day1 = 1_700_000_000_000i64;
        t.record_launch("com.chat", day1);
        t.record_launch("com.chat", day1);
        assert_eq!(t.launches_today.get("com.chat"), Some(&2));

        let day2 = day1 + 86_400_000;
        t.record_launch("com.chat", day2);
        assert_eq!(t.launches_today.get("com.chat"), Some(&1));
        assert_eq!(t.launch_counts.get("com.chat"), Some(&3));
    }
}
