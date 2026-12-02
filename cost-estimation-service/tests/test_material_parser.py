import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import material_parser as mp  # noqa: E402

# --- fixtures from the manual audit of 13.11.2026 ---------------------------
IRRELEVANT = [
    ("laminate", "Стеклохолст малярный NG40, 50м2"),
    ("paint", "BASF затирка MASTERTILE 555 FLEX белый (20кг)"),
    ("paint", "Концентрированный гель для стирки Hygiena, 5л."),
    ("wallpaper", "Плёнка самоклеящаяся декоративная, мрамор, белый, 0,45x8 м, Color Decor"),
    ("porcelain_tile", "Ступень фронтальная Терраццо бежевый 33x60 см, Kerama Marazzi"),
    ("porcelain_tile", "Керамическая плитка 60х60 арт. B60112"),
    ("paint", "Краска резиновая DALI для кровли цоколя, фасада серая 12кг"),
    ("paint", "Штукатурка Arcobaleno CEMENTO ORIGINALE 200 5 кг"),
    ("paint", "Покрытие декоративное ARCOBALENO Jacco Elegante 2,7л"),
    ("paint", "Краска водоэмульсионная MARSHALL MAESTRO фасадная акриловая BW 4,5л"),
    ("paint", "Краска РАСЦВЕТ МА-15 белая 2,7кг"),
]


@pytest.mark.parametrize("category,title", IRRELEVANT)
def test_irrelevant(category, title):
    ok, _ = mp.check_relevance(title, category)
    assert not ok
    p = mp.process_title(category, title, price_text="₸/шт")
    assert p.reject_reason == "irrelevant"


@pytest.mark.parametrize("title,label,amount", [
    ("Краска акриловая для стен и потолков BINDO 7 матовая BW 9,0л, Dulux (Luxium)", "litre", 9.0),
    ("Краска матовая РАДУГА Arcobaleno Designo matt 3 база C 0,9 л", "litre", 0.9),
    ("Краска акриловая Norma для стен и потолков 25 кг протирающаяся, Alina Paint", "kilogram", 25),
])
def test_paint_relevant_units(title, label, amount):
    assert mp.check_relevance(title, "paint")[0]
    assert mp.parse_paint_amount(title) == (label, amount)
    p = mp.process_title("paint", title, 10000, "₸ /шт")
    assert p.reject_reason == "" and p.unit_label == label and p.price_per_m2 > 0


def test_paint_kg_conversion_uses_density():
    p = mp.process_title("paint", "Краска акриловая Norma для стен и потолков 25 кг протирающаяся",
                         10000, "₸ /шт")
    litres = 25 / mp.CFG.paint_density_kg_per_l
    assert p.volume_l == pytest.approx(litres, abs=1e-3)
    assert p.price_per_m2 == pytest.approx(10000 / (litres * 8 / 2), abs=0.01)


def test_paint_without_unit_rejected():
    title = "Краска акриловая Радуга ECO белая моющаяся 7"
    assert mp.check_relevance(title, "paint")[0]
    assert mp.parse_paint_amount(title) == ("none", None)
    p = mp.process_title("paint", title, 9000, "₸ /шт")
    assert p.reject_reason == "no unit" and p.price_per_m2 == 0.0


@pytest.mark.parametrize("category,title,area", [
    ("laminate", "Ламинат KRONOSPAN SuperNatural Classic KMSNVUCK338P Дуб Креденца 33АС5 "
                 "1285*192*8мм (2,2205 м.кв.)", 2.2205),
    ("porcelain_tile", "Керамогранит Sinomart FD201203 универсальный 200*1200*10,5мм (1уп-1,44м.кв)", 1.44),
    ("laminate", "Ламинат ЭГГЕР HOME NEW 8мм/32кл. EHL051 Дуб Ливингстон светлый (1,9948квм)", 1.9948),
    ("laminate", "Ламинат Floorpan San Floor Kastamonu SF33VV-52 Сосна Тахо (11шт=2,444м2)", 2.444),
])
def test_pack_area(category, title, area):
    assert mp.check_relevance(title, category)[0]
    assert mp.parse_pack_area(title) == pytest.approx(area)
    p = mp.process_title(category, title, 5000, "теңге /упак")
    assert p.reject_reason == "" and p.price_per_m2 == pytest.approx(5000 / area, abs=0.01)


def test_pallet_area_rejected():
    title = "Ламинат TARKETT ПЕРВАЯ СИБИРСКАЯ 1032 Ясень серый 10мм 32кл, 504466000 (90,18квм)"
    assert mp.parse_pack_area(title) == pytest.approx(90.18)
    p = mp.process_title("laminate", title, 5982, "теңге /упак")
    assert p.reject_reason == "implausible pack area"


