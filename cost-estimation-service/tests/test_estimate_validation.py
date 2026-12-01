"""Input, price availability and CLI contract of the public estimate function."""
import copy
import json
from pathlib import Path
import subprocess
import sys

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import material_parser as mp


@pytest.fixture
def areas():
    return {"floor": 10, "walls": 20, "ceiling": 10}


@pytest.fixture
def summary():
    return {
        "laminate": {"min": 100, "median": 150, "max": 200, "n_sources": 3},
        "wallpaper": {"min": 50, "median": 60, "max": 70, "n_sources": 3},
        "paint": {"min": 10, "median": 20, "max": 30, "n_sources": 3},
        "porcelain_tile": {"min": 200, "median": 250, "max": 300, "n_sources": 3},
    }


def test_valid_estimate_preserves_original_formula_and_schema(areas, summary):
    original = copy.deepcopy((areas, summary))
    result = mp.estimate("american", areas, summary)
    assert result == {
        "style": "american",
        "lines": [
            {"surface": "floor", "category": "laminate", "area_m2": 10, "waste": 1.08,
             "unit_price_median": 150, "cost": 1620, "low": 1080, "high": 2160, "n_sources": 3},
            {"surface": "walls", "category": "wallpaper", "area_m2": 20, "waste": 1.15,
             "unit_price_median": 60, "cost": 1380, "low": 1150, "high": 1610, "n_sources": 3},
            {"surface": "ceiling", "category": "paint", "area_m2": 10, "waste": 1.05,
             "unit_price_median": 20, "cost": 210, "low": 105, "high": 315, "n_sources": 3},
        ],
        "total": 3210, "low": 2335, "high": 4085,
    }
    assert (areas, summary) == original


@pytest.mark.parametrize("surface", ["floor", "walls", "ceiling"])
@pytest.mark.parametrize("value", [-1, float("nan"), float("inf"), -float("inf"),
                                    "18", "", None, True, False, [], {}, 10 ** 1000])
def test_invalid_area_raises_structured_error(surface, value, areas, summary):
    areas[surface] = value
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate("american", areas, summary)
    payload = error.value.to_dict()
    assert payload["error"] == "invalid_input"
    assert surface in payload["fields"]
    json.dumps(payload, allow_nan=False)


@pytest.mark.parametrize("style", ["unknown", "", None, [], {}, True, 1])
def test_unknown_or_invalid_style_is_controlled(style, areas, summary):
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate(style, areas, summary)
    assert "style" in error.value.fields


@pytest.mark.parametrize("surface", ["floor", "walls", "ceiling"])
def test_missing_area_must_not_silently_become_zero(surface, areas, summary):
    del areas[surface]
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate("american", areas, summary)
    assert surface in error.value.fields


@pytest.mark.parametrize("value", [None, [], "", 18, True])
def test_areas_must_be_a_mapping(value, summary):
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate("american", value, summary)
    assert "areas" in error.value.fields


def test_unknown_area_key_is_reported(areas, summary):
    areas["flor"] = 10
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate("american", areas, summary)
    assert "flor" in error.value.fields


def test_all_zero_areas_do_not_produce_misleading_zero_estimate(summary):
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate("american", dict(floor=0, walls=0, ceiling=0), summary)
    assert "areas" in error.value.fields


def test_collects_multiple_input_errors(areas, summary):
    areas["floor"] = -1
    areas["walls"] = None
    with pytest.raises(mp.InvalidEstimateInput) as error:
        mp.estimate("american", areas, summary)
    assert set(error.value.fields) == {"floor", "walls"}


def test_explicit_zero_skips_surface_and_does_not_require_its_prices(summary):
    result = mp.estimate("contemporary", dict(floor=0, walls=20, ceiling=10),
                         {"paint": summary["paint"]})
    assert [line["surface"] for line in result["lines"]] == ["walls", "ceiling"]
    assert result["total"] == 630


def test_missing_unused_category_is_allowed(areas, summary):
    del summary["porcelain_tile"]
    assert mp.estimate("american", areas, summary)["total"] == 3210


@pytest.mark.parametrize("category", ["laminate", "wallpaper", "paint"])
def test_missing_required_category_prevents_entire_estimate(category, areas, summary):
    del summary[category]
    with pytest.raises(mp.PricesUnavailable) as error:
        mp.estimate("american", areas, summary)
    assert error.value.code == "prices_unavailable"
    assert category in error.value.fields


@pytest.mark.parametrize("value", [None, [], "", 123, True, {}])
def test_missing_or_invalid_summary_is_controlled(value, areas):
    with pytest.raises(mp.PricesUnavailable):
        mp.estimate("american", areas, value)


