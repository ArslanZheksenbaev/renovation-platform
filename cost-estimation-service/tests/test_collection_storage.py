"""Regression tests for preservation and atomic publication of working prices."""
import copy
import json
from pathlib import Path
import subprocess
import sys

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import material_parser as mp
import price_storage as storage


@pytest.fixture
def catalog(monkeypatch):
    """Real HTML extraction/normalisation for three shops and all four categories."""
    titles = {
        "laminate": ("Ламинат Test (2 м2)", "м2"),
        "porcelain_tile": ("Керамогранит Test (2 м2)", "м2"),
        "wallpaper": ("Обои Test 1x10 м", "рул"),
        "paint": ("Краска интерьерная Test 9 л", "шт"),
    }
    sites = [{"name": f"shop{i}",
              "catalog_urls": {cat: [f"https://shop{i}.test/{cat}"] for cat in titles},
              "item": ".card", "title": "a", "price": ".price", "link": "a",
              "props": None, "price_units": {}, "piece_means": {}}
             for i in range(3)]

    def fetch(url):
        cat = url.rsplit("/", 1)[-1]
        title, unit = titles[cat]
        return "".join(f'<div class="card"><a href="/{cat}/{i}">{title} {i}</a>'
                       f'<span class="price">{3000 + i * 100} ₸ /{unit}</span></div>'
                       for i in range(3))

    monkeypatch.setattr(mp, "fetch", fetch)
    return sites


def current_bytes(root):
    directory = storage.resolve_data_dir(root)
    return {name: (directory / name).read_bytes() for name in storage.SNAPSHOT_FILES}


def test_success_publishes_complete_snapshot_and_keeps_old_reads_pinned(tmp_path, catalog):
    _, summary, _ = mp.collect(tmp_path, catalog)
    first = storage.resolve_data_dir(tmp_path)
    assert first.parent == tmp_path / "runs"
    assert mp.validate_summary(summary) == []
    assert json.loads((first / "summary.json").read_text()) == summary
    assert storage.resolve_summary_path(tmp_path / "summary.json") == first / "summary.json"
    before = current_bytes(tmp_path)
    mp.collect(tmp_path, catalog)
    assert storage.resolve_data_dir(tmp_path) != first
    assert {name: (first / name).read_bytes() for name in before} == before


@pytest.mark.parametrize("failure", ["skipped", "network", "missing_category", "too_few_shops"])
def test_bad_refresh_keeps_published_dataset(tmp_path, catalog, monkeypatch, failure):
    mp.collect(tmp_path, catalog)
    pointer = (tmp_path / "current.json").read_bytes()
    before = current_bytes(tmp_path)
    sites = copy.deepcopy(catalog)
    if failure == "skipped":
        monkeypatch.setattr(mp, "fetch", lambda url: None)
    elif failure == "network":
        def fail(url):
            raise mp.requests.ConnectionError("network down")
        monkeypatch.setattr(mp, "fetch", fail)
    elif failure == "missing_category":
        for site in sites:
            del site["catalog_urls"]["paint"]
    else:
        sites = sites[:2]
    with pytest.raises(mp.CollectionRejected, match="working prices unchanged"):
        mp.collect(tmp_path, sites)
    assert (tmp_path / "current.json").read_bytes() == pointer
    assert current_bytes(tmp_path) == before
    rejected = [json.loads(p.read_text()) for p in (tmp_path / "runs").glob("*/run_meta.json")
                if json.loads(p.read_text())["validation_status"] == "rejected"]
    assert len(rejected) == 1 and rejected[0]["validation_errors"]
    if failure in ("skipped", "network"):
        assert len(rejected[0]["fetch_errors"]) == 12


def test_failed_first_run_has_diagnostics_but_no_working_summary(tmp_path, monkeypatch):
    with pytest.raises(mp.CollectionRejected):
        mp.collect(tmp_path, sites=[])
    assert not (tmp_path / "current.json").exists()
    assert not (tmp_path / "summary.json").exists()
    meta = json.loads(next((tmp_path / "runs").glob("*/run_meta.json")).read_text())
    assert len(meta["warnings_main"]) == 4
    assert meta["validation_status"] == "rejected"


