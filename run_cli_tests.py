#!/usr/bin/env python3
"""Chạy 5 query độc lập qua chat CLI, chạy TRONG giới hạn quota Gemini.

Mỗi query chạy trong một process mới (không dùng chung history/state).
Giới hạn quota: 15 model requests/phút, 500 requests/ngày.

Cách giữ quota:
- Mỗi query Mode B tốn ~2-4 model calls (update + finish, có thể + inspect/retry).
- Nghỉ GIỮA_QUERY_SECONDS giữa các query để tổng số model calls không vượt 15/phút.
- Nếu nhận HTTP 429: chờ 65 giây rồi CHỈ retry 1 lần; vẫn 429 thì dừng hết
  để tiết kiệm quota ngày, không đốt tiếp các query còn lại.
- Báo cáo tổng số request ước tính ghi vào file kết quả.
"""
from __future__ import annotations

import re
import subprocess
import sys
import time
from pathlib import Path

# ====== Tuning quota (đổi số ở đây nếu Gemini đổi limit) ======
LIMIT_REQ_PER_MIN = 15
LIMIT_REQ_PER_DAY = 500
EST_MODEL_CALLS_PER_QUERY = 4   # Mode B: update + finish, dự phòng inspect/retry
QUERY_PAUSE_SECONDS = (EST_MODEL_CALLS_PER_QUERY / LIMIT_REQ_PER_MIN) * 60 + 5
QUOTA_RETRY_WAIT_SECONDS = 65
MAX_QUOTA_RETRIES = 1

QUERIES: list[tuple[str, str]] = [
    (
        "query-1-basic-hard-constraints",
        "Tôi cần một laptop để lập trình Python, chạy Docker và VS Code. "
        "Ngân sách tối đa 30 triệu đồng, RAM tối thiểu 16GB, SSD tối thiểu 512GB. "
        "Tôi ưu tiên máy nhẹ dưới 1,6kg và pin tốt. Hãy tư vấn 2–3 lựa chọn, "
        "nêu rõ điểm mạnh, điểm yếu và tiêu chí nào mỗi máy đáp ứng hoặc chưa đáp ứng.",
    ),
    (
        "query-2-no-match-tradeoff",
        "Tôi cần laptop dưới 15 triệu đồng nhưng muốn máy có GPU rời mạnh để chơi "
        "game AAA ở thiết lập cao, RAM 32GB, SSD 1TB, màn hình 2.5K 165Hz và pin "
        "dùng cả ngày. Hãy tìm sản phẩm phù hợp nhất.",
    ),
    (
        "query-3-soft-intents",
        "Tôi muốn một laptop để học đại học và làm văn phòng, ưu tiên thiết kế đẹp, "
        "mỏng nhẹ và dùng yên tĩnh. Tôi không có yêu cầu cụ thể về GPU. Ngân sách "
        "khoảng 20 triệu đồng. Hãy đề xuất một vài lựa chọn và giải thích sự đánh "
        "đổi giữa hiệu năng, trọng lượng và thời lượng pin.",
    ),
    (
        "query-4-evidence",
        "Hãy giới thiệu chi tiết mẫu laptop phù hợp nhất cho lập trình trong danh "
        "sách hiện có. Tôi muốn biết máy phù hợp với việc chạy IDE, Docker và "
        "nhiều tab trình duyệt như thế nào, có những hạn chế gì, và các nhận xét "
        "đó dựa trên tài liệu hoặc review nào. Không cần đề xuất thêm mẫu khác "
        "nếu chưa có đủ bằng chứng.",
    ),
    (
        "query-5-current-requirements",
        "Tôi cần một laptop để lập trình và chạy máy ảo, ngân sách tối đa 25 triệu "
        "đồng. Hãy đề xuất một vài mẫu. Sau đó, hãy nói rõ các yêu cầu hard và "
        "soft mà bạn đã hiểu.",
    ),
]

QUOTA_PATTERNS = re.compile(r'"error_code":\s*"model_unavailable"|[Hh]TTP 429|quota', re.I)


def is_quota_error(output: str) -> bool:
    return bool(QUOTA_PATTERNS.search(output))


def main() -> int:
    root = Path(__file__).resolve().parent
    output_path = root / "chatbot-independent-tests.txt"
    base_command = [sys.executable, "-m", "shopping_workflow.cli", "--json"]

    total_est_requests = 0
    stopped_by_quota = False

    with output_path.open("w", encoding="utf-8") as out:
        out.write(f"# Quota plan: ~{EST_MODEL_CALLS_PER_QUERY} model calls/query, "
                  f"pause {QUERY_PAUSE_SECONDS:.0f}s giữa query "
                  f"(limit {LIMIT_REQ_PER_MIN}/phút, {LIMIT_REQ_PER_DAY}/ngày)\n")
        out.flush()

        for index, (name, query) in enumerate(QUERIES):
            if total_est_requests >= LIMIT_REQ_PER_DAY:
                stopped_by_quota = True
                out.write(f"\n{name}: BỎ qua — hết ngân sách quota ngày\n")
                continue
            print(f"[{index + 1}/5] {name}...", flush=True)
            for attempt in range(MAX_QUOTA_RETRIES + 1):
                completed = subprocess.run(
                    [*base_command, "--query", query],
                    cwd=root,
                    env={**__import__("os").environ, "PYTHONPATH": str(root / "src")},
                    text=True,
                    capture_output=True,
                    check=False,
                )
                output = (completed.stdout or "") + (completed.stderr or "")
                total_est_requests += EST_MODEL_CALLS_PER_QUERY

                if is_quota_error(output) and attempt < MAX_QUOTA_RETRIES:
                    print(f"    429 — chờ {QUOTA_RETRY_WAIT_SECONDS}s rồi retry...", flush=True)
                    time.sleep(QUOTA_RETRY_WAIT_SECONDS)
                    continue
                break

            if is_quota_error(output):
                stopped_by_quota = True
                out.write(f"\n{'=' * 80}\n{name}\n{'=' * 80}\n")
                out.write(f"QUERY: {query}\n\n{output}\n\n"
                          f"EXIT_CODE: {completed.returncode}\n"
                          f"[QUOTA: dừng các query còn lại để tiết kiệm hạn/ngày]\n")
                out.flush()
                for remaining in QUERIES[index + 1:]:
                    out.write(f"\n{remaining[0]}: CHƯA CHẠY (quota)\n")
                break

            out.write(f"\n{'=' * 80}\n{name}\n{'=' * 80}\n")
            out.write(f"QUERY: {query}\n\n{output}\n\nEXIT_CODE: {completed.returncode}\n")
            out.flush()

            status = "OK" if '"status": "recommended"' in output else "CHECK"
            print(f"    {status} (ước tính dồn tích: {total_est_requests} calls)", flush=True)

            if index < len(QUERIES) - 1:
                time.sleep(QUERY_PAUSE_SECONDS)

    summary = (f"Xong. File: {output_path}\n"
               f"Ước tính model calls: {total_est_requests}/~{LIMIT_REQ_PER_DAY}\n"
               + ("Dừng sớm do quota — chưa chạy đủ 5 query." if stopped_by_quota
                  else "Đã chạy đủ 5 query."))
    print(summary)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
