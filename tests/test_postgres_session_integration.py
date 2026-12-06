import os
import unittest

try:
    import psycopg  # noqa: F401
except ImportError:
    psycopg = None

from shopping_workflow.api.postgres_store import PostgresSessionStore


@unittest.skipUnless(psycopg and os.environ.get('SESSION_DATABASE_URL'),
                     'requires psycopg and SESSION_DATABASE_URL')
class PostgresSessionIntegrationTest(unittest.TestCase):
    def setUp(self):
        self.store = PostgresSessionStore(os.environ['SESSION_DATABASE_URL'])
        self.created = self.store.create()

    def tearDown(self):
        self.store.delete(self.created['session_id'], self.created['session_token'])

    def test_create_and_read_persistent_session(self):
        snapshot = self.store.read(self.created['session_id'], self.created['session_token'])
        self.assertEqual(0, snapshot['version'])
        self.assertEqual([], snapshot['turns'])


if __name__ == '__main__':
    unittest.main()
