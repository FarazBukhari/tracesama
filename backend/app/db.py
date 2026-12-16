from __future__ import annotations

import json
import sqlite3
import threading
from pathlib import Path
from typing import Any

from app.models import (
    DurationClassification,
    ExtractionMode,
    JobErrorModel,
    JobResponse,
    JobStatus,
    JobSummaryResponse,
    KeyframeModel,
    SearchMatchModel,
    SourceType,
    utc_now_iso,
)


SCHEMA_SQL = """
PRAGMA journal_mode=WAL;
PRAGMA foreign_keys=ON;

CREATE TABLE IF NOT EXISTS jobs (
    id TEXT PRIMARY KEY,
    status TEXT NOT NULL,
    stage_label TEXT NOT NULL,
    progress REAL NOT NULL DEFAULT 0.0,
    source_type TEXT NOT NULL,
    source_url TEXT,
    source_platform TEXT,
    source_title TEXT,
    input_filename TEXT,
    input_duration_seconds REAL,
    extraction_mode TEXT NOT NULL,
    interval_seconds REAL NOT NULL,
    scene_threshold REAL NOT NULL,
    max_frames INTEGER NOT NULL,
    phash_threshold INTEGER NOT NULL DEFAULT 8,
    dhash_threshold INTEGER NOT NULL DEFAULT 10,
    raw_frame_count INTEGER NOT NULL DEFAULT 0,
    deduped_frame_count INTEGER NOT NULL DEFAULT 0,
    proxy_used TEXT,
    provider_used TEXT,
    error_json TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS frames (
    id TEXT PRIMARY KEY,
    job_id TEXT NOT NULL,
    frame_index INTEGER NOT NULL,
    timestamp_seconds REAL NOT NULL,
    phash TEXT NOT NULL,
    dhash TEXT NOT NULL,
    min_hamming_distance INTEGER,
    width INTEGER NOT NULL DEFAULT 0,
    height INTEGER NOT NULL DEFAULT 0,
    file_path TEXT NOT NULL,
    selected INTEGER NOT NULL DEFAULT 1,
    FOREIGN KEY(job_id) REFERENCES jobs(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS matches (
    id TEXT PRIMARY KEY,
    job_id TEXT NOT NULL,
    source_frame_id TEXT NOT NULL,
    matched_url TEXT NOT NULL,
    platform TEXT NOT NULL,
    domain TEXT NOT NULL,
    title TEXT NOT NULL,
    thumbnail_url TEXT,
    input_duration_seconds REAL,
    matched_duration_seconds REAL,
    duration_delta_seconds REAL,
    classification TEXT NOT NULL,
    is_extended_cut INTEGER NOT NULL DEFAULT 0,
    provider TEXT NOT NULL,
    confidence_note TEXT,
    rank_score REAL NOT NULL DEFAULT 0.0,
    is_playable INTEGER,
    visual_hamming_distance INTEGER,
    is_verified_visual INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY(job_id) REFERENCES jobs(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_frames_job_id ON frames(job_id, frame_index);
CREATE INDEX IF NOT EXISTS idx_matches_job_id ON matches(job_id, rank_score DESC);
"""


