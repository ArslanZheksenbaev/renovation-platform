#!/usr/bin/env python3
"""
Multi-source material price parser + style-based material estimate.

Usage:
  python material_parser.py selftest
  python material_parser.py collect  --out data
  python material_parser.py estimate --summary data/summary.json \
         --style american --floor 18 --walls 45 --ceiling 18
  python material_parser.py sample   --n 30 --seed 42 --data data
  python material_parser.py match    --data data
  python material_parser.py analyze-verification --data data

Pipeline: catalog page per site and material category -> product cards
(title, price, price unit, card properties) -> relevance filter -> unit / size
parsing -> price per m2 -> per-site minimum of products -> drop outliers ->
median per site -> median across sites.
Every observation (accepted and rejected) is saved with a run id and timestamp
so the study is reproducible.

Storage: collect archives attempts in OUT/runs/<run_id> and atomically updates
OUT/current.json only for complete, validated data. Existing flat files are left
untouched. estimate/sample/match and the reporting tools follow current.json;
without a pointer they read the legacy flat files. Rejected collections exit 1.

Aggregation methodology (outliers, median of site medians, waste factors,
paint coverage, estimate formula) is described in the paper and MUST NOT be
changed here; only extraction, filtering and unit handling are tuned.
"""
import argparse
import csv
import json
import math
import platform
import random
import re
import statistics
import sys
import time
import urllib.robotparser
import uuid
from collections import Counter, defaultdict
from collections.abc import Mapping
from dataclasses import dataclass, asdict, field, fields
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urljoin, urlparse

import requests
from bs4 import BeautifulSoup
from price_storage import atomic_write_json, publish_snapshot, resolve_data_dir, resolve_summary_path

PARSER_VERSION = "0.2.1"


# ===========================================================================
# 0. CONFIG - every tunable parameter lives here and is written to run_meta.json
# ===========================================================================
@dataclass(frozen=True)
class Config:
    # --- politeness -------------------------------------------------------
    user_agent: str = ("RenovationResearchBot/0.2 (student research project; "
                       "contact: addrvcx0@gmail.com)")
    delay_seconds: float = 2.0          # min pause between requests; robots Crawl-delay wins if larger
    request_timeout_s: int = 30
    max_items_per_page: int = 30
    # --- outliers (paper, do not change) ----------------------------------
    outlier_low: float = 0.4            # keep values within [0.4; 2.5] x site median
    outlier_high: float = 2.5
    outlier_min_group: int = 3          # filter only applied when group has >= 3 values
    # --- minimum data -----------------------------------------------------
    min_products_per_site: int = 3      # site enters a category only with >= 3 usable products
    min_sites_per_category: int = 3     # fewer sites -> warning
    # --- paint (paper, do not change) -------------------------------------
    paint_coverage_m2_per_l: float = 8.0   # per coat
    paint_coats: int = 2
    paint_density_kg_per_l: float = 1.4    # kg -> l, ONLY for summary_sensitivity.json
    # --- plausibility of sizes --------------------------------------------
    pack_area_min_m2: float = 0.2       # laminate / tile pack; outside -> 'implausible pack area'
    pack_area_max_m2: float = 10.0      # (pallet areas like 90,18 m2 are rejected)
    roll_area_min_m2: float = 1.0       # wallpaper roll = length x width
    roll_area_max_m2: float = 40.0
    area_conflict_tolerance: float = 0.02  # title vs card property disagreement worth a note
    # porcelain priced per tile (megastroy only, approved 13.11.2026): area from title size
    tile_cm_max_side: float = 200.0     # larger side <= 200 -> centimetres, else millimetres
    tile_area_min_m2: float = 0.04      # 20x20 cm
    tile_area_max_m2: float = 3.0       # 120x240 cm = 2.88 m2
    # --- waste / reserve factors (paper, do not change) --------------------
    waste: dict = field(default_factory=lambda: {
        "porcelain_tile": 1.10, "laminate": 1.08, "wallpaper": 1.15, "paint": 1.05})


CFG = Config()

# Backwards-compatible module-level names
USER_AGENT = CFG.user_agent
DELAY_SECONDS = CFG.delay_seconds
MAX_ITEMS_PER_PAGE = CFG.max_items_per_page
WASTE = CFG.waste
OUTLIER_LOW, OUTLIER_HIGH = CFG.outlier_low, CFG.outlier_high

# ---------------------------------------------------------------------------
# 1. Catalog: style -> surface -> material category (paper, do not change)
# ---------------------------------------------------------------------------
CATALOG = {
    "contemporary": {"floor": "porcelain_tile", "walls": "paint", "ceiling": "paint"},
    "american": {"floor": "laminate", "walls": "wallpaper", "ceiling": "paint"},
}

# kind: how a product price is converted to KZT per m2
#   area  - laminate / tile: price per m2, or price per pack / pack area
#   roll  - wallpaper: price per roll / (length x width)
#   paint - price per can / (litres x coverage / coats)
CATEGORIES = {
    "porcelain_tile": {"query": "керамогранит", "kind": "area"},
    "laminate": {"query": "ламинат", "kind": "area"},
    "wallpaper": {"query": "обои флизелиновые", "kind": "roll"},
    "paint": {"query": "краска интерьерная", "kind": "paint",
              "coverage_m2_per_l": CFG.paint_coverage_m2_per_l, "coats": CFG.paint_coats},
}

# ---------------------------------------------------------------------------
# 2. Relevance filter (case-insensitive, "ё" == "е", substring match on title)
#    A title is relevant if it contains >= 1 include keyword and no exclude one.
#    Keywords marked "# added" are additions to the starting list in the brief.
# ---------------------------------------------------------------------------
RELEVANCE = {
    "laminate": {
        "include": ["ламинат"],
        "exclude": ["подложк", "плинтус", "порог", "стеклохолст", "сетк",
                    "клей", "мелок"],                            # added: glue, repair wax crayon
    },
    "porcelain_tile": {
        "include": ["керамогранит"],
        "exclude": ["ступен", "плинтус", "бордюр", "затирк", "клей", "стеклохолст",
                    "керамическая плитка"],
    },
    "wallpaper": {
        "include": ["обои"],
        "exclude": ["пленк", "самоклея", "клей", "сетк", "фасад",
                    "фотообо", "жидк"],                          # added: photo / liquid wallpaper
    },
    "paint": {  # standard interior paint for walls and ceilings; "база" is NOT excluded
        "include": ["краск", "водоэмульс"],
        "exclude": ["фасад", "кровл", "цокол", "резинов", "декоратив", "штукатур", "паста",
                    "эмаль", "ма-15", "грунт", "растворит", "затирк", "шпатл", "гель",
                    "огнебио", "лак",
                    "колер", "аэрозол", "радиатор", "для пола", "по металл",  # added
                    "синтетич", "алкид"],                       # added with kz-tnp: alkyd gloss
    },
}

