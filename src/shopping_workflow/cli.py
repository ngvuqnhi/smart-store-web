"""Interactive Gemini advisor using fictional product tools."""
import argparse
import json
import os
import sys

from .evidence.factory import build_evidence_search

from .agent import Advisor, Conversation
from .config import load_env, runtime_limits
from .evidence.chunks import LocalChunkRepository
from .evidence.ingest import DocumentFileRepository
from .integrations.provider import build_model
from .integrations.gemini import GeminiModel
from .agent.router import TaskRouter
from .tools import FixtureCatalogRepository, ProductTools


def main():
    parser = argparse.ArgumentParser(description='Chat with Gemini using the product catalog (fixtures or Gold serving store)')
    parser.add_argument('--query', help='Run one turn instead of interactive chat')
    parser.add_argument('--show-selection', action='store_true',
                        help='Print the current committed turn’s pool summary, selection strategies and candidates to stderr')
    parser.add_argument('--json', action='store_true', help='Print full structured response')
    parser.add_argument('--evidence-file', help='Validated local JSON/JSONL passages matching the fixture catalog')
    parser.add_argument('--provider', choices=['gemini', 'openrouter'], help='LLM provider; otherwise LLM_PROVIDER or Gemini')
    parser.add_argument('--model', help='Model ID; otherwise use provider environment setting')
    parser.add_argument('--timeout', type=int, default=60, help='LLM request timeout in seconds')
    parser.add_argument('--cost-budget-usd', type=float, default=None, help='OpenRouter budget guard (also OPENROUTER_MAX_USD)')
    parser.add_argument('--retrieval', choices=['local', 'gemini'], default='local', help='Gemini sends passages/queries to the embedding API (may incur cost)')
    parser.add_argument('--embedding-cache', default='.cache/shopping/embeddings.sqlite3')
    parser.add_argument('--repository', choices=['fixture', 'gold'], default='fixture',
                        help='fixture = 6 laptops hư cấu (mặc định, không cần DB); gold = PostgreSQL serving store (cần --gold-dsn, dữ liệu thật, không mock)')
    parser.add_argument('--gold-dsn', default=None, help='DSN PostgreSQL của serving store (thay bằng $GOLD_PG_DSN)')
    parser.add_argument('--chunks-file', default=None,
                        help='JSONL DE RAG chunks (ai-handoff sample) để wire tool search_product_documents')
    args = parser.parse_args()
    try:
        load_env()
        limits = runtime_limits()
        model = build_model(provider=args.provider, model=args.model,
                            timeout=min(args.timeout, limits.timeout_seconds),
                            budget_usd=limits.budget_usd)
        # Router uses direct Gemini, independently from the OpenRouter advisor.
        router_model = GeminiModel(model=os.environ.get('GEMINI_ROUTER_MODEL', 'gemini-1.5-flash-8b'), timeout=min(args.timeout, 30))
        if args.cost_budget_usd is not None and hasattr(model, 'budget'):
            model.budget.limit_usd = args.cost_budget_usd
        evidence_search = build_evidence_search(args.retrieval, args.embedding_cache)
    except ValueError as error:
        parser.error(str(error))
    chunk_repository = None
    if args.chunks_file:
        try:
            chunk_repository = LocalChunkRepository(args.chunks_file)
        except ValueError as error:
            parser.error(f'--chunks-file: {error}')
    if args.repository == 'gold':
        dsn = args.gold_dsn or os.environ.get('GOLD_PG_DSN')
        if not dsn:
            parser.error('--repository gold cần --gold-dsn hoặc biến GOLD_PG_DSN')
        from .gold.factory import build_gold_repository
        repository = build_gold_repository(dsn)
    else:
        repository = FixtureCatalogRepository()
    if args.evidence_file:
        repository = DocumentFileRepository(repository, args.evidence_file)
    advisor = Advisor(model, ProductTools(repository, evidence_search, chunk_repository),
                      max_steps=limits.max_steps, max_calls=limits.max_calls,
                      max_history_chars=limits.max_history_chars,
                      max_validation_retries=limits.max_validation_retries,
                      task_router=TaskRouter(router_model))
    session = Conversation()
    try:
        def run(query):
            start = len(session.messages)
            response = advisor.respond(query, session)
            if args.show_selection:
                for message in session.messages[start:]:
                    for part in message.get('parts', []):
                        call = part.get('functionCall', {})
                        result = part.get('functionResponse', {})
                        output = result.get('response', {})
                        if call.get('name') == 'select_candidates':
                            print('[select_candidates]', json.dumps(call.get('args'), ensure_ascii=False, indent=2), file=sys.stderr)
                        elif result.get('name') == 'update_requirements' and 'pool_summary' in output:
                            print('[pool_summary]', json.dumps(output['pool_summary'], ensure_ascii=False, indent=2), file=sys.stderr)
                        elif result.get('name') == 'select_candidates':
                            print('[candidates]', json.dumps(output, ensure_ascii=False, indent=2), file=sys.stderr)
            if args.json:
                print(json.dumps(response, ensure_ascii=False, indent=2))
            else:
                print(response['answer'])
                detail = response.get('metadata', {}).get('detail')
                if detail:
                    print(f'[detail] {detail}')
                for card in response.get('product_cards', []):
                    price = f"{card['offer']['price_vnd']:,}".replace(',', '.')
                    attrs = card.get('attributes') or {}
                    specs = []
                    for field, label in (
                        ('cpu_model', 'CPU'), ('ram_gb', 'RAM'),
                        ('storage_gb', 'SSD'), ('display_size_inch', 'màn'),
                        ('weight_kg', 'nặng'), ('battery_wh', 'pin'), ('warranty_text', 'BH'),
                    ):
                        value = attrs.get(field)
                        if value is not None:
                            suffix = ' GB' if field in {'ram_gb', 'storage_gb'} else ' kg' if field == 'weight_kg' else ' Wh' if field == 'battery_wh' else ''
                            specs.append(f'{label} {value}{suffix}')
                    details = ', '.join(specs) if specs else 'chưa có thông số tóm tắt'
                    print(f"- {card['name']} | {price} VND | {details}")
                if response.get('confidence_level'):
                    print(f"  Confidence: {response['confidence_level']} — "
                          + '; '.join(response.get('confidence_reasons', [])))
                if response.get('criteria_assessments'):
                    print('  Criteria assessment: ' + json.dumps(response['criteria_assessments'], ensure_ascii=False))
                if response.get('requirements', {}).get('open_questions'):
                    print('  Open questions: ' + json.dumps(response['requirements']['open_questions'], ensure_ascii=False))
                for item in response.get('rationale', {}).get('unknowns', []):
                    print(f"  Unknown: {item.get('product_id')} / {item.get('field')}")
                for item in response.get('rationale', {}).get('trade_offs', []):
                    print(f"  Trade-off: {item.get('text')}")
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
