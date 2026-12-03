import unittest
from shopping_workflow.integrations.openrouter import _normalized_declarations


class OpenRouterSchemaTest(unittest.TestCase):
    def test_gemini_model_uses_wire_schema_trim(self):
        declarations = [{'name': 'x', 'parameters': {
            'type': 'object', 'properties': {'field': {'type': 'string', 'enum': [str(i) for i in range(20)]}}
        }}]
        trimmed = _normalized_declarations('google/gemini-3.8-flash', declarations)
        self.assertNotIn('enum', trimmed[0]['parameters']['properties']['field'])
        self.assertIn('enum', declarations[0]['parameters']['properties']['field'])

    def test_non_gemini_model_keeps_full_schema(self):
        declarations = [{'name': 'x', 'parameters': {'type': 'object', 'properties': {
            'field': {'type': 'string', 'enum': [str(i) for i in range(20)]}
        }}}]
        self.assertEqual(declarations, _normalized_declarations('anthropic/claude-haiku-4.5', declarations))


if __name__ == '__main__':
    unittest.main()
