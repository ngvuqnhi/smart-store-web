"""Local chunk repository over the DE RAG handoff sample.

Reads a deterministic chunk JSONL produced by the DE pipeline and serves
product-scoped lexical search. Fail-closed: one malformed record rejects
the whole batch at load time, and every hit is re-checked against the
requested product ownership. No network, no embeddings, no scoring
outside the local lexical scorer.

The repository answers *relevance of text to a query within one product*;
it never interprets whether the text supports a user requirement, and a
product with zero hits means "no evidence found", not "no such feature".
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from urllib.parse import urlparse

from ..retrieval.text import lexical_score

REQUIRED_FIELDS = (
    'chunk_id', 'parent_document_id', 'document_id', 'product_key',
    'document_type', 'document_scope', 'content_hash', 'source_name',
    'source_url', 'text', 'title', 'chunk_index', 'char_start', 'char_end',
    'license_status', 'retrieval_status',
)

# The handoff contract is spec-sheet, product-scoped and quarantine-only.
# Loosening any of these is a DE contract change, not a repository choice.
FIELD_ENUMS = {
    'document_type': {'spec_sheet'},
    'document_scope': {'product'},
    'license_status': {'approved'},
    'retrieval_status': {'quarantined'},
}


def _validate_chunk(chunk: dict) -> None:
    if not isinstance(chunk, dict):
        raise ValueError('Chunk record must be a JSON object')
    for key in REQUIRED_FIELDS:
        if key not in chunk:
            raise ValueError(f'Chunk missing field {key}')
    for key in ('chunk_id', 'parent_document_id', 'document_id', 'product_key',
                'source_name', 'source_url', 'text', 'title'):
        value = chunk[key]
        if not isinstance(value, str) or not value.strip():
            raise ValueError(f'Chunk field {key} must be a nonblank string')
    if type(chunk['content_hash']) is not str or not chunk['content_hash'].strip():
        raise ValueError('content_hash must be a nonblank string')
    for key, allowed in FIELD_ENUMS.items():
        if chunk[key] not in allowed:
            raise ValueError(f'Chunk field {key} must be one of {sorted(allowed)}')
    for key in ('chunk_index', 'char_start', 'char_end'):
        if type(chunk[key]) is not int or chunk[key] < 0:
            raise ValueError(f'Chunk field {key} must be a nonnegative integer')
    if chunk['char_start'] >= chunk['char_end'] or chunk['char_end'] > len(chunk['text']):
        raise ValueError('Chunk offsets must satisfy char_start < char_end <= len(text)')
    if chunk['parent_document_id'] != chunk['document_id']:
        raise ValueError('parent_document_id must equal document_id in the handoff contract')
    url = urlparse(chunk['source_url'])
    if url.scheme not in ('http', 'https') or not url.netloc:
        raise ValueError('source_url must be an absolute http/https URL')
    # Whole-document chunks carry SHA-256 of the full text; verify when the
    # record is a full-document chunk. Multi-chunk slices cannot be checked
    # against a document-level hash without the parent document.
    if chunk['char_start'] == 0 and chunk['char_end'] == len(chunk['text']):
        digest = hashlib.sha256(chunk['text'].encode()).hexdigest()
        if digest != chunk['content_hash']:
            raise ValueError('content_hash does not match chunk text')


class LocalChunkRepository:
    """Read-only chunk store with per-product lexical search."""

    name = 'local_chunks'
    is_mock = False

    def __init__(self, path: str | Path, name: str | None = None):
        self.path = Path(path)
        self.records = self._load()
        self._by_product: dict[str, list[dict]] = {}
        for record in self.records:
            self._by_product.setdefault(record['product_key'], []).append(record)

    def _load(self) -> list[dict]:
        if not self.path.exists() or not self.path.is_file():
            raise ValueError(f'Chunk file not found: {self.path}')
        rows = [json.loads(line) for line in self.path.read_text().splitlines() if line.strip()]
        if not rows:
            raise ValueError('Chunk file contains no records')
        seen: set[str] = set()
        for record in rows:
            _validate_chunk(record)
            if record['chunk_id'] in seen:
                raise ValueError(f'Duplicate chunk_id {record["chunk_id"]}')
            seen.add(record['chunk_id'])
        return rows

    @property
    def product_keys(self) -> list[str]:
        return sorted(self._by_product)

    @property
    def license_status(self) -> str:
        return next(iter({r['license_status'] for r in self.records}))

    @property
    def retrieval_status(self) -> str:
        return next(iter({r['retrieval_status'] for r in self.records}))

    def has_product(self, product_key: str) -> bool:
        return product_key in self._by_product

    def search(self, *, product_keys: list[str], query: str, limit: int = 3) -> list[dict]:
        """Rank chunks for each requested product; at most `limit` hits each.

        Hits keep full provenance. Ownership is asserted again here even
        though the index is built by product_key: a hit must never surface
        under a product that does not own the chunk.
        """
        results: list[dict] = []
        for product_key in product_keys:
            hits = []
            for chunk in self._by_product.get(product_key, ()):
                if chunk['product_key'] != product_key:
                    raise ValueError('Chunk ownership mismatch in index')
                score = lexical_score(query, f"{chunk['title']} {chunk['text']}")
                if score <= 0:
                    continue
                hit = {
                    'product_key': product_key,
                    'chunk_id': chunk['chunk_id'],
                    'document_id': chunk['document_id'],
                    'parent_document_id': chunk['parent_document_id'],
                    'title': chunk['title'],
                    'text': chunk['text'],
                    'source_url': chunk['source_url'],
                    'source_name': chunk['source_name'],
                    'content_hash': chunk['content_hash'],
                    'retrieval_score': score,
                }
                if chunk.get('gold_snapshot_id') is not None:
                    hit['gold_snapshot_id'] = chunk['gold_snapshot_id']
                hits.append(hit)
            hits.sort(key=lambda h: (-h['retrieval_score'], h['chunk_id']))
            results.extend(hits[:limit])
        return results
