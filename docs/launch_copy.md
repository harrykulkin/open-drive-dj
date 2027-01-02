# OpenDriveDJ — Launch Copy Drafts

> Note: Based on local R8 release build (`accf414`: `core` **102,820 B** / ~100 KB, `assist` **106,808 B** / ~104 KB unsigned). Attach screenshots/GIF from `docs/media/` before posting.

---

## 1. Threads

> **Posting tip:** Keep the main post **link-free** (external links in the post body reduce reach). Put the GitHub link in the **first reply**.

### Korean (Main Post — No Link)
차에서 유튜브나 Brave로 노래 들을 때
진짜 불편한 거 3가지 있잖아요.

1. 핸들 다음곡/이전곡 버튼이 브라우저에서 먹통
2. 모음집·MV 인트로·1시간 반복곡만 틀면 가사 싱크가 다 밀림
3. 음성 DJ 쓰려면 무거운 앱에 로그인·트래커까지 따라옴

그래서 외부 라이브러리 0개, 약 100KB짜리
순수 Java + Android SDK 앱으로 직접 만들었습니다.

- API 키 없이 바로 시작 (Zero-Key)
- 핸들 단압 스킵 / 장압 음성 DJ 호출
- 4-Tier 무서버 자동 가사 싱크 (모음집·반복곡·SponsorBlock 보정)
- 운전 중 미니바 + 동승자 가로 전체화면 노래방
- Apache-2.0 오픈소스, 로그인·클라우드·광고 없음, 기본 `core` 빌드는 접근성 권한 0개

GitHub 공개해 뒀는데, 주소는 첫 댓글에 남겨둘게요.
차에서 유튜브/Brave 듣는 분들 써보고 솔직한 피드백 주시면 반영하겠습니다!

### Korean (First Reply — Link)
GitHub & 서명된 APK 다운로드 (Obtainium 자동 업데이트 지원):
https://github.com/harrykulkin/open-drive-dj/releases/latest

Android Auto에서 보이게 하려면 최초 1회:
설정 → Android Auto → 버전 10번 탭 → 개발자 설정 → '알 수 없는 소스' 체크

### English (Main Post — No Link)
Three things that always broke when listening to YouTube or Brave music in the car:

1. Steering-wheel Next/Prev buttons failing in mobile browsers
2. Synced lyrics falling apart on compilation mixes, MV intros, and 1-hour loops
3. Bloated 150MB+ apps with logins, cloud servers, and trackers just to get voice controls

So I built OpenDriveDJ: a ~100KB, zero-dependency, Apache-2.0 Android Auto voice DJ & real-time synced karaoke lyrics overlay.

- Works out of the box (Zero-Key mode; optional BYOK YouTube/LLM keys encrypted via AndroidKeyStore)
- 4-tier serverless auto lyrics sync (SponsorBlock `music_offtopic`, duration match, CC anchor inference, 1-tap snap)
- Floating mini-bar + landscape passenger karaoke
- Zero trackers, zero cloud backend, zero accessibility permissions in the `core` build

Link & install guide in the first reply 👇

### English (First Reply — Link)
Signed APKs & source (Obtainium-ready):
https://github.com/harrykulkin/open-drive-dj/releases/latest

First-time Android Auto tip: unlock Developer settings (tap Version 10×) and enable **Unknown sources**.

---

## 2. Reddit

### `r/fossdroid`
**Title:** OpenDriveDJ (~100 KB, Apache-2.0, zero runtime deps): privacy-first Android Auto voice DJ & synced karaoke lyrics overlay

**Body:**
I've been building **OpenDriveDJ**, a tiny pure Java 17 + Android SDK app aimed at people who play music from YouTube, Brave, YouTube Music, or Spotify while driving and want steering-wheel voice control + synced lyrics without bloat or trackers.

