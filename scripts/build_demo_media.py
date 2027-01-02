#!/usr/bin/env python3
"""Convert 1 raw car-test video clip into multi-channel OpenDriveDJ launch media.

Generates from a single raw ~15-20s clip:
  1. GitHub README GIF (`docs/media/demo-15s.gif`, auto-sized <= 5 MB)
  2. Community GIF (`captures/out/demo-15s-community.gif`, <= 3.5 MB, KO subs)
  3. Vertical 9:16 Shorts / Reels / Threads MP4s (1080x1920, KO / EN / bilingual)
  4. Optional key-frame PNG extracts and README media check/wiring

Zero external Python dependencies (uses Python stdlib + ffmpeg/ffprobe).

Usage:
    python3 scripts/build_demo_media.py --check-env
    python3 scripts/build_demo_media.py captures/raw-drive.mp4
    python3 scripts/build_demo_media.py captures/raw-drive.mp4 --start 1.5 --beats 0,2,7.5,11.5,15
    python3 scripts/build_demo_media.py captures/raw-drive.mp4 --music-cap-from 8 --music-cap-max 4
"""

from __future__ import annotations

import argparse
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Sequence

ROOT = Path(__file__).resolve().parent.parent
TEMPLATES_DIR = ROOT / "docs" / "media" / "templates"
DEFAULT_GIF_OUT = ROOT / "docs" / "media" / "demo-15s.gif"
DEFAULT_OUT_DIR = ROOT / "captures" / "out"

SHORTS_WIDTH = 1080
SHORTS_HEIGHT = 1920
SHORTS_FPS = 30

VALID_LANGS = ("ko", "en", "bilingual")

DEFAULT_HEADERS = {
    "ko": "OpenDriveDJ · ~100KB 오픈소스",
    "en": "OpenDriveDJ · ~100KB Open Source",
    "bilingual": "OpenDriveDJ · ~100KB 오픈소스 / FOSS",
}

# Ordered by crisp bold Korean + Latin coverage (static bold TTF/OTF/TTC ahead of variable fonts)
FONT_CANDIDATES: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("Pretendard", ("Pretendard-Bold.otf", "Pretendard-Bold.ttf", "Pretendard-SemiBold.otf")),
    ("Noto Sans CJK KR", ("NotoSansCJK-Bold.ttc", "NotoSansKR-Bold.otf", "NotoSansKR-Bold.ttf")),
    ("NanumGothic", ("NanumGothicBold.ttf", "NanumGothicExtraBold.ttf", "NanumBarunGothicBold.ttf")),
    ("Malgun Gothic", ("malgunbd.ttf", "malgun.ttf")),
    ("Apple SD Gothic Neo", ("AppleSDGothicNeo.ttc",)),
    ("Noto Sans KR", ("NotoSansKR-VF.ttf",)),
    ("DejaVu Sans", ("DejaVuSans-Bold.ttf", "DejaVuSans.ttf")),
)

GIF_PRESETS_README: tuple[tuple[int, int, int], ...] = (
    (640, 12, 192),
    (560, 10, 160),
    (480, 10, 128),
    (420, 8, 96),
    (360, 8, 64),
)

GIF_PRESETS_COMMUNITY: tuple[tuple[int, int, int], ...] = (
    (540, 10, 160),
    (480, 10, 128),
    (420, 8, 96),
    (360, 8, 64),
)

SRT_TIME_RE = re.compile(
    r"^\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"
)


@dataclass(frozen=True)
class Cue:
    index: int
    start_sec: float
    end_sec: float
    lines: tuple[str, ...]


@dataclass(frozen=True)
class VideoInfo:
    coded_width: int
    coded_height: int
    display_width: int
    display_height: int
    rotation: int
    duration_sec: float
    fps: float
    has_audio: bool

    @property
    def aspect_ratio(self) -> float:
        return self.display_width / self.display_height if self.display_height else 1.0


@dataclass(frozen=True)
class FontMatch:
    family: str
    files: tuple[Path, ...]
    supports_korean: bool


def find_binary(name: str) -> Path | None:
    """Locate ffmpeg/ffprobe via PATH and common local install locations."""
    found = shutil.which(name)
    if found:
        return Path(found)

    exe = f"{name}.exe" if os.name == "nt" else name
    candidates: list[Path] = [
        Path.home() / ".local" / "bin" / exe,
        Path("/usr/local/bin") / exe,
        Path("/opt/homebrew/bin") / exe,
        Path("/usr/bin") / exe,
    ]
    if os.name == "nt":
        local_app = os.environ.get("LOCALAPPDATA")
        if local_app:
            candidates.append(Path(local_app) / "Microsoft" / "WinGet" / "Links" / exe)
        candidates.extend([Path("C:/ffmpeg/bin") / exe, Path("C:/Program Files/ffmpeg/bin") / exe])

    for path in candidates:
        if path.is_file():
            return path
    return None


def _font_search_dirs() -> list[Path]:
    dirs: list[Path] = [
        Path.home() / ".local" / "share" / "fonts",
        Path.home() / ".fonts",
        Path("/usr/local/share/fonts"),
        Path("/usr/share/fonts"),
        Path("/mnt/c/Windows/Fonts"),  # WSL host Windows fonts
        Path("/System/Library/Fonts"),
        Path("/Library/Fonts"),
    ]
    if os.name == "nt":
        win_dir = os.environ.get("WINDIR", "C:/Windows")
        dirs.insert(0, Path(win_dir) / "Fonts")
    return [d for d in dirs if d.is_dir()]


