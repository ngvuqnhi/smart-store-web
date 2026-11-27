"""Read-only profiling of Neon catalog_product for RAG document planning.

SELECT-only; safe for the dedicated ai_readonly role. Prints per-category
identity quality so we can pick the RAG vertical slice before crawling.

Usage: GOLD_PG_DSN=<ai_readonly> PYTHONPATH=src .venv/bin/python scripts/rag_profile_neon.py
"""
import os
import sys

import psycopg

QUERIES = {
    "per_category_counts": """
        SELECT category_code, COUNT(*) AS products,
               COUNT(*) FILTER (WHERE product_url IS NOT NULL AND product_url <> '') AS with_product_url,
               COUNT(*) FILTER (WHERE description IS NOT NULL AND description <> '') AS with_description,
               COUNT(*) FILTER (WHERE source IS NOT NULL) AS with_source,
               COUNT(*) FILTER (WHERE name ~* '\\s') AS names_with_spaces
        FROM catalog_product
        GROUP BY category_code
        ORDER BY products DESC, category_code
    """,
    "brand_name_dupes_top_category": """
        -- How often (brand, lower(name)) collides across distinct products:
        -- collision means tier-2 deterministic matching cannot auto-link documents.
        SELECT category_code, brand, lower(name) AS norm_name, COUNT(*) AS dupes,
               COUNT(DISTINCT source) AS distinct_sources
        FROM catalog_product
        WHERE category_code = %s
        GROUP BY category_code, brand, lower(name)
        HAVING COUNT(*) > 1
        ORDER BY dupes DESC
        LIMIT 40
    """,
    "source_distribution": """
        SELECT category_code, source, COUNT(*) AS products,
               COUNT(*) FILTER (WHERE product_url IS NOT NULL AND product_url <> '') AS with_url
        FROM catalog_product
        WHERE category_code = %s
        GROUP BY category_code, source
        ORDER BY products DESC
    """,
    "eligible_products": """
        SELECT COUNT(DISTINCT p.product_key)
        FROM catalog_product p
        JOIN catalog_offer o ON o.product_key = p.product_key
        WHERE p.category_code = %s
          AND o.eligible = TRUE AND o.price_vnd > 0 AND o.stock_quantity > 0
    """,
    "attribute_coverage": """
        SELECT attribute,
               COUNT(DISTINCT p.product_key) AS products_with,
               COUNT(DISTINCT p.product_key) FILTER (WHERE a.value_status = 'ok') AS ok_count,
               COUNT(DISTINCT p.product_key) FILTER (WHERE a.value_status = 'ambiguous') AS ambiguous_count
        FROM catalog_attribute a
        JOIN catalog_product p USING (product_key)
        WHERE p.category_code = %s
        GROUP BY attribute
        ORDER BY products_with DESC
        LIMIT 30
    """,
    "sample_names": """
        SELECT product_key, source, brand, name, product_url
        FROM catalog_product
        WHERE category_code = %s
        ORDER BY product_key
        LIMIT 25
    """,
}


def main() -> None:
    dsn = os.environ.get("GOLD_PG_DSN")
    if not dsn:
        sys.exit("Set GOLD_PG_DSN (ai_readonly role), e.g.\n"
                 "  export GOLD_PG_DSN=\"$(sed -n 's/^GOLD_PG_DSN=//p' .env | tr -d '\"')\"")
    top_cats = (
        "laptop, computer_monitors, desktop_computers, "
        "gaming_devices, office_equipment, wifi, computer_components"
    )
    with psycopg.connect(dsn, autocommit=True) as conn:
        with conn.cursor() as cur:
            cur.execute("SELECT category_code, COUNT(*) FROM catalog_product "
                        "GROUP BY category_code ORDER BY COUNT(*) DESC LIMIT 8")
            print(f"== Top categories ==\n")
            for cat, n in cur.fetchall():
                print(f"  {cat:<28} {n}")
            print(f"\nSuggested slice candidates (override with SLICE_CATEGORIES=csv): {top_cats}")
            for cat in (os.environ.get("SLICE_CATEGORIES") or top_cats).split(","):
                cat = cat.strip()
                if not cat:
                    continue
                params = {"cat": cat}
                print(f"\n== Category: {cat} ==")
                for label, sql in QUERIES.items():
                    print(f"-- {label}")
                    if '%s' in sql:
                        cur.execute(sql, (cat,))
                    else:
                        cur.execute(sql)
                    for row in cur.fetchall():
                        print("   ", " | ".join("" if v is None else str(v) for v in row))


if __name__ == "__main__":
    main()
