"""Offline tool runner: python -m shopping_workflow.tools TOOL --input JSON."""
import argparse
import json

from ..evidence.chunks import LocalChunkRepository
from ..evidence.factory import build_evidence_search

from . import FixtureCatalogRepository, ProductTools
from ..config import load_env
from ..evidence.ingest import DocumentFileRepository


def main():
    parser = argparse.ArgumentParser(description='Run product tools against fictional fixtures')
    parser.add_argument('tool', choices=['discover_products', 'get_offers', 'inspect_products', 'search_product_documents'])
    parser.add_argument('--input', required=True)
    parser.add_argument('--evidence-file', help='JSON/JSONL passage export')
    parser.add_argument('--chunks-file', help='JSONL DE RAG chunks for search_product_documents')
    parser.add_argument('--retrieval', choices=['local', 'gemini'], default='local', help='Gemini sends passages/queries to the embedding API (may incur cost)')
    parser.add_argument('--embedding-cache', default='.cache/shopping/embeddings.sqlite3')
    args = parser.parse_args()
    try:
        load_env()
        payload = json.loads(args.input)
        if not isinstance(payload, dict):
            raise ValueError('input must be a JSON object')
        repository = FixtureCatalogRepository()
        if args.evidence_file:
            repository = DocumentFileRepository(repository, args.evidence_file)
        chunk_repository = LocalChunkRepository(args.chunks_file) if args.chunks_file else None
        result = getattr(ProductTools(repository, build_evidence_search(args.retrieval, args.embedding_cache),
                                      chunk_repository), args.tool)(**payload)
    except (ValueError, TypeError) as error:
        parser.error(str(error))
    print(json.dumps(result, ensure_ascii=False, indent=2))
    if result['status'] in {'invalid_input', 'unavailable'}:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
