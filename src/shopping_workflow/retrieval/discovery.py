"""Bounded summaries and model-directed sampling of a turn-local catalog snapshot."""
from collections import Counter
from dataclasses import dataclass, field
from heapq import nsmallest
from math import isfinite
from statistics import median

from .filters import (BOOLEAN_FILTER_FIELDS, NUMERIC_FIELDS, TEXT_FILTER_FIELDS,
                      filter_fields_for, matches, parse_request)
from .registry import comparison_fields

MAX_FIELDS = 14
MAX_CANDIDATES = 8


def _value(row, name):
    if name == 'price_vnd':
        return row['offer']['price_vnd']
    value = row.get('brand') if name == 'brand' else row['attributes'].get(name)
    if name in NUMERIC_FIELDS and type(value) in (int, float) and isfinite(value) and value >= 0:
        return value
    if name in BOOLEAN_FILTER_FIELDS and type(value) is bool:
        return value
    if (name == 'brand' or name in TEXT_FILTER_FIELDS) and isinstance(value, str) and value.strip():
        return value
    return None


def _summary(category, rows):
    prices = [row['offer']['price_vnd'] for row in rows]
    allowed = filter_fields_for(category)
    ordered = dict.fromkeys(['brand', *comparison_fields(category), *sorted(allowed)])
    attrs = {}
    for name in ordered:
        if name not in allowed or name == 'price_vnd':
            continue
        values = [v for row in rows if (v := _value(row, name)) is not None]
        stats = {'known': len(values), 'coverage': round(len(values) / len(rows), 3) if rows else 0}
        if values:
            if name in NUMERIC_FIELDS:
                stats.update(min=min(values), median=median(values), max=max(values))
            counts = Counter(values)
            stats['distinct'] = len(counts)
            stats['top_values'] = [
                [v, n] for v, n in counts.most_common(4)
                if not isinstance(v, str) or len(v) <= 64
            ]
        attrs[name] = stats
    # Give available fields priority over absent fields in the context budget.
    fields = sorted(attrs, key=lambda key: not attrs[key]['known'])[:MAX_FIELDS]
    return {
        'category': category, 'eligible_count': len(rows),
        'price_range_vnd': {'min': min(prices, default=None), 'max': max(prices, default=None)},
        'attributes': {key: attrs[key] for key in fields},
        'sortable_fields': ['price_vnd'] + [k for k in fields if k in NUMERIC_FIELDS and attrs[k]['known']],
        'omitted_fields': len(attrs) - len(fields),
    }


@dataclass
class CandidateSource:
    """Private to one graph invocation. Only summary and compact rows may enter messages."""
    category: str
    rows: list[dict] = field(repr=False)
    summary: dict = field(init=False)

    def __post_init__(self):
        self.summary = _summary(self.category, self.rows)

    def select(self, strategies, target_price_vnd=None):
        # Filters are local to one view and only ever narrow the hard-eligible set.
        views = []
        affordable = []
        for strategy in strategies:
            name = strategy['sort_by']
            if name not in self.summary['sortable_fields']:
                raise ValueError('Choose sort_by from sortable_fields')
            _, predicates = parse_request({
                'category': self.category, 'hard_constraints': strategy.get('filters', {})})
            sign = 1 if strategy['order'] == 'asc' else -1

            best_within = None

            def ranked_rows():
                nonlocal best_within
                for row in self.rows:
                    value = _value(row, name)
                    if value is None:
                        continue
                    if predicates and not matches(dict(row, **row['offer']), predicates):
                        continue
                    key = (sign * value, row['offer']['price_vnd'], row['product_id'])
                    if target_price_vnd and key[1] <= target_price_vnd:
                        if best_within is None or key < best_within[0]:
                            best_within = (key, row)
                    yield (*key, row)

            # Keep only the requested top K, even for a large Gold snapshot.
            best = nsmallest(MAX_CANDIDATES, ranked_rows(), key=lambda item: item[:3])
            views.append([item[-1] for item in best])
            affordable.append(best_within[1] if best_within else None)

        # Interleave views so a large first view cannot crowd out the others.
        pool, reasons = {}, {}
        cursors = [0] * len(views)
        for rank in range(max(s['limit'] for s in strategies)):
            for index, view in enumerate(views):
                if rank >= strategies[index]['limit']:
                    continue
                # Overlap does not consume this view's next slot. Advance only
                # within that strategy, preserving its filters and sort order.
                while cursors[index] < len(view):
                    row = view[cursors[index]]
                    cursors[index] += 1
                    pid = row['product_id']
                    if pid in pool:
                        reasons[pid].append(index + 1)
                        continue
                    if len(pool) < MAX_CANDIDATES:
                        pool[pid] = row
                        reasons[pid] = [index + 1]
                    break

        # When every sampled product exceeds a soft target, reserve one slot
        # from a contributing view for its best match within that target.
        if target_price_vnd and pool and all(r['offer']['price_vnd'] > target_price_vnd for r in pool.values()):
            for pid in reversed(list(pool)):
                owner = reasons[pid][0]
                alternative = affordable[owner - 1]
                if alternative is not None:
                    del pool[pid], reasons[pid]
                    pool[alternative['product_id']] = alternative
                    reasons[alternative['product_id']] = [owner]
                    break

        compact = []
        for pid, row in pool.items():
            attrs = {}
            for key in self.summary['attributes']:
                value = _value(row, key)
                if key != 'brand' and value is not None:
                    attrs[key] = value[:100] if isinstance(value, str) else value
            compact.append(dict(product_id=pid, name=row['name'][:150], brand=row['brand'][:64],
                                price_vnd=row['offer']['price_vnd'], attributes=attrs,
                                strategy_indices=reasons[pid]))
            if target_price_vnd:
                compact[-1]['price_delta_vnd'] = row['offer']['price_vnd'] - target_price_vnd
        return pool, compact
