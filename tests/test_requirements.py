"""Regression cases for changing requirements, source-backed cards and config."""
from copy import deepcopy
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from shopping_workflow.agent import Advisor, Conversation
from shopping_workflow.config import load_env
from shopping_workflow.schemas.requirements import apply_patch, discovery_arguments, empty_requirements
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools
from test_advisor import PID, ScriptedModel, call, final


def update(**args):
    return call('update_requirements', **args)


def search(**args):
    return call('discover_products', category='laptop', **args)


class RequirementsTest(unittest.TestCase):
    def setUp(self):
        self.tools = ProductTools(FixtureCatalogRepository())

    def test_budget_change_preserves_ram_and_soft_intents(self):
        model = ScriptedModel(
            update(category='laptop', hard_constraints={'max_price_vnd': 20000000, 'min_ram_gb': 16}, soft_intents=['nhẹ']),
            search(), final(),
            update(hard_constraints={'max_price_vnd': 18000000}), search(), final(),
        )
        advisor, session = Advisor(model, self.tools), Conversation()
        first = advisor.respond('Laptop dưới 20 triệu, RAM 16 GB, ưu tiên nhẹ', session)
        second = advisor.respond('Giảm xuống 18 triệu', session)
        self.assertEqual('recommended', first['status'])
        self.assertEqual('recommended', second['status'])
        self.assertEqual({'max_price_vnd': 18000000, 'min_ram_gb': 16}, session.requirements['hard_constraints'])
        self.assertEqual(['nhẹ'], session.requirements['soft_intents'])
        self.assertEqual(2, session.requirements['revision'])
        self.assertTrue(all(p['offer']['price_vnd'] <= 18000000 for p in second['product_cards']))
        search_result = model.requests[-1][-1]['parts'][0]['functionResponse']['response']
        self.assertEqual(18000000, search_result['products'][0]['offer']['price_vnd'])

    def test_explicit_removal_and_soft_replacement(self):
        state = apply_patch(empty_requirements(), dict(category='laptop', hard_constraints={'max_price_vnd': 20000000, 'min_ram_gb': 16}, soft_intents=['nhẹ', 'pin']))
        result = apply_patch(state, dict(remove_hard_constraints=['max_price_vnd'], soft_intents=['pin']))
        self.assertEqual({'min_ram_gb': 16}, result['hard_constraints'])
        self.assertEqual(['pin'], result['soft_intents'])
        self.assertIn('max_price_vnd', state['hard_constraints'])

    def test_conflicting_patch_is_atomic_and_aliases_normalized(self):
        state = apply_patch(empty_requirements(), dict(category='laptop', hard_constraints={'equals_ram_gb': 16}))
        self.assertEqual({'ram_gb': 16}, state['hard_constraints'])
        snapshot = deepcopy(state)
        for bad in ({'hard_constraints': {'min_ram_gb': 32}},
                    {'hard_constraints': {'max_price_vnd': True}},
                    {'hard_constraints': {'ram_gb': 16}, 'remove_hard_constraints': ['equals_ram_gb']},
                    {'hard_constraints': {'ram_gb': 16, 'equals_ram_gb': 32}}):
            with self.assertRaises(ValueError):
                apply_patch(state, bad)
            self.assertEqual(snapshot, state)

    def test_discovery_must_not_relax_requirements(self):
        model = ScriptedModel(update(category='laptop', hard_constraints={'max_price_vnd': 18000000}),
                              search(hard_constraints={'max_price_vnd': 30000000}), search(), final())
        result = Advisor(model, self.tools).respond('Dưới 18 triệu')
        self.assertEqual('recommended', result['status'])
        error = model.requests[2][-1]['parts'][0]['functionResponse']['response']
        self.assertEqual('invalid_input', error['status'])
        self.assertIn('update_requirements', error['message'])
        self.assertEqual(18000000, result['product_cards'][0]['offer']['price_vnd'])

    def test_no_search_before_confirming_this_turn(self):
        model = ScriptedModel(search(), update(category='laptop'), search(), final())
        result = Advisor(model, self.tools).respond('Mua laptop')
        self.assertEqual('recommended', result['status'])
        self.assertEqual('invalid_input', model.requests[1][-1]['parts'][0]['functionResponse']['response']['status'])

    def test_requirement_change_invalidates_pool_and_evidence(self):
        model = ScriptedModel(update(category='laptop'), search(),
                              call('inspect_products', product_ids=[PID], intents=['pin']),
                              update(hard_constraints={'max_price_vnd': 1}), final())
        result = Advisor(model, self.tools, max_steps=5).respond('Tư vấn')
        self.assertEqual('step_limit', result['metadata']['error_code'])

    def test_malformed_requirement_args_are_retried_without_dropping_budget(self):
        model = ScriptedModel(
            update(category='laptop', hard_constraints=None),
            update(category='laptop', hard_constraints={'max_price_vnd': 25000000}),
            final(),
        )
        session = Conversation()

        result = Advisor(model, self.tools).respond('Mình cần laptop dưới 25 triệu', session)

        self.assertEqual('recommended', result['status'])
        self.assertEqual({'max_price_vnd': 25000000}, session.requirements['hard_constraints'])
        self.assertLessEqual(result['product_cards'][0]['offer']['price_vnd'], 25000000)
        error = model.requests[1][-1]['parts'][0]['functionResponse']['response']
        self.assertEqual('invalid_input', error['status'])
        self.assertIn('$.hard_constraints: expected object', error['message'])

    def test_malformed_requirement_args_stop_after_retry_limit(self):
        malformed = update(category='laptop', hard_constraints=None)
        model = ScriptedModel(malformed, malformed, malformed)
        session = Conversation()

        result = Advisor(model, self.tools).respond('Mình cần laptop dưới 25 triệu', session)

        self.assertEqual('clarification_needed', result['status'])
        self.assertEqual('INVALID_TOOL_CALL', result['metadata']['error_code'])
        self.assertIn('chuyển yêu cầu thành bộ lọc', result['answer'])
        self.assertEqual(empty_requirements(), session.requirements)
        self.assertEqual(3, len(model.requests))

    def test_failed_turn_does_not_commit_requirements(self):
        model = ScriptedModel(update(category='laptop', hard_constraints={'max_price_vnd': 18000000}))
        session = Conversation()
        result = Advisor(model, self.tools).respond('Mua laptop', session)
        self.assertEqual('model_unavailable', result['metadata']['error_code'])
        self.assertEqual(empty_requirements(), session.requirements)
        self.assertEqual([], session.messages)

    def test_wrong_weight_is_rejected_then_repaired(self):
        wrong = final()
        wrong['parts'][0]['functionCall']['args']['selected_products'][0]['reason'] = 'Trọng lượng 13 kg'
        correct = final()
        correct['parts'][0]['functionCall']['args']['selected_products'][0]['reason'] = 'Trọng lượng 1,3 kg'
        model = ScriptedModel(update(category='laptop'), search(), wrong, correct)
        result = Advisor(model, self.tools).respond('Tư vấn laptop')
        self.assertEqual('recommended', result['status'])
        self.assertEqual(1.3, result['product_cards'][0]['attributes']['weight_kg'])
        error = model.requests[3][-1]['parts'][0]['functionResponse']['response']
        self.assertIn('Weight', error['message'])
        result['product_cards'][0]['attributes']['weight_kg'] = 99
        self.assertEqual(1.3, self.tools.repository.get_products([PID])[0]['attributes']['weight_kg'])

    def test_no_match_requires_actual_empty_discovery(self):
        no_match = call('finish_response', status='no_match', answer='Không có', selected_products=[])
        model = ScriptedModel(update(category='laptop'), no_match, search(), final())
        self.assertEqual('recommended', Advisor(model, self.tools).respond('Tư vấn')['status'])
        model = ScriptedModel(update(category='laptop', hard_constraints={'max_price_vnd': 1}), search(), no_match)
        self.assertEqual('no_match', Advisor(model, self.tools).respond('Tư vấn')['status'])

    def test_new_session_is_isolated(self):
        a, b = Conversation(), Conversation()
        a.requirements['soft_intents'].append('nhẹ')
        self.assertEqual([], b.requirements['soft_intents'])

    def test_env_load_is_literal_and_environment_wins(self):
        with tempfile.TemporaryDirectory() as folder, patch.dict(os.environ, {'GEMINI_MODEL': 'already-set'}, clear=True):
            path = Path(folder) / '.env'
            path.write_text(
                '# comment\n'
                'GEMINI_API_KEY="$(do-not-execute)"\n'
                'GEMINI_MODEL=file-model\n'
                'GOLD_PG_DSN=postgresql://readonly:secret@db.example:5432/store\n'
                'UNRELATED=ignored\n'
            )
            load_env(path)
            self.assertEqual('$(do-not-execute)', os.environ['GEMINI_API_KEY'])
            self.assertEqual('already-set', os.environ['GEMINI_MODEL'])
            self.assertEqual(
                'postgresql://readonly:secret@db.example:5432/store',
                os.environ['GOLD_PG_DSN'],
            )
            self.assertNotIn('UNRELATED', os.environ)

    def test_bad_env_does_not_partially_change_environment(self):
        with tempfile.TemporaryDirectory() as folder, patch.dict(os.environ, {}, clear=True):
            path = Path(folder) / '.env'
            path.write_text('GEMINI_MODEL=test\nGEMINI_API_KEY="unclosed\n')
            with self.assertRaisesRegex(ValueError, 'line 2'):
                load_env(path)
            self.assertNotIn('GEMINI_MODEL', os.environ)


