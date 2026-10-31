"""Exact vector search for a small eligible pool; not a production vector DB."""
from copy import deepcopy
import math


class GeminiEvidenceSearch:
    name = 'gemini_embedding_cosine'
    is_semantic = True

    def __init__(self, embeddings, min_similarity=0.3):
        if type(min_similarity) not in (int, float) or not math.isfinite(min_similarity) or not 0 <= min_similarity <= 1:
            raise ValueError('min_similarity must be finite in [0,1]')
        self.embeddings = embeddings
        self.min_similarity = min_similarity

    def search(self, *, documents, product_ids, intents, limit):
        # Filter BEFORE embeddings/top-k, so out-of-scope passages are never sent.
        allowed = set(product_ids)
        eligible = [d for d in documents if d['product_id'] in allowed]
        if not eligible or not intents:
            return []
        vectors = self.embeddings.embed([d['text'] for d in eligible], 'RETRIEVAL_DOCUMENT')
        queries = self.embeddings.embed(intents, 'RETRIEVAL_QUERY')
        results = []
        for pid in product_ids:
            for intent, query in zip(intents, queries):
                hits = []
                for document, vector in zip(eligible, vectors):
                    if document['product_id'] != pid:
                        continue
                    if len(vector) != len(query):
                        raise ValueError('Embedding dimension mismatch')
                    similarity = max(-1.0, min(1.0, sum(a*b for a, b in zip(query, vector))))
                    if similarity >= self.min_similarity:
                        hits.append(dict(deepcopy(document), intent=intent,
                            retrieval_score=max(0.0, similarity), similarity=similarity,
                            embedding_model=self.embeddings.model))
                hits.sort(key=lambda h: (-h['retrieval_score'], h['document_id']))
                results.extend(hits[:limit])
        return results
