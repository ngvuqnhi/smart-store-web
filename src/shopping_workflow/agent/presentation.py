"""Catalog-backed cards and narrow factual checks, separate from LLM prose."""
from copy import deepcopy
import math
import re


def validate_selected_weights(selected, pool):
    """Catch literal per-product weight typos in reasons, e.g. 13 kg vs 1.3 kg.

    Not a general natural-language fact checker. Comparisons/numerical calculations
    belong in code/cards; don't put weight differences in per-product reasons.
    """
    for item in selected:
        actual = pool[item['product_id']]['attributes'].get('weight_kg')
        weights = re.findall(r'(?<![\w.,])(\d+(?:[.,]\d+)?)\s*kg\b', item['reason'], flags=re.I)
        for weight in weights:
            if actual is None or not math.isclose(float(weight.replace(',', '.')), actual, abs_tol=0.001):
                raise ValueError(
                    f"Weight in reason for {item['product_id']} says {weight} kg but the catalog "
                    f"weight is {actual} kg; the number must match that product exactly. "
                    'Omit numeric weight specs from the reason or copy the catalog value.')


def product_cards(selected, pool):
    """Never ask the model to regenerate offer/attribute values for the UI."""
    return [dict(product_id=item['product_id'], name=pool[item['product_id']]['name'],
                 brand=pool[item['product_id']]['brand'],
                 offer=deepcopy(pool[item['product_id']]['offer']),
                 attributes=deepcopy(pool[item['product_id']]['attributes']),
                 is_mock=pool[item['product_id']]['is_mock']) for item in selected]
