# Smart Store AI Recommendation

Python implementation of the AI layer for Smart Store. This repository intentionally contains only the AI Recommendation System; the Lakehouse and WebApp are implemented and deployed by separate team members.

## Current scope

- Cold-start Hybrid Recommendation System for laptops.
- Rule-based hard filtering: category, budget, RAM, storage, and stock.
- Content-based scoring: programming, gaming, portability, and design use cases.
- Business/data scoring: price fit, availability, data completeness, and freshness.
- Explainable Top-K: component scores, reasons, trade-offs, and warnings.
- Mock adapter isolated from the ranker, ready to be replaced by a Gold-layer adapter after the data contract is finalized.

Collaborative Filtering, LLM intent extraction, RAG, HTTP APIs, Lakehouse ingestion, and the WebApp are intentionally out of scope for now.

## Layout

```text
src/smart_store_ai/  # domain models, mock adapter, hybrid ranker
tests/               # Python unit tests
docs/                # AI architecture handoff and diagram
```

## Run tests

Requires Python 3.11 or later. No third-party dependency is required for the current core.

```bash
PYTHONPATH=src python3 -m unittest discover -s tests -v
```

## Planned integration boundary

The future Java API layer should send a structured recommendation request to this AI layer and display the returned ranked results. The AI core must not depend on Java, WebApp, Lakehouse table names, or the physical Gold schema.
