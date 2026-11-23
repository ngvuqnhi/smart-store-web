from copy import deepcopy
import pathlib
import json
from pathlib import Path
import tempfile
import unittest

from shopping_workflow.evidence.ingest import chunk_documents, ingest, DocumentFileRepository
from shopping_workflow.evidence.search import LocalEvidenceSearch
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools

PID = 'fixture-laptop-code'


class RetrievalTest(unittest.TestCase):
    def setUp(self):
        self.repo = FixtureCatalogRepository()
        self.tools = ProductTools(self.repo)

    def test_portability_uses_weight_even_without_documents(self):
        class NoDocs(FixtureCatalogRepository):
            def get_documents(self, product_ids):
                return []
        result = ProductTools(NoDocs()).discover_products('laptop', {'max_price_vnd': 20000000}, ['nhẹ để đi học'], limit=1)
        self.assertEqual('fixture-laptop-travel', result['products'][0]['product_id'])
        signal = result['products'][0]['retrieval_signals'][0]
        self.assertEqual('weight_kg_ascending', signal['channel'])
        self.assertEqual('empty', result['metadata']['evidence_status'])

    def test_hard_filters_precede_ranking(self):
        result = self.tools.discover_products('laptop', {'max_price_vnd': 18000000, 'min_ram_gb': 16}, ['sang trọng', 'nhẹ'])
        self.assertEqual([PID], [p['product_id'] for p in result['products']])

    def test_unaccented_query_and_english_synonym(self):
        result = self.tools.discover_products('laptop', soft_intents=['sang trong'], limit=1)
        self.assertEqual('fixture-laptop-business', result['products'][0]['product_id'])
        result = self.tools.inspect_products([PID], ['battery'])
        self.assertTrue(result['evidence'])
        self.assertIn('pin', result['evidence'][0]['text'].lower())

    def test_no_evidence_is_not_product_exclusion(self):
        result = self.tools.discover_products('laptop', soft_intents=['zzzzzz'])
        self.assertEqual(6, len(result['products']))
        self.assertTrue(all(not p['retrieval_signals'] for p in result['products']))

    def test_negative_statement_is_retrieved_without_claiming_support(self):
        result = self.tools.inspect_products(['fixture-laptop-travel'], ['battery'])
        self.assertIn('Chưa có kiểm thử pin', result['evidence'][0]['text'])
        self.assertNotIn('verdict', result['evidence'][0])

    def test_negated_lightness_does_not_activate_weight_channel(self):
        result = self.tools.discover_products('laptop', soft_intents=['không ưu tiên nhẹ'])
        self.assertFalse(any(s['channel']=='weight_kg_ascending'
                             for p in result['products'] for s in p['retrieval_signals']))

    def test_product_filter_before_top_k(self):
        docs = self.repo.get_documents([PID, 'fixture-laptop-business'])
        hits = LocalEvidenceSearch().search(documents=docs, product_ids=[PID], intents=['pin'], limit=1)
        self.assertEqual(1, len(hits))
        self.assertEqual(PID, hits[0]['product_id'])

    def test_evidence_failure_preserves_catalog_results(self):
        class BrokenDocs(FixtureCatalogRepository):
            def get_documents(self, product_ids):
                raise RuntimeError('private failure')
        tools = ProductTools(BrokenDocs())
        with self.assertLogs('shopping_workflow.tools.catalog', level='WARNING'):
            discovery = tools.discover_products('laptop', soft_intents=['nhẹ'])
            inspected = tools.inspect_products([PID], ['pin'])
        for result in (discovery, inspected):
            self.assertEqual('ok', result['status'])
            self.assertTrue(result['products'])
            self.assertEqual('unavailable', result['metadata']['evidence_status'])
            self.assertNotIn('private failure', json.dumps(result))
        self.assertEqual(['pin'], inspected['products'][0]['missing_evidence'])

    def test_untrusted_provider_cannot_invent_evidence(self):
        class Invented:
            name = 'invented'
            def search(self, **kwargs):
                doc = deepcopy(kwargs['documents'][0])
                doc.update(text='Invented claim', intent='pin', retrieval_score=1)
                return [doc]
        with self.assertLogs('shopping_workflow.tools.catalog', level='WARNING'):
            result = ProductTools(self.repo, Invented()).inspect_products([PID], ['pin'])
        self.assertEqual([], result['evidence'])
        self.assertEqual('unavailable', result['metadata']['evidence_status'])

    def test_mock_label_mismatch_is_rejected(self):
        class Mixed(FixtureCatalogRepository):
            def get_documents(self, ids):
                docs = super().get_documents(ids)
                docs[0]['is_mock'] = False
                return docs
        with self.assertLogs('shopping_workflow.tools.catalog', level='WARNING'):
            result = ProductTools(Mixed()).inspect_products([PID], ['pin'])
        self.assertEqual('unavailable', result['metadata']['evidence_status'])

    def test_chunking_preserves_text_provenance_and_stable_ids(self):
        doc = self.repo.get_documents([PID])[0]
        doc['text'] = 'đoạn tài liệu mẫu. ' * 30
        first = chunk_documents([doc], product_ids=[PID], is_mock=True, chunk_size=100, overlap=20)
        self.assertGreater(len(first), 1)
        for chunk in first:
            self.assertEqual(doc['text'][chunk['char_start']:chunk['char_end']], chunk['text'])
            self.assertEqual(doc['document_id'], chunk['parent_document_id'])
        self.assertEqual(first, chunk_documents([doc], product_ids=[PID], is_mock=True, chunk_size=100, overlap=20))
        doc['text'] += 'changed'
        self.assertNotEqual(first[0]['document_id'], chunk_documents([doc], product_ids=[PID], is_mock=True, chunk_size=100, overlap=20)[0]['document_id'])

    def test_bad_ingest_keeps_existing_output(self):
        with tempfile.TemporaryDirectory() as folder:
            source, output = Path(folder)/'docs.json', Path(folder)/'chunks.jsonl'
            docs = self.repo.get_documents([PID])
            docs[0]['observed_at'] = '2026-10-30T00:00:00'
            source.write_text(json.dumps(docs))
            output.write_text('preserved')
            with self.assertRaises(ValueError):
                ingest(source, output, product_ids=[PID], is_mock=True)
            self.assertEqual('preserved', output.read_text())

    def test_ingest_then_inspect_export(self):
        with tempfile.TemporaryDirectory() as folder:
            source, output = Path(folder)/'docs.json', Path(folder)/'chunks.jsonl'
            source.write_text(json.dumps(self.repo.get_documents([PID])))
            summary = ingest(source, output, product_ids=[PID], is_mock=True)
            self.assertEqual(2, summary['chunks_written'])
            tools = ProductTools(DocumentFileRepository(self.repo, output))
            result = tools.inspect_products([PID], ['pin'])
            self.assertTrue(result['evidence'])
            self.assertIn('::chunk:', result['evidence'][0]['document_id'])
            self.assertEqual('ok', result['metadata']['evidence_status'])

    def test_ingest_rejects_orphan_duplicate_and_mixed_docs(self):
        original = self.repo.get_documents([PID])[0]
        for docs in ([original, original], [dict(original, product_id='unknown')], [dict(original, is_mock=False)]):
            with self.assertRaises(ValueError):
                chunk_documents(docs, product_ids=[PID], is_mock=True)

    def test_real_documents_require_source_url(self):
        doc = dict(self.repo.get_documents([PID])[0], is_mock=False)
        with self.assertRaises(ValueError):
            chunk_documents([doc], product_ids=[PID], is_mock=False)
        doc['source_url'] = 'https://example.com/spec'
        self.assertTrue(chunk_documents([doc], product_ids=[PID], is_mock=False))