class JobStore:
    """Lightweight SQLite store suitable for personal, low-concurrency usage."""

    def __init__(self, db_path: Path) -> None:
        self.db_path = db_path
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        self._init_schema()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path, check_same_thread=False)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys=ON;")
        return conn

    def _init_schema(self) -> None:
        with self._lock, self._connect() as conn:
            conn.executescript(SCHEMA_SQL)
            # Lightweight backward-compatible migrations for existing local SQLite DBs
            cols = {
                row["name"]
                for row in conn.execute("PRAGMA table_info(matches)").fetchall()
            }
            if "is_playable" not in cols:
                conn.execute("ALTER TABLE matches ADD COLUMN is_playable INTEGER")
            if "visual_hamming_distance" not in cols:
                conn.execute("ALTER TABLE matches ADD COLUMN visual_hamming_distance INTEGER")
            if "is_verified_visual" not in cols:
                conn.execute(
                    "ALTER TABLE matches ADD COLUMN is_verified_visual INTEGER NOT NULL DEFAULT 0"
                )

    def create_job(
        self,
        *,
        job_id: str,
        source_type: SourceType,
        source_url: str | None,
        source_platform: str | None,
        input_filename: str | None,
        extraction_mode: ExtractionMode,
        interval_seconds: float,
        scene_threshold: float,
        max_frames: int,
        phash_threshold: int,
        dhash_threshold: int,
    ) -> JobResponse:
        now = utc_now_iso()
        with self._lock, self._connect() as conn:
            conn.execute(
                """
                INSERT INTO jobs (
                    id, status, stage_label, progress, source_type, source_url,
                    source_platform, input_filename, extraction_mode,
                    interval_seconds, scene_threshold, max_frames,
                    phash_threshold, dhash_threshold, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    job_id,
                    JobStatus.QUEUED.value,
                    "Queued for processing",
                    0.05,
                    source_type.value,
                    source_url,
                    source_platform,
                    input_filename,
                    extraction_mode.value,
                    interval_seconds,
                    scene_threshold,
                    max_frames,
                    phash_threshold,
                    dhash_threshold,
                    now,
                    now,
                ),
            )
        job = self.get_job(job_id)
        assert job is not None
        return job

    def update_job(self, job_id: str, **fields: Any) -> None:
        if not fields:
            return
        fields["updated_at"] = utc_now_iso()
        if "status" in fields and isinstance(fields["status"], JobStatus):
            fields["status"] = fields["status"].value
        if "error" in fields:
            error_val = fields.pop("error")
            if isinstance(error_val, JobErrorModel):
                fields["error_json"] = error_val.model_dump_json()
            elif error_val is None:
                fields["error_json"] = None
            else:
                fields["error_json"] = json.dumps(error_val)

        assignments = ", ".join(f"{col} = ?" for col in fields)
        values = list(fields.values()) + [job_id]
        with self._lock, self._connect() as conn:
            conn.execute(f"UPDATE jobs SET {assignments} WHERE id = ?", values)

    def replace_frames(self, job_id: str, frames: list[dict[str, Any]]) -> None:
        with self._lock, self._connect() as conn:
            conn.execute("DELETE FROM frames WHERE job_id = ?", (job_id,))
            conn.executemany(
                """
                INSERT INTO frames (
                    id, job_id, frame_index, timestamp_seconds, phash, dhash,
                    min_hamming_distance, width, height, file_path, selected
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                [
                    (
                        f["id"],
                        job_id,
                        f["frame_index"],
                        f["timestamp_seconds"],
                        f["phash"],
                        f["dhash"],
                        f.get("min_hamming_distance"),
                        f.get("width", 0),
                        f.get("height", 0),
                        str(f["file_path"]),
                        1 if f.get("selected", True) else 0,
                    )
                    for f in frames
                ],
            )

    def set_frame_selection(self, job_id: str, selected_frame_ids: list[str]) -> None:
        selected_set = set(selected_frame_ids)
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT id FROM frames WHERE job_id = ?", (job_id,)
            ).fetchall()
            for row in rows:
                is_selected = 1 if row["id"] in selected_set else 0
                conn.execute(
                    "UPDATE frames SET selected = ? WHERE id = ?",
                    (is_selected, row["id"]),
                )

    def replace_matches(self, job_id: str, matches: list[SearchMatchModel]) -> None:
        with self._lock, self._connect() as conn:
            conn.execute("DELETE FROM matches WHERE job_id = ?", (job_id,))
            conn.executemany(
                """
                INSERT INTO matches (
                    id, job_id, source_frame_id, matched_url, platform, domain,
                    title, thumbnail_url, input_duration_seconds,
                    matched_duration_seconds, duration_delta_seconds,
                    classification, is_extended_cut, provider,
                    confidence_note, rank_score,
                    is_playable, visual_hamming_distance, is_verified_visual
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                [
                    (
                        m.id,
                        job_id,
                        m.source_frame_id,
                        m.matched_url,
                        m.platform,
                        m.domain,
                        m.title,
                        m.thumbnail_url,
                        m.input_duration_seconds,
                        m.matched_duration_seconds,
                        m.duration_delta_seconds,
                        m.classification.value,
                        1 if m.is_extended_cut else 0,
                        m.provider,
                        m.confidence_note,
                        m.rank_score,
                        None if m.is_playable is None else (1 if m.is_playable else 0),
                        m.visual_hamming_distance,
                        1 if m.is_verified_visual else 0,
                    )
                    for m in matches
                ],
            )

    def get_match(self, job_id: str, match_id: str) -> SearchMatchModel | None:
        with self._lock, self._connect() as conn:
            mr = conn.execute(
                "SELECT * FROM matches WHERE job_id = ? AND id = ?",
                (job_id, match_id),
            ).fetchone()
            if mr is None:
                return None
            return self._row_to_match(mr)

    @staticmethod
    def _row_to_match(mr: sqlite3.Row) -> SearchMatchModel:
        playable_raw = mr["is_playable"]
        return SearchMatchModel(
            id=mr["id"],
            job_id=mr["job_id"],
            source_frame_id=mr["source_frame_id"],
            matched_url=mr["matched_url"],
            platform=mr["platform"],
            domain=mr["domain"],
            title=mr["title"],
            thumbnail_url=mr["thumbnail_url"],
            input_duration_seconds=mr["input_duration_seconds"],
            matched_duration_seconds=mr["matched_duration_seconds"],
            duration_delta_seconds=mr["duration_delta_seconds"],
            classification=DurationClassification(mr["classification"]),
            is_extended_cut=bool(mr["is_extended_cut"]),
            provider=mr["provider"],
            confidence_note=mr["confidence_note"],
            rank_score=mr["rank_score"],
            is_playable=None if playable_raw is None else bool(playable_raw),
            visual_hamming_distance=mr["visual_hamming_distance"],
            is_verified_visual=bool(mr["is_verified_visual"]),
        )

    def get_frame_file_path(self, job_id: str, frame_id: str) -> Path | None:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT file_path FROM frames WHERE job_id = ? AND id = ?",
                (job_id, frame_id),
            ).fetchone()
            if row is None:
                return None
            return Path(row["file_path"])

    def get_job_frame_records(self, job_id: str) -> list[dict[str, Any]]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM frames WHERE job_id = ? ORDER BY frame_index ASC",
                (job_id,),
            ).fetchall()
            return [dict(r) for r in rows]

    def get_job(self, job_id: str) -> JobResponse | None:
        with self._lock, self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM jobs WHERE id = ?", (job_id,)
            ).fetchone()
            if row is None:
                return None

            frame_rows = conn.execute(
                "SELECT * FROM frames WHERE job_id = ? ORDER BY frame_index ASC",
                (job_id,),
            ).fetchall()
            match_rows = conn.execute(
                "SELECT * FROM matches WHERE job_id = ? ORDER BY rank_score DESC, id ASC",
                (job_id,),
            ).fetchall()

        error_model: JobErrorModel | None = None
        if row["error_json"]:
            try:
                error_model = JobErrorModel.model_validate_json(row["error_json"])
            except Exception:
                error_model = JobErrorModel(
                    code="UNKNOWN_ERROR", message=str(row["error_json"])
                )

        frames = [
            KeyframeModel(
                id=fr["id"],
                job_id=fr["job_id"],
                frame_index=fr["frame_index"],
                timestamp_seconds=fr["timestamp_seconds"],
                phash=fr["phash"],
                dhash=fr["dhash"],
                min_hamming_distance=fr["min_hamming_distance"],
                width=fr["width"],
                height=fr["height"],
                image_url=f"/jobs/{job_id}/frames/{fr['id']}",
                selected=bool(fr["selected"]),
            )
            for fr in frame_rows
        ]

        matches = [self._row_to_match(mr) for mr in match_rows]

        return JobResponse(
            id=row["id"],
            status=JobStatus(row["status"]),
            stage_label=row["stage_label"],
            progress=row["progress"],
            source_type=SourceType(row["source_type"]),
            source_url=row["source_url"],
            source_platform=row["source_platform"],
            source_title=row["source_title"],
            input_filename=row["input_filename"],
            input_duration_seconds=row["input_duration_seconds"],
            extraction_mode=ExtractionMode(row["extraction_mode"]),
            interval_seconds=row["interval_seconds"],
            scene_threshold=row["scene_threshold"],
            max_frames=row["max_frames"],
            raw_frame_count=row["raw_frame_count"],
            deduped_frame_count=row["deduped_frame_count"],
            proxy_used=row["proxy_used"],
            provider_used=row["provider_used"],
            error=error_model,
            frames=frames,
            matches=matches,
            created_at=row["created_at"],
            updated_at=row["updated_at"],
        )

    def list_jobs(self, limit: int = 30) -> list[JobSummaryResponse]:
        with self._lock, self._connect() as conn:
            rows = conn.execute(
                """
                SELECT
                    j.*,
                    (SELECT COUNT(*) FROM matches m WHERE m.job_id = j.id) AS match_count,
                    (SELECT COUNT(*) FROM matches m WHERE m.job_id = j.id AND m.is_extended_cut = 1) AS extended_cut_count
                FROM jobs j
                ORDER BY j.created_at DESC
                LIMIT ?
                """,
                (limit,),
            ).fetchall()

        return [
            JobSummaryResponse(
                id=r["id"],
                status=JobStatus(r["status"]),
                stage_label=r["stage_label"],
                source_type=SourceType(r["source_type"]),
                source_url=r["source_url"],
                source_platform=r["source_platform"],
                source_title=r["source_title"],
                input_duration_seconds=r["input_duration_seconds"],
                deduped_frame_count=r["deduped_frame_count"],
                match_count=r["match_count"],
                extended_cut_count=r["extended_cut_count"],
                created_at=r["created_at"],
                updated_at=r["updated_at"],
            )
            for r in rows
        ]