def test_zero_paint_is_archived_as_rejected_while_valid_collection_is_published(tmp_path, catalog, monkeypatch):
    original = mp.fetch

    def fetch(url):
        html = original(url)
        if url.endswith("/paint"):
            html += ('<div class="card"><a href="/paint/zero">Краска интерьерная Test 0 л</a>'
                     '<span class="price">1000 ₸ /шт</span></div>')
        return html

    monkeypatch.setattr(mp, "fetch", fetch)
    products, summary, _ = mp.collect(tmp_path, catalog)
    active = storage.resolve_data_dir(tmp_path)
    rejected = mp._read_csv(active / "rejected.csv")
    assert len(rejected) == 3
    assert {row["reject_reason"] for row in rejected} == {"invalid paint amount"}
    assert len(products) == 39
    assert summary["paint"]["n_products"] == 9
    log = mp._read_csv(active / "run_log.csv")
    assert sum(int(row["rejected_no_size"]) for row in log) == 3


@pytest.mark.parametrize("value", [0, -1, float("nan"), float("inf"), None, True])
def test_invalid_aggregate_is_not_publishable(value):
    summary = json.loads((Path(__file__).parents[1] / "examples/summary.example.json").read_text())
    summary["paint"]["median"] = value
    assert mp.validate_summary(summary)


def test_reversed_price_range_is_not_publishable():
    summary = json.loads((Path(__file__).parents[1] / "examples/summary.example.json").read_text())
    summary["paint"]["min"] = summary["paint"]["max"] + 1
    assert any("min <= median <= max" in error for error in mp.validate_summary(summary))


@pytest.mark.parametrize("failed_file", ["raw_prices.csv", "rejected.csv", "run_log.csv"])
def test_archive_write_failure_keeps_working_dataset(tmp_path, catalog, monkeypatch, failed_file):
    mp.collect(tmp_path, catalog)
    pointer = (tmp_path / "current.json").read_bytes()
    before = current_bytes(tmp_path)
    original = mp._write_csv

    def fail(path, *args, **kwargs):
        if path.name == failed_file:
            raise OSError("disk write failed")
        return original(path, *args, **kwargs)

    monkeypatch.setattr(mp, "_write_csv", fail)
    with pytest.raises(OSError, match="disk write failed"):
        mp.collect(tmp_path, catalog)
    assert (tmp_path / "current.json").read_bytes() == pointer
    assert current_bytes(tmp_path) == before


def test_atomic_pointer_replace_failure_preserves_working_dataset(tmp_path, catalog, monkeypatch):
    mp.collect(tmp_path, catalog)
    pointer = (tmp_path / "current.json").read_bytes()
    before = current_bytes(tmp_path)
    original = storage.os.replace

    def fail(source, target):
        if Path(target).name == "current.json":
            raise PermissionError("pointer locked")
        return original(source, target)

    monkeypatch.setattr(storage.os, "replace", fail)
    with pytest.raises(PermissionError, match="pointer locked"):
        mp.collect(tmp_path, catalog)
    assert (tmp_path / "current.json").read_bytes() == pointer
    assert current_bytes(tmp_path) == before
    assert not list(tmp_path.glob(".current.json.*.tmp"))


def test_legacy_flat_prices_survive_failed_refresh(tmp_path, monkeypatch):
    legacy = b'{"previous": "prices"}'
    (tmp_path / "summary.json").write_bytes(legacy)
    with pytest.raises(mp.CollectionRejected):
        mp.collect(tmp_path, sites=[])
    assert storage.resolve_summary_path(tmp_path / "summary.json").read_bytes() == legacy


def test_legacy_files_are_preserved_when_new_snapshot_is_published(tmp_path, catalog):
    legacy = b'{"previous": "prices"}'
    (tmp_path / "summary.json").write_bytes(legacy)
    _, summary, _ = mp.collect(tmp_path, catalog)
    assert (tmp_path / "summary.json").read_bytes() == legacy
    assert json.loads(storage.resolve_summary_path(tmp_path / "summary.json").read_text()) == summary


