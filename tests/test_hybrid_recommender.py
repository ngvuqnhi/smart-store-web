import unittest

from smart_store_ai.hybrid_recommender import HybridRecommender
from smart_store_ai.models import RecommendationRequest, UseCase


class HybridRecommenderTest(unittest.TestCase):
    def setUp(self) -> None:
        self.recommender = HybridRecommender()

    def test_hard_constraints_filter_before_scoring(self) -> None:
        request = RecommendationRequest("laptop", 20_000_000, 16, 512, frozenset({UseCase.PROGRAMMING}))
        results = self.recommender.recommend(request)

        self.assertTrue(results)
        self.assertTrue(all(result.candidate.price <= 20_000_000 for result in results))
        self.assertTrue(all(result.candidate.ram_gb >= 16 for result in results))
        self.assertNotIn("dell-latitude-7420", [result.candidate.product_id for result in results])

    def test_content_based_programming_request_is_explainable(self) -> None:
        request = RecommendationRequest("laptop", 30_000_000, 16, 512, frozenset({UseCase.PROGRAMMING}))
        result = self.recommender.recommend(request, limit=1)[0]

        self.assertEqual("swift-go-14", result.candidate.product_id)
        self.assertGreater(result.content_score, 85)
        self.assertIsNone(result.collaborative_score)
        self.assertIn("CPU, RAM và SSD phù hợp nhu cầu lập trình", result.reasons)

    def test_low_data_quality_produces_warnings(self) -> None:
        results = self.recommender.recommend(RecommendationRequest("laptop", 30_000_000))
        dell = next(result for result in results if result.candidate.product_id == "dell-latitude-7420")

        self.assertIn("Một số thuộc tính sản phẩm còn thiếu trong dữ liệu mẫu", dell.warnings)
        self.assertIn("Dữ liệu cần được xác nhận lại vì đã cũ", dell.warnings)

    def test_no_candidate_when_hard_requirements_are_unmet(self) -> None:
        request = RecommendationRequest("laptop", 30_000_000, 32, 512)
        self.assertEqual([], self.recommender.recommend(request))


if __name__ == "__main__":
    unittest.main()
