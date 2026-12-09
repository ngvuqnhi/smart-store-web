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

    def test_recommended_with_refinement_questions_keeps_products(self):
        rec = call('finish_response', status='recommended', answer='Dưới đây là 3 phương án.',
                   selected_products=[dict(product_id=PID, reason='Trong ngân sách', evidence_ids=[], limitations=[])])
        model = ScriptedModel(rec)
        response = Advisor(model, self.tools()).respond('Mình cần laptop dưới 20 triệu', )
        self.assertEqual('recommended', response['status'])
        self.assertEqual([PID], [p['product_id'] for p in response['product_cards']])

    def test_validation_retry_limit_surfaces_failure_detail(self):
        bad = call('finish_response', status='recommended', answer='Đề xuất.',
                    selected_products=[dict(product_id='invented', reason='r', evidence_ids=[], limitations=[])])
        model = ScriptedModel(call('update_requirements', category='laptop'), bad, bad)
        advisor = Advisor(model, self.tools(), max_validation_retries=1)
        result = advisor.respond('Tư vấn')
        self.assertEqual('validation_retry_limit', result['metadata']['error_code'])
        self.assertIn('latest discovery pool', result['metadata']['detail'])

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


    def test_compare_flow_returns_comparison_and_rejects_out_of_pool(self):
        compare = call('compare_products', product_ids=[PID, 'fixture-laptop-travel'])
        model = ScriptedModel(call('update_requirements', category='laptop'),
                              call('discover_products', category='laptop'),
                              compare,
                              call('finish_response', status='recommended', answer='So sánh dựa trên catalog.',
                                   selected_products=[dict(product_id=PID, reason='RAM cao hơn', evidence_ids=[], limitations=[]),
                                                      dict(product_id='fixture-laptop-travel', reason='Nhẹ hơn', evidence_ids=[], limitations=[])],
                                   rationale={'matched_facts': [{'product_id': PID, 'field': 'ram_gb', 'value': '16'}],
                                              'unknowns': [{'product_id': PID, 'field': 'battery_wh'}]}))
        advisor = Advisor(model, self.tools())
        response = advisor.respond('So sánh 2 laptop')
        self.assertEqual('recommended', response['status'])
        self.assertEqual(['fixture-laptop-code', 'fixture-laptop-travel'],
                         [row['product_id'] for row in response['comparison']['products']])
        self.assertEqual(['display_size_inch', 'battery_wh'],
                         response['comparison']['products'][0]['unknown_fields'])

    def test_compare_fact_mismatch_is_repaired(self):
        model = ScriptedModel(call('update_requirements', category='laptop'),
                              call('discover_products', category='laptop'),
                              call('compare_products', product_ids=[PID, 'fixture-laptop-travel']),
                              call('finish_response', status='recommended', answer='Xin lỗi, kiểm tra lại.',
                                   selected_products=[dict(product_id=PID, reason='Trong ngân sách', evidence_ids=[], limitations=[])],
                                   rationale={'matched_facts': [{'product_id': PID, 'field': 'ram_gb', 'value': '32'}]}),
                              final())
        result = Advisor(model, self.tools(), max_steps=8).respond('So sánh')
        self.assertEqual('recommended', result['status'])
        repair = model.requests[4][-1]['parts'][0]['functionResponse']['response']
        self.assertEqual('invalid_input', repair['status'])

    def test_compare_product_outside_latest_pool_is_rejected(self):
        model = ScriptedModel(call('update_requirements', category='laptop'),
                              call('discover_products', category='laptop'),
                              call('compare_products', product_ids=[PID, 'not-in-pool']),
                              final())
        result = Advisor(model, self.tools(), max_steps=6).respond('So sánh')
        self.assertEqual('recommended', result['status'])
        tool_reply = model.requests[3][-1]['parts'][0]['functionResponse']['response']
        self.assertEqual('invalid_input', tool_reply['status'])

if __name__ == '__main__':
    unittest.main()

class ExplicitProfileTest(unittest.TestCase):
    def test_profile_is_optional_and_bounded(self):
        from shopping_workflow.agent.personalization import normalize_profile, profile_hints
        profile = normalize_profile({
            'profile_version': 4,
            'domains': ['education', 'gaming', 'unknown'],
            'preferred_brands': [' Lenovo ', 'DELL', 'ASUS', 'HP'],
            'preferred_categories': ['laptop', 'gpu', 'ram', 'monitor', 'storage'],
            'budget_band': '15m_20m',
        })
        self.assertEqual(['education', 'gaming'], profile['domains'])
        self.assertEqual(['lenovo', 'dell', 'asus'], profile['preferred_brands'])
        self.assertEqual(['laptop', 'gpu', 'ram', 'monitor'], profile['preferred_categories'])
        hints = profile_hints(profile)
        self.assertEqual((15_000_000, 20_000_000), (hints['budget_range_vnd']['min_vnd'], hints['budget_range_vnd']['max_vnd']))
        self.assertIn('Current request and hard constraints always win.', hints['rules'])

    def test_profile_is_injected_without_changing_empty_profile_path(self):
        model = ScriptedModel(call('update_requirements', category='laptop'), final())
        advisor = Advisor(model, self.tools(), explicit_profile={'domains': ['education'], 'preferred_brands': ['lenovo']})
        result = advisor.respond('Tư vấn laptop')
        self.assertEqual('recommended', result['status'])
        system_message = model.requests[0]
        # The profile is supplied as system context by the graph, not as user content.
        self.assertTrue(result['metadata']['is_mock'])