def _index_font_files(search_dirs: Iterable[Path]) -> dict[str, Path]:
    """Map lowercase filename -> first discovered font Path."""
    index: dict[str, Path] = {}
    for base in search_dirs:
        # Windows/WSL Fonts dirs are flat and large; avoid unnecessary deep walk there.
        if base.name.lower() == "fonts" and ("windows" in str(base).lower() or "library" in str(base).lower()):
            try:
                for entry in base.iterdir():
                    if entry.is_file() and entry.suffix.lower() in (".ttf", ".otf", ".ttc"):
                        index.setdefault(entry.name.lower(), entry)
            except OSError:
                continue
        else:
            for root, _, files in os.walk(base):
                for fname in files:
                    if fname.lower().endswith((".ttf", ".otf", ".ttc")):
                        index.setdefault(fname.lower(), Path(root) / fname)
    return index


def detect_font(
    font_file: Path | None = None,
    font_name: str | None = None,
    search_dirs: Sequence[Path] | None = None,
) -> FontMatch:
    """Find the best available bold Korean/Latin font for libass."""
    if font_file is not None:
        resolved = font_file.expanduser().resolve()
        if not resolved.is_file():
            raise FileNotFoundError(f"Font file not found: {resolved}")
        family = font_name or resolved.stem
        return FontMatch(family=family, files=(resolved,), supports_korean=True)

    dirs = list(search_dirs) if search_dirs is not None else _font_search_dirs()
    file_index = _index_font_files(dirs)

    for family, filenames in FONT_CANDIDATES:
        matched = tuple(file_index[fn.lower()] for fn in filenames if fn.lower() in file_index)
        if matched:
            is_korean = family != "DejaVu Sans"
            return FontMatch(
                family=font_name or family,
                files=matched,
                supports_korean=is_korean,
            )

    return FontMatch(family=font_name or "sans-serif", files=(), supports_korean=False)


def stage_fonts_dir(font: FontMatch, dest_dir: Path) -> Path | None:
    """Stage only the matched font file(s) so libass initializes instantaneously."""
    if not font.files:
        return None
    dest_dir.mkdir(parents=True, exist_ok=True)
    for src in font.files:
        dst = dest_dir / src.name
        if dst.exists() or dst.is_symlink():
            continue
        try:
            dst.symlink_to(src)
        except OSError:
            shutil.copy2(src, dst)
    return dest_dir


def escape_ffmpeg_filter_value(value: str | Path) -> str:
    """Escape a file/directory path for use inside an FFmpeg filter option value."""
    text = str(value).replace("\\", "/")
    text = text.replace(":", r"\:")
    text = text.replace("'", r"\'")
    text = text.replace("[", r"\[")
    text = text.replace("]", r"\]")
    text = text.replace(",", r"\,")
    text = text.replace(";", r"\;")
    return text


def _parse_srt_ts(h: str, m: str, s: str, ms: str) -> float:
    return int(h) * 3600.0 + int(m) * 60.0 + int(s) + int(ms.ljust(3, "0")[:3]) / 1000.0


def parse_srt(text: str) -> list[Cue]:
    """Parse an SRT file into ordered Cue objects."""
    cleaned = text.lstrip("\ufeff").replace("\r\n", "\n").replace("\r", "\n")
    blocks = re.split(r"\n\s*\n", cleaned.strip())
    cues: list[Cue] = []
    for block in blocks:
        raw_lines = [line.rstrip() for line in block.split("\n") if line.strip() != ""]
        if not raw_lines:
            continue
        ts_idx = 0
        if raw_lines[0].isdigit() and len(raw_lines) >= 2:
            ts_idx = 1
        match = SRT_TIME_RE.match(raw_lines[ts_idx])
        if not match:
            raise ValueError(f"Invalid SRT timing line: {raw_lines[ts_idx]!r}")
        start = _parse_srt_ts(*match.groups()[:4])
        end = _parse_srt_ts(*match.groups()[4:])
        body = tuple(line.strip() for line in raw_lines[ts_idx + 1 :] if line.strip())
        if not body:
            continue
        cues.append(Cue(index=len(cues) + 1, start_sec=start, end_sec=end, lines=body))
    if not cues:
        raise ValueError("SRT template contains no subtitle cues")
    return cues


def format_srt_time(seconds: float) -> str:
    ms_total = max(0, int(round(seconds * 1000)))
    hours, rem = divmod(ms_total, 3_600_000)
    minutes, rem = divmod(rem, 60_000)
    secs, ms = divmod(rem, 1000)
    return f"{hours:02d}:{minutes:02d}:{secs:02d},{ms:03d}"


def format_srt(cues: Sequence[Cue]) -> str:
    parts: list[str] = []
    for idx, cue in enumerate(cues, start=1):
        parts.append(
            f"{idx}\n{format_srt_time(cue.start_sec)} --> {format_srt_time(cue.end_sec)}\n"
            + "\n".join(cue.lines)
        )
    return "\n\n".join(parts) + "\n"


def format_ass_time(seconds: float) -> str:
    cs_total = max(0, int(round(seconds * 100)))
    hours, rem = divmod(cs_total, 360_000)
    minutes, rem = divmod(rem, 6_000)
    secs, cs = divmod(rem, 100)
    return f"{hours:d}:{minutes:02d}:{secs:02d}.{cs:02d}"


def parse_float_list(raw: str, label: str) -> list[float]:
    values: list[float] = []
    for token in raw.split(","):
        tok = token.strip()
        if not tok:
            continue
        try:
            val = float(tok)
        except ValueError as exc:
            raise ValueError(f"Invalid number in {label}: {tok!r}") from exc
        if val < 0:
            raise ValueError(f"{label} values must be >= 0 (got {val})")
        values.append(val)
    if not values:
        raise ValueError(f"{label} cannot be empty")
    return values


