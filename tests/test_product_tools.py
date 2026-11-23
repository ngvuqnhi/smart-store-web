import json
import unittest

from shopping_workflow.tools import FixtureCatalogRepository, ProductTools
from shopping_workflow.schemas.tools import TOOL_SCHEMAS


class ProductToolsTest(unittest.TestCase):
    def setUp(self):
        self.tools = ProductTools(FixtureCatalogRepository())

    def test_hard_constraints_always_hold_and_soft_intents_do_not_exclude(self):
        result = self.tools.discover_products('laptop', {'min_ram_gb': 16, 'max_price_vnd': 20000000}, ['unmatched-intent'])
        self.assertEqual('ok', result['status'])
        self.assertEqual(2, len(result['products']))
        for p in result['products']:
            self.assertLessEqual(p['offer']['price_vnd'], 20000000)
            self.assertGreaterEqual(p['attributes']['ram_gb'], 16)
        self.assertTrue(result['metadata']['is_mock'])
        json.dumps(result, allow_nan=False)

    def test_relevance_is_applied_before_limit(self):
        result = self.tools.discover_products('laptop', soft_intents=['sang trọng'], limit=1)
        self.assertEqual('fixture-laptop-business', result['products'][0]['product_id'])
        self.assertTrue(result['metadata']['truncated'])

    def test_bad_arguments_and_conflicting_bounds(self):
        for constraints in ({'max_price_vnd': True}, {'unknown': 3}, {'min_ram_gb': 32, 'max_ram_gb': 16}, {'min_ram_gb': float('nan')}):
            self.assertEqual('invalid_input', self.tools.discover_products('laptop', constraints)['status'])
        self.assertEqual('invalid_input', self.tools.discover_products('laptop', soft_intents='pin')['status'])
        self.assertEqual('invalid_input', self.tools.discover_products('laptop', limit=True)['status'])
        self.assertEqual('invalid_input', self.tools.inspect_products([])['status'])

    def test_no_automatic_relaxation(self):
        self.assertEqual('empty', self.tools.discover_products('laptop', {'max_price_vnd': 1})['status'])

    def test_supported_category_is_accepted(self):
        # 'wifi' is in the filter allowlist even though the fixture catalog has
        # no wifi products: discovery must succeed with an empty pool (not
        # invalid_input), and category-specific fields must be honoured.
        result = self.tools.discover_products('wifi')
        self.assertEqual('empty', result['status'])
        self.assertEqual(0, result['metadata']['eligible_count'])
        result = self.tools.discover_products('wifi', {'equals_mesh_support': True,
                                                       'min_speed_mbps': 100})
        self.assertEqual('empty', result['status'])
        self.assertNotIn('INVALID_ARGUMENTS', result['metadata'].get('error_code', ''))

    def test_cross_category_fields_are_rejected(self):
        # Fail-closed: a wifi filter key must not be applied to laptops.
        for constraints in ({'min_speed_mbps': 100}, {'equals_wifi_generation': 2}):
            result = self.tools.discover_products('laptop', constraints)
            self.assertEqual('invalid_input', result['status'])
            self.assertIn('Unsupported filter for laptop', result['metadata']['message'])

    def test_unlisted_category_is_accepted_with_empty_pool(self):
        # Data-driven: a category the filter allowlist does not know is still
        # a valid category code (the serving store decides what has data);
        # discovery returns an empty pool, never invalid_input.
        result = self.tools.discover_products('phone')
        self.assertEqual('empty', result['status'])
        self.assertEqual(0, result['metadata']['eligible_count'])

    def test_generic_filters_allowed_for_unlisted_category(self):
        # price_vnd / brand work for every category; registry fields do not.
        self.assertEqual('empty', self.tools.discover_products('phone',
                       {'max_price_vnd': 30_000_000})['status'])
        result = self.tools.discover_products('phone', {'min_ram_gb': 16})
        self.assertEqual('invalid_input', result['status'])
        self.assertIn('no filter allowlist for this category',
                      result['metadata']['message'])

    def test_inspection_provenance_missing_and_unknown(self):
        result = self.tools.inspect_products(['fixture-laptop-code', 'unknown'], ['pin', 'zzzzzz'])
        self.assertEqual('partial', result['status'])
        self.assertEqual(['unknown'], result['metadata']['unknown_product_ids'])
        self.assertIn('zzzzzz', result['products'][0]['missing_evidence'])
        self.assertTrue(result['evidence'])
        for hit in result['evidence']:
            self.assertEqual('fixture-laptop-code', hit['product_id'])
            self.assertTrue(hit['is_mock'])
            self.assertIn('document_id', hit)
            self.assertIn('observed_at', hit)
        self.assertEqual('empty', self.tools.inspect_products(['unknown'])['status'])

    def test_repository_returns_copies_and_source_errors_are_sanitized(self):
        repo = FixtureCatalogRepository()
        repo.list_products('laptop')[0]['attributes']['ram_gb'] = 999
        self.assertEqual(8, repo.list_products('laptop')[0]['attributes']['ram_gb'])
        class Broken(FixtureCatalogRepository):
            def list_products(self, category):
                raise RuntimeError('private connection info')
        with self.assertLogs('shopping_workflow.tools.catalog', level='ERROR'):
            result = ProductTools(Broken()).discover_products('laptop')
        self.assertEqual('unavailable', result['status'])
        self.assertNotIn('private connection info', json.dumps(result))

    def test_tool_schemas_are_serializable(self):
        self.assertEqual(['discover_products', 'inspect_products'], [s['name'] for s in TOOL_SCHEMAS])
        json.dumps(TOOL_SCHEMAS, allow_nan=False)


if __name__ == '__main__':
    unittest.main()


class MultiCategoryFiltersTest(unittest.TestCase):
    """Draft-v2 filter allowlist: new-category fields accepted, fail-closed otherwise."""

    def setUp(self):
        self.tools = ProductTools(FixtureCatalogRepository())

    def test_monitor_fields_accepted(self):
        r = self.tools.discover_products('computer_monitors',
                                         {'min_refresh_hz': 144, 'equals_display_panel': 'IPS'})
        self.assertEqual('empty', r['status'])  # fixture has no monitor products, but valid
        r = self.tools.discover_products('computer_monitors', {'min_refresh_hz': -1})
        self.assertEqual('invalid_input', r['status'])

    def test_new_category_numeric_and_text_fields(self):
        r = self.tools.discover_products('office_equipment',
                                         {'equals_printer_type': 'Máy in laser đen trắng',
                                          'min_print_pages_min': 20, 'max_noise_db': 60})
        self.assertEqual('empty', r['status'])
        r = self.tools.discover_products('gaming_devices',
                                         {'equals_connection_type': 'Không dây', 'min_mouse_dpi': 1600})
        self.assertEqual('empty', r['status'])
        r = self.tools.discover_products('computer_components',
                                         {'min_ssd_read_mbs': 5000, 'equals_case_form_factor': 'Mid Tower'})
        self.assertEqual('empty', r['status'])

    def test_new_category_rejects_laptop_fields(self):
        for cat, field in [('computer_monitors', 'min_ram_gb'),
                           ('office_equipment', 'min_battery_wh'),
                           ('gaming_devices', 'min_wifi_generation')]:
            r = self.tools.discover_products(cat, {field: 1})
            self.assertEqual('invalid_input', r['status'], cat)
            self.assertIn('Unsupported filter', r['metadata']['message'])

    def test_new_category_text_field_rejects_range(self):
        r = self.tools.discover_products('computer_monitors', {'min_display_panel': 'IPS'})
        self.assertEqual('invalid_input', r['status'])  # text fields are equality-only
