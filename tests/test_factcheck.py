import unittest
from copy import deepcopy

from shopping_workflow.agent.factcheck import fact_check
from shopping_workflow.schemas.deliberation import DELIBERATION_SCHEMA
from shopping_workflow.schemas.validation import validate
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools


class FactCheckTest(unittest.TestCase):
    def setUp(self):
        products = ProductTools(FixtureCatalogRepository()).discover_products('laptop')['products']
        self.pool = {p['product_id']: p for p in products}
        self.requirements = {'category': 'laptop', 'hard_constraints': {}, 'soft_intents': [], 'revision': 1}
        self.evidence = {('fixture-laptop-code', 'fixture-laptop-code-review')}

    def response(self, **changes):
        response = {
            'status': 'recommended', 'answer': 'Dựa trên dữ liệu catalog.',
            'selected_products': [{'product_id': 'fixture-laptop-code', 'reason': 'Phù hợp',
                                  'evidence_ids': [], 'limitations': []}],
        }
        response.update(changes)
        return response

    def test_matched_fact_correct_is_accepted(self):
        fact_check(self.response(rationale={'matched_facts': [
            {'product_id': 'fixture-laptop-code', 'field': 'ram_gb', 'value': '16'}],
            'trade_offs': [], 'unknowns': []}), self.pool, set(), self.requirements)

    def test_matched_fact_wrong_value_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'differs'):
            fact_check(self.response(rationale={'matched_facts': [
                {'product_id': 'fixture-laptop-code', 'field': 'ram_gb', 'value': '32'}],
                'trade_offs': [], 'unknowns': []}), self.pool, set(), self.requirements)

    def test_matched_fact_of_other_product_is_rejected(self):
        with self.assertRaises(ValueError):
            fact_check(self.response(rationale={'matched_facts': [
                {'product_id': 'not-in-pool', 'field': 'ram_gb', 'value': '16'}],
                'trade_offs': [], 'unknowns': []}), self.pool, set(), self.requirements)

    def test_unknown_field_and_missing_field_are_distinct(self):
        fact_check(self.response(rationale={'matched_facts': [], 'trade_offs': [],
                                            'unknowns': [{'product_id': 'fixture-laptop-code',
                                                         'field': 'battery_wh'}]}),
                   self.pool, set(), self.requirements)
        with self.assertRaises(ValueError):
            fact_check(self.response(rationale={'matched_facts': [], 'trade_offs': [],
                                                'unknowns': [{'product_id': 'fixture-laptop-code',
                                                             'field': 'ram_gb'}]}),
                       self.pool, set(), self.requirements)

    def test_hard_constraint_violation_is_rejected(self):
        requirements = deepcopy(self.requirements)
        requirements['hard_constraints'] = {'max_price_vnd': 1}
        with self.assertRaises(ValueError):
            fact_check(self.response(), self.pool, set(), requirements)

    def test_evidence_wrong_product_or_unretrieved_is_rejected(self):
        response = self.response(selected_products=[{'product_id': 'fixture-laptop-code',
            'reason': 'Có căn cứ', 'evidence_ids': ['fixture-laptop-travel-review'], 'limitations': []}])
        with self.assertRaises(ValueError):
            fact_check(response, self.pool, self.evidence, self.requirements)

    def test_trade_off_does_not_create_a_fact(self):
        fact_check(self.response(rationale={'matched_facts': [], 'unknowns': [], 'trade_offs': [
            {'product_id': 'fixture-laptop-code', 'text': 'Có đánh đổi giữa trọng lượng và RAM.'}]}),
                   self.pool, set(), self.requirements)

    def test_deliberation_contract_and_grounding(self):
        deliberation = {
            'product_id': 'fixture-laptop-code',
            'matched_facts': [{'product_id': 'fixture-laptop-code', 'field': 'ram_gb', 'value': '16'}],
            'trade_offs': [{'product_id': 'fixture-laptop-code', 'text': 'Thiếu dữ liệu pin đo thực tế.'}],
            'unknowns': [{'product_id': 'fixture-laptop-code', 'field': 'battery_wh'}],
            'evidence_ids': ['fixture-laptop-code-review'],
            'confidence_notes': ['Catalog fact verified; battery remains unknown.'],
        }
        validate(deliberation, DELIBERATION_SCHEMA)
        fact_check(self.response(deliberation=deliberation), self.pool, self.evidence, self.requirements)

    def test_price_must_be_from_eligible_offer(self):
        with self.assertRaises(ValueError):
            fact_check(self.response(rationale={'matched_facts': [
                {'product_id': 'fixture-laptop-code', 'field': 'price_vnd', 'value': '1'}],
                'trade_offs': [], 'unknowns': []}), self.pool, set(), self.requirements)


if __name__ == '__main__':
    unittest.main()