**Why it might interest r/fossdroid:**
- **Tiny & dependency-free:** `app-core-release.apk` is **~100 KB** minified (`102,820 B` unsigned on `accf414`), **0 external runtime dependencies** (only JUnit/org.json in tests).
- **Clean permission boundary:** The default `core` flavor has **zero accessibility permissions**, no location, SMS, contacts, or calendar permissions. Accessibility (`Tap to unmute` helper for browser YouTube) is completely isolated in an optional `assist` flavor at build time.
- **No backend / no login:** Lyrics are fetched ephemerally from LRCLIB into memory only (never persisted to disk). Optional fallback providers (NetEase/QQ) are off by default.
- **Optional BYOK:** Works immediately in Zero-Key mode; optional YouTube Data API v3 / OpenAI-compatible or Gemini keys are encrypted locally using `AndroidKeyStore` AES-256-GCM (`allowBackup="false"`, `usesCleartextTraffic="false"`).
- **Automated security gate:** CI runs `scripts/check_clean_repo.sh` on every push to verify zero dangerous permissions, zero accessibility leakage in `core`, and zero secrets.
- **Obtainium-friendly:** Signed APKs are published directly on GitHub Releases.

**Limitations / honest notes:**
- It is **not** on Google Play or F-Droid yet; sideloading for Android Auto requires enabling *Developer settings → Unknown sources* once.
- Compilation chapter parsing and smart 5-track auto-play require your own YouTube Data API key (Zero-Key mode launches direct watch URLs / search).

GitHub: https://github.com/harrykulkin/open-drive-dj  
License: Apache-2.0 | Feedback, PRs, and issue reports welcome!

---

### `r/androidapps`
**Title:** [DEV] OpenDriveDJ — a ~100 KB, ad-free Android Auto voice DJ & synced lyrics overlay (even for YouTube mixes, MV intros & 1-hour loops)

**Body:**
Listening to browser/YouTube music on a drive usually runs into the same annoyances: broken steering-wheel skip buttons, lyrics drifting during MV intros/skits, and heavy apps demanding subscriptions.

I built **OpenDriveDJ** (open source, Apache-2.0, **~100 KB** with zero third-party SDKs) to fix those specific gaps:

- **Zero-Key start:** Install and launch search/direct watch playback in Brave, YouTube Music, YouTube, or Spotify with no API keys or accounts.
- **4-tier serverless auto lyrics sync:** Combines local offset cache, studio duration matching (`±2s`), **SponsorBlock `music_offtopic`** compensation, silent YouTube CC → LRCLIB anchor alignment, and **1-Tap Snap** (tap any line in fullscreen karaoke to align & save).
- **Handles tricky YouTube videos:** Description/comment chapter parsing for compilation mixes (`[n/N]`) and modulo wrapping for 1-hour loop tracks (`(반복)`).
- **Driver-safe mini-bar + passenger karaoke:** Translucent 2-line floating bar (remembers drag position) plus a 42sp landscape fullscreen view for passengers.
- **Optional BYOK upgrades:** Add your own YouTube Data API v3 or OpenAI-compatible/Gemini key (stored encrypted on-device) for 5-track queuing and conversational AI DJ planning.

No ads, no analytics, no cloud server, and **no accessibility permission** in the default `core` APK.

Download (GitHub Releases / Obtainium): https://github.com/harrykulkin/open-drive-dj/releases/latest

Happy to answer questions about the sync logic or Android Auto setup!

---

### `r/AndroidAuto`
**Title:** Built an open-source, ~100 KB Android Auto voice DJ & live synced lyrics companion (steering-wheel long press, lyric subtitle mirroring, Brave skip fix)

**Body:**
Sharing a small side project I built for my own commute: **OpenDriveDJ** (Apache-2.0, zero external dependencies, ~100 KB release APK).

**What it adds to Android Auto:**
- **Native `MediaBrowserService`** with quick actions for **Ask DJ** and **Lyrics Overlay**.
- **Steering-wheel skip ergonomics:**
  - Short press `Next` / `Prev` uses native skipping when available, or falls back to an internal 5-track queue on mobile browsers like Brave that don't expose next-track actions. (`Prev` restarts if > 3s elapsed, jumps back if ≤ 3s.)
  - Long press (`≥ 600ms`) triggers hands-free voice DJ input without touching the screen.
