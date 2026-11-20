"""Build a Gold-backed CatalogRepository. psycopg is imported only here, only
when the Gold store is actually selected, so the fixture path stays driver-free.
"""
from __future__ import annotations

from .pg_repository import GoldPgRepository


def build_gold_repository(dsn: str, *, autocommit: bool = True) -> GoldPgRepository:
    """Open a read-only psycopg connection and wrap it as a CatalogRepository.

    `autocommit=True` avoids long write transactions during read-heavy advisor
    turns; the serving store is only written by the sync job, never the advisor.
    """
    import psycopg  # driver required only on this path
    conn = psycopg.connect(dsn, autocommit=autocommit)
    return GoldPgRepository(conn)
