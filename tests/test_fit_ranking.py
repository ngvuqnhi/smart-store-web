import unittest
from shopping_workflow.agent.fit import score_product


class FitRankingTest(unittest.TestCase):
    def product(self, product_id, weight, cpu='Core i5', ram=16, storage=512):
        return {'product_id': product_id, 'attributes': {
            'weight_kg': weight, 'cpu_model': cpu, 'ram_gb': ram, 'storage_gb': storage,
        }, 'offer': {'price_vnd': 20_000_000, 'currency': 'VND',
                    'availability_status': 'IN_STOCK'}}

    def req(self):
        return {'category': 'laptop', 'hard_constraints': {'max_price_vnd': 25_000_000},
                'goals': ['Lập trình'], 'soft_intents': ['Ưu tiên máy nhẹ'], 'revision': 1}

    def test_programming_and_light_preferences_distinguish_products(self):
        light_capable = self.product('light', 1.05, cpu='Ryzen 7', ram=16, storage=512)
        heavy = self.product('heavy', 1.9, cpu='Core i3', ram=8, storage=256)
        light_score = score_product(light_capable, self.req())
        heavy_score = score_product(heavy, self.req())
        self.assertGreater(light_score['session_fit_score'], heavy_score['session_fit_score'])
        self.assertTrue(light_score['fit_notes'])
        self.assertEqual(True, heavy_score['eligible'])

    def test_preferences_do_not_turn_into_hard_filter(self):
        result = score_product(self.product('heavy', 1.9, ram=8, storage=256), self.req())
        self.assertTrue(result['eligible'])


if __name__ == '__main__':
    unittest.main()
