"""Mock adapter; replace this module with a Gold-layer adapter after contract sign-off."""

from smart_store_ai.models import ProductCandidate


class MockCatalogAdapter:
    def candidates_for(self, category_id: str) -> list[ProductCandidate]:
        candidates = [
            ProductCandidate("dell-latitude-7420", "Dell Latitude 7420 i7 16GB", "Dell", "laptop", "dell-latitude-7420-tech", "Supplier Tech", 25_490_000, 24, 16, 512, 78, 25, 83, 80, 72, 62, 20),
            ProductCandidate("thinkpad-t14", "Lenovo ThinkPad T14 Gen 4", "Lenovo", "laptop", "thinkpad-t14-tech", "Supplier Tech", 21_610_000, 5, 16, 512, 84, 28, 82, 82, 76, 95, 2),
            ProductCandidate("elitebook-840", "HP EliteBook 840 G10", "HP", "laptop", "elitebook-840-tech", "Supplier Tech", 24_470_000, 7, 16, 512, 80, 25, 86, 84, 78, 92, 3),
            ProductCandidate("vivobook-15", "ASUS Vivobook 15 OLED", "ASUS", "laptop", "vivobook-15-tech", "Supplier Tech", 18_610_000, 4, 16, 512, 90, 42, 64, 68, 96, 90, 1),
            ProductCandidate("swift-go-14", "Acer Swift Go 14", "Acer", "laptop", "swift-go-14-tech", "Supplier Tech", 16_650_000, 18, 16, 512, 91, 35, 91, 87, 78, 94, 4),
        ]
        return [candidate for candidate in candidates if not category_id or candidate.category_id == category_id]
