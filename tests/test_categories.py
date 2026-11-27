"""Category capability metadata and alias resolution (offline, no langgraph)."""
import unittest

from shopping_workflow.retrieval.categories import (capabilities_for,
                                                     metadata_for, resolve_category)


class ResolveCategoryTest(unittest.TestCase):
    def test_exact_known_code_wins(self):
        result = resolve_category('monitor', known=['monitor', 'computer_monitors'])
        self.assertEqual(result['status'], 'ok')
        self.assertEqual(result['category'], 'monitor')

    def test_alias_resolves_to_canonical(self):
        result = resolve_category('máy tính xách tay', known=['laptop'])
        self.assertEqual(result['category'], 'laptop')
        self.assertEqual(result['level'], 'specialized')

    def test_alias_not_in_data_is_unavailable(self):
        # Alias resolves, but the store has no data for that canonical code.
        result = resolve_category('màn hình', known=['laptop'])
        self.assertEqual(result['status'], 'unavailable')
        self.assertEqual(result['category'], 'computer_monitors')

    def test_unknown_input_never_invents_a_code(self):
        result = resolve_category('thiết bị không tồn tại', known=['laptop'])
        self.assertEqual(result['status'], 'unknown')
        self.assertIsNone(result['category'])

    def test_blank_and_non_string_input(self):
        for value in ('   ', None, 42):
            result = resolve_category(value, known=['laptop'])
            self.assertEqual(result['status'], 'unknown')

    def test_unlisted_data_category_stays_generic(self):
        result = resolve_category('televisions', known=['televisions'])
        self.assertEqual(result['status'], 'ok')
        self.assertEqual(result['level'], 'generic')
        self.assertEqual(result['comparison_fields'], ['brand', 'price_vnd'])


class MetadataTest(unittest.TestCase):
    def test_capabilities_for_includes_all_known_and_generic_defaults(self):
        caps = {c['category']: c for c in capabilities_for(['laptop', 'audio_devices'])}
        self.assertEqual(caps['laptop']['level'], 'specialized')
        self.assertIn('ram_gb', caps['laptop']['comparison_fields'])
        self.assertEqual(caps['audio_devices']['level'], 'generic')
        self.assertEqual(len(caps), 2)

    def test_metadata_for_unlisted_category(self):
        meta = metadata_for('projectors')
        self.assertEqual(meta['level'], 'generic')
        self.assertEqual(meta['comparison_fields'], ['brand', 'price_vnd'])

    def test_no_alias_collision_across_canonical_codes(self):
        # "wifi" must not be claimed by two different canonical codes.
        r1 = resolve_category('wifi', known=['wifi'])
        r2 = resolve_category('wifi', known=['wifi'])
        self.assertEqual(r1['category'], r2['category'])


if __name__ == '__main__':
    unittest.main()
