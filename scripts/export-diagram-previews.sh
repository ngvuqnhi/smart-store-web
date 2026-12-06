#!/usr/bin/env bash
# Xuất sheet tổng quan của từng sơ đồ draw.io thành ảnh xem trước trong docs/diagrams/previews.
set -euo pipefail
cd "$(dirname "$0")/.."

drawio="${DRAWIO:-$(command -v drawio || echo /Applications/draw.io.app/Contents/MacOS/draw.io)}"
if [ ! -x "$drawio" ]; then
    echo "Không tìm thấy draw.io. Cài draw.io Desktop hoặc đặt DRAWIO=<đường dẫn tới file chạy>." >&2
    exit 1
fi

mkdir -p docs/diagrams/previews
for file in docs/diagrams/*.drawio; do
    name="$(basename "$file" .drawio)"
    "$drawio" --export --format png --output "docs/diagrams/previews/$name.png" "$file" >/dev/null 2>&1
    echo "Đã xuất docs/diagrams/previews/$name.png"
done
