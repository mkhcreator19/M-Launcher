# M Launcher (`com.m.launcher`)

**v1.0.0 (Build 1)** — A minimalist, blazing-fast Android home screen launcher built with a **`571 KB` native Rust core** (`libmlauncher.so`, `arm64-v8a`, 16 KB ELF aligned) and a zero-Gradle thin Android shell (**`725 KB` signed APK**, **0 compiler deprecation warnings**).

- **Landing Page**: https://mkhcreator19.github.io/M-Launcher/
- **Download APK (GitHub Releases — v1.0.0)**: https://github.com/mkhcreator19/M-Launcher/releases/download/v1.0.0/M-Launcher-v1.0.0.apk
- **SHA-256**: `e7a22bd69a32a0be13db9835f991ada85aaef1730a5aa18c618dab6bf998afec`

## Highlights

- **Ultra-Light Native Rust Core**: Layout, scroll physics, gestures, and diacritic-free Vietnamese search run inside `libmlauncher.so` — up to **80% less idle RAM** than stock OEM launchers and `~4 ms` GPU frame times.
- **120/144 Hz Smooth Transitions**: Critically-damped `Home ↔ All Apps` cross-fade/parallax layers, bouncy Wave Alphabet spring, swipe spring-back, and native `ClipReveal` app launches.
- **Wave Alphabet One-Handed Navigation**: Glide your thumb along the right edge to jump directly to any app, plus GPU-accelerated Favorites drag-and-drop reordering (`≡` / `↑` / `↓` / `×`).
- **M Linear Gradient Icon Pack (`v9`, Built-in)**: Original `192×192` vector outline icons (`124` rules) extracting 1–3 brand colors directly from each app's original system icon, **per-app Original System Icon override** in the App Popup, 7 icon shapes, and standard Play Store icon pack support.
- **Compact Floating Liquid Glass Menus & Pop-Ups**: All dialogs, settings, pickers, and app pop-ups float as compact `24 dp` Liquid Glass cards (`LiquidGlassDrawable` with cached shaders, caustic dome sheen, accent bounce, and Fresnel specular bevel rim) with top drag-down pill, async non-blocking slider persistence, vibrant light-mode switches, and a live `0%–75%` Dialog Transparency slider.
- **Smart Search + Instant Enter Launch**: Auto-sizing floating card supporting Apps, Calculator, Unit Conversions, Shortcuts, Contacts, and Web Search — top hit is highlighted with a `↵` badge and executes immediately on keyboard Search/Enter.
- **Predictive Back & SAF `.json` Backup**: Native `OnBackInvokedCallback` (`API 33+`) across `HomeActivity` and dialogs (sub-menus cleanly pop back to Settings), plus zero-permission Storage Access Framework `.json` backup export/import alongside clipboard copy/restore.
- **Instant 0–1 ms Unlock & Anti-Black Wallpaper Underlay**: Zero-IPC `onResume()` (`0–1 ms`), seamless LTPO/UDFPS refresh-rate control, and an optional zero-permission cached wallpaper underlay (`RGB_565` via Android Photo Picker) to eliminate the momentary black wallpaper flash on Vivo/OriginOS fingerprint unlock.
- **Native System Actions & Clean Menus**: Tap the clock for Alarms, tap Weather **or Google weather notifications** to open the device's default Weather app (never web search), lower-half swipe-down to avoid OS gesture conflicts, synced Hide Status Bar, automatic VI/EN language switching, and clean ExtraBold/SemiBold Settings menus with zero emoji clutter.
- **100% On-Device Privacy**: Zero ads, zero accounts, zero tracking. All preferences live locally in `mlauncher_config.json` (Android cloud backup is disabled). The only network call is the optional Weather widget (`api.open-meteo.com`), which receives approximate coordinates and nothing else.

## Repository Structure

```text
m-launcher/
├── crates/               # Rust core & JNI bridge (mlauncher-core, mlauncher-android)
├── android/              # Zero-Gradle thin Android shell (Java + resources + manifest)
│   └── src/com/m/launcher/
├── landing-page/         # Bilingual (VI/EN) showcase website (GitHub Pages)
├── .cargo/config.toml    # aarch64-linux-android NDK linker & 16 KB page alignment
├── build.sh              # End-to-end Rust test, compile, aapt2, javac, d8, zipalign & sign
├── Cargo.toml            # Cargo workspace manifest
└── version.env           # Current semantic version & build code
```

## Building from Source

```bash
rustup target add aarch64-linux-android
./build.sh
```

Requires JDK 21, Android SDK (`build-tools/35.0.0`, `platforms/android-35`) and an Android NDK.

`build.sh` auto-detects the SDK, NDK and JDK from `ANDROID_HOME` / `ANDROID_SDK_ROOT`, `ANDROID_NDK_HOME` (or the newest NDK under `$SDK/ndk`), `JAVA_HOME` (or `java` on `PATH`), and picks the matching LLVM toolchain for the host OS. Override with `ANDROID_HOME`, `ANDROID_NDK_HOME`, `BUILD_TOOLS_DIR` or `JAVA_HOME`; set `OFFLINE=1` to build without network.

Signing: `build.sh` signs with `mlauncher.keystore` when present and otherwise generates a throwaway debug keystore (`storepass android`). Back up the real release keystore — losing it means existing installs can never be updated. Never commit it.
