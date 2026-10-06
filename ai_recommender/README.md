# Smart Store AI Recommender

Python core for the cold-start Hybrid Recommendation System. It intentionally has no HTTP API and no Lakehouse dependency yet.

Current pipeline:

```text
RecommendationRequest → hard filtering → content-based score + business/data score → ranked, explainable Top-K
```

Collaborative Filtering is not active: `collaborative_score` is `None` until a future data-readiness gate is met.

The `MockCatalogAdapter` is the only mock-data boundary. Replace it with a Gold-layer adapter after the data contract is agreed, without changing the ranker.

Run tests from the repository root:

```bash
PYTHONPATH=ai_recommender/src python3 -m unittest discover -s ai_recommender/tests -v
```
