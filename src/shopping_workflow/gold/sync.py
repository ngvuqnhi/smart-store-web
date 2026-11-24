"""Gold sample -> PostgreSQL serving-store sync job.

Pure functions (`load_sample`, `build_load`) do no I/O other than reading the
input file, so they are unit-testable offline. `write_to_pg` does the DB work
and is only called by the CLI (requires `psycopg`).

The load is atomic: clear the three catalog tables, insert new rows, and record
one `sync_run` audit row with row counts + the parse report (reconcile, like
Gold's COMMITTED_AND_RECONCILED). Gold stays the source of truth; this only
writes a read-model.
"""
from __future__ import annotations
import io
import json
from pathlib import Path

from .parser import GoldSpecParser

_SCHEMA = None


def _schema_sql() -> str:
    global _SCHEMA
    if _SCHEMA is None:
        _SCHEMA = (Path(__file__).parent / 'pg_schema.sql').read_text(encoding='utf-8')
    return _SCHEMA


_REQUIRED = ('dim_product', 'product_listing', 'fact_product_listing',
             'fact_product_specification', 'dim_retailer')


def load_sample(path: str | Path) -> dict:
    """Read a Gold AI sample JSON (the 100-laptop export format)."""
    data = json.loads(Path(path).read_text(encoding='utf-8'))
    datasets = data.get('datasets', {})
    required = ('dim_product', 'product_listing', 'fact_product_listing',
                'fact_product_specification', 'dim_retailer')
    missing = [k for k in required if k not in datasets]
    if missing:
        raise ValueError(f'Gold sample missing datasets: {missing}')
    meta = {k: data.get(k) for k in
            ('export_type', 'source_gold_table', 'source_snapshot_id',
             'generated_from', 'note', 'gold_policy_hash', 'source_policy_hash')}
    meta['gold_snapshot_id'] = data.get('gold_snapshot_id')
    return {'meta': meta, 'datasets': datasets}


def _retailer_names(dim_retailer) -> dict:
    return {r['retailer_key']: r.get('retailer_name') for r in dim_retailer}


def _retailer_sources(dim_retailer) -> dict:
    """retailer_key -> source (spec `source` values: 'phucanh'/'cellphones')."""
    return {r['retailer_key']: r.get('source') for r in dim_retailer}


def _to_int_price(raw) -> int | None:
    """Parse a Gold price string ('114990000.0000') to an int VND, or None."""
    if raw is None:
        return None
    s = str(raw).strip()
    try:
        v = float(s)
    except ValueError:
        return None
    return int(round(v))