def retime_cues(cues: Sequence[Cue], beats: Sequence[float]) -> list[Cue]:
    """Re-time cues to match custom beat boundaries (requires len(cues) + 1 timestamps)."""
    expected = len(cues) + 1
    if len(beats) != expected:
        raise ValueError(
            f"--beats requires exactly {expected} timestamps for {len(cues)} cues "
            f"(got {len(beats)}: {list(beats)})"
        )
    for a, b in zip(beats, beats[1:]):
        if b <= a:
            raise ValueError(f"--beats must be strictly increasing (got {list(beats)})")
    return [
        Cue(index=i + 1, start_sec=beats[i], end_sec=beats[i + 1], lines=cue.lines)
        for i, cue in enumerate(cues)
    ]


def clamp_cues(cues: Sequence[Cue], max_duration: float) -> list[Cue]:
    """Clamp subtitle cues so nothing runs past the trimmed clip duration."""
    out: list[Cue] = []
    for cue in cues:
        if cue.start_sec >= max_duration - 0.05:
            continue
        end = min(cue.end_sec, max_duration)
        if end <= cue.start_sec:
            continue
        out.append(Cue(index=len(out) + 1, start_sec=cue.start_sec, end_sec=end, lines=cue.lines))
    return out


def _escape_ass_text(line: str) -> str:
    return line.replace("\\", r"\\").replace("{", r"\{").replace("}", r"\}")


def _format_cue_ass_body(cue: Cue, lang: str, primary_size: int, secondary_size: int) -> str:
    escaped = [_escape_ass_text(line) for line in cue.lines]
    if lang == "bilingual" and len(escaped) >= 2:
        # Line 1: bold white primary (KO), Line 2+: crisp bold light-sky accent (EN, #BAE6FD)
        head = escaped[0]
        tail = r"\N".join(
            rf"{{\fs{secondary_size}\b1\c&H00FDE6BA&}}{line}" for line in escaped[1:]
        )
        return rf"{{\fs{primary_size}\b1}}{head}\N{tail}"
    return r"\N".join(escaped)


def build_ass(
    cues: Sequence[Cue],
    *,
    width: int,
    height: int,
    font_name: str,
    lang: str,
    mode: str,
    header_text: str | None = None,
    clip_duration: float = 15.0,
) -> str:
    """Build a styled ASS subtitle script tailored for either 9:16 Shorts or compact GIFs."""
    if mode == "shorts":
        if lang == "ko":
            font_size, sub_size = 64, 52
        elif lang == "en":
            font_size, sub_size = 58, 48
        else:
            font_size, sub_size = 52, 38
        margin_h = 72
        margin_v = 415  # Safely above YouTube Shorts / Reels / Threads bottom UI overlay
        box_pad = 18
        header_size = 38
        header_margin_v = 215  # Safely below top status bar / Reels header
        header_pad = 14
    elif mode == "gif":
        scale_ref = min(width * 0.056, height * 0.072)
        if lang == "bilingual":
            font_size = max(16, int(round(scale_ref * 0.84)))
            sub_size = max(13, int(round(font_size * 0.78)))
        else:
            font_size = max(18, int(round(scale_ref)))
            sub_size = max(14, int(round(font_size * 0.82)))
        margin_h = max(16, int(round(width * 0.04)))
        margin_v = max(14, int(round(height * 0.045)))
        box_pad = max(6, int(round(font_size * 0.28)))
        header_size = max(14, int(round(font_size * 0.75)))
        header_margin_v = max(10, int(round(height * 0.03)))
        header_pad = max(5, int(round(header_size * 0.25)))
    else:
        raise ValueError(f"Unsupported ASS mode: {mode!r}")

    # ASS colours are &HAABBGGRR (AA: 00 opaque .. FF transparent)
    # BorderStyle=3 renders OutlineColour as a translucent dark slate pill behind text.
    caption_box = "&H2816100A" if mode == "gif" else "&H381A120B"
    styles = [
        (
            f"Style: Caption,{font_name},{font_size},&H00FFFFFF,&H0000FFFF,"
            f"{caption_box},&H80000000,-1,0,0,0,100,100,0,0,3,{box_pad},0,2,"
            f"{margin_h},{margin_h},{margin_v},1"
        ),
        (
            f"Style: Header,{font_name},{header_size},&H008AE6FD,&H0000FFFF,"
            f"&H3C1E140C,&H80000000,-1,0,0,0,100,100,0,0,3,{header_pad},0,8,"
            f"{margin_h},{margin_h},{header_margin_v},1"
        ),
    ]

    events: list[str] = []
    if header_text:
        end_ts = format_ass_time(max(0.5, clip_duration))
        events.append(f"Dialogue: 1,0:00:00.00,{end_ts},Header,,0,0,0,,{_escape_ass_text(header_text)}")

    for cue in cues:
        body = _format_cue_ass_body(cue, lang=lang, primary_size=font_size, secondary_size=sub_size)
        events.append(
            f"Dialogue: 0,{format_ass_time(cue.start_sec)},{format_ass_time(cue.end_sec)},"
            f"Caption,,0,0,0,,{body}"
        )

    return "\n".join(
        [
            "[Script Info]",
            "ScriptType: v4.00+",
            f"PlayResX: {width}",
            f"PlayResY: {height}",
            "WrapStyle: 2",
            "ScaledBorderAndShadow: yes",
            "",
            "[V4+ Styles]",
            "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, "
            "BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, "
            "BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding",
            *styles,
            "",
            "[Events]",
            "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text",
            *events,
            "",
        ]
    )


def extract_rotation(video_stream: dict) -> int:
    """Extract display rotation degrees from ffprobe video stream tags or side_data_list."""
    tags = video_stream.get("tags") or {}
    if "rotate" in tags:
        try:
            return int(round(float(tags["rotate"]))) % 360
        except (TypeError, ValueError):
            pass

    for side in video_stream.get("side_data_list") or []:
        if "rotation" in side:
            try:
                return int(round(float(side["rotation"]))) % 360
            except (TypeError, ValueError):
                pass
    return 0


