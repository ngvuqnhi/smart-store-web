import unittest
from shopping_workflow.integrations.openrouter import _to_openai_messages


class OpenRouterMessageIdTest(unittest.TestCase):
    def test_repeated_tool_names_have_distinct_pairs(self):
        messages = [
            {'role': 'model', 'parts': [{'functionCall': {'name': 'update_requirements', 'args': {}}}]},
            {'role': 'user', 'parts': [{'functionResponse': {'name': 'update_requirements', 'response': {'status': 'ok'}}}]},
            {'role': 'model', 'parts': [{'functionCall': {'name': 'update_requirements', 'args': {}}}]},
            {'role': 'user', 'parts': [{'functionResponse': {'name': 'update_requirements', 'response': {'status': 'ok'}}}]},
        ]
        converted = _to_openai_messages(messages)
        call_ids = [c['id'] for m in converted if m.get('role') == 'assistant' for c in m.get('tool_calls', [])]
        result_ids = [m['tool_call_id'] for m in converted if m.get('role') == 'tool']
        self.assertEqual(call_ids, result_ids)
        self.assertEqual(2, len(set(call_ids)))


if __name__ == '__main__':
    unittest.main()
