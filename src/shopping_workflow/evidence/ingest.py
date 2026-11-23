"""Validate and chunk explicit JSON/JSONL document exports; never crawl implicitly."""
from copy import deepcopy
import hashlib
import json
from pathlib import Path
import tempfile

from .search import validate_document


def read_documents(path):
    path = Path(path)
    if path.suffix == '.jsonl':
        return [json.loads(line) for line in path.read_text().splitlines() if line.strip()]
    data = json.loads(path.read_text())
    docs = data.get('documents') if isinstance(data, dict) else data
    if not isinstance(docs, list):
        raise ValueError('Expected document array, documents object, or JSONL')
    return docs


def chunk_documents(documents, *, product_ids, is_mock, chunk_size=1200, overlap=150):
    if type(chunk_size) is not int or not 100 <= chunk_size <= 8000:
        raise ValueError('chunk_size must be 100–8000 characters')
    if type(overlap) is not int or not 0 <= overlap < chunk_size:
        raise ValueError('overlap must be smaller than chunk_size')
    chunks, seen = [], set()
    for document in documents:
        validate_document(document, product_ids=product_ids, is_mock=is_mock)
        if document['document_id'] in seen:
            raise ValueError('Duplicate document ID')
        seen.add(document['document_id'])
        text = document['text']
        digest = hashlib.sha256(text.encode()).hexdigest()[:16]
        for start in range(0, len(text), chunk_size - overlap):
            end = min(start + chunk_size, len(text))
            if text[start:end].strip():
                chunk = deepcopy(document)
                chunk.update(document_id=f"{document['document_id']}::chunk:{digest}:{start}",
                             parent_document_id=document['document_id'], text=text[start:end],
                             char_start=start, char_end=end, content_hash=digest)
                chunks.append(chunk)
            if end == len(text):
                break
    return chunks


def ingest(input_path, output_path, *, product_ids, is_mock, chunk_size=1200, overlap=150):
    """Validate entire input before atomically replacing output; preserve old file on failure."""
    chunks = chunk_documents(read_documents(input_path), product_ids=product_ids, is_mock=is_mock,
                             chunk_size=chunk_size, overlap=overlap)
    target = Path(output_path)
    if Path(input_path).resolve() == target.resolve():
        raise ValueError('Input and output must differ')
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode='w', encoding='utf-8', dir=target.parent, delete=False) as handle:
            temporary = Path(handle.name)
            for chunk in chunks:
                handle.write(json.dumps(chunk, ensure_ascii=False, allow_nan=False) + '\n')
        temporary.replace(target)
    finally:
        if temporary is not None and temporary.exists():
            temporary.unlink()
    return {'chunks_written': len(chunks), 'is_mock': is_mock}


class DocumentFileRepository:
    """Overlay explicit passage exports on a catalog without changing its mock label."""
    def __init__(self, catalog, path):
        self.catalog, self.path = catalog, Path(path)
        self.name, self.is_mock = catalog.name, catalog.is_mock

    def list_products(self, category):
        return self.catalog.list_products(category)

    def get_products(self, product_ids):
        return self.catalog.get_products(product_ids)

    @property
    def known_categories(self):
        return getattr(self.catalog, 'known_categories', [])

    def get_documents(self, product_ids):
        # Validate all passages so mislabelled or orphan documents are not silently hidden.
        documents = read_documents(self.path)
        ids = [d.get('product_id') for d in documents if isinstance(d, dict)]
        known = [p['product_id'] for p in self.catalog.get_products(ids)]
        seen = set()
        for document in documents:
            validate_document(document, product_ids=known, is_mock=self.is_mock)
            if document['document_id'] in seen:
                raise ValueError('Duplicate passage ID')
            seen.add(document['document_id'])
        return [deepcopy(d) for d in documents if d['product_id'] in product_ids]

    def close(self):
        """Forward lifecycle cleanup to a wrapped real catalog when present."""
        close = getattr(self.catalog, 'close', None)
        if callable(close):
            close()

