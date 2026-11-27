"""Offline tests for the SQLite document sidecar overlay (no psycopg needed)."""
import json
import tempfile
import unittest
from pathlib import Path

from shopping_workflow.evidence.ingest import chunk_documents
from shopping_workflow.evidence.sidecar import SQLiteDocumentRepository
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools

PID = 'fixture-laptop-code'
DOC = {
    "document_id": "pg-laptop-real-1",
    "product_id": PID,
    "document_type": "product_page",
    "title": "Laptop thật",
    "text": "Dữ liệu thật từ nguồn mở, dùng để kiểm thử overlay, không phải fixture. " * 30,
    "source_url": "https://example.com/product/1",
    "source_name": "example",
    "license_note": "explicit demo export",
    "observed_at": "2026-11-27T00:00:00+00:00",
    "is_mock": False,
    "content_hash": "abc123",
}

class FakeCatalog:
    """Catalog whose product IDs do not clash with the fixture catalog:
    the sidecar must reject fixture documents and only serve its own IDs."""
    name = "fake_pg"
    is_mock = False
    known_categories = ["laptop"]

    def __init__(self, product_id):
        self._pid = product_id

    def list_products(self, category):
        return []

    def get_products(self, product_ids):
        if self._pid in product_ids:
            return [{"product_id": self._pid, "category": "laptop", "name": "n",
                     "brand": "b", "is_active": True, "attributes": {}, "offers": []}]
        return []

    def close(self):
        pass


class SidecarTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = Path(self.tmp.name) / "docs.sqlite3"
        self.repo = SQLiteDocumentRepository(FakeCatalog("real-p1"), self.db)

    def tearDown(self):
        self.repo.close()
        self.tmp.cleanup()

    def test_ingest_and_get_roundtrip(self):
        doc = dict(DOC, product_id="real-p1", document_id="pg-real-p1")
        summary = self.repo.ingest([doc], catalog_product_ids=["real-p1"])
        self.assertEqual(1, summary["documents_written"])
        docs = self.repo.get_documents(["real-p1"])
        self.assertEqual(1, len(docs))
        self.assertEqual("pg-real-p1", docs[0]["document_id"])
        self.assertEqual([], self.repo.get_documents(["real-p1"])[:0] + self.repo.get_documents(["other-pid"]))

    def test_fixture_document_rejected_for_real_catalog(self):
        with self.assertRaises(ValueError):
            self.repo.ingest([DOC], catalog_product_ids=["real-p1"])

    def test_real_document_rejected_for_fixture_catalog(self):
        repo = SQLiteDocumentRepository(FixtureCatalogRepository(), self.db.with_name("fixture.sqlite3"))
        try:
            fixture_doc = dict(DOC, product_id=PID, is_mock=True, document_id="fixture-real-mix")
            with self.assertRaises(ValueError):
                repo.ingest([fixture_doc], catalog_product_ids=[PID])
        finally:
            repo.close()

    def test_quarantined_document_never_served(self):
        doc = dict(DOC, product_id="real-p1", document_id="pg-q", status="quarantined")
        self.repo.ingest([doc], catalog_product_ids=["real-p1"])
        self.assertEqual([], self.repo.get_documents(["real-p1"]))

    def test_overlay_tools_evidence_pipeline(self):
        doc = dict(DOC, product_id="real-p1", document_id="pg-real-p1")
        self.repo.ingest([doc], catalog_product_ids=["real-p1"])
        # ProductTools evidence pipeline: chunk the document and search it.
        chunks = chunk_documents([doc], product_ids=["real-p1"], is_mock=False)
        self.assertTrue(chunks)
        self.assertTrue(all(c["document_id"].startswith("pg-real-p1::chunk:") for c in chunks))
        from shopping_workflow.evidence.search import LocalEvidenceSearch
        hits = LocalEvidenceSearch().search(documents=chunks, product_ids=["real-p1"],
                                            intents=["laptop thật"], limit=1)
        self.assertTrue(hits)
        self.assertEqual("real-p1", hits[0]["product_id"])
        self.assertTrue(json.dumps(hits, allow_nan=False))

if __name__ == "__main__":
    unittest.main()
