#!/usr/bin/env python3
"""Swap README.md and README.ko.md media placeholders once docs/media/ assets exist.

Usage:
    python3 scripts/update_readme_media.py          # update both READMEs when files exist
    python3 scripts/update_readme_media.py --check  # report status without modifying files
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MEDIA_DIR = ROOT / "docs" / "media"

ASSETS = (
    "demo-15s.gif",
    "screenshot-minibar.png",
    "screenshot-karaoke.png",
    "screenshot-dj-chat.png",
)

EN_BLOCK = """## Screenshots & Demo

<p align="center">
  <img src="docs/media/demo-15s.gif" width="360" alt="OpenDriveDJ 15s demo: steering-wheel ask -> playback -> synced lyrics" />
</p>

| Mini Floating Bar | Fullscreen Karaoke | DJ Chat Launcher |
| :---: | :---: | :---: |
| <img src="docs/media/screenshot-minibar.png" width="240" alt="Floating translucent mini-bar over navigation or browser" /> | <img src="docs/media/screenshot-karaoke.png" width="360" alt="Landscape fullscreen passenger karaoke with timing chips and 1-Tap Snap" /> | <img src="docs/media/screenshot-dj-chat.png" width="240" alt="Conversational DJ chat launcher with suggestion chips and candidate cards" /> |
"""

KO_BLOCK = """## 스크린샷 & 데모

<p align="center">
  <img src="docs/media/demo-15s.gif" width="360" alt="OpenDriveDJ 15초 데모: 핸들 호출 -> 재생 -> 실시간 싱크 가사" />
</p>

| 플로팅 미니바 | 동승자 전체화면 가라오케 | DJ 채팅 런처 |
| :---: | :---: | :---: |
| <img src="docs/media/screenshot-minibar.png" width="240" alt="내비·브라우저 위 반투명 플로팅 미니바" /> | <img src="docs/media/screenshot-karaoke.png" width="360" alt="가로 전체화면 동승자 가라오케 및 싱크 조절/1-Tap Snap" /> | <img src="docs/media/screenshot-dj-chat.png" width="240" alt="추천 칩과 후보 카드가 포함된 대화형 DJ 채팅 런처" /> |
"""


def replace_section(path: Path, heading: str, replacement: str) -> tuple[bool, str]:
    text = path.read_text(encoding="utf-8")
    pattern = re.compile(rf"^{re.escape(heading)}\n.*?(?=\n---\n)", re.MULTILINE | re.DOTALL)
    match = pattern.search(text)
    if not match:
        return False, f"section not found: {heading}"
    updated = text[: match.start()] + replacement.rstrip() + "\n" + text[match.end() :]
    if updated == text:
        return False, "already up to date"
    path.write_text(updated, encoding="utf-8")
    return True, "updated"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Check media presence only")
    args = parser.parse_args()

    present = [name for name in ASSETS if (MEDIA_DIR / name).is_file()]
    missing = [name for name in ASSETS if name not in present]

    print(f"[media] present={len(present)}/{len(ASSETS)} missing={missing or 'none'}")
    if missing:
        print("Drop the missing files into docs/media/ and re-run this script.")
        return 1 if args.check else 0

    if args.check:
        print("All media assets are present and ready to wire.")
        return 0

    for rel, heading, block in (
        ("README.md", "## Screenshots & Demo", EN_BLOCK),
        ("README.ko.md", "## 스크린샷 & 데모", KO_BLOCK),
    ):
        changed, status = replace_section(ROOT / rel, heading, block)
        marker = "UPDATED" if changed else "SKIP"
        print(f"[{marker}] {rel}: {status}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
