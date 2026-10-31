"""Gemini text embeddings with task-aware SQLite caching; no key in cache/logs."""
import hashlib
from contextlib import contextmanager
import json
import math
import os
from pathlib import Path
import sqlite3
from urllib.parse import quote
from urllib.request import Request, urlopen


class EmbeddingUnavailable(RuntimeError):
    pass


def unit_vector(values, dimensions):
    if not isinstance(values, list) or len(values) != dimensions or any(
        type(x) not in (int, float) or not math.isfinite(x) for x in values
    ):
        raise ValueError('Malformed embedding vector')
    norm = math.sqrt(sum(x*x for x in values))
    if not math.isfinite(norm) or norm == 0:
        raise ValueError('Embedding must have finite nonzero norm')
    return [x/norm for x in values]


class GeminiEmbeddings:
    """Batch API requests of <= 100; cache key includes model/dimension/task/text.

    Cache stores hashed content keys and vectors, never API keys or source text.
    Cache directory still contains derived data and must be treated as local data.
    """
    def __init__(self, api_key=None, model=None, dimensions=768,
                 cache_path='.cache/shopping/embeddings.sqlite3', timeout=30):
        self.api_key = api_key or os.environ.get('GEMINI_API_KEY')
        self.model = model or os.environ.get('GEMINI_EMBEDDING_MODEL', 'gemini-embedding-001')
        if not self.api_key:
            raise ValueError('Set GEMINI_API_KEY before using embeddings')
        if type(dimensions) is not int or not 1 <= dimensions <= 3072:
            raise ValueError('dimensions must be 1–3072')
        if not 1 <= timeout <= 120:
            raise ValueError('timeout must be 1–120 seconds')
        self.dimensions, self.timeout = dimensions, timeout
        self.cache_path = Path(cache_path)
        self.cache_path.parent.mkdir(parents=True, exist_ok=True)
        with self._connection() as connection:
            connection.execute('CREATE TABLE IF NOT EXISTS vectors (key TEXT PRIMARY KEY, vector TEXT NOT NULL)')
        self.api_requests = self.cache_hits = self.cache_misses = 0

    @contextmanager
    def _connection(self):
        connection = sqlite3.connect(self.cache_path)
        try:
            with connection:
                yield connection
        finally:
            connection.close()

    def _key(self, text, task_type):
        content = json.dumps(['gemini-rest-v1', self.model, self.dimensions, task_type, text], ensure_ascii=False)
        return hashlib.sha256(content.encode()).hexdigest()

    def embed(self, texts, task_type):
        if task_type not in ('RETRIEVAL_QUERY', 'RETRIEVAL_DOCUMENT'):
            raise ValueError('Unsupported embedding task')
        if not isinstance(texts, list) or any(not isinstance(t, str) or not t.strip() for t in texts):
            raise ValueError('Expected nonblank texts')
        keys = [self._key(text, task_type) for text in texts]
        vectors, missing = {}, {}
        try:
            with self._connection() as connection:
                for key, text in zip(keys, texts):
                    if key in vectors or key in missing:
                        continue
                    row = connection.execute('SELECT vector FROM vectors WHERE key=?', (key,)).fetchone()
                    if row:
                        vectors[key] = unit_vector(json.loads(row[0]), self.dimensions)
                        self.cache_hits += 1
                    else:
                        missing[key] = text
                self.cache_misses += len(missing)
                pending = list(missing)
                for start in range(0, len(pending), 100):
                    batch = pending[start:start+100]
                    model = 'models/' + self.model
                    payload = {'requests': [dict(model=model, taskType=task_type,
                        outputDimensionality=self.dimensions,
                        content={'parts': [{'text': missing[key]}]}) for key in batch]}
                    request = Request(
                        'https://generativelanguage.googleapis.com/v1beta/models/' + quote(self.model, safe='') + ':batchEmbedContents',
                        data=json.dumps(payload, allow_nan=False).encode(),
                        headers={'Content-Type': 'application/json', 'x-goog-api-key': self.api_key})
                    self.api_requests += 1
                    with urlopen(request, timeout=self.timeout) as response:
                        records = json.load(response)['embeddings']
                    if not isinstance(records, list) or len(records) != len(batch):
                        raise ValueError('Embedding count mismatch')
                    validated = [unit_vector(record['values'], self.dimensions) for record in records]
                    for key, vector in zip(batch, validated):
                        vectors[key] = vector
                        connection.execute('INSERT OR REPLACE INTO vectors VALUES (?, ?)', (key, json.dumps(vector)))
                return [list(vectors[key]) for key in keys]
        except Exception:
            # Provider response bodies, sqlite parameters and keys must not escape.
            raise EmbeddingUnavailable('Embedding API or local cache unavailable') from None
