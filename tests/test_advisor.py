import unittest
from copy import deepcopy
from unittest.mock import patch

from shopping_workflow.agent import Advisor, Conversation
from shopping_workflow.integrations.gemini import GeminiModel, ModelUnavailable
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools

PID = 'fixture-laptop-code'


def call(name, **args):
    return {'role': 'model', 'parts': [{'functionCall': {'name': name, 'args': args}, 'thoughtSignature': 'preserve-me'}]}


def final(pid=PID, docs=None):
    return call('finish_response', status='recommended', answer='Đề xuất dựa trên dữ liệu mẫu.',
                selected_products=[dict(product_id=pid, reason='Trong ngân sách', evidence_ids=docs or [], limitations=[])])


class ScriptedModel:
    def __init__(self, *responses):
        self.responses = iter(responses)
        self.requests = []

    def generate(self, messages, declarations, system_prompt):
        self.requests.append(deepcopy(messages))
        return next(self.responses)


class AdvisorTest(unittest.TestCase):
    def tools(self):
        return ProductTools(FixtureCatalogRepository())

    def test_search_inspect_finish_and_history(self):
        model = ScriptedModel(call('update_requirements', category='laptop', hard_constraints={'max_price_vnd': 20000000}),
                              call('discover_products', category='laptop', hard_constraints={'max_price_vnd': 20000000}),
                              call('inspect_products', product_ids=[PID], intents=['pin']),
                              final(docs=[PID+'-review']))
        session = Conversation()
        response = Advisor(model, self.tools()).respond('Laptop dưới 20 triệu, pin tốt', session)
        self.assertEqual('recommended', response['status'])
        self.assertTrue(response['metadata']['is_mock'])
        self.assertIn('DỮ LIỆU MẪU', response['answer'])
        self.assertEqual('preserve-me', model.requests[1][1]['parts'][0]['thoughtSignature'])
        self.assertTrue(session.messages)

    def test_invalid_tool_and_final_can_be_repaired(self):
        model = ScriptedModel(call('update_requirements', category='laptop'),
                              call('discover_products', category='laptop', limit=True),
                              call('discover_products', category='laptop'), final('invented'), final())
        result = Advisor(model, self.tools()).respond('Tư vấn')
        self.assertEqual('recommended', result['status'])
        self.assertEqual('invalid_input', model.requests[2][-1]['parts'][0]['functionResponse']['response']['status'])

    def test_cross_product_evidence_is_rejected(self):
        model = ScriptedModel(call('update_requirements', category='laptop'), call('discover_products', category='laptop'), final(docs=['other-document']))
        result = Advisor(model, self.tools(), max_steps=3).respond('Tư vấn')
        self.assertEqual('step_limit', result['metadata']['error_code'])

    def test_new_discovery_clears_previous_pool(self):
        model = ScriptedModel(call('update_requirements', category='laptop'), call('discover_products', category='laptop'),
                              call('update_requirements', hard_constraints={'max_price_vnd': 1}),
                              call('discover_products', category='laptop'), final())
        result = Advisor(model, self.tools(), max_steps=5).respond('Tư vấn')
        self.assertEqual('step_limit', result['metadata']['error_code'])

    def test_clarification_and_next_turn_require_fresh_search(self):
        model = ScriptedModel(call('finish_response', status='clarification_needed', answer='Ngân sách bao nhiêu?', selected_products=[]), final())
        session = Conversation()
        advisor = Advisor(model, self.tools(), max_steps=1)
        self.assertEqual('clarification_needed', advisor.respond('Mua laptop', session)['status'])
        previous = deepcopy(session.messages)
        self.assertEqual('step_limit', advisor.respond('20 triệu', session)['metadata']['error_code'])
        self.assertEqual(previous, session.messages)

    def test_unknown_tool_and_calls_are_bounded(self):
        model = ScriptedModel(call('delete_everything'), call('delete_everything'))
        self.assertEqual('tool_call_limit', Advisor(model, self.tools(), max_calls=1).respond('Hi')['metadata']['error_code'])

    def test_model_error_and_context_limit(self):
        session = Conversation()
        self.assertEqual('model_unavailable', Advisor(ScriptedModel(), self.tools()).respond('Hi', session)['metadata']['error_code'])
        self.assertEqual([], session.messages)
        self.assertEqual('context_limit', Advisor(ScriptedModel(), self.tools(), max_history_chars=1).respond('Hi')['metadata']['error_code'])

    def test_gemini_transport_uses_headers_and_preserves_content(self):
        import io
        import json
        content = call('discover_products', category='laptop')
        with patch('shopping_workflow.integrations.gemini.urlopen', return_value=io.BytesIO(json.dumps({'candidates': [{'content': content}]}).encode())) as request:
            result = GeminiModel(api_key='test-secret', model='test-model').generate([], [], 'system')
        self.assertEqual(content, result)
        self.assertNotIn('test-secret', request.call_args.args[0].full_url)
        self.assertEqual('test-secret', request.call_args.args[0].get_header('X-goog-api-key'))

    def test_langgraph_routes_tools_and_validation(self):
        model = ScriptedModel(call('update_requirements', category='laptop'), call('discover_products', category='laptop'), final('invented'), final())
        advisor = Advisor(model, self.tools())
        state = dict(messages=[{'role': 'user', 'parts': [{'text': 'Tư vấn'}]}],
                     pool={}, evidence=set(), calls=[], steps=0, calls_used=0,
                     response=None, completed=False, requirements={'category': '', 'hard_constraints': {}, 'soft_intents': [], 'revision': 0},
                     requirements_confirmed=False, discovery_status=None)
        updates = list(advisor.graph.stream(state, {'recursion_limit': 20}, stream_mode='updates'))
        route = [name for update in updates for name in update]
        self.assertEqual(['advisor', 'tools', 'advisor', 'tools', 'advisor', 'validate_response', 'advisor', 'validate_response'], route)
        self.assertTrue(updates[-1]['validate_response']['completed'])

    def test_mixed_finish_batch_is_rejected_and_repaired(self):
        mixed = call('discover_products', category='laptop')
        mixed['parts'].extend(final()['parts'])
        model = ScriptedModel(call('update_requirements', category='laptop'), mixed, final())
        response = Advisor(model, self.tools()).respond('Tư vấn')
        self.assertEqual('recommended', response['status'])
        results = model.requests[2][-1]['parts']
        self.assertEqual(2, len(results))
        self.assertEqual('invalid_input', results[1]['functionResponse']['response']['status'])

    def test_model_config_required(self):
        with patch.dict('os.environ', {}, clear=True), self.assertRaises(ValueError):
            GeminiModel()


if __name__ == '__main__':
    unittest.main()
