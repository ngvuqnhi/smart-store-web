"""Explainable cold-start hybrid ranker; no CF model is enabled here."""

from __future__ import annotations

from statistics import fmean

from smart_store_ai.mock_catalog import MockCatalogAdapter
from smart_store_ai.models import ProductCandidate, RecommendationRequest, RecommendationResult, UseCase


class HybridRecommender:
    CONTENT_WEIGHT = 0.70
    BUSINESS_DATA_WEIGHT = 0.30

    def __init__(self, catalog: MockCatalogAdapter | None = None) -> None:
        self._catalog = catalog or MockCatalogAdapter()

    def recommend(self, request: RecommendationRequest, limit: int = 10) -> list[RecommendationResult]:
        scored = [self._score(candidate, request) for candidate in self._catalog.candidates_for(request.category_id) if self._passes_hard_constraints(candidate, request)]
        scored.sort(key=lambda result: (-result.final_score, result.candidate.price))
        return [self._with_rank(result, index + 1) for index, result in enumerate(scored[:max(0, limit)])]

    @staticmethod
    def _passes_hard_constraints(candidate: ProductCandidate, request: RecommendationRequest) -> bool:
        return (
            candidate.stock > 0
            and candidate.price <= request.max_budget
            and candidate.ram_gb >= request.min_ram_gb
            and candidate.storage_gb >= request.min_storage_gb
        )

    def _score(self, candidate: ProductCandidate, request: RecommendationRequest) -> RecommendationResult:
        content = self._content_score(candidate, request)
        business = self._business_data_score(candidate, request)
        return RecommendationResult(
            candidate=candidate,
            rank=0,
            final_score=round(self.CONTENT_WEIGHT * content + self.BUSINESS_DATA_WEIGHT * business, 1),
            content_score=round(content, 1),
            business_data_score=round(business, 1),
            collaborative_score=None,
            reasons=self._reasons(candidate, request),
            trade_offs=self._trade_offs(candidate, request),
            warnings=self._warnings(candidate),
        )

    def _content_score(self, candidate: ProductCandidate, request: RecommendationRequest) -> float:
        scores: list[float] = []
        if request.min_ram_gb:
            scores.append(self._requirement_fit(candidate.ram_gb, request.min_ram_gb))
        if request.min_storage_gb:
            scores.append(self._requirement_fit(candidate.storage_gb, request.min_storage_gb))
        scores.extend(self._use_case_score(candidate, use_case) for use_case in request.use_cases)
        return fmean(scores or [(candidate.cpu_score + candidate.portability_score + candidate.display_score) / 3])

    @staticmethod
    def _use_case_score(candidate: ProductCandidate, use_case: UseCase) -> float:
        if use_case is UseCase.PROGRAMMING:
            return 0.50 * candidate.cpu_score + 0.30 * (100 if candidate.ram_gb >= 16 else 50) + 0.20 * (100 if candidate.storage_gb >= 512 else 50)
        if use_case is UseCase.GAMING:
            return 0.55 * candidate.gpu_score + 0.30 * candidate.cpu_score + 0.15 * (100 if candidate.ram_gb >= 16 else 50)
        if use_case is UseCase.PORTABILITY:
            return 0.60 * candidate.portability_score + 0.40 * candidate.battery_score
        return 0.40 * candidate.gpu_score + 0.40 * candidate.display_score + 0.20 * candidate.cpu_score

    @staticmethod
    def _requirement_fit(actual: int, required: int) -> float:
        return min(100, 70 + 30 * actual / required)

    @staticmethod
    def _business_data_score(candidate: ProductCandidate, request: RecommendationRequest) -> float:
        budget_fit = 60 + 40 * (1 - candidate.price / request.max_budget) if request.max_budget else 0
        availability = 100 if candidate.stock >= 10 else 80
        freshness = 100 if candidate.data_freshness_days <= 7 else 75 if candidate.data_freshness_days <= 14 else 45
        confidence = 0.65 * candidate.data_completeness + 0.35 * freshness
        return 0.50 * budget_fit + 0.20 * availability + 0.30 * confidence

    @staticmethod
    def _reasons(candidate: ProductCandidate, request: RecommendationRequest) -> tuple[str, ...]:
        reasons: list[str] = []
        if request.min_ram_gb:
            reasons.append(f"Đáp ứng RAM tối thiểu {request.min_ram_gb} GB")
        if request.min_storage_gb:
            reasons.append(f"Đáp ứng lưu trữ tối thiểu {request.min_storage_gb} GB")
        labels = {UseCase.PROGRAMMING: "CPU, RAM và SSD phù hợp nhu cầu lập trình", UseCase.GAMING: "GPU và CPU được chấm cho nhu cầu chơi game", UseCase.PORTABILITY: "Tính di động và pin phù hợp nhu cầu di chuyển", UseCase.DESIGN: "GPU và màn hình phù hợp nhu cầu thiết kế"}
        reasons.extend(labels[use_case] for use_case in request.use_cases)
        return tuple(reasons or ["Cân bằng hiệu năng, tính di động và màn hình"])

    @staticmethod
    def _trade_offs(candidate: ProductCandidate, request: RecommendationRequest) -> tuple[str, ...]:
        trade_offs: list[str] = []
        if request.max_budget and candidate.price >= request.max_budget * 0.90:
            trade_offs.append("Sử dụng gần hết ngân sách đã đặt")
        if candidate.portability_score < 70:
            trade_offs.append("Tính di động thấp hơn các lựa chọn mỏng nhẹ")
        if candidate.gpu_score < 35 and UseCase.GAMING in request.use_cases:
            trade_offs.append("GPU không tối ưu cho game nặng")
        return tuple(trade_offs)

    @staticmethod
    def _warnings(candidate: ProductCandidate) -> tuple[str, ...]:
        warnings: list[str] = []
        if candidate.data_completeness < 80:
            warnings.append("Một số thuộc tính sản phẩm còn thiếu trong dữ liệu mẫu")
        if candidate.data_freshness_days > 14:
            warnings.append("Dữ liệu cần được xác nhận lại vì đã cũ")
        return tuple(warnings)

    @staticmethod
    def _with_rank(result: RecommendationResult, rank: int) -> RecommendationResult:
        return RecommendationResult(**{**result.__dict__, "rank": rank})
