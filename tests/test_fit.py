import unittest
from shopping_workflow.agent.fit import score_product, confidence

class FitTest(unittest.TestCase):
    def product(self, price=18000000, ram=16, weight=1.3):
        return {'product_id':'p1','attributes':{'ram_gb':ram,'weight_kg':weight},
                'offer':{'price_vnd':price,'currency':'VND','availability_status':'IN_STOCK'}}
    def req(self, **constraints):
        return {'category':'laptop','hard_constraints':constraints,'soft_intents':[], 'revision':1}
    def test_hard_constraint_is_gate(self):
        result=score_product(self.product(price=19000000), self.req(max_price_vnd=18000000))
        self.assertFalse(result['eligible']); self.assertIsNone(result['session_fit_score'])
    def test_eligible_score_has_breakdown(self):
        result=score_product(self.product(), self.req(max_price_vnd=20000000))
        self.assertTrue(result['eligible']); self.assertIn('hard_constraints', result['fit_breakdown'])
        self.assertGreaterEqual(result['session_fit_score'], 0); self.assertLessEqual(result['session_fit_score'], 100)
    def test_unknown_lowers_score(self):
        req=self.req(max_price_vnd=20000000); req['goals']=['battery']
        good=[{'product_id':'p1','criteria_assessment':[{'criterion':'battery','status':'satisfied','value':'10h','reason':'x','evidence_ids':['d']}]}]
        unknown=[{'product_id':'p1','criteria_assessment':[{'criterion':'battery','status':'unknown','value':None,'reason':'x','evidence_ids':[]}]}]
        self.assertGreater(score_product(self.product(),req,good)['session_fit_score'], score_product(self.product(),req,unknown)['session_fit_score'])
    def test_confidence_mentions_unknown(self):
        result=confidence([{'product_id':'p1','criteria_assessment':[{'criterion':'battery','status':'unknown','evidence_ids':[]}]}], {})
        self.assertEqual(result['confidence_level'],'low'); self.assertTrue(result['confidence_reasons'])
if __name__ == '__main__': unittest.main()
