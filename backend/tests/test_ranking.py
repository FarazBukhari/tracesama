from __future__ import annotations

from app.models import DurationClassification
from app.ranking import (
    RawSearchHit,
    canonicalize_url,
    classify_duration_delta,
    detect_platform,
    rank_and_deduplicate_matches,
)


def test_duration_delta_classification() -> None:
    delta, kind, is_ext = classify_duration_delta(20.0, 62.0)
    assert delta == 42.0
    assert kind == DurationClassification.EXTENDED_CUT
    assert is_ext is True

    delta, kind, is_ext = classify_duration_delta(20.0, 21.5)
    assert delta == 1.5
    assert kind == DurationClassification.EXACT_MATCH
    assert is_ext is False

    delta, kind, is_ext = classify_duration_delta(20.0, 12.0)
    assert delta == -8.0
    assert kind == DurationClassification.SHORTER_CLIP
    assert is_ext is False

    delta, kind, is_ext = classify_duration_delta(20.0, None)
    assert delta is None
    assert kind == DurationClassification.UNKNOWN
    assert is_ext is False


def test_ranking_prioritizes_extended_cuts_and_deduplicates_tracking_urls() -> None:
    raw_hits = [
        RawSearchHit(
            source_frame_id="f_1",
            matched_url="https://www.instagram.com/reel/abc123/?igshid=track1",
            title="Short IG Repost",
            provider="mock",
            matched_duration_seconds=12.0,
        ),
        RawSearchHit(
            source_frame_id="f_1",
            matched_url="https://www.youtube.com/watch?v=orig999&utm_source=share",
            title="Full Original Video",
            provider="mock",
            matched_duration_seconds=85.0,
            thumbnail_url="https://img.example/1.jpg",
        ),
        RawSearchHit(
            source_frame_id="f_2",
            matched_url="https://youtube.com/watch?v=orig999&si=extra",
            title="Full Original Video",
            provider="mock",
            matched_duration_seconds=85.0,
        ),
        RawSearchHit(
            source_frame_id="f_2",
            matched_url="https://x.com/user/status/42",
            title="Same Length Mirror",
            provider="mock",
            matched_duration_seconds=20.5,
        ),
        RawSearchHit(
            source_frame_id="f_1",
            matched_url="https://vimeo.com/77777",
            title="Unknown Length Page",
            provider="mock",
            matched_duration_seconds=None,
        ),
    ]

    ranked = rank_and_deduplicate_matches(
        job_id="job_1",
        input_duration_seconds=20.0,
        raw_hits=raw_hits,
    )

    assert len(ranked) == 4  # Two YouTube variants merged into one canonical entry
    assert ranked[0].platform == "YouTube"
    assert ranked[0].is_extended_cut is True
    assert ranked[0].duration_delta_seconds == 65.0
    assert ranked[0].confidence_note is not None
    assert "2 keyframes" in ranked[0].confidence_note

    assert ranked[1].classification == DurationClassification.EXACT_MATCH
    assert ranked[2].classification == DurationClassification.UNKNOWN
    assert ranked[3].classification == DurationClassification.SHORTER_CLIP


def test_canonicalize_and_platform_detection() -> None:
    assert (
        canonicalize_url("https://www.threads.net/@user/post/xyz?utm_medium=copy")
        == "https://threads.net/@user/post/xyz"
    )
    assert detect_platform("https://www.threads.net/@user/post/xyz") == "Threads"
    assert detect_platform("https://twitter.com/a/status/1") == "X"
    assert detect_platform("https://fb.watch/abc/") == "Facebook"
