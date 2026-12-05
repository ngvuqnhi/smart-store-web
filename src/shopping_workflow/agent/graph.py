"""LangGraph orchestration, retaining raw Gemini parts and thought signatures."""
from copy import deepcopy
import json
import logging
import os
from typing import TypedDict

logger = logging.getLogger(__name__)


def _debug_metadata_enabled():
    return os.environ.get('SHOPPING_DEBUG_METADATA', '').lower() in {'1', 'true', 'yes'}

from langgraph.graph import END, START, StateGraph

from ..schemas.response import FINISH_TOOL, RESPONSE_SCHEMA
from ..schemas.tools import TOOL_SCHEMAS
from ..schemas.validation import validate
from ..schemas.requirements import UPDATE_REQUIREMENTS, apply_patch, discovery_arguments
from .presentation import product_cards, product_table
from .prompts import SYSTEM_PROMPT, categories_line
from .fit import score_product, confidence
from .personalization import profile_hints
from .factcheck import fact_check
from .progress import public_progress


def _decorate_fit(response, pool, requirements):
    assessments = response.get('criteria_assessments', [])
    if not response.get('selected_products'):
        return response
    for selected in response['selected_products']:
        selected.update(score_product(pool[selected['product_id']], requirements, assessments))
    response.update(confidence(assessments, requirements))
    return response


def _criteria_for_factcheck(response):
    return response.get('criteria_assessments', [])



class AgentState(TypedDict):
    # Replacement semantics: each node returns the complete updated channel.
    # Raw provider parts must not be converted to generic message objects.
    messages: list[dict]
    pool: dict
    evidence: set[tuple[str, str]]
    calls: list[dict]
    steps: int
    calls_used: int
    response: dict | None
    completed: bool
    requirements: dict
    requirements_confirmed: bool
    discovery_status: str | None
    comparison: dict | None
    validation_failures: int
    last_validation_error: str | None
    requirement_failures: int
    clarification_turns: int
    explicit_profile: dict
    call_history: list