class FilterConfigTest(unittest.TestCase):
    """Tier B: the filter allowlists live in filter_fields.json; opening a
    category/attribute is a JSON edit, not a code change."""

    def test_config_is_loaded_and_categories_are_enforced(self):
        from shopping_workflow.retrieval.filters import CATEGORY_FIELDS, parse_request
        cat, preds = parse_request({'category': 'computer_components',
                                    'hard_constraints': {'min_cpu_cores': 8}})
        self.assertEqual('>=', preds[0].operator)  # cpu_cores is now a declared numeric type
        self.assertIn('cpu_cores', CATEGORY_FIELDS['computer_components'])

    def test_numeric_bounds_now_work_for_v2_component_fields(self):
        from shopping_workflow.retrieval.filters import parse_request, matches
        _, preds = parse_request({'category': 'computer_components',
                                  'hard_constraints': {'min_ram_bus_mhz': 5200,
                                                       'min_cpu_base_ghz': 3.5,
                                                       'equals_ram_type': 'DDR5'}})
        product = {'brand': 'X', 'attributes': {'ram_bus_mhz': 5600, 'cpu_base_ghz': 4.0, 'ram_type': 'DDR5'}}
        self.assertTrue(matches(product, preds))
        weak = {'brand': 'X', 'attributes': {'ram_bus_mhz': 3200, 'cpu_base_ghz': 4.0, 'ram_type': 'DDR5'}}
        self.assertFalse(matches(weak, preds))

    def test_text_field_rejects_ranges_still(self):
        from shopping_workflow.retrieval.filters import parse_request
        with self.assertRaises(ValueError):
            parse_request({'category': 'office_equipment', 'hard_constraints': {'min_printer_type': 'laser'}})

    def test_boolean_type_drives_validation(self):
        from shopping_workflow.retrieval.filters import parse_request
        _, preds = parse_request({'category': 'wifi', 'hard_constraints': {'equals_mesh_support': True}})
        self.assertTrue(preds[0].value)
        with self.assertRaises(ValueError):
            parse_request({'category': 'wifi', 'hard_constraints': {'equals_mesh_support': 'yes'}})

    def test_bad_config_fails_fast(self):
        import json
        import tempfile
        import shutil
        import importlib
        from shopping_workflow import retrieval
        from shopping_workflow.retrieval import filters
        with tempfile.TemporaryDirectory() as d:
            bad = json.loads(retrieval.filters._CONFIG_PATH.read_text())
            bad['fields']['weird'] = {'type': 'nope'}
            path = pathlib.Path(d) / 'bad.json'
            path.write_text(json.dumps(bad))
            with self.assertRaises(ValueError):
                filters._load_filter_config(path)
            # undeclared field in a category also fails
            good = json.loads(retrieval.filters._CONFIG_PATH.read_text())
            good['categories']['laptop'].append('no_such_field')
            path2 = pathlib.Path(d) / 'bad2.json'
            path2.write_text(json.dumps(good))
            with self.assertRaises(ValueError):
                filters._load_filter_config(path2)


if __name__ == '__main__':
    unittest.main()
