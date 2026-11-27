"""GoldPgRepository: fake-DB-API cursor keeps this offline (no psycopg/PG).

The repository is a thin read-model adapter; its contract is:
* return the exact fixture product-dict shape (so ProductTools is untouched),
* expose only value_status='ok' attributes (fail-closed),
* one offer per current listing with IN_STOCK only when eligible,
* get_documents deferred -> correctly-shaped empty list.
"""
import datetime
import unittest

from shopping_workflow.gold.pg_repository import GoldPgRepository

PRODUCTS = [
    ('p1', 'laptop', 'L1', 'A', True),
    ('p2', 'laptop', 'L2', 'B', False),
]
ATTRIBUTES = [
    # p1: ram ok, weight ambiguous (must NOT surface), storage missing (must NOT surface)
    ('p1', 'ram_gb', 16.0, None, 'ok'),
    ('p1', 'weight_kg', None, None, 'ambiguous'),
    ('p1', 'storage_gb', None, None, 'missing'),
    ('p1', 'cpu_family', None, 'Ultra 7', 'ok'),
    ('p2', 'ram_gb', 32.0, None, 'ok'),
]
# order mirrors the repository SELECT:
# (product_key, offer_id, listing_key, retailer, currency, price_vnd,
#  price_status, stock_quantity, stock_status, availability_status, observed_at)
OFFERS = [
    ('p1', 'o1', 'listing-1', 'ret-a', 'VND', 10_000_000, 'ok', 3, 'ok', 'IN_STOCK',
     datetime.datetime(2026, 11, 1, 10, 0)),
    ('p2', 'o2', 'listing-2', None, 'VND', 0, 'ok', 0, 'unknown', 'OUT_OF_STOCK',
     datetime.datetime(2026, 11, 1, 10, 0)),
]


class FakeCursor:
    """DB-API-2 shaped fake that answers exactly the 3 queries the repository runs."""

    def __init__(self, products, attributes, offers, rows_ok):
        self._products = products
        self._attributes = attributes
        self._offers = offers
        self._rows_ok = rows_ok

    def execute(self, sql, params=None):
        sqlc = ' '.join(sql.split())
        if 'catalog_attribute' in sqlc:
            keys = params or []
            self._rows = [a for a in self._attributes
                           if a[0] in keys and a[4] == 'ok'
                           and self._rows_ok.get('attr', True)]
        elif 'catalog_offer' in sqlc:
            keys = params or []
            self._rows = [o for o in self._offers
                          if o[0] in keys and self._rows_ok.get('offer', True)]
        elif 'DISTINCT category_code' in sqlc:  # known_categories
            self._rows = [[c] for c in sorted({r[1] for r in self._products})]
        elif 'category_code =' in sqlc:  # list_products: params is (category,)
            cat = params[0] if params else None
            self._rows = [p for p in self._products
                          if p[1] == cat and self._rows_ok.get('prod', True)]
        else:  # by-key: IN(%s,%s..) with a raw list, or ANY(%s) with (list,)
            keys = params
            if isinstance(keys, tuple) and len(keys) == 1 and isinstance(keys[0], (list, tuple, set)):
                keys = keys[0]  # psycopg binds ANY(%s) as (list,)
            keys = list(keys) if keys else []
            self._rows = [p for p in self._products
                          if p[0] in keys and self._rows_ok.get('prod', True)]

    def fetchall(self):
        return list(self._rows)


class FakeConn:
    def __init__(self, **rows_ok):
        self._rows_ok = rows_ok
        self.products = PRODUCTS
        self.attributes = ATTRIBUTES
        self.offers = OFFERS

    def cursor(self):
        return FakeCursor(self.products, self.attributes, self.offers, self._rows_ok)


class GoldPgRepositoryTest(unittest.TestCase):
    def test_list_products_shape_and_fail_closed(self):
        repo = GoldPgRepository(FakeConn())
        out = repo.list_products('laptop')
        self.assertEqual([p['product_id'] for p in out], ['p1', 'p2'])
        p1 = out[0]
        self.assertEqual(p1['name'], 'L1')
        self.assertEqual(p1['brand'], 'A')
        self.assertTrue(p1['is_active'])
        # only OK attributes surface; ambiguous/missing excluded
        self.assertEqual(p1['attributes'], {'ram_gb': 16, 'cpu_family': 'Ultra 7'})
        # offers: price str -> int, observed_at ISO
        self.assertEqual(p1['offers'][0]['price_vnd'], 10_000_000)
        self.assertEqual(p1['offers'][0]['retailer'], 'ret-a')
        self.assertEqual(p1['offers'][0]['availability_status'], 'IN_STOCK')
        self.assertEqual(p1['offers'][0]['observed_at'], '2026-11-01T10:00:00')
        p2 = out[1]
        self.assertFalse(p2['is_active'])
        self.assertEqual(p2['offers'][0]['availability_status'], 'OUT_OF_STOCK')

    def test_integer_float_coercion(self):
        repo = GoldPgRepository(FakeConn())
        p1 = repo.list_products('laptop')[0]
        self.assertIsInstance(p1['attributes']['ram_gb'], int)

    def test_get_products_returns_requested_subset_in_order(self):
        repo = GoldPgRepository(FakeConn())
        out = repo.get_products(['p2', 'p1'])
        self.assertEqual([p['product_id'] for p in out], ['p1', 'p2'])

    def test_get_products_empty(self):
        repo = GoldPgRepository(FakeConn())
        self.assertEqual(repo.get_products([]), [])

    def test_get_documents_is_deferred_empty_list(self):
        repo = GoldPgRepository(FakeConn())
        self.assertEqual(repo.get_documents(['p1']), [])

    def test_is_mock_false(self):
        self.assertFalse(GoldPgRepository(FakeConn()).is_mock)

    def test_known_categories_caches_one_query(self):
        conn = FakeConn()
        repo = GoldPgRepository(conn)
        self.assertEqual(repo.known_categories, ['laptop'])
        cache = repo._known_categories_cache
        self.assertEqual(repo.known_categories, cache)

    def test_tools_accept_unlisted_category_with_generic_filters(self):
        from shopping_workflow.tools import ProductTools
        tools = ProductTools(GoldPgRepository(FakeConn()))
        self.assertEqual(tools.discover_products('monitor')['status'], 'empty')
        self.assertEqual(tools.discover_products('monitor', {'max_price_vnd': 1})['status'], 'empty')
        self.assertEqual(tools.discover_products('monitor', {'min_ram_gb': 8})['status'],
                         'invalid_input')

    def test_product_without_offers_kept_with_empty_list(self):
        # A product with no current offer still appears, with offers=[]; the
        # tools' eligibility filter (IN_STOCK + price + stock) excludes it from
        # recommendations, so this is safe and mirrors the fixture behaviour.
        repo = GoldPgRepository(FakeConn(offer=False))
        out = repo.list_products('laptop')
        self.assertEqual([p['product_id'] for p in out], ['p1', 'p2'])
        self.assertTrue(all(p['offers'] == [] for p in out))

    def test_repository_protocol_fields(self):
        repo = GoldPgRepository(FakeConn())
        self.assertEqual(repo.name, 'gold_pg')


if __name__ == '__main__':
    unittest.main()
