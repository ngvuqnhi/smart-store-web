"""PostgreSQL-backed session store for persistent multi-instance deployments."""
from contextlib import contextmanager
import hashlib
import hmac
import json
import secrets
import time
from uuid import uuid4

from ..schemas.requirements import empty_requirements


# Imported lazily in begin() so storage contract tests do not require LangGraph.


from .session_types import SessionNotFound, SessionConflict, TurnLease, check_pending, new_lease_id


# Conversation is imported lazily in begin() to keep storage contract imports light.


def _conversation(messages, requirements):
    from ..agent.advisor import Conversation
    return Conversation(messages=messages, requirements=requirements)




SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS app_sessions (
    id TEXT PRIMARY KEY,
    token_hash TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 0,
    messages JSONB NOT NULL,
    requirements JSONB NOT NULL,
    lease_id TEXT,
    busy_until DOUBLE PRECISION,
    created_at DOUBLE PRECISION NOT NULL,
    subject_id TEXT
);
CREATE TABLE IF NOT EXISTS app_turns (
    id BIGSERIAL PRIMARY KEY,
    session_id TEXT NOT NULL REFERENCES app_sessions(id) ON DELETE CASCADE,
    request_id TEXT NOT NULL,
    query TEXT NOT NULL,
    result JSONB NOT NULL,
    created_at DOUBLE PRECISION NOT NULL,
    UNIQUE(session_id, request_id)
);
CREATE INDEX IF NOT EXISTS app_turns_session_cursor_idx
    ON app_turns(session_id, id);