# ---------------------------------------------------------------------------
# 3. Sites
#    price_units: what the price means when the card itself shows no unit.
#    piece_means: how a "/шт" price is interpreted per category (default: piece -> reject,
#                 paint can -> pack).
#    Findings of the manual card check (13.11.2026) are written next to every site.
# ---------------------------------------------------------------------------
SITES = [
    # ── 1. Akvilon.kz (Pavlodar / Ekibastuz) ──────────────────────────────
    # Checked cards: laminate Castello Classic Тоскана, Quick-Step Impressive, керамогранит
    # СТ-302, краска BINDO 7 9,0л.
    # * The unit is printed next to every price: "₸ /м2" (laminate, tile), "₸ /шт" (paint can,
    #   steps, self-adhesive film), "₸ /рул" (wallpaper), "₸ /лист".
    # * Two prices: ".base-price" = "на сайте" (online), ".regular-price" = "Цена в магазине"
    #   (in-store, higher). With a discount: ".discount-price" (old, crossed out) + ".new-price".
    #   We store the online price as price_kzt and the in-store price as price_instore_kzt.
    # * /c/oboi/ mixes self-adhesive film with real wallpaper (vinyl on fleece etc.); the
    #   relevance filter removes the film.
    {
        "name": "akvilon",
        "catalog_urls": {
            "laminate": ["https://akvilon.kz/c/laminat/"],
            "porcelain_tile": ["https://akvilon.kz/c/keramogranit/"],
            "wallpaper": ["https://akvilon.kz/c/oboi/"],
            "paint": ["https://akvilon.kz/c/kraski-interernye/"],
        },
        "item": ".card-fill-component",
        "title": "a.title",
        "price": ".new-price, .base-price",
        "price_instore": ".regular-price",
        "link": "a.title, a.link",
        "props": None,
        "price_units": {},
        "piece_means": {},
    },

    # ── 2. 12 Месяцев (12.kz), default city Almaty (price code ALM) ───────
    # Checked cards: ЭГГЕР EHL051 (1,9948квм), TARKETT 1032 Ясень серый (90,18квм),
    # керамогранит 66D08, обои VS Stark 587301 and EURO DECOR 7389-02, Dulux Easy 9л.
    # * Unit is printed next to the price: "теңге /упак" (laminate, tile), "теңге/ рул" or
    #   "теңге /шт" (wallpaper), "теңге /шт" (paint can).
    # * Laminate / tile prices are PER PACK. Pack area is a card property
    #   ("Площадь в упаковке" / "Количество в упаковке, кв. м"). For TARKETT 1032 the title says
    #   90,18 m2 (pallet = 60 x 1.503) while the property says 1.503 -> property wins.
    # * ЭГГЕР EHL051: 2 972 теңге /упак, property 1.9948 m2 -> 1 490 ₸/m2. The price really is
    #   per pack; the card shows a promo ("Акция действует в городах: Усть-Каменогорск").
    #   The value is real but low; it is kept and handled by the outlier rule.
    # * Wallpaper "(1упак-6рул)": price is PER ROLL. Evidence: "10 300 теңге/ рул" and stock
    #   "В наличии: 11 рул"; items shown with "/шт" have stock in "шт", the same title pattern
    #   and the same price level (9 736 ₸), so "шт" = one roll here.
    # * Cards say: "Цена действительна только для интернет-магазина и может отличаться от цен
    #   в розничных магазинах" - relevant for H1a.
    {
        "name": "12kz",
        "catalog_urls": {
            "laminate": ["https://12.kz/catalog/pokrytiya-dlya-pola/napolnye-pokrytiya/laminat/"],
            "porcelain_tile": ["https://12.kz/catalog/kafel/plitka/keramogranit/"],
            "wallpaper": ["https://12.kz/catalog/oboi/rulonnye-oboi/"
                          "oboi-vinilovye-na-flizelinovoy-osnove/"],
            "paint": ["https://12.kz/catalog/laki-kraski-kley/kraski/kraski-dlya-vnutrennikh-rabot/"],
        },
        "item": ".catalog-block__item",
        "title": ".catalog-block__info-title a",
        # current price: promo cards use span.price__new-val (the old price is a <del>),
        # regular cards use .siter-from-price with a "/шт" | "/упак" measure span
        "price": "span.price__new-val, .siter-from-price",
        "price_instore": None,
        "link": ".catalog-block__info-title a",
        "props": {"item": ".properties__item", "name": ".properties__title",
                  "value": ".properties__value"},
        "price_units": {},
        "piece_means": {"wallpaper": "roll"},
    },

    # ── 3. СтройДекор (stroydecor.kz, Karaganda / Astana) ─────────────────
    # The catalog card shows the price WITHOUT a unit. Checked product cards:
    # * Laminate Laminely Кубань 833: "10 318 ₸ Стоимость упаковки, 4 835 ₸ Стоимость
    #   квадратного метра, 2.134 м2" - the catalog price (4 835) is PER M2.
    # * Wallpaper Гомель Каньон 323056-62: "1 380 ₸ рул." - PER ROLL; roll size is the card
    #   property "Размер 0,53*10,05м".
    # * Paint NORMA Stronga 7 кг: "4 870 ₸ шт" - per can. All paints in this section are in kg.
    {
        "name": "stroydecor",
        "catalog_urls": {
            "laminate": ["https://stroydecor.kz/catalog/osnovnoy_katalog/laminat/"],
            "wallpaper": ["https://stroydecor.kz/catalog/osnovnoy_katalog/oboi/"],
            "paint": ["https://stroydecor.kz/catalog/soputstvuyushchie_tovary/kraski/"],
        },
        "item": ".product-item",
        "title": ".product-item-title a",
        "price": ".product-item-price-current",
        "price_instore": None,
        "link": ".product-item-title a",
        "props": {"dl": "dl.product-item-properties"},
        "price_units": {"laminate": "m2", "wallpaper": "roll", "paint": "pack"},
        "piece_means": {},
    },

    # ── 4. ORGSTROY.kz (Satu.kz shop, Astana) ─────────────────────────────
    # Why the old search was wrong: on this Satu shop "product_list?search_text=..." does not
    # filter at all - it returns the shop's generic product list (linoleum, стеклохолст,
    # plinth, diamond disc, solvent...) whatever the query is. Fixed by using catalog groups.
    # * There is no wallpaper group -> no wallpaper from this shop.
    # * "ЛАМИНАТ, КЕРАМОГРАНИТ И ПЛИТКИ" group: some prices are "₸/кв.м" (per m2); most
    #   керамогранит prices are a bare "₸" and the product cards (МА-12503, L60303) give no unit
    #   either -> price unit unknown -> rejected. Only 1 laminate is listed.
    # * Paint group: bare "₸" per bucket; nearly all buckets are in kg.
    # * JSON-LD exists but has no unit, so CSS is used.
    {
        "name": "orgstroy",
        "catalog_urls": {
            "laminate": ["https://orgstroy.kz/g9382038-laminat-keramogranit-plitki"],
            "porcelain_tile": ["https://orgstroy.kz/g9382038-laminat-keramogranit-plitki"],
            "paint": ["https://orgstroy.kz/g8419265-kraski-emali"],
        },
        "item": "[data-qaid='product-block']",
        "title": ".b-product-gallery__title",
        "price": ".b-product-gallery__current-price",
        "price_instore": None,
        "link": ".b-product-gallery__title",
        "props": None,
        "price_units": {"paint": "pack"},
        "piece_means": {},
    },

    # ── 5. MegaStroy (megastroy.kz, Astana) - added 13.11.2026 after user approval ──
    # robots.txt: catalog allowed, "Crawl-delay: 20" (honoured by fetch), "?PAGEN" disallowed
    # -> first catalog page only (20 cards).
    # Checked cards: laminate VILLE 63265 ("16 742 тенге /уп", property "Площадь в упаковке,
    # м. кв. — 1.179", same as the title "14шт=1,179м2"); керамогранит CRISTIANO GREY
    # ("7 913 тенге /шт", 2 tiles = 1.44 m2 per pack -> the price is PER TILE).
    # * Porcelain "/шт" = one tile. Converted to KZT/m2 with the tile size from the title
    #   (user decision 13.11.2026, see parse_tile_area). Checked: CRISTIANO 60X120 -> card
    #   "Количество м. кв. в упаковке 1.44, шт 2" = 0.72 m2/tile = 60x120 cm; RUMIX "60х120 мм" ->
    #   card "Формат — 60 x120" (cm, the title's "мм" is wrong); HAPPY "100x100" -> card
    #   "Формат — 100х100", 2 per pack (100x100 cm).
    # * Unit printed next to every price: "/уп", "/шт", "/рул", "/Бан" (paint can).
    # * Promo cards show "Розничная Астана" (crossed out, .strike_block) and "Акционная Астана";
    #   the current promo price is used, the regular one goes to notes.
    # * Prices are for Astana; many cards say "Требуется уточнение о наличии".
    {
        "name": "megastroy",
        "catalog_urls": {
            "laminate": ["https://megastroy.kz/catalog/napolnye_pokrytiya/laminat/"],
            "porcelain_tile": ["https://megastroy.kz/catalog/keramogranit_i_komplektuyushchie/keramogranit/"],
            "wallpaper": ["https://megastroy.kz/catalog/oboi_dekor_sten_i_potolka/dekorativnye_oboi/"],
            "paint": ["https://megastroy.kz/catalog/lakokrasochnaya_produktsiya/vodnodispersionnye_kraski/"],
        },
        "item": ".catalog_item.item_wrap",
        "title": ".item-title a",
        "price": ".price_matrix_wrapper:not(.strike_block) .price",
        "price_regular": ".price_matrix_wrapper.strike_block .price",
        "price_instore": None,
        "link": ".item-title a",
        "props": None,
        "price_units": {},
        "piece_means": {},
        "piece_area_from_title": ["porcelain_tile"],
    },

    # ── 6. ТНП (kz-tnp.kz; addresses пр. Сатпаева 39 / ул. Казахстан 159/3) - added 13.11.2026 ──
    # robots.txt allows everything.
    # Checked cards: laminate Caspian Дуб Редмонд ("1 900 ₸ /м2", title "(8шт*0,264=2,109м2)"),
    # "керамическая плита Арт B60325 600*600 (1уп-1,8м2//1п-54м2)" ("3 690 ₸ /м2").
    # * Unit printed next to the price: "/м2" (laminate, tile), "/рул" (wallpaper), "/шт" (paint).
    # * Porcelain section titles say "керамическая плита", not "керамогранит" -> rejected by the
    #   title filter (no include keyword); not overridden.
    # * Wallpaper section is shared with self-adhesive film; the filter removes film.
    # * Cards: "Цена действительна только для интернет-магазина и может отличаться от цен в
    #   розничных магазинах".
    {
        "name": "kz-tnp",
        "catalog_urls": {
            "laminate": ["https://kz-tnp.kz/catalog/napolnye_pokrytiya/laminat/"],
            "porcelain_tile": ["https://kz-tnp.kz/catalog/kafelnaya_plitka_keramogranit/keramogranit/"],
            "wallpaper": ["https://kz-tnp.kz/catalog/oboi_plyenka_samokleyashchayasya/"],
            "paint": ["https://kz-tnp.kz/catalog/kraski_peny_klei_germetiki_mastiki/kraski/"],
        },
        "item": ".catalog_item.item_wrap",
        "title": ".item-title a",
        "price": ".price_matrix_wrapper:not(.strike_block) .price",
        "price_regular": ".price_matrix_wrapper.strike_block .price",
        "price_instore": None,
        "link": ".item-title a",
        "props": None,
        "price_units": {},
        "piece_means": {},
    },
]

# Brands looked up in titles when the card has no "Бренд" property (for cross-shop matching).
KNOWN_BRANDS = {
    "tarkett": "Tarkett", "kronospan": "Kronospan", "эггер": "Egger", "egger": "Egger",
    "kastamonu": "Kastamonu", "floorpan": "Kastamonu", "swiss krono": "Swiss Krono",
    "quick-step": "Quick-Step", "ultradecor": "Krono Original", "krono original": "Krono Original",
    "kronostar": "Kronostar", "kronopol": "Kronopol", "classen": "Classen", "laminely": "Laminely",
    "aberhof": "Aberhof", "juteks": "Juteks", "dulux": "Dulux", "alina paint": "Alina Paint",
    "радуга": "Радуга", "arcobaleno": "Радуга", "marshall": "Marshall", "tikkurila": "Tikkurila",
    "caparol": "Caparol", "bergauf": "Bergauf", "remalux": "Remalux", "kerama marazzi": "Kerama Marazzi",
    "кerama мarazzi": "Kerama Marazzi", "steppe ceramics": "Steppe Ceramics",
    "пиастрелла": "Пиастрелла", "mk-ceramics": "MK-Ceramics", "sinomart": "Sinomart",
    "erismann": "Erismann", "euro decor": "Euro Decor", "wallsecret": "WallSecret",
    "аспект": "Аспект", "vs stark": "VS Stark", "гомель": "Гомельобои", "саратовские обои": "Саратовские обои",
    "артекс": "Артекс", "norma": "Alina Paint", "optima": "Alina Paint",
}


