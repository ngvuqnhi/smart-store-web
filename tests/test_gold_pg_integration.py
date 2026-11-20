"""Live end-to-end: sync a Gold sample into PostgreSQL, read it back through
GoldPgRepository, and push the result through the real ProductTools.

Runs only when a database is reachable; otherwise the whole module is skipped
(keeps the offline suite green). Enable locally with:

    export GOLD_PG_DSN='postgresql://user:pass@localhost:5432/gold_serving'
    export GOLD_SAMPLE_PATH='.../ai_recommendation_laptops_sample_20261120.json'
    PYTHONPATH=src python -m unittest tests.test_gold_pg_integration -v

Requires the optional driver:  pip install -e '.[gold]'
"""
import importlib.util
import os
import tempfile
import unittest

HAS_PSYCOPG = importlib.util.find_spec('psycopg') is not None
DSN = os.environ.get('GOLD_PG_DSN')
SAMPLE = os.environ.get('GOLD_SAMPLE_PATH')
ENABLED = HAS_PSYCOPG and bool(DSN) and bool(SAMPLE)


@unittest.skipUnless(ENABLED, 'Set GOLD_PG_DSN + GOLD_SAMPLE_PATH and install [gold]')
class GoldPgIntegrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        import psycopg
        from shopping_workflow.gold.factory import build_gold_repository
        from shopping_workflow.gold.sync import write_to_pg, load_sample, build_load
        from shopping_workflow.tools import ProductTools

        cls.conn = psycopg.connect(DSN, autocommit=False)
        load = build_load(load_sample(SAMPLE))
        write_to_pg(cls.conn, load, apply_schema=True)
        cls.repo = build_gold_repository(DSN, autocommit=True)
        cls.tools = ProductTools(cls.repo)

    @classmethod
    def tearDownClass(cls):
        cls.repo.close()
        cls.conn.close()

    def test_repository_shape_and_eligibility(self):
        products = self.repo.list_products('laptop')
        self.assertGreater(len(products), 0)
        # fail-closed: no product should carry an invented numeric attribute;
        # every attribute value that surfaced is status='ok' in the store.
        for p in products:
            self.assertTrue(p['offers'])
            for attr, val in p['attributes'].items():
                self.assertIsNotNone(val)

    def test_discovery_respects_hard_constraints_on_real_data(self):
        result = self.tools.discover_products(
            'laptop', hard_constraints={'max_price_vnd': 20_000_000, 'min_ram_gb': 16},
            soft_intents=['nhẹ để đi học'], limit=10)
        self.assertEqual(result['status'], 'ok')
        for p in result['products']:
            self.assertLessEqual(p['offer']['price_vnd'], 20_000_000)
            self.assertGreaterEqual(p['attributes']['ram_gb'], 16)

    def test_inspection_uses_real_catalog_attributes(self):
        products = self.repo.list_products('laptop')
        pids = [p['product_id'] for p in products[:3]]
        details = self.tools.inspect_products(pids, intents=['pin'])
        self.assertEqual(details['status'], 'ok')
        # get_documents is deferred -> evidence empty, but details retained
        self.assertEqual(details['evidence'], [])


if __name__ == '__main__':
    unittest.main()
