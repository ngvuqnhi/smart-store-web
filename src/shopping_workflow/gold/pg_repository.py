"""PostgreSQL CatalogRepository adapter (docs/DATA_CONTRACT.md §4b).

Read-model of Gold, populated by `sync.py`. Implements the exact
`tools/catalog.py` protocol so `ProductTools` needs no changes:

* `list_products`/`get_products` return the fixture product-dict shape
  (`product_id`, `category`, `name`, `brand`, `is_active`, `attributes`,
  `offers`);
* `attributes` contains only `value_status='ok'` values (fail-closed:
  ambiguous/missing/unparseable rows stay in `catalog_attribute` for audit
  but never reach the tools, so a hard filter can never read an invented
  number);
* `list_products` returns every product in the category (the tools own
  the `is_active`/eligibility filter, exactly like the fixture repository);
* one row per current offer; `availability_status` is IN_STOCK only for
  eligible offers (price OK + price>0 + stock>0), so the tools' existing
  eligibility rule keeps working unchanged;
* `get_documents` is deferred (correctly-shaped empty list) until
  document/chunk data exists (DATA_CONTRACT §6).

Queries are batched (no N+1) so `list_products` on the full Gold sample is
3 round-trips. `psycopg` is not imported here: the repository works with any
DB-API-2 connection exposing `.cursor()`, keeping it testable offline with
a fake cursor and free of driver import on the fixture path.
"""
from __future__ import annotations


def _coerce_attr(value):
    if isinstance(value, float) and value.is_integer():
        return int(value)
    return value


class GoldPgRepository:
    name = 'gold_pg'
    is_mock = False

    def __init__(self, conn):
        # conn: any DB-API-2 connection with autocommit semantics suitable
        # for reads (psycopg with autocommit=True, or a dedicated pool
        # connection). No network access at import or construction time.
        self._conn = conn
        self._closed = False

    def close(self) -> None:
        """Release the underlying DB connection. Idempotent; safe to call
        from CLI exit paths, API turn cleanup and test teardown alike."""
        if self._closed:
            return
        self._closed = True
        close = getattr(self._conn, 'close', None)
        if callable(close):
            close()

    # -- protocol -----------------------------------------------------------
    def list_products(self, category: str) -> list[dict]:
        cur = self._conn.cursor()
        cur.execute(
            """SELECT product_key FROM catalog_product
              WHERE category_code = %s ORDER BY product_key""",
            (category,))
        pkeys = [r[0] for r in cur.fetchall()]
        return self._products_by_keys(cur, pkeys)

    def get_products(self, product_ids: list[str]) -> list[dict]:
        if not product_ids:
            return []
        cur = self._conn.cursor()
        cur.execute(
            """SELECT product_key FROM catalog_product
              WHERE product_key = ANY(%s) ORDER BY product_key""",
            (product_ids,))
        pkeys = [r[0] for r in cur.fetchall()]
        return self._products_by_keys(cur, pkeys)

    def get_documents(self, product_ids: list[str]) -> list[dict]:
        # Deferred (DATA_CONTRACT §6). Real documents must never be mixed
        # with fixtures; is_mock=False, so an empty list is the only valid
        # answer until Gold ships fact_document/fact_chunk.
        return []

    @property
    def known_categories(self) -> list:
        """Distinct category_code values present in the serving store
        (1 query, cached; [] when the table is empty or the query fails)."""
        cached = getattr(self, '_known_categories_cache', None)
        if cached is not None:
            return list(cached)
        try:
            cur = self._conn.cursor()
            cur.execute('SELECT DISTINCT category_code FROM catalog_product '
                        'ORDER BY category_code')
            self._known_categories_cache = [r[0] for r in cur.fetchall()]
        except Exception:
            return []
        return list(self._known_categories_cache)

    # -- internals ----------------------------------------------------------
    def _products_by_keys(self, cur, pkeys: list[str]) -> list[dict]:
        if not pkeys:
            return []
        placeholders = ','.join(['%s'] * len(pkeys))

        cur.execute(
            f"""SELECT product_key, category_code, name, brand, is_active
                 FROM catalog_product
                WHERE product_key IN ({placeholders})""", pkeys)
        meta = {r[0]: {'product_id': r[0], 'category': r[1], 'name': r[2],
                       'brand': r[3] or '', 'is_active': bool(r[4])}
                for r in cur.fetchall()}

        cur.execute(
            f"""SELECT product_key, attribute, value_num, value_str
                 FROM catalog_attribute
                WHERE product_key IN ({placeholders}) AND value_status = 'ok'
                ORDER BY product_key, attribute""", pkeys)
        attrs: dict = {pk: {} for pk in meta}
        for r in cur.fetchall():
            value = _coerce_attr(r[2] if r[2] is not None else r[3])
            attrs[r[0]][r[1]] = value

        cur.execute(
            f"""SELECT o.product_key, o.offer_id, o.listing_key, o.retailer,
                       o.currency, o.price_vnd, o.price_status, o.stock_quantity,
                       o.stock_status, o.availability_status, o.observed_at
                 FROM catalog_offer o
                WHERE o.product_key IN ({placeholders})
                ORDER BY o.product_key, o.offer_id""", pkeys)
        offers: dict = {pk: [] for pk in meta}
        for r in cur.fetchall():
            if len(r) == 7:  # backwards-compatible fake/legacy adapter rows
                product_key, offer_id, currency, price, stock, availability, observed = r
                listing_key = retailer = price_status = stock_status = None
            else:
                (product_key, offer_id, listing_key, retailer, currency, price,
                 price_status, stock, stock_status, availability, observed) = r
            offers[product_key].append({
                'offer_id': offer_id,
                'product_key': product_key,
                'listing_key': listing_key,
                'retailer': retailer,
                'supplier_id': None,  # Gold has no supplier column; never invented
                'price_vnd': int(price) if price is not None else None,
                'currency': currency,
                'price_status': price_status,
                'stock_quantity': int(stock) if stock is not None else None,
                'stock_status': stock_status,
                'availability_status': availability,
                'observed_at': observed.isoformat() if observed is not None else None,
            })

        out = []
        for pk in pkeys:  # preserve query order (product_key ascending)
            m = meta.get(pk)
            if m is None:
                continue
            m['attributes'] = attrs.get(pk, {})
            m['offers'] = offers.get(pk, [])
            out.append(m)
        return out
