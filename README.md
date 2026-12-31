# Sensei Down

**Sensei Down** (`com.videofetch.app`) is an offline-first, pure-OLED Android (`ARM64` / `arm64-v8a`) media downloader, Video Studio, Image Studio with built-in **Vulkan GPU AI Upscaling**, and private media locker — compiled natively on Android without Gradle.

---

## Features

### Fast Media Downloader & Library
- Paste links from supported sites (YouTube, Instagram, and more) with **real format detection** (no fake qualities), 2K/4K support, audio-only extraction, and thumbnail previews.
- **Clip-Before-Download (Time Trim):** toggle `Trim Clip` in the preview card to download exact `MM:SS → MM:SS` sections via `yt-dlp --download-sections`.
- **Multi-queue engine** with **real Pause & Resume** (parallel byte-range chunks + `yt-dlp --continue`), live speed/ETA notifications, and interactive notification Pause/Cancel actions.
- **Clean OLED Library** with search, sort, filters, smooth delete collapse animations, and a built-in **In-App Player** with gestures & Picture-in-Picture (PiP).

### Video Studio (Offline FFmpeg 7.1.1)
- Real **Motion Blur** (`Gaussian`, `RSMB Tail`, `Echo Streak`, `HYPER` / `CINEMA_MCI` optical-flow hybrid).
- Real **FPS Boost** (`30–120 FPS` via `HYPER_FLOW`, `TURBO_MCI`, and `CINEMA_PRO` optical-flow motion compensation — verified with frame-by-frame motion probes).
- **Optical Crisp** sharpening (`AMD CAS`), `deband`, Lanczos scaling, CFR mastering, and multi-core chunk rendering.

### Image Studio (Offline + Vulkan GPU AI Upscaler)
- **Adjust:** Brightness, Contrast, Saturation, Warmth, Fade, LUT-based Shadows & Highlights, perceptual luma-only **Sharpness** (noise-gated USM synced with FFmpeg `AMD CAS`), and organic triangular Film Grain.
- **Filters:** 7 editorial presets (`Original`, `Noir`, `Silver`, `OLED`, `Matte`, `Amber`, `Slate`) rendered live as thumbnails of your photo + Strength slider.
- **Manga / Halftone Mode:** `Halftone` (45° rotated anti-aliased Ben-Day dots + Sobel ink lines), `Ink Line`, and `Print Tone` (4-tier cross-hatch), with Dot Size, Ink Weight, Threshold, and `White` / `Cream` / `Noir Ink` paper tints.
- **Blur & Focus:** Fast linear-time StackBlur (`Off`, `Full Blur`, `Portrait` radial depth bokeh) + Vignette.
- **Crop & Transform:** `Original`, `1:1`, `4:5`, `9:16`, `16:9`, Rotate `90°`, Flip H, Flip V.
- **Enhance & Built-In AI Upscaler (`libsenseisr.so` — Tencent NCNN Vulkan + CPU NEON fallback):**
  - **`Fast 2×`:** instant FFmpeg Lanczos 2×.
  - **`AI Normal`:** built-in **Real-ESRGAN `general-x4v3`** (`Fast`) + optional download-once **`4x-UltraSharp` FP16** (`Pro US`, `31.9 MB`, SHA-256 verified) with **Realism Blend** (`88% AI + 12%` optical original).
  - **`AI Anime`:** built-in **`RealESRGAN_x4plus_anime_6B`** (`Pro 6B`, 268-layer RRDB) and **`realesr-animevideov3`** (`Fast`).
  - Benchmark-tuned Vulkan tiling, **persistent Vulkan shader pipeline cache (`sr_cache/`)** (up to **2.6× faster** warm runs), smart resolution caps, live per-tile ETA, and `JPG` (`yuvj444p` at ≥95%), lossless `PNG`, and `WEBP` (`-preset photo -method 6`) export.

### AI Upscaler & Enhance — Before / After
Real on-device **4×** upscale (`341×341` → `1364×1364`, zero cloud servers):

| Original (`341×341` · 46 KB) | AI Upscaled 4× (`1364×1364` · 560 KB) |
| :---: | :---: |
| ![Original](docs/upscale-original.jpg) | ![AI Upscaled](docs/upscale-enhanced.jpg) |

#### Side-by-Side Comparison
![Original vs AI Upscaled](docs/upscale-compare.jpg)

#### Zoomed Detail — Face, Hair Lineart & Fence
![Zoomed Original vs AI Upscaled](docs/upscale-zoom.jpg)

### UI, Updates & Privacy
- Pure `#000000` OLED monochrome design with continuous floating animated logo, GPU horizontal motion-blur tab transitions (`Downloader ↔ Studio`, `Video ↔ Image`), and process-wide shared snow particles.
- **Built-in GitHub Update Checker:** automatic Obsidian changelog popup on app open (`Later` or live in-dialog `Download` with progress bar, speed, and SHA-256 verification) + animated **Software Update** card in Settings.
- **Interactive 3D Features Tour (Settings):** 8-chapter keynote showcase pairing a low-end-friendly half-res **OpenGL ES 2.0 GPU shader**, **real phone gyroscope tilt**, **momentum drag-orbit & pinch-to-zoom**, **7 pre-synthesized zero-bloat SFX cues**, real on-device AI Before/After wipe, real computed RGB pixel histograms, and clean cinema mode.
- Optional hidden **Private Vault** with salted SHA-256 PIN, `FLAG_SECURE`, isolated app storage, biometric unlock (`BiometricPrompt`), and 3D armored portal open/lockdown transitions.

---

## Latest Release
Download the signed ARM64 APK from the **[Releases](https://github.com/XYZ-HUB-TEAM/SenseiDown/releases/latest)** page.

- **Version:** `9.9.1` (`versionCode 54`)
- **Min Android:** `7.0` (API 24) · **Target:** Android `14` (API 34) · **ABI:** `arm64-v8a` (16KB page-aligned for Android 15/16)

---

## Repository Layout
```text
app/
  AndroidManifest.xml
  res/                    # Layouts, drawables, animations, raw AI models & yt-dlp
  src/com/videofetch/app/ # Standalone Java source (zero Gradle dependency)
tools/
  build.sh                # aapt2 -> javac -> d8 -> AlignApk -> apksigner pipeline
  AlignApk.java           # ZIP packager with 4-byte ARSC & 16KB .so alignment
  MakeIcons.java          # Icon generator helper
  senseisr.cpp            # Native ARM64 Vulkan/CPU NCNN super-resolution CLI source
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

## Notes & Credits
- Built with [yt-dlp](https://github.com/yt-dlp/yt-dlp), [youtubedl-android](https://github.com/yausername/youtubedl-android), [FFmpeg](https://ffmpeg.org/), [aria2](https://aria2.github.io/), [Tencent NCNN](https://github.com/Tencent/ncnn), [Real-ESRGAN](https://github.com/xinntao/Real-ESRGAN), and `4x-UltraSharp` (downloaded on-demand from Hugging Face with SHA-256 verification).
- Please respect copyright, creator rights, and platform terms when downloading or editing media.