@dataclass
class Product:
    # first seven columns = the original raw_prices.csv format
    site: str
    category: str
    title: str
    price_kzt: float
    url: str = ""
    price_per_m2: float = 0.0
    collected_at: str = ""
    # added columns
    run_id: str = ""
    record_id: str = ""
    unit_label: str = ""          # paint: litre | kilogram | none ; other categories: ""
    price_unit: str = ""          # m2 | pack | roll | piece | unknown
    pack_area_m2: float = None    # pack area (laminate/tile) or roll area (wallpaper)
    volume_l: float = None        # paint: litres used in the conversion
    mass_kg: float = None         # paint: kilograms if sold by weight
    brand: str = ""
    article: str = ""
    price_instore_kzt: float = None
    notes: str = ""
    reject_reason: str = ""


# ===========================================================================
# 4. Fetching (robots.txt + delay)
# ===========================================================================
_robots = {}
_last_request = {}


def _robots_for(base):
    """robots.txt per host. 4xx = no robots.txt -> allowed (standard behaviour).
    Network error / 5xx -> we do NOT crawl that host (conservative)."""
    if base not in _robots:
        rp = urllib.robotparser.RobotFileParser()
        try:
            r = requests.get(base + "/robots.txt", headers={"User-Agent": CFG.user_agent},
                             timeout=CFG.request_timeout_s)
            if r.status_code == 200:
                rp.parse(r.content.decode("utf-8", errors="ignore").splitlines())
            elif 400 <= r.status_code < 500:
                rp.parse([])
            else:
                rp = None
        except requests.RequestException as e:
            print(f"[robots] {base}: {e}", file=sys.stderr)
            rp = None
        _robots[base] = rp
    return _robots[base]


def allowed_by_robots(url):
    p = urlparse(url)
    rp = _robots_for(f"{p.scheme}://{p.netloc}")
    return bool(rp and rp.can_fetch(CFG.user_agent, url))


def _delay_for(url):
    p = urlparse(url)
    rp = _robots.get(f"{p.scheme}://{p.netloc}")
    crawl = rp.crawl_delay(CFG.user_agent) if rp else None
    return max(CFG.delay_seconds, float(crawl or 0))


def fetch(url):
    if not allowed_by_robots(url):
        print(f"[skip] robots.txt disallows or is unreachable: {url}", file=sys.stderr)
        return None
    host = urlparse(url).netloc
    wait = _delay_for(url) - (time.monotonic() - _last_request.get(host, -1e9))
    time.sleep(max(wait, CFG.delay_seconds if host not in _last_request else 0))
    resp = requests.get(url, headers={"User-Agent": CFG.user_agent}, timeout=CFG.request_timeout_s)
    _last_request[host] = time.monotonic()
    resp.raise_for_status()
    return resp.text


# ===========================================================================
# 5. Text helpers and parsers
# ===========================================================================
NUM = r"(\d+(?:[.,]\d+)?)"


def _f(s):
    return float(s.replace(",", "."))


def norm_text(s):
    """lower-case, ё -> е, non-breaking spaces -> spaces, collapsed whitespace."""
    s = (s or "").replace(" ", " ").replace(" ", " ").lower().replace("ё", "е")
    return re.sub(r"\s+", " ", s).strip()


def parse_price(text):
    """'12 990 ₸' -> 12990.0 ; '1 250,50' -> 1250.5"""
    m = re.search(r"\d[\d\s  ]*(?:[.,]\d+)?", text or "")
    if not m:
        return None
    s = re.sub(r"[\s  ]", "", m.group(0)).replace(",", ".")
    try:
        return float(s)
    except ValueError:
        return None


def check_relevance(title, category, props=None):
    """-> (is_relevant, explanation). Exclude keywords are checked in the title only.
    Include keywords are checked in the title; if absent there, in the card properties
    (e.g. stroydecor 'Брянские Мокко-8 С1БР' has 'Тип обоев: Бумажные водостойкие')."""
    t = norm_text(title)
    rules = RELEVANCE[category]
    for kw in rules["exclude"]:
        if norm_text(kw) in t:
            return False, f"exclude keyword '{kw}'"
    if any(norm_text(kw) in t for kw in rules["include"]):
        return True, ""
    pt = norm_text(" ".join(f"{k} {v}" for k, v in (props or {}).items()))
    if pt and any(norm_text(kw) in pt for kw in rules["include"]):
        return True, "include keyword found in card properties"
    return False, "no include keyword"


_PRICE_UNIT_PATTERNS = [
    ("m2", r"(?:м2|м²|кв\.?\s*м|м\.?\s*кв)"),
    ("pack", r"(?:упак|уп\b|уп\.)"),
    ("roll", r"рул"),
    ("piece", r"(?:шт|лист|бан)"),  # "/Бан" = банка (megastroy paint)
]


def detect_price_unit(price_text):
    """Unit written next to a price ('3 930 ₸ /м2', '5 982 теңге /упак', '1 380 ₸ рул.').
    Returns m2 | pack | roll | piece | None (no unit on the page)."""
    t = norm_text(price_text)
    for unit, pat in _PRICE_UNIT_PATTERNS:
        if re.search(r"(?:/|₸|теңге|тенге|тг\.?)\s*/?\s*" + pat, t):
            return unit
    return None


_AREA_RE = re.compile(NUM + r"\s*(?:м\.?\s*кв\.?|кв\.?\s*м\.?|квм|м2|м²)(?![а-яa-z0-9])")


def parse_pack_area(text):
    """Pack area from a title: '(2,2205 м.кв.)', '(1уп-1,44м.кв)', '(1,9948квм)',
    '(11шт=2,444м2)', '2,4 м²', '1,503 кв.м', '2 кв. м'. Only numbers directly followed by an
    area unit are used. If there are several, the FIRST one wins: kz-tnp writes the pack first
    and the pallet second, '(1уп-1,8м2//1п-54м2)'."""
    hits = _AREA_RE.findall(norm_text(text))
    return _f(hits[0]) if hits else None


_ROLL_RE = re.compile(NUM + r"\s*(?:м\s*)?[xх×*]\s*" + NUM +
                      r"(?![\d.,])(?!\s*(?:мм|см|[xх×*]))")


def parse_roll_area(text):
    """Roll area = width x length from '1,06*10,05м', '0,53х10,05', '(10,05*1,06м)'."""
    m = _ROLL_RE.search(norm_text(text))
    return round(_f(m.group(1)) * _f(m.group(2)), 4) if m else None


_TILE_RE = re.compile(r"(?<![\d.,xх×*])" + NUM + r"\s*[xх×*]\s*" + NUM +
                      r"(?![\d.,])(?!\s*[xх×*])\s*(мм|mm|см|cm)?")


def parse_tile_area(text, cfg=None):
    """One tile's area in m2 from '60X120', '600 X 1200', '300x1200', '100x100'.
    -> (area_m2 or None, note). The unit is inferred from the numbers, NOT from the written
    unit: larger side <= tile_cm_max_side -> cm, otherwise mm. Megastroy writes
    'RUMIX ... 60х120 мм' while its card says 'Формат — 60 x120' (cm); a written unit that
    contradicts the inferred one is reported in the note."""
    cfg = cfg or CFG
    m = _TILE_RE.search(norm_text(text))
    if not m:
        return None, ""
    a, b, written = _f(m.group(1)), _f(m.group(2)), m.group(3)
    unit = "cm" if max(a, b) <= cfg.tile_cm_max_side else "mm"
    area = a * b / (1e4 if unit == "cm" else 1e6)
    note = f"tile {a:g}x{b:g} {unit} = {area:.4g} m2 from title"
    if written and {"мм": "mm", "mm": "mm", "см": "cm", "cm": "cm"}[written] != unit:
        note += f" (title says '{written}', read as {unit})"
    return round(area, 6), note


_PAINT_RE = re.compile(r"(?<![\d.,])([+-]?\d+(?:[.,]\d+)?)"
                       r"\s*(литр(?:а|ов)?|мл|л|кг)\.?(?![а-яa-z])")


def parse_paint_amount(text):
    """-> (unit_label, amount): ('litre', litres) | ('kilogram', kg) | ('none', None).
    Litres win if both are written in the title."""
    found = {}
    for num, unit in _PAINT_RE.findall(norm_text(text)):
        if unit == "кг":
            found.setdefault("kilogram", _f(num))
        elif unit == "мл":
            found.setdefault("litre", _f(num) / 1000)
        else:
            found.setdefault("litre", _f(num))
    for label in ("litre", "kilogram"):
        if label in found:
            return label, found[label]
    return "none", None


def find_brand(title, props):
    for k, v in (props or {}).items():
        if norm_text(k) in ("бренд", "производитель", "торговая марка") and v:
            return v.strip()
    t = norm_text(title)
    for key, brand in KNOWN_BRANDS.items():
        if norm_text(key) in t:
            return brand
    return ""