def test_card_property_overrides_pallet_area_in_title():
    title = "Ламинат TARKETT ПЕРВАЯ СИБИРСКАЯ 1032 Ясень серый 10мм 32кл, 504466000 (90,18квм)"
    p = mp.process_title("laminate", title, 5982, "теңге /упак", props={"Площадь в упаковке": "1.503"})
    assert p.reject_reason == "" and p.pack_area_m2 == 1.503 and "conflict" in p.notes


def test_wallpaper_roll():
    title = "Обои WallSecret Elite 8865-19 виниловые 1,06*10,05м (1упак-6рул)"
    assert mp.check_relevance(title, "wallpaper")[0]
    assert mp.parse_roll_area(title) == pytest.approx(10.653)
    p = mp.process_title("wallpaper", title, 10653, "теңге/ рул")
    assert p.price_unit == "roll" and p.price_per_m2 == pytest.approx(1000, abs=0.01)


# --- extra checks of the unit logic -----------------------------------------
@pytest.mark.parametrize("text,unit", [
    ("3 930 ₸ /м2", "m2"), ("8 995 ₸/м2", "m2"), ("3 190 ₸/кв.м", "m2"),
    ("5 982 теңге /упак", "pack"), ("5 184 теңге/ упак", "pack"), ("16 742 тенге /уп", "pack"),
    ("10 300 теңге/ рул", "roll"), ("1 380 ₸ рул.", "roll"),
    ("56 250 ₸ /шт", "piece"), ("4 090 ₸ /лист", "piece"), ("4 835 ₸", None),
])
def test_detect_price_unit(text, unit):
    assert mp.detect_price_unit(text) == unit


def test_piece_price_rejected_for_tiles():
    p = mp.process_title("porcelain_tile", "Керамогранит Royal 30x60", 3950, "₸ /шт")
    assert p.reject_reason == "piece price"


def test_no_silent_price_per_m2():
    p = mp.process_title("laminate", "Ламинат Dub 8 мм 32 класс", 4500, "4 500 ₸")
    assert p.reject_reason == "unknown price unit" and p.price_per_m2 == 0.0


def test_site_default_unit_and_piece_mapping():
    site_12 = next(s for s in mp.SITES if s["name"] == "12kz")
    p = mp.process_title("wallpaper", "Обои EURO DECOR Triad фон 7389-02 виниловые 1,06*10,05м (1упак-6рул)",
                         9736, "9 736 теңге /шт", site_12)
    assert p.price_unit == "roll" and p.reject_reason == ""
    site_sd = next(s for s in mp.SITES if s["name"] == "stroydecor")
    p = mp.process_title("laminate", "Ламинат Laminely Кубань 833 Венеция (НЗ)", 4835, "4 835 ₸", site_sd)
    assert p.price_unit == "m2" and p.price_per_m2 == 4835
    p = mp.process_title("wallpaper", "Обои Гомель Каньон 323056-62", 1380, "1 380 ₸", site_sd,
                         props={"Размер": "0,53*10,05м"})
    assert p.price_per_m2 == pytest.approx(1380 / (0.53 * 10.05), abs=0.01)


def test_yo_equals_e():
    assert not mp.check_relevance("Плёнка ПВХ обои-стиль", "wallpaper")[0]
    assert not mp.check_relevance("Пленка ПВХ обои-стиль", "wallpaper")[0]


def test_baza_is_paint():
    assert mp.check_relevance("Краска интерьерная база А 9л", "paint")[0]


def test_min_products_per_site():
    ps = [mp.Product("a", "laminate", "Ламинат", 1, price_per_m2=v) for v in (1, 2, 3)]
    ps += [mp.Product("b", "laminate", "Ламинат", 1, price_per_m2=v) for v in (1, 2)]
    kept, excluded = mp.select_for_summary(ps, include_kg_paint=False)
    assert {p.site for p in kept} == {"a"} and excluded[0]["site"] == "b"


def test_kg_paint_only_in_sensitivity():
    ps = []
    for i in range(3):
        p = mp.Product("a", "paint", "Краска", 1, price_per_m2=100 + i, unit_label="kilogram")
        ps.append(p)
    assert mp.select_for_summary(ps, include_kg_paint=False)[0] == []
    assert len(mp.select_for_summary(ps, include_kg_paint=True)[0]) == 3


def test_outlier_rule_unchanged():
    assert mp.drop_outliers([4000, 4200, 4100, 20000]) == [4000, 4200, 4100]
    assert mp.drop_outliers([1, 100]) == [1, 100]


def test_holm():
    assert mp.holm([0.01, 0.04]) == pytest.approx([0.02, 0.04])
    assert mp.holm([0.04, None]) == [0.04, None]


