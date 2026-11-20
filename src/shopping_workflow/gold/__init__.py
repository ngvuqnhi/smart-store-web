"""Gold serving-store layer: fail-closed EAV parser, PG schema, sync and adapter.

The parser is shared between the demo path (JSON sample) and the production
sync job. The PG repository is a read-model of Gold; Gold stays the single
source of truth. `psycopg` is only needed by `sync.run` and the PG adapter,
never by the fixture path.
"""
from .parser import GoldSpecParser
from .pg_repository import GoldPgRepository
from .sync import build_load, load_sample, run
from .factory import build_gold_repository

__all__ = [
    'GoldSpecParser',
    'GoldPgRepository',
    'build_load',
    'load_sample',
    'run',
    'build_gold_repository',
]
