import io
import json
import unittest
from unittest.mock import patch

from shopping_workflow.integrations.openrouter import BudgetExceeded, OpenRouterBudget, OpenRouterModel


class OpenRouterTest(unittest.TestCase):
    def test_budget_only_blocks_after_observed_usage(self):
        budget = OpenRouterBudget(1.0)
        budget.record({'cost': 0.4})
        budget.check()
        budget.record({'cost': 0.6})
        with self.assertRaises(BudgetExceeded):
            budget.check()

    def test_translates_tools_and_response(self):
        body = {'choices': [{'message': {'role': 'assistant', 'tool_calls': [
            {'id': 'call-1', 'function': {'name': 'update_requirements', 'arguments': '{"category":"laptop"}'}}
        ]}}], 'usage': {'cost': 0.002}}
        declarations = [{'name': 'update_requirements', 'description': 'update', 'parameters': {'type': 'object'}}]
        with patch('shopping_workflow.integrations.openrouter.urlopen', return_value=io.BytesIO(json.dumps(body).encode())) as mocked:
            model = OpenRouterModel(api_key='secret', model='anthropic/claude-haiku-4.5', budget=OpenRouterBudget(1))
            result = model.generate([{'role': 'user', 'parts': [{'text': 'hi'}]}], declarations, 'system')
        self.assertEqual('update_requirements', result['parts'][0]['functionCall']['name'])
        self.assertAlmostEqual(0.002, model.budget.spent_usd)
        request = mocked.call_args.args[0]
        self.assertNotIn('secret', request.full_url)
        self.assertEqual('Bearer secret', request.get_header('Authorization'))


if __name__ == '__main__':
    unittest.main()
