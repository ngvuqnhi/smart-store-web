# Neon session database setup

Session storage is application-owned and must be separate from the Gold serving database.

Use two DSNs:

```env
GOLD_PG_DSN=postgresql://.../<gold-database>?sslmode=require
SESSION_STORE=postgres
SESSION_DATABASE_URL=postgresql://.../shopping_advisor_app?sslmode=require
```

Do not commit either DSN or any password. The Neon connection string should include
`sslmode=require`; use the pooled connection string for the Render web service when
appropriate for the Neon plan.

The application creates only `app_sessions` and `app_turns` through
`src/shopping_workflow/api/session_schema.sql`. It does not create or modify Gold
catalog tables. The runtime also executes the same `CREATE TABLE IF NOT EXISTS`
schema during startup, so an empty `shopping_advisor_app` database is sufficient.

Install the PostgreSQL extra:

```bash
.venv/bin/python -m pip install -e '.[api,gold,test]'
```

Run the API with Gold and PostgreSQL sessions:

```bash
export GOLD_PG_DSN='postgresql://.../<gold-database>?sslmode=require'
export SESSION_DATABASE_URL='postgresql://.../shopping_advisor_app?sslmode=require'
export SESSION_STORE=postgres
PYTHONPATH=src .venv/bin/python -m shopping_workflow.api \
  --repository gold \
  --gold-dsn "$GOLD_PG_DSN" \
  --session-store postgres \
  --session-database-url "$SESSION_DATABASE_URL"
```

Run the contract test without a live database:

```bash
PYTHONPATH=src .venv/bin/python -m unittest tests.test_postgres_store -v
```

Run the Neon integration test only after setting `SESSION_DATABASE_URL`:

```bash
PYTHONPATH=src .venv/bin/python -m unittest tests.test_postgres_session_integration -v
```

The integration test creates a temporary session and deletes it in teardown. It
does not inspect or modify Gold tables. Use a dedicated application database/role
for this test rather than a DE sync credential.

SQLite remains available for local/offline tests:

```env
SESSION_STORE=sqlite
SESSION_DATABASE_PATH=.cache/shopping/sessions.sqlite3
```