_ARTICLE_RE = re.compile(r"(?:артикул|арт\.?)\s*:?\s*([0-9a-zа-я][\w\-./]*)", re.I)


def find_article(card_text, props):
    for k, v in (props or {}).items():
        if norm_text(k) in ("артикул", "арт", "код товара"):
            return v.strip()
    m = _ARTICLE_RE.search(card_text or "")
    return m.group(1).rstrip(".,") if m else ""


# ===========================================================================
# 6. Extraction from catalog pages
# ===========================================================================
@dataclass
class RawItem:
    title: str
    price: float
    price_text: str
    url: str
    props: dict
    card_text: str
    price_instore: float = None
    price_regular: float = None   # crossed-out non-promo price, if the card shows one


def _card_props(card, cfg):
    props = {}
    if not cfg:
        return props
    if "dl" in cfg:
        dl = card.select_one(cfg["dl"])
        if dl:
            for dt in dl.find_all("dt"):
                dd = dt.find_next_sibling("dd")
                props[dt.get_text(" ", strip=True)] = dd.get_text(" ", strip=True) if dd else ""
    else:
        for it in card.select(cfg["item"]):
            n, v = it.select_one(cfg["name"]), it.select_one(cfg["value"])
            if n and v:
                props[n.get_text(" ", strip=True)] = v.get_text(" ", strip=True)
    return props


def extract_css(soup, site_cfg, page_url=""):
    items = []
    for card in soup.select(site_cfg["item"])[:CFG.max_items_per_page]:
        t = card.select_one(site_cfg["title"])
        p = card.select_one(site_cfg["price"])
        if not t or not p:
            continue
        price_text = p.get_text(" ", strip=True)
        price = parse_price(price_text)
        if not price:
            continue
        # 12.kz duplicates the visible name (ru/kz spans); the title attribute holds it once
        title = (t.get("title") or "").strip() or t.get_text(" ", strip=True)
        a = card.select_one(site_cfg["link"]) or card.select_one("a[href]")
        instore = None
        if site_cfg.get("price_instore"):
            el = card.select_one(site_cfg["price_instore"])
            instore = parse_price(el.get_text(" ", strip=True)) if el else None
        regular = None
        if site_cfg.get("price_regular"):
            el = card.select_one(site_cfg["price_regular"])
            regular = parse_price(el.get_text(" ", strip=True)) if el else None
        items.append(RawItem(
            title=title, price=price, price_text=price_text,
            url=urljoin(page_url, a.get("href", "")) if a else "",
            props=_card_props(card, site_cfg.get("props")),
            card_text=re.sub(r"\s+", " ", card.get_text(" ", strip=True)),
            price_instore=instore, price_regular=regular))
    return items


def _is_product(node):
    t = node.get("@type")
    return t == "Product" or (isinstance(t, list) and "Product" in t)


def extract_jsonld(soup, page_url=""):
    """Fallback only: JSON-LD offers carry no price unit."""
    items, stack = [], []
    for tag in soup.find_all("script", type="application/ld+json"):
        try:
            stack.append(json.loads(tag.string or ""))
        except json.JSONDecodeError:
            continue
    while stack:
        d = stack.pop()
        if isinstance(d, list):
            stack.extend(d)
        elif isinstance(d, dict):
            for key in ("@graph", "itemListElement", "item"):
                if key in d:
                    stack.append(d[key])
            if _is_product(d):
                offers = d.get("offers")
                if isinstance(offers, list):
                    offers = offers[0] if offers else {}
                if isinstance(offers, dict):
                    price = parse_price(str(offers.get("price") or offers.get("lowPrice") or ""))
                    if price and d.get("name"):
                        url = d.get("url") or offers.get("url") or ""
                        items.append(RawItem(d["name"], price, "", urljoin(page_url, url), {}, d["name"]))
    return items[:CFG.max_items_per_page]


# ===========================================================================
# 7. Normalisation to KZT per m2 (never silently price_per_m2 = price)
# ===========================================================================
REJECT_GROUPS = {
    "irrelevant": "rejected_irrelevant",
    "no size": "rejected_no_size",
    "implausible pack area": "rejected_no_size",
    "implausible roll area": "rejected_no_size",
    "implausible tile area": "rejected_no_size",
    "invalid paint amount": "rejected_no_size",
    "no unit": "rejected_unit",
    "unknown price unit": "rejected_unit",
    "piece price": "rejected_unit",
}


def _prop_lookup(props, pattern):
    for k, v in (props or {}).items():
        if re.search(pattern, norm_text(k)):
            return v
    return None


def _props_pack_area(props):
    v = _prop_lookup(props, r"площадь (в )?упаковк|количество в упаковке, кв")
    return parse_price(v) if v else None


def _props_roll_area(props):
    size = _prop_lookup(props, r"^размер")
    if size:
        a = parse_roll_area(size)
        if a:
            return a
    length, width = _prop_lookup(props, r"^длина"), _prop_lookup(props, r"^ширина")
    if length and width and " м" in f" {norm_text(length)}" and "мм" not in norm_text(length):
        lv, wv = parse_price(length), parse_price(width)
        if lv and wv:
            return round(lv * wv, 4)
    return None


def resolve_price_unit(category, price_text, site_cfg):
    unit = detect_price_unit(price_text) or (site_cfg or {}).get("price_units", {}).get(category)
    if unit is None:
        return "unknown"
    if unit == "piece":
        mapped = (site_cfg or {}).get("piece_means", {}).get(category)
        if mapped:
            return mapped
        if CATEGORIES[category]["kind"] == "paint":
            return "pack"  # a paint "шт" is one can
    return unit


def _note(p, text):
    p.notes = f"{p.notes}; {text}" if p.notes else text


def normalise(p, props=None, card_text="", cfg=CFG, site_cfg=None):
    """Fill price_per_m2 and the unit / size columns of Product p, or set p.reject_reason.
    p.price_unit must already be resolved."""
    ok, why = check_relevance(p.title, p.category, props)
    if not ok:
        p.reject_reason, p.notes = "irrelevant", why
        return p
    p.notes = why
    kind = CATEGORIES[p.category]["kind"]

    if kind == "paint":
        label, amount = parse_paint_amount(p.title)
        if label == "none":
            for pat in (r"^объем", r"^вес"):
                v = _prop_lookup(props, pat)
                if v:
                    label, amount = parse_paint_amount(v if re.search(r"[а-я]", norm_text(v))
                                                       else f"{v} {'л' if pat == r'^объем' else 'кг'}")
                    if label != "none":
                        _note(p, "amount from card property")
                        break
        p.unit_label = label
        if label == "none":
            p.reject_reason = "no unit"
            return p
        if not _finite_number(amount) or amount <= 0:
            p.reject_reason = "invalid paint amount"
            _note(p, f"paint amount must be positive and finite; got {amount!r} ({label})")
            return p
        if p.price_unit != "pack":
            p.reject_reason = "unknown price unit"
            return p
        if label == "litre":
            litres = amount
        else:
            p.mass_kg = amount
            litres = amount / cfg.paint_density_kg_per_l
            p.notes = (p.notes + "; " if p.notes else "") + \
                f"kg->l via density {cfg.paint_density_kg_per_l} (sensitivity summary only)"
        p.volume_l = round(litres, 4)
        covered = litres * cfg.paint_coverage_m2_per_l / cfg.paint_coats
        if not _finite_number(covered) or covered <= 0:
            p.reject_reason = "invalid paint amount"
            _note(p, "paint amount produces non-finite or zero coverage")
            return p
        p.price_per_m2 = round(p.price_kzt / covered, 2)
        return p

    if kind == "area":
        title_area, prop_area = parse_pack_area(p.title), _props_pack_area(props)
        area = prop_area or title_area
        if title_area and prop_area and abs(title_area - prop_area) > cfg.area_conflict_tolerance * prop_area:
            _note(p, f"pack area conflict: title {title_area} vs card property {prop_area}; property used")
        if p.price_unit == "m2":
            if area and cfg.pack_area_min_m2 <= area <= cfg.pack_area_max_m2:
                p.pack_area_m2 = area
            p.price_per_m2 = round(p.price_kzt, 2)
            return p
        if p.price_unit == "pack":
            if not area:
                p.reject_reason = "no size"
                return p
            p.pack_area_m2 = area
            if not cfg.pack_area_min_m2 <= area <= cfg.pack_area_max_m2:
                p.reject_reason = "implausible pack area"
                return p
            p.price_per_m2 = round(p.price_kzt / area, 2)
            return p
        if p.price_unit == "piece" and p.category in (site_cfg or {}).get("piece_area_from_title", ()):
            tile, note = parse_tile_area(p.title, cfg)
            if not tile:
                p.reject_reason = "no size"
                return p
            p.pack_area_m2 = tile
            _note(p, f"price per tile; {note}")
            if not cfg.tile_area_min_m2 <= tile <= cfg.tile_area_max_m2:
                p.reject_reason = "implausible tile area"
                return p
            p.price_per_m2 = round(p.price_kzt / tile, 2)
            return p
        p.reject_reason = "piece price" if p.price_unit == "piece" else "unknown price unit"
        return p

    if kind == "roll":
        area = parse_roll_area(p.title) or _props_roll_area(props)
        p.pack_area_m2 = area
        if p.price_unit == "m2":
            p.price_per_m2 = round(p.price_kzt, 2)
            return p
        if p.price_unit == "roll":
            if not area:
                p.reject_reason = "no size"
                return p
            if not cfg.roll_area_min_m2 <= area <= cfg.roll_area_max_m2:
                p.reject_reason = "implausible roll area"
                return p
            p.price_per_m2 = round(p.price_kzt / area, 2)
            return p
        p.reject_reason = "piece price" if p.price_unit == "piece" else "unknown price unit"
        if p.price_unit == "pack":
            _note(p, "wallpaper priced per pack: rolls per pack unknown")
        return p

    p.reject_reason = "unknown price unit"
    return p


