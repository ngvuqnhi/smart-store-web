"""Coverage of supporting facts for this answer, independent of product ordering."""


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
