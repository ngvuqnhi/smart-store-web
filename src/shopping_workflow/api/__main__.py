"""Start local API: python -m shopping_workflow.api."""
import argparse


def main():
    parser = argparse.ArgumentParser(description='Run the local fixture-backed shopping advisor API')
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8000)
    parser.add_argument('--retrieval', choices=['local', 'gemini'], default='local')
    parser.add_argument('--database', default='.cache/shopping/sessions.sqlite3')
    parser.add_argument('--evidence-file')
    parser.add_argument('--cors-origin', action='append', default=[])
    parser.add_argument('--repository', choices=['fixture', 'gold'], default='fixture',
                        help='fixture (mặc định) hay gold = PostgreSQL serving store (cần --gold-dsn / $GOLD_PG_DSN)')
    parser.add_argument('--gold-dsn', default=None, help='DSN PostgreSQL của serving store (thay bằng $GOLD_PG_DSN)')
    parser.add_argument('--session-store', choices=['sqlite', 'postgres'], default=None)
    parser.add_argument('--session-database-url', default=None, help='DSN PostgreSQL session store (thay bằng $SESSION_DATABASE_URL)')
    args = parser.parse_args()
    import uvicorn
    from .app import create_app
    app = create_app(store_path=args.database, retrieval=args.retrieval,
                     evidence_file=args.evidence_file, cors_origins=args.cors_origin,
                     repository=args.repository, gold_dsn=args.gold_dsn,
                     session_store=args.session_store,
                     session_database_url=args.session_database_url)
    uvicorn.run(app, host=args.host, port=args.port, workers=1)


if __name__ == '__main__':
    main()
