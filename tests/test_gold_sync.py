"""Gold sample -> load builder: pure, offline, no DB.

Uses a small synthetic sample (keeps the repo light); when
GOLD_SAMPLE_PATH points at a real export, the same checks run on it.
"""
import os
import unittest

from shopping_workflow.gold.sync import build_load, load_sample, write_to_pg

def sample_dict(sample: dict) -> dict:
    """build_load expects {'meta':..., 'datasets':...}; a raw export dict has them flat."""
    meta_keys = ('export_type', 'source_gold_table', 'source_snapshot_id',
                 'generated_from', 'note', 'gold_policy_hash', 'source_policy_hash',
                 'gold_snapshot_id')
    meta = {k: sample.get(k) for k in meta_keys if k in sample}
    return {'meta': meta, 'datasets': sample['datasets']}

SMALL = {
    'export_type': 'gold_ai_recommendation_sample',
    'source_snapshot_id': 1,
    'gold_snapshot_id': 99,
    'generated_from': 'test',
    'datasets': {
        'dim_product': [
            {'product_key': 'p1', 'product_name': 'L1', 'brand': 'A', 'category_code': 'laptop',
             'listing_id': 'l1', 'is_active': True, 'is_current': True,
             'description': 'd1', 'image_url': None, 'product_url': None},
            {'product_key': 'p2', 'product_name': 'L2', 'brand': 'B', 'category_code': 'laptop',
             'listing_id': 'l2', 'is_active': False, 'is_current': True,
             'description': 'd2', 'image_url': None, 'product_url': None},
        ],
        'product_listing': [
            {'listing_key': 'l1', 'listing_id': 'l1', 'product_key': 'p1', 'retailer_key': 'r1'},
            {'listing_key': 'l2', 'listing_id': 'l2', 'product_key': 'p2', 'retailer_key': 'r2'},
        ],
        'fact_product_listing': [
            {'product_key': 'p1', 'listing_key': 'l1', 'is_current': True, 'price': '10000000.0000',
             'price_status': 'OK', 'stock_quantity': 3, 'stock_status': 'REPORTED',
             'currency': 'VND', 'condition': 'New', 'observed_at': '2026-11-01 10:00:00',
             'listing_observation_key': 'o1'},
            {'product_key': 'p2', 'listing_key': 'l2', 'is_current': True, 'price': '0.0000',
             'price_status': 'ZERO', 'stock_quantity': 0, 'stock_status': 'REPORTED',
             'currency': 'VND', 'condition': 'New', 'observed_at': '2026-11-01 10:00:00',
             'listing_observation_key': 'o2'},
            {'product_key': 'p1', 'listing_key': 'l1', 'is_current': False, 'price': '9000000.0000',
             'price_status': 'OK', 'stock_quantity': 5, 'stock_status': 'REPORTED',
             'currency': 'VND', 'condition': 'New', 'observed_at': '2026-10-01 10:00:00',
             'listing_observation_key': 'o1h'},
        ],
        'fact_product_specification': [
            {'product_key': 'p1', 'spec_name': 'laptop_ram', 'normalized_value': '16GB',
             'raw_value': '16GB', 'source': 'cellphones', 'value_type': 'string', 'spec_unit': None},
            {'product_key': 'p1', 'spec_name': 'product_weight', 'normalized_value': '1.4 kg',
             'raw_value': '1.4 kg', 'source': 'cellphones', 'value_type': 'string', 'spec_unit': None},
        ],
        'dim_retailer': [
            {'retailer_key': 'r1', 'retailer_name': 'cellphones', 'source': 'cellphones'},
            {'retailer_key': 'r2', 'retailer_name': 'phucanh', 'source': 'phucanh'},
        ],
    },
}


class FakePgCursor:
    def __init__(self, conn):
        self.conn = conn
        self.run_id = None

    def execute(self, sql, params=None):
        if self.conn.closed:
            raise RuntimeError('query attempted after connection was closed')
        if 'INSERT INTO sync_run' in sql:
            self.run_id = 17

    def fetchone(self):
        return (self.run_id,)


