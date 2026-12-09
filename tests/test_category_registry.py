import unittest
from shopping_workflow.retrieval.registry import capability, comparison_fields, filter_fields, resolve, configured_intent_signals
from shopping_workflow.retrieval.readiness import build_readiness_report


class CategoryRegistryTest(unittest.TestCase):
    def test_laptop_inherits_compute_profile(self):
        spec = capability('laptop')
        self.assertIn('ram_gb', spec['comparison_fields'])
        self.assertIn('battery_wh', spec['comparison_fields'])
        self.assertIn('ram_gb', filter_fields('laptop'))

    def test_unknown_category_resolves_only_if_gold_knows_it(self):
        self.assertEqual('ok', resolve('laptop', ['laptop'])['status'])
        self.assertEqual('unavailable', resolve('camera', ['laptop'])['status'])

    def test_cross_alias_maps_to_real_gold_category(self):
        known = ['cameras', 'computer_monitors', 'computer_components', 'mobile_devices_and_tablets']
        self.assertEqual('cameras', resolve('camera', known)['category'])
        self.assertEqual('computer_monitors', resolve('monitor', known)['category'])
        self.assertEqual('computer_components', resolve('components', known)['category'])
        self.assertEqual('mobile_devices_and_tablets', resolve('tablet', known)['category'])

    def test_cross_alias_never_invents_a_missing_category(self):
        result = resolve('camera', ['laptop'])
        self.assertEqual('unavailable', result['status'])

    def test_missing_attributes_are_removed_from_comparison_only(self):
        self.assertNotIn('battery_wh', comparison_fields('laptop', {'ram_gb', 'weight_kg'}))
        self.assertIn('ram_gb', comparison_fields('laptop', {'ram_gb', 'weight_kg'}))

    def test_intent_signal_is_config_driven(self):
        signals = configured_intent_signals('laptop', 'ưu tiên máy nhẹ')
        self.assertTrue(any(item['field'] == 'weight_kg' for item in signals))

    def test_readiness_does_not_treat_missing_offers_as_incompatibility(self):
        result = build_readiness_report([
            {'category_code': 'ram', 'products': 105, 'active_products': 100, 'offers': 0, 'in_stock_offers': 0,
             'attributes': {'ram_gb': 90}},
            {'category_code': 'laptop', 'products': 10, 'active_products': 10, 'offers': 5, 'in_stock_offers': 3,
             'attributes': {'ram_gb': 9}},
        ])
        by_category = {item['category_code']: item for item in result}
        self.assertEqual('blocked_no_in_stock_offers', by_category['ram']['readiness'])
        self.assertEqual('needs_mapping', by_category['laptop']['readiness'])


if __name__ == '__main__': unittest.main()
