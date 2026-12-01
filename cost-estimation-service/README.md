# Cost Estimation

Initial migration for YouTrack DIP-14: a Python module and CLI for preliminary
renovation material estimates. It collects catalog prices, normalises them to
KZT per square metre and calculates floor, wall and ceiling costs with waste
allowances. Java Spring Boot integration and the HTTP API are subsequent steps.

## Setup

Tested with Python 3.14. Run these PowerShell commands from this directory:

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt
.\.venv\Scripts\python.exe -m pytest -q
.\.venv\Scripts\python.exe material_parser.py selftest
```

For collection and estimation only, install `requirements.txt` instead.
`requirements-dev.txt` also includes tests and the dependencies of the optional
verification-analysis CLI retained from the original module.

## Try an estimate without network access

`examples/summary.example.json` contains synthetic prices for demonstration and
regression tests. They are not live store quotations and have no collection date.

```powershell
.\.venv\Scripts\python.exe material_parser.py estimate --summary examples/summary.example.json --style american --floor 18 --walls 45 --ceiling 18
```

Expected total: `177300` KZT. All surface areas are in square metres. The supported
styles are `american` (laminate, wallpaper, ceiling paint) and `contemporary`
(porcelain floor tile and paint on walls and ceiling).

## Collect real prices

```powershell
.\.venv\Scripts\python.exe material_parser.py collect --out data
.\.venv\Scripts\python.exe material_parser.py estimate --summary data/summary.json --style american --floor 18 --walls 45 --ceiling 18
```

Collection contacts external stores, respects robots rules and request delays,
and may fail when sites are unavailable or their catalog markup changes. It
must run separately from user estimate requests. Generated data are ignored by
Git and should use persistent storage when the service is deployed.

Every attempt is archived under `data/runs/<run_id>/`. A successful collection
must contain all four categories with at least three shops per category, finite
positive prices and a valid min/median/max order. Both summary variants are
validated. Only then is `data/current.json` atomically replaced. Rejected attempts
and failures before pointer replacement leave the previous working snapshot selected.

Use `price_storage.resolve_data_dir("data")` to read the selected snapshot once
per operation. Read its summary, raw records and metadata from that directory.
`run_meta.json` contains timestamps, settings, validation results and fetch
errors. `rejected.csv` contains rejected products and reasons. Flat data
directories from older versions remain readable; their files are not overwritten
when a new snapshot is published. Do not read old root files directly when a
`current.json` pointer exists.

## Calling the Python module

```python
import json
from material_parser import EstimateError, estimate
from price_storage import resolve_data_dir

snapshot = resolve_data_dir("data")
summary = json.loads((snapshot / "summary.json").read_text(encoding="utf-8"))
try:
    result = estimate("american", {"floor": 18, "walls": 45, "ceiling": 18}, summary)
except EstimateError as error:
    payload = error.to_dict()
```

The three area fields must be explicit finite, non-negative numbers. Zero skips
a surface; at least one area must be positive. Unknown styles, missing fields,
booleans, strings and invalid numeric values are rejected. Prices are required
only for positive-area surfaces. A failed estimate does not return a partial sum.

`InvalidEstimateInput` uses the error code `invalid_input`; `PricesUnavailable`
uses `prices_unavailable`. Both expose `to_dict()` for the future API adapter.
The CLI writes estimate errors as JSON to stderr and exits with code 1. A failed
collection also exits with code 1 and reports the archive path. When no usable
prices exist, estimation reports that prices are unavailable.

## Scope and next integration step

This is a deterministic material-price baseline. Labour, delivery, auxiliary
materials, package purchase rounding and ML corrections are not included. The
low/high values are price scenarios, not statistical confidence intervals.

The source repository's paper reports, cached HTML, certificates, local Python
environment and historical price archives are not part of this migration.
Tests use synthetic fixtures and mocked collection; no network is required.
Research scripts `paper_analysis.py` and `checker.py` remain in the original
repository. The deferred `platform-estimates` and `analyze-h2` commands are not
part of this first step.

The next step is an internal Python HTTP adapter called by the Java backend.
The backend will own project permissions and estimate persistence. The adapter
will need currency, price-data timestamps and input/data version references in
addition to the existing result. No HTTP server or Java integration is provided
by this migration.
