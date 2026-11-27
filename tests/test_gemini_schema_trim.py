"""The Gemini transport layer trims large schemas; ranges must survive.

A trimmed schema must always expose the min_/max_ variants of the common
fields, otherwise the model degrades ranges to equality and discovery
silently finds nothing (regression: price_vnd=25000000 instead of
max_price_vnd). Local validation still enforces the full contract.
"""
import unittest

from shopping_workflow.integrations.gemini import _gemini_schema
from shopping_workflow.schemas.tools import TOOL_SCHEMAS
from shopping_workflow.schemas.requirements import UPDATE_REQUIREMENTS, _CONSTRAINTS


def _trimmed_hard_constraints(declaration):
    return _gemini_schema(declaration['parameters'])['properties']['hard_constraints']['properties']


class GeminiSchemaTrimTest(unittest.TestCase):
    def test_required_range_keys_survive(self):
        disc = next(t for t in TOOL_SCHEMAS if t['name'] == 'discover_products')
        required = [k for k in ('max_price_vnd', 'min_ram_gb', 'min_storage_gb',
                                'min_display_size_inch', 'max_weight_kg',
                                'min_battery_wh') if k in _CONSTRAINTS]
        for declaration in (disc, UPDATE_REQUIREMENTS):
            trimmed = _trimmed_hard_constraints(declaration)
            for key in required:
                self.assertIn(key, trimmed, f'{key} missing from trimmed {declaration["name"]}')

    def test_no_orphan_range_without_siblings(self):
        """If a bare field (e.g. price_vnd) survives, min_/max_ variants that
        exist in the local schema must survive too."""
        disc = next(t for t in TOOL_SCHEMAS if t['name'] == 'discover_products')
        local = disc['parameters']['properties']['hard_constraints']['properties']
        trimmed = _trimmed_hard_constraints(disc)
        for key in trimmed:
            bare = key[4:] if key.startswith(('max_', 'min_')) else key
            for prefix in ('max_', 'min_'):
                candidate = prefix + bare
                if candidate in local:
                    self.assertIn(candidate, trimmed,
                                  f'{candidate} dropped while {bare} was kept')

    def test_local_contract_not_mutated(self):
        # Trimming happens on a copy: the module-level schema keeps full enum.
        self.assertEqual(len(UPDATE_REQUIREMENTS['parameters']['properties']
                             ['remove_hard_constraints']['items']['enum']), len(_CONSTRAINTS))


if __name__ == '__main__':
    unittest.main()