- **Now Playing lyric mirroring (optional):** Mirrors the active synced lyric line into the Android Auto subtitle.
- **Passenger karaoke & floating mini-bar:** Phone-side 2-line translucent bar and a landscape 42sp fullscreen view with **1-Tap Snap** sync tuning (`-2s / -0.5s / +0.5s / +2s` or tap any line).
- **Compilation & 1-hour loop support:** Tracks chapters in mix videos and wraps playback time modulo track length for 1-hour loops.

**Sideloading note:** Because it's distributed via GitHub Releases (not Play Store), you'll need to enable **Android Auto → Developer settings → Unknown sources** once (tap *Version* 10 times in AA settings).

**Privacy:** No login, no telemetry, no cloud backend, and zero accessibility permissions in the default `core` build (`app-core-release.apk`). An optional `assist` APK exists solely if you want auto-tap for YouTube's *"Tap to unmute"* overlay in mobile browsers.

Source & signed APKs: https://github.com/harrykulkin/open-drive-dj

Would love to hear how it behaves on different head units and phones!

---

## 3. 국내 커뮤니티

### 클리앙 (개발기 / 유용한 앱 정보 공유 톤)
**제목:** [오픈소스] ~100KB, 의존성 0개 Android Auto 음성 DJ & 실시간 싱크 가사 앱 (OpenDriveDJ)

**본문:**
안녕하세요. 차에서 유튜브/Brave로 음악을 들을 때 불편한 점들을 해결하려고 직접 만든 오픈소스 Android 앱 **OpenDriveDJ**를 공유합니다.

**만든 이유**
1. 모바일 브라우저(Brave 등)에서 핸들 다음곡/이전곡 버튼이 제대로 동작하지 않는 문제
2. 유튜브 모음집, MV 인트로/스킷, 1시간 반복 영상에서 일반 가사 앱의 싱크가 계속 어긋나는 문제
3. 가사/음성 DJ 기능 하나 쓰자고 수십~수백 MB 앱에 로그인·트래커까지 깔기 싫었던 점

**기술/프라이버시 포인트**
- **순수 Java 17 + Android SDK** (외부 런타임 의존성 0개, `core` 릴리즈 APK 약 100KB)
- **Apache-2.0 오픈소스**, 로그인·광고·클라우드 백엔드 없음
- **기본 `core` 빌드 접근성 권한 0개** (브라우저 음소거 해제 보조용 `AccessibilityService`는 `assist` 플레이버로 빌드 시점 완전 분리)
- **4-Tier 무서버 자동 가사 싱크**: 로컬 캐시 → 스튜디오 길이 판별(`±2s`) → SponsorBlock `music_offtopic` 보정 → YouTube CC → LRCLIB 중앙값 역산(CC 텍스트 미표시) → 가사 줄 탭 **1-Tap 스냅**
- **모음집 챕터(`[n/N]`) / 1시간 반복곡 모듈로 싱크(`(반복)`) / 커버·리메이크 원곡 폴백(`(원곡)`)**
- API 키 없이 바로 쓰는 **Zero-Key 모드** 지원 (원할 경우 YouTube/LLM API 키를 `AndroidKeyStore` AES-256-GCM 암호화로 로컬 저장해 확장)

**설치 및 사용 안내**
- GitHub Releases(서명 APK) 또는 Obtainium 자동 업데이트 지원: https://github.com/harrykulkin/open-drive-dj/releases/latest
- Android Auto에 표시하려면 최초 1회: 휴대폰 **설정 → Android Auto → 버전 10번 탭 → 개발자 설정 → '알 수 없는 소스'** 체크

직접 쓰면서 다듬는 중이라, 다양한 차종/헤드유닛에서의 동작 피드백이나 버그 제보 대환영합니다!

---

### 뽐뿌 (실용 혜택 중심)
**제목:** [무료/오픈소스] 차에서 유튜브 들을 때 핸들 버튼·실시간 가사 해결해주는 초경량 앱 (~100KB, 광고X)

