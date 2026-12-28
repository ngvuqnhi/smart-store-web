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


def product_table(cards):
    """Stable, UI-friendly rows; values still come from catalog cards."""
    rows = []
    for card in cards:
        attrs = card.get('attributes') or {}
        offer = card.get('offer') or {}
        rows.append({
            'product_id': card['product_id'],
            'name': card['name'],
            'brand': card.get('brand'),
            'price_vnd': offer.get('price_vnd'),
            'availability_status': offer.get('availability_status'),
            'stock_quantity': offer.get('stock_quantity'),
            'observed_at': offer.get('observed_at'),
            'cpu': attrs.get('cpu_model') or attrs.get('cpu_details'),
            'ram_gb': attrs.get('ram_gb'),
            'storage_gb': attrs.get('storage_gb'),
            'display_size_inch': attrs.get('display_size_inch'),
            'weight_kg': attrs.get('weight_kg'),
            'battery_wh': attrs.get('battery_wh'),
            'warranty': attrs.get('warranty_text'),
        })
    return rows


def disclose_budget(response, target):
    """Make over-target recommendations explicit even when the model omits the gap."""
    over = []
    for row in response['product_table']:
        delta = row['price_vnd'] - target
        row['price_delta_vnd'] = delta
        if delta > 0:
            amount = f'{delta:,}'.replace(',', '.')
            over.append(f"{row['name']} (+{amount} đ)")
    if over:
        budget = f'{target:,}'.replace(',', '.')
        response['answer'] += f"\n\nCác mẫu vượt mức dự kiến {budget} đ gồm " + ", ".join(over) + "."
