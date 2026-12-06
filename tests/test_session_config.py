import os
import tempfile
import unittest
from unittest.mock import patch

from shopping_workflow.api.app import create_app


class SessionConfigTest(unittest.TestCase):
    def test_empty_store_env_defaults_to_sqlite(self):
        with tempfile.TemporaryDirectory() as folder:
            with patch.dict(os.environ, {'SESSION_STORE': ''}, clear=False):
                app = create_app(store_path=os.path.join(folder, 'sessions.sqlite3'))
                with app.router.lifespan_context(app):
                    self.assertTrue(hasattr(app.state, 'store'))

    def test_postgresql_alias_is_accepted_until_dsn_check(self):
        with patch.dict(os.environ, {'SESSION_STORE': 'postgresql', 'SESSION_DATABASE_URL': ''}, clear=False):
            app = create_app()
            with self.assertRaises(RuntimeError) as error:
                with app.router.lifespan_context(app):
                    pass
            self.assertIn('SESSION_DATABASE_URL', str(error.exception))


if __name__ == '__main__':
    unittest.main()
