from pathlib import Path
import tempfile
import unittest
from uuid import uuid4

from shopping_workflow.api.store import SessionStore, SessionConflict, SessionNotFound


class SessionStoreTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.path = Path(self.folder.name)/'sessions.sqlite3'
        self.store = SessionStore(self.path)
        self.created = self.store.create()
        self.sid = self.created['session_id']
        self.token = self.created['session_token']

    def begin(self, query='hi', version=0, rid=None):
        return self.store.begin(self.sid, self.token, rid or str(uuid4()), query, version)

    def test_persist_restart_and_atomic_replay(self):
        lease = self.begin()
        lease.conversation.messages.append({'role': 'user', 'parts': [{'text': 'hi'}]})
        lease.conversation.requirements['category'] = 'laptop'
        response = dict(status='clarification_needed', answer='Budget?', selected_products=[])
        envelope = self.store.complete(lease, response, True)
        restored = SessionStore(self.path)
        replay = restored.begin(self.sid, self.token, lease.request_id, lease.query, 0)
        self.assertEqual(envelope, replay)
        second = restored.begin(self.sid, self.token, str(uuid4()), 'next', 1)
        self.assertEqual('laptop', second.conversation.requirements['category'])
        self.assertEqual(lease.conversation.messages, second.conversation.messages)
        restored.release(second)

    def test_busy_conflict_and_stale_version(self):
        lease = self.begin()
        with self.assertRaises(SessionConflict):
            self.begin()
        self.store.complete(lease, {'answer': 'ok'}, True)
        with self.assertRaises(SessionConflict):
            self.begin(version=0)

    def test_request_id_reuse_with_different_query_rejected(self):
        lease = self.begin()
        self.store.complete(lease, {'answer': 'ok'}, True)
        with self.assertRaises(SessionConflict):
            self.begin(query='different', rid=lease.request_id)

    def test_wrong_token_cannot_read_or_write(self):
        for method in (lambda: self.store.read(self.sid, 'wrong'),
                       lambda: self.store.begin(self.sid, 'wrong', 'id', 'hi', 0),
                       lambda: self.store.delete(self.sid, 'wrong')):
            with self.assertRaises(SessionNotFound):
                method()

    def test_failed_model_does_not_persist_modified_conversation(self):
        lease = self.begin()
        lease.conversation.requirements['category'] = 'laptop'
        self.store.complete(lease, {'metadata': {'error_code': 'model_unavailable'}}, False)
        snapshot = self.store.read(self.sid, self.token)
        self.assertEqual('', snapshot['requirements']['category'])
        self.assertEqual(1, snapshot['version'])
        self.assertEqual(1, len(snapshot['turns']))

    def test_delete_cascades_and_busy_delete_is_blocked(self):
        lease = self.begin()
        with self.assertRaises(SessionConflict):
            self.store.delete(self.sid, self.token)
        self.store.complete(lease, {'answer': 'ok'}, True)
        self.store.delete(self.sid, self.token)
        with self.assertRaises(SessionNotFound):
            self.store.read(self.sid, self.token)
        with self.store._connect() as db:
            self.assertEqual(0, db.execute('SELECT count(*) FROM turns').fetchone()[0])

    def test_expired_lease_cannot_commit_after_replacement(self):
        first = self.begin()
        with self.store._connect() as db:
            db.execute('UPDATE sessions SET busy_until=0 WHERE id=?', (self.sid,))
        second = self.begin()
        with self.assertRaises(SessionConflict):
            self.store.complete(first, {'answer':'old'}, True)
        self.store.release(first)
        self.assertTrue(self.store.read(self.sid, self.token)['busy'])
        self.store.release(second)

    def test_pagination_and_no_token_or_model_trace_in_public_history(self):
        for version in range(3):
            lease = self.begin(version=version)
            lease.conversation.messages.append({'parts': [{'thoughtSignature': 'internal'}]})
            self.store.complete(lease, {'answer':str(version)}, True)
        first = self.store.read(self.sid, self.token, limit=2)
        second = self.store.read(self.sid, self.token, after=first['next_after'], limit=2)
        self.assertTrue(first['has_more'])
        self.assertEqual(1, len(second['turns']))
        self.assertNotIn('internal', str(first))
        self.assertNotIn(self.token, str(first))
