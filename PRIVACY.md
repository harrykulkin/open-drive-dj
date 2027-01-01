# Privacy & Data Transparency

OpenDriveDJ is designed to be **local-first, verifiable, and minimal**. It runs with **zero external runtime libraries**, **zero telemetry**, **zero login**, and **zero OpenDriveDJ cloud servers**.

## 1. What Stays Strictly On Your Device

| Data | Storage Mechanism | Notes |
| --- | --- | --- |
| **Optional BYOK API Keys** (YouTube Data API v3, OpenAI-compatible / Gemini LLM) | `SharedPreferences` encrypted via `AndroidKeyStore` **AES-256-GCM** (`KeyStoreCipher`) | Never uploaded anywhere except the exact API endpoint you configure. |
| **Listening Taste History** (`LocalTasteStore`) | Private app `SharedPreferences` (bounded to recent queries & play counts) | Used locally to personalize generic requests (e.g. *"play some music"*). Never synced or uploaded. |
| **Synced Lyrics** (`LrclibLyrics`, `LyricsTracker`) | **In-memory only** (ephemeral) | Never written to disk or exported. Cleared when tracks change or the service stops. |
| **UI & Overlay Preferences** | Private app `SharedPreferences` | Player target, overlay mode, mini-bar Y position, TTS rate/pitch, and feature toggles. |

Manifest hardening:
- `android:allowBackup="false"` — prevents cloud/ADB backup extraction of app preferences.
- `android:usesCleartextTraffic="false"` — blocks unencrypted HTTP traffic by default.

## 2. Outbound Network Requests

OpenDriveDJ makes network requests **only** in the following cases:

1. **LRCLIB (`https://lrclib.net`)** *(only default outbound call in Zero-Key mode)*: Queries synced lyrics for the currently playing track title/artist/duration while lyrics tracking is active.
2. **Opt-In Fallback Lyrics Providers (Default OFF)**: Only if you explicitly enable *Fallback providers (NetEase / QQ)* in Settings, queries NetEase/QQ when LRCLIB returns no match.
3. **Opt-In BYOK YouTube Data API v3 (Default Empty)**: Only if you enter your own YouTube API key, calls YouTube Data API v3 directly from your device for search, channel resolution, video description chapters (`videos.list`, 1 unit, cached), and (if opted in) `commentThreads.list`.
4. **Opt-In BYOK LLM Provider (Default NONE)**: Only if you select an LLM provider and enter your own API key, sends your voice/text DJ request directly to your configured OpenAI-compatible or Gemini REST endpoint.

## 3. Permissions Audit

### `core` Flavor (`dev.opendrivedj`, default)
- **Declared**: `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_MICROPHONE`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `WAKE_LOCK`, and `BIND_NOTIFICATION_LISTENER_SERVICE` (for reading active `MediaSession` metadata).
- **Explicitly Excluded**: **Zero** Accessibility permissions (`BIND_ACCESSIBILITY_SERVICE`), zero SMS, contacts, location, calendar, phone/call-log, or external shell permissions.

### `assist` Flavor (`dev.opendrivedj.assist`, opt-in)
- Adds `BIND_ACCESSIBILITY_SERVICE` strictly scoped via `res/xml/browser_unmute_service.xml` to tap YouTube's *"Tap to unmute"* overlay in browser playback (`BrowserUnmutePolicy`).

## 4. Automated Verification

Every commit and pull request runs `scripts/check_clean_repo.sh` in GitHub Actions to verify:
- Zero accessibility service references in `app/src/main` and `app/src/core`
- Zero forbidden dangerous permissions (SMS, contacts, location, calendar, call log)
- Zero hardcoded API keys or secret patterns
