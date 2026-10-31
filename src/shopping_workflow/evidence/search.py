"""Injectable passage retrieval; eligible product filtering happens before ranking."""
from copy import deepcopy
from datetime import datetime
from typing import Protocol
from urllib.parse import urlparse

from ..retrieval.text import lexical_score


class EvidenceSearch(Protocol):
    name: str

    def search(self, *, documents: list[dict], product_ids: list[str], intents: list[str], limit: int) -> list[dict]: ...


def validate_document(doc, *, product_ids, is_mock):
    if not isinstance(doc, dict):
        raise ValueError('Document must be an object')
    for key in ('document_id', 'product_id', 'text', 'document_type', 'observed_at'):
        if not isinstance(doc.get(key), str) or not doc[key].strip():
            raise ValueError('Document missing text or provenance')
    if doc['product_id'] not in product_ids:
        raise ValueError('Document product ID is outside catalog')
    if doc.get('is_mock') is not is_mock:
        raise ValueError('Cannot mix fixture and real documents')
    timestamp = datetime.fromisoformat(doc['observed_at'].replace('Z', '+00:00'))
    if timestamp.tzinfo is None:
        raise ValueError('Document timestamp needs a timezone')
    url = doc.get('source_url')
    if url is not None and (not isinstance(url, str) or urlparse(url).scheme not in ('http', 'https') or not urlparse(url).netloc):
        raise ValueError('Invalid source URL')
    if not is_mock and not url:
        raise ValueError('Real documents require a source URL')


class LocalEvidenceSearch:
    name = 'local_expanded_lexical'

    def search(self, *, documents, product_ids, intents, limit):
        allowed = set(product_ids)
        eligible = [d for d in documents if d['product_id'] in allowed]
        results = []
        for pid in product_ids:
            for intent in intents:
                hits = [dict(deepcopy(d), intent=intent, retrieval_score=lexical_score(intent, d['text']))
                        for d in eligible if d['product_id'] == pid]
                hits = [h for h in hits if h['retrieval_score'] > 0]
                hits.sort(key=lambda d: (-d['retrieval_score'], d['document_id']))
                results.extend(hits[:limit])
        return results