class FakeTransaction:
    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        return False


class FakePgConnection:
    def __init__(self):
        self.closed = False
        self._cursor = FakePgCursor(self)

    def cursor(self):
        return self._cursor

    def transaction(self):
        return FakeTransaction()

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        self.closed = True
        return False


class WriteToPgTest(unittest.TestCase):
    def test_write_keeps_provided_connection_open(self):
        conn = FakePgConnection()
        load = {
            'meta': {},
            'products': [],
            'offers': [],
            'attributes': [],
            'row_counts': {},
            'parse_report': {},
            'registry_version': 'test',
        }

        result = write_to_pg(conn, load, apply_schema=False)

        self.assertEqual(result['run_id'], 17)
        self.assertFalse(conn.closed)


class BuildLoadTest(unittest.TestCase):
    def setUp(self):
        self.load = build_load(sample_dict(SMALL))

    def test_row_counts(self):
        self.assertEqual(self.load['row_counts'], {'catalog_product': 2, 'catalog_offer': 2,
                                                    'catalog_attribute': 2})

    def test_only_current_offers(self):
        # history listing (is_current=False) must not create an offer row
        self.assertEqual({o['offer_id'] for o in self.load['offers']}, {'o1', 'o2'})

    def test_eligibility_is_conservative(self):
        by_pk = {o['product_key']: o for o in self.load['offers']}
        self.assertTrue(by_pk['p1']['eligible'])
        self.assertEqual(by_pk['p1']['availability_status'], 'IN_STOCK')
        self.assertFalse(by_pk['p2']['eligible'])
        self.assertEqual(by_pk['p2']['availability_status'], 'OUT_OF_STOCK')

    def test_price_parsed_to_int_vnd(self):
        by_pk = {o['product_key']: o for o in self.load['offers']}
        self.assertEqual(by_pk['p1']['price_vnd'], 10_000_000)
        self.assertEqual(by_pk['p2']['price_vnd'], 0)

    def test_attributes_fail_closed(self):
        attrs = {a['attribute']: a for a in self.load['attributes']}
        self.assertEqual(attrs['ram_gb']['value_num'], 16)
        self.assertEqual(attrs['ram_gb']['value_status'], 'ok')
        self.assertEqual(attrs['weight_kg']['value_num'], 1.4)
        self.assertEqual(attrs['weight_kg']['source'], 'cellphones')
        # p2 has no spec rows at all -> no attribute records (fail-closed: absence is not a value)
        self.assertTrue(all(a['product_key'] == 'p1' for a in self.load['attributes']))

    def test_source_resolution_via_retailer(self):
        by_pk = {p['product_key']: p for p in self.load['products']}
        self.assertEqual(by_pk['p1']['source'], 'cellphones')
        self.assertEqual(by_pk['p2']['source'], 'phucanh')

    def test_observed_at_is_max_per_product(self):
        by_pk = {p['product_key']: p for p in self.load['products']}
        self.assertEqual(by_pk['p1']['observed_at'], '2026-11-01 10:00:00')

    def test_load_sample_rejects_missing_datasets(self):
        with self.assertRaises(ValueError):
            build_load(sample_dict({'datasets': {}}))


class RealSampleTest(unittest.TestCase):
    """Runs only when GOLD_SAMPLE_PATH points at a real Gold export."""

    def setUp(self):
        path = os.environ.get('GOLD_SAMPLE_PATH')
        if not path:
            self.skipTest('GOLD_SAMPLE_PATH not set')
        self.load = build_load(load_sample(path))  # path -> dict -> build via sample_dict
        self.load = build_load(sample_dict(load_sample(path)))

    def test_sample_scale_and_eligibility(self):
        rc = self.load['row_counts']
        self.assertGreaterEqual(rc['catalog_product'], 50)
        eligible = sum(1 for o in self.load['offers'] if o['eligible'])
        self.assertLess(eligible, len(self.load['offers']))
        # fail-closed: no ok/ambiguous attribute may have None value_num+value_str for numeric
        for a in self.load['attributes']:
            if a['value_status'] == 'ok':
                self.assertIsNotNone(a['value_num'] if a['value_num'] is not None else a['value_str'])


