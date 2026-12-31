use crate::model::NotificationItem;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct AppNotificationPreview {
    pub package_name: String,
    pub primary_key: String,
    pub title: String,
    #[serde(default)]
    pub body: String,
    pub summary_text: String,
    pub count: usize,
    pub can_reply: bool,
    pub timestamp_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Default)]
pub struct NotificationDigest {
    /// Priority/inline notifications keyed by package_name.
    pub inline_by_package: HashMap<String, AppNotificationPreview>,
    /// Non-favorite apps with inline notifications that should surface on Home.
    pub extra_home_previews: Vec<AppNotificationPreview>,
    /// Batched notifications held in M Launcher's Notification Summary.
    pub batched_items: Vec<NotificationItem>,
}

/// Partitions active Android notifications into inline previews vs calm Notification Summary batch.
pub fn build_notification_digest(
    all_notifications: &[NotificationItem],
    favorite_packages: &HashSet<String>,
    summary_batched_apps: &HashSet<String>,
    inline_enabled: bool,
    summary_enabled: bool,
) -> NotificationDigest {
    let mut digest = NotificationDigest::default();
    if !inline_enabled && !summary_enabled {
        return digest;
    }

    let mut grouped: HashMap<&str, Vec<&NotificationItem>> = HashMap::new();
    for n in all_notifications {
        if n.is_ongoing {
            continue;
        }
        if summary_enabled && summary_batched_apps.contains(&n.package_name) {
            digest.batched_items.push(n.clone());
        } else if inline_enabled {
            grouped.entry(n.package_name.as_str()).or_default().push(n);
        }
    }

    digest
        .batched_items
        .sort_by(|a, b| b.timestamp_ms.cmp(&a.timestamp_ms));

    for (pkg, mut items) in grouped {
        items.sort_by(|a, b| b.timestamp_ms.cmp(&a.timestamp_ms));
        if let Some(latest) = items.first() {
            let title_clean = latest.title.trim().to_string();
            let body_clean = latest.text.trim().to_string();
            let summary_text = if body_clean.is_empty() {
                title_clean.clone()
            } else if title_clean.is_empty() {
                body_clean.clone()
            } else {
                format!("{}: {}", title_clean, body_clean)
            };
            let preview = AppNotificationPreview {
                package_name: pkg.to_string(),
                primary_key: latest.key.clone(),
                title: title_clean,
                body: body_clean,
                summary_text,
                count: items.len(),
                can_reply: items.iter().any(|i| i.can_reply),
                timestamp_ms: latest.timestamp_ms,
            };
            if !favorite_packages.contains(pkg) {
                digest.extra_home_previews.push(preview.clone());
            }
            digest.inline_by_package.insert(pkg.to_string(), preview);
        }
    }

    digest
        .extra_home_previews
        .sort_by(|a, b| b.timestamp_ms.cmp(&a.timestamp_ms));
    digest.extra_home_previews.truncate(4);
    digest
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_notification_inline_and_batching() {
        let items = vec![
            NotificationItem {
                key: "k1".into(),
                package_name: "com.chat".into(),
                title: "Lan".into(),
                text: "Đi cafe không?".into(),
                timestamp_ms: 200,
                can_reply: true,
                is_ongoing: false,
                is_messaging: true,
            },
            NotificationItem {
                key: "k2".into(),
                package_name: "com.promo".into(),
                title: "Flash Sale".into(),
                text: "50% off".into(),
                timestamp_ms: 150,
                can_reply: false,
                is_ongoing: false,
                is_messaging: false,
            },
        ];
        let mut favs = HashSet::new();
        favs.insert("com.chat".into());
        let mut batched = HashSet::new();
        batched.insert("com.promo".into());

        let d = build_notification_digest(&items, &favs, &batched, true, true);
        assert!(d.inline_by_package.contains_key("com.chat"));
        assert!(d.inline_by_package["com.chat"].can_reply);
        assert_eq!(d.batched_items.len(), 1);
        assert_eq!(d.batched_items[0].package_name, "com.promo");
    }
}