"""


class PostgresSessionStore:
    """SessionStore-compatible implementation using psycopg transactions."""

    def __init__(self, dsn, lease_seconds=1200, connection_factory=None):
        if not isinstance(dsn, str) or not dsn.strip():
            raise ValueError('PostgreSQL session DSN is required')
        if not 1 <= lease_seconds <= 3600:
            raise ValueError('lease_seconds must be 1–3600')
        if connection_factory is None:
            try:
                import psycopg
                from psycopg.rows import dict_row
            except ImportError:
                raise ValueError('Install project[gold] to use PostgreSQL sessions') from None
            connection_factory = lambda url: psycopg.connect(url, row_factory=dict_row, connect_timeout=10)
        self.dsn = dsn
        self.lease_seconds = lease_seconds
        self._connect_fn = connection_factory
        self._initialize()

    @contextmanager
    def _connect(self):
        connection = self._connect_fn(self.dsn)
        try:
            with connection:
                yield connection
        finally:
            connection.close()

    def _initialize(self):
        with self._connect() as db:
            with db.cursor() as cursor:
                cursor.execute(SCHEMA_SQL)
                # Older deployments predate Explicit Profile. Avoid a DDL
                # lock on normal startup when the column is already present.
                cursor.execute("SELECT 1 FROM pg_attribute WHERE attrelid='app_sessions'::regclass "
                               "AND attname='subject_id' AND NOT attisdropped")
                if not cursor.fetchone():
                    cursor.execute('ALTER TABLE app_sessions ADD COLUMN IF NOT EXISTS subject_id TEXT')

    @staticmethod
    def _digest(token):
        return hashlib.sha256(token.encode()).hexdigest()

    def _authorized(self, cursor, session_id, token, for_update=False):
        sql = 'SELECT * FROM app_sessions WHERE id=%s'
        if for_update:
            sql += ' FOR UPDATE'
        cursor.execute(sql, (session_id,))
        row = cursor.fetchone()
        expected = row['token_hash'] if row else '0' * 64
        if row is None or not hmac.compare_digest(expected, self._digest(token)):
            raise SessionNotFound()
        return row

    def create(self, subject_id: str | None = None):
        session_id, token = str(uuid4()), secrets.token_urlsafe(32)
        with self._connect() as db:
            with db.cursor() as cursor:
                cursor.execute(
                    'INSERT INTO app_sessions(id,token_hash,messages,requirements,created_at,subject_id) '
                    'VALUES(%s,%s,%s::jsonb,%s::jsonb,%s,%s)',
                    (session_id, self._digest(token), json.dumps([]),
                     json.dumps(empty_requirements()), time.time(), subject_id),
                )
        return dict(session_id=session_id, session_token=token, version=0, subject_id=subject_id)

    def read(self, session_id, token, after=0, limit=50):
        if after < 0 or not 1 <= limit <= 100:
            raise ValueError('Invalid pagination')
        with self._connect() as db:
            with db.cursor() as cursor:
                row = self._authorized(cursor, session_id, token)
                cursor.execute(
                    'SELECT id,request_id,query,result,created_at FROM app_turns '
                    'WHERE session_id=%s AND id>%s ORDER BY id LIMIT %s',
                    (session_id, after, limit + 1),
                )
                turns = cursor.fetchall()
        page = turns[:limit]
        return dict(
            session_id=session_id,
            version=row['version'],
            requirements=row['requirements'],
            busy=bool(row['lease_id'] and row['busy_until'] > time.time()),
            subject_id=row['subject_id'],
            turns=[dict(id=t['id'], request_id=t['request_id'], query=t['query'],
                        result=t['result'], created_at=t['created_at']) for t in page],
            has_more=len(turns) > limit,
            next_after=page[-1]['id'] if page else after,
        )

    def begin(self, session_id, token, request_id, query, expected_version):
        with self._connect() as db:
            with db.cursor() as cursor:
                row = self._authorized(cursor, session_id, token, for_update=True)
                cursor.execute(
                    'SELECT query,result FROM app_turns WHERE session_id=%s AND request_id=%s',
                    (session_id, request_id),
                )
                previous = cursor.fetchone()
                if previous:
                    if previous['query'] != query:
                        raise SessionConflict('request_id was already used for different text', 'request_id_reused')
                    return previous['result']
                if row['lease_id'] and row['busy_until'] > time.time():
                    check_pending(row['lease_id'], request_id, query)
                if row['version'] != expected_version:
                    raise SessionConflict('Session version changed; fetch the latest session first', 'version_conflict')
                lease_id = new_lease_id(request_id, query)
                cursor.execute(
                    'UPDATE app_sessions SET lease_id=%s,busy_until=%s WHERE id=%s',
                    (lease_id, time.time() + self.lease_seconds, session_id),
                )
        return TurnLease(
            session_id, lease_id, request_id, query, row['version'],
            _conversation(row['messages'], row['requirements']),
            subject_id=row['subject_id'],
        )

    def complete(self, lease, response, commit_state):
        envelope = dict(request_id=lease.request_id, version=lease.version + 1, response=response)
        with self._connect() as db:
            with db.cursor() as cursor:
                cursor.execute('SELECT * FROM app_sessions WHERE id=%s FOR UPDATE', (lease.session_id,))
                row = cursor.fetchone()
                if row is None or row['lease_id'] != lease.lease_id or row['version'] != lease.version:
                    raise SessionConflict('Turn lease was superseded; refresh the session', 'lease_superseded')
                messages = lease.conversation.messages if commit_state else row['messages']
                requirements = lease.conversation.requirements if commit_state else row['requirements']
                cursor.execute(
                    'UPDATE app_sessions SET version=%s,messages=%s::jsonb,requirements=%s::jsonb, '
                    'lease_id=NULL,busy_until=NULL WHERE id=%s',
                    (lease.version + 1, json.dumps(messages, ensure_ascii=False),
                     json.dumps(requirements, ensure_ascii=False), lease.session_id),
                )
                cursor.execute(
                    'INSERT INTO app_turns(session_id,request_id,query,result,created_at) '
                    'VALUES(%s,%s,%s,%s::jsonb,%s)',
                    (lease.session_id, lease.request_id, lease.query,
                     json.dumps(envelope, ensure_ascii=False), time.time()),
                )
        return envelope

    def release(self, lease):
        with self._connect() as db:
            with db.cursor() as cursor:
                cursor.execute(
                    'UPDATE app_sessions SET lease_id=NULL,busy_until=NULL '
                    'WHERE id=%s AND lease_id=%s',
                    (lease.session_id, lease.lease_id),
                )

    def delete(self, session_id, token):
        with self._connect() as db:
            with db.cursor() as cursor:
                row = self._authorized(cursor, session_id, token, for_update=True)
                if row['lease_id'] and row['busy_until'] > time.time():
                    raise SessionConflict('Cannot delete a session while processing a message', 'session_busy')
                cursor.execute('DELETE FROM app_sessions WHERE id=%s', (session_id,))

