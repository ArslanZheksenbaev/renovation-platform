"""Bad paint quantities must be rejected without interrupting normalisation."""
from pathlib import Path
import sys

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import material_parser as mp


@pytest.mark.parametrize("amount", ["0 л", "0,0л", "0.00 литров", "0 мл", "0 кг",
                                    "-1 л", "-250 мл", "-5 кг", "9" * 310 + " л"])
def test_invalid_title_amount_is_rejected(amount):
    product = mp.process_title("paint", f"Краска интерьерная Test {amount}", 18000, "₸/шт")
    assert product.reject_reason == "invalid paint amount"
    assert product.price_per_m2 == 0
    assert "positive and finite" in product.notes


@pytest.mark.parametrize("property_name,amount", [
    ("Объем", "0"), ("Объём", "0 л"), ("Объем", "0 мл"),
    ("Вес", "0"), ("Вес", "0 кг"), ("Объем", "-1 л"), ("Вес", "-5"),
])
def test_invalid_property_amount_is_rejected(property_name, amount):
    product = mp.process_title("paint", "Краска интерьерная Test", 18000, "₸/шт",
                               props={property_name: amount})
    assert product.reject_reason == "invalid paint amount"
    assert product.price_per_m2 == 0
    assert "amount from card property" in product.notes


def test_zero_in_title_is_not_silently_replaced_by_property():
    product = mp.process_title("paint", "Краска интерьерная Test 0 л", 18000, "₸/шт",
                               props={"Объем": "9 л"})
    assert product.reject_reason == "invalid paint amount"


@pytest.mark.parametrize("amount,litres", [("9 л", 9), ("900 мл", 0.9), ("1,4 кг", 1), ("+9 л", 9)])
def test_valid_quantities_keep_original_conversion(amount, litres):
    product = mp.process_title("paint", f"Краска интерьерная Test {amount}", 18000, "₸/шт")
    assert not product.reject_reason
    assert product.volume_l == pytest.approx(litres)
    assert product.price_per_m2 == pytest.approx(round(18000 / (litres * 8 / 2), 2))


def test_missing_quantity_remains_a_different_rejection():
    product = mp.process_title("paint", "Краска интерьерная Test", 18000, "₸/шт")
    assert product.reject_reason == "no unit"


def test_zero_quantity_is_excluded_without_stopping_following_products():
    products = [mp.process_title("paint", f"Краска интерьерная Test {amount}", 18000, "₸/шт")
                for amount in ("0 л", "9 л", "9 л", "9 л")]
    kept, _ = mp.select_for_summary(products, include_kg_paint=False)
    assert len(kept) == 3
    assert mp.summarise(kept)["paint"]["median"] == 500
    assert mp.REJECT_GROUPS[products[0].reject_reason] == "rejected_no_size"
