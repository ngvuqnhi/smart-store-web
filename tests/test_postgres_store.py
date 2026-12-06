import unittest

from shopping_workflow.api.postgres_store import PostgresSessionStore


class PostgresStoreContractTest(unittest.TestCase):
    def test_requires_dsn(self):
        with self.assertRaises(ValueError):
            PostgresSessionStore('')

    def test_schema_contains_only_application_tables(self):
        from shopping_workflow.api.postgres_store import SCHEMA_SQL
        self.assertIn('app_sessions', SCHEMA_SQL)
        self.assertIn('app_turns', SCHEMA_SQL)
        self.assertNotIn('catalog_product', SCHEMA_SQL)
        self.assertNotIn('gold_serving', SCHEMA_SQL)


if __name__ == '__main__':
    unittest.main()
