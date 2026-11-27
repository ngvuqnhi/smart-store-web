import unittest
from shopping_workflow.schemas.requirements import apply_patch, empty_requirements, discovery_arguments

class CategoryResolverIntegrationTest(unittest.TestCase):
    def test_alias_is_canonicalized_before_discovery(self):
        state = apply_patch(empty_requirements(), {'category': 'máy tính xách tay'}, known_categories=['laptop'])
        self.assertEqual(state['category'], 'laptop')
        self.assertEqual(state['category_input'], 'máy tính xách tay')
        self.assertEqual(discovery_arguments({'category': 'laptop'}, state)['category'], 'laptop')

    def test_unavailable_known_alias_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'not available'):
            apply_patch(empty_requirements(), {'category': 'màn hình'}, known_categories=['laptop'])

    def test_unknown_gold_code_remains_data_driven(self):
        state = apply_patch(empty_requirements(), {'category': 'televisions'}, known_categories=['televisions'])
        self.assertEqual(state['category'], 'televisions')
        self.assertNotIn('category_input', state)

if __name__ == '__main__':
    unittest.main()
