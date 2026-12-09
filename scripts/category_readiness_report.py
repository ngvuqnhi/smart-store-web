"""Generate a category readiness report from the Gold serving DB.

Usage: SESSION_DATABASE_URL=... python scripts/category_readiness_report.py
The script prints JSON and never prints the DSN.
"""
import json
import os
import sys
from collections import defaultdict

sys.path.insert(0, 'src')
from shopping_workflow.retrieval.readiness import build_readiness_report
from shopping_workflow.retrieval.readiness_sql import CATEGORY_COUNTS_SQL, ATTRIBUTE_COUNTS_SQL


def main():
    dsn = os.environ.get('GOLD_PG_DSN') or os.environ.get('SESSION_DATABASE_URL')
    if not dsn:
        raise SystemExit('Set GOLD_PG_DSN to the Gold serving database')
    try:
        import psycopg
        from psycopg.rows import dict_row
    except ImportError:
        raise SystemExit('Install project[gold] first') from None
    with psycopg.connect(dsn, row_factory=dict_row) as db:
        with db.cursor() as cur:
            cur.execute(CATEGORY_COUNTS_SQL)
            rows = [dict(row) for row in cur.fetchall()]
            cur.execute(ATTRIBUTE_COUNTS_SQL)
            for row in cur.fetchall():
                row = dict(row)
                target = next(item for item in rows if item['category_code'] == row['category_code'])
                target.setdefault('attributes', {})[row['attribute']] = row['attribute_count']
    print(json.dumps(build_readiness_report(rows), ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
