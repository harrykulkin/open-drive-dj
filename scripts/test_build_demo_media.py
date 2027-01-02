#!/usr/bin/env python3
"""Unit tests for scripts/build_demo_media.py (pure Python stdlib)."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_demo_media as bdm  # noqa: E402


class TestSubtitleTemplatesAndTiming(unittest.TestCase):
    def test_bundled_templates_parse_with_four_beats(self) -> None:
        for lang in bdm.VALID_LANGS:
            path = bdm.TEMPLATES_DIR / f"demo-15s.{lang}.srt"
            self.assertTrue(path.is_file(), f"Missing template: {path}")
            cues = bdm.parse_srt(path.read_text(encoding="utf-8"))
            self.assertEqual(len(cues), 4, f"Expected 4 beats in {lang}")
            self.assertAlmostEqual(cues[0].start_sec, 0.0)
            self.assertAlmostEqual(cues[-1].end_sec, 15.0)
            for cue in cues:
                self.assertGreater(cue.end_sec, cue.start_sec)
                self.assertGreaterEqual(len(cue.lines), 1)

    def test_retime_cues_and_roundtrip_srt(self) -> None:
        cues = bdm.parse_srt((bdm.TEMPLATES_DIR / "demo-15s.ko.srt").read_text(encoding="utf-8"))
        retimed = bdm.retime_cues(cues, [0.0, 2.5, 7.5, 11.5, 15.0])
        self.assertEqual(
            [(c.start_sec, c.end_sec) for c in retimed],
            [(0.0, 2.5), (2.5, 7.5), (7.5, 11.5), (11.5, 15.0)],
        )
        reparsed = bdm.parse_srt(bdm.format_srt(retimed))
        self.assertEqual(reparsed, retimed)

    def test_retime_rejects_invalid_beats(self) -> None:
        cues = bdm.parse_srt((bdm.TEMPLATES_DIR / "demo-15s.en.srt").read_text(encoding="utf-8"))
        with self.assertRaises(ValueError):
            bdm.retime_cues(cues, [0.0, 2.0, 8.0, 15.0])  # wrong count
        with self.assertRaises(ValueError):
            bdm.retime_cues(cues, [0.0, 2.0, 2.0, 12.0, 15.0])  # non-increasing

    def test_clamp_cues_trims_overflow(self) -> None:
        cues = bdm.parse_srt((bdm.TEMPLATES_DIR / "demo-15s.ko.srt").read_text(encoding="utf-8"))
        clamped = bdm.clamp_cues(cues, 10.0)
        self.assertEqual(len(clamped), 3)
        self.assertAlmostEqual(clamped[-1].end_sec, 10.0)


class TestAssAndFilterBuilders(unittest.TestCase):
    def test_build_ass_shorts_and_bilingual_styling(self) -> None:
        cues = bdm.parse_srt((bdm.TEMPLATES_DIR / "demo-15s.bilingual.srt").read_text(encoding="utf-8"))
        ass = bdm.build_ass(
            cues,
            width=1080,
            height=1920,
            font_name="Malgun Gothic",
            lang="bilingual",
            mode="shorts",
            header_text="OpenDriveDJ · ~100KB 오픈소스",
            clip_duration=15.0,
        )
        self.assertIn("PlayResX: 1080", ass)
        self.assertIn("PlayResY: 1920", ass)
        self.assertIn("Style: Caption,Malgun Gothic", ass)
        self.assertIn("Dialogue: 1,0:00:00.00,0:00:15.00,Header", ass)
        self.assertIn(r"\c&H00FDE6BA&", ass)

    def test_probe_handles_rotated_portrait_phone_video(self) -> None:
        payload = {
            "streams": [
                {
                    "codec_type": "video",
                    "width": 1920,
                    "height": 1080,
                    "avg_frame_rate": "30000/1001",
                    "side_data_list": [{"side_data_type": "Display Matrix", "rotation": -90}],
                },
                {"codec_type": "audio"},
            ],
            "format": {"duration": "19.8"},
        }
        info = bdm.parse_probe_json(payload)
        self.assertEqual((info.display_width, info.display_height), (1080, 1920))
        self.assertEqual(info.rotation, 270)
        self.assertTrue(info.has_audio)
        self.assertEqual(bdm.resolve_shorts_layout("auto", info), "crop")

    def test_landscape_video_auto_selects_blur_fit(self) -> None:
        payload = {
            "streams": [{"codec_type": "video", "width": 1920, "height": 1080}],
            "format": {"duration": "18.0"},
        }
        info = bdm.parse_probe_json(payload)
        self.assertFalse(info.has_audio)
        self.assertEqual(bdm.resolve_shorts_layout("auto", info), "blur-fit")
        vfilter, is_complex = bdm.build_shorts_video_filter("blur-fit", info, Path("/tmp/a.ass"), Path("/tmp/f"))
        self.assertTrue(is_complex)
        self.assertIn("gblur=sigma=24", vfilter)
        self.assertIn("overlay=0:586", vfilter)

    def test_audio_filter_copyright_cap_duck_and_mute(self) -> None:
        duck = bdm.build_audio_filter(
            15.0, fade_out=0.6, music_cap_from=8.0, music_cap_max=4.0, music_cap_mode="duck"
        )
        assert duck is not None
        self.assertTrue(duck.startswith("asetpts=PTS-STARTPTS,"))
        self.assertIn("volume='if(lt(t,12.000)", duck)
        self.assertIn("afade=t=out:st=14.400:d=0.600", duck)

        mute = bdm.build_audio_filter(
            15.0, fade_out=0.6, music_cap_from=8.0, music_cap_max=4.0, music_cap_mode="mute"
        )
        assert mute is not None
        self.assertIn("afade=t=out:st=12.000:d=0.600", mute)
        self.assertNotIn("st=14.400", mute)

    def test_escape_ffmpeg_filter_value_windows_and_posix(self) -> None:
        escaped = bdm.escape_ffmpeg_filter_value(r"C:\Temp\demo's [1],test.ass")
        self.assertEqual(escaped, r"C\:/Temp/demo\'s \[1\]\,test.ass")

    def test_detect_and_stage_font_from_custom_dir(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            fake_fonts = root / "fonts"
            fake_fonts.mkdir()
            (fake_fonts / "malgunbd.ttf").write_bytes(b"fake")
            match = bdm.detect_font(search_dirs=[fake_fonts])
            self.assertEqual(match.family, "Malgun Gothic")
            self.assertTrue(match.supports_korean)
            staged = bdm.stage_fonts_dir(match, root / "staged")
            self.assertIsNotNone(staged)
            assert staged is not None
            self.assertTrue((staged / "malgunbd.ttf").exists())


if __name__ == "__main__":
    unittest.main()
