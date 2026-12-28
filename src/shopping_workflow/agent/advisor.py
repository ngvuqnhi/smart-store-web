"""Public advisor API backed by a compiled LangGraph StateGraph."""
from copy import deepcopy
from dataclasses import dataclass, field
from typing import Protocol

from ..schemas.response import RESPONSE_SCHEMA
from ..schemas.tools import TOOL_SCHEMAS
from ..schemas.validation import validate
from ..schemas.requirements import UPDATE_REQUIREMENTS, empty_requirements
from .presentation import validate_selected_weights
from .factcheck import fact_check
from .graph import build_graph
from .router import TaskRouter, TaskType, fixed_response
from .personalization import normalize_profile
from langgraph.errors import GraphRecursionError


class Model(Protocol):
    def generate(self, messages: list, declarations: list, system_prompt: str) -> dict: ...


@dataclass
class Conversation:
    """In-memory session owned by one caller. Not persistent or thread-safe."""
    messages: list = field(default_factory=list)
    requirements: dict = field(default_factory=empty_requirements)
    clarification_turns: int = 0
    max_clarification_turns: int = 2


class Advisor:
    def __init__(self, model: Model, tools, max_steps=8, max_calls=12, max_history_chars=100000, max_validation_retries=2, explicit_profile=None, task_router=None):
        if type(max_steps) is not int or not 1 <= max_steps <= 30:
            raise ValueError('max_steps must be 1–30')
        if type(max_calls) is not int or not 1 <= max_calls <= 50:
            raise ValueError('max_calls must be 1–50')
        if type(max_validation_retries) is not int or not 1 <= max_validation_retries <= 10:
            raise ValueError('max_validation_retries must be 1–10')
        self.model, self.tools = model, tools
        self.max_steps, self.max_calls = max_steps, max_calls
        self.max_validation_retries = max_validation_retries
        self.explicit_profile = normalize_profile(explicit_profile)
        self.max_history_chars = max_history_chars
        self.task_router = task_router or TaskRouter()
        self.schemas = {d['name']: d['parameters'] for d in TOOL_SCHEMAS + [UPDATE_REQUIREMENTS]
                        if d['name'] != 'discover_products'}
        self.graph = build_graph(self)

    def respond(self, query, session=None):
        if not isinstance(query, str) or not query.strip() or len(query) > 8000:
            raise ValueError('query must contain 1–8000 characters')
        session = session if session is not None else Conversation()
        route = self.task_router.route(query, session.messages)
        if route.task_type != TaskType.PRODUCT:
            response = fixed_response(route)
            session.messages = deepcopy(session.messages) + [{'role': 'user', 'parts': [{'text': query}]},
                                                             {'role': 'model', 'parts': [{'text': response['answer']}]}]
            return response
        initial = dict(
            messages=deepcopy(session.messages) + [{'role': 'user', 'parts': [{'text': query}]}],
            pool={}, evidence=set(), calls=[], steps=0, calls_used=0,
            response=None, completed=False, requirements=deepcopy(session.requirements),
            explicit_profile=deepcopy(self.explicit_profile), call_history=[],
            requirements_confirmed=False, discovery_status=None, comparison=None, candidate_source=None,
            requirement_failures=0,
            clarification_turns=session.clarification_turns,
        )
        try:
            state = self.graph.invoke(initial, {'recursion_limit': self.max_steps * 2 + 4})
        except GraphRecursionError:
            return self._failure('graph_recursion_limit')
        if state['completed'] and not state['response'].get('metadata', {}).get('error_code'):
            session.messages = state['messages']
            session.requirements = deepcopy(state['requirements'])
            session.clarification_turns = state.get('clarification_turns', session.clarification_turns)
        return state['response']

    @staticmethod
    def _validate_final(response, pool, evidence, requirements):
        validate(response, RESPONSE_SCHEMA)
        selected = response['selected_products']
        if response['status'] == 'recommended' and not selected:
            raise ValueError('Recommendations require products')
        if response['status'] in {'clarification_needed', 'no_match', 'source_unavailable'} and selected:
            raise ValueError('This status must not select products')
        ids = [p['product_id'] for p in selected]
        if len(ids) != len(set(ids)) or any(pid not in pool for pid in ids):
            raise ValueError('Products must be unique members of latest discovery pool')
        fact_check(response, pool, evidence, requirements)
        validate_selected_weights(selected, pool)

    @staticmethod
    def _failure(code, detail=None):
        response = dict(status='source_unavailable', answer='Chưa thể hoàn tất tư vấn. Bạn có thể thử lại hoặc bắt đầu phiên mới.',
                        selected_products=[], metadata={'error_code': code})
        if detail:
            response['metadata']['detail'] = detail
        return response
