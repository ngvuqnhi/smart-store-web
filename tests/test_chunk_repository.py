import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from shopping_workflow.evidence.chunks import LocalChunkRepository
from shopping_workflow.schemas.tools import TOOL_SCHEMAS
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools

FIXTURE = Path(__file__).parent / 'fixtures' / 'rag_chunks.jsonl'
LAPTOP = 'pk-laptop-a'
MONITOR = 'pk-monitor-b'


def _row(**overrides):
    text = overrides.get('text', 'Bộ VXL: Test CPU')
    base = {
        'chunk_id': 'chunk-x', 'parent_document_id': 'spec_sheet-x|www.phucanh.vn',
        'document_id': 'spec_sheet-x|www.phucanh.vn', 'product_key': 'pk-x',
        'document_type': 'spec_sheet', 'document_scope': 'product',
        'content_hash': hashlib.sha256(text.encode()).hexdigest(),
        'source_name': 'www.phucanh.vn', 'source_url': 'https://www.phucanh.vn/x.html',
        'text': text, 'title': 'Sản phẩm test', 'chunk_index': 0,
        'char_start': 0, 'char_end': len(text),
        'license_status': 'approved', 'retrieval_status': 'quarantined',
    }
    base.update(overrides)
    return base


def _write(tmp, rows):
    tmp = Path(tmp)
    if tmp.is_file() or tmp == Path('.'):
        tmp = Path(tempfile.mkdtemp(prefix='chunk-repo-test'))
    tmp.mkdir(parents=True, exist_ok=True)
    path = tmp / 'chunks.jsonl'
    path.write_text(''.join(json.dumps(r, ensure_ascii=False) + '\n' for r in rows))
    return path


class LocalChunkRepositoryTest(unittest.TestCase):
    def test_loads_valid_sample_and_indexes_by_product(self):
        repo = LocalChunkRepository(FIXTURE)
        self.assertEqual(sorted(repo.product_keys), [LAPTOP, MONITOR])
        self.assertTrue(repo.has_product(LAPTOP))
        self.assertEqual(repo.license_status, 'approved')
        self.assertEqual(repo.retrieval_status, 'quarantined')

    def test_search_returns_same_product_hits_with_provenance(self):
        repo = LocalChunkRepository(FIXTURE)
        hits = repo.search(product_keys=[LAPTOP], query='cổng kết nối usb hdmi')
        self.assertGreater(len(hits), 0)
        for hit in hits:
            self.assertEqual(hit['product_key'], LAPTOP)
            self.assertIn('chunk_id', hit)
            self.assertIn('source_url', hit)
            self.assertIn('content_hash', hit)
            self.assertTrue(hit['retrieval_score'] > 0)

    def test_search_never_leaks_cross_product(self):
        repo = LocalChunkRepository(FIXTURE)
        hits = repo.search(product_keys=[MONITOR], query='usb type-c laptop pin')
        for hit in hits:
            self.assertEqual(hit['product_key'], MONITOR)

    def test_search_limit_is_per_product(self):
        repo = LocalChunkRepository(FIXTURE)
        hits = repo.search(product_keys=[LAPTOP, MONITOR], query='cổng kết nối', limit=1)
        self.assertEqual(len(hits), 2)

    def test_missing_product_key_returns_no_hits_not_error(self):
        repo = LocalChunkRepository(FIXTURE)
        self.assertEqual(repo.search(product_keys=['pk-unknown'], query='usb'), [])
        self.assertFalse(repo.has_product('pk-unknown'))

    def test_duplicate_chunk_id_rejected(self):
        with self.assertRaises(ValueError):
            LocalChunkRepository(_write(Path('.'), [_row(), _row()]))

    def test_bad_content_hash_rejected(self):
        row = _row(content_hash='deadbeef')
        with self.assertRaises(ValueError):
            LocalChunkRepository(_write(Path('.'), [row]))

    def test_non_quarantine_retrieval_status_rejected(self):
        row = _row(retrieval_status='active')
        with self.assertRaises(ValueError):
            LocalChunkRepository(_write(Path('.'), [row]))

    def test_non_product_scope_rejected(self):
        row = _row(document_scope='retailer_policy')
        with self.assertRaises(ValueError):
            LocalChunkRepository(_write(Path('.'), [row]))

    def test_invalid_source_url_rejected(self):
        row = _row(source_url='phucanh.vn/x.html')
        with self.assertRaises(ValueError):
            LocalChunkRepository(_write(Path('.'), [row]))

    def test_offset_consistency_rejected(self):
        row = _row(char_start=5, char_end=3)
        with self.assertRaises(ValueError):
            LocalChunkRepository(_write(Path('.'), [row]))

    def test_missing_file_rejected(self):
        with self.assertRaises(ValueError):
            LocalChunkRepository(Path('.'))


class SearchProductDocumentsToolTest(unittest.TestCase):
    def setUp(self):
        self.tools = ProductTools(FixtureCatalogRepository(), None, LocalChunkRepository(FIXTURE))

    def test_tool_returns_hits_with_quarantine_metadata(self):
        result = self.tools.search_product_documents([LAPTOP], 'cổng kết nối usb')
        self.assertEqual('ok', result['status'])
        self.assertEqual('quarantined', result['metadata']['retrieval_status'])
        self.assertTrue(result['metadata']['chunk_pilot'])
        self.assertIn(LAPTOP, result['metadata']['product_keys_with_hits'])
        for hit in result['evidence']:
            self.assertEqual(hit['product_key'], LAPTOP)

    def test_tool_unknown_product_key_is_partial_not_invented(self):
        result = self.tools.search_product_documents([LAPTOP, 'pk-none'], 'usb')
        self.assertIn(result['status'], {'ok', 'partial'})
        self.assertIn('pk-none', result['metadata']['unknown_product_keys'])

    def test_tool_empty_result_is_missing_evidence_not_negative_claim(self):
        result = self.tools.search_product_documents([LAPTOP], 'zzzqqqxxx không tồn tại')
        self.assertEqual('empty', result['status'])
        self.assertEqual(result['evidence'], [])

    def test_tool_bad_arguments_are_invalid_input(self):
        self.assertEqual('invalid_input', self.tools.search_product_documents([], 'usb')['status'])
        self.assertEqual('invalid_input', self.tools.search_product_documents([LAPTOP], '')['status'])
        self.assertEqual('invalid_input',
                          self.tools.search_product_documents([LAPTOP] * 11, 'usb')['status'])
        self.assertEqual('invalid_input',
                         self.tools.search_product_documents([LAPTOP], 'usb', limit=0)['status'])

    def test_tool_without_chunk_repository_is_unavailable(self):
        bare = ProductTools(FixtureCatalogRepository())
        result = bare.search_product_documents([LAPTOP], 'usb')
        self.assertEqual('unavailable', result['status'])
        self.assertEqual('CHUNK_SOURCE_NOT_CONFIGURED', result['metadata']['error_code'])

    def test_tool_schema_registered(self):
        names = [s['name'] for s in TOOL_SCHEMAS]
        self.assertIn('search_product_documents', names)
        json.dumps(TOOL_SCHEMAS, allow_nan=False)

    def test_graph_wires_new_tool_into_optional_tools(self):
        import re
        try:
            import shopping_workflow.agent.graph as graph
        except ModuleNotFoundError as error:
            if error.name == 'langgraph':
                self.skipTest('langgraph is optional in this offline repository test environment')
            raise
        source = Path(graph.__file__).read_text()
        self.assertRegex(source, r"optional_names = \{[^}]*'search_product_documents'")


if __name__ == '__main__':
    unittest.main()
