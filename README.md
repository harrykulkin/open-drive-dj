<div align="center">

# OpenDriveDJ

**~100 KB. Zero dependencies. Apache-2.0. Hands-free Android Auto voice DJ & real-time synced karaoke lyrics.**

*Fix broken steering-wheel skip buttons in Brave/YouTube, keep synced lyrics locked on compilation mixes & 1-hour loops, and skip the 150 MB+ bloat, logins, and trackers.*

[English](README.md) · [한국어](README.ko.md) · [Privacy](PRIVACY.md) · [Releases](https://github.com/harrykulkin/open-drive-dj/releases/latest)

[![CI](https://github.com/harrykulkin/open-drive-dj/actions/workflows/ci.yml/badge.svg)](https://github.com/harrykulkin/open-drive-dj/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Zero Dependencies](https://img.shields.io/badge/Runtime_Deps-0-brightgreen.svg)](#why-opendrivedj)
[![Core Release APK](https://img.shields.io/badge/Core_Release_APK-~100_KB-informational.svg)](#product-flavors-core-vs-assist)
[![Android API](https://img.shields.io/badge/Android-API_26--35-3DDC84.svg)](#build--verify)

</div>

---

## Screenshots & Demo

> *Visual captures coming soon — drop assets into [`docs/media/`](docs/media/README.md).*

| 15s Driving Demo (`demo-15s.gif`) |
| :---: |
| *`docs/media/demo-15s.gif` — Ask DJ on steering wheel → playback → synced lyrics* |

| Mini Floating Bar | Fullscreen Karaoke | DJ Chat Launcher |
| :---: | :---: | :---: |
| *`docs/media/screenshot-minibar.png`* | *`docs/media/screenshot-karaoke.png`* | *`docs/media/screenshot-dj-chat.png`* |

---

## Why OpenDriveDJ?

Listening to YouTube or browser-based music in the car usually breaks down in three frustrating ways:
1. Steering-wheel **Next / Prev** buttons fail or lose queue context in mobile browsers like Brave.
2. Voice DJ requests lock you into one cloud subscription, or force heavy 150 MB+ apps with trackers.
3. Synced lyrics apps fall apart on **multi-song compilation mixes**, **MV intros / mid-song skits**, and **1-hour loop videos**.

**OpenDriveDJ** solves all three in a **~100 KB pure Java 17 + Android SDK app** with **zero external runtime dependencies**, **zero login**, **zero telemetry**, and **zero accessibility permissions** in the default `core` build.

- **Works out of the box (Zero-Key Mode)**: No API keys required to start — `YouTubeZeroKeyResolver` opens the first organic YouTube watch URL directly in Brave/browser (with an `O(N)` scanner, watchdog, and search fallback), or launches search in YouTube Music / Spotify.
- **Optional BYOK Superpowers**: Bring your own YouTube Data API v3 key and/or OpenAI-compatible or Gemini REST API key (encrypted on-device with `AndroidKeyStore` AES-256-GCM) for auto-play, smart 5-track queuing, AI multi-query DJ planning & spoken intros inside the chat launcher, and compilation tracklists.
- **4-Tier Auto Lyrics Sync (Serverless)**: Combines local offset cache (`SyncOffsetStore`, `videoId` or `artist|title|durationBucket`), studio duration detection (`±2s`), **SponsorBlock `music_offtopic`** non-music segment compensation, **YouTube CC → LRCLIB** median anchor inference (without displaying CC text), and **1-Tap Snap** in fullscreen karaoke.
- **Driver-Safe Glanceability + Passenger Karaoke**: Draggable translucent mini-bar, expandable landscape fullscreen karaoke with live sync offset tuning (`-2s / -0.5s / +0.5s / +2s` + tap any line to snap & save), and optional Android Auto Now Playing subtitle mirroring.
- **Verifiably Minimal & Private**: No cloud backend, ephemeral in-memory lyrics only (never written to disk), and an automated CI security gate (`scripts/check_clean_repo.sh`).

---

## Key Features

### 1. Android Auto & Steering-Wheel Voice DJ
- **Native `MediaBrowserService` (`AutoDjMediaService`)**: Appears directly in Android Auto with **Ask DJ** and **Lyrics Overlay** quick actions.
- **Smart Steering-Wheel Controls (`SkipPress`)**:
  - **Short press `Next` / `Prev`**: Skips tracks natively, or seamlessly falls back to OpenDriveDJ's internal 5-track `DjQueue` on players (like Brave) that lack native next-track actions. `Prev` restarts the current track when `> 3s` elapsed and jumps to the previous track when `<= 3s`.
  - **Long press (`>= 600ms`)**: Starts hands-free voice DJ listening without touching the screen.
- **Clean Queue Filtering (`DjQueue`)**: Automatically filters out `#shorts`, teasers, trailers, previews, and duplicate videos.
- **Local Taste Memory (`LocalTasteStore`)**: When you give generic requests like *"play some music"* or *"노래 추천"*, OpenDriveDJ draws from your private on-device listening history instead of generic boilerplate queries.

### 2. Real-Time Synced Lyrics Engine
- **Ephemeral LRCLIB Lookup**: Fetches synced LRC lyrics into memory only — nothing is ever persisted to storage.
- **Compilation & Mix Chapter Tracking**: Extracts timestamps from YouTube video descriptions (`DescriptionChapterParser`) and optional comment tracklists (`CommentTracklistParser`, 1 YouTube API quota unit/video, cached) to automatically switch lyrics for every song inside a mix (`[n/N]` badge).
- **1-Hour Loop Modulo Sync**: Detects repeated single-track loop videos and wraps playback position by track duration so synced lyrics keep running accurately across every repeat (`(반복)` badge).
- **Cover & Remake Fallback**: When a YouTube cover or remake fails artist+title matching, retries title-only lookup against the original song (`(원곡)` badge).
- **Opt-In Fallback Providers (Default OFF)**: Optional NetEase / QQ Music fallback for regional or indie tracks missing from LRCLIB.

### 3. Floating Mini-Bar & Fullscreen Passenger Karaoke
- **Floating Mini-Bar (`MiniFloatingLyricBar`)**: 85% translucent dark slate overlay with 2-line synced lyrics (current + next), chapter/loop badge, remembered vertical drag position, and one-tap controls (`⏮ / ⏯ / ⏭ / ⤢ / ✕`).
- **Fullscreen Karaoke (`FullscreenKaraokeView`)**: High-contrast 42sp active lyric line with previous/next preview, cutout/system-bar inset safety for landscape passenger use, live timing chips (`-2s`, `-0.5s`, `+0.5s`, `+2s`), and **1-Tap Snap** (tap any lyric line to align & persist the offset locally).
- **Android Auto Subtitle Mirroring**: Optionally mirrors the active lyric line to the Android Auto Now Playing subtitle.

### 4. Conversational DJ Chat Launcher, Shortcut & Deep Link (`DjRemoteActivity`)
- Opens directly into a minimal dark **DJ chat interface** with welcome message, quick suggestion chips (*Chill drive*, *Upbeat pop*, *Recommend a song*, *Show lyrics*), voice mic button, inline candidate cards, compact playback strip, and a gear icon for Settings.
- **BYOK LLM Chat Planning**: When an OpenAI-compatible or Gemini API key is configured, `DjLlmClient.planFromUtterance()` powers natural-language query refinement and displays a short AI DJ reply bubble (falls back seamlessly to direct search if unconfigured or unreachable).
- **Direct Intent & Deep Link**: Supports `dev.opendrivedj.action.ASK_DJ` (`EXTRA_QUERY`), home-screen **Ask DJ** shortcut, and `opendrivedj://ask?q=...` deep links with **zero extra ports or external servers**.

### 5. 4-Tier Serverless Auto Lyrics Sync
- **Tier 0 (`SyncOffsetStore`)**: Persistent local cache keyed by `videoId` (or `artist|title|durationBucket` composite key for external Brave `MediaSession` tracks) with an extensible multi-anchor model.
- **Tier 1-① (Studio Duration Match)**: Automatically assumes `offset = 0` when `|videoDuration - lrclibDuration| <= 2,000ms`.
- **Tier 1-② (`SponsorBlockClient` `music_offtopic`)**: Fetches non-music intro/skit/outro segments (2.5s timeout, 404 cached empty) and computes music-only elapsed time.
- **Tier 1-③ (`YouTubeCaptionSync`)**: Fuzzy-matches YouTube `timedtext` cues against LRCLIB lines to infer a median offset silently (never displays CC text on screen).
- **Tier 3 (1-Tap Snap)**: Tap any lyric line in fullscreen karaoke to snap `offset = lineTimeMs - baseMusicPosMs` and persist locally (existing `±0.5s` / `±2s` buttons also auto-save).

### 6. Supported Players & Languages
- **Player Targets**: Brave Browser, YouTube Music, YouTube, Spotify, or **Any Active Player**.
- **Bilingual Support (`en` & `ko-KR`)**: Full English (`values/`) and Korean (`values-ko/`) UI, Android Auto items, spoken DJ replies, locale-aware speech recognition (STT), and Neural/Network TTS with automatic Google TTS fallback when the device's default engine lacks locale voice data.

---

## Zero-Key vs. BYOK Mode

| Capability | Zero-Key (Default) | + YouTube Data API v3 (BYOK) | + LLM API Key (BYOK) |
| --- | :---: | :---: | :---: |
| Floating & Fullscreen Synced Lyrics (LRCLIB) | Yes | Yes | Yes |
| 1-Hour Loop Modulo Sync & AA Lyric Subtitle | Yes | Yes | Yes |
| Steering-Wheel Controls & Voice Commands | Yes | Yes | Yes |
| Player Search Launch (Brave / YTM / YT / Spotify) | Yes | Yes | Yes |
| Auto-Play Direct Track & 5-Track `DjQueue` | — | Yes | Yes |
| Candidate List in Native DJ Remote | — | Yes | Yes |
| Cover / Remake Original-Lyrics Fallback | Yes | Yes | Yes |
| Compilation Chapters (`videos.list`) & Opt-In Comment Tracklists | — | Yes (1 unit/video, cached) | Yes |
| Natural-Language Multi-Query DJ Planning & Spoken Intro | — | — | Yes (OpenAI-compat / Gemini REST) |

---

## Product Flavors (`core` vs. `assist`)

OpenDriveDJ separates accessibility completely at build time:

| Flavor | Application ID | Release APK Size (measured) | Accessibility Permission | Intended Use |
| --- | --- | :---: | :---: | --- |
| **`core`** *(default)* | `dev.opendrivedj` | **~100 KB** (`102,820 B`*) | **None (0)** | Everyday Android Auto DJ, synced lyrics, mini-bar, karaoke, and DJ chat launcher. |
| **`assist`** *(opt-in)* | `dev.opendrivedj.assist` | **~104 KB** (`106,808 B`*) | `BIND_ACCESSIBILITY_SERVICE` | Adds a single-purpose `AccessibilityService` to tap YouTube's *"Tap to unmute"* overlay in browser playback and auto-open the lyrics overlay after confirmed unmute. |

*\*Measured on local unsigned R8 release builds from `accf414`; signed release APKs add ~1–2 KB.*

---

## Quick Start

1. **Install** the signed `app-core-release.apk` from [GitHub Releases](https://github.com/harrykulkin/open-drive-dj/releases/latest) (or build from source below).
   - **Obtainium (recommended for auto-updates)**: Add `https://github.com/harrykulkin/open-drive-dj` and filter assets for `app-core-release.apk`.
2. **Enable Android Auto for sideloaded apps** (one-time step):
   - Open phone **Settings → Connected devices → Android Auto** (or the **Android Auto** app settings).
   - Scroll to **Version** and tap it **10 times** to unlock Developer Mode.
   - Tap **⋮ (top right) → Developer settings** and check **Unknown sources**.
   - Reconnect your phone to the car / head unit.
3. **Grant permissions** in the in-app **Permissions Checklist**:
   - **Notification Access** — reads active `MediaSession` metadata & playback position.
   - **Overlay Permission** — displays the floating mini-bar and fullscreen karaoke view.
   - **Microphone (`RECORD_AUDIO`)** — listens for voice DJ commands.
   - **Notifications (`POST_NOTIFICATIONS`)** — Android 13+ foreground service notification for active sessions.
4. **Choose your Player Target** (Brave, YouTube Music, YouTube, Spotify, or Any Active Player) and start immediately in **Zero-Key Mode**, or optionally enter your own YouTube / LLM keys (saved encrypted via `AndroidKeyStore` AES-256-GCM).

### Example Voice / DJ Remote Commands
- **English**: *"Play Through the Night by IU"*, *"Play chill driving playlist"*, *"Next"*, *"Previous"*, *"Pause"*, *"Show lyrics"*, *"What's playing?"*
- **한국어**: *"아이유 밤편지 틀어줘"*, *"드라이브할 때 듣기 좋은 노래 추천"*, *"다음곡"*, *"이전곡"*, *"가사 보여줘"*, *"지금 무슨 노래야?"*

---

## Privacy & Security

See [PRIVACY.md](PRIVACY.md) for the full data-flow breakdown.

- **Zero Runtime Dependencies**: No third-party SDKs, no analytics, no crash reporters, no ad networks.
- **Zero Cloud Backend**: API calls go directly from your device to LRCLIB (and only the optional providers/BYOK endpoints you explicitly configure).
- **Hardware-Backed Key Encryption**: BYOK keys are encrypted with `AndroidKeyStore` AES-256-GCM (`allowBackup="false"`, `usesCleartextTraffic="false"`).
- **Ephemeral Lyrics**: Synced lyrics live strictly in memory and are never cached on disk.
- **Automated Clean-Repo Gate**: Every push runs `scripts/check_clean_repo.sh` in CI to verify zero accessibility references in `core`, zero dangerous permissions (SMS, contacts, location, calendar, call log), and zero leaked secrets.

---

## Architecture

```text
app/src/main/java/dev/opendrivedj/
├── auto/       # AutoDjMediaService, VoiceInputController, SttEndpointPolicy,
│               # SkipPress, ButtonGuard, CarConnectionState, MediaButtonWakeReceiver, TtsSpeaker
├── dj/         # DjIntentParser, DjOrchestrator, DjQueue, DjRemoteActivity,
│               # DjRemoteActionPlanner, YouTubeApiClient, YouTubeZeroKeyResolver,
│               # ChannelIdCache, DjLlmClient, LocalTasteStore
├── lyrics/     # LrclibLyrics, LrclibFetcher, FallbackLyricsFetcher,
│               # SyncTimeline, SyncOffsetStore, SponsorBlockClient, YouTubeCaptionSync,
│               # YouTubeMetaEnricher, DescriptionChapterParser, CommentTracklistParser, AaLyricFormatter
├── overlay/    # LyricsOverlayManager, LyricsTracker, LyricsTrackerState,
│               # MiniFloatingLyricBar, FullscreenKaraokeView
├── playback/   # MediaSessionBridgeService, MediaSessionInspector,
│               # PlaybackRouter, PlaybackSkipPolicy, PlayerTarget, ActiveTrackContext
└── settings/   # KeyStoreCipher, SecureSettingsStore, SettingsActivity

app/src/core/java/dev/opendrivedj/assist/
└── BrowserUnmuteHook.java        # No-op stub (0 accessibility permissions)

app/src/assist/java/dev/opendrivedj/assist/
├── BrowserUnmuteHook.java
├── BrowserUnmutePolicy.java
└── BrowserUnmuteAccessibilityService.java
```

---

## Build & Verify

Requires **JDK 17** and **Android SDK API 35**.

```bash
# 1. Run the clean-repo security gate (7 checks)
bash scripts/check_clean_repo.sh

# 2. Run pure-JVM unit tests (core + assist) and build both debug APKs
./gradlew testCoreDebugUnitTest testAssistDebugUnitTest assembleCoreDebug assembleAssistDebug --no-daemon
```

Output APKs:
- `app/build/outputs/apk/core/debug/app-core-debug.apk`
- `app/build/outputs/apk/assist/debug/app-assist-debug.apk`

---

## Permissions (`core` flavor)

- `INTERNET` — LRCLIB lyrics lookup and optional BYOK YouTube / LLM REST calls
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` / `FOREGROUND_SERVICE_MICROPHONE` — active Android Auto voice DJ session
- `RECORD_AUDIO` — hands-free voice command input
- `POST_NOTIFICATIONS` — foreground service status notification on Android 13+
- `SYSTEM_ALERT_WINDOW` — optional floating mini-bar and fullscreen karaoke overlay
- `WAKE_LOCK` — keep active voice session alive while screen is off

The `core` flavor declares **no** `BIND_ACCESSIBILITY_SERVICE`, SMS, contacts, location, calendar, or call permissions.

---

## License

Apache-2.0 — see [LICENSE](LICENSE).