def test_stratified_sample_deterministic():
    rows = [{"category": c, "site": s, "record_id": f"{c}{s}{i}"}
            for c in ("a", "b") for s in ("x", "y") for i in range(10)]
    s1 = mp.stratified_sample(rows, 10, 42)
    assert s1 == mp.stratified_sample(rows, 10, 42) and len(s1) == 10
    assert len({(r["category"], r["site"]) for r in s1}) == 4


# --- megastroy / kz-tnp formats (added with the new shops) ------------------
def test_pack_area_takes_pack_not_pallet():
    assert mp.parse_pack_area("керамическая плита Арт B60325 600*600 (1уп-1,8м2//1п-54м2)") == 1.8
    assert mp.parse_pack_area("Ламинат VILLE 62365 BURRIANA OAK 8/33 (643X131X8 14шт=1,179м2)") == 1.179
    assert mp.parse_pack_area("Caspian Дуб Редмонд 50417 / 1380*191*8 мм (8шт*0,264=2,109м2)") == 2.109


@pytest.mark.parametrize("text,unit", [
    ("14 465 тенге /Бан", "piece"), ("16 742 тенге /уп", "pack"), ("11 500 ₸ /рул", "roll"),
])
def test_new_shop_units(text, unit):
    assert mp.detect_price_unit(text) == unit


def test_megastroy_paint_can():
    p = mp.process_title("paint", "Краска для стен и потолков Tikkurila Joker матовый С 2,7л", 20000,
                         "20 000 тенге /Бан")
    assert p.price_unit == "pack" and p.reject_reason == "" and p.volume_l == 2.7


def test_aspro_card_extraction_promo():
    html = """<div class="catalog_item item_wrap"><div class="item-title"><a href="/c/1/">Обои X
      (10,05х1,06м)</a></div>
      <div class="price_matrix_wrapper strike_block"><div class="price">11 350 тенге /рул</div></div>
      <div class="price_matrix_wrapper"><div class="price">9 080 тенге /рул</div></div></div>"""
    from bs4 import BeautifulSoup
    site = next(s for s in mp.SITES if s["name"] == "megastroy")
    items = mp.extract_css(BeautifulSoup(html, "html.parser"), site, "https://megastroy.kz/catalog/")
    assert items[0].price == 9080 and items[0].price_regular == 11350
    assert items[0].url == "https://megastroy.kz/c/1/" and mp.detect_price_unit(items[0].price_text) == "roll"


def test_code_tokens_skip_measures():
    toks = mp._code_tokens("Ламинат KASTAMONU MLV32TV-FP304 Дуб Флора 8*193*1380 (2,131м2) 8мм/32кл 2,5л 25кг")
    assert "mlv32tv-fp304" in toks
    assert not any(t in toks for t in ("131м2", "8мм", "25кг", "32кл"))


# --- porcelain priced per tile (megastroy) -----------------------------------
MEGA = next(s for s in mp.SITES if s["name"] == "megastroy")


@pytest.mark.parametrize("title,area", [
    ("Керамогранит CRISTIANO GREY RUST ROCK (E-13126) (STONELO+CARVING), 60X120", 0.72),
    ("Керамогранит RS 174 GREY (CARVIN), 600 X 1200", 0.72),
    ("Керамогранит Resin Carbon, (Carving), 300x1200", 0.36),
    ("Керамогранит Italy Choco, (Matt With Structure), 200x1200", 0.24),
    ("Керамогранит HAPPY Antracite,  100x100 RC 1A", 1.0),
    ("Керамогранит RUMIX WHITE (Marvel), 60х120 мм", 0.72),
])
def test_tile_area(title, area):
    assert mp.parse_tile_area(title)[0] == pytest.approx(area)
    p = mp.process_title("porcelain_tile", title, 7200, "7 200 тенге /шт", MEGA)
    assert p.reject_reason == "" and p.price_unit == "piece"
    assert p.price_per_m2 == pytest.approx(7200 / area, abs=0.01) and "price per tile" in p.notes


def test_tile_written_unit_conflict_noted():
    assert "read as cm" in mp.parse_tile_area("Керамогранит RUMIX WHITE (Marvel), 60х120 мм")[1]


def test_tile_rule_only_for_megastroy():
    title = "Керамогранит MATRIX (MATT), 600 X 1200"
    assert mp.process_title("porcelain_tile", title, 6041, "/шт").reject_reason == "piece price"
    site_12 = next(s for s in mp.SITES if s["name"] == "12kz")
    assert mp.process_title("porcelain_tile", title, 6041, "/шт", site_12).reject_reason == "piece price"


def test_tile_without_size_rejected():
    p = mp.process_title("porcelain_tile", "Керамогранит Matrix белый", 6041, "/шт", MEGA)
    assert p.reject_reason == "no size"
