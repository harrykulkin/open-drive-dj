# Media Assets & 15s Demo Pipeline (`docs/media/`)

Drop capture files here using the exact filenames referenced by `README.md` and `README.ko.md`:

| Filename | Content | Recommended Format / Size |
| --- | --- | --- |
| `demo-15s.gif` | 15s driving flow: steering-wheel ask / DJ chat → playback → synced lyrics | GIF or WebP, ≤ 5 MB, 720p max |
| `screenshot-minibar.png` | Floating translucent mini-bar over navigation or browser | PNG, 1080×2400 (or cropped) |
| `screenshot-karaoke.png` | Landscape fullscreen passenger karaoke with timing chips & 1-Tap Snap | PNG, 2400×1080 |
| `screenshot-dj-chat.png` | Conversational DJ chat launcher with suggestion chips & candidate cards | PNG, 1080×2400 |

---

## 1-Cut → 4-Channel Workflow (15s Car Demo)

Shoot **one 15–20s raw clip** on your phone during a real Android Auto drive (landscape or portrait both work), save it under `captures/` (gitignored), and convert it into all 4 channel assets in a single command.

### Filming Storyboard (15 Seconds)

| Window | Shot | On-Screen Hook / Message |
| --- | --- | --- |
| `0–2s` | Show Android Auto head unit immediately | *"광고 없이 차에서 음성으로 곡 틀기"* / *"Ad-free voice DJ in Android Auto"* |
| `2–8s` | Request a song by voice (proves it works live) | *"음성으로 바로 곡 요청 (실제 차량 테스트)"* / *"Ask by voice — hands-free"* |
| `8–12s` | **Instant ad-free playback starts** | *"광고 없이 즉시 재생! 핸들 다음곡 스킵 지원"* / *"Instant ad-free playback!"* |
| `12–15s` | Quick cut to synced lyrics / karaoke overlay | *"실시간 싱크 가사 오버레이 · 오픈소스 무료 (open-drive-dj)"* |

> **Copyright tip:** Keep audible copyrighted music to **3–5 seconds** (focus on the voice request and screen transition). Pass `--music-cap-from 8 --music-cap-max 4` to automatically duck (or `--music-cap-mode mute` to silence) music after 4 seconds while preserving your voice command.

### Editable Subtitle Templates (`docs/media/templates/`)

- [`demo-15s.ko.srt`](templates/demo-15s.ko.srt) — Korean (YouTube Shorts / Instagram Reels / Threads / 국내 커뮤니티 GIF)
- [`demo-15s.en.srt`](templates/demo-15s.en.srt) — English (global YouTube Shorts / Reddit / Threads)
- [`demo-15s.bilingual.srt`](templates/demo-15s.bilingual.srt) — Stacked KO + EN (default for shared `docs/media/demo-15s.gif`)

### One-Command Conversion (`scripts/build_demo_media.py`)

```bash
# 0. Pre-flight check (ffmpeg, ffprobe, Korean/Latin font, subtitle templates)
python3 scripts/build_demo_media.py --check-env

# 1. Convert 1 raw clip -> GitHub GIF + Community GIF + 9:16 Shorts/Reels (KO & EN)
python3 scripts/build_demo_media.py captures/raw-drive.mp4

# 2. Trim start, adjust 4-beat subtitle cut points, and cap copyrighted music to 4s
python3 scripts/build_demo_media.py captures/raw-drive.mp4 \
  --start 1.5 --duration 15 \
  --beats 0,2,8,12,15 \
  --music-cap-from 8 --music-cap-max 4 \
  --extract-frames 1,6,13.5 \
  --update-readme
```

### Generated Outputs

| Channel | Output Path | Notes |
| --- | --- | --- |
| **GitHub `README.md` / `README.ko.md`** | `docs/media/demo-15s.gif` | Auto-sized `≤ 5 MB`, 2-pass palette GIF, bilingual captions |
| **뽐뿌 / 클리앙 / 네이버 카페** | `captures/out/demo-15s-community.gif` | Auto-sized `≤ 3.5 MB`, Korean captions (gitignored) |
| **YouTube Shorts / Reels / Threads (KR)** | `captures/out/demo-15s-shorts-ko.mp4` | `1080×1920` `9:16` H.264/AAC, safe-zone bold Korean subs + top badge |
| **YouTube Shorts / Reels / Threads (EN)** | `captures/out/demo-15s-shorts-en.mp4` | `1080×1920` `9:16` H.264/AAC, safe-zone bold English subs + top badge |

> **Framing note:** By default (`--layout auto`), horizontal dashboard footage uses `blur-fit` (full Android Auto head unit crisp in the center over a dark blurred backdrop, captions cleanly in safe zones) while vertical footage fills `9:16` via `crop`. Override with `--layout blur-fit|crop|letterbox`.

Once `demo-15s.gif` and all 3 PNG screenshots are in `docs/media/`, wire both READMEs automatically:

```bash
python3 scripts/update_readme_media.py
```

---

## Shorts / Reels / Threads Quick Captions

- **Korean:** `광고 없이 차에서 음성으로 곡 틀기 🚗🎵 외부 의존성 0개 · ~100KB Apache-2.0 오픈소스 (GitHub: open-drive-dj)`  
  Hashtags: `#안드로이드오토 #AndroidAuto #오픈소스 #드라이브 #유튜브광고없이`
- **English:** `Ad-free voice DJ + live synced karaoke lyrics in Android Auto 🚗🎵 ~100 KB, zero runtime deps, Apache-2.0 open source (GitHub: harrykulkin/open-drive-dj)`  
  Hashtags: `#AndroidAuto #OpenSource #FOSS #CarTech #AndroidApps`

---

## Before Committing Captures
- Remove or blur any personal info, license plates, home/work addresses, API keys, or notification previews.
- Prefer copyright-safe / short snippet lyrics or mock playback if publishing widely.
- Keep individual images small (compress PNGs with `pngquant` / `oxipng` if > 500 KB).
- Never commit raw videos or MP4s — keep them inside gitignored `captures/`.
