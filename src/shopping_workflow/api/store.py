"""SQLite conversations with capability tokens, idempotency and leased turns."""
from contextlib import contextmanager
import hashlib
import hmac
import json
from pathlib import Path
import secrets
import sqlite3
import time
from uuid import uuid4

from ..schemas.requirements import empty_requirements


from .session_types import SessionNotFound, SessionConflict, TurnLease, check_pending, new_lease_id



class SessionStore:
    def __init__(self, path, lease_seconds=1200):
        self.path = Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        if not 1 <= lease_seconds <= 3600:
            raise ValueError('lease_seconds must be 1–3600')
        self.lease_seconds = lease_seconds
        with self._connect() as db:
            db.executescript('''
                CREATE TABLE IF NOT EXISTS sessions (
                    id TEXT PRIMARY KEY, token_hash TEXT NOT NULL,
                    version INTEGER NOT NULL DEFAULT 0,
                    messages TEXT NOT NULL, requirements TEXT NOT NULL,
                    lease_id TEXT, busy_until REAL, created_at REAL NOT NULL,
                    subject_id TEXT
                );
                CREATE TABLE IF NOT EXISTS turns (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                    request_id TEXT NOT NULL, query TEXT NOT NULL, result TEXT NOT NULL,
                    created_at REAL NOT NULL, UNIQUE(session_id, request_id)
                );
            ''')
            db.execute('BEGIN IMMEDIATE')
            if 'subject_id' not in {r['name'] for r in db.execute('PRAGMA table_info(sessions)')}:
                db.execute('ALTER TABLE sessions ADD COLUMN subject_id TEXT')

    @contextmanager
    def _connect(self):
        db = sqlite3.connect(self.path, timeout=5)
        db.row_factory = sqlite3.Row
        db.execute('PRAGMA foreign_keys=ON')
        try:
            with db:
                yield db
        finally:
            db.close()

    @staticmethod
    def _digest(token):
        return hashlib.sha256(token.encode()).hexdigest()

    def _authorized(self, db, session_id, token):
        row = db.execute('SELECT * FROM sessions WHERE id=?', (session_id,)).fetchone()
        expected = row['token_hash'] if row else '0'*64
        if not hmac.compare_digest(expected, self._digest(token)) or row is None:
            raise SessionNotFound()
        return row

    def create(self, subject_id: str | None = None):
        session_id, token = str(uuid4()), secrets.token_urlsafe(32)
        with self._connect() as db:
            db.execute('INSERT INTO sessions(id,token_hash,messages,requirements,created_at,subject_id) VALUES(?,?,?,?,?,?)',
                       (session_id, self._digest(token), '[]', json.dumps(empty_requirements()), time.time(), subject_id))
        return dict(session_id=session_id, session_token=token, version=0, subject_id=subject_id)

    def read(self, session_id, token, after=0, limit=50):
        if after < 0 or not 1 <= limit <= 100:
            raise ValueError('Invalid pagination')
        with self._connect() as db:
            row = self._authorized(db, session_id, token)
            turns = db.execute('SELECT * FROM turns WHERE session_id=? AND id>? ORDER BY id LIMIT ?',
                               (session_id, after, limit+1)).fetchall()
        page = turns[:limit]
        return dict(session_id=session_id, version=row['version'],
                    requirements=json.loads(row['requirements']),
                    busy=bool(row['lease_id'] and row['busy_until'] > time.time()),
                    subject_id=row['subject_id'],
                    turns=[dict(id=t['id'], request_id=t['request_id'], query=t['query'],
                                result=json.loads(t['result']), created_at=t['created_at']) for t in page],
                    has_more=len(turns)>limit, next_after=page[-1]['id'] if page else after)

    def begin(self, session_id, token, request_id, query, expected_version):
        """Return cached result or exclusive lease; never hold DB lock during model calls."""
        with self._connect() as db:
            db.execute('BEGIN IMMEDIATE')
            row = self._authorized(db, session_id, token)
            previous = db.execute('SELECT query,result FROM turns WHERE session_id=? AND request_id=?',
                                  (session_id, request_id)).fetchone()
            if previous:
                if previous['query'] != query:
                    raise SessionConflict('request_id was already used for different text', 'request_id_reused')
                return json.loads(previous['result'])
            if row['lease_id'] and row['busy_until'] > time.time():
                check_pending(row['lease_id'], request_id, query)
            if row['version'] != expected_version:
                raise SessionConflict('Session version changed; fetch the latest session first', 'version_conflict')
            lease_id = new_lease_id(request_id, query)
            db.execute('UPDATE sessions SET lease_id=?,busy_until=? WHERE id=?',
                       (lease_id, time.time()+self.lease_seconds, session_id))
            from ..agent.advisor import Conversation
            return TurnLease(session_id, lease_id, request_id, query, row['version'],
                             Conversation(messages=json.loads(row['messages']),
                                          requirements=json.loads(row['requirements'])),
                             subject_id=row['subject_id'])

    def complete(self, lease, response, commit_state):
        envelope = dict(request_id=lease.request_id, version=lease.version+1, response=response)
        with self._connect() as db:
            db.execute('BEGIN IMMEDIATE')
            row = db.execute('SELECT * FROM sessions WHERE id=?', (lease.session_id,)).fetchone()
            if row is None or row['lease_id'] != lease.lease_id or row['version'] != lease.version:
                raise SessionConflict('Turn lease was superseded; refresh the session', 'lease_superseded')
            messages = json.dumps(lease.conversation.messages, ensure_ascii=False, allow_nan=False) if commit_state else row['messages']
            requirements = json.dumps(lease.conversation.requirements, ensure_ascii=False, allow_nan=False) if commit_state else row['requirements']
            db.execute('UPDATE sessions SET version=?, messages=?, requirements=?, lease_id=NULL,busy_until=NULL WHERE id=?',
                       (lease.version+1, messages, requirements, lease.session_id))
            db.execute('INSERT INTO turns(session_id,request_id,query,result,created_at) VALUES(?,?,?,?,?)',
                       (lease.session_id, lease.request_id, lease.query,
                        json.dumps(envelope, ensure_ascii=False, allow_nan=False), time.time()))
        return envelope

    def release(self, lease):
        with self._connect() as db:
            db.execute('UPDATE sessions SET lease_id=NULL,busy_until=NULL WHERE id=? AND lease_id=?',
                       (lease.session_id, lease.lease_id))

    def delete(self, session_id, token):
        with self._connect() as db:
            db.execute('BEGIN IMMEDIATE')
            row = self._authorized(db, session_id, token)
            if row['lease_id'] and row['busy_until'] > time.time():
                raise SessionConflict('Cannot delete a session while processing a message', 'session_busy')
            db.execute('DELETE FROM sessions WHERE id=?', (session_id,))

