"""Explicit opt-in provider construction shared by CLI entry points."""
from .search import LocalEvidenceSearch
from .vector import GeminiEvidenceSearch
from ..integrations.embeddings import GeminiEmbeddings


def build_evidence_search(provider='local', cache_path='.cache/shopping/embeddings.sqlite3'):
    if provider == 'local':
        return LocalEvidenceSearch()
    if provider == 'gemini':
        return GeminiEvidenceSearch(GeminiEmbeddings(cache_path=cache_path))
    raise ValueError('Unknown evidence provider')
