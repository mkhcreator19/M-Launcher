# M Launcher (`com.m.launcher`)

**v1.0.0 (Build 1)** — A minimalist, blazing-fast Android home screen launcher built with a **`571 KB` native Rust core** (`libmlauncher.so`, `arm64-v8a`, 16 KB ELF aligned) and a zero-Gradle thin Android shell (**`709 KB` signed APK**).

- **Landing Page**: https://mkhcreator19.github.io/M-Launcher/
- **Download APK (v1.0.0)**: https://drive.google.com/file/d/1DXdI2USHJosxlg1Dk_Zt2cN7W492FRDo/view

## Highlights

- **Ultra-Light Native Rust Core**: Layout, scroll physics, gestures, and diacritic-free Vietnamese search run inside `libmlauncher.so` — up to **80% less idle RAM** than stock OEM launchers and `~4 ms` GPU frame times.
- **120/144 Hz Smooth Transitions**: Critically-damped `Home ↔ All Apps` cross-fade/parallax layers, bouncy Wave Alphabet spring, swipe spring-back, and native `ClipReveal` app launches.
- **Wave Alphabet One-Handed Navigation**: Glide your thumb along the right edge to jump directly to any app.
- **M Linear Gradient Icon Pack (Built-in)**: Original `192×192` vector outline icons that dynamically extract 1–3 brand colors directly from each app's original system icon (24-bin HSV histogram, 2-pass adaptive foreground sampling, pearl-silver styling for monochrome icons) with 60+ bespoke Vietnamese & global glyphs, plus 7 icon shapes and standard Play Store ADW/Nova/Apex icon pack support.
- **Auto-Sizing Floating Cards**: Smart Search and Notification Summary/Detail dialogs float over a dimmed backdrop and smoothly expand/shrink via `ChangeBounds` (`180 ms`) to fit exact content, with inline reply, swipe-to-dismiss, and reliable Android 14–17 BAL app launches.
- **Instant 0–1 ms Unlock & Anti-Black Wallpaper Underlay**: Zero-IPC `onResume()` (`0–1 ms`), seamless LTPO/UDFPS refresh-rate control, and an optional zero-permission cached wallpaper underlay (`RGB_565` via Android Photo Picker) to eliminate the momentary black wallpaper flash on Vivo/OriginOS fingerprint unlock.
- **Native System Actions & Clean Menus**: Tap the clock for Alarms, tap Weather **or Google weather notifications** to open the device's default Weather app (never web search), lower-half swipe-down to avoid OS gesture conflicts, synced Hide Status Bar, automatic VI/EN language switching, and clean ExtraBold/SemiBold Settings menus with zero emoji clutter.
- **100% On-Device Privacy**: Zero ads, zero accounts, zero tracking. All preferences live locally in `mlauncher_config.json`.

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
./build.sh
```

Requires JDK 21 (expected at `../.tools/jdk21`), Android SDK (`build-tools/35.0.0`, `platforms/android-35`), Android NDK `27.3.13750724`, and Rust target `aarch64-linux-android`.
