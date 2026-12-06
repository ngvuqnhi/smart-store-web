#!/usr/bin/env bash
# Sao chép schema public, app, serving từ database nguồn sang database đích còn trống; phía nguồn chỉ đọc.
# Cách dùng: SOURCE_URL=... SOURCE_PASSWORD=... TARGET_URL=... TARGET_PASSWORD=... scripts/copy-database.sh [file-dump]
# TARGET_URL phải là kết nối trực tiếp (không qua pooler).

set -euo pipefail

: "${SOURCE_URL:?Thiếu SOURCE_URL}" "${TARGET_URL:?Thiếu TARGET_URL}"
SCHEMAS=(public app serving)
in_list=$(printf "'%s'," "${SCHEMAS[@]}"); in_list="(${in_list%,})"
dump="${1:-$(mktemp -d)/database.dump}"

host_of() { sed -E 's#^[a-z]+://([^@/]*@)?([^/?]*).*#\2#' <<<"$1"; }
src() { PGPASSWORD="${SOURCE_PASSWORD:-}" "$@"; }
dst() { PGPASSWORD="${TARGET_PASSWORD:-}" "$@"; }
src_sql() { { echo "SET default_transaction_read_only = on;"; cat; } | src "$psql" -X -q -At -v ON_ERROR_STOP=1 -d "$SOURCE_URL"; }
dst_sql() { dst "$psql" -X -q -At -v ON_ERROR_STOP=1 -d "$TARGET_URL"; }

case "$(host_of "$TARGET_URL")" in
    *-pooler.*) echo "TARGET_URL đang là kết nối qua pooler; dùng kết nối trực tiếp (bỏ \"-pooler\" khỏi host)." >&2; exit 1 ;;
esac

psql="${PG_BIN:+$PG_BIN/}psql"
target_major=$(dst "$psql" -X -At -d "$TARGET_URL" -c 'SHOW server_version_num' | cut -c1-2)
source_major=$(src "$psql" -X -At -d "$SOURCE_URL" -c 'SHOW server_version_num' | cut -c1-2)
PG_BIN="${PG_BIN:-/opt/homebrew/opt/postgresql@$target_major/bin}"
psql="$PG_BIN/psql"
tool_major=$("$PG_BIN/pg_dump" --version | sed -E 's/.* ([0-9]+)\..*/\1/')
echo "Nguồn: $(host_of "$SOURCE_URL") (Postgres $source_major) → đích: $(host_of "$TARGET_URL") (Postgres $target_major); công cụ $tool_major"
if [ "$tool_major" -lt "$source_major" ] || [ "$tool_major" -ne "$target_major" ]; then
    echo "Cần pg_dump bản $target_major (không cũ hơn nguồn $source_major): brew install postgresql@$target_major hoặc đặt PG_BIN." >&2
    exit 1
fi

existing=$(dst_sql <<SQL
SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname IN $in_list AND c.relkind IN ('r', 'm', 'p');
SQL
)
if [ "$existing" != 0 ]; then
    echo "Database đích đã có $existing bảng trong ${SCHEMAS[*]}; dừng để không ghi đè." >&2
    echo "Với Neon: dùng một nhánh mới, hoặc Reset from parent cho nhánh thử rồi chạy lại." >&2
    exit 1
fi

if [ -s "$dump" ]; then
    echo "Dùng lại file dump có sẵn: $dump"
else
    echo "1/5 Dump từ nguồn (chỉ đọc) → $dump"
    src "$PG_BIN/pg_dump" -Fc --no-owner --no-acl "${SCHEMAS[@]/#/--schema=}" --extension=vector \
        -f "$dump" -d "$SOURCE_URL"
fi

echo "2/5 Nạp vào đích"
list="$(dirname "$dump")/restore.list"
"$PG_BIN/pg_restore" -l "$dump" | grep -vE '^[0-9]+; [0-9]+ [0-9]+ (SCHEMA - public|COMMENT - SCHEMA public) ' >"$list"
dst "$PG_BIN/pg_restore" --no-owner --no-acl --exit-on-error --jobs=4 -L "$list" -d "$TARGET_URL" "$dump"

echo "3/5 Cập nhật thống kê cho bộ tối ưu truy vấn (ANALYZE)"
echo 'ANALYZE;' | dst_sql

compare() { # $1: tên phần đối chiếu, $2: câu truy vấn chạy ở cả hai bên
    local source_rows target_rows
    source_rows=$(echo "$2;" | src_sql | sort)
    target_rows=$(echo "$2;" | dst_sql | sort)
    if [ "$source_rows" = "$target_rows" ]; then
        echo "$target_rows" | column -t -s '|'
        echo "KHỚP $1."
    else
        echo "LỆCH $1 (<: nguồn, >: đích). Pipeline có đang ghi không?" >&2
        diff <(echo "$source_rows") <(echo "$target_rows") >&2 || true
        exit 1
    fi
}

echo "4/5 Đối chiếu số dòng từng bảng (danh sách bảng lấy từ nguồn; thiếu bảng ở đích thì báo lỗi)"
count_query=$(src_sql <<SQL
SELECT string_agg(format('SELECT %L, count(*) FROM %I.%I', n.nspname || '.' || c.relname, n.nspname, c.relname),
                  ' UNION ALL ' ORDER BY n.nspname, c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname IN $in_list AND c.relkind IN ('r', 'm', 'p');
SQL
)
compare "số dòng của mọi bảng" "$count_query"

echo "5/5 Đối chiếu cấu trúc"
compare "cấu trúc" "
SELECT 'schema', count(*) FROM pg_namespace WHERE nspname IN $in_list
UNION ALL SELECT 'index', count(*) FROM pg_indexes WHERE schemaname IN $in_list
UNION ALL SELECT 'ràng buộc ' || contype::text, count(*) FROM pg_constraint
    WHERE connamespace::regnamespace::text IN $in_list AND contype <> 'n' GROUP BY contype
UNION ALL SELECT 'sequence ' || schemaname || '.' || sequencename, coalesce(last_value, 0) FROM pg_sequences
    WHERE schemaname IN $in_list
UNION ALL SELECT 'view và materialized view', count(*) FROM pg_class
    WHERE relnamespace::regnamespace::text IN $in_list AND relkind IN ('v', 'm')
UNION ALL SELECT 'function', count(*) FROM pg_proc p WHERE pronamespace::regnamespace::text IN $in_list
    AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.objid = p.oid AND d.deptype = 'e')
UNION ALL SELECT 'trigger', count(*) FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid
    WHERE c.relnamespace::regnamespace::text IN $in_list AND NOT t.tgisinternal
UNION ALL SELECT 'bảng bật RLS', count(*) FROM pg_class
    WHERE relnamespace::regnamespace::text IN $in_list AND relrowsecurity
UNION ALL SELECT 'extension vector', count(*) FROM pg_extension WHERE extname = 'vector'"
echo "Xong: số dòng từng bảng và các thống kê cấu trúc đã kiểm tra khớp nguồn. Chưa đối chiếu nội dung từng dòng hoặc toàn bộ định nghĩa DDL."
