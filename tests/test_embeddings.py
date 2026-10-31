import io
import json
import math
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

from shopping_workflow.evidence.vector import GeminiEvidenceSearch
from shopping_workflow.integrations.embeddings import EmbeddingUnavailable, GeminiEmbeddings, unit_vector
from shopping_workflow.tools import FixtureCatalogRepository, ProductTools


class EmbeddingTest(unittest.TestCase):
    def model(self, folder, **kwargs):
        return GeminiEmbeddings(api_key='test-private-key', dimensions=3,
                                cache_path=Path(folder)/'vectors.sqlite3', **kwargs)

    def test_batch_task_dimension_headers_and_cache_reuse(self):
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            body = json.dumps({'embeddings': [{'values': [3, 4, 0]}, {'values': [0, 0, 2]}]}).encode()
            with patch('shopping_workflow.integrations.embeddings.urlopen', return_value=io.BytesIO(body)) as transport:
                first = model.embed(['doc a', 'doc b', 'doc a'], 'RETRIEVAL_DOCUMENT')
            request = transport.call_args.args[0]
            payload = json.loads(request.data)
            self.assertEqual(2, len(payload['requests']))
            self.assertEqual('RETRIEVAL_DOCUMENT', payload['requests'][0]['taskType'])
            self.assertEqual(3, payload['requests'][0]['outputDimensionality'])
            self.assertNotIn('test-private-key', request.full_url)
            self.assertEqual('test-private-key', request.get_header('X-goog-api-key'))
            self.assertAlmostEqual(1, sum(x*x for x in first[0]))
            self.assertEqual(first[0], first[2])
            with patch('shopping_workflow.integrations.embeddings.urlopen', side_effect=AssertionError('No network')):
                second = self.model(folder).embed(['doc b', 'doc a'], 'RETRIEVAL_DOCUMENT')
            self.assertEqual([first[1], first[0]], second)
            self.assertEqual(1, model.api_requests)

    def test_task_and_model_are_separate_cache_namespaces(self):
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            for task in ('RETRIEVAL_DOCUMENT', 'RETRIEVAL_QUERY'):
                with patch('shopping_workflow.integrations.embeddings.urlopen', return_value=io.BytesIO(b'{"embeddings":[{"values":[1,0,0]}]}')):
                    model.embed(['same'], task)
            changed = self.model(folder, model='other-model')
            with patch('shopping_workflow.integrations.embeddings.urlopen', return_value=io.BytesIO(b'{"embeddings":[{"values":[1,0,0]}]}')) as network:
                changed.embed(['same'], 'RETRIEVAL_DOCUMENT')
            self.assertEqual(1, network.call_count)
            self.assertEqual(2, model.api_requests)

    def test_invalid_vectors_rejected_and_not_cached(self):
        for vector in ([0, 0, 0], [1, 2], [float('nan'), 1, 0], [True, 0, 1]):
            with self.assertRaises(ValueError):
                unit_vector(vector, 3)
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            with patch('shopping_workflow.integrations.embeddings.urlopen', return_value=io.BytesIO(b'{"embeddings":[{"values":[0,0,0]}]}')):
                with self.assertRaises(EmbeddingUnavailable):
                    model.embed(['text'], 'RETRIEVAL_QUERY')
            with patch('shopping_workflow.integrations.embeddings.urlopen', return_value=io.BytesIO(b'{"embeddings":[{"values":[1,0,0]}]}')) as network:
                model.embed(['text'], 'RETRIEVAL_QUERY')
            self.assertEqual(1, network.call_count)

    def test_http_errors_do_not_expose_key_or_response(self):
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            error = HTTPError('https://example.com', 429, 'private-provider-details', {}, None)
            with patch('shopping_workflow.integrations.embeddings.urlopen', side_effect=error):
                with self.assertRaises(EmbeddingUnavailable) as caught:
                    model.embed(['private input'], 'RETRIEVAL_QUERY')
            self.assertNotIn('private', str(caught.exception))
            self.assertNotIn('test-private-key', str(caught.exception))

    def test_empty_input_makes_no_requests(self):
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            self.assertEqual([], model.embed([], 'RETRIEVAL_DOCUMENT'))
            self.assertEqual(0, model.api_requests)

    def test_content_changes_invalidate_cache(self):
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            for text in ('v1', 'v2'):
                with patch('shopping_workflow.integrations.embeddings.urlopen', return_value=io.BytesIO(b'{"embeddings":[{"values":[1,0,0]}]}')):
                    model.embed([text], 'RETRIEVAL_DOCUMENT')
            self.assertEqual(2, model.api_requests)

    def test_batching_over_one_hundred(self):
        with tempfile.TemporaryDirectory() as folder:
            model = self.model(folder)
            responses = [io.BytesIO(json.dumps({'embeddings': [{'values': [1,0,0]}]*size}).encode()) for size in (100, 1)]
            with patch('shopping_workflow.integrations.embeddings.urlopen', side_effect=responses):
                result = model.embed([f'doc {i}' for i in range(101)], 'RETRIEVAL_DOCUMENT')
            self.assertEqual(101, len(result))
            self.assertEqual(2, model.api_requests)


