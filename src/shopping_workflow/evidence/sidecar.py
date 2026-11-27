"""SQLite sidecar document store for AI-owned RAG evidence.

The sidecar never writes to Gold/Neon catalog tables. Documents must be
explicitly exported/ingested and are validated against the catalog repository.
"""
from __future__ import annotations
import json
import sqlite3
from pathlib import Path
from .search import validate_document
from .ingest import read_documents

class SQLiteDocumentRepository:
    name = "gold_pg+sqlite_documents"
    is_mock = False

    def __init__(self, catalog, path):
        self.catalog = catalog
        self.path = Path(path)
        self._conn = sqlite3.connect(self.path)
        self._conn.row_factory = sqlite3.Row
        self._conn.execute("""CREATE TABLE IF NOT EXISTS fact_document (
            document_id TEXT PRIMARY KEY, product_id TEXT NOT NULL,
            document_type TEXT NOT NULL, text TEXT NOT NULL,
            source_url TEXT NOT NULL, observed_at TEXT NOT NULL,
            is_mock INTEGER NOT NULL, title TEXT, source_name TEXT,
            content_hash TEXT, status TEXT NOT NULL DEFAULT 'active'
        )""")
        self._conn.commit()

    @property
    def known_categories(self):
        return self.catalog.known_categories

    def list_products(self, category):
        return self.catalog.list_products(category)

    def get_products(self, product_ids):
        return self.catalog.get_products(product_ids)

    def close(self):
        self._conn.close()
        close = getattr(self.catalog, "close", None)
        if callable(close): close()

    def ingest(self, documents, *, catalog_product_ids=None):
        allowed = set(catalog_product_ids or [])
        if not allowed:
            raise ValueError("catalog_product_ids is required")
        known = {p["product_id"] for p in self.catalog.get_products(list(allowed))}
        rows = []
        for doc in documents:
            validate_document(doc, product_ids=known, is_mock=False)
            if doc.get("status", "active") not in {"active", "quarantined", "superseded"}:
                raise ValueError("Invalid document status")
            rows.append((doc["document_id"], doc["product_id"], doc["document_type"],
                         doc["text"], doc["source_url"], doc["observed_at"], 0,
                         doc.get("title"), doc.get("source_name"), doc.get("content_hash"),
                         doc.get("status", "active")))
        with self._conn:
            self._conn.executemany("""INSERT INTO fact_document
                (document_id,product_id,document_type,text,source_url,observed_at,
                 is_mock,title,source_name,content_hash,status)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(document_id) DO UPDATE SET
                text=excluded.text, source_url=excluded.source_url,
                observed_at=excluded.observed_at, content_hash=excluded.content_hash,
                status=excluded.status""", rows)
        return {"documents_written": len(rows), "source": str(self.path)}

    def get_documents(self, product_ids):
        if not product_ids: return []
        placeholders = ",".join("?" for _ in product_ids)
        rows = self._conn.execute(f"""SELECT * FROM fact_document
            WHERE product_id IN ({placeholders}) AND status='active'
            ORDER BY document_id""", list(product_ids)).fetchall()
        known = {p["product_id"] for p in self.catalog.get_products(list(product_ids))}
        docs = []
        for row in rows:
            doc = dict(row); doc["is_mock"] = bool(doc["is_mock"])
            validate_document(doc, product_ids=known, is_mock=False)
            docs.append(doc)
        return docs
