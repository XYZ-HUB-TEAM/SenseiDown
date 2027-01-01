<div align="center">

<img src="app/res/drawable-nodpi/ic_brand_mark.png" alt="Sensei Down Logo" width="116" height="116" />

# Sensei Down

**Offline-first, pure-OLED Android (`ARM64`) media downloader, Video Studio, Image Studio with Vulkan GPU AI Upscaling, Interactive 3D Tour, and smart media library — built natively on Android with zero Gradle.**

[![Latest Release](https://img.shields.io/badge/release-v10.3.0-FFFFFF?style=for-the-badge&logo=github&logoColor=000000&labelColor=111114)](https://github.com/XYZ-HUB-TEAM/SenseiDown/releases/tag/v10.3.0)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--34)-E4E4E7?style=for-the-badge&logo=android&logoColor=FFFFFF&labelColor=111114)](#download)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a%20·%2016KB-A1A1AA?style=for-the-badge&labelColor=111114)](#download)
[![Engine](https://img.shields.io/badge/Vulkan%20NCNN-FFmpeg%207.1.1-71717A?style=for-the-badge&labelColor=111114)](#image-studio--vulkan-ai-upscaler)

<br />

**[Download v10.3.0](https://github.com/XYZ-HUB-TEAM/SenseiDown/releases/download/v10.3.0/SenseiDown.apk)** ·
**[Screenshots](#screenshots)** ·
**[Features](#features)** ·
**[AI Upscaler Gallery](#ai-upscaler--before--after)** ·
**[App Icons](#alternate-app-icons)** ·
**[Build From Source](#building-from-source-no-gradle)**

</div>

---

## Overview

| Area | What's Inside |
| :--- | :--- |
| **Downloader** | Real format scanning, **2K / 4K**, clip trimming before download, **Playlists & Channels**, Share-Sheet quick download, Pause / Resume multi-queue, Web fallback sniffer |
| **Library & Player** | Search, sort, filters, **Swipe Actions** (`Studio` / `Delete`), **Bulk Multi-Select** (Share / Delete), **Smart MP3 ID3v2.3 + Cover Art**, delete animations, gesture Player with **speed control**, `±10s` seek, and **Picture-in-Picture (PiP)** |
| **Video Studio** | Offline **FFmpeg 7.1.1** Motion Blur (`Gaussian`, `RSMB Tail`, `Echo Streak`), real **30–120 FPS Boost**, optical `AMD CAS` Crisp, and **Frame-by-Frame lossless PNG Extractor** |
| **Image Studio** | Adjustments, 7 live filter presets, Manga/Halftone engine, StackBlur/Portrait bokeh, Crop/Transform, **Vulkan GPU AI Upscaler** (`Normal` / `Anime` / `4x-UltraSharp`), and **Live `⇄ Wipe` Before/After Slider** |
| **UI & Polish** | Pure `#000000` OLED aesthetic, **6 Accent Themes**, **Ambient Particle Picker + Density**, **Lite Mode**, **4 selectable App Icons**, **Custom Haptics & UI Clicks**, **8-chapter 3D Features Tour**, and **GitHub Auto-Updater + What's New** |

---

## Screenshots

| Downloader & Library | Studio · Video | Studio · Image |
| :---: | :---: | :---: |
| <img src="docs/preview-downloader.jpg" alt="Sensei Down Downloader & Library" width="230" /> | <img src="docs/preview-studio-video.jpg" alt="Sensei Down Studio Video Picker" width="230" /> | <img src="docs/preview-studio-image.jpg" alt="Sensei Down Studio Image Picker" width="230" /> |

| Video Studio · FPS Boost & Frame PNG | Image Studio · Wipe & AI Anime 4× | Settings & Preferences |
| :---: | :---: | :---: |
| <img src="docs/preview-video-editor.jpg" alt="Sensei Down Video Studio Editor" width="230" /> | <img src="docs/preview-image-editor.jpg" alt="Sensei Down Image Studio AI Upscaler" width="230" /> | <img src="docs/preview-settings.jpg" alt="Sensei Down Settings" width="230" /> |

---

## Features

### ⚡ Fast Media Downloader & Smart Queue
- **Real Format Detection (No Fake Qualities):** scans available streams directly with thumbnail previews, resolution, codec, container, and file size — supports up to **2K / 4K**, video-only/muxed MP4, and **MP3 audio extraction** (`128 / 192 / 320 kbps`).
- **Share-Sheet Quick Download (`QuickShareActivity`):** share any link straight from YouTube, Instagram, X, or a browser into Sensei Down without manually switching apps.
- **Playlist & Channel Batch Queue (`PlaylistActivity`):**
  - Fast InnerTube lookup for **YouTube playlists** (`yt-dlp --flat-playlist` fallback).
  - Also detects **SoundCloud `/sets/`** and **YouTube channels** (`/@handle`, `/channel/`, `/c/`, `/user/`).
  - Check/uncheck items, pick a preset (`Best`, `1080p`, `720p`, `480p`, `MP3`), and enqueue in one tap.
- **Clip-Before-Download (Time Trim):** toggle **`Trim Clip`** right inside the preview card to grab exact `MM:SS → MM:SS` segments via `yt-dlp --download-sections --force-keyframes-at-cuts`.
- **Dismissible Clipboard Auto-Detect Banner:** detects copied video links cleanly on app open (optional auto-paste toggle in Settings) with a **`×` dismiss button** that silences that specific URL until a new link is copied.
- **Watch-Later Bookmarks & Link History (`LinkVaultStore`):** tap **`Save Later`** inside the preview card to bookmark links, inspect both tabs inside **`Later & Links`**, and jump back to **`Re-grab (Pick Quality)`** on any history item or saved link.
- **Smart MP3 Tag & Cover Art Writer (`MediaConverter`):** every downloaded or extracted MP3 embeds `ID3v2.3` `title`, `artist`, `album`, `date`, and `comment` metadata plus a center-cropped square `640×640` front cover (`APIC`) recognized by music players.
- **True Pause / Resume Multi-Queue (`DownloadService`):** parallel byte-range downloading (`aria2c` / multi-lane + `yt-dlp --continue`), foreground speed & ETA notifications, interactive **Pause / Cancel** notification actions, Wi-Fi-only guard, and `WebMediaSniffer` fallback support.

### 🗂️ OLED Library & Built-In Player
- **Smart Library:** instant search, sort (`Newest`, `Largest`, `A–Z`), media filters (`All`, `Video`, `Audio`), live folder/size counter, cached thumbnails (`ThumbCache`), interactive **Empty-State Orbit** (`EmptyPulseView`), and smooth collapse animations on delete.
- **Library Card Swipe Actions:** swipe any card **right** to launch **Video / Image Studio** (or **Share** for audio), or swipe **left** to **Delete** — with reveal badges, haptic detent snap, and smooth spring return (auto-disabled during Multi-Select).
- **Bulk Multi-Select Mode:** long-press any card (or tap **`Select`** in the Library header) to reveal selection badges, highlighted card borders, and a sticky action bar: **`All` / `None`**, **`Share`** (`ACTION_SEND_MULTIPLE`), **`Delete`**, and **`×` / Back** to exit.
- **In-App Player (`MediaPlayerActivity`):**
  - Smooth horizontal scrub, left/right edge vertical gestures for **brightness & volume**, **`±10s`** skip buttons, playback **speed cycling**, and **Picture-in-Picture (PiP)**.
  - Detailed media info sheet including video resolution, codec, file size, and **frame rate (FPS)**.
- **Built-in Audio Conversion (`MediaConverter`):** extract/convert saved clips to MP3 with configurable default bitrate (`128 / 192 / 320 kbps`).

### 🎬 Video Studio *(Offline FFmpeg 7.1.1)*
- **Real Motion Blur:** `HYPER_BLUR`, `TRAIL_BLUR`, and `CINEMA_MCI` optical-flow hybrid engines with **`Gaussian`**, **`RSMB Tail`**, and **`Echo Streak`** shutter curves (`90°–720°` shutter angle).
- **Real FPS Boost (`30–120 FPS`):** synthesized intermediate frames via **`HYPER_FLOW`** (cut-safe `framerate` filter), **`TURBO_MCI`** (multi-core AOBMC + EPZS), and **`CINEMA_PRO`** (bidirectional UMH AOBMC) — zero fake frame duplication.
- **Optical Crisp & Mastering:** `AMD CAS` sharpening, `deband`, Lanczos scaling, CFR mastering, and `TURBO` / `BALANCED` / `STUDIO_HQ` export presets (`x264` AQ2/AQ3 & hardware `MediaCodec` paths).
- **Frame-by-Frame Lossless PNG Extractor (`FrameExtractorDialog`):** tap **`Frame PNG`** directly on the preview footer bar to step by **`−10f / −1f / +1f / +10f`**, view live `MM:SS.mmm · Frame #N` readouts, **`Save PNG`** at full native resolution, or jump straight into **`Edit in Image Studio`**.
- **3-Second Instant Preview & A/B Compare:** test edits on a 3-second snippet and toggle **`ORIG ↔ EDITED 3s`** right on the stage before running a full export.

### 🎨 Image Studio & Vulkan AI Upscaler
- **Adjust:** Brightness, Contrast, Saturation, Warmth, Fade, LUT-based Shadows & Highlights, perceptual luma-only **Sharpness** (noise-gated USM synced with FFmpeg `AMD CAS`), and organic triangular **Film Grain**.
- **Filters:** 7 editorial presets (`Original`, `Noir`, `Silver`, `OLED`, `Matte`, `Amber`, `Slate`) rendered as live photo thumbnails with a Strength slider.
- **Manga / Halftone Mode:** `Halftone` (45° rotated anti-aliased Ben-Day dots + Sobel ink lines), `Ink Line`, and `Print Tone` (4-tier cross-hatch), with Dot Size, Ink Weight, Threshold, and `White` / `Cream` / `Noir Ink` paper tones.
- **Blur & Focus:** fast linear-time StackBlur (`Off`, `Full Blur`, `Portrait` radial depth bokeh) + Vignette.
- **Crop & Transform:** `Original`, `1:1`, `4:5`, `9:16`, `16:9`, Rotate `90°`, Flip H, Flip V.
- **Live Interactive Before / After Wipe Slider (`CompareWipeView`):** tap **`⇄ Wipe`** next to **`Hold`** to drag a glowing divider across your photo with **magnetic 50% haptic snap**, auto-hiding `BEFORE` / `AFTER` badges, synced pinch-zoom & pan, and live updates as you tweak controls.
- **Built-In AI Upscaler (`libsenseisr.so` — Tencent NCNN Vulkan + CPU NEON fallback):**
  - **`Fast 2×`:** instant FFmpeg Lanczos 2×.
  - **`AI Normal`:** bundled **Real-ESRGAN `general-x4v3`** (`Fast`) + optional download-once **`4x-UltraSharp` FP16** (`Pro US`, `31.9 MB`, SHA-256 verified) with **Realism Blend** (`88% AI + 12%` optical original).
  - **`AI Anime`:** bundled **`RealESRGAN_x4plus_anime_6B`** (`Pro 6B`, 268-layer RRDB) and **`realesr-animevideov3`** (`Fast`).
  - **Persistent Vulkan Shader Cache (`sr_cache/`):** keyed by model & GPU UUID — measured up to **2.6× faster** warm runs (`anime_x4`: `2339 ms` cold → `894 ms` warm on Mali-G57 MC2).
  - **Mastering Export:** `JPG` (`yuvj444p` ≥95%), lossless `PNG`, and `WEBP` (`-preset photo -method 6`).

### ✨ UI, Motion, Audio & System Tools
- **Pure `#000000` OLED Design:** floating animated top brand emblem, GPU horizontal motion-blur tab transitions (`Downloader ↔ Studio`, `Video ↔ Image`), **6 live OLED Accent Themes** (`Silver`, `Cyan`, `Emerald`, `Crimson`, `Amber`, `Sakura`), **Ambient Particle Picker** (`Snow`, `Embers`, `Stars`, `Rain`, `Off` + `25%–150%` Density slider), and optional **Lite Mode** (caps particles, trims blurs, pauses idle orbits, lowers default AI caps for low-end phones).
- **Interactive 3D Features Tour (`Settings → Features Tour`):** 8-chapter showcase combining a low-end-optimized half-res **OpenGL ES 2.0 GPU shader** (`ShowcaseGlView`), **real gyroscope tilt**, momentum drag-orbit & pinch-to-zoom, **7 pre-synthesized RAM SFX cues** (`ShowcaseAudio`), live AI Before/After wipe, real computed RGB histograms, speed toggle (`0.7× / 1× / 1.5×`), and Clean Cinema Mode.
- **Custom Haptics & Subtle UI Clicks (`UiFeedback`):** RAM-synthesized soft acoustic ticks (0 KB assets, auto-muted in silent/vibrate mode) + `VibrationEffect` pulses with two independent toggles in **Settings → Preferences** (`Haptic feedback` and `Subtle UI clicks`). Wired across tab switches, clipboard banner, scan complete, download complete, wipe 50% detent, Frame Extractor, Library multi-select, and App Icon switching.
- **In-App GitHub Auto-Updater (`AppUpdater` + `UpdateDialogHelper`):** automatic Obsidian changelog popup on cold open (pre-measured scroll height keeps **`Later`** / **`Download & Install`** visible on long notes), live speed/ETA progress bar with SHA-256 verification via `ApkFileProvider`, animated **Software Update** card in Settings, plus an offline **"What's New" Viewer** (`Notes ›`).
- **Storage & Privacy:** selectable save directory (`Download`, `Movies`, `Music`), library/cache storage readouts with 1-tap temp cache clear, in-app Terms of Use & Privacy Policy, plus optional isolated **Private Vault** support with salted SHA-256 PIN, `FLAG_SECURE`, biometric unlock (`BiometricPrompt`), and 3D portal transitions.

---

## AI Upscaler — Before / After

Real on-device **4×** upscale (`341×341` → `1364×1364`, zero cloud servers):

| Original (`341×341` · 46 KB) | AI Upscaled 4× (`1364×1364` · 560 KB) |
| :---: | :---: |
| ![Original](docs/upscale-original.jpg) | ![AI Upscaled](docs/upscale-enhanced.jpg) |

#### Side-by-Side Comparison
![Original vs AI Upscaled](docs/upscale-compare.jpg)

#### Zoomed Detail — Face, Hair Lineart & Fence
![Zoomed Original vs AI Upscaled](docs/upscale-zoom.jpg)

---

## Alternate App Icons

Switch between **4 bespoke launcher icon editions** directly inside **Settings → App Icon** (via Android `activity-alias` entries):

| Obsidian *(Default)* | Silver | Crimson | Cyan |
| :---: | :---: | :---: | :---: |
| <img src="app/res/drawable-nodpi/ic_icon_preview_default.png" alt="Obsidian Icon" width="84" /> | <img src="app/res/drawable-nodpi/ic_icon_preview_silver.png" alt="Silver Icon" width="84" /> | <img src="app/res/drawable-nodpi/ic_icon_preview_crimson.png" alt="Crimson Icon" width="84" /> | <img src="app/res/drawable-nodpi/ic_icon_preview_cyan.png" alt="Cyan Icon" width="84" /> |

---

## Download

Get the signed ARM64 APK from the **[Latest Release (v10.3.0)](https://github.com/XYZ-HUB-TEAM/SenseiDown/releases/tag/v10.3.0)** page:

| Field | Value |
| :--- | :--- |
| **Version** | `v10.3.0` (`versionCode 61`) |
| **Package** | `com.videofetch.app` |
| **Size** | `96,322,998` bytes (~91.9 MB) |
| **SHA-256** | `7030eeff751f1774d008e3b72b7b9993879aa13cf2140dfd1fa461bfa7255e8b` |
| **Requirements** | Android `7.0+` (API 24) · Target API `34` · `arm64-v8a` (16 KB page-aligned) |
| **Signing** | APK Signature Scheme v2 + v3 (consistent cert for safe in-place updates) |

> **Upgrading from `v9.9.1` or earlier?** Android requires moving the default `LAUNCHER` entry to an `activity-alias` (`.LauncherDefault`) for safe icon switching, so you may need to re-pin the home screen shortcut once after installing `v10.2.0`.

---

## Repository Layout

```text
app/
  AndroidManifest.xml         # Permissions, activities, 4 launcher icon aliases, ApkFileProvider
  res/                        # Layouts, animations, drawables, adaptive/legacy icons, raw AI models & yt-dlp
  src/com/videofetch/app/
    MainActivity.java         # Downloader, Library, Multi-Select, Studio tabs, Clipboard & Playlist banners
    DownloadEngine.java       # Format scanner, yt-dlp, InnerTube playlist fast-path, trim sections
    DownloadService.java      # Multi-queue service with Pause/Resume & live notifications
    PlaylistActivity.java     # YouTube playlist, channel & SoundCloud set batch queue
    QuickShareActivity.java   # Android Share-Sheet quick download
    WebMediaSniffer.java      # Fallback web media detection
    MediaConverter.java       # Offline MP3/Compress/GIF converter + ID3v2.3 & cover art writer
    LinkVaultStore.java       # Watch-Later bookmarks & download link history store
    AccentTheme.java          # 6 live OLED accent theme tints
    EmptyPulseView.java       # Interactive empty Library orbit ring
    SnowBackgroundView.java   # Ambient particle engine (Snow/Embers/Stars/Rain + density)
    MediaPlayerActivity.java  # Gesture Video/Audio player with PiP & FPS metadata
    VideoEditorActivity.java  # Offline Video Studio UI + 3s preview compare
    VideoStudioEngine.java    # FFmpeg Motion Blur, 30-120 FPS Boost & AMD CAS engine
    FrameExtractorDialog.java # Frame-by-frame lossless PNG extractor -> Image Studio
    ImageEditorActivity.java  # Offline Image Studio UI
    ImageStudioEngine.java    # Adjust, Filters, Manga/Halftone, StackBlur, Crop & Export
    CompareWipeView.java      # Live interactive Before/After wipe slider w/ 50% detent
    AiUpscalerEngine.java     # Vulkan/CPU NCNN super-resolution runner & shader cache
    FeatureShowcase*.java     # 8-chapter 3D Features Tour (GLSL shader, gyro, 7-SFX bank)
    AppUpdater.java           # GitHub release checker & SHA-256 verified APK downloader
    UpdateDialogHelper.java   # App-open changelog & live download dialog
    UiFeedback.java           # Custom haptics & RAM-synthesized subtle UI clicks
    SettingsActivity.java     # Storage, bitrates, toggles, App Icon picker & updater card
    PrivateVault*.java        # Optional isolated media locker with biometrics
tools/
  build.sh                    # aapt2 -> javac -> d8 -> AlignApk -> apksigner pipeline
  AlignApk.java               # ZIP packager with 4-byte ARSC & 16 KB .so alignment
  MakeIcons.java              # Launcher icon generator helper
  senseisr.cpp                # Native ARM64 Vulkan/CPU NCNN super-resolution CLI source
docs/
  upscale-*.jpg               # Real on-device 4x AI Upscaler comparison gallery
```

---

## Building From Source (No Gradle)

Requires `aapt2`, `javac` (JDK 11+), `d8`, `apksigner`, `keytool`, Android SDK `android.jar` (API 35), `youtubedl-android` (`0.18.1`) AARs/JARs placed under `build-deps/`, and compiled `build-deps/senseisr/arm64-v8a/libsenseisr.so` (built from `tools/senseisr.cpp` against Tencent `ncnn` Android Vulkan `arm64-v8a`):

```bash
export KEYSTORE_PASS="your-local-password"
bash tools/build.sh
```

To build with your own signing key, create a local `tools/.keystore.env` (gitignored):

```sh
KEYSTORE_PASS="your-password"
KEY_PASS="your-password"
KEY_ALIAS="your-alias"
```

---

## Credits & Notice
- Powered by [yt-dlp](https://github.com/yt-dlp/yt-dlp), [youtubedl-android](https://github.com/yausername/youtubedl-android), [FFmpeg](https://ffmpeg.org/), [aria2](https://aria2.github.io/), [Tencent NCNN](https://github.com/Tencent/ncnn), [Real-ESRGAN](https://github.com/xinntao/Real-ESRGAN), and `4x-UltraSharp` (downloaded on-demand from Hugging Face with SHA-256 verification).
- Please respect copyright, creator rights, and platform terms when downloading or editing media.