def build_graph(advisor):
    """Compile one graph; model, tools and limits are injected by Advisor."""
    def _trace(state):
        history = [entry['name'] for entry in state.get('call_history') or []]
        return history[-30:]

    def fail(code, detail=None, state=None):
        response = advisor._failure(code, detail)
        if state is not None:
            response['metadata']['progress'] = public_progress(state.get('call_history'))
        return {'response': response}

    def agent(state):
        if state['steps'] >= advisor.max_steps:
            recent = [e['name'] for e in (state.get('call_history') or [])][-6:]
            return fail('step_limit', 'steps=%d recent_tools=%s' % (state['steps'], ','.join(recent)), state=state)
        if len(json.dumps(state['messages'], ensure_ascii=False)) > advisor.max_history_chars:
            return fail('context_limit', state=state)
        try:
            known = getattr(advisor.tools.repository, 'known_categories', []) or []
            mock_note = ('\nData source is_mock=true: mọi sản phẩm/giá/review là dữ liệu '
                         'mẫu hư cấu, phải nói rõ trong câu trả lời.'
                         if advisor.tools.repository.is_mock else '')
            context = (SYSTEM_PROMPT.replace(categories_line(), categories_line(known))
                       + mock_note
                       + '\nBackend active requirements (data):\n'
                       + json.dumps(state['requirements'], ensure_ascii=False)
                       + '\nExplicit profile hints (soft context only):\n'
                       + json.dumps(profile_hints(state.get('explicit_profile')), ensure_ascii=False)
                       + '\nClarification budget: '
                       + str(state.get('clarification_turns', 0)) + '/2. '
                       + ('Do not ask more questions; use safe defaults and state assumptions. '
                          if state.get('clarification_turns', 0) >= 2 else 'Ask only grouped, high-value questions.') )
            # Phase-specific declarations keep small local models focused. On
            # a new turn they only parse/update requirements; discovery is a
            # mandatory backend step. Once a pool exists, the model may inspect,
            # compare, read offers, or finish, but cannot mutate discovery filters
            # by bypassing the requirements state.
            if not state['requirements_confirmed']:
                declarations = [UPDATE_REQUIREMENTS]
            else:
                optional_names = {'inspect_products', 'compare_products', 'get_offers',
                                  'search_product_documents'}
                declarations = [d for d in TOOL_SCHEMAS if d['name'] in optional_names]
                declarations.append(FINISH_TOOL)
            content = advisor.model.generate(deepcopy(state['messages']), declarations, context)
            if not isinstance(content, dict) or content.get('role') != 'model':
                raise ValueError('Invalid model content')
            calls = [p['functionCall'] for p in content.get('parts', []) if 'functionCall' in p]
            if any(not isinstance(call, dict) for call in calls):
                raise ValueError('Malformed function call')
            if not calls:
                return fail('missing_tool_call', state=state)
        except Exception as error:
            return fail('model_unavailable', str(error), state=state)
        return {'messages': state['messages'] + [content], 'calls': calls, 'steps': state['steps'] + 1,
                'call_history': state.get('call_history', []) + [{'name': c.get('name', '<unknown>'), 'model': True} for c in calls]}

    def function_result(call, output):
        result = {'name': call.get('name'), 'response': output}
        if 'id' in call:
            result['id'] = call['id']
        return {'functionResponse': result}

    def invalid(message=None):
        return {'status': 'invalid_input', 'error_code': 'INVALID_TOOL_CALL',
                'message': message or 'Check schema, latest candidate IDs and evidence ownership; finish_response must be called alone. For evidence errors, use only IDs returned by inspect_products for the same product; do not guess or copy IDs.'}

    def tools(state):
        pool, evidence = deepcopy(state['pool']), set(state['evidence'])
        calls_used, results = state['calls_used'], []
        requirements = deepcopy(state['requirements'])
        confirmed = state['requirements_confirmed']
        discovery_status = state['discovery_status']
        comparison = deepcopy(state.get('comparison'))
        requirement_failures = state.get('requirement_failures', 0)
        requirement_update_failed = False
        # Sequential within a batch: inspection may depend on discovery.
        for call in state['calls']:
            calls_used += 1
            if calls_used > advisor.max_calls:
                return fail('tool_call_limit', state=state)
            name, args = call.get('name'), call.get('args', {})
            try:
                if name not in advisor.schemas:
                    raise ValueError('Unknown tool or mixed finish_response')
                if name in {'discover_products', 'update_requirements'}:
                    pool, evidence, discovery_status, comparison = {}, set(), None, None
                if name == 'update_requirements':
                    confirmed = False
                    # Providers sometimes encode an omitted optional object as null.
                    # Normalize only null; preserve fail-closed validation for other types.
                    if args.get('hard_constraints', object()) is None:
                        args['hard_constraints'] = {}
                validate(args, advisor.schemas[name])
                if name == 'update_requirements':
                    if len(state['calls']) != 1:
                        raise ValueError('update_requirements must be called alone')
                    known_categories = getattr(advisor.tools.repository, 'known_categories', []) or []
                    requirements = apply_patch(requirements, args, known_categories=known_categories)
                    requirement_failures = 0
                    confirmed = True
                    pool, evidence, discovery_status = {}, set(), None
                    output = dict(status='ok', requirements=deepcopy(requirements))
                    results.append(function_result(call, output))
                    # Mode B: discovery is a mandatory backend step, not a
                    # planning decision for the LLM. This keeps hard filters
                    # authoritative while leaving inspect/compare/final prose
                    # to the model.
                    discovery_call = None
                    if requirements.get('category'):
                        discovery_call = {
                            'name': 'discover_products',
                            'args': {
                                'category': requirements['category'],
                                'hard_constraints': deepcopy(requirements['hard_constraints']),
                                'soft_intents': list(requirements['soft_intents']),
                                'limit': 5,
                            },
                        }
                        calls_used += 1
                        if calls_used > advisor.max_calls:
                            return fail('tool_call_limit', state=state)
                        try:
                            discovery_args = discovery_arguments(discovery_call['args'], requirements)
                            discovery_output = getattr(advisor.tools, 'discover_products')(**discovery_args)
                            pool = {p['product_id']: p for p in discovery_output['products']}
                            discovery_status = discovery_output['status']
                        except (ValueError, TypeError, KeyError) as error:
                            discovery_output = invalid(str(error))
                        except Exception:
                            discovery_output = {'status': 'unavailable', 'error_code': 'TOOL_UNAVAILABLE'}
                        results.append(function_result(discovery_call, discovery_output))
                    if discovery_call is not None:
                        history_calls = state.setdefault('call_history', [])
                        history_calls.append({'name': discovery_call['name'], 'backend': True})
                    continue
                if not confirmed:
                    raise ValueError('Call update_requirements at the start of this turn before using product tools')
                if name == 'discover_products':
                    discovery_status = None
                    args = discovery_arguments(args, requirements)
                if name in {'inspect_products', 'compare_products', 'get_offers'} and any(pid not in pool for pid in args['product_ids']):
                    raise ValueError('Inspect/compare/get_offers only IDs from latest discovery pool')
                output = getattr(advisor.tools, name)(**args)
                if name == 'discover_products':
                    pool = {p['product_id']: p for p in output['products']}
                    discovery_status = output['status']
                elif name == 'compare_products':
                    comparison = output.get('metadata', {}).get('comparison')
                elif name == 'get_offers':
                    pass
                elif name == 'search_product_documents':
                    # DE RAG chunk lane: product_key namespace, quarantined
                    # pilot. Deliberately not merged into catalog `evidence`,
                    # which fact-check validates against discovery pool ids.
                    pass
                else:
                    evidence.update((e['product_id'], e['document_id']) for e in output['evidence'])
            except ValueError as error:
                output = invalid(str(error))
                if name == 'update_requirements':
                    requirement_update_failed = True
            except (TypeError, KeyError):
                output = invalid()
                if name == 'update_requirements':
                    requirement_update_failed = True
            except Exception:
                output = {'status': 'unavailable', 'error_code': 'TOOL_UNAVAILABLE'}
            results.append(function_result(call, output))
            state.setdefault('call_history', []).append({'name': name, 'backend': False})
        # Invalid requirement tool arguments get bounded repair attempts;
        # discovery failures remain fail-closed clarifications.
        update_failed = None
        if results and state['calls'][-1].get('name') == 'update_requirements':
            update_failed = results[-1].get('functionResponse', {}).get('response', {})
        if update_failed and update_failed.get('status') in {'invalid_input', 'unavailable'}:
            if requirement_update_failed:
                requirement_failures += 1
                if requirement_failures < advisor.max_validation_retries:
                    return {'messages': state['messages'] + [{'role': 'user', 'parts': results}],
                            'pool': pool, 'evidence': evidence, 'calls_used': calls_used,
                            'requirements': requirements, 'requirements_confirmed': confirmed,
                            'discovery_status': discovery_status, 'comparison': comparison,
                            'validation_failures': state.get('validation_failures', 0),
                            'last_validation_error': state.get('last_validation_error'),
                            'requirement_failures': requirement_failures}
                answer = ('Mình chưa thể chuyển yêu cầu thành bộ lọc tìm kiếm. '
                          'Bạn thử gửi lại, ví dụ: “laptop tối đa 25 triệu”.')
            else:
                answer = ('Danh mục hoặc điều kiện bạn yêu cầu chưa hợp lệ hoặc chưa có '
                          'trong nguồn dữ liệu đang kết nối. Bạn có thể chọn danh mục '
                          'khác hoặc điều chỉnh lại các điều kiện?')
            return {
                'response': {
                    'status': 'clarification_needed',
                    'answer': answer,
                    'selected_products': [],
                    'requirements': deepcopy(requirements),
                    'metadata': {'is_mock': advisor.tools.repository.is_mock,
                                 'source': advisor.tools.repository.name,
                                 'error_code': update_failed.get('error_code', 'INVALID_REQUIREMENTS'),
                                 'detail': update_failed.get('message')},
                },
                'completed': True,
                'validation_failures': state.get('validation_failures', 0),
                'last_validation_error': state.get('last_validation_error'),
                'messages': state['messages'] + [{'role': 'user', 'parts': results}],
                'pool': pool, 'evidence': evidence, 'calls_used': calls_used,
                'requirements': requirements, 'requirements_confirmed': confirmed,
                'discovery_status': discovery_status, 'comparison': comparison,
                'requirement_failures': requirement_failures,
                'validation_failures': state.get('validation_failures', 0),
                'last_validation_error': state.get('last_validation_error')}
        return {'messages': state['messages'] + [{'role': 'user', 'parts': results}],
                'pool': pool, 'evidence': evidence, 'calls_used': calls_used,
                'requirements': requirements, 'requirements_confirmed': confirmed,
                'discovery_status': discovery_status, 'comparison': comparison,
                'requirement_failures': requirement_failures,
                'validation_failures': state.get('validation_failures', 0),
                'last_validation_error': state.get('last_validation_error')}

    def validate_response(state):
        call = state['calls'][0]
        calls_used = state['calls_used'] + 1
        if calls_used > advisor.max_calls:
            return fail('tool_call_limit', state=state)
        try:
            args = deepcopy(call.get('args', {}))
            # Normalize nullable optional response fields before schema validation.
            # A clarification can never contain selected products.
            if args.get('selected_products', object()) is None:
                args['selected_products'] = []
            # A clarification is a valid terminal response before product
            # deliberation. Do not fact-check recommendation-only fields that
            # the model may have included speculatively (criteria/evidence/
            # deliberation). The client must never receive those fields in a
            # clarification response.
            validate(args, RESPONSE_SCHEMA)
            is_clarification = args.get('status') == 'clarification_needed'
            if is_clarification:
                if args.get('selected_products'):
                    raise ValueError('Clarification must not select products')
                for key in ('rationale', 'deliberation', 'comparison', 'criteria_assessments'):
                    args.pop(key, None)
            else:
                advisor._validate_final(args, state['pool'], state['evidence'], state['requirements'])

            if not is_clarification and not state['requirements_confirmed']:
                raise ValueError('Confirm active requirements with update_requirements first')
            if args['status'] == 'no_match' and state['discovery_status'] != 'empty':
                raise ValueError('no_match requires an empty discovery result')
            if args['status'] == 'source_unavailable' and state['discovery_status'] != 'unavailable':
                raise ValueError('source_unavailable requires a failed discovery source')
            response = deepcopy(args)
            clarification_turns = state.get('clarification_turns', 0)
            if is_clarification:
                clarification_turns += 1
            else:
                clarification_turns = 0
            response['requirements'] = deepcopy(state['requirements'])
            # The model may both ask a material follow-up question and submit
            # recommendations. That is contradictory for the client: it would
            # render cards while telling the user that a decision is pending.
            # Treat the explicit open_questions as authoritative and make this
            # a clarification turn instead of exposing a misleading selection.
            if (response['status'] == 'recommended'
                    and response['requirements'].get('open_questions')):
                response['status'] = 'clarification_needed'
                response['selected_products'] = []
                response['criteria_assessments'] = []
                response.pop('comparison', None)
                response.pop('deliberation', None)
                response['answer'] = 'Để tư vấn chính xác hơn, bạn cho mình biết thêm: ' + ' '.join(response['requirements'].get('open_questions', []))
            response['product_cards'] = product_cards(response['selected_products'], state['pool'])
            response['product_table'] = product_table(response['product_cards'])
            response['progress'] = public_progress(state.get('call_history'))
            assessments = response.get('criteria_assessments', [])
            response['criteria_assessments'] = deepcopy(assessments)
            response['fit_results'] = [dict(product_id=item['product_id'], **score_product(state['pool'][item['product_id']], state['requirements'], assessments, state['evidence'])) for item in response['selected_products']]
            if assessments:
                response.update(confidence(assessments, state['requirements']))
            if state.get('comparison') is not None:
                response['comparison'] = deepcopy(state['comparison'])
            response['metadata'] = dict(is_mock=advisor.tools.repository.is_mock,
                source=advisor.tools.repository.name, tool_calls=calls_used - 1,
                progress=public_progress(state.get('call_history')),
                validation_retries=state.get('validation_failures', 0))
            if _debug_metadata_enabled():
                response['metadata']['debug'] = {
                    'tool_trace': _trace(state),
                    'previous_validation_error': state.get('last_validation_error'),
                }
                logger.debug('advisor validation metadata: %s', response['metadata']['debug'])
            if response['metadata']['is_mock']:
                response['answer'] = '[DỮ LIỆU MẪU HƯ CẤU] ' + response['answer']
        except (ValueError, TypeError, KeyError) as error:
            detail = str(error) if isinstance(error, (ValueError, TypeError, KeyError)) else 'final response validation failed'
            failures = state.get('validation_failures', 0) + 1
            if failures >= advisor.max_validation_retries:
                return {
                    'response': advisor._failure('validation_retry_limit', detail),
                    'completed': True,
                    'calls_used': calls_used,
                    'validation_failures': failures,
                    'last_validation_error': detail,
                    'messages': state['messages'] + [{'role': 'user', 'parts': [function_result(call, invalid(detail))]}],
                }
            return {'calls_used': calls_used, 'validation_failures': failures,
                    'last_validation_error': detail,
                    'messages': state['messages'] + [
                        {'role': 'user', 'parts': [function_result(call, invalid(detail))]}]}
        return {'response': response, 'completed': True, 'calls_used': calls_used,
                'clarification_turns': clarification_turns,
                'messages': state['messages'] + [{'role': 'user', 'parts': [function_result(call, {'status': 'accepted'})]}]}

    def after_agent(state):
        if state['response'] is not None:
            return END
        calls = state['calls']
        return 'validate_response' if len(calls) == 1 and calls[0].get('name') == 'finish_response' else 'tools'

    def after_work(state):
        return END if state['response'] is not None else 'advisor'

    builder = StateGraph(AgentState)
    builder.add_node('advisor', agent)
    builder.add_node('tools', tools)
    builder.add_node('validate_response', validate_response)
    builder.add_edge(START, 'advisor')
    builder.add_conditional_edges('advisor', after_agent, ['tools', 'validate_response', END])
    builder.add_conditional_edges('tools', after_work, ['advisor', END])
    builder.add_conditional_edges('validate_response', after_work, ['advisor', END])
    return builder.compile()
