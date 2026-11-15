#!/usr/bin/env bash
# Nạp biến từ .env rồi chạy web (macOS/Linux); tương đương run-supabase.ps1 trên Windows.
# Dùng: ./run-supabase.sh            (mặc định: spring-boot:run)
#       ./run-supabase.sh verify     (truyền tham số khác cho Maven)
set -euo pipefail
cd "$(dirname "$0")"

if [ ! -f .env ]; then
    echo "Không tìm thấy .env. Hãy tạo file .env từ .env.example trước." >&2
    exit 1
fi

# Đọc từng dòng KEY=VALUE thay vì `source`, để ký tự như $ trong mật khẩu không bị shell diễn giải.
while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    line="${line#"${line%%[![:space:]]*}"}"
    line="${line%"${line##*[![:space:]]}"}"
    if [ -z "$line" ] || [ "${line:0:1}" = "#" ]; then continue; fi
    if [[ "$line" != *=* ]]; then
        echo "Dòng trong .env không hợp lệ (thiếu dấu =): ${line%%=*}" >&2
        exit 1
    fi
    name="${line%%=*}"
    value="${line#*=}"
    name="${name%"${name##*[![:space:]]}"}"
    value="${value#"${value%%[![:space:]]*}"}"
    if [[ ! "$name" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]]; then
        echo "Tên biến không hợp lệ trong .env: $name" >&2
        exit 1
    fi
    if [ ${#value} -ge 2 ] && { [[ "$value" == \"*\" ]] || [[ "$value" == \'*\' ]]; }; then
        value="${value:1:${#value}-2}"
    fi
    export "$name=$value"
done < .env

if [ $# -eq 0 ]; then set -- spring-boot:run; fi
exec ./mvnw "$@"
