from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw

from app.dedup import CandidateFrame, deduplicate_keyframes


def _make_pattern_image(path: Path, variant: str, jitter: int = 0) -> Path:
    """Create deterministic synthetic frames with distinct spatial frequencies."""
    img = Image.new("RGB", (128, 128), color=(15 + jitter, 18 + jitter, 24 + jitter))
    draw = ImageDraw.Draw(img)

    if variant == "bars_vertical":
        for x in range(0, 128, 16):
            color = (235 - jitter, 180, 40) if (x // 16) % 2 == 0 else (20, 28, 42)
            draw.rectangle([x, 0, x + 15, 127], fill=color)
    elif variant == "bars_horizontal":
        for y in range(0, 128, 16):
            color = (30, 210 - jitter, 145) if (y // 16) % 2 == 0 else (18, 22, 30)
            draw.rectangle([0, y, 127, y + 15], fill=color)
    elif variant == "diagonal_split":
        draw.polygon([(0, 0), (127, 0), (0, 127)], fill=(240, 80, 90))
        draw.ellipse([64, 64, 118, 118], fill=(245, 245, 250))
    elif variant == "checker":
        for y in range(0, 128, 32):
            for x in range(0, 128, 32):
                if ((x // 32) + (y // 32)) % 2 == 0:
                    draw.rectangle([x, y, x + 31, y + 31], fill=(250, 250, 250))
                else:
                    draw.rectangle([x, y, x + 31, y + 31], fill=(12, 16, 22))
    else:
        draw.rectangle([16, 16, 112, 112], fill=(60, 180, 245))
        draw.line([(0, 64), (127, 64)], fill=(10, 10, 10), width=12)

    img.save(path, format="JPEG", quality=92)
    return path


def test_dedup_removes_identical_and_near_identical_frames(tmp_path: Path) -> None:
    f1 = _make_pattern_image(tmp_path / "f1.jpg", "bars_vertical", jitter=0)
    f2 = _make_pattern_image(tmp_path / "f2.jpg", "bars_vertical", jitter=2)
    f3 = _make_pattern_image(tmp_path / "f3.jpg", "diagonal_split", jitter=0)
    f4 = _make_pattern_image(tmp_path / "f4.jpg", "diagonal_split", jitter=1)

    kept, dropped = deduplicate_keyframes(
        [
            CandidateFrame(f1, 0.0),
            CandidateFrame(f2, 1.5),
            CandidateFrame(f3, 3.0),
            CandidateFrame(f4, 4.5),
        ],
        phash_threshold=8,
        dhash_threshold=10,
        max_frames=10,
    )

    assert len(kept) == 2
    assert len(dropped) == 2
    assert kept[0].file_path == f1
    assert kept[0].min_hamming_distance is None
    assert kept[1].file_path == f3
    assert kept[1].min_hamming_distance is not None
    assert kept[1].min_hamming_distance > 8


def test_dedup_filters_repeating_non_adjacent_scene_cuts(tmp_path: Path) -> None:
    """Alternating A -> B -> A cuts should drop the repeated A frame."""
    a1 = _make_pattern_image(tmp_path / "a1.jpg", "diagonal_split")
    b1 = _make_pattern_image(tmp_path / "b1.jpg", "checker")
    a2 = _make_pattern_image(tmp_path / "a2.jpg", "diagonal_split", jitter=1)

    kept, dropped = deduplicate_keyframes(
        [
            CandidateFrame(a1, 0.5),
            CandidateFrame(b1, 2.0),
            CandidateFrame(a2, 4.0),
        ],
        phash_threshold=8,
        dhash_threshold=10,
        max_frames=10,
    )

    assert [k.file_path for k in kept] == [a1, b1]
    assert dropped == [a2]


def test_dedup_enforces_max_frames_cap(tmp_path: Path) -> None:
    frames = [
        CandidateFrame(_make_pattern_image(tmp_path / "v.jpg", "bars_vertical"), 0.0),
        CandidateFrame(_make_pattern_image(tmp_path / "h.jpg", "bars_horizontal"), 1.0),
        CandidateFrame(_make_pattern_image(tmp_path / "d.jpg", "diagonal_split"), 2.0),
        CandidateFrame(_make_pattern_image(tmp_path / "c.jpg", "checker"), 3.0),
    ]

    kept, dropped = deduplicate_keyframes(frames, max_frames=2)

    assert len(kept) == 2
    assert len(dropped) == 2
    assert [k.frame_index for k in kept] == [0, 1]
