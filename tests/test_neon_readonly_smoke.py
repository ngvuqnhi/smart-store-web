"""Read-only Gate 1 smoke test for the Neon Gold serving store.

This module never calls the sync writer, DDL, INSERT, UPDATE, DELETE or
TRUNCATE. It is skipped unless GOLD_PG_DSN is set. Use a dedicated
ai_readonly DSN, not the gold_sync job credential.
"""
import importlib.util
import json
import os
import unittest

ENABLED = bool(os.environ.get("GOLD_PG_DSN")) and importlib.util.find_spec("psycopg") is not None
EXPECTED_RUN_ID = os.environ.get("NEON_EXPECTED_RUN_ID")
EXPECTED_PRODUCTS = os.environ.get("NEON_EXPECTED_PRODUCTS")
EXPECTED_OFFERS = os.environ.get("NEON_EXPECTED_OFFERS")
EXPECTED_ATTRIBUTES = os.environ.get("NEON_EXPECTED_ATTRIBUTES")


@unittest.skipUnless(ENABLED, "Set GOLD_PG_DSN and install the [gold] extra")
class NeonReadonlySmokeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        import psycopg
        from shopping_workflow.gold.pg_repository import GoldPgRepository
        from shopping_workflow.tools.catalog import ProductTools

        cls.conn = psycopg.connect(os.environ["GOLD_PG_DSN"], autocommit=True)
        cls.repo = GoldPgRepository(cls.conn)
        cls.tools = ProductTools(cls.repo)

    @classmethod
    def tearDownClass(cls):
        cls.repo.close()

    def test_identity_and_latest_sync_metadata(self):
        with self.conn.cursor() as cur:
            cur.execute("SELECT current_database(), current_user")
            database, user = cur.fetchone()
            self.assertTrue(database)
            self.assertTrue(user)
            cur.execute("""
                SELECT run_id, gold_snapshot_id, source_snapshot_id,
                       registry_version, row_counts, parse_report
                FROM sync_run ORDER BY run_id DESC LIMIT 1
            """)
            row = cur.fetchone()
        self.assertIsNotNone(row)
        run_id, gold_id, source_id, registry, row_counts, parse_report = row
        self.assertTrue(gold_id)
        self.assertTrue(source_id)
        self.assertEqual(str(registry), "20112026")
        if EXPECTED_RUN_ID:
            self.assertEqual(run_id, int(EXPECTED_RUN_ID))
        counts = self._json_value(row_counts)
        self.assertEqual(counts["catalog_product"], self._count("catalog_product"))
        self.assertEqual(counts["catalog_offer"], self._count("catalog_offer"))
        self.assertEqual(counts["catalog_attribute"], self._count("catalog_attribute"))
        report = self._json_value(parse_report)
        self.assertEqual(report["unparseable"], 0)
        self.assertEqual(sum(report[k] for k in ("ok", "missing", "ambiguous", "unparseable")), report["attributes_parsed"])

    def test_expected_full_catalog_counts_when_configured(self):
        expected = {"catalog_product": EXPECTED_PRODUCTS, "catalog_offer": EXPECTED_OFFERS, "catalog_attribute": EXPECTED_ATTRIBUTES}
        for table, value in expected.items():
            if value is not None:
                self.assertEqual(self._count(table), int(value), table)

    def test_category_inventory_and_repository_are_read_only(self):
        """Every active Gold category must be queryable without fixture fallback."""
        with self.conn.cursor() as cur:
            cur.execute("""
                SELECT category_code, COUNT(*)
                FROM catalog_product
                GROUP BY category_code
                ORDER BY category_code
            """)
            inventory = cur.fetchall()
        self.assertTrue(inventory)
        categories = self.repo.known_categories
        self.assertEqual(categories, [row[0] for row in inventory])
        for category, product_count in inventory:
            self.assertGreater(product_count, 0, category)
            products = self.repo.list_products(category)
            self.assertEqual(len(products), product_count, category)
            self.assertTrue(all(p["category"] == category for p in products))

    def test_repository_and_product_tools_read_real_data(self):
        categories = self.repo.known_categories
        self.assertTrue(categories)
        category = "laptop" if "laptop" in categories else categories[0]
        products = self.repo.list_products(category)
        self.assertTrue(products)
        self.assertTrue(all(p["category"] == category for p in products))
        result = self.tools.discover_products(category, hard_constraints={"max_price_vnd": 100_000_000}, limit=5)
        self.assertIn(result["status"], {"ok", "empty"})
        self.assertFalse(result["metadata"]["is_mock"])
        if result["products"]:
            product = result["products"][0]
            self.assertLessEqual(product["offer"]["price_vnd"], 100_000_000)
            inspected = self.tools.inspect_products([product["product_id"]])
            self.assertEqual(inspected["status"], "ok")
            self.assertEqual(inspected["products"][0]["product_id"], product["product_id"])

    def test_get_offers_read_only_on_real_data(self):
        """get_offers returns offers for a real product without fixture fallback."""
        categories = self.repo.known_categories
        self.assertTrue(categories)
        category = "laptop" if "laptop" in categories else categories[0]
        products = self.repo.list_products(category)
        eligible = [p for p in products if p["offers"]]
        self.assertTrue(eligible, f"no product with offers in category {category}")
        pid = eligible[0]["product_id"]
        result = self.tools.get_offers([pid])
        self.assertIn(result["status"], {"ok", "partial", "empty"})
        self.assertFalse(result["metadata"]["is_mock"])
        self.assertEqual(pid, result["products"][0]["product_id"])
        for offer in result["products"][0]["offers"]:
            self.assertEqual(offer["product_id"], pid)
            if offer.get("price_vnd") is not None and offer["price_vnd"] > 0:
                self.assertTrue(offer["price_valid"], f"VND price {offer['price_vnd']} must be valid")

    @staticmethod
    def _json_value(value):
        """Accept psycopg JSONB adaptation and text JSON drivers."""
        return value if isinstance(value, (dict, list)) else json.loads(value)

    def _count(self, table):
        self.assertIn(table, {"catalog_product", "catalog_offer", "catalog_attribute"})
        with self.conn.cursor() as cur:
            cur.execute(f"SELECT COUNT(*) FROM {table}")
            return cur.fetchone()[0]