def process_title(category, title, price=1000.0, price_text="", site_cfg=None, props=None):
    """Convenience wrapper used by tests: one title -> normalised Product."""
    p = Product("test", category, title, price)
    p.price_unit = resolve_price_unit(category, price_text, site_cfg)
    return normalise(p, props or {}, site_cfg=site_cfg)


# ===========================================================================
# 8. Aggregation (paper methodology - do not change)
# ===========================================================================
def drop_outliers(values):
    """Median-ratio rule: IQR is unreliable with only 3-10 products per site,
    because a single outlier inflates the interquartile range."""
    if len(values) < CFG.outlier_min_group:
        return list(values)
    med = statistics.median(values)
    return [v for v in values if OUTLIER_LOW * med <= v <= OUTLIER_HIGH * med]


def summarise(products):
    """Per category: median of per-site medians, plus dispersion across sites."""
    out = {}
    for cat in sorted({p.category for p in products}):
        by_site = {}
        for p in products:
            if p.category == cat and p.price_per_m2 > 0:
                by_site.setdefault(p.site, []).append(p.price_per_m2)
        site_medians = {s: statistics.median(drop_outliers(v)) for s, v in by_site.items() if v}
        if not site_medians:
            continue
        vals = list(site_medians.values())
        mean = statistics.mean(vals)
        out[cat] = {
            "median": statistics.median(vals),
            "mean": mean,
            "min": min(vals),
            "max": max(vals),
            "cv_across_sites": (statistics.stdev(vals) / mean) if len(vals) > 1 and mean else 0.0,
            "n_sources": len(vals),
            "n_products": sum(len(v) for v in by_site.values()),
            "n_after_outliers": sum(len(drop_outliers(v)) for v in by_site.values()),
            "per_site_median": site_medians,
        }
    return out


def select_for_summary(products, include_kg_paint, cfg=CFG):
    """Accepted products that enter a summary + log of excluded (site, category) groups.
    Main summary: paint in litres only. Sensitivity: kg paint converted with the density."""
    usable = [p for p in products if not p.reject_reason and p.price_per_m2 > 0 and
              (p.category != "paint" or p.unit_label == "litre" or
               (include_kg_paint and p.unit_label == "kilogram"))]
    groups = defaultdict(list)
    for p in usable:
        groups[(p.site, p.category)].append(p)
    kept, excluded = [], []
    for (site, cat), ps in sorted(groups.items()):
        if len(ps) >= cfg.min_products_per_site:
            kept.extend(ps)
        else:
            excluded.append({"site": site, "category": cat, "n_usable": len(ps),
                             "reason": f"fewer than {cfg.min_products_per_site} usable products"})
    return kept, excluded


def category_warnings(summary, cfg=CFG):
    needed = sorted({cat for style in CATALOG.values() for cat in style.values()})
    return [f"{cat}: missing category" if cat not in summary else
            f"{cat}: only {summary[cat]['n_sources']} site(s) (< {cfg.min_sites_per_category})"
            for cat in needed if cat not in summary or
            summary[cat]["n_sources"] < cfg.min_sites_per_category]


def validate_summary(summary, cfg=CFG):
    """Publication gate; aggregation and the estimation formula remain unchanged."""
    problems = category_warnings(summary, cfg)
    for cat, stats in summary.items():
        for name in ("min", "median", "max", "mean"):
            value = stats.get(name)
            if (isinstance(value, bool) or not isinstance(value, (int, float))
                    or not math.isfinite(value) or value <= 0):
                problems.append(f"{cat}: {name} must be a positive finite number")
        prices = [stats.get(name) for name in ("min", "median", "max")]
        if all(isinstance(v, (int, float)) and math.isfinite(v) for v in prices):
            if not prices[0] <= prices[1] <= prices[2]:
                problems.append(f"{cat}: expected min <= median <= max")
    return problems


# ===========================================================================
# 9. Estimate for a style and manually entered areas (m2) - paper, do not change
# ===========================================================================
class EstimateError(ValueError):
    """A controlled estimate failure, serialisable by a CLI or a future API."""
    code = "estimate_error"

    def __init__(self, message, fields=None):
        super().__init__(message)
        self.fields = dict(fields or {})

    def to_dict(self):
        result = {"error": self.code, "message": str(self)}
        if self.fields:
            result["fields"] = self.fields
        return result


class InvalidEstimateInput(EstimateError):
    code = "invalid_input"


class PricesUnavailable(EstimateError):
    code = "prices_unavailable"


def _finite_number(value):
    # bool is an int subclass; extremely large Python ints can overflow isfinite().
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return False
    try:
        return math.isfinite(value)
    except OverflowError:
        return False


def validate_estimate_input(style, areas):
    """All areas must be explicit; zero opts out of a surface, not of validation."""
    errors = {}
    if not isinstance(style, str) or style not in CATALOG:
        errors["style"] = "Выберите допустимый стиль: " + ", ".join(CATALOG)
    surfaces = ("floor", "walls", "ceiling")
    if not isinstance(areas, Mapping):
        errors["areas"] = "Передайте площади пола, стен и потолка отдельными полями."
    else:
        for surface in surfaces:
            if surface not in areas:
                errors[surface] = "Укажите площадь в м²; используйте 0, если поверхность не требуется."
            elif not _finite_number(areas[surface]):
                errors[surface] = "Площадь должна быть конечным числом в м²."
            elif areas[surface] < 0:
                errors[surface] = "Площадь не может быть отрицательной."
        for key in areas:
            if key not in surfaces:
                errors[str(key)] = "Неизвестное поле площади."
        if not errors and not any(areas[surface] > 0 for surface in surfaces):
            errors["areas"] = "Укажите хотя бы одну площадь больше нуля."
    if errors:
        raise InvalidEstimateInput("Проверьте параметры расчёта.", errors)


def _validate_estimate_prices(style, areas, summary):
    if not isinstance(summary, Mapping):
        raise PricesUnavailable("Данные цен отсутствуют или имеют неверный формат.")
    required = sorted({cat for surface, cat in CATALOG[style].items() if areas[surface] > 0})
    errors = {}
    for cat in required:
        stats = summary.get(cat)
        if not isinstance(stats, Mapping):
            errors[cat] = "Отсутствуют цены на материал."
            continue
        for name in ("min", "median", "max"):
            if not _finite_number(stats.get(name)) or stats[name] <= 0:
                errors[f"{cat}.{name}"] = "Цена должна быть положительным конечным числом."
        if all(_finite_number(stats.get(name)) for name in ("min", "median", "max")):
            if not stats["min"] <= stats["median"] <= stats["max"]:
                errors[cat] = "Нарушен порядок цен: min ≤ median ≤ max."
        sources = stats.get("n_sources")
        if isinstance(sources, bool) or not isinstance(sources, int) or sources < 1:
            errors[f"{cat}.n_sources"] = "Количество источников должно быть положительным целым числом."
    if errors:
        raise PricesUnavailable("Расчёт недоступен: отсутствуют или некорректны необходимые цены.", errors)


def estimate(style, areas, summary):
    """Calculate the complete estimate or raise EstimateError; never return a partial sum.

    areas requires floor/walls/ceiling as finite non-negative numbers, with at least
    one positive value. Prices are needed only for positive-area surfaces. Successful
    results retain the original formula and JSON schema. Errors expose code/fields
    through to_dict() for API integration.
    """
    validate_estimate_input(style, areas)
    _validate_estimate_prices(style, areas, summary)
    lines, total, lo_t, hi_t = [], 0.0, 0.0, 0.0
    for surface, cat in CATALOG[style].items():
        area = areas[surface]
        if area == 0:
            continue
        s = summary[cat]
        k = area * WASTE[cat]
        cost, lo, hi = k * s["median"], k * s["min"], k * s["max"]
        if not all(_finite_number(value) for value in (cost, lo, hi, total + cost, lo_t + lo, hi_t + hi)):
            raise InvalidEstimateInput("Значения площадей и цен слишком велики для расчёта.",
                                       {surface: "Уменьшите площадь или проверьте цены материалов."})
        lines.append({"surface": surface, "category": cat, "area_m2": area,
                      "waste": WASTE[cat], "unit_price_median": round(s["median"]),
                      "cost": round(cost), "low": round(lo), "high": round(hi),
                      "n_sources": s["n_sources"]})
        total, lo_t, hi_t = total + cost, lo_t + lo, hi_t + hi
    return {"style": style, "lines": lines, "total": round(total),
            "low": round(lo_t), "high": round(hi_t)}


def change_size(style_a, style_b, areas):
    """Share of total area whose material category differs between two styles."""
    total = sum(areas.values())
    changed = sum(a for sfc, a in areas.items() if CATALOG[style_a][sfc] != CATALOG[style_b][sfc])
    return changed / total if total else 0.0


# ===========================================================================
# 10. collect
# ===========================================================================
RUN_LOG_FIELDS = ["run_id", "timestamp", "site", "category", "found", "rejected_irrelevant",
                  "rejected_no_size", "rejected_unit", "removed_outliers", "retained",
                  "retained_sensitivity", "note"]


class CollectionRejected(RuntimeError):
    """The attempted run is archived, but must not replace working prices."""


