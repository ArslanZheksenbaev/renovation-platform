"""Publish immutable collection snapshots through one atomic current.json pointer.

Directories without a pointer retain the original flat-file layout. New collections
live in runs/<run_id>/; readers must resolve the directory once per operation.
"""
import json
import os
from pathlib import Path
import tempfile


SNAPSHOT_FILES = ("raw_prices.csv", "rejected.csv", "summary.json",
                  "summary_sensitivity.json", "run_meta.json", "run_log.csv")


def atomic_write_json(path, value):
    """A failed write/replace leaves the existing file intact, including on Windows."""
    path = Path(path)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent,
                                         prefix=f".{path.name}.", suffix=".tmp",
                                         delete=False) as stream:
            temporary = Path(stream.name)
            json.dump(value, stream, ensure_ascii=False, indent=2, allow_nan=False)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def resolve_data_dir(directory):
    """Pin one complete snapshot. A broken pointer is an error, never a silent fallback."""
    directory = Path(directory)
    pointer = directory / "current.json"
    if not pointer.exists():
        return directory
    manifest = json.loads(pointer.read_text("utf-8"))
    run_id = manifest.get("run_id") if isinstance(manifest, dict) else None
    if (not isinstance(run_id, str) or not run_id or run_id in (".", "..")
            or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_" for c in run_id)):
        raise ValueError(f"Invalid collection pointer: {pointer}")
    snapshot = directory / "runs" / run_id
    if not all((snapshot / name).is_file() for name in SNAPSHOT_FILES):
        raise ValueError(f"Incomplete collection snapshot: {snapshot}")
    meta = json.loads((snapshot / "run_meta.json").read_text("utf-8"))
    if meta.get("run_id") != run_id or meta.get("validation_status") != "accepted":
        raise ValueError(f"Unvalidated collection snapshot: {snapshot}")
    return snapshot


def resolve_summary_path(path):
    path = Path(path)
    if path.name in ("summary.json", "summary_sensitivity.json"):
        return resolve_data_dir(path.parent) / path.name
    return path


def publish_snapshot(directory, run_id):
    """Called only after all snapshot files have been written and validated."""
    directory = Path(directory)
    snapshot = directory / "runs" / run_id
    if not all((snapshot / name).is_file() for name in SNAPSHOT_FILES):
        raise ValueError(f"Cannot publish incomplete snapshot: {snapshot}")
    meta = json.loads((snapshot / "run_meta.json").read_text("utf-8"))
    if meta.get("run_id") != run_id or meta.get("validation_status") != "accepted":
        raise ValueError(f"Cannot publish unvalidated snapshot: {snapshot}")
    atomic_write_json(directory / "current.json", {"run_id": run_id})