**본문:**
차에서 유튜브나 Brave 브라우저로 노래 틀어놓으시는 분들께 유용할 만한 무료 오픈소스 앱 공유합니다.

**핵심 장점**
- **약 100KB 초경량** / 광고·로그인·트래커 없음
- **핸들 버튼 해결**: 짧은 클릭 다음/이전곡 (Brave에서도 내부 대기열로 넘김), 길게 누르면 음성 DJ 호출
- **실시간 싱크 가사**: 미니 플로팅 바 + 동승자용 가로 전체화면 노래방 모드
- **어려운 영상도 싱크 맞춤**: MV 인트로(SponsorBlock 보정), 모음집 챕터 자동 전환, 1시간 반복곡 싱크 유지, 안 맞으면 가사 줄 한 번 탭해서 즉시 고정
- **한국어 음성 인식/TTS 완벽 지원** + API 키 없이 설치 후 바로 사용 가능
- **보안 깔끔**: 기본 `core` 버전은 접근성 권한 없음, 오픈소스(Apache-2.0)로 코드 전체 공개

**다운로드 (서명 APK, `app-core-release.apk` 권장)**
https://github.com/harrykulkin/open-drive-dj/releases/latest
(Obtainium에 위 저장소 주소 넣으면 업데이트 자동 추적됩니다)

**AA 연결 팁**: Play 스토어 외 설치 앱이라 최초 1회 **Android Auto 설정 → 버전 10번 탭 → 개발자 설정 → '알 수 없는 소스' 체크**가 필요합니다.

---

### Android Auto 네이버 카페 등 (AA 사용자 커뮤니티)
**제목:** [오픈소스 공유] AA 핸들 음성 DJ + 실시간 싱크 가사 오버레이 (OpenDriveDJ, ~100KB/무료)

**본문:**
회원님들 안녕하세요! 안드로이드 오토 환경에서 유튜브/Brave/유튜브 뮤직/스포티파이를 좀 더 편하게 쓰고 싶어서 만든 오픈소스 앱 **OpenDriveDJ** 공유해 봅니다.

**주요 기능**
- **AA 네이티브 연동**: 안드로이드 오토 화면에서 'DJ에게 요청', '가사 오버레이' 바로 실행 & 현재 가사 줄 AA 부제목 미러링(옵션)
- **핸들 단압/장압 제어**: 다음/이전곡 짧게 눌러 넘기기(Brave 포함), 길게(0.6초+) 눌러 화면 안 만지고 음성 DJ 호출
- **플로팅 미니바 & 동승자 가라오케**: 내비 위에 반투명 2줄 가사 미니바 띄우거나, 동승자용 가로 전체화면 노래방으로 확대
- **모음집·1시간 반복곡·MV 인트로 자동 보정**: 인트로 구간은 SponsorBlock으로 건너뛰고, 1시간 반복곡도 끝까지 가사가 따라옵니다.
- **초경량 & 안전**: 외부 라이브러리 없는 ~100KB 앱, 광고/계정 로그인/접근성 권한 없음(`core` 버전 기준)

**설치 방법**
1. GitHub Releases에서 **`app-core-release.apk`** 다운로드 및 설치  
   https://github.com/harrykulkin/open-drive-dj/releases/latest
2. 휴대폰 **Android Auto 설정 → 맨 아래 '버전' 10번 연속 탭 → 우측 상단 ⋮ → 개발자 설정 → '알 수 없는 소스' 체크**
3. 차량 재연결 후 앱 내 권한 체크리스트(알림 접근, 오버레이, 마이크, 알림) 허용

*(브라우저 유튜브의 '음소거 해제' 자동 탭까지 필요하신 분만 선택형 `app-assist-release.apk`를 쓰시면 됩니다.)*

차종·헤드유닛마다 동작이 다를 수 있어서, 써보시고 불편하거나 잘 안 되는 부분 댓글 남겨주시면 확인해서 개선하겠습니다!
