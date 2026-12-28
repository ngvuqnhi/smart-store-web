"""FastAPI factory with injected advisor for offline integration tests."""
from contextlib import asynccontextmanager
import logging
import os
import time
from typing import Annotated, Literal
from uuid import UUID

from fastapi import Depends, FastAPI, HTTPException, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, ConfigDict, Field, StringConstraints

from ..agent import Advisor
from ..config import load_env, runtime_limits

from ..evidence.factory import build_evidence_search
from ..evidence.ingest import DocumentFileRepository
from ..integrations.explicit_profile import build_profile_provider
from ..integrations.provider import build_model
from ..tools import FixtureCatalogRepository, ProductTools
from .store import SessionStore
from .session_types import PendingRetry, SessionConflict, SessionNotFound, TurnLease

logger = logging.getLogger(__name__)


# A same-ID retry may arrive before the first transaction commits.
# Do not hold a connection or a transaction while waiting.
_RETRY_DELAYS = (0.15, 0.35, 0.75, 1.5, 2.0)


def _begin_turn(store, session_id, token, body):
    for delay in (*_RETRY_DELAYS, None):
        try:
            return store.begin(str(session_id), token, str(body.request_id), body.query, body.expected_version)
        except PendingRetry:
            if delay is None:
                # The existing Java client reuses the UUID on 503, but
                # creates a different one after a 409/version refresh.
                raise HTTPException(503, 'Request still processing. Retry with the same request_id.',
                                    headers={'Retry-After': '2'}) from None
            time.sleep(delay)


def _profile(provider, subject_id):
    if provider is not None and subject_id:
        try:
            obj, version = provider.fetch(subject_id)
            profile = obj.model_dump()
            if obj.budget_band is not None:
                profile['budget_band'] = obj.budget_band.code
            return profile, version
        except Exception:
            logger.warning('Profile unavailable, continuing without hints')
    return None, 0


def _close(resource):
    try:
        close = getattr(resource, 'close', None)
        if callable(close):
            close()
    except Exception:
        # A cleanup failure must not turn an already committed result into
        # a failed HTTP response.
        logger.warning('Resource cleanup failed')


class _TurnModel:
    """Share the request time budget across successive provider calls."""
    def __init__(self, model, deadline):
        self.model = model
        self.deadline = deadline

    def generate(self, *args, **kwargs):
        remaining = self.deadline - time.monotonic()
        if remaining < 1:
            raise TimeoutError('Advisor time budget exhausted')
        # The default factory builds a fresh provider for each turn.
        if hasattr(self.model, 'timeout'):
            self.model.timeout = min(self.model.timeout, remaining)
        return self.model.generate(*args, **kwargs)


class MessageInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    request_id: UUID
    query: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=8000)]
    expected_version: int = Field(strict=True, ge=0)


class SessionCreateInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    subject_id: str | None = Field(default=None, max_length=128,
                                   description='Web BE subject identifier for explicit profile lookup')


class SessionCreated(BaseModel):
    session_id: UUID
    session_token: str
    version: int
    subject_id: str | None = None


class SelectedProduct(BaseModel):
    product_id: str
    reason: str
    evidence_ids: list[str]
    limitations: list[str]


class AdvisorOutput(BaseModel):
    status: Literal['recommended', 'clarification_needed', 'no_match', 'insufficient_evidence', 'source_unavailable']
    answer: str
    selected_products: list[SelectedProduct]
    requirements: dict = Field(default_factory=dict)
    product_cards: list[dict] = Field(default_factory=list)
    product_table: list[dict] = Field(default_factory=list)
    progress: list[dict] = Field(default_factory=list)
    criteria_assessments: list[dict] = Field(default_factory=list)
    confidence_level: Literal['high', 'medium', 'low'] | None = None
    confidence_reasons: list[str] = Field(default_factory=list)
    evidence_coverage: float | None = None
    metadata: dict = Field(default_factory=dict)


class MessageOutput(BaseModel):
    request_id: UUID
    version: int
    response: AdvisorOutput



class HistoryTurn(BaseModel):
    id: int
    request_id: UUID
    query: str
    result: MessageOutput
    created_at: float


class SessionSnapshot(BaseModel):
    session_id: UUID
    version: int
    requirements: dict
    busy: bool
    subject_id: str | None = None
    turns: list[HistoryTurn]
    has_more: bool
    next_after: int