def build_load(sample: dict, registry_path: str | Path | None = None) -> dict:
    """Pure: sample -> {products, offers, attributes, parse_report, row_counts}."""
    ds = sample['datasets']
    meta = sample['meta']
    missing = [k for k in _REQUIRED if k not in ds]
    if missing:
        raise ValueError(f'Gold sample missing datasets: {missing}')
    parser = GoldSpecParser(registry_path)
    registry_version = parser.registry_version

    retailers = _retailer_names(ds['dim_retailer'])
    retailer_sources = _retailer_sources(ds['dim_retailer'])
    # product_key -> listing_key (dim_product.listing_id == product_listing.listing_key)
    listing_by_key = {r['listing_key']: r for r in ds['product_listing']}
    listing_by_product = {}
    for r in ds['product_listing']:
        listing_by_product.setdefault(r['product_key'], r['listing_key'])

    def _source_of(listing_key):
        rkey = (listing_by_key.get(listing_key) or {}).get('retailer_key')
        return retailer_sources.get(rkey)

    products: list[dict] = []
    for dp in ds['dim_product']:
        lkey = dp.get('listing_id') or listing_by_product.get(dp['product_key'])
        products.append({
            'product_key': dp['product_key'],
            'listing_key': lkey,
            'source': _source_of(lkey),
            'category_code': dp.get('category_code') or 'unknown',  # fail-loud: never guess
            'brand': dp.get('brand'),
            'name': dp.get('product_name') or dp.get('product_key'),
            'description': dp.get('description'),
            'image_url': dp.get('image_url'),
            'product_url': dp.get('product_url'),
            'is_active': bool(dp.get('is_active', True)),
            'gold_snapshot_id': meta.get('gold_snapshot_id'),
            'source_snapshot_id': meta.get('source_snapshot_id'),
            'observed_at': None,  # filled from offer below
            'registry_version': registry_version,
        })

    # current offers only (Gold already flags is_current; adapter keeps all,
    # marks `eligible` for the tool to filter)
    offers: list[dict] = []
    for fl in ds['fact_product_listing']:
        if not fl.get('is_current'):
            continue
        price_vnd = _to_int_price(fl.get('price'))
        eligible = (fl.get('price_status') == 'OK' and price_vnd and price_vnd > 0
                    and (fl.get('stock_quantity') or 0) > 0)
        lk = fl.get('listing_key')
        offers.append({
            'offer_id': fl.get('listing_observation_key') or f"{lk}:current",
            'product_key': fl['product_key'],
            'listing_key': lk,
            'retailer': retailers.get(listing_by_key.get(lk, {}).get('retailer_key'), None),
            'source': retailer_sources.get((listing_by_key.get(lk) or {}).get('retailer_key')),
            'currency': fl.get('currency', 'VND'),
            'price_vnd': price_vnd,
            'price_status': fl.get('price_status'),
            'stock_quantity': fl.get('stock_quantity'),
            'stock_status': fl.get('stock_status'),
            'condition': fl.get('condition'),
            # Conservative rule (DE A3, semantics of 0 pending): IN_STOCK only
            # when price is OK and stock > 0; tools filter on this flag unchanged.
            'availability_status': 'IN_STOCK' if eligible else 'OUT_OF_STOCK',
            'eligible': eligible,
            'observed_at': fl.get('observed_at'),
        })
    # product observed_at = max observed_at of its offers
    max_obs: dict = {}
    for o in offers:
        if o['observed_at']:
            max_obs[o['product_key']] = max(max_obs.get(o['product_key'], o['observed_at']), o['observed_at'])
    for p in products:
        p['observed_at'] = max_obs.get(p['product_key'])

    # attributes via the fail-closed parser (specs grouped per product AND source;
    # a product normally belongs to one retailer, but per-source parsing keeps
    # each name space correct if a dataset ever mixes them)
    product_source = {p['product_key']: p['source'] for p in products}
    product_category = {p['product_key']: p['category_code'] for p in products}
    spec_by_product: dict = {}
    for r in ds['fact_product_specification']:
        spec_by_product.setdefault(r['product_key'], []).append(r)
    attributes: list[dict] = []
    parse_report = {'ok': 0, 'ambiguous': 0, 'missing': 0, 'unparseable': 0,
                    'ambiguous_by_attribute': {}, 'attributes_parsed': 0}
    product_keys = set(product_source)
    for pk, rows in spec_by_product.items():
        if pk not in product_keys:
            continue
        by_source: dict = {}
        for r in rows:
            by_source.setdefault(r.get('source') or product_source.get(pk), []).append(r)
        for source, srows in by_source.items():
            out = parser.parse_product(source, srows, category=product_category.get(pk))
        for rec in out['records']:
            status = rec['value_status']
            parse_report[status] = parse_report.get(status, 0) + 1
            if status == 'ambiguous':
                parse_report['ambiguous_by_attribute'][rec['attribute']] = \
                    parse_report['ambiguous_by_attribute'].get(rec['attribute'], 0) + 1
            attributes.append({
                'product_key': pk,
                'source': source,
                'attribute': rec['attribute'],
                'value_num': (float(rec['value']) if isinstance(rec['value'], (int, float)) else None),
                'value_str': (None if isinstance(rec['value'], (int, float)) else (
                    str(rec['value']) if rec['value'] is not None else None)),
                'value_status': status,
                'raw_value': rec['raw_value'],
                'spec_names': rec['spec_names'],
                'registry_version': registry_version,
            })
    parse_report['attributes_parsed'] = len(attributes)

    row_counts = {'catalog_product': len(products), 'catalog_offer': len(offers),
                  'catalog_attribute': len(attributes)}
    return {'meta': meta, 'products': products, 'offers': offers,
            'attributes': attributes, 'parse_report': parse_report,
            'row_counts': row_counts, 'registry_version': registry_version}


