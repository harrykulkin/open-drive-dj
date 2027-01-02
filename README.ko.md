<div align="center">

# OpenDriveDJ

**~100 KB · 외부 의존성 0개 · Apache-2.0 — Android Auto 핸들 음성 DJ & 실시간 싱크 가사 오버레이**

*Brave·유튜브에서 안 먹히는 핸들 다음/이전곡을 살리고, 모음집·MV 인트로·1시간 반복곡까지 가사 싱크를 맞춥니다. 로그인·광고·트래커·150MB 덩치 없이.*

[English](README.md) · [한국어](README.ko.md) · [Privacy](PRIVACY.md) · [Releases](https://github.com/harrykulkin/open-drive-dj/releases/latest)

[![CI](https://github.com/harrykulkin/open-drive-dj/actions/workflows/ci.yml/badge.svg)](https://github.com/harrykulkin/open-drive-dj/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Zero Dependencies](https://img.shields.io/badge/Runtime_Deps-0-brightgreen.svg)](#왜-opendrivedj인가요)
[![Core Release APK](https://img.shields.io/badge/Core_Release_APK-~100_KB-informational.svg)](#빌드-플레이버-core-vs-assist)
[![Android API](https://img.shields.io/badge/Android-API_26--35-3DDC84.svg)](#빌드-및-검증)

</div>

---

## 스크린샷 & 데모

> *시각 자료 준비 중 — 캡처 파일은 [`docs/media/`](docs/media/README.md)에 추가할 예정입니다.*

| 15초 주행 데모 (`demo-15s.gif`) |
| :---: |
| *`docs/media/demo-15s.gif` — 핸들 음성 DJ 요청 → 재생 → 실시간 싱크 가사* |

| 플로팅 미니바 | 동승자 전체화면 가라오케 | DJ 채팅 런처 |
| :---: | :---: | :---: |
| *`docs/media/screenshot-minibar.png`* | *`docs/media/screenshot-karaoke.png`* | *`docs/media/screenshot-dj-chat.png`* |

---

## 왜 OpenDriveDJ인가요?

차에서 유튜브나 브라우저(Brave 등)로 음악을 들을 때 누구나 한 번쯤 겪는 세 가지 불편이 있습니다.
1. 모바일 브라우저에서는 핸들 **다음곡 / 이전곡** 버튼이 제대로 안 먹히거나 대기열이 끊깁니다.
2. 음성 DJ를 쓰려면 특정 플랫폼 구독이나 150MB 넘는 무거운 앱, 계정 연동·클라우드 서버가 필요합니다.
3. 일반 가사 앱은 **유튜브 모음집(플레이리스트 영상)**, **MV 인트로/중간 스킷**, **1시간 반복 재생 영상**에서 가사 싱크가 완전히 망가집니다.

**OpenDriveDJ**는 이 세 가지를 **외부 런타임 라이브러리 0개**, **~100 KB 순수 Java 17 + Android SDK** 앱 하나로 해결합니다. 로그인·클라우드 백엔드·트래커가 없으며, 기본 `core` 빌드에는 **접근성(Accessibility) 권한이 단 하나도 없습니다**.

- **API 키 없이 즉시 시작 (Zero-Key 바로 재생)**: `YouTubeZeroKeyResolver`(`O(N)` 파서·캐시·워치독 폴백)가 YouTube 첫 결과를 찾아 Brave/브라우저에서 바로 재생하거나, YouTube Music·Spotify 검색을 즉시 실행합니다.
- **필요할 때만 확장하는 BYOK**: 본인 소유의 YouTube Data API v3 키나 OpenAI 호환 / Gemini REST API 키를 넣으면 대화형 채팅 내 AI 선곡·멘트(`DjLlmClient.planFromUtterance()`), 자동 재생, 5곡 스마트 대기열(`DjQueue`), 댓글 선곡표까지 확장됩니다(모든 키는 기기 내 `AndroidKeyStore` AES-256-GCM으로 암호화).
- **4-Tier 무서버 자동 가사 싱크**: 로컬 캐시(`SyncOffsetStore`: `videoId` 우선 / `artist|title|durationBucket` 복합키), 스튜디오 음원 길이 판별(`±2s`), **SponsorBlock `music_offtopic`** 비음악 구간 보정, **YouTube CC → LRCLIB** 중앙값 앵커 역산(CC 텍스트 미표시), **1-Tap 스냅**(가사 줄 탭 시 즉시 저장)을 결합했습니다.
- **운전 중 한눈에 보는 미니바 + 동승자 가로 전체화면 노래방**: 반투명 드래그 미니바, 동승자용 대형 42sp 전체화면 가라오케(`-2s / -0.5s / +0.5s / +2s` 및 가사 줄 탭 스냅), Android Auto Now Playing 자막 미러링까지 지원합니다.
- **한국어(`ko-KR`) & 영어 정식 지원**: 설정/채팅 런처/가라오케/Android Auto UI, 음성 인식(STT), TTS 음성 응답(기본 엔진 미지원 시 Google TTS 자동 폴백)까지 한국어를 완벽 지원합니다.

---

## 핵심 기능

### 1. Android Auto & 핸들 버튼 음성 DJ
- **Android Auto 네이티브 연동 (`AutoDjMediaService`)**: Android Auto 화면에서 **DJ에게 요청** · **가사 오버레이**를 바로 실행할 수 있습니다.
- **스마트 핸들 버튼 (`SkipPress`)**:
  - **짧게 누르기 (`다음곡` / `이전곡`)**: 플레이어 기본 넘김을 시도하고, Brave처럼 다음곡 액션을 지원하지 않는 브라우저에서는 OpenDriveDJ 내부 5곡 대기열(`DjQueue`)로 매끄럽게 넘깁니다. 이전곡은 재생 3초 초과 시 처음으로, 3초 이하일 때 이전곡으로 이동합니다.
  - **길게 누르기 (`0.6초 이상`)**: 화면을 만지지 않고 핸즈프리 음성 DJ를 바로 호출합니다.
- **노이즈 필터링 큐 (`DjQueue`)**: `#shorts`, 티저, 예고편, 중복 영상을 자동으로 걸러냅니다.
- **기기 내 취향 기억 (`LocalTasteStore`)**: *"노래 틀어줘"*, *"신나는 노래 추천"* 같은 막연한 요청에는 외부 업로드 없이 기기 안에만 저장된 최근 청취 기록을 반영합니다.

### 2. 모음집·1시간 반복곡까지 잡는 실시간 싱크 가사
- **휘발성 인메모리 LRCLIB 가사**: 가사는 메모리에만 잠시 머물며 디스크에 저장하지 않습니다.
- **모음집 챕터 & 댓글 선곡표 파싱**: 유튜브 설명란 챕터(`DescriptionChapterParser`)와 선택형 댓글 선곡표(`CommentTracklistParser`, 영상당 YouTube API 1 unit·캐시)를 읽어 `[n/N]` 배지와 함께 현재 구간 곡의 가사를 자동 매칭합니다.
- **1시간 반복곡 모듈로 싱크**: 단일 곡 반복 영상을 감지해 원곡 길이 기준으로 재생 위치를 모듈로 연산, 끝까지 싱크가 밀리지 않습니다(`(반복)` 배지 표시).
- **커버·리메이크 원곡 가사 폴백**: 유튜브 커버/리메이크 영상에서 가수+제목 매칭이 실패하면 제목 기반 원곡 가사로 자동 폴백합니다(`(원곡)` 배지 표시).
- **선택형 보조 가사 소스 (기본 OFF)**: LRCLIB에 없는 인디·해외곡을 위해 NetEase / QQ 보조 검색을 원할 때만 켤 수 있습니다.

### 3. 반투명 플로팅 미니바 & 동승자 전체화면 가라오케
- **플로팅 미니바 (`MiniFloatingLyricBar`)**: 내비게이션·다른 앱 위에 85% 반투명 다크 바 형태로 띄워 현재/다음 2줄 가사, 챕터·반복 배지, 컨트롤(`⏮ / ⏯ / ⏭ / ⤢ / ✕`)을 제공합니다. 세로 드래그 위치도 자동 기억합니다.
- **동승자 가로 전체화면 가라오케 (`FullscreenKaraokeView`)**: 42sp 대형 현재 가사와 이전/다음 줄 미리보기, 노치/상태바 안전 여백, 실시간 싱크 보정 칩(`-2s`, `-0.5s`, `+0.5s`, `+2s`), **1-Tap 스냅**(가사 줄 탭 시 즉시 보정·저장)을 제공합니다.
- **Android Auto 가사 자막 미러링**: 재생 중인 현재 가사 줄을 Android Auto Now Playing 부제목으로 띄울 수 있습니다(옵션).

### 4. 대화형 DJ 채팅 런처 · 바로가기 · 딥링크 (`DjRemoteActivity`)
- 앱을 열면 곧바로 다크 **대화형 DJ 채팅 화면**(빠른 칩: *드라이브 Chill*, *신나는 팝*, *노래 추천*, *가사 보여줘*, 마이크 음성 입력, 인라인 후보 카드, 상단 재생 컨트롤, 우측 설정 기어)이 열립니다.
- **BYOK LLM 채팅 연동**: OpenAI 호환 / Gemini API 키를 넣으면 `DjLlmClient.planFromUtterance()`가 요청을 다듬어 AI DJ 멘트 버블과 함께 선곡을 실행합니다(키 없음/실패 시 자동으로 일반 검색 폴백).
- **직접 호출 & 딥링크**: 홈 화면 **DJ 부르기** 바로가기, `dev.opendrivedj.action.ASK_DJ`(`EXTRA_QUERY`), `opendrivedj://ask?q=...` 딥링크를 **별도 포트·서버 없이** 지원합니다.

### 5. 4-Tier 무서버 자동 가사 싱크
- **Tier 0 (`SyncOffsetStore`)**: `videoId` 우선, 외부 Brave `MediaSession` 곡은 `(artist|title|durationBucket)` 복합키로 로컬 영구 저장(다중 앵커 확장 구조).
- **Tier 1-① (스튜디오 길이 판별)**: `|영상 길이 - LRCLIB 길이| <= 2,000ms`이면 기본 `offset = 0`.
- **Tier 1-② (`SponsorBlockClient` `music_offtopic`)**: 인트로·중간 스킷·아웃트로 비음악 구간을 빼서 음악 경과시간을 자동 계산(2.5s 타임아웃, 404 정상 빈값 캐시).
- **Tier 1-③ (`YouTubeCaptionSync`)**: YouTube `timedtext` 자막과 LRCLIB 가사를 fuzzy 매칭해 중앙값 오프셋을 조용히 역산(CC 텍스트 미표시).
- **Tier 3 (1-Tap 스냅)**: 전체화면 가라오케에서 가사 줄을 탭하면 즉시 `offset = lineTimeMs - baseMusicPosMs`로 고정·저장(`±0.5s`/`±2s` 버튼도 자동 저장).

---

## Zero-Key vs. BYOK 비교

| 기능 | Zero-Key (기본) | + YouTube API v3 (BYOK) | + LLM API 키 (BYOK) |
| --- | :---: | :---: | :---: |
| 실시간 싱크 가사 (미니바 / 전체화면 / LRCLIB) | 지원 | 지원 | 지원 |
| 1시간 반복곡 모듈로 싱크 & AA 자막 미러링 | 지원 | 지원 | 지원 |
| 핸들 단/장압 제어 & 음성 명령 | 지원 | 지원 | 지원 |
| 플레이어 검색 실행 (Brave / YTM / YT / Spotify) | 지원 | 지원 | 지원 |
| 자동 선곡·바로 재생 & 5곡 스마트 대기열(`DjQueue`) | — | 지원 | 지원 |
| DJ 리모컨 검색 후보 목록 선택 | — | 지원 | 지원 |
| 커버·리메이크 원곡 가사 자동 폴백 | 지원 | 지원 | 지원 |
| 모음집 챕터(`videos.list`) & 댓글 선곡표 파싱 | — | 지원 (영상당 1 unit·캐시) | 지원 |
| 자연어 AI 멀티쿼리 선곡 & DJ 음성 멘트 | — | — | 지원 (OpenAI 호환 / Gemini REST) |

---

## 빌드 플레이버 (`core` vs. `assist`)

접근성 권한을 빌드 단계에서 완전히 분리했습니다.

| 플레이버 | 패키지명 | Release APK 크기 (실측) | 접근성 권한 | 용도 |
| --- | --- | :---: | :---: | --- |
| **`core`** *(기본)* | `dev.opendrivedj` | **~100 KB** (`102,820 B`*) | **없음 (0개)** | Android Auto 음성 DJ, 싱크 가사, 미니바/가라오케, 대화형 DJ 채팅 런처 전체 기능 |
| **`assist`** *(선택)* | `dev.opendrivedj.assist` | **~104 KB** (`106,808 B`*) | `BIND_ACCESSIBILITY_SERVICE` | 브라우저 유튜브 재생 시 *"음소거 해제(Tap to unmute)"* 자동 탭 + 해제 확인 후 **가사 오버레이 자동 표시** |

*\*`accf414` 로컬 R8 미서명 릴리즈 빌드 실측 기준. 서명 시 약 1~2 KB 추가됩니다.*

---

## 빠른 시작

1. **[GitHub Releases](https://github.com/harrykulkin/open-drive-dj/releases/latest)에서 서명된 `app-core-release.apk` 설치** (또는 아래 빌드 명령으로 직접 빌드).
   - **Obtainium (자동 업데이트 권장)**: `https://github.com/harrykulkin/open-drive-dj` 추가 후 `app-core-release.apk` 필터 설정.
2. **Android Auto '알 수 없는 소스' 허용** (최초 1회):
   - 휴대폰 **설정 → 연결된 기기 → Android Auto**(또는 **Android Auto** 앱 설정) 이동.
   - 맨 아래 **버전**을 **10번 연속 탭**해 개발자 모드 활성화.
   - 우측 상단 **⋮ → 개발자 설정 → '알 수 없는 소스'** 체크 후 차량에 재연결.
3. 앱 내 **권한 체크리스트**에서 필요한 권한 허용:
   - **알림 접근**: 현재 재생 중인 미디어 세션 제목/위치 읽기
   - **다른 앱 위에 표시**: 플로팅 미니바·전체화면 가라오케 표시
   - **마이크 (`RECORD_AUDIO`)**: 음성 DJ 명령 인식
   - **알림 (`POST_NOTIFICATIONS`)**: Android 13+ 활성 세션 포그라운드 알림
4. **재생 앱**(Brave, YouTube Music, YouTube, Spotify 또는 현재 재생 앱)을 고른 뒤 **키 없이 바로 사용**하거나, 원할 경우 설정에서 YouTube/LLM API 키를 추가하세요.

### 음성 · DJ 리모컨 명령 예시
- **한국어**: *"아이유 밤편지 틀어줘"*, *"비 오는 날 드라이브 노래 추천"*, *"다음곡"*, *"이전곡"*, *"일시정지"*, *"가사 보여줘"*, *"지금 무슨 노래야?"*
- **English**: *"Play Through the Night by IU"*, *"Next"*, *"Previous"*, *"Show lyrics"*, *"What's playing?"*

---

## 프라이버시 & 보안 원칙

자세한 데이터 흐름은 [PRIVACY.md](PRIVACY.md)를 참고하세요.

- **외부 런타임 의존성 0개**: 서드파티 SDK·애널리틱스·광고·크래시 트래커가 전혀 없습니다.
- **클라우드 백엔드 없음**: 기기에서 LRCLIB(및 사용자가 직접 설정한 선택/BYOK 엔드포인트)으로만 직접 통신합니다.
- **로컬 하드웨어 암호화**: BYOK API 키는 `AndroidKeyStore` AES-256-GCM으로 암호화 저장됩니다(`allowBackup="false"`, `usesCleartextTraffic="false"`).
- **CI 자동 보안 게이트**: 모든 push마다 `scripts/check_clean_repo.sh`가 실행되어 `core` 빌드 내 접근성 권한 0건, 위험 권한(SMS·연락처·위치·캘린더·통화) 0건, 시크릿 유출 0건을 자동 검증합니다.

---

## 빌드 및 검증

**JDK 17**과 **Android SDK API 35**가 필요합니다.

```bash
# 1. 클린 레포 보안 게이트 (7개 항목)
bash scripts/check_clean_repo.sh

# 2. 단위 테스트(core + assist) 및 양 플레이버 Debug APK 빌드
./gradlew testCoreDebugUnitTest testAssistDebugUnitTest assembleCoreDebug assembleAssistDebug --no-daemon
```

---

## 라이선스

Apache-2.0 — 자세한 내용은 [LICENSE](LICENSE)를 확인하세요.