@pytest.mark.parametrize("value", [None, [], 123, "invalid", True])
def test_invalid_category_shape_is_controlled(value, areas, summary):
    summary["paint"] = value
    with pytest.raises(mp.PricesUnavailable) as error:
        mp.estimate("american", areas, summary)
    assert "paint" in error.value.fields


@pytest.mark.parametrize("field", ["min", "median", "max"])
@pytest.mark.parametrize("value", [0, -1, None, "100", True, float("nan"), float("inf"), 10 ** 1000])
def test_invalid_price_prevents_estimate(field, value, areas, summary):
    summary["paint"][field] = value
    with pytest.raises(mp.PricesUnavailable) as error:
        mp.estimate("american", areas, summary)
    assert f"paint.{field}" in error.value.fields


@pytest.mark.parametrize("field", ["min", "median", "max", "n_sources"])
def test_missing_price_field_is_controlled(field, areas, summary):
    del summary["paint"][field]
    with pytest.raises(mp.PricesUnavailable) as error:
        mp.estimate("american", areas, summary)
    assert f"paint.{field}" in error.value.fields


@pytest.mark.parametrize("value", [0, -1, True, 1.5, "3", None])
def test_invalid_source_count_is_controlled(value, areas, summary):
    summary["paint"]["n_sources"] = value
    with pytest.raises(mp.PricesUnavailable) as error:
        mp.estimate("american", areas, summary)
    assert "paint.n_sources" in error.value.fields


def test_reversed_price_range_is_controlled(areas, summary):
    summary["paint"]["min"] = 100
    with pytest.raises(mp.PricesUnavailable) as error:
        mp.estimate("american", areas, summary)
    assert "paint" in error.value.fields


def test_finite_values_whose_product_overflows_are_controlled(areas, summary):
    areas["floor"] = 1e308
    with pytest.raises(mp.InvalidEstimateInput):
        mp.estimate("american", areas, summary)


def test_finite_line_costs_whose_total_overflows_are_controlled(areas, summary):
    areas.update(floor=1, walls=1, ceiling=1)
    for category in summary:
        summary[category].update(min=1e308, median=1e308, max=1e308)
    with pytest.raises(mp.InvalidEstimateInput):
        mp.estimate("american", areas, summary)


def run_estimate_cli(tmp_path, summary, *area_options):
    path = tmp_path / "prices.json"
    path.write_text(json.dumps(summary), encoding="utf-8")
    return subprocess.run([sys.executable, str(Path(mp.__file__)), "estimate", "--summary",
                           str(path), "--style", "american", *area_options],
                          capture_output=True, encoding="utf-8", env=_utf8_environment())


def _utf8_environment():
    import os
    return dict(os.environ, PYTHONIOENCODING="utf-8", PYTHONDONTWRITEBYTECODE="1")


@pytest.mark.parametrize("floor", ["-1", "nan", "inf", "-inf"])
def test_cli_returns_json_error_without_partial_result_or_traceback(tmp_path, summary, floor):
    result = run_estimate_cli(tmp_path, summary, f"--floor={floor}", "--walls=20", "--ceiling=10")
    assert result.returncode == 1
    assert not result.stdout
    payload = json.loads(result.stderr)
    assert payload["error"] == "invalid_input"
    assert "floor" in payload["fields"]


def test_cli_missing_prices_returns_controlled_json(tmp_path, summary):
    del summary["paint"]
    result = run_estimate_cli(tmp_path, summary, "--floor=10", "--walls=20", "--ceiling=10")
    assert result.returncode == 1
    assert not result.stdout
    payload = json.loads(result.stderr)
    assert payload["error"] == "prices_unavailable"
    assert "paint" in payload["fields"]


def test_cli_success_keeps_existing_output_contract(tmp_path, summary, areas):
    result = run_estimate_cli(tmp_path, summary, "--floor=10", "--walls=20", "--ceiling=10")
    assert result.returncode == 0, result.stderr
    assert json.loads(result.stdout) == mp.estimate("american", areas, summary)


def test_cli_malformed_price_json_is_a_controlled_error(tmp_path):
    path = tmp_path / "summary.json"
    path.write_text("{invalid json", encoding="utf-8")
    result = subprocess.run([sys.executable, str(Path(mp.__file__)), "estimate", "--summary",
                             str(path), "--style", "american", "--floor=10", "--walls=20", "--ceiling=10"],
                            capture_output=True, encoding="utf-8", env=_utf8_environment())
    assert result.returncode == 1
    assert not result.stdout
    assert json.loads(result.stderr)["error"] == "prices_unavailable"