class FakeEmbeddings:
    model = 'fake-model'
    def __init__(self):
        self.texts = []
    def embed(self, texts, task_type):
        self.texts.append((list(texts), task_type))
        return [[1,0] if 'pin' in text.lower() or task_type == 'RETRIEVAL_QUERY' else [0,1] for text in texts]


class VectorRetrievalTest(unittest.TestCase):
    def test_scope_filter_before_embedding_and_top_k(self):
        model = FakeEmbeddings()
        repo = FixtureCatalogRepository()
        docs = repo.get_documents(['fixture-laptop-code', 'fixture-laptop-business'])
        search = GeminiEvidenceSearch(model)
        result = search.search(documents=docs, product_ids=['fixture-laptop-code'], intents=['battery'], limit=1)
        self.assertEqual(2, len(model.texts[0][0]))
        self.assertEqual('fixture-laptop-code', result[0]['product_id'])
        self.assertEqual('fixture-laptop-code-review', result[0]['document_id'])
        self.assertEqual(1, result[0]['retrieval_score'])

    def test_discovery_includes_semantic_channel_after_hard_filters(self):
        tools = ProductTools(FixtureCatalogRepository(), GeminiEvidenceSearch(FakeEmbeddings()))
        result = tools.discover_products('laptop', {'max_price_vnd': 18000000, 'min_ram_gb': 16}, ['battery'])
        self.assertEqual('hybrid_lexical_vector_attribute_rrf', result['metadata']['retrieval_method'])
        self.assertEqual(['fixture-laptop-code'], [p['product_id'] for p in result['products']])
        self.assertTrue(any(s['channel']=='semantic_relevance' for s in result['products'][0]['retrieval_signals']))

    def test_semantic_failure_keeps_local_discovery(self):
        class Broken(FakeEmbeddings):
            def embed(self, *args):
                raise EmbeddingUnavailable('unavailable')
        tools = ProductTools(FixtureCatalogRepository(), GeminiEvidenceSearch(Broken()))
        with self.assertLogs('shopping_workflow.tools.catalog', level='WARNING'):
            result = tools.discover_products('laptop', soft_intents=['nhẹ'])
        self.assertEqual('ok', result['status'])
        self.assertEqual('unavailable', result['metadata']['semantic_status'])
        self.assertEqual('fixture-laptop-travel', result['products'][0]['product_id'])

    def test_threshold_filters_unrelated_vectors(self):
        search = GeminiEvidenceSearch(FakeEmbeddings())
        doc = FixtureCatalogRepository().get_documents(['fixture-laptop-code'])[0]
        result = search.search(documents=[doc], product_ids=[doc['product_id']], intents=['battery'], limit=2)
        self.assertEqual([], result)
        for value in (-1, float('nan'), 2):
            with self.assertRaises(ValueError):
                GeminiEvidenceSearch(FakeEmbeddings(), min_similarity=value)


if __name__ == '__main__':
    unittest.main()
