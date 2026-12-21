import unittest
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools


class PoolSummaryTest(unittest.TestCase):
    def test_discovery_keeps_legacy_products_and_adds_summary(self):
        result = ProductTools(FixtureCatalogRepository()).discover_products(
            'laptop', {'max_price_vnd': 25_000_000}, ['nhẹ'], 5)
        self.assertEqual('ok', result['status'])
        self.assertLessEqual(len(result['products']), 5)
        self.assertIn('pool_summary', result)
        self.assertEqual(result['eligible_count'], result['pool_summary']['eligible_count'])
        self.assertIn('representatives', result)
        self.assertTrue(result['representatives'])
        self.assertTrue(all('product_id' in item and 'price_vnd' in item for item in result['representatives']))

    def test_empty_pool_has_safe_summary(self):
        result = ProductTools(FixtureCatalogRepository()).discover_products(
            'laptop', {'max_price_vnd': 1}, [], 5)
        self.assertEqual('empty', result['status'])
        self.assertEqual(0, result['pool_summary']['eligible_count'])
        self.assertEqual([], result['representatives'])


if __name__ == '__main__': unittest.main()
