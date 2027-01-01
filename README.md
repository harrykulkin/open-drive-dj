# OpenDriveDJ

Zero-dependency, privacy-first Android Auto voice DJ and real-time synced karaoke overlay app (`dev.opendrivedj`).

## Highlights

- **Zero external runtime dependencies**: Pure Java 17 + Android SDK + `AndroidKeyStore` AES-256-GCM encryption.
- **Minimal permissions**: No SMS, contacts, location, calendar, or external shell permissions.
- **Two product flavors**:
  - `core` (default): Zero accessibility permissions. Full DJ orchestration, Android Auto MediaBrowserService, LRCLIB synced lyrics, and overlay support.
  - `assist`: Adds an opt-in `AccessibilityService` solely for tapping YouTube's "Tap to unmute" overlay in a browser player.
- **BYOK (Bring Your Own Key)**: Optional YouTube Data API v3 key and OpenAI-compatible or Gemini REST LLM API key, encrypted locally with Android Keystore AES-256-GCM.
- **Ephemeral lyrics**: Synced lyrics from LRCLIB live in memory only and are never persisted to disk.

## Architecture

```
app/src/main/java/dev/opendrivedj/
├── lyrics/     # LrclibLyrics, YouTubeMetaEnricher, DescriptionChapterParser, AaLyricFormatter
├── overlay/    # LyricsOverlayManager, FullscreenKaraokeView, MiniFloatingLyricBar
├── playback/   # MediaSessionBridgeService, MediaSessionInspector, PlaybackRouter, PlayerTarget, ActiveTrackContext
├── dj/         # DjIntentParser, DjOrchestrator, YouTubeApiClient, ChannelIdCache, DjLlmClient, LocalTasteStore
├── auto/       # AutoDjMediaService, VoiceInputController, SttEndpointPolicy, SkipPress, ButtonGuard, MediaButtonWakeReceiver, TtsSpeaker
└── settings/   # KeyStoreCipher, SecureSettingsStore, SettingsActivity

app/src/core/java/dev/opendrivedj/assist/
└── BrowserUnmuteHook.java        # No-op stub (0 accessibility permissions)

app/src/assist/java/dev/opendrivedj/assist/
├── BrowserUnmuteHook.java
├── BrowserUnmutePolicy.java
└── BrowserUnmuteAccessibilityService.java
```

## Build & Verify

```bash
# Clean-repo gate
bash scripts/check_clean_repo.sh

# Pure JVM unit tests (with JDK 17)
javac -d build/test-classes \
  app/src/main/java/dev/opendrivedj/auto/SkipPress.java \
  app/src/main/java/dev/opendrivedj/auto/ButtonGuard.java \
  app/src/main/java/dev/opendrivedj/auto/SttEndpointPolicy.java \
  app/src/main/java/dev/opendrivedj/lyrics/DescriptionChapterParser.java \
  app/src/main/java/dev/opendrivedj/lyrics/AaLyricFormatter.java \
  app/src/main/java/dev/opendrivedj/dj/DjIntentParser.java \
  app/src/main/java/dev/opendrivedj/dj/ChannelIdCache.java \
  app/src/main/java/dev/opendrivedj/lyrics/LrclibLyrics.java \
  app/src/assist/java/dev/opendrivedj/assist/BrowserUnmutePolicy.java \
  app/src/test/java/dev/opendrivedj/*.java
java -cp build/test-classes dev.opendrivedj.OpenDriveDjTestRunner

# Android Gradle build (when Gradle is installed)
./gradlew assembleCoreDebug assembleAssistDebug testCoreDebugUnitTest
```

## Permissions (`core` flavor)

- `INTERNET` — LRCLIB lyrics lookup and optional BYOK YouTube/LLM APIs
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` / `FOREGROUND_SERVICE_MICROPHONE` — Android Auto voice DJ session
- `RECORD_AUDIO` — Voice command input
- `SYSTEM_ALERT_WINDOW` — Optional floating / fullscreen karaoke overlay
- `WAKE_LOCK` — Keep active voice session alive while screen is off

The `core` flavor declares **no** `BIND_ACCESSIBILITY_SERVICE`, SMS, contacts, location, or calendar permissions.

## License

Apache-2.0 — see [LICENSE](LICENSE).
