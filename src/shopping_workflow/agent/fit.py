"""Deterministic session-scoped fit and confidence calculations."""

from ..retrieval.filters import parse_request, matches

WEIGHTS = {'goals': 0.35, 'evidence': 0.15, 'priority': 0.10}


def _text_signal(values, terms):
    text = ' '.join(str(value).casefold() for value in values)
    return any(term in text for term in terms)


def _programming_signal(product):
    """Estimate catalog alignment, not real-world performance."""
    attrs = product.get('attributes') or {}
    cpu = attrs.get('cpu_model') or attrs.get('cpu_details') or attrs.get('cpu_family')
    ram = attrs.get('ram_gb')
    storage = attrs.get('storage_gb')
    score = sum((bool(cpu), isinstance(ram, (int, float)) and ram >= 16,
                 isinstance(storage, (int, float)) and storage >= 512)) / 3
    return round(score, 3)


def _lightweight_signal(product):
    """Soft preference signal from catalog weight; never filters a product."""
    weight = (product.get('attributes') or {}).get('weight_kg')
    if not isinstance(weight, (int, float)):
        return 0.0
    if weight <= 1.1:
        return 1.0
    if weight <= 1.2:
        return 0.8
    if weight <= 1.4:
        return 0.5
    return 0.2


def _catalog_preference_signal(product, goals, soft_intents):
    values = list(goals) + list(soft_intents)
    score = None
    notes = []
    if _text_signal(values, ('lập trình', 'programming', 'code', 'developer', 'phát triển')):
        score = _programming_signal(product)
        notes.append('catalog programming-readiness signal; not a performance benchmark')
    if _text_signal(values, ('nhẹ', 'mỏng', 'di chuyển', 'portable', 'light')):
        light = _lightweight_signal(product)
        score = light if score is None else (score + light) / 2
        notes.append('weight-based lightweight preference signal')
    return score, notes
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
    priority = requirements.get('priority_order') or []
    # A budget/category-only request establishes eligibility, not personal
    # suitability. Do not manufacture a fit score from the hard-constraint gate.
    has_fit_signal = bool(goals or priority)  # catalog criteria alone do not express a user preference

    goal_values = [STATUS_SCORE.get(by_name[g].get('status'), 0.0) for g in goals if g in by_name]
    preference_score, preference_notes = _catalog_preference_signal(
        product, goals, requirements.get('soft_intents') or [])
    if not has_fit_signal:
        return {
            'eligible': True,
            'session_fit_score': None,
            'fit_label': 'mới xác nhận điều kiện giá và nguồn hàng',
            'fit_breakdown': {'hard_constraints': 1.0},
            'unknown_penalty': 0.0,
            'score_meaning': 'No suitability score: the request contains no workload or preference signal yet.',
            'catalog_coverage': 0.0,
        }
    if goals:
        # Prefer explicit criteria assessments. If the model did not create a
        # matching workload criterion, use only the bounded catalog signal for
        # known intents; this is alignment, not proof of performance.
        goal_score = sum(goal_values) / len(goals) if goal_values else (preference_score or 0.0)
    else:
        goal_score = preference_score if preference_score is not None else 1.0
    if preference_score is not None and goals:
        goal_score = (goal_score + preference_score) / 2
    catalog_known = sum(_catalog_value(product, x.get('criterion')) is not None for x in criteria)
    evidence_count = sum(bool(x.get('evidence_ids')) for x in criteria)
    # Evidence coverage measures direct evidence only. Catalog facts are
    # reported separately so known price/RAM cannot inflate document coverage.
    evidence_coverage = evidence_count / len(criteria) if criteria else 0.0
    catalog_coverage = catalog_known / len(criteria) if criteria else 0.0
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
                 'evidence_coverage': evidence_coverage, 'catalog_coverage': catalog_coverage,
                 'priority_alignment': priority_score}
    score = round(max(0.0, min(1.0, 0.40 + WEIGHTS['goals'] * goal_score + WEIGHTS['evidence'] * evidence_coverage + WEIGHTS['priority'] * priority_score - unknown_penalty)) * 100)
    result = {'eligible': True, 'session_fit_score': score,
              'fit_label': 'phù hợp cao trong pool hiện tại' if score >= 75 else 'phù hợp một phần trong pool hiện tại' if score >= 50 else 'phù hợp thấp trong pool hiện tại',
              'fit_breakdown': breakdown, 'unknown_penalty': round(unknown_penalty, 3),
              'score_meaning': 'relative session fit within the eligible discovery pool; not probability or guarantee',
              'catalog_coverage': round(catalog_coverage, 3)}
    if preference_notes:
        result['fit_notes'] = preference_notes
    return result


def confidence(assessments=None, requirements=None):
    items = [x for a in (assessments or []) for x in a.get('criteria_assessment', [])]
    total = len(items)
    unknown = sum(x.get('status') == 'unknown' for x in items)
    evidence = sum(bool(x.get('evidence_ids')) for x in items)
    catalog = sum(x.get('status') in {'satisfied', 'partially_met', 'not_satisfied'} and not x.get('evidence_ids') for x in items)
    # Keep evidence coverage semantically strict: catalog facts and documents
    # are useful but must not be collapsed into one misleading percentage.
    evidence_coverage = (evidence / total) if total else 0.0
    catalog_coverage = (catalog / total) if total else 0.0
    unknown_ratio = unknown / total if total else 1.0
    assumptions = len((requirements or {}).get('assumptions') or [])
    value = evidence_coverage * 0.45 + catalog_coverage * 0.25 + (1 - unknown_ratio) * 0.2 + (0.1 if not assumptions else 0)
    # Missing workload-critical fields (CPU, battery, display, etc.) or any
    # unresolved criterion must prevent a high-confidence claim.
    if unknown:
        value = min(value, 0.6)
    level = 'high' if value >= .75 and not unknown else 'medium' if value >= .35 else 'low'
    reasons = []
    if evidence_coverage < 1: reasons.append('Một số tiêu chí chưa có evidence trực tiếp.')
    if catalog_coverage < 1: reasons.append('Một số tiêu chí chưa có catalog fact.')
    if unknown: reasons.append(f'{unknown} tiêu chí vẫn là unknown.')
    if total and evidence_coverage == 0: reasons.append('Chưa có tài liệu/evidence trực tiếp cho các tiêu chí đã đánh giá.')
    if assumptions: reasons.append('Kết luận còn dựa trên assumption chưa được xác nhận.')
    if not reasons: reasons.append('Các tiêu chí chính có căn cứ phù hợp.')
    return {'confidence_level': level, 'confidence_reasons': reasons, 'evidence_coverage': round(evidence_coverage, 3), 'catalog_coverage': round(catalog_coverage, 3), 'confidence_score_meaning': 'confidence in available evidence, not product suitability probability'}