def _write_csv(path, rows, fieldnames, append=False):
    new = not path.exists() or not append
    with open(path, "a" if append else "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fieldnames, extrasaction="ignore")
        if new:
            w.writeheader()
        w.writerows(rows)


def _outliers_removed(products):
    """Number of values drop_outliers removes per (site, category) - same rule as summarise."""
    groups = defaultdict(list)
    for p in products:
        groups[(p.site, p.category)].append(p.price_per_m2)
    return {k: len(v) - len(drop_outliers(v)) for k, v in groups.items()}


def collect(out_dir, sites=None):
    sites = SITES if sites is None else sites
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    started = datetime.now(timezone.utc)
    run_id = started.strftime("%Y%m%dT%H%M%SZ") + "-" + uuid.uuid4().hex[:12]
    now = started.isoformat(timespec="seconds")
    needed = sorted({c for style in CATALOG.values() for c in style.values()})
    products, found_counts, errors, page_cache = [], Counter(), [], {}
    page_errors = {}

    for site in sites:
        for cat in needed:
            for url in site.get("catalog_urls", {}).get(cat, []):
                if url not in page_cache:
                    try:
                        page_cache[url] = fetch(url)
                    except requests.RequestException as e:
                        print(f"[error] {url}: {e}", file=sys.stderr)
                        page_errors[url] = str(e)
                        page_cache[url] = None
                html = page_cache[url]
                if not html:
                    errors.append({"site": site["name"], "category": cat, "url": url,
                                   "error": page_errors.get(url, "fetch skipped or returned an empty page")})
                    continue
                soup = BeautifulSoup(html, "html.parser")
                raw = extract_css(soup, site, url) or extract_jsonld(soup, url)
                found_counts[(site["name"], cat)] += len(raw)
                for r in raw:
                    p = Product(site["name"], cat, r.title, r.price, r.url, collected_at=now,
                                run_id=run_id, price_instore_kzt=r.price_instore)
                    p.record_id = f"{run_id}-{len(products) + 1:04d}"
                    p.price_unit = resolve_price_unit(cat, r.price_text, site)
                    p.brand = find_brand(r.title, r.props)
                    p.article = find_article(r.card_text, r.props)
                    normalise(p, r.props, r.card_text, site_cfg=site)
                    if r.price_regular and r.price_regular != r.price:
                        _note(p, f"promo price; regular price {r.price_regular:g}")
                    products.append(p)

    accepted = [p for p in products if not p.reject_reason]
    rejected = [p for p in products if p.reject_reason]
    main_set, main_excl = select_for_summary(products, include_kg_paint=False)
    sens_set, sens_excl = select_for_summary(products, include_kg_paint=True)
    # (site, category) pairs that were crawled but have no usable product at all
    for excl, chosen in ((main_excl, main_set), (sens_excl, sens_set)):
        have = {(p.site, p.category) for p in chosen} | {(e["site"], e["category"]) for e in excl}
        for site in sites:
            for cat in needed:
                if site.get("catalog_urls", {}).get(cat) and (site["name"], cat) not in have:
                    excl.append({"site": site["name"], "category": cat, "n_usable": 0,
                                 "reason": f"fewer than {CFG.min_products_per_site} usable products"})
    summary, summary_sens = summarise(main_set), summarise(sens_set)
    warnings = category_warnings(summary)
    warnings_sens = category_warnings(summary_sens)

    # --- run log ------------------------------------------------------------
    removed = _outliers_removed(main_set)
    main_counts = Counter((p.site, p.category) for p in main_set)
    sens_counts = Counter((p.site, p.category) for p in sens_set)
    excl_note = {(e["site"], e["category"]): f"excluded from main summary: {e['reason']} "
                 f"({e['n_usable']})" for e in main_excl}
    log_rows = []
    for site in sites:
        for cat in needed:
            if not site.get("catalog_urls", {}).get(cat):
                continue
            key = (site["name"], cat)
            rej = Counter(REJECT_GROUPS.get(p.reject_reason, "rejected_unit") for p in rejected
                          if (p.site, p.category) == key)
            kg = sum(1 for p in accepted if (p.site, p.category) == key and p.unit_label == "kilogram")
            note = "; ".join(x for x in [excl_note.get(key, ""),
                                         f"{kg} kg-paint only in sensitivity" if kg else "",
                                         "fetch error" if any(e["site"] == key[0] and e["category"] == cat
                                                              for e in errors) else ""] if x)
            log_rows.append({
                "run_id": run_id, "timestamp": now, "site": key[0], "category": cat,
                "found": found_counts[key], "rejected_irrelevant": rej["rejected_irrelevant"],
                "rejected_no_size": rej["rejected_no_size"], "rejected_unit": rej["rejected_unit"],
                "removed_outliers": removed.get(key, 0),
                "retained": main_counts[key] - removed.get(key, 0),
                "retained_sensitivity": sens_counts[key] - _outliers_removed(sens_set).get(key, 0),
                "note": note})

    # Archive every attempt first. Only a complete, validated snapshot can be published.
    # Flat files from older versions are kept intact; current.json selects new snapshots.
    validation_errors = ([f"main: {e}" for e in validate_summary(summary)] +
                         [f"sensitivity: {e}" for e in validate_summary(summary_sens)])
    archive = out / "runs" / run_id
    archive.mkdir(parents=True, exist_ok=False)
    prod_fields = [f.name for f in fields(Product)]
    _write_csv(archive / "raw_prices.csv", [asdict(p) for p in accepted],
               [f for f in prod_fields if f != "reject_reason"])
    _write_csv(archive / "rejected.csv", [asdict(p) for p in rejected], prod_fields)
    _write_csv(archive / "run_log.csv", log_rows, RUN_LOG_FIELDS)
    _write_csv(out / "run_log.csv", log_rows, RUN_LOG_FIELDS, append=True)
    # Invalid non-finite aggregates remain diagnostic JSON, never working prices.
    for name, value in (("summary.json", summary), ("summary_sensitivity.json", summary_sens)):
        (archive / name).write_text(json.dumps(value, ensure_ascii=False, indent=2), "utf-8")
    meta = {
        "run_id": run_id, "started_at": now,
        "finished_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "parser_version": PARSER_VERSION, "python": platform.python_version(),
        "config": asdict(CFG), "categories": CATEGORIES, "catalog": CATALOG,
        "relevance": RELEVANCE,
        "sites": [{k: v for k, v in s.items()} for s in sites],
        "n_found": len(products), "n_accepted": len(accepted), "n_rejected": len(rejected),
        "excluded_main": main_excl, "excluded_sensitivity": sens_excl,
        "warnings_main": warnings, "warnings_sensitivity": warnings_sens,
        "fetch_errors": errors,
        "validation_status": "rejected" if validation_errors else "accepted",
        "validation_errors": validation_errors,
    }
    atomic_write_json(archive / "run_meta.json", meta)

    # --- console ------------------------------------------------------------
    print(f"\nrun {run_id}: found={len(products)} accepted={len(accepted)} rejected={len(rejected)}")
    print(f"{'site':11s} {'category':15s} {'found':>5s} {'irrel':>5s} {'size':>5s} {'unit':>5s} "
          f"{'outl':>5s} {'kept':>5s} {'sens':>5s}  note")
    for r in log_rows:
        print(f"{r['site']:11s} {r['category']:15s} {r['found']:5d} {r['rejected_irrelevant']:5d} "
              f"{r['rejected_no_size']:5d} {r['rejected_unit']:5d} {r['removed_outliers']:5d} "
              f"{r['retained']:5d} {r['retained_sensitivity']:5d}  {r['note']}")
    for e in main_excl:
        print(f"[exclude] {e['site']}/{e['category']}: {e['reason']} ({e['n_usable']})")
    for w in warnings:
        print(f"[WARNING] main summary {w}")
    for w in warnings_sens:
        print(f"[WARNING] sensitivity summary {w}")
    if validation_errors:
        for error in validation_errors:
            print(f"[REJECTED] {error}", file=sys.stderr)
        raise CollectionRejected(f"Collection rejected; working prices unchanged. Diagnostics: {archive}")
    publish_snapshot(out, run_id)
    print(f"published -> {archive} (pointer {out / 'current.json'})")
    return products, summary, summary_sens


# ===========================================================================
# 11. Verification support (H1a / H1b)
# ===========================================================================
VERIFICATION_FIELDS = ["record_id", "site", "category", "title", "url", "parsed_price_kzt",
                       "parsed_price_per_m2", "pack_info", "shelf_price_kzt", "verified_date",
                       "promo_online", "promo_shelf", "in_stock", "notes", "manual_price_per_m2"]


def _read_csv(path):
    with open(path, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def _pack_info(r):
    if r.get("category") == "paint":
        mass = f", {r['mass_kg']} kg" if r.get("mass_kg") else ""
        return f"{r.get('volume_l')} l{mass} per can"
    if r.get("pack_area_m2"):
        what = "roll" if r.get("category") == "wallpaper" else "pack"
        return f"price per {r.get('price_unit')}; {what} {r['pack_area_m2']} m2"
    return f"price per {r.get('price_unit')}"


def stratified_sample(rows, n, seed):
    """Equal allocation over (category, site) strata, capped by stratum size; leftovers are
    redistributed to strata that still have records. Deterministic for a given seed."""
    rng = random.Random(seed)
    strata = defaultdict(list)
    for r in rows:
        strata[(r["category"], r["site"])].append(r)
    keys = sorted(strata)
    for k in keys:
        rng.shuffle(strata[k])
    take = {k: 0 for k in keys}
    remaining = min(n, len(rows))
    while remaining > 0:
        open_keys = [k for k in keys if take[k] < len(strata[k])]
        if not open_keys:
            break
        share = max(1, remaining // len(open_keys))
        rng.shuffle(open_keys)
        for k in open_keys:
            add = min(share, len(strata[k]) - take[k], remaining)
            take[k] += add
            remaining -= add
            if remaining == 0:
                break
    return [r for k in keys for r in strata[k][:take[k]]]


def cmd_sample(data_dir, n, seed):
    data = Path(data_dir)
    rows = _read_csv(resolve_data_dir(data) / "raw_prices.csv")
    chosen = stratified_sample(rows, n, seed)
    out_rows = [{"record_id": r["record_id"], "site": r["site"], "category": r["category"],
                 "title": r["title"], "url": r["url"], "parsed_price_kzt": r["price_kzt"],
                 "parsed_price_per_m2": r["price_per_m2"], "pack_info": _pack_info(r)}
                for r in chosen]
    _write_csv(data / "verification_sheet.csv", out_rows, VERIFICATION_FIELDS)
    print(f"{len(out_rows)} records -> {data / 'verification_sheet.csv'}")
    print(Counter((r["category"], r["site"]) for r in out_rows))


_STOP = {"для", "и", "на", "с", "в", "мм", "м", "м2", "кв", "класс", "кл", "белый", "белая"}


def _code_tokens(title):
    """Model / article-like tokens: contain both a digit and a letter, or digits with a dash."""
    toks = re.findall(r"[0-9a-zа-я][0-9a-zа-я\-./]*", norm_text(title))
    measure = re.compile(r"[\d.,x*х×/\-]+(?:мм|см|м2|м²|м|квм|кв|л|кг|шт|кл|mm)?\.?")
    return {t.strip(".-/") for t in toks
            if len(t) >= 4 and re.search(r"\d", t) and (re.search(r"[a-zа-я]", t) or "-" in t)
            and not measure.fullmatch(t)}


def _name_key(title):
    toks = re.findall(r"[0-9a-zа-я]+", norm_text(title))
    return " ".join(sorted({t for t in toks if t not in _STOP and len(t) > 1}))


_GENERIC = {"керамогранит", "ламинат", "обои", "краска", "виниловые", "на", "флизелиновой",
             "основе", "акриловая", "водоэмульсионная", "матовая", "см", "мм", "для", "стен",
             "потолков", "и", "класс", "кл", "м", "л"}


def _tokens(title):
    t = re.sub(r"(\d)\s*[xх×*]\s*(\d)", r"\1x\2", norm_text(title))
    toks = {x.strip(".,-/()") for x in re.findall(r"[0-9a-zа-я][0-9a-zа-я.,\-/]*", t)}
    return {x for x in toks if len(x) > 1 and x not in _GENERIC}


def _fuzzy_groups(rows, used, min_sites, threshold):
    """Same category and brand, Jaccard similarity of title tokens >= threshold, different
    shops -> linked; connected components spanning >= min_sites shops are candidates."""
    parent = {}

    def find(i):
        while parent.setdefault(i, i) != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    idx = [i for i in range(len(rows)) if i not in used and rows[i].get("brand")]
    toks = {i: _tokens(rows[i]["title"]) for i in idx}
    for a_pos, a in enumerate(idx):
        for b in idx[a_pos + 1:]:
            ra, rb = rows[a], rows[b]
            if (ra["site"] == rb["site"] or ra["category"] != rb["category"]
                    or norm_text(ra["brand"]) != norm_text(rb["brand"])):
                continue
            inter = len(toks[a] & toks[b])
            if inter and inter / len(toks[a] | toks[b]) >= threshold:
                parent[find(a)] = find(b)
    comps = defaultdict(list)
    for i in parent:
        comps[find(i)].append(i)
    return [sorted(c) for c in comps.values() if len({rows[i]["site"] for i in c}) >= min_sites]


def find_matches(rows, min_sites=3, fuzzy_threshold=0.5):
    """Products sold by >= min_sites shops. Keys, in order: brand + page article,
    brand + model code from the title, normalised title, then fuzzy (brand + title-token
    Jaccard >= fuzzy_threshold). Every group must be confirmed by a human."""
    groups = []
    used = set()
    keyers = [
        ("brand+article", lambda r: [(norm_text(r["brand"]), norm_text(r["article"]))]
         if r.get("brand") and r.get("article") else []),
        ("brand+code", lambda r: [(norm_text(r["brand"]), c) for c in _code_tokens(r["title"])]
         if r.get("brand") else []),
        ("name", lambda r: [_name_key(r["title"])]),
    ]
    for match_type, keyer in keyers:
        index = defaultdict(list)
        for i, r in enumerate(rows):
            if i in used:
                continue
            for k in keyer(r):
                index[(r["category"], k)].append(i)
        for (cat, k), idx in sorted(index.items(), key=lambda kv: str(kv[0])):
            idx = [i for i in dict.fromkeys(idx) if i not in used]
            if len({rows[i]["site"] for i in idx}) >= min_sites:
                groups.append({"match_type": match_type, "category": cat, "key": str(k), "rows": idx})
                used.update(idx)
    for comp in _fuzzy_groups(rows, used, min_sites, fuzzy_threshold):
        groups.append({"match_type": f"fuzzy(j>={fuzzy_threshold})", "category": rows[comp[0]]["category"],
                       "key": rows[comp[0]]["brand"], "rows": comp})
        used.update(comp)
    return groups


def cmd_match(data_dir, min_sites=3):
    data = Path(data_dir)
    rows = _read_csv(resolve_data_dir(data) / "raw_prices.csv")
    groups = find_matches(rows, min_sites)
    out_rows = []
    for g_i, g in enumerate(groups, 1):
        print(f"\n[match {g_i}] {g['category']} via {g['match_type']}: {g['key']}")
        for i in g["rows"]:
            r = rows[i]
            print(f"   {r['site']:10s} {float(r['price_kzt']):>10.0f} ₸  {r['title']}")
            out_rows.append({"match_id": g_i, "match_type": g["match_type"], "match_key": g["key"],
                             "category": r["category"], "site": r["site"], "record_id": r["record_id"],
                             "title": r["title"], "url": r["url"], "parsed_price_kzt": r["price_kzt"],
                             "parsed_price_per_m2": r["price_per_m2"], "pack_info": _pack_info(r),
                             "confirmed": "", "reference_shelf_price": ""})
    _write_csv(data / "h1b_products.csv", out_rows,
               ["match_id", "match_type", "match_key", "category", "site", "record_id", "title", "url",
                "parsed_price_kzt", "parsed_price_per_m2", "pack_info", "confirmed",
                "reference_shelf_price"])
    print(f"\n{len(groups)} candidate group(s) in >= {min_sites} shops -> {data / 'h1b_products.csv'}")
    print("Mark real matches with confirmed=1; fill reference_shelf_price in KZT per m2 "
          "(one value per match_id).")
    return groups


def _num(x):
    try:
        return float(str(x).replace(" ", "").replace(" ", "").replace(",", "."))
    except (TypeError, ValueError):
        return None


def holm(pvals):
    """Holm-Bonferroni adjusted p-values (same order as input; None kept as None)."""
    idx = sorted((p, i) for i, p in enumerate(pvals) if p is not None)
    m, adj, running = len(idx), [None] * len(pvals), 0.0
    for rank, (p, i) in enumerate(idx):
        running = max(running, min(1.0, (m - rank) * p))
        adj[i] = running
    return adj


def analyze_h1a(rows, n_boot=10_000, seed=42):
    import numpy as np
    from scipy.stats import wilcoxon
    pairs = [(_num(r["parsed_price_kzt"]), _num(r["shelf_price_kzt"])) for r in rows]
    pairs = [(a, b) for a, b in pairs if a is not None and b]
    res = {"n": len(pairs)}
    if not pairs:
        return res
    ape = np.array([abs(a - b) / b for a, b in pairs])
    q1, q3 = np.percentile(ape, [25, 75])
    res.update(median_ape=float(np.median(ape)), iqr=(float(q1), float(q3)),
               share_le_5=float(np.mean(ape <= 0.05)))
    d = ape - 0.05
    if np.count_nonzero(d) > 0:
        w = wilcoxon(d, alternative="less")
        res.update(wilcoxon_stat=float(w.statistic), p=float(w.pvalue))
    rng = np.random.default_rng(seed)
    boots = np.median(rng.choice(ape, size=(n_boot, len(ape)), replace=True), axis=1)
    res["ci95_median"] = (float(np.percentile(boots, 2.5)), float(np.percentile(boots, 97.5)))
    norm = [(_num(r.get("parsed_price_per_m2")), _num(r.get("manual_price_per_m2"))) for r in rows]
    norm = [(a, b) for a, b in norm if a is not None and b]
    res["n_norm"] = len(norm)
    if norm:
        res["norm_accuracy"] = float(np.mean([abs(a - b) / b <= 0.01 for a, b in norm]))
    return res


def analyze_h1b(rows):
    import numpy as np
    from scipy.stats import wilcoxon
    confirmed = [r for r in rows if norm_text(r.get("confirmed", "")) in ("1", "yes", "y", "да", "+", "true")]
    by = defaultdict(list)
    for r in confirmed:
        by[r["match_id"]].append(r)
    multi, single, items = [], [], []
    for mid, rs in sorted(by.items()):
        refs = [_num(r["reference_shelf_price"]) for r in rs if _num(r["reference_shelf_price"])]
        # compare in KZT/m2: shops price the same product per m2, per pack or per roll
        prices = [_num(r["parsed_price_per_m2"]) for r in rs if _num(r["parsed_price_per_m2"])]
        if not refs or len(prices) < 2:
            continue
        ref = refs[0]
        ape_multi = abs(statistics.median(prices) - ref) / ref
        ape_single = statistics.mean(abs(p - ref) / ref for p in prices)
        multi.append(ape_multi)
        single.append(ape_single)
        items.append((mid, rs[0]["title"], ape_multi, ape_single))
    res = {"n": len(multi), "n_confirmed_rows": len(confirmed), "items": items}
    if not multi:
        return res
    m, s = np.array(multi), np.array(single)
    d = m - s
    res.update(median_ape_multi=float(np.median(m)), median_ape_single=float(np.median(s)),
               n_multi_better=int(np.sum(d < 0)))
    nz = d[d != 0]
    if len(nz):
        w = wilcoxon(m, s, alternative="less")
        ranks = statistics_rank(np.abs(nz))
        w_plus = float(np.sum(ranks[nz > 0]))
        w_minus = float(np.sum(ranks[nz < 0]))
        res.update(wilcoxon_stat=float(w.statistic), p=float(w.pvalue),
                   rank_biserial=(w_plus - w_minus) / (w_plus + w_minus))
    return res


def statistics_rank(a):
    from scipy.stats import rankdata
    return rankdata(a)


def _fmt(x, pct=False):
    if x is None:
        return "—"
    return f"{x * 100:.1f}%" if pct else f"{x:.4g}"


def cmd_analyze(data_dir):
    data = Path(data_dir)
    lines = ["# Результаты проверки цен (H1a, H1b)", "",
             f"Дата расчёта: {datetime.now(timezone.utc).date().isoformat()}; "
             f"версия парсера {PARSER_VERSION}.", ""]
    h1a = h1b = {}
    vs = data / "verification_sheet.csv"
    if vs.exists():
        h1a = analyze_h1a(_read_csv(vs))
    hb = data / "h1b_products.csv"
    if hb.exists():
        h1b = analyze_h1b(_read_csv(hb))
    p_adj = holm([h1a.get("p"), h1b.get("p")])

    lines += ["## H1a. Точность цены, собранной парсером, относительно цены на полке", ""]
    if h1a.get("n"):
        ci = h1a.get("ci95_median")
        lines += [
            "| Показатель | Значение |", "|---|---|",
            f"| n | {h1a['n']} |",
            f"| Медиана APE | {_fmt(h1a['median_ape'], True)} |",
            f"| IQR APE | {_fmt(h1a['iqr'][0], True)} – {_fmt(h1a['iqr'][1], True)} |",
            f"| 95% bootstrap CI медианы (10 000 повторов, seed 42) | "
            f"{_fmt(ci[0], True)} – {_fmt(ci[1], True)} |",
            f"| Доля APE ≤ 5% | {_fmt(h1a['share_le_5'], True)} |",
            f"| Wilcoxon (APE − 0.05), alternative='less': W | {_fmt(h1a.get('wilcoxon_stat'))} |",
            f"| p | {_fmt(h1a.get('p'))} |",
            f"| p (Холм) | {_fmt(p_adj[0])} |",
            f"| Точность нормализации (расхождение авто и ручного расчёта ≤ 1%), n = {h1a.get('n_norm', 0)} | "
            f"{_fmt(h1a.get('norm_accuracy'), True)} |", ""]
    else:
        lines += ["Нет заполненных строк в `verification_sheet.csv` (колонка `shelf_price_kzt`).", ""]

    lines += ["## H1b. Медиана по нескольким магазинам против отдельных магазинов", ""]
    if h1b.get("n"):
        lines += [
            "| Показатель | Значение |", "|---|---|",
            f"| n товаров | {h1b['n']} |",
            f"| Медиана APE (медиана по магазинам) | {_fmt(h1b['median_ape_multi'], True)} |",
            f"| Медиана среднего APE отдельных магазинов | {_fmt(h1b['median_ape_single'], True)} |",
            f"| Парный Wilcoxon, alternative='less': W | {_fmt(h1b.get('wilcoxon_stat'))} |",
            f"| p | {_fmt(h1b.get('p'))} |",
            f"| p (Холм) | {_fmt(p_adj[1])} |",
            f"| rank-biserial r (по разности APE мульти − APE одиночн.; r < 0 — мультиисточник точнее) | "
            f"{_fmt(h1b.get('rank_biserial'))} |",
            f"| Товаров, где мультиисточник лучше | {h1b['n_multi_better']} из {h1b['n']} |", ""]
    else:
        lines += ["Нет подтверждённых совпадений с заполненной `reference_shelf_price` "
                  "в `h1b_products.csv`.", ""]
    lines += ["Поправка Холма применена к набору {p(H1a), p(H1b)}.", ""]
    (data / "verification_results.md").write_text("\n".join(lines), "utf-8")
    print("\n".join(lines))


# ===========================================================================
# 12. selftest (offline)
# ===========================================================================
def selftest():
    html = """
    <div class="c"><a class="t" href="/p/1">Ламинат 33 класс 2,4 м2 в упаковке</a>
      <span class="pr">9 600 ₸ /упак</span></div>
    <div class="c"><a class="t" href="/p/2">Ламинат Premium (1уп-1,9 м.кв)</a>
      <span class="pr">11 400 ₸ /упак</span></div>
    <div class="c"><a class="t" href="/p/3">Ламинат без площади</a>
      <span class="pr">5 000 ₸</span></div>"""
    site = {"name": "test", "item": ".c", "title": ".t", "price": ".pr", "link": ".t",
            "props": None, "price_units": {}, "piece_means": {}}
    items = extract_css(BeautifulSoup(html, "html.parser"), site, "https://x.kz/c/")
    assert len(items) == 3 and items[0].price == 9600.0 and items[0].url == "https://x.kz/p/1"
    ps = []
    for r in items:
        p = Product("test", "laminate", r.title, r.price)
        p.price_unit = resolve_price_unit("laminate", r.price_text, site)
        ps.append(normalise(p))
    assert abs(ps[0].price_per_m2 - 4000) < 1e-6 and abs(ps[1].price_per_m2 - 6000) < 1e-6
    assert ps[2].reject_reason == "unknown price unit" and ps[2].price_per_m2 == 0.0
    roll = process_title("wallpaper", "Обои флизелиновые 10,05 x 1,06 м", 10650, "₸/рул")
    assert abs(roll.price_per_m2 - round(10650 / (10.05 * 1.06), 2)) < 0.01
    paint = process_title("paint", "Краска интерьерная 9 л", 18000, "₸/шт")
    assert abs(paint.price_per_m2 - 18000 / (9 * 8 / 2)) < 1e-6
    assert parse_price("12 990 ₸") == 12990.0 and parse_price("1 250,50") == 1250.5

    prods = []
    for s, vals in {"a": [4000, 4200, 4100, 20000], "b": [4500, 4600, 4550]}.items():
        for v in vals:
            prods.append(Product(s, "laminate", "x", v, price_per_m2=v))
    for s, v in {"a": 1800, "b": 2000}.items():
        prods.append(Product(s, "paint", "x", v, price_per_m2=v))
        prods.append(Product(s, "wallpaper", "x", v + 500, price_per_m2=v + 500))
    for s, v in {"a": 7000, "b": 7600}.items():
        prods.append(Product(s, "porcelain_tile", "x", v, price_per_m2=v))
    summ = summarise(prods)
    assert summ["laminate"]["n_sources"] == 2 and summ["laminate"]["per_site_median"]["a"] == 4100
    areas = {"floor": 18, "walls": 45, "ceiling": 18}
    est = estimate("american", areas, summ)
    assert est["low"] <= est["total"] <= est["high"]
    assert abs(change_size("contemporary", "american", areas) - (18 + 45) / 81) < 1e-9
    print("selftest OK")
    print(json.dumps(est, ensure_ascii=False, indent=2))


def main():
    try:
        sys.stdout.reconfigure(errors="replace")
        sys.stderr.reconfigure(errors="replace")
    except AttributeError:
        pass
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("selftest")
    c = sub.add_parser("collect")
    c.add_argument("--out", default="data", help="Dataset root; validated runs selected by current.json")
    e = sub.add_parser("estimate")
    e.add_argument("--summary", default="data/summary.json",
                   help="Summary path; follows the parent's current.json when present")
    e.add_argument("--style", required=True, choices=list(CATALOG))
    for s in ("floor", "walls", "ceiling"):
        e.add_argument(f"--{s}", type=float, required=True)
    s = sub.add_parser("sample")
    s.add_argument("--n", type=int, default=30)
    s.add_argument("--seed", type=int, default=42)
    s.add_argument("--data", default="data")
    m = sub.add_parser("match")
    m.add_argument("--data", default="data")
    m.add_argument("--min-sites", type=int, default=3)
    v = sub.add_parser("analyze-verification")
    v.add_argument("--data", default="data")
    a = ap.parse_args()
    if a.cmd == "selftest":
        selftest()
    elif a.cmd == "collect":
        try:
            collect(a.out)
        except (CollectionRejected, OSError, ValueError) as exc:
            print(f"[error] {exc}", file=sys.stderr)
            raise SystemExit(1)
    elif a.cmd == "sample":
        cmd_sample(a.data, a.n, a.seed)
    elif a.cmd == "match":
        cmd_match(a.data, a.min_sites)
    elif a.cmd == "analyze-verification":
        cmd_analyze(a.data)
    else:
        areas = {"floor": a.floor, "walls": a.walls, "ceiling": a.ceiling}
        try:
            validate_estimate_input(a.style, areas)
            summ = json.loads(resolve_summary_path(a.summary).read_text("utf-8"))
            result = estimate(a.style, areas, summ)
        except EstimateError as exc:
            print(json.dumps(exc.to_dict(), ensure_ascii=False), file=sys.stderr)
            raise SystemExit(1)
        except (OSError, ValueError) as exc:
            error = PricesUnavailable(f"Working prices unavailable: {exc}. Run a successful collect first.")
            print(json.dumps(error.to_dict(), ensure_ascii=False), file=sys.stderr)
            raise SystemExit(1)
        print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
