"""Internal models that do not depend on a Lakehouse physical schema."""

from dataclasses import dataclass, field
from enum import StrEnum


class UseCase(StrEnum):
    PROGRAMMING = "programming"
    GAMING = "gaming"
    PORTABILITY = "portability"
    DESIGN = "design"


@dataclass(frozen=True)
class RecommendationRequest:
    category_id: str
    max_budget: int
    min_ram_gb: int = 0
    min_storage_gb: int = 0
    use_cases: frozenset[UseCase] = field(default_factory=frozenset)


@dataclass(frozen=True)
class ProductCandidate:
    product_id: str
    name: str
    brand: str
    category_id: str
    offer_id: str
    supplier_name: str
    price: int
    stock: int
    ram_gb: int
    storage_gb: int
    cpu_score: int
    gpu_score: int
    portability_score: int
    battery_score: int
    display_score: int
    data_completeness: int
    data_freshness_days: int


@dataclass(frozen=True)
class RecommendationResult:
    candidate: ProductCandidate
    rank: int
    final_score: float
    content_score: float
    business_data_score: float
    collaborative_score: float | None
    reasons: tuple[str, ...]
    trade_offs: tuple[str, ...]
    warnings: tuple[str, ...]