def parse_probe_json(payload: dict) -> VideoInfo:
    """Parse ffprobe JSON output into normalized display geometry and stream flags."""
    streams = payload.get("streams") or []
    video = next((s for s in streams if s.get("codec_type") == "video"), None)
    if video is None:
        raise ValueError("Input file has no video stream")
    has_audio = any(s.get("codec_type") == "audio" for s in streams)

    coded_w = int(video["width"])
    coded_h = int(video["height"])
    rotation = extract_rotation(video)
    if rotation in (90, 270):
        disp_w, disp_h = coded_h, coded_w
    else:
        disp_w, disp_h = coded_w, coded_h

    fmt = payload.get("format") or {}
    raw_dur = fmt.get("duration") or video.get("duration") or 0
    duration = float(raw_dur) if raw_dur else 0.0

    fps = 30.0
    rate = video.get("avg_frame_rate") or video.get("r_frame_rate") or "30/1"
    if isinstance(rate, str) and "/" in rate:
        num, den = rate.split("/", 1)
        try:
            n_val, d_val = float(num), float(den)
            if d_val > 0 and n_val > 0:
                fps = n_val / d_val
        except ValueError:
            pass

    return VideoInfo(
        coded_width=coded_w,
        coded_height=coded_h,
        display_width=disp_w,
        display_height=disp_h,
        rotation=rotation,
        duration_sec=duration,
        fps=fps,
        has_audio=has_audio,
    )


