from pathlib import Path
import importlib.util
import tempfile
import unittest
from uuid import uuid4

HAS_API = importlib.util.find_spec('fastapi') is not None
if HAS_API:
    from fastapi.testclient import TestClient
    from shopping_workflow.api.app import create_app
from shopping_workflow.agent import Advisor
from shopping_workflow.tools import ProductTools, FixtureCatalogRepository
from test_advisor import ScriptedModel, call, final


class EchoAdvisor:
    def __init__(self):
        self.calls = 0
    def respond(self, query, session):
        self.calls += 1
        if query == 'raise':
            raise RuntimeError('private details must not escape')
        if query == 'fail':
            return dict(status='source_unavailable', answer='Try later', selected_products=[], metadata={'error_code': 'model_unavailable'})
        session.messages.append({'role': 'user', 'parts':[{'text':query}]})
        return dict(status='clarification_needed', answer='Budget?', selected_products=[], requirements=session.requirements)


@unittest.skipUnless(HAS_API, 'Install project[api,test] for HTTP integration tests')
class ApiTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.path = Path(self.folder.name)/'sessions.sqlite3'
        self.advisor = EchoAdvisor()
        self.app = create_app(store_path=self.path, advisor_factory=lambda:self.advisor)
        self.client = TestClient(self.app)
        self.client.__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)
        created = self.client.post('/sessions')
        self.assertEqual(201, created.status_code)
        self.created = created.json()
        self.sid = self.created['session_id']
        self.headers = {'Authorization':'Bearer '+self.created['session_token']}

    def send(self, query='hi', version=0, rid=None):
        return self.client.post('/sessions/'+self.sid+'/messages', headers=self.headers,
            json={'query':query, 'request_id':rid or str(uuid4()), 'expected_version':version})

    def test_health_and_openapi(self):
        self.assertEqual('local', self.client.get('/health').json()['retrieval'])
        schema = self.client.get('/openapi.json').json()
        self.assertIn('/sessions/{session_id}/messages', schema['paths'])

    def test_authorization_isolation_and_no_history_leak(self):
        path='/sessions/'+self.sid
        self.assertIn(self.client.get(path).status_code, (401,403))
        self.assertEqual(404, self.client.get(path, headers={'Authorization':'Bearer invalid'}).status_code)
        self.send()
        result = self.client.get(path, headers=self.headers)
        self.assertEqual(200, result.status_code)
        self.assertEqual(1, len(result.json()['turns']))
        self.assertNotIn('messages', result.json())
        self.assertNotIn(self.created['session_token'], result.text)

    def test_identical_retry_is_cached_without_second_model_call(self):
        rid=str(uuid4())
        first=self.send(rid=rid)
        replay=self.send(rid=rid)
        self.assertEqual(200, first.status_code)
        self.assertEqual(first.json(), replay.json())
        self.assertEqual(1, self.advisor.calls)
        self.assertEqual(409, self.send(query='different', rid=rid).status_code)
        self.assertEqual(409, self.send().status_code)

    def test_invalid_input_does_not_call_model(self):
        for query in ('', '   ', 'a'*8001):
            self.assertEqual(422, self.send(query=query).status_code)
        path='/sessions/'+self.sid+'/messages'
        self.assertEqual(422, self.client.post(path,headers=self.headers,json={
            'query':'hi','request_id':'not-a-uuid','expected_version':0}).status_code)
        self.assertEqual(0,self.advisor.calls)

    def test_busy_session_returns_conflict(self):
        lease=self.app.state.store.begin(self.sid,self.created['session_token'],str(uuid4()),'busy',0)
        self.assertEqual(409,self.send().status_code)
        self.assertEqual(0,self.advisor.calls)
        self.app.state.store.release(lease)

    def test_failed_model_is_cached_but_does_not_pollute_context(self):
        rid=str(uuid4())
        first=self.send(query='fail',rid=rid)
        self.assertEqual(502,first.status_code)
        self.assertEqual(first.json(),self.send(query='fail',rid=rid).json())
        self.assertEqual(1,self.advisor.calls)
        self.assertEqual(200,self.send(version=1).status_code)

    def test_unexpected_error_sanitized_and_lease_released(self):
        with self.assertLogs('shopping_workflow.api.app', level='ERROR'):
            result=self.send(query='raise')
        self.assertEqual(503,result.status_code)
        self.assertNotIn('private',result.text)
        self.assertEqual(200,self.send().status_code)

    def test_restart_uses_persistent_session(self):
        self.send()
        other=create_app(store_path=self.path,advisor_factory=lambda:self.advisor)
        with TestClient(other) as restarted:
            read=restarted.get('/sessions/'+self.sid,headers=self.headers)
            self.assertEqual(1,read.json()['version'])
            self.assertEqual(1,len(read.json()['turns']))

    def test_delete_and_pagination(self):
        self.send()
        self.send(query='next',version=1)
        snapshot=self.client.get('/sessions/'+self.sid,headers=self.headers,params={'limit':1}).json()
        self.assertTrue(snapshot['has_more'])
        self.assertEqual(204,self.client.delete('/sessions/'+self.sid,headers=self.headers).status_code)
        self.assertEqual(404,self.client.get('/sessions/'+self.sid,headers=self.headers).status_code)

    def test_unconfigured_advisor_returns_503_without_advancing_session(self):
        def missing():
            raise ValueError('private configuration')
        app = create_app(store_path=self.path, advisor_factory=missing)
        with TestClient(app) as client:
            result = client.post('/sessions/'+self.sid+'/messages', headers=self.headers,
                json={'query':'hi','request_id':str(uuid4()),'expected_version':0})
            self.assertEqual(503, result.status_code)
            self.assertNotIn('private', result.text)
            snapshot = client.get('/sessions/'+self.sid, headers=self.headers).json()
            self.assertEqual(0, snapshot['version'])
            self.assertFalse(snapshot['busy'])

    def test_cors_only_accepts_explicit_frontend(self):
        app = create_app(store_path=self.path, advisor_factory=lambda:self.advisor,
                         cors_origins=['http://localhost:3000'])
        with TestClient(app) as client:
            accepted = client.options('/sessions', headers={'Origin':'http://localhost:3000',
                'Access-Control-Request-Method':'POST'})
            rejected = client.options('/sessions', headers={'Origin':'https://other.example',
                'Access-Control-Request-Method':'POST'})
            self.assertEqual('http://localhost:3000', accepted.headers['access-control-allow-origin'])
            self.assertNotIn('access-control-allow-origin', rejected.headers)
        with self.assertRaises(ValueError):
            create_app(cors_origins=['*'])

    def test_session_token_is_not_stored_in_plaintext(self):
        with self.app.state.store._connect() as db:
            stored = db.execute('SELECT token_hash FROM sessions WHERE id=?',(self.sid,)).fetchone()[0]
        self.assertNotEqual(self.created['session_token'], stored)
        self.assertEqual(64, len(stored))

    def test_actual_graph_two_turns_persists_constraints(self):
        model=ScriptedModel(
            call('update_requirements',category='laptop',hard_constraints={'max_price_vnd':20000000,'min_ram_gb':16}),
            call('discover_products',category='laptop'),final(),
            call('update_requirements',hard_constraints={'max_price_vnd':18000000}),
            call('discover_products',category='laptop'),final())
        self.advisor=Advisor(model,ProductTools(FixtureCatalogRepository()))
        first=self.send(query='Laptop dưới 20 triệu RAM 16GB')
        second=self.send(query='Giảm còn 18 triệu',version=1)
        self.assertEqual(200,first.status_code)
        self.assertEqual(200,second.status_code)
        response=second.json()['response']
        self.assertEqual({'max_price_vnd':18000000,'min_ram_gb':16},response['requirements']['hard_constraints'])
        self.assertEqual(18000000,response['product_cards'][0]['offer']['price_vnd'])
        self.assertGreater(len(model.requests[3]),1)