if __name__ == '__main__':
    unittest.main()


class CategoryAllowlistTest(unittest.TestCase):
    """update_requirements category enum follows retrieval.filters.CATEGORY_FIELDS."""

    def test_supported_category_accepted(self):
        state = apply_patch(empty_requirements(), {'category': 'wifi'})
        self.assertEqual(1, state['revision'])
        state = apply_patch(state, {'hard_constraints': {'min_speed_mbps': 100}})
        self.assertEqual({'min_speed_mbps': 100}, state['hard_constraints'])

    def test_unlisted_category_accepted_generic_fields_only(self):
        # Categories are data-driven; 'phone' is a valid category code, but
        # without a registry allowlist only generic filters are accepted.
        state = apply_patch(empty_requirements(), {'category': 'phone'})
        state = apply_patch(state, {'hard_constraints': {'max_price_vnd': 5_000_000}})
        self.assertEqual({'max_price_vnd': 5_000_000}, state['hard_constraints'])
        with self.assertRaises(ValueError):
            apply_patch(state, {'hard_constraints': {'min_ram_gb': 8}})

    def test_cross_category_constraint_rejected(self):
        state = apply_patch(empty_requirements(), {'category': 'wifi'})
        with self.assertRaises(ValueError):
            apply_patch(state, {'hard_constraints': {'min_ram_gb': 8}})

class CategoryResolverIntegrationTest(unittest.TestCase):
    def test_alias_is_canonicalized_before_discovery(self):
        state = apply_patch(empty_requirements(), {'category': 'máy tính xách tay'}, known_categories=['laptop'])
        self.assertEqual(state['category'], 'laptop')
        self.assertEqual(state['category_input'], 'máy tính xách tay')
        args = discovery_arguments({'category': 'laptop'}, state)
        self.assertEqual(args['category'], 'laptop')

    def test_unavailable_known_alias_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'not available'):
            apply_patch(empty_requirements(), {'category': 'màn hình'}, known_categories=['laptop'])

    def test_unknown_gold_code_remains_data_driven(self):
        state = apply_patch(empty_requirements(), {'category': 'televisions'}, known_categories=['televisions'])
        self.assertEqual(state['category'], 'televisions')
        self.assertNotIn('category_input', state)
