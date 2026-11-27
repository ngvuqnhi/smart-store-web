"""Interactive Gemini advisor using fictional product tools."""
import argparse
import json

from .evidence.factory import build_evidence_search

from .agent import Advisor, Conversation
from .config import load_env
from .evidence.ingest import DocumentFileRepository
from .integrations.gemini import GeminiModel
from .tools import FixtureCatalogRepository, ProductTools


def main():
    parser = argparse.ArgumentParser(description='Chat with Gemini using the product catalog (fixtures or Gold serving store)')
    parser.add_argument('--query', help='Run one turn instead of interactive chat')
    parser.add_argument('--json', action='store_true', help='Print full structured response')
    parser.add_argument('--evidence-file', help='Validated local JSON/JSONL passages matching the fixture catalog')
    parser.add_argument('--model', help='Gemini model ID; otherwise use GEMINI_MODEL')
    parser.add_argument('--retrieval', choices=['local', 'gemini'], default='local', help='Gemini sends passages/queries to the embedding API (may incur cost)')
    parser.add_argument('--embedding-cache', default='.cache/shopping/embeddings.sqlite3')
    parser.add_argument('--repository', choices=['fixture', 'gold'], default='fixture',
                        help='fixture = 6 laptops hư cấu (mặc định, không cần DB); gold = PostgreSQL serving store (cần --gold-dsn, dữ liệu thật, không mock)')
    parser.add_argument('--gold-dsn', default=None, help='DSN PostgreSQL của serving store (thay bằng $GOLD_PG_DSN)')
    args = parser.parse_args()
    try:
        load_env()
        model = GeminiModel(model=args.model)
        evidence_search = build_evidence_search(args.retrieval, args.embedding_cache)
    except ValueError as error:
        parser.error(str(error))
    if args.repository == 'gold':
        import os
        dsn = args.gold_dsn or os.environ.get('GOLD_PG_DSN')
        if not dsn:
            parser.error('--repository gold cần --gold-dsn hoặc biến GOLD_PG_DSN')
        from .gold.factory import build_gold_repository
        repository = build_gold_repository(dsn)
    else:
        repository = FixtureCatalogRepository()
    if args.evidence_file:
        repository = DocumentFileRepository(repository, args.evidence_file)
    advisor = Advisor(model, ProductTools(repository, evidence_search))
    session = Conversation()
    try:
        def run(query):
            response = advisor.respond(query, session)
            if args.json:
                print(json.dumps(response, ensure_ascii=False, indent=2))
            else:
                print(response['answer'])
                detail = response.get('metadata', {}).get('detail')
                if detail:
                    print(f'[detail] {detail}')
                for card in response.get('product_cards', []):
                    price = f"{card['offer']['price_vnd']:,}".replace(',', '.')
                    print(f"- {card['name']} | {price} VND | Thông số catalog: "
                          + json.dumps(card['attributes'], ensure_ascii=False))
        if args.query:
            run(args.query)
            return
        repo_label = 'dữ liệu thật (Gold serving store)' if args.repository == 'gold' else 'dữ liệu mẫu'
        print(f'Tư vấn sản phẩm ({repo_label}). /new: phiên mới; /quit: thoát.')
        while True:
            try:
                query = input('Bạn: ').strip()
            except (EOFError, KeyboardInterrupt):
                print()
                break
            if query == '/quit':
                break
            if query == '/new':
                session = Conversation()
            elif query:
                try:
                    run(query)
                except ValueError as error:
                    print(str(error))
    finally:
        close = getattr(repository, 'close', None)
        if callable(close):
            close()  # GoldPgRepository releases its PG connection; fixture is no-op


if __name__ == '__main__':
    main()
