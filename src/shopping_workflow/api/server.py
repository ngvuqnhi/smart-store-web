"""ASGI entrypoint for Render or another managed web service."""
import os

from .app import create_app


def _origins():
    return tuple(origin.strip() for origin in os.environ.get('CORS_ORIGINS', '').split(',') if origin.strip())


app = create_app(
    repository=os.environ.get('CATALOG_REPOSITORY', 'gold'),
    gold_dsn=os.environ.get('GOLD_PG_DSN'),
    retrieval=os.environ.get('RETRIEVAL_PROVIDER', 'local'),
    session_store=os.environ.get('SESSION_STORE', 'postgres'),
    session_database_url=os.environ.get('SESSION_DATABASE_URL'),
    cors_origins=_origins(),
)
