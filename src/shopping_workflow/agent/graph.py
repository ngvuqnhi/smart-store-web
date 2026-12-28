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
from ..schemas.tools import TOOL_SCHEMAS, selection_tool
from ..retrieval.discovery import CandidateSource
from ..schemas.validation import validate
from ..schemas.requirements import UPDATE_REQUIREMENTS, apply_patch, discovery_arguments
from .presentation import product_cards, product_table, disclose_budget
from .prompts import SYSTEM_PROMPT, categories_line
from .confidence import confidence
from .personalization import profile_hints
from .factcheck import fact_check
from .progress import public_progress


class AgentState(TypedDict):
    # Replacement semantics: each node returns the complete updated channel.
    # Raw provider parts must not be converted to generic message objects.
    messages: list[dict]
    candidate_source: CandidateSource | None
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
            # Selection is mandatory for a non-empty snapshot. Only the
            # summary is in messages, never the private eligible rows.
            source = state.get('candidate_source')
            if not state['requirements_confirmed']:
                declarations = [UPDATE_REQUIREMENTS]
            elif source is not None:
                declarations = [selection_tool(source.summary)]
            elif state['pool']:
                names = {'inspect_products', 'compare_products', 'get_offers'}
                if getattr(advisor.tools, 'chunk_repository', None) is not None:
                    names.add('search_product_documents')
                declarations = [d for d in TOOL_SCHEMAS if d['name'] in names] + [FINISH_TOOL]
            else:
                declarations = [FINISH_TOOL]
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
        source = state.get('candidate_source')
        history = list(state.get('call_history', []))
        for call in state['calls']:
            calls_used += 1
            if calls_used > advisor.max_calls:
                return fail('tool_call_limit', state=state)
            name, args = call.get('name'), call.get('args', {})
            try:
                if name == 'update_requirements':
                    if len(state['calls']) != 1 or confirmed:
                        raise ValueError('Call update_requirements alone at the start of the turn')
                    if isinstance(args, dict) and args.get('hard_constraints', {}) is None:
                        args = dict(args, hard_constraints={})
                    known = getattr(advisor.tools.repository, 'known_categories', []) or []
                    requirements = apply_patch(requirements, args, known_categories=known)
                    confirmed, requirement_failures = True, 0
                    pool, evidence, comparison, source, discovery_status = {}, set(), None, None, None
                    output = dict(status='ok', requirements=deepcopy(requirements))
                    if requirements.get('category'):
                        calls_used += 1
                        if calls_used > advisor.max_calls:
                            return fail('tool_call_limit', state=state)
                        history.append({'name': 'discover_products', 'backend': True})
                        discovery_args = discovery_arguments({'category': requirements['category']}, requirements)
                        try:
                            snapshot = advisor.tools.prepare_candidates(**discovery_args)
                        except Exception:
                            logger.exception('Catalog discovery failed')
                            return fail('SOURCE_UNAVAILABLE', state=state)
                        discovery_status = 'ok' if snapshot.rows else 'empty'
                        source = snapshot if snapshot.rows else None
                        # Pair one result with one provider call, including on Gemini.
                        if target := requirements.get('target_price_vnd'):
                            snapshot.summary['within_target_count'] = sum(
                                row['offer']['price_vnd'] <= target for row in snapshot.rows)
                        output.update(discovery_status=discovery_status, pool_summary=snapshot.summary)
                elif name == 'select_candidates':
                    if not confirmed or source is None or len(state['calls']) != 1:
                        raise ValueError('Call select_candidates alone after a non-empty summary')
                    validate(args, selection_tool(source.summary)['parameters'])
                    selected, compact = source.select(args['strategies'], requirements.get('target_price_vnd'))
                    if selected:
                        pool, source = selected, None
                        output = dict(status='ok', products=compact)
                    else:
                        output = dict(status='empty', products=[],
                                      message='No matches in these views. Retry price_vnd asc without filters.')
                else:
                    if name not in advisor.schemas:
                        raise ValueError('Unknown tool. Use update_requirements then select_candidates')
                    if not confirmed or not pool:
                        raise ValueError('Select candidates from the latest summary first')
                    validate(args, advisor.schemas[name])
                    if name == 'search_product_documents':
                        if getattr(advisor.tools, 'chunk_repository', None) is None:
                            raise ValueError('Chunk repository is not configured')
                    elif any(pid not in pool for pid in args['product_ids']):
                        raise ValueError('Only IDs from the latest selected pool are allowed')
                    output = getattr(advisor.tools, name)(**args)
                    if name == 'compare_products':
                        comparison = output.get('metadata', {}).get('comparison')
                    elif name == 'inspect_products':
                        evidence.update((e['product_id'], e['document_id']) for e in output['evidence'])
            except (ValueError, TypeError, KeyError) as error:
                output = invalid(str(error))
            except Exception:
                logger.exception('Product tool failed')
                output = {'status': 'unavailable', 'error_code': 'TOOL_UNAVAILABLE'}
            results.append(function_result(call, output))

        update = dict(messages=state['messages'] + [{'role': 'user', 'parts': results}],
                      candidate_source=source, pool=pool, evidence=evidence, calls_used=calls_used,
                      requirements=requirements, requirements_confirmed=confirmed,
                      discovery_status=discovery_status, comparison=comparison, call_history=history,
                      requirement_failures=requirement_failures)
        if len(state['calls']) == 1 and name == 'update_requirements' and not confirmed:
            update['requirement_failures'] += 1
            if update['requirement_failures'] >= advisor.max_validation_retries:
                update.update(completed=True, response={
                    'status': 'clarification_needed',
                    'answer': 'Mình chưa thể chuyển yêu cầu thành bộ lọc tìm kiếm. Bạn thử gửi lại, ví dụ: “laptop tối đa 25 triệu”.',
                    'selected_products': [], 'requirements': deepcopy(requirements),
                    'metadata': {'is_mock': advisor.tools.repository.is_mock,
                                 'source': advisor.tools.repository.name,
                                 'error_code': output.get('error_code', 'INVALID_REQUIREMENTS'),
                                 'detail': output.get('message')},
                })
        return update

    def validate_response(state):
        call = state['calls'][0]
        calls_used = state['calls_used'] + 1
        if calls_used > advisor.max_calls:
            return fail('tool_call_limit', state=state)
        try:
            args = deepcopy(call.get('args', {}))
            if state.get('candidate_source') is not None:
                raise ValueError('Call select_candidates before finishing from the latest discovery pool')
            if not isinstance(args, dict):
                raise ValueError('Expected an object for finish_response')
            # Normalize nullable optional response fields before schema validation.
            # A clarification can never contain selected products.
            if args.get('selected_products', object()) is None:
                args['selected_products'] = []
            # A clarification is a valid terminal response before product
            # deliberation. Do not fact-check recommendation-only fields that
            # the model may have included speculatively (criteria/evidence/
            # deliberation). The client must never receive those fields in a
            # clarification response.
            # Only compare_products can supply a verified comparison table.
            args.pop('comparison', None)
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
            # Recommend-first policy: a recommendation with refinement
            # questions stays a recommendation; the question belongs at the
            # end of the answer. Only a clarification-status turn may have
            # selected products removed (handled above).
            response['product_cards'] = product_cards(response['selected_products'], state['pool'])
            response['product_table'] = product_table(response['product_cards'])
            if target := state['requirements'].get('target_price_vnd'):
                disclose_budget(response, target)
            response['progress'] = public_progress(state.get('call_history'))
            assessments = response.get('criteria_assessments', [])
            response['criteria_assessments'] = deepcopy(assessments)
            if assessments:
                response.update(confidence(assessments, state['requirements']))
            if state.get('comparison') is not None:
                response['comparison'] = deepcopy(state['comparison'])
            response['metadata'] = dict(is_mock=advisor.tools.repository.is_mock,
                source=advisor.tools.repository.name, tool_calls=calls_used - 1,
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