_COPY_COLUMNS = {
    'catalog_product': ['product_key', 'listing_key', 'source', 'category_code', 'brand',
                       'name', 'description', 'image_url', 'product_url', 'is_active',
                       'gold_snapshot_id', 'source_snapshot_id', 'observed_at', 'registry_version'],
    'catalog_offer': ['offer_id', 'product_key', 'listing_key', 'retailer', 'currency',
                      'price_vnd', 'price_status', 'stock_quantity', 'stock_status',
                      'condition', 'availability_status', 'eligible', 'observed_at'],
    'catalog_attribute': ['product_key', 'source', 'attribute', 'value_num', 'value_str',
                          'value_status', 'raw_value', 'spec_names', 'registry_version'],
}


def _pg_array(values) -> str:
    """PostgreSQL array literal for text[] (COPY CSV carries array literals)."""
    if not values:
        return '{}'
    parts = []
    for v in values:
        v = str(v)
        if any(c in v for c in ',"\\{}'):
            v = '"' + v.replace('\\', '\\\\').replace('"', '""') + '"'
        parts.append(v)
    return '{' + ','.join(parts) + '}'


def _copy_cell(value, column: str) -> str:
    """One CSV cell: empty string = NULL (COPY CSV semantics), bools lower-case,
    text[] as a PG array literal. csv.writer handles the quoting/escaping."""
    if value is None:
        return ''
    if isinstance(value, bool):
        return 'true' if value else 'false'
    if column == 'spec_names':
        return _pg_array(value)
    return str(value)


def _rows_for_copy(rows: list[dict], table: str) -> str:
    import csv
    import io
    cols = _COPY_COLUMNS[table]
    buf = io.StringIO()
    writer = csv.writer(buf, lineterminator='\n')
    for row in rows:
        writer.writerow(_copy_cell(row[c], c) for c in cols)
    return buf.getvalue()


def _can_copy(cur) -> bool:
    """psycopg >=3 exposes COPY on the *cursor* (``Cursor.copy``), not the
    connection. Keep row-by-row INSERT for generic DB-API / offline fakes
    whose cursor lacks ``copy``."""
    return hasattr(cur, 'copy') and callable(getattr(cur, 'copy'))


