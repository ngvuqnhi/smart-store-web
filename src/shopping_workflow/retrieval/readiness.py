"""Category readiness report helpers; source data is injected from Gold queries."""
from collections import defaultdict


def build_readiness_report(rows):
    """Summarize Gold counts without treating missing data as incompatibility."""
    grouped = defaultdict(lambda: {'products': 0, 'active_products': 0, 'offers': 0,
                                   'in_stock_offers': 0, 'attributes': defaultdict(int)})
    for row in rows:
        category = row['category_code']
        item = grouped[category]
        item['products'] += int(row.get('products', 0) or 0)
        item['active_products'] += int(row.get('active_products', 0) or 0)
        item['offers'] += int(row.get('offers', 0) or 0)
        item['in_stock_offers'] += int(row.get('in_stock_offers', 0) or 0)
        for name, count in (row.get('attributes') or {}).items():
            item['attributes'][name] += int(count or 0)
    report = []
    for category, item in sorted(grouped.items()):
        if item['in_stock_offers'] == 0:
            status = 'blocked_no_in_stock_offers'
        elif not item['attributes']:
            status = 'generic_only'
        else:
            status = 'needs_mapping'
        report.append({**{k: v for k, v in item.items() if k != 'attributes'},
                       'category_code': category,
                       'attributes': dict(sorted(item['attributes'].items())),
                       'readiness': status})
    return report
