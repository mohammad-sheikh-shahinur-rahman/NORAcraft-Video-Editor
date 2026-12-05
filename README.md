# NORAcraft Video Editor

[![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat-square&logo=android)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Rust](https://img.shields.io/badge/Engine-Rust-000000?style=flat-square&logo=rust)](https://www.rust-lang.org)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg?style=flat-square)](LICENSE)

**NORAcraft** is a modern, high-performance, open-source video editor for Android powered by a native **Rust core engine** and an intuitive **Jetpack Compose UI**. Designed for speed, precision, and rich creative possibilities, NORAcraft provides multi-track timeline editing, real-time shader effects, complex typography shaping, on-device AI features, and high-speed video rendering.

---

## ✨ Features

- **🚀 Native Rust Rendering Core:** Ultra-fast multi-lane frame composition, canvas drawing, and high-efficiency video pipeline built on Rust (`concat-project`, `concat-text`, `concat-host`, `concat-effects`).
- **🔤 Advanced Complex Script & Bengali Typography:** Full OpenType complex script shaping via HarfBuzz (`rustybuzz`), offering flawless Bengali (**বাংলা**), Devanagari, Arabic, and Indic conjunct ligature & matra rendering.
- **🎬 Multi-Lane Timeline Editing:**
  - Multi-track video, audio, text, and sticker layering.
  - Precision split, trim, magnetic timeline snapping, speed adjustments, and custom speed curves.
  - Keyframe animations for position, scale, opacity, and rotation.
- **🎨 Shaders, Filters & Effects:** Real-time WGSL shader effects, color grading (LUTs), motion blur, blend modes, and dynamic video transitions.
- **🤖 On-Device AI Tools:**
  - AI Selfie Segmentation & Portrait Background Removal.
  - Auto-captions and speech transcription.
  - Text-to-Speech (TTS) and voice effects.
- **📥 Offline Model Storage:** Download on-device AI models from Settings, retain verified downloads for reuse, and remove downloaded models to free storage.
- **📝 Captions:** Import/export SubRip (`.srt`) and WebVTT (`.vtt`), transcribe with on-device Whisper word timings, adjust word timing, and place word-synchronized captions.
- **🎵 Audio Studio:** Multi-track audio mixing, pitch shift, volume envelope, noise reduction, and sound effect library.
- **🗂️ Font Library:** Categorized font library (Bangla, Arabic, Clean, Signature, Bold, Display) with custom `.ttf`/`.otf` font import support.
- **💾 Project Safety:** Configurable autosave, versioned recovery points, safe in-place restore, duplicate/trash/restore, and save-on-background.
- **📱 Android Workflow:** Gallery import, system sharing, tablet/landscape layouts, generated media proxies for preview, social safe-area guides, and a persistent serial export queue with progress, cancel/retry, and storage/time estimates.
- **🎵 Beat Sync & Templates:** Detect beats and apply main-track cuts with optional dissolves as one undoable edit; save and reuse project templates.

---

## 🛠️ Architecture & Tech Stack

NORAcraft combines modern Android UI paradigms with a system-level Rust rendering engine connected seamlessly via UniFFI.

| Layer | Technology / Libraries |
| :--- | :--- |
| **Android Application / UI** | Kotlin, Jetpack Compose, Material 3, Coroutines, Flow, Media3 |
| **Bridge Layer** | UniFFI (Rust-to-Kotlin bindings) |
| **Text & Canvas Engine** | `concat-text` (Tiny-Skia, HarfBuzz / `rustybuzz`, `fontdb`, `ttf-parser`) |
| **Project & Timeline State** | `concat-project` (Immutable document state, Undo/Redo history, command pattern) |
| **Media Pipeline** | FFmpeg (`ffmpeg-sys-the-third`), ONNX Runtime, OpenSL ES |
| **Shaders & Compositor** | `concat-effects` (WGSL GPU Shaders, wgpu / tiny-skia compositor) |

---

## 📦 Building & Development

### Prerequisites
1. **Android Studio** (Ladybug / 2024.2+ recommended), JDK 17, Android SDK Platform 37 and Build-Tools 37.0.0.
2. **Android NDK** 29.0.14206865 (the Linux NDK when building in WSL).
3. **Rust** 1.93+ with the `aarch64-linux-android` target and `cargo-ndk` 4.1.2.
4. Native build tools: Clang, libclang, CMake, Make, and pkg-config. The helper scripts build FFmpeg and fetch the matching sherpa-onnx runtime.
5. A connected Android device with USB debugging enabled is only needed to install and try the APK.

### Build Steps

1. **Clone the repository:**
   ```bash
   git clone https://github.com/mohammad-sheikh-shahinur-rahman/NORAcraft-Video-Editor.git
   cd NORAcraft-Video-Editor
   ```

2. **Run the focused Rust tests (optional):**
   ```bash
   cargo test --manifest-path src/crates/concat-text/Cargo.toml
   cargo test --manifest-path src/crates/concat-project/Cargo.toml
   ```

3. **Build the Android APK on Linux or WSL:**
   ```bash
   cd src
   rustup target add aarch64-linux-android
   cargo install cargo-ndk --version 4.1.2 --locked
   bash scripts/ffmpeg-mobile.sh aarch64-linux-android
   bash scripts/sherpa-mobile.sh aarch64-linux-android
   eval "$(scripts/mobile-env.sh aarch64-linux-android)"
   cd crates/capcraft-android/android
   ./gradlew assembleDebug
   ```
   Set `ANDROID_HOME` and `ANDROID_NDK_HOME` before these commands. The helper scripts populate `vendor/` with the target libraries and configure `FFMPEG_DIR`, `SHERPA_ONNX_LIB_DIR`, and bindgen's Android sysroot.

   On Windows, run `bash src/scripts/wsl-build.sh` from WSL2. Its defaults expect the checkout at `/mnt/j/NORAcraft` and the Windows SDK at `/mnt/e/Dev/Android/sdk`; set `NORACRAFT_REPO` and `ANDROID_SDK_SOURCE` to override those locations. The script builds in `~/nc-src` and copies the APK to `noracraft-debug.apk` in the checkout root.

   The debug APK is written to `src/crates/capcraft-android/android/app/build/outputs/apk/debug/app-debug.apk`.

---

## 📜 License

NORAcraft Video Editor is distributed under the terms of the Apache License (Version 2.0). See [LICENSE](LICENSE) and [NOTICE](NOTICE) for details.