def write_to_pg(conn, load: dict, apply_schema: bool = True) -> dict:
    """Full rebuild into the provided connection (one txn).

    Uses ``COPY`` (psycopg fast path, ~450k rows) when the connection
    supports it, otherwise falls back to row-by-row INSERT (keeps the
    offline fake-cursor tests). ``sync_run`` is a single INSERT with
    ``RETURNING run_id`` in both paths; the caller's connection stays open.
    """
    cur = conn.cursor()
    with conn.transaction():
        if apply_schema:
            cur.execute(_schema_sql())
        for table in ('catalog_attribute', 'catalog_offer', 'catalog_product'):
            cur.execute(f'DELETE FROM {table}')
        if _can_copy(cur):
            for table, rows in (('catalog_product', load['products']),
                                 ('catalog_offer', load['offers']),
                                 ('catalog_attribute', load['attributes'])):
                if not rows:
                    continue
                stmt = f"COPY {table} ({','.join(_COPY_COLUMNS[table])}) FROM STDIN WITH (FORMAT csv)"
                with cur.copy(stmt) as cp:
                    cp.write(_rows_for_copy(rows, table).encode('utf-8'))
        else:
            for p in load['products']:
                cur.execute(
                    """INSERT INTO catalog_product (product_key, listing_key, source, category_code,
                         brand, name, description, image_url, product_url, is_active,
                         gold_snapshot_id, source_snapshot_id, observed_at, registry_version)
                       VALUES (%(product_key)s,%(listing_key)s,%(source)s,%(category_code)s,
                         %(brand)s,%(name)s,%(description)s,%(image_url)s,%(product_url)s,
                         %(is_active)s,%(gold_snapshot_id)s,%(source_snapshot_id)s,
                         %(observed_at)s::timestamptz,%(registry_version)s)""", p)
            for o in load['offers']:
                cur.execute(
                    """INSERT INTO catalog_offer (offer_id, product_key, listing_key, retailer,
                         currency, price_vnd, price_status, stock_quantity, stock_status,
                         condition, availability_status, eligible, observed_at)
                       VALUES (%(offer_id)s,%(product_key)s,%(listing_key)s,%(retailer)s,
                         %(currency)s,%(price_vnd)s,%(price_status)s,%(stock_quantity)s,
                         %(stock_status)s,%(condition)s,%(availability_status)s,%(eligible)s,%(observed_at)s::timestamptz)""", o)
            for a in load['attributes']:
                cur.execute(
                    """INSERT INTO catalog_attribute (product_key, source, attribute, value_num,
                         value_str, value_status, raw_value, spec_names, registry_version)
                       VALUES (%(product_key)s,%(source)s,%(attribute)s,%(value_num)s,
                         %(value_str)s,%(value_status)s,%(raw_value)s,%(spec_names)s,
                         %(registry_version)s)""", a)
        cur.execute(
            """INSERT INTO sync_run (source_path, gold_snapshot_id, source_snapshot_id,
                 registry_version, row_counts, parse_report, finished_at)
               VALUES (%s,%s,%s,%s,%s::jsonb,%s::jsonb, now())
               RETURNING run_id""",
            (load['meta'].get('generated_from'), load['meta'].get('gold_snapshot_id'),
             load['meta'].get('source_snapshot_id'), load['registry_version'],
             json.dumps(load['row_counts']), json.dumps(load['parse_report'])))
        run_id = cur.fetchone()[0]
    return {'run_id': run_id, 'row_counts': load['row_counts'],
            'parse_report': load['parse_report']}


def run(dsn: str, sample_path: str | Path, print_report: bool = True,
        registry_path: str | Path | None = None) -> dict:
    """CLI entry: connect, load sample, build, write. Requires psycopg."""
    import psycopg
    conn = psycopg.connect(dsn, autocommit=False)
    try:
        load = build_load(load_sample(sample_path), registry_path=registry_path)
        result = write_to_pg(conn, load, apply_schema=True)
    finally:
        conn.close()
    if print_report:
        print(json.dumps({
            'run_id': result['run_id'],
            'row_counts': result['row_counts'],
            'parse_report': result['parse_report'],
        }, indent=2, ensure_ascii=False))
    return result


def main():
    import argparse
    import os
    parser = argparse.ArgumentParser(description='Sync a Gold AI sample JSON into the PostgreSQL serving store.')
    parser.add_argument('sample', help='Path to a gold_ai_recommendation_sample JSON export')
    parser.add_argument('--dsn', default=os.environ.get('GOLD_PG_DSN'),
                        help='PostgreSQL DSN (default: $GOLD_PG_DSN)')
    parser.add_argument('--registry', default=None,
                        help='Registry JSON to use for spec parsing (default: the registry '
                             'shipped with the job, i.e. the DE-approved version)')
    args = parser.parse_args()
    if not args.dsn:
        parser.error('No DSN: pass --dsn or set GOLD_PG_DSN')
    if args.registry:
        run(args.dsn, args.sample, registry_path=args.registry)
    else:
        run(args.dsn, args.sample)


if __name__ == '__main__':
    main()
