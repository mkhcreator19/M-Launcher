use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use mlauncher_core::layout::TimeInfo;
use mlauncher_core::model::{
    AppInfo, CalendarEvent, ContactItem, MediaState, NotificationItem, ShortcutItem, WeatherData,
};
use mlauncher_core::theme::extract_dominant_color_rgba;
use mlauncher_core::LauncherEngine;
use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

static ENGINE: OnceLock<Mutex<LauncherEngine>> = OnceLock::new();

fn engine() -> &'static Mutex<LauncherEngine> {
    ENGINE.get_or_init(|| Mutex::new(LauncherEngine::new()))
}

fn jstr(env: &mut JNIEnv, s: JString) -> String {
    env.get_string(&s).map(|v| v.into()).unwrap_or_default()
}

fn to_jstring<'a>(env: &mut JNIEnv<'a>, s: &str) -> JString<'a> {
    env.new_string(s)
        .unwrap_or_else(|_| env.new_string("").expect("empty jstring"))
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeInit<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    config_json: JString<'a>,
) -> JString<'a> {
    let raw = jstr(&mut env, config_json);
    let mut eng = engine().lock().unwrap();
    let _ = eng.load_config_json(&raw);
    let out = eng.export_config_json().unwrap_or_else(|_| "{}".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeGetConfigJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let eng = engine().lock().unwrap();
    let out = eng.export_config_json().unwrap_or_else(|_| "{}".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeUpdateConfigJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    config_json: JString<'a>,
) -> jboolean {
    let raw = jstr(&mut env, config_json);
    let mut eng = engine().lock().unwrap();
    if eng.load_config_json(&raw).is_ok() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeGetPaletteJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let eng = engine().lock().unwrap();
    let pal = eng.resolved_palette();
    let out = serde_json::to_string(&pal).unwrap_or_else(|_| "{}".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetAppsJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    apps_json: JString<'a>,
) -> jint {
    let raw = jstr(&mut env, apps_json);
    match serde_json::from_str::<Vec<AppInfo>>(&raw) {
        Ok(apps) => {
            let count = apps.len() as jint;
            let mut eng = engine().lock().unwrap();
            eng.set_apps(apps);
            count
        }
        Err(_) => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetNotificationsJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    notifs_json: JString<'a>,
) {
    let raw = jstr(&mut env, notifs_json);
    if let Ok(items) = serde_json::from_str::<Vec<NotificationItem>>(&raw) {
        let mut eng = engine().lock().unwrap();
        eng.set_notifications(items);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetCalendarJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    events_json: JString<'a>,
) {
    let raw = jstr(&mut env, events_json);
    if let Ok(events) = serde_json::from_str::<Vec<CalendarEvent>>(&raw) {
        let mut eng = engine().lock().unwrap();
        eng.set_calendar_events(events);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetContactsJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    contacts_json: JString<'a>,
) {
    let raw = jstr(&mut env, contacts_json);
    if let Ok(contacts) = serde_json::from_str::<Vec<ContactItem>>(&raw) {
        let mut eng = engine().lock().unwrap();
        eng.set_contacts(contacts);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetShortcutsJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    shortcuts_json: JString<'a>,
) {
    let raw = jstr(&mut env, shortcuts_json);
    if let Ok(shortcuts) = serde_json::from_str::<Vec<ShortcutItem>>(&raw) {
        let mut eng = engine().lock().unwrap();
        eng.set_shortcuts(shortcuts);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetWeatherJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    weather_json: JString<'a>,
) {
    let raw = jstr(&mut env, weather_json);
    let mut eng = engine().lock().unwrap();
    if raw.trim().is_empty() {
        eng.set_weather(None);
    } else if let Ok(w) = serde_json::from_str::<WeatherData>(&raw) {
        eng.set_weather(Some(w));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetMediaJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    media_json: JString<'a>,
) {
    let raw = jstr(&mut env, media_json);
    if let Ok(m) = serde_json::from_str::<MediaState>(&raw) {
        let mut eng = engine().lock().unwrap();
        eng.set_media(m);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetWallpaperColors(
    _env: JNIEnv,
    _cls: JClass,
    primary_argb: jint,
    is_dark: jboolean,
) {
    let mut eng = engine().lock().unwrap();
    eng.set_wallpaper_colors(primary_argb as u32, is_dark != JNI_FALSE);
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetAudioConnected(
    _env: JNIEnv,
    _cls: JClass,
    connected: jboolean,
) {
    let mut eng = engine().lock().unwrap();
    eng.set_audio_connected(connected != JNI_FALSE);
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetLocale<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    lang_code: JString<'a>,
) {
    let code = jstr(&mut env, lang_code);
    let mut eng = engine().lock().unwrap();
    eng.set_locale(&code);
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetTimeInfo<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    hour_24: jint,
    minute: jint,
    second: jint,
    date_label: JString<'a>,
    battery_pct: jint,
    is_charging: jboolean,
) {
    let dl = jstr(&mut env, date_label);
    let mut eng = engine().lock().unwrap();
    eng.set_time_info(TimeInfo {
        hour_24: hour_24.clamp(0, 23) as u32,
        minute: minute.clamp(0, 59) as u32,
        second: second.clamp(0, 59) as u32,
        date_label: dl,
        battery_pct,
        is_charging: is_charging != JNI_FALSE,
    });
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSyncUsageStatsJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    usage_json: JString<'a>,
) {
    let raw = jstr(&mut env, usage_json);
    if let Ok(map) = serde_json::from_str::<HashMap<String, u32>>(&raw) {
        let mut eng = engine().lock().unwrap();
        eng.sync_usage_stats(map);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeRenderFrame<'a>(
    env: JNIEnv<'a>,
    _cls: JClass<'a>,
    width: jfloat,
    height: jfloat,
    density: jfloat,
    inset_top: jfloat,
    inset_bottom: jfloat,
    frame_time_ns: jlong,
    now_ms: jlong,
) -> JByteArray<'a> {
    let bytes = {
        let mut eng = engine().lock().unwrap();
        eng.render_frame(width, height, density, inset_top, inset_bottom, frame_time_ns, now_ms)
    };
    env.byte_array_from_slice(&bytes)
        .unwrap_or_else(|_| env.new_byte_array(0).expect("empty byte array"))
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeHandleTouch<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    action_type: jint,
    x: jfloat,
    y: jfloat,
    now_ms: jlong,
) -> JString<'a> {
    let actions = {
        let mut eng = engine().lock().unwrap();
        eng.handle_touch(action_type, x, y, now_ms)
    };
    let out = serde_json::to_string(&actions).unwrap_or_else(|_| "[]".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeOnHomePressed(
    _env: JNIEnv,
    _cls: JClass,
) {
    let mut eng = engine().lock().unwrap();
    eng.on_home_pressed();
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeOnBackPressed(
    _env: JNIEnv,
    _cls: JClass,
) -> jboolean {
    let mut eng = engine().lock().unwrap();
    if eng.on_back_pressed() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSearchJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    query: JString<'a>,
) -> JString<'a> {
    let q = jstr(&mut env, query);
    let eng = engine().lock().unwrap();
    let res = eng.search(&q);
    let out = serde_json::to_string(&res).unwrap_or_else(|_| "[]".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeRequestLaunchApp<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
    act: JString<'a>,
    now_ms: jlong,
    bypass_breaker: jboolean,
) -> JString<'a> {
    let p = jstr(&mut env, pkg);
    let a = jstr(&mut env, act);
    let mut eng = engine().lock().unwrap();
    let res = eng.request_launch_app(&p, &a, now_ms, bypass_breaker != JNI_FALSE);
    let out = serde_json::to_string(&res).unwrap_or_else(|_| "{}".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeToggleFavorite<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    key: JString<'a>,
) -> jboolean {
    let k = jstr(&mut env, key);
    let mut eng = engine().lock().unwrap();
    if eng.toggle_favorite(&k) { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeMoveFavorite(
    _env: JNIEnv,
    _cls: JClass,
    from: jint,
    to: jint,
) {
    if from >= 0 && to >= 0 {
        let mut eng = engine().lock().unwrap();
        eng.move_favorite(from as usize, to as usize);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeToggleHidden<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
) -> jboolean {
    let p = jstr(&mut env, pkg);
    let mut eng = engine().lock().unwrap();
    if eng.toggle_hidden(&p) { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeRenameApp<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
    new_name: JString<'a>,
) {
    let p = jstr(&mut env, pkg);
    let n = jstr(&mut env, new_name);
    let mut eng = engine().lock().unwrap();
    eng.rename_app(&p, &n);
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeToggleMusicApp<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
) -> jboolean {
    let p = jstr(&mut env, pkg);
    let mut eng = engine().lock().unwrap();
    if eng.toggle_music_app(&p) { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeToggleSummaryBatched<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
) -> jboolean {
    let p = jstr(&mut env, pkg);
    let mut eng = engine().lock().unwrap();
    if eng.toggle_summary_batched(&p) { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeSetUsageBreaker<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
    limit_minutes: jint,
    enabled: jboolean,
) {
    let p = jstr(&mut env, pkg);
    let mut eng = engine().lock().unwrap();
    eng.set_usage_breaker(&p, limit_minutes.max(0) as u32, enabled != JNI_FALSE);
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeRemoveUsageBreaker<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    pkg: JString<'a>,
) {
    let p = jstr(&mut env, pkg);
    let mut eng = engine().lock().unwrap();
    eng.remove_usage_breaker(&p);
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeGetUsageRecapJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let eng = engine().lock().unwrap();
    let recap = eng.usage_recap();
    let out = serde_json::to_string(&recap).unwrap_or_else(|_| "[]".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeGetNotificationDigestJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let eng = engine().lock().unwrap();
    let out = serde_json::to_string(&eng.digest).unwrap_or_else(|_| "{}".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeCreateBackupJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    now_ms: jlong,
) -> JString<'a> {
    let eng = engine().lock().unwrap();
    let out = eng.create_backup(now_ms).unwrap_or_else(|_| "{}".into());
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeRestoreBackupJson<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    backup_json: JString<'a>,
) -> jboolean {
    let raw = jstr(&mut env, backup_json);
    let mut eng = engine().lock().unwrap();
    if eng.restore_backup(&raw).is_ok() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_m_launcher_NativeEngine_nativeExtractDominantColor<'a>(
    env: JNIEnv<'a>,
    _cls: JClass<'a>,
    rgba: JByteArray<'a>,
) -> jint {
    let data = env.convert_byte_array(&rgba).unwrap_or_default();
    extract_dominant_color_rgba(&data) as jint
}
