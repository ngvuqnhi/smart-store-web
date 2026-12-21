="""Fetch product listing pages from Neon product_url values and export RAG
sidecar documents (explicit exports; run locally, never inside the agent).

Reads the serving store with SELECT-only SQL (safe for the ai_readonly
role), downloads each eligible product's listing page, extracts readable
text, and writes JSONL ready for scripts/ingest_rag_sidecar.py. No LLM,
no vector DB, no writes to Neon — output is an explicit file, per the
evidence contract.

Usage (local machine, .venv):
  export GOLD_PG_DSN="<ai_readonly>"
  PYTHONPATH=src .venv/bin/python scripts/crawl_product_docs.py \
      --category laptop --limit 50 --out /tmp/rag_docs.jsonl --delay 1.0

License note: fetched pages are stored with source_url + observed_at for
provenance; verify each source's terms before public use (see
docs/RAG_DOCUMENTS_DE_SPEC.md §2).
"""
from __future__ import annotations
import argparse, hashlib, html, json, os, re, sys, time
from datetime import datetime, timezone
from urllib.parse import urlparse
from urllib.request import Request, urlopen

UA = "shopping-advisor-rag/0.1 (demo; explicit export for internal use)"

_SQL = """
SELECT p.product_key, p.name, p.brand, p.product_url,
       (SELECT o.retailer FROM catalog_offer o
        WHERE o.product_key = p.product_key AND o.eligible = TRUE
        ORDER BY o.offer_id LIMIT 1) AS retailer
FROM catalog_product p
JOIN catalog_offer o ON o.product_key = p.product_key
WHERE p.category_code = %s AND p.is_active = TRUE
  AND o.eligible = TRUE AND o.price_vnd > 0 AND o.stock_quantity > 0
ORDER BY p.product_key
LIMIT %s
"""

def clean_html(raw: str, fallback_title: str) -> tuple[str, str]:
    """Extract readable text deterministically; returns (title, body)."""
    title_m = re.search(r"<title[^>]*>(.*?)</title>", raw, re.I | re.S)
    title = html.unescape(title_m.group(1)).strip() if title_m else fallback_title
    raw = re.sub(r"(?is)<(script|style|noscript)[^>]*>.*?</\1>", " ", raw)
    text = re.sub(r"(?s)<[^>]+>", "\n", raw)
    text = html.unescape(text)
    seen: set[str] = set()
    body_lines = []
    for line in text.splitlines():
        line = re.sub(r"\s+", " ", line).strip()
        if len(line) < 25:
            continue
        key = line.casefold()
        if key in seen:
            continue
        seen.add(key)
        body_lines.append(line)
    return title, "\n".join(body_lines)[:60_000]

def fetch_document(row, fetched_at: str):
    product_key, name, brand, product_url, retailer = row
    if not product_url or urlparse(product_url).scheme not in ("http", "https"):
        return None
    try:
        request = Request(product_url, headers={"User-Agent": UA})
        with urlopen(request, timeout=20) as response:
            raw = response.read().decode("utf-8", "replace")
    except Exception:
        return None
    title, body = clean_html(raw, name or product_url)
    if not body or len(body) < 200:
        return None
    text = f"{title}\n{body}"
    digest = hashlib.sha256(text.encode()).hexdigest()[:16]
    return {
        "document_id": f"pg-{product_key}::{digest}",
        "product_id": product_key,
        "document_type": "product_page",
        "title": title,
        "text": text,
        "source_url": product_url,
        "source_name": retailer or brand or product_url,
        "license_note": "explicit demo export; verify source terms before public use",
        "observed_at": fetched_at,
        "is_mock": False,
        "content_hash": digest,
    }

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--category", required=True)
    parser.add_argument("--limit", type=int, default=50)
    parser.add_argument("--out", required=True)
    parser.add_argument("--delay", type=float, default=1.0,
                        help="seconds between HTTP requests")
    parser.add_argument("--gold-dsn", default=os.getenv("GOLD_PG_DSN"))
    args = parser.parse_args()
    if not args.gold_dsn:
        sys.exit("Set GOLD_PG_DSN (ai_readonly) or pass --gold-dsn")

    import psycopg
    conn = psycopg.connect(args.gold_dsn, autocommit=True)
    try:
        cur = conn.cursor()
        cur.execute(_SQL, (args.category, args.limit))
        rows = cur.fetchall()
    finally:
        conn.close()

    fetched_at = datetime.now(timezone.utc).isoformat()
    written = 0
    with open(args.out, "w", encoding="utf-8") as handle:
        for index, row in enumerate(rows):
            doc = fetch_document(row, fetched_at)
            if doc:
                handle.write(json.dumps(doc, ensure_ascii=False) + "\n")
                written += 1
            if args.delay and index < len(rows) - 1:
                time.sleep(args.delay)
    print(f"wrote {written}/{len(rows)} documents to {args.out}")

if __name__ == "__main__":
    main()
