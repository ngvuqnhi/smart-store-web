"""Fuse independent local retrieval channels without inventing suitability scores."""
from .text import contains_phrase, lexical_score, normalize

POLICY_VERSION = 'hybrid-discovery-v2'


def rank_candidates(products, documents, intents, semantic_hits=()):
    """RRF combines document relevance with explicit attribute direction preferences.

    No learned personalization. Optional semantic hit ranks form a separate channel. Every hard-eligible product is
    retained until the final limit. Unknown attributes get no attribute signal.
    Equal values share a rank, preventing incidental ID/price bias within a channel.
    """
    by_id = {p['product_id']: p for p in products}
    scores = {pid: 0.0 for pid in by_id}
    signals = {pid: [] for pid in by_id}
    channels = []
    for intent in intents:
        text_scores = {}
        for pid in by_id:
            score = max((lexical_score(intent, d['text']) for d in documents if d['product_id'] == pid), default=0.0)
            if score > 0:
                text_scores[pid] = score
        channels.append((intent, 'document_relevance', text_scores, 'Related text, not proof of suitability'))
        semantic_scores = {pid: max((h['retrieval_score'] for h in semantic_hits
                           if h['product_id'] == pid and h['intent'] == intent), default=0.0) for pid in by_id}
        semantic_scores = {pid: score for pid, score in semantic_scores.items() if score > 0}
        if semantic_scores:
            channels.append((intent, 'semantic_relevance', semantic_scores, 'Vector similarity, not proof of suitability'))
        normalized = normalize(intent)
        # Negative preferences require interpretation/clarification; don't invert silently.
        if any(contains_phrase(normalized, p) for p in ('khong', 'not', 'dont', 'chua')):
            continue
        portability = any(contains_phrase(normalized, p) for p in ('nhe', 'di chuyen', 'mang di hoc', 'portable', 'portability'))
        if portability:
            values = {pid: -p['attributes']['weight_kg'] for pid, p in by_id.items()
                      if type(p['attributes'].get('weight_kg')) in (int, float)}
            channels.append((intent, 'weight_kg_ascending', values, 'Lower recorded weight; no inferred hard threshold'))
    for intent, channel, values, meaning in channels:
        ranks = {value: rank + 1 for rank, value in enumerate(sorted(set(values.values()), reverse=True))}
        for pid, value in values.items():
            rank = ranks[value]
            contribution = 1 / (60 + rank)
            scores[pid] += contribution
            signals[pid].append(dict(intent=intent, channel=channel, rank=rank, meaning=meaning))
    for product in products:
        pid = product['product_id']
        product['retrieval_relevance'] = scores[pid]
        product['retrieval_signals'] = signals[pid]
    products.sort(key=lambda p: (-p['retrieval_relevance'], p['offer']['price_vnd'], p['product_id']))
    return products
