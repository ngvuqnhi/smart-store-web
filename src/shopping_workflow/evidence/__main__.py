"""Prepare local evidence exports; no embedding API calls."""
import argparse
import json
from pathlib import Path

from .ingest import ingest


def main():
    parser = argparse.ArgumentParser(description='Validate and chunk documents into JSONL (no network)')
    parser.add_argument('--input', required=True, help='JSON/JSONL documents')
    parser.add_argument('--catalog', required=True, help='Logical catalog JSON with products and is_mock')
    parser.add_argument('--output', required=True)
    parser.add_argument('--chunk-size', type=int, default=1200)
    parser.add_argument('--overlap', type=int, default=150)
    args = parser.parse_args()
    try:
        catalog = json.loads(Path(args.catalog).read_text())
        if type(catalog['is_mock']) is not bool:
            raise ValueError('Catalog must explicitly declare is_mock')
        summary = ingest(args.input, args.output, product_ids=[p['product_id'] for p in catalog['products']],
                         is_mock=catalog['is_mock'], chunk_size=args.chunk_size, overlap=args.overlap)
    except (ValueError, KeyError, TypeError, OSError):
        parser.error('Invalid input/export or output path; check document contract and provenance')
    print(json.dumps(summary))


if __name__ == '__main__':
    main()