def create_app(*, store_path=None, advisor_factory=None,
               retrieval='local', evidence_file=None, cors_origins=(),
               repository='fixture', gold_dsn=None, session_store=None,
               session_database_url=None):
    """No network/key access at import time. Capability auth is for a local MVP,
    not a replacement for the web application's user authentication.

    repository='gold' connects the advisor to the PostgreSQL serving store
    (real data, not mock); requires gold_dsn (or $GOLD_PG_DSN) and psycopg.
    """
    if retrieval not in ('local', 'gemini'):
        raise ValueError('retrieval must be local or gemini')
    if repository not in ('fixture', 'gold'):
        raise ValueError('repository must be fixture or gold')

    def default_advisor(explicit_profile=None):
        load_env()
        if repository == 'gold':
            dsn = gold_dsn or os.environ.get('GOLD_PG_DSN')
            if not dsn:
                raise ValueError('Gold repository requires gold_dsn or $GOLD_PG_DSN')
            from ..gold.factory import build_gold_repository
            repo = build_gold_repository(dsn)
        else:
            repo = FixtureCatalogRepository()
        try:
            if evidence_file:
                repo = DocumentFileRepository(repo, evidence_file)
            limits = runtime_limits()
            return Advisor(build_model(timeout=limits.timeout_seconds, budget_usd=limits.budget_usd),
                           ProductTools(repo, build_evidence_search(retrieval)),
                           max_steps=limits.max_steps, max_calls=limits.max_calls,
                           max_history_chars=limits.max_history_chars,
                           max_validation_retries=limits.max_validation_retries,
                           explicit_profile=explicit_profile)
        except Exception:
            _close(repo)
            raise

    factory = advisor_factory or default_advisor

    @asynccontextmanager
    async def lifespan(app):
        load_env()
        # Session storage is application-owned and independent from Gold.
        selected_store = (session_store or os.environ.get('SESSION_STORE') or 'sqlite').strip().lower()
        if selected_store in {'sqlite', 'sqlite3'}:
            selected_store = 'sqlite'
        elif selected_store in {'postgres', 'postgresql', 'psycopg'}:
            selected_store = 'postgres'
        # Leave headroom under the Java client's default 150s HTTP timeout.
        app.state.turn_seconds = int(os.environ.get('SHOPPING_TURN_TIMEOUT_SECONDS', '120'))
        if not 1 <= app.state.turn_seconds <= 1800:
            raise ValueError('SHOPPING_TURN_TIMEOUT_SECONDS must be 1–1800')
        lease_seconds = app.state.turn_seconds + 120
        if selected_store == 'sqlite':
            path = store_path or os.environ.get('SESSION_DATABASE_PATH', '.cache/shopping/sessions.sqlite3')
            app.state.store = SessionStore(path, lease_seconds=lease_seconds)
        elif selected_store == 'postgres':
            dsn = session_database_url or os.environ.get('SESSION_DATABASE_URL')
            if not dsn:
                raise RuntimeError('PostgreSQL session store requires SESSION_DATABASE_URL')
            from .postgres_store import PostgresSessionStore
            app.state.store = PostgresSessionStore(dsn, lease_seconds=lease_seconds)
        else:
            raise RuntimeError('SESSION_STORE must be sqlite or postgres')
        # Explicit profile provider (fail-open if not configured)
        app.state.profile_provider = build_profile_provider()
        try:
            yield
        finally:
            _close(app.state.profile_provider)

    app = FastAPI(title='Shopping Advisor API', version='0.1.0', lifespan=lifespan,
                  description='Catalog-backed shopping advisor. Session token required for session resources; never send provider keys from frontend.')
    if cors_origins:
        if '*' in cors_origins:
            raise ValueError('Configure explicit CORS origins')
        app.add_middleware(CORSMiddleware, allow_origins=list(cors_origins),
                           allow_methods=['POST', 'GET', 'DELETE'],
                           allow_headers=['Authorization', 'Content-Type'])
    security = HTTPBearer()

    def bearer(credentials: HTTPAuthorizationCredentials = Depends(security)):
        return credentials.credentials

    @app.exception_handler(SessionNotFound)
    async def not_found(request, error):
        return JSONResponse(status_code=404, content={'detail': 'Session not found'})

    @app.exception_handler(SessionConflict)
    async def conflict(request, error):
        return JSONResponse(status_code=409, content={'detail': str(error), 'code': error.code},
                            headers={'Retry-After': '2'} if error.code == 'session_busy' else None)

    @app.get('/health')
    def health():
        provider_configured = getattr(request_state(app), 'profile_provider', None) is not None
        return {'status': 'ok', 'retrieval': retrieval,
                'repository': repository, 'is_mock': repository == 'fixture',
                'profile_provider_configured': provider_configured}

    def request_state(app):
        return app.state

    @app.post('/sessions', status_code=201, response_model=SessionCreated)
    def create_session(request: Request, body: SessionCreateInput | None = None):
        subject_id = body.subject_id if body else None
        result = request.app.state.store.create(subject_id=subject_id)
        return result

    @app.get('/sessions/{session_id}', response_model=SessionSnapshot)
    def read_session(session_id: UUID, request: Request, token: str = Depends(bearer),
                     after: int = Query(default=0, ge=0), limit: int = Query(default=50, ge=1, le=100)):
        return request.app.state.store.read(str(session_id), token, after, limit)

    @app.delete('/sessions/{session_id}', status_code=204)
    def delete_session(session_id: UUID, request: Request, token: str = Depends(bearer)):
        request.app.state.store.delete(str(session_id), token)

    @app.post('/sessions/{session_id}/messages', response_model=MessageOutput,
              responses={409: {'description': 'Busy, stale version or request ID conflict'},
                         502: {'description': 'Advisor/model failed; response cached, conversation unchanged'},
                         503: {'description': 'Pending retry or temporary failure. Keep the same request_id.'}})
    def message(session_id: UUID, body: MessageInput, request: Request, token: str = Depends(bearer)):
        store = request.app.state.store
        started = time.monotonic()
        try:
            turn = _begin_turn(store, session_id, token, body)
        except (SessionConflict, SessionNotFound, HTTPException):
            raise
        except Exception:
            logger.error('Session unavailable request_id=%s', body.request_id)
            raise HTTPException(503, 'Session temporarily unavailable. Retry with the same request_id.') from None
        if not isinstance(turn, TurnLease):
            # Identical retry: cached result, no model invocation.
            code = 502 if turn['response'].get('metadata', {}).get('error_code') else 200
            return JSONResponse(status_code=code, content=turn)

        advisor = None
        committed = False
        try:
            explicit_profile, profile_version = _profile(request.app.state.profile_provider, turn.subject_id)
            try:
                advisor = factory(explicit_profile=explicit_profile)
            except ValueError:
                raise HTTPException(503, 'Advisor configuration unavailable') from None
            if advisor_factory is None:
                advisor.model = _TurnModel(advisor.model, started + request.app.state.turn_seconds)
            response = advisor.respond(body.query, turn.conversation)
            # Attach profile metadata
            meta = response.get('metadata', {})
            if explicit_profile is not None:
                meta['profile_version'] = profile_version
                meta['profile_used'] = bool(explicit_profile and any(
                    explicit_profile.get(k) for k in ('domains', 'preferred_brands', 'preferred_categories')
                ))
                meta['profile_policy_version'] = 'explicit-profile-v1'
            if meta.get('error_code') == 'model_unavailable':
                meta.pop('detail', None)
            response['metadata'] = meta
            # Validate application boundary even with custom advisor implementations.
            AdvisorOutput.model_validate(response)
            failed = bool(response.get('metadata', {}).get('error_code'))
            result = store.complete(turn, response, commit_state=not failed)
            committed = True
        except (HTTPException, SessionConflict):
            raise
        except Exception:
            logger.error('Chat turn failed before persistence request_id=%s', body.request_id)
            raise HTTPException(503, 'Unable to process message; retry later') from None
        finally:
            if not committed:
                try:
                    store.release(turn)
                except Exception:
                    logger.error('Could not release session lease request_id=%s', body.request_id)
            _close(getattr(getattr(advisor, 'tools', None), 'repository', None))
            logger.info('Advisor request_id=%s committed=%s elapsed=%.2fs',
                        body.request_id, committed, time.monotonic() - started)
        return JSONResponse(status_code=502 if failed else 200, content=result)

    return app