@pytest.mark.parametrize("failed_file", ["summary.json", "summary_sensitivity.json"])
def test_summary_write_failure_does_not_publish(tmp_path, catalog, monkeypatch, failed_file):
    mp.collect(tmp_path, catalog)
    pointer = (tmp_path / "current.json").read_bytes()
    before = current_bytes(tmp_path)
    original = Path.write_text

    def fail(path, *args, **kwargs):
        if path.name == failed_file:
            raise OSError("summary write failed")
        return original(path, *args, **kwargs)

    monkeypatch.setattr(Path, "write_text", fail)
    with pytest.raises(OSError, match="summary write failed"):
        mp.collect(tmp_path, catalog)
    assert (tmp_path / "current.json").read_bytes() == pointer
    assert current_bytes(tmp_path) == before


def test_missing_first_dataset_reports_unavailable_in_cli(tmp_path):
    result = subprocess.run([sys.executable, str(Path(mp.__file__)), "estimate", "--summary",
                             str(tmp_path / "summary.json"), "--style", "american",
                             "--floor", "18", "--walls", "45", "--ceiling", "18"],
                            capture_output=True, text=True)
    assert result.returncode == 1
    assert "Working prices unavailable" in result.stderr
    assert not result.stdout


def test_runtime_consumers_follow_pointer(tmp_path, catalog):
    _, summary, _ = mp.collect(tmp_path, catalog)
    active = storage.resolve_data_dir(tmp_path)
    # Old root files must not be mixed into the active snapshot.
    (tmp_path / "summary.json").write_text("{}")
    (tmp_path / "raw_prices.csv").write_text("bad legacy data")
    assert json.loads((active / "summary.json").read_text()) == summary
    assert len(mp._read_csv(active / "raw_prices.csv")) == 36
    mp.cmd_sample(tmp_path, 5, 42)
    assert len(mp._read_csv(tmp_path / "verification_sheet.csv")) == 5
    mp.cmd_match(tmp_path)
    result = subprocess.run([sys.executable, str(Path(mp.__file__)), "estimate", "--summary",
                             str(tmp_path / "summary.json"), "--style", "american",
                             "--floor", "18", "--walls", "45", "--ceiling", "18"],
                            capture_output=True, text=True)
    assert result.returncode == 0, result.stderr
    assert json.loads(result.stdout) == mp.estimate("american", dict(floor=18, walls=45, ceiling=18), summary)


def test_cli_rejected_collection_exits_nonzero(tmp_path, monkeypatch, capsys):
    def fail(out):
        raise mp.CollectionRejected("working prices unchanged")
    monkeypatch.setattr(mp, "collect", fail)
    monkeypatch.setattr(sys, "argv", ["material_parser.py", "collect", "--out", str(tmp_path)])
    with pytest.raises(SystemExit) as error:
        mp.main()
    assert error.value.code == 1
    assert "working prices unchanged" in capsys.readouterr().err


def test_incomplete_or_rejected_snapshot_cannot_be_published(tmp_path):
    archive = tmp_path / "runs" / "bad-run"
    archive.mkdir(parents=True)
    with pytest.raises(ValueError, match="incomplete"):
        storage.publish_snapshot(tmp_path, archive.name)
    for name in storage.SNAPSHOT_FILES:
        (archive / name).write_text("{}")
    with pytest.raises(ValueError, match="unvalidated"):
        storage.publish_snapshot(tmp_path, archive.name)
    assert not (tmp_path / "current.json").exists()


@pytest.mark.parametrize("pointer", [{"run_id": "missing"}, {"run_id": "../outside"}, []])
def test_broken_pointer_does_not_silently_use_legacy_prices(tmp_path, pointer):
    (tmp_path / "summary.json").write_text("{}")
    (tmp_path / "current.json").write_text(json.dumps(pointer))
    with pytest.raises(ValueError):
        storage.resolve_summary_path(tmp_path / "summary.json")
