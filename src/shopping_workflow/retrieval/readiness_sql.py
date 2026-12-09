"""Portable SQL snippets for category readiness extraction from Gold PG."""

CATEGORY_COUNTS_SQL = """
SELECT p.category_code,
       COUNT(*) AS products,
       COUNT(*) FILTER (WHERE p.is_active) AS active_products,
       COUNT(o.offer_id) AS offers,
       COUNT(o.offer_id) FILTER (
           WHERE o.availability_status = 'IN_STOCK'
             AND o.price_vnd > 0
             AND COALESCE(o.stock_quantity, 0) > 0
       ) AS in_stock_offers
FROM catalog_product p
LEFT JOIN catalog_offer o ON o.product_key = p.product_key
GROUP BY p.category_code
ORDER BY p.category_code
"""

ATTRIBUTE_COUNTS_SQL = """
SELECT p.category_code, a.attribute, COUNT(*) AS attribute_count
FROM catalog_product p
JOIN catalog_attribute a ON a.product_key = p.product_key
WHERE a.value_status = 'ok'
GROUP BY p.category_code, a.attribute
ORDER BY p.category_code, attribute_count DESC, a.attribute
"""
