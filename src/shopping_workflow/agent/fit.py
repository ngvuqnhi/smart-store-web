"""Deterministic session-scoped fit and confidence calculations."""

from ..retrieval.filters import parse_request, matches

WEIGHTS = {'goals': 0.35, 'evidence': 0.15, 'priority': 0.10}
STATUS_SCORE = {'satisfied': 1.0, 'partially_met': 0.5, 'unknown': 0.0, 'not_satisfied': 0.0}


def _catalog_value(product, field):
    if field in product:
        value = product.get(field)
    elif field == 'price_vnd':
        value = (product.get('offer') or {}).get(field)
    else:
        value = (product.get('attributes') or {}).get(field)
    return None if value is None else str(value)


def _assessment_for(product_id, assessments):
    for item in assessments or []:
        if item.get('product_id') == product_id:
            return item.get('criteria_assessment', [])
    return []


def _product_row(product):
    """Flatten the eligible offer into the shape used by filter matching."""
    row = dict(product)
    row.update(product.get("offer") or {})
    return row


def score_product(product, requirements, assessments=None, evidence=None):
    """Score one product for the current session, with a hard constraint gate.

    ``product`` must be the canonical row from the latest discovery pool. The
    gate is deliberately repeated here so this pure function is safe to call
    outside the graph as well as after fact-checking.
    """
    _, predicates = parse_request(requirements)
    if not matches(_product_row(product), predicates):
        return {
            'eligible': False,
            'session_fit_score': None,
            'fit_label': 'không đạt hard constraint',
            'fit_breakdown': {'hard_constraints': 0.0},
            'unknown_penalty': 0.0,
        }
    product_id = product['product_id']
    criteria = _assessment_for(product_id, assessments)
    by_name = {x.get('criterion'): x for x in criteria if x.get('criterion')}
    goals = requirements.get('goals') or requirements.get('soft_intents') or []
    goal_values = [STATUS_SCORE.get(by_name[g].get('status'), 0.0) for g in goals if g in by_name]
    if goal_values:
        goal_score = sum(goal_values) / len(goal_values)
    elif goals:
        # The model often names criteria differently from the goal strings
        # ("Pin tốt" vs. "laptop chạy mượt"); fall back to the mean status of
        # everything it actually assessed instead of a hardcoded zero.
        goal_score = (sum(STATUS_SCORE.get(x.get('status'), 0.0) for x in criteria)
                      / len(criteria)) if criteria else 0.0
    else:
        goal_score = 1.0
    catalog_known = sum(_catalog_value(product, x.get('criterion')) is not None for x in criteria)
    evidence_count = sum(bool(x.get('evidence_ids')) for x in criteria)
    evidence_coverage = (catalog_known + evidence_count) / len(criteria) if criteria else (1.0 if not evidence else 0.0)
    evidence_coverage = min(1.0, evidence_coverage)
    priority = requirements.get('priority_order') or []
    priority_values = [STATUS_SCORE.get(by_name[p].get('status'), 0.0) for p in priority if p in by_name]
    if priority_values:
        priority_score = sum(priority_values) / len(priority_values)
    elif priority:
        priority_score = (sum(STATUS_SCORE.get(x.get('status'), 0.0) for x in criteria)
                           / len(criteria)) if criteria else 0.0
    else:
        priority_score = 0.0
    unknown_penalty = (sum(x.get('status') == 'unknown' for x in criteria) / len(criteria)) * 0.15 if criteria else 0.0
    breakdown = {'hard_constraints': 1.0, 'goals': goal_score,
                 'evidence_coverage': evidence_coverage, 'priority_alignment': priority_score}
    score = round(max(0.0, min(1.0, 0.40 + WEIGHTS['goals'] * goal_score + WEIGHTS['evidence'] * evidence_coverage + WEIGHTS['priority'] * priority_score - unknown_penalty)) * 100)
    return {'eligible': True, 'session_fit_score': score, 'fit_label': 'phù hợp cao trong pool hiện tại' if score >= 75 else 'phù hợp một phần trong pool hiện tại' if score >= 50 else 'phù hợp thấp trong pool hiện tại', 'fit_breakdown': breakdown, 'unknown_penalty': round(unknown_penalty, 3)}


def confidence(assessments=None, requirements=None):
    items = [x for a in (assessments or []) for x in a.get('criteria_assessment', [])]
    total = len(items)
    unknown = sum(x.get('status') == 'unknown' for x in items)
    evidence = sum(bool(x.get('evidence_ids')) for x in items)
    catalog = sum(x.get('status') in {'satisfied', 'partially_met', 'not_satisfied'} and not x.get('evidence_ids') for x in items)
    coverage = min(1.0, ((evidence + catalog) / total)) if total else 0.0
    unknown_ratio = unknown / total if total else 1.0
    assumptions = len((requirements or {}).get('assumptions') or [])
    value = coverage * 0.5 + (1 - unknown_ratio) * 0.4 + (0.1 if not assumptions else 0)
    if unknown:
        # An unresolved soft criterion (e.g. battery test missing) must keep
        # confidence out of 'high' even when catalog facts cover everything.
        value = min(value, 0.6)
    level = 'high' if value >= .75 else 'medium' if value >= .45 else 'low'
    reasons = []
    if coverage < 1: reasons.append('Một số tiêu chí chưa có catalog fact hoặc evidence trực tiếp.')
    if unknown: reasons.append(f'{unknown} tiêu chí vẫn là unknown.')
    if assumptions: reasons.append('Kết luận còn dựa trên assumption chưa được xác nhận.')
    if not reasons: reasons.append('Các tiêu chí chính có căn cứ phù hợp.')
    return {'confidence_level': level, 'confidence_reasons': reasons, 'evidence_coverage': round(coverage, 3)}
