use crate::model::{BackupBundle, LauncherConfig};
use std::collections::HashMap;

pub const BACKUP_SCHEMA_VERSION: u32 = 1;

pub fn serialize_config(cfg: &LauncherConfig) -> Result<String, String> {
    serde_json::to_string_pretty(cfg).map_err(|e| format!("Failed to serialize config: {}", e))
}

pub fn deserialize_config(json: &str) -> Result<LauncherConfig, String> {
    if json.trim().is_empty() {
        return Ok(LauncherConfig::default());
    }
    serde_json::from_str(json).map_err(|e| format!("Failed to parse config: {}", e))
}

pub fn create_backup_json(
    cfg: &LauncherConfig,
    launch_counts: &HashMap<String, u32>,
    now_ms: i64,
) -> Result<String, String> {
    let bundle = BackupBundle {
        version: BACKUP_SCHEMA_VERSION,
        exported_at_ms: now_ms,
        config: cfg.clone(),
        launch_counts: launch_counts.clone(),
    };
    serde_json::to_string_pretty(&bundle).map_err(|e| format!("Backup encode error: {}", e))
}

pub fn restore_backup_json(json: &str) -> Result<BackupBundle, String> {
    let bundle: BackupBundle =
        serde_json::from_str(json).map_err(|e| format!("Invalid backup file: {}", e))?;
    if bundle.version == 0 || bundle.version > BACKUP_SCHEMA_VERSION {
        return Err(format!("Unsupported backup version {}", bundle.version));
    }
    Ok(bundle)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_config_and_backup_roundtrip() {
        let mut cfg = LauncherConfig::default();
        cfg.favorites.push("com.example.chat".into());
        cfg.hide_favorites_labels = true;
        let json = serialize_config(&cfg).unwrap();
        let parsed = deserialize_config(&json).unwrap();
        assert_eq!(parsed.favorites, vec!["com.example.chat"]);
        assert!(parsed.hide_favorites_labels);

        let mut counts = HashMap::new();
        counts.insert("com.example.chat".into(), 42);
        let bjson = create_backup_json(&cfg, &counts, 1700000000000).unwrap();
        let restored = restore_backup_json(&bjson).unwrap();
        assert_eq!(restored.launch_counts.get("com.example.chat"), Some(&42));
        assert_eq!(restored.config.favorites, cfg.favorites);
    }
}