if __name__ == '__main__':
    unittest.main()


class FakeCopyWriter:
    """psycopg-3 COPY writer: the cursor's .copy(sql) is a context manager that
    accumulates .write(data) and records (sql, csv) on exit."""

    def __init__(self, copies, sql):
        self.copies = copies
        self.sql = sql
        self.data = b''

    def write(self, data):
        self.data += data

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.copies.append((self.sql, self.data.decode('utf-8')))
        return False


class FakeCopyConn:
    """Fake psycopg-3-shaped connection whose *cursor* exposes .copy() -> the
    COPY fast path."""

    def __init__(self):
        self.copies = []  # (sql, csv-text)
        self.run_id = 21
        self.closed = False
        self._cursor = FakeCopyCursor(self)

    def cursor(self):
        return self._cursor

    def transaction(self):
        return FakeTransaction()


class FakeCopyCursor:
    def __init__(self, conn):
        self.conn = conn

    def execute(self, sql, params=None):
        if 'INSERT INTO sync_run' in sql:
            self.run_id_set = True

    def fetchone(self):
        return (self.conn.run_id,)

    def copy(self, sql):
        return FakeCopyWriter(self.conn.copies, sql)


class CopyFastPathTest(unittest.TestCase):
    """write_to_pg takes the psycopg-3 COPY fast path when available."""

    def test_copy_used_and_cells_round_trip(self):
        import csv as _csv
        import io as _io
        from shopping_workflow.gold.sync import _copy_cell, _pg_array

        load = build_load(sample_dict(SMALL))
        load['attributes'].append({
            'product_key': 'p9', 'source': 'phucanh', 'attribute': 'x',
            'value_num': None, 'value_str': 'a,"b",c', 'value_status': 'ok',
            'raw_value': None, 'spec_names': ['A, B', 'C"D'], 'registry_version': 't'})
        conn = FakeCopyConn()
        result = write_to_pg(conn, load, apply_schema=False)

        tables = [sql.split()[1] for sql, _ in conn.copies]
        self.assertEqual(tables, ['catalog_product', 'catalog_offer', 'catalog_attribute'])
        self.assertEqual(result['run_id'], 21)
        self.assertFalse(conn.closed)
        attr_sql, attr_csv = conn.copies[2]
        self.assertTrue(attr_sql.startswith(
            'COPY catalog_attribute (product_key,source,attribute,value_num,'))
        rows = [r for r in attr_csv.split('\n') if r]
        self.assertEqual(len(rows), len(load['attributes']))
        # tricky row: csv-quoted cells parse back to the exact expected values
        tricky = [r for r in rows if r.startswith('p9,')][0]
        back = next(_csv.reader(_io.StringIO(tricky)))
        self.assertEqual(back[4], 'a,"b",c')        # value_str round-trip
        self.assertEqual(back[7], _pg_array(['A, B', 'C"D']))  # spec_names
        # helper-level invariants
        self.assertEqual(_pg_array([]), '{}')
        self.assertEqual(_pg_array(['x']), '{x}')
        self.assertEqual(_pg_array(['C"D']), '{\"C""D\"}'.replace('\\', ''))
        self.assertEqual(_copy_cell(None, 'brand'), '')
        self.assertEqual(_copy_cell(True, 'is_active'), 'true')
        self.assertEqual(_copy_cell(5.5, 'value_num'), '5.5')

    def test_insert_fallback_when_copy_unavailable(self):
        load = build_load(sample_dict(SMALL))
        conn = FakePgConnection()  # no .copy() attribute -> INSERT path
        result = write_to_pg(conn, load, apply_schema=False)
        self.assertEqual(result['run_id'], 17)
        self.assertFalse(conn.closed)
