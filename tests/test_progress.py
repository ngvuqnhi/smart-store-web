import unittest
from shopping_workflow.agent.progress import public_progress


class ProgressTest(unittest.TestCase):
    def test_progress_is_safe_and_deduplicated(self):
        result = public_progress([
            {'name': 'update_requirements'},
            {'name': 'discover_products'},
            {'name': 'discover_products'},
            {'name': 'finish_response'},
        ])
        self.assertEqual(['requirements', 'discovery', 'answer'], [item['step'] for item in result])
        self.assertNotIn('model', result[0])
        self.assertTrue(all(set(item) == {'step', 'label', 'status'} for item in result))

    def test_success_metadata_does_not_include_debug_fields(self):
        # Public progress deliberately has no model/tool internals.
        result = public_progress([{'name': 'finish_response'}])
        self.assertNotIn('tool_trace', result[0])
        self.assertNotIn('previous_validation_error', result[0])


if __name__ == '__main__':
    unittest.main()
