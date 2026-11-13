#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
pg_bin="${PG_BINDIR:-$(pg_config --bindir)}"
test_port="${TEST_PG_PORT:-55441}"
test_dir="$(mktemp -d "${TMPDIR:-/tmp}/smart-store-test.XXXXXX")"
echo "Temporary PostgreSQL: $test_dir (127.0.0.1:$test_port)"
"$pg_bin/initdb" -D "$test_dir/data" -U smart_store --auth=trust --encoding=UTF8 --locale=C > "$test_dir/init.log"
cleanup() { "$pg_bin/pg_ctl" -D "$test_dir/data" -m fast stop > "$test_dir/stop.log" 2>&1 || true; }
trap cleanup EXIT
"$pg_bin/pg_ctl" -D "$test_dir/data" -l "$test_dir/postgres.log" -o "-h 127.0.0.1 -p $test_port -k $test_dir" start
"$pg_bin/createdb" -h 127.0.0.1 -p "$test_port" -U smart_store smart_store_test
export TEST_DB_URL="jdbc:postgresql://127.0.0.1:$test_port/smart_store_test"
export TEST_DB_USERNAME=smart_store
export TEST_DB_PASSWORD=
# verify = test + kiểm tra định dạng Java (Spotless)
./mvnw "-Dmaven.repo.local=${MAVEN_REPO_LOCAL:-.local-m2}" verify
python3 scripts/check-schema.py
[ -d node_modules ] || npm ci --no-audit --no-fund
npm run check