def probe_video(ffprobe_bin: Path, video_path: Path) -> VideoInfo:
    cmd = [
        str(ffprobe_bin),
        "-v",
        "error",
        "-print_format",
        "json",
        "-show_format",
        "-show_streams",
        str(video_path),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        raise RuntimeError(f"ffprobe failed for {video_path}: {res.stderr.strip()}")
    return parse_probe_json(json.loads(res.stdout))


def resolve_shorts_layout(layout: str, info: VideoInfo) -> str:
    if layout != "auto":
        return layout
    # Landscape or square car-dash clips keep full AA head unit visible via blur-fit;
    # already-vertical phone clips fill 9:16 via crop.
    return "blur-fit" if info.aspect_ratio > 0.85 else "crop"


def compute_even_dimensions(disp_w: int, disp_h: int, max_long_edge: int) -> tuple[int, int]:
    """Scale preserving aspect ratio so long edge <= max_long_edge and both dims are even."""
    long_edge = max(disp_w, disp_h)
    scale = min(1.0, max_long_edge / long_edge) if long_edge else 1.0
    w = max(2, int(round(disp_w * scale / 2)) * 2)
    h = max(2, int(round(disp_h * scale / 2)) * 2)
    return w, h


def build_shorts_video_filter(
    layout: str,
    info: VideoInfo,
    ass_path: Path | None,
    fonts_dir: Path | None,
) -> tuple[str, bool]:
    """Build FFmpeg filtergraph for 1080x1920 vertical Shorts/Reels/Threads output.

    Returns (filter_string, is_filter_complex).
    """
    ass_clause = ""
    if ass_path is not None:
        ass_opts = f"filename='{escape_ffmpeg_filter_value(ass_path)}'"
        if fonts_dir is not None:
            ass_opts += f":fontsdir='{escape_ffmpeg_filter_value(fonts_dir)}'"
        ass_clause = f",ass={ass_opts}"

    if layout == "blur-fit":
        # Keep the full car screen crisp in the upper-middle sweet spot (y=360..1360)
        # so neither top hook badge nor bottom captions cover the head unit.
        max_fg_h = 1040
        fg_scale = min(SHORTS_WIDTH / info.display_width, max_fg_h / info.display_height)
        fg_w = max(2, int(round(info.display_width * fg_scale / 2)) * 2)
        fg_h = max(2, int(round(info.display_height * fg_scale / 2)) * 2)
        fg_x = (SHORTS_WIDTH - fg_w) // 2
        # Place centered inside the clean window [370, 1430] (above bottom Shorts chrome + captions)
        window_top = 370
        window_bottom = 1410
        fg_y = max(window_top, window_top + ((window_bottom - window_top) - fg_h) // 2)

        graph = (
            f"[0:v]split=2[bg_src][fg_src];"
            f"[bg_src]scale={SHORTS_WIDTH}:{SHORTS_HEIGHT}:force_original_aspect_ratio=increase,"
            f"crop={SHORTS_WIDTH}:{SHORTS_HEIGHT},setsar=1,gblur=sigma=24,"
            f"eq=brightness=-0.18:saturation=0.80[bg];"
            f"[fg_src]scale={fg_w}:{fg_h}:flags=lanczos,setsar=1[fg];"
            f"[bg][fg]overlay={fg_x}:{fg_y},fps={SHORTS_FPS}{ass_clause},format=yuv420p[vout]"
        )
        return graph, True

    if layout == "crop":
        vf = (
            f"scale={SHORTS_WIDTH}:{SHORTS_HEIGHT}:force_original_aspect_ratio=increase,"
            f"crop={SHORTS_WIDTH}:{SHORTS_HEIGHT},setsar=1,fps={SHORTS_FPS}{ass_clause},format=yuv420p"
        )
        return vf, False

    if layout == "letterbox":
        vf = (
            f"scale={SHORTS_WIDTH}:{SHORTS_HEIGHT}:force_original_aspect_ratio=decrease:flags=lanczos,"
            f"pad={SHORTS_WIDTH}:{SHORTS_HEIGHT}:(ow-iw)/2:(oh-ih)/2:color=#0B1018,"
            f"setsar=1,fps={SHORTS_FPS}{ass_clause},format=yuv420p"
        )
        return vf, False

    raise ValueError(f"Unknown layout: {layout!r}")


def build_audio_filter(
    clip_duration: float,
    *,
    fade_out: float,
    music_cap_from: float | None,
    music_cap_max: float,
    music_cap_mode: str,
) -> str | None:
    """Build FFmpeg audio filter chain with optional copyright-safe music duck/mute."""
    filters: list[str] = []

    if music_cap_from is not None:
        cap_at = music_cap_from + music_cap_max
        if cap_at < clip_duration:
            ramp = 0.6
            if music_cap_mode == "mute":
                filters.append(f"afade=t=out:st={cap_at:.3f}:d={ramp:.3f}")
            else:
                # Smoothly duck copyrighted song down to -22dB (linear gain 0.08) after cap_at
                end_ramp = cap_at + ramp
                expr = (
                    f"if(lt(t,{cap_at:.3f}),1,"
                    f"if(lt(t,{end_ramp:.3f}),1-0.92*(t-{cap_at:.3f})/{ramp:.3f},0.08))"
                )
                filters.append(f"volume='{expr}':eval=frame")

    if fade_out > 0 and clip_duration > fade_out:
        st = max(0.0, clip_duration - fade_out)
        # Skip redundant end fade if music_cap_mode == 'mute' already silenced before st
        if not (music_cap_from is not None and music_cap_mode == "mute" and (music_cap_from + music_cap_max) <= st):
            filters.append(f"afade=t=out:st={st:.3f}:d={fade_out:.3f}")

    if not filters:
        return None
    return "asetpts=PTS-STARTPTS," + ",".join(filters)


def build_gif_filter(
    width: int,
    height: int,
    fps: int,
    max_colors: int,
    ass_path: Path | None,
    fonts_dir: Path | None,
) -> str:
    ass_clause = ""
    if ass_path is not None:
        ass_opts = f"filename='{escape_ffmpeg_filter_value(ass_path)}'"
        if fonts_dir is not None:
            ass_opts += f":fontsdir='{escape_ffmpeg_filter_value(fonts_dir)}'"
        ass_clause = f",ass={ass_opts}"

    return (
        f"fps={fps},scale={width}:{height}:flags=lanczos,setsar=1{ass_clause},"
        f"split[s0][s1];"
        f"[s0]palettegen=max_colors={max_colors}:stats_mode=diff[p];"
        f"[s1][p]paletteuse=dither=bayer:bayer_scale=3:diff_mode=rectangle"
    )


def run_cmd(cmd: Sequence[str], *, dry_run: bool, label: str) -> None:
    if dry_run:
        print(f"[DRY-RUN] {label}:")
        print("  " + " ".join(cmd))
        return
    res = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        tail = "\n".join(res.stderr.strip().splitlines()[-20:])
        raise RuntimeError(f"Command failed ({label}):\n{tail}")


def load_template_cues(
    lang: str,
    custom_path: Path | None,
    beats: Sequence[float] | None,
    clip_duration: float,
) -> list[Cue]:
    path = custom_path if custom_path is not None else (TEMPLATES_DIR / f"demo-15s.{lang}.srt")
    if not path.is_file():
        raise FileNotFoundError(f"Subtitle template not found: {path}")
    cues = parse_srt(path.read_text(encoding="utf-8"))
    if beats is not None:
        cues = retime_cues(cues, beats)
    return clamp_cues(cues, clip_duration)


def render_shorts(
    ffmpeg_bin: Path,
    input_path: Path,
    output_path: Path,
    *,
    info: VideoInfo,
    start_sec: float,
    clip_duration: float,
    layout: str,
    ass_path: Path | None,
    fonts_dir: Path | None,
    audio_filter: str | None,
    no_audio: bool,
    crf: int,
    dry_run: bool,
) -> None:
    if not dry_run:
        output_path.parent.mkdir(parents=True, exist_ok=True)
    vfilter, is_complex = build_shorts_video_filter(layout, info, ass_path, fonts_dir)

    cmd: list[str] = [
        str(ffmpeg_bin),
        "-nostdin",
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-ss",
        f"{start_sec:.3f}",
        "-t",
        f"{clip_duration:.3f}",
        "-i",
        str(input_path),
    ]

    if is_complex:
        cmd.extend(["-filter_complex", vfilter, "-map", "[vout]"])
        if info.has_audio and not no_audio:
            cmd.extend(["-map", "0:a:0?"])
    else:
        cmd.extend(["-vf", vfilter])

    cmd.extend(
        [
            "-c:v",
            "libx264",
            "-preset",
            "medium",
            "-crf",
            str(crf),
            "-profile:v",
            "high",
            "-level",
            "4.1",
            "-pix_fmt",
            "yuv420p",
            "-movflags",
            "+faststart",
        ]
    )

    if info.has_audio and not no_audio:
        if audio_filter:
            cmd.extend(["-af", audio_filter])
        cmd.extend(["-c:a", "aac", "-b:a", "128k", "-ar", "48000", "-ac", "2"])
    else:
        cmd.append("-an")

    cmd.append(str(output_path))
    run_cmd(cmd, dry_run=dry_run, label=f"Shorts MP4 -> {output_path.name}")


def render_adaptive_gif(
    ffmpeg_bin: Path,
    input_path: Path,
    output_path: Path,
    *,
    info: VideoInfo,
    start_sec: float,
    clip_duration: float,
    max_mb: float,
    presets: Sequence[tuple[int, int, int]],
    cues: Sequence[Cue] | None,
    lang: str,
    font: FontMatch,
    fonts_dir: Path | None,
    tmp_dir: Path,
    dry_run: bool,
) -> tuple[int, int, int, int]:
    """Encode a 2-pass palette GIF, stepping down cleanly until <= max_mb."""
    if not dry_run:
        output_path.parent.mkdir(parents=True, exist_ok=True)
    max_bytes = int(max_mb * 1024 * 1024)
    last_stats = (0, 0, 0, 0)

    for attempt, (long_edge, fps, max_colors) in enumerate(presets, start=1):
        w, h = compute_even_dimensions(info.display_width, info.display_height, long_edge)
        ass_path: Path | None = None
        if cues:
            ass_text = build_ass(
                cues,
                width=w,
                height=h,
                font_name=font.family,
                lang=lang,
                mode="gif",
                header_text=None,
                clip_duration=clip_duration,
            )
            ass_path = tmp_dir / f"gif-{output_path.stem}-{attempt}.ass"
            ass_path.write_text(ass_text, encoding="utf-8")

        vfilter = build_gif_filter(w, h, fps, max_colors, ass_path, fonts_dir)
        cmd = [
            str(ffmpeg_bin),
            "-nostdin",
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-ss",
            f"{start_sec:.3f}",
            "-t",
            f"{clip_duration:.3f}",
            "-i",
            str(input_path),
            "-vf",
            vfilter,
            "-loop",
            "0",
            str(output_path),
        ]
        run_cmd(cmd, dry_run=dry_run, label=f"GIF ({w}x{h} {fps}fps {max_colors}c) -> {output_path.name}")
        if dry_run:
            return (w, h, fps, 0)

        size_bytes = output_path.stat().st_size
        last_stats = (w, h, fps, size_bytes)
        if size_bytes <= max_bytes or attempt == len(presets):
            return last_stats

    return last_stats


def extract_frames(
    ffmpeg_bin: Path,
    input_path: Path,
    out_dir: Path,
    *,
    start_sec: float,
    timestamps: Sequence[float],
    dry_run: bool,
) -> list[Path]:
    if not dry_run:
        out_dir.mkdir(parents=True, exist_ok=True)
    written: list[Path] = []
    for idx, rel_ts in enumerate(timestamps, start=1):
        abs_ts = start_sec + rel_ts
        frame_path = out_dir / f"frame-{idx:02d}-{rel_ts:.1f}s.png"
        cmd = [
            str(ffmpeg_bin),
            "-nostdin",
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-ss",
            f"{abs_ts:.3f}",
            "-i",
            str(input_path),
            "-frames:v",
            "1",
            "-update",
            "1",
            str(frame_path),
        ]
        run_cmd(cmd, dry_run=dry_run, label=f"Extract frame @{rel_ts:.1f}s -> {frame_path.name}")
        written.append(frame_path)
    return written


def check_environment(font_file: Path | None, font_name: str | None) -> int:
    ffmpeg_bin = find_binary("ffmpeg")
    ffprobe_bin = find_binary("ffprobe")
    font = detect_font(font_file=font_file, font_name=font_name)

    print(f"[env] OS: {platform.system()} {platform.release()}")
    print(f"[env] ffmpeg:  {ffmpeg_bin or 'MISSING'}")
    print(f"[env] ffprobe: {ffprobe_bin or 'MISSING'}")
    print(
        f"[env] font:    {font.family} "
        f"(korean={'yes' if font.supports_korean else 'NO'}, "
        f"files={[str(p) for p in font.files] or 'system default'})"
    )
    for lang in VALID_LANGS:
        tpl = TEMPLATES_DIR / f"demo-15s.{lang}.srt"
        status = "OK" if tpl.is_file() else "MISSING"
        print(f"[env] template[{lang}]: {status} ({tpl.relative_to(ROOT)})")

    if not ffmpeg_bin or not ffprobe_bin:
        print("[FAIL] Install ffmpeg + ffprobe and ensure they are in PATH (or ~/.local/bin).")
        return 1
    if not font.supports_korean:
        print("[WARN] No Korean font auto-detected; pass --font-file <path-to-ttf/otf> for KO subtitles.")
    print("[OK] Environment is ready for 1-cut -> 4-channel conversion.")
    return 0


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument("input", nargs="?", type=Path, help="Raw car-test video file (MP4/MOV/MKV/etc.)")
    parser.add_argument("--check-env", action="store_true", help="Check ffmpeg, ffprobe, fonts, and templates")
    parser.add_argument("--start", type=float, default=0.0, help="Trim start offset in seconds (default: 0.0)")
    parser.add_argument("--duration", type=float, default=15.0, help="Target clip length in seconds (default: 15.0)")
    parser.add_argument(
        "--beats",
        type=str,
        default=None,
        help="Re-time the 4-beat template with 5 comma-separated seconds (e.g. 0,2,8,12,15)",
    )
    parser.add_argument(
        "--langs",
        type=str,
        default="ko,en",
        help="Comma-separated Shorts/Reels subtitle languages: ko,en,bilingual,none (default: ko,en)",
    )
    parser.add_argument(
        "--layout",
        choices=("auto", "blur-fit", "crop", "letterbox"),
        default="auto",
        help="9:16 vertical framing mode (default: auto -> blur-fit for landscape, crop for portrait)",
    )
    parser.add_argument("--header-text", type=str, default=None, help="Override top badge text on Shorts/Reels")
    parser.add_argument("--no-header", action="store_true", help="Disable the top hook badge on Shorts/Reels")
    parser.add_argument("--srt-ko", type=Path, default=None, help="Custom Korean .srt subtitle file")
    parser.add_argument("--srt-en", type=Path, default=None, help="Custom English .srt subtitle file")
    parser.add_argument("--srt-bilingual", type=Path, default=None, help="Custom bilingual .srt subtitle file")
    parser.add_argument("--ass", type=Path, default=None, help="Use a custom pre-styled .ass file for Shorts")

    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR, help="Output dir for Shorts/community assets")
    parser.add_argument("--gif-out", type=Path, default=DEFAULT_GIF_OUT, help="README GIF output path")
    parser.add_argument("--gif-max-mb", type=float, default=5.0, help="Max README GIF size in MB (default: 5.0)")
    parser.add_argument(
        "--gif-lang",
        choices=(*VALID_LANGS, "none"),
        default="bilingual",
        help="Subtitle language burned onto README GIF (default: bilingual)",
    )
    parser.add_argument("--skip-gif", action="store_true", help="Skip generating the README GIF")

    parser.add_argument(
        "--community-gif-out",
        type=Path,
        default=None,
        help="Community GIF output path (default: <out-dir>/demo-15s-community.gif)",
    )
    parser.add_argument(
        "--community-gif-max-mb",
        type=float,
        default=3.5,
        help="Max community GIF size in MB for Ppomppu/Clien/Cafe (default: 3.5)",
    )
    parser.add_argument(
        "--community-gif-lang",
        choices=(*VALID_LANGS, "none"),
        default="ko",
        help="Subtitle language burned onto community GIF (default: ko)",
    )
    parser.add_argument("--skip-community-gif", action="store_true", help="Skip generating the community GIF")
    parser.add_argument("--skip-shorts", action="store_true", help="Skip generating vertical 9:16 Shorts MP4s")

    parser.add_argument("--crf", type=int, default=20, help="H.264 CRF quality for Shorts MP4 (default: 20)")
    parser.add_argument("--no-audio", action="store_true", help="Strip audio track from Shorts MP4s")
    parser.add_argument(
        "--audio-fade-out",
        type=float,
        default=0.6,
        help="Audio fade-out duration at end of Shorts in seconds (default: 0.6)",
    )
    parser.add_argument(
        "--music-cap-from",
        type=float,
        default=None,
        help="Timestamp (sec) where copyrighted music starts playing (enables 3-5s copyright cap)",
    )
    parser.add_argument(
        "--music-cap-max",
        type=float,
        default=4.0,
        help="Max audible seconds of music after --music-cap-from before ducking/muting (default: 4.0)",
    )
    parser.add_argument(
        "--music-cap-mode",
        choices=("duck", "mute"),
        default="duck",
        help="Copyright cap behavior after music window: duck (-22dB) or mute (default: duck)",
    )

    parser.add_argument("--font-file", type=Path, default=None, help="Explicit TTF/OTF/TTC font file path")
    parser.add_argument("--font-name", type=str, default=None, help="Explicit font family name for ASS")
    parser.add_argument(
        "--extract-frames",
        type=str,
        default=None,
        help="Comma-separated timestamps (sec, relative to --start) to dump preview PNG frames",
    )
    parser.add_argument(
        "--update-readme",
        action="store_true",
        help="Run scripts/update_readme_media.py after building media",
    )
    parser.add_argument("--dry-run", action="store_true", help="Print resolved plan & ffmpeg commands without encoding")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    if args.check_env:
        return check_environment(args.font_file, args.font_name)

    if args.input is None:
        print("Error: input video path is required (or pass --check-env).", file=sys.stderr)
        return 2

    input_path = args.input.expanduser().resolve()
    if not input_path.is_file():
        print(f"Error: input video not found: {input_path}", file=sys.stderr)
        return 2
    if args.start < 0 or args.duration <= 0:
        print("Error: --start must be >= 0 and --duration must be > 0.", file=sys.stderr)
        return 2

    ffmpeg_bin = find_binary("ffmpeg")
    ffprobe_bin = find_binary("ffprobe")
    if not ffmpeg_bin or not ffprobe_bin:
        print("Error: ffmpeg and ffprobe are required. Run with --check-env for details.", file=sys.stderr)
        return 1

    info = probe_video(ffprobe_bin, input_path)
    if info.duration_sec > 0:
        remaining = info.duration_sec - args.start
        if remaining <= 0.2:
            print(
                f"Error: --start ({args.start}s) is past input duration ({info.duration_sec:.2f}s).",
                file=sys.stderr,
            )
            return 2
        clip_duration = min(args.duration, remaining)
    else:
        clip_duration = args.duration

    beats = parse_float_list(args.beats, "--beats") if args.beats else None
    shorts_langs = [tok.strip().lower() for tok in args.langs.split(",") if tok.strip()]
    for lang in shorts_langs:
        if lang not in (*VALID_LANGS, "none"):
            print(f"Error: invalid language in --langs: {lang!r}", file=sys.stderr)
            return 2

    custom_srts: dict[str, Path | None] = {
        "ko": args.srt_ko,
        "en": args.srt_en,
        "bilingual": args.srt_bilingual,
    }

    font = detect_font(font_file=args.font_file, font_name=args.font_name)
    needs_ko = (
        any(lang in ("ko", "bilingual") for lang in shorts_langs)
        or (not args.skip_gif and args.gif_lang in ("ko", "bilingual"))
        or (not args.skip_community_gif and args.community_gif_lang in ("ko", "bilingual"))
    )
    if needs_ko and not font.supports_korean:
        print(
            "[WARN] No Korean-capable font detected. Pass --font-file /path/to/NotoSansKR-Bold.otf "
            "or install fonts-noto-cjk / fonts-nanum so Hangul renders cleanly.",
            file=sys.stderr,
        )

    effective_layout = resolve_shorts_layout(args.layout, info)
    print(
        f"[input] {input_path.name} ({info.display_width}x{info.display_height}, "
        f"rot={info.rotation}deg, dur={info.duration_sec:.2f}s, audio={info.has_audio})"
    )
    print(
        f"[plan]  window={args.start:.2f}s..{args.start + clip_duration:.2f}s ({clip_duration:.2f}s), "
        f"shorts_layout={effective_layout}, font={font.family}"
    )

    out_dir = args.out_dir if args.out_dir.is_absolute() else (ROOT / args.out_dir)
    gif_out = args.gif_out if args.gif_out.is_absolute() else (ROOT / args.gif_out)
    community_gif_out = (
        args.community_gif_out
        if args.community_gif_out is not None
        else (out_dir / "demo-15s-community.gif")
    )
    if not community_gif_out.is_absolute():
        community_gif_out = ROOT / community_gif_out

    audio_filter = build_audio_filter(
        clip_duration,
        fade_out=args.audio_fade_out,
        music_cap_from=args.music_cap_from,
        music_cap_max=args.music_cap_max,
        music_cap_mode=args.music_cap_mode,
    )

    with tempfile.TemporaryDirectory(prefix="opendrivedj-media-") as tmp_root_str:
        tmp_root = Path(tmp_root_str)
        fonts_dir = stage_fonts_dir(font, tmp_root / "fonts")

        # 1. Vertical 9:16 Shorts / Reels / Threads MP4s
        if not args.skip_shorts:
            if not args.dry_run:
                out_dir.mkdir(parents=True, exist_ok=True)
            for lang in shorts_langs:
                mp4_out = out_dir / f"demo-15s-shorts-{lang}.mp4"
                ass_path: Path | None = None
                if args.ass is not None:
                    ass_path = args.ass.expanduser().resolve()
                    if not ass_path.is_file():
                        raise FileNotFoundError(f"Custom ASS file not found: {ass_path}")
                elif lang != "none":
                    cues = load_template_cues(lang, custom_srts[lang], beats, clip_duration)
                    header = None if args.no_header else (args.header_text or DEFAULT_HEADERS[lang])
                    ass_text = build_ass(
                        cues,
                        width=SHORTS_WIDTH,
                        height=SHORTS_HEIGHT,
                        font_name=font.family,
                        lang=lang,
                        mode="shorts",
                        header_text=header,
                        clip_duration=clip_duration,
                    )
                    ass_path = (out_dir if not args.dry_run else tmp_root) / f"demo-15s-shorts-{lang}.ass"
                    ass_path.write_text(ass_text, encoding="utf-8")
                    if not args.dry_run:
                        srt_out = out_dir / f"demo-15s-shorts-{lang}.srt"
                        srt_out.write_text(format_srt(cues), encoding="utf-8")

                render_shorts(
                    ffmpeg_bin,
                    input_path,
                    mp4_out,
                    info=info,
                    start_sec=args.start,
                    clip_duration=clip_duration,
                    layout=effective_layout,
                    ass_path=ass_path,
                    fonts_dir=fonts_dir,
                    audio_filter=audio_filter,
                    no_audio=args.no_audio,
                    crf=args.crf,
                    dry_run=args.dry_run,
                )
                if not args.dry_run:
                    size_mb = mp4_out.stat().st_size / (1024 * 1024)
                    print(f"[OK] Shorts ({lang}): {mp4_out} ({size_mb:.2f} MB)")

        # 2. GitHub README GIF (docs/media/demo-15s.gif)
        if not args.skip_gif:
            gif_cues = (
                None
                if args.gif_lang == "none"
                else load_template_cues(args.gif_lang, custom_srts[args.gif_lang], beats, clip_duration)
            )
            w, h, fps, size_bytes = render_adaptive_gif(
                ffmpeg_bin,
                input_path,
                gif_out,
                info=info,
                start_sec=args.start,
                clip_duration=clip_duration,
                max_mb=args.gif_max_mb,
                presets=GIF_PRESETS_README,
                cues=gif_cues,
                lang=args.gif_lang,
                font=font,
                fonts_dir=fonts_dir,
                tmp_dir=tmp_root,
                dry_run=args.dry_run,
            )
            if not args.dry_run:
                print(
                    f"[OK] README GIF: {gif_out} ({w}x{h}, {fps}fps, "
                    f"{size_bytes / (1024 * 1024):.2f} MB / limit {args.gif_max_mb:.1f} MB)"
                )

        # 3. Community GIF (Ppomppu / Clien / Naver Cafe)
        if not args.skip_community_gif:
            comm_cues = (
                None
                if args.community_gif_lang == "none"
                else load_template_cues(
                    args.community_gif_lang, custom_srts[args.community_gif_lang], beats, clip_duration
                )
            )
            w, h, fps, size_bytes = render_adaptive_gif(
                ffmpeg_bin,
                input_path,
                community_gif_out,
                info=info,
                start_sec=args.start,
                clip_duration=clip_duration,
                max_mb=args.community_gif_max_mb,
                presets=GIF_PRESETS_COMMUNITY,
                cues=comm_cues,
                lang=args.community_gif_lang,
                font=font,
                fonts_dir=fonts_dir,
                tmp_dir=tmp_root,
                dry_run=args.dry_run,
            )
            if not args.dry_run:
                print(
                    f"[OK] Community GIF: {community_gif_out} ({w}x{h}, {fps}fps, "
                    f"{size_bytes / (1024 * 1024):.2f} MB / limit {args.community_gif_max_mb:.1f} MB)"
                )

        # 4. Optional preview still extraction
        if args.extract_frames:
            stamps = parse_float_list(args.extract_frames, "--extract-frames")
            frames = extract_frames(
                ffmpeg_bin,
                input_path,
                out_dir / "frames",
                start_sec=args.start,
                timestamps=stamps,
                dry_run=args.dry_run,
            )
            if not args.dry_run:
                print(f"[OK] Extracted {len(frames)} frame(s) into {out_dir / 'frames'}")

    # 5. Optional README media check / auto-wiring
    if args.update_readme:
        updater = ROOT / "scripts" / "update_readme_media.py"
        if updater.is_file():
            cmd = [sys.executable, str(updater)]
            if args.dry_run:
                cmd.append("--check")
            print("[readme] Running scripts/update_readme_media.py ...")
            subprocess.run(cmd, check=False)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
