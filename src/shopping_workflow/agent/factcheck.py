"""Check structured claims against this turn's selected catalog offers and evidence IDs.

Free-form descriptions still require careful prompting. A model-generated
comparison cannot serve as an independent source for a price claim.
"""
from ..schemas.deliberation import DELIBERATION_SCHEMA
from ..schemas.validation import validate as validate_schema
from ..retrieval.filters import parse_request, matches
from ..tools.catalog import _compare_value


def _eligible_price(product):
    """The offer price on a pool row, only when it is an eligible VND price."""
    offer = product.get('offer') or {}
    price = offer.get('price_vnd')
    return price if (type(price) is int and price > 0
                     and offer.get('currency') == 'VND'
                     and offer.get('availability_status') == 'IN_STOCK') else None


def _catalog_value(product, field):
    """Canonical string form of a catalog/pool fact, or None when unknown.

    Criteria may refer to an active constraint (for example ``max_price_vnd``)
    while catalog facts use the underlying field (``price_vnd``). Normalize
    those safe aliases here; this does not relax the constraint check.
    """
    field = {
        'max_price_vnd': 'price_vnd',
        'min_price_vnd': 'price_vnd',
        'min_ram_gb': 'ram_gb',
        'max_weight_kg': 'weight_kg',
    }.get(field, field)
    # Discovery pool rows expose the selected eligible offer as ``offer``;
    # raw catalog rows expose offers as a list. Prefer the exact pool offer
    # shown to the user so price assessments remain grounded in this turn.
    if field == 'price_vnd':
        offer = product.get('offer') or {}
        price = offer.get('price_vnd')
        if (offer.get('currency') == 'VND'
                and offer.get('availability_status') == 'IN_STOCK'
                and type(price) is int and price > 0):
            return str(price)
    value = _compare_value(product, field)
    if value is None:
        return None
    return value if isinstance(value, str) else str(value)


def _check_matched_fact(fact, pool):
    product = pool.get(fact['product_id'])
    if product is None:
        raise ValueError(f"Fact product {fact['product_id']} is not in the latest discovery pool")
    if fact['field'] == 'price_vnd':
        price = _eligible_price(product)
        if price is None or str(fact['value']) != str(price):
            raise ValueError('Price fact must equal an eligible offer price shown this turn')
        return
    expected = _catalog_value(product, fact['field'])
    if expected is None:
        raise ValueError(f"Fact {fact['field']}={fact['value']} is not in the catalog; use unknowns instead")
    if fact['value'] != expected:
        raise ValueError(f"Fact {fact['field']} differs from catalog (catalog: {expected})")


def fact_check(response, pool, evidence, requirements):
    """Run every deterministic rule; raise ValueError on the first violation."""
    pool_ids = set(pool)
    rationale = response.get('rationale') or {}
    deliberation = response.get('deliberation')

    # 1. Every referenced product belongs to the latest discovery pool.
    items = (list(rationale.get('matched_facts', [])) + list(rationale.get('trade_offs', []))
             + list(rationale.get('unknowns', [])))
    if deliberation:
        items += (list(deliberation.get('matched_facts', [])) + list(deliberation.get('trade_offs', []))
                  + list(deliberation.get('unknowns', [])))
    for item in items:
        if item['product_id'] not in pool_ids:
            raise ValueError('Rationale product must belong to latest discovery pool')

    # 2. Matched facts must be grounded in catalog facts or shown prices.
    for fact in rationale.get('matched_facts', []):
        _check_matched_fact(fact, pool)
    if deliberation:
        _check_deliberation(deliberation, pool, evidence)

    # 3. Unknowns must not assert values the catalog actually has.
    for item in list(rationale.get('unknowns', [])) + (
            list(deliberation.get('unknowns', [])) if deliberation else []):
        if _catalog_value(pool[item['product_id']], item['field']) is not None:
            raise ValueError(f"Unknown field {item['field']} is actually known in catalog; move it to matched_facts")

    # 4. Selected products must still satisfy the active hard constraints,
    #    with price checked against the eligible offer shown on the pool row
    #    (the same rule discovery applied when building the pool).
    assessments = response.get('criteria_assessments', [])
    seen_assessments = set()
    for assessment in assessments:
        pid = assessment['product_id']
        if pid not in pool or pid in seen_assessments:
            raise ValueError('Criteria assessment product must be unique and belong to latest pool')
        seen_assessments.add(pid)
        for item in assessment.get('criteria_assessment', []):
            status = item['status']
            ids = item.get('evidence_ids', [])
            if any((pid, doc) not in evidence for doc in ids):
                raise ValueError(f'Criteria evidence invalid for product {pid}; offending IDs={ids}; allowed IDs={[doc for product_id, doc in evidence if product_id == pid]}')
            actual = _catalog_value(pool[pid], item['criterion'])
            known = actual is not None
            if status == 'unknown' and (item.get('value') is not None or ids):
                raise ValueError('Unknown criteria must have value=null and evidence_ids=[]')
            if not known and not ids and status == 'partially_met':
                raise ValueError('Partial assessment requires a catalog fact or product evidence, otherwise use unknown')
            if known and str(item.get('value')) != actual:
                raise ValueError('Criteria value differs from catalog')
            if status == 'unknown' and known:
                raise ValueError('Unknown criterion is available in catalog; use a grounded status')
            if status == 'satisfied' and not known and not ids:
                raise ValueError(f'Satisfied criterion {item["criterion"]} for product {pid} requires a catalog fact or same-product evidence; use unknown with value=null and evidence_ids=[] when unavailable')
            if status == 'not_satisfied' and not known and not ids:
                raise ValueError(f'Not satisfied criterion {item["criterion"]} for product {pid} requires a catalog fact or same-product evidence; use unknown with value=null and evidence_ids=[] when unavailable')
            if status == 'partially_met' and not item['reason'].strip():
                raise ValueError('Partially met criterion requires a reason')

    selected = response.get('selected_products', [])
    if selected and requirements.get('category') and requirements.get('hard_constraints'):
        _, predicates = parse_request(requirements)
        for item in selected:
            row = dict(pool[item['product_id']], **{k: v for k, v in (pool[item['product_id']].get('offer') or {}).items()})
            if not matches(row, predicates):
                raise ValueError(f"Selected product {item['product_id']} violates active hard constraints")

    # 5. Evidence belongs to its product and was retrieved this turn.
    for item in selected:
        for doc in item.get('evidence_ids', []):
            if (item['product_id'], doc) not in evidence:
                raise ValueError('Evidence must belong to selected product and be retrieved this turn')


def _check_deliberation(deliberation, pool, evidence):
    """Structured deliberation is itself a matched-facts/trade-off/unknown
    statement, so it is checked with the same fail-closed rules."""
    validate_schema(deliberation, DELIBERATION_SCHEMA)
    product = pool.get(deliberation['product_id'])
    if product is None:
        raise ValueError('Deliberation product must belong to the latest discovery pool')
    for fact in deliberation.get('matched_facts', []):
        _check_matched_fact(fact, pool)
    for doc in deliberation.get('evidence_ids', []):
        if (deliberation['product_id'], doc) not in evidence:
            raise ValueError(f'Deliberation evidence invalid for product {deliberation["product_id"]}; offending IDs={deliberation.get("evidence_ids", [])}; allowed IDs={[doc for product_id, doc in evidence if product_id == deliberation["product_id"]]}')
    # trade_offs and unknowns product membership is already enforced by
    # fact_check rule 1; confidence_notes stay free-form, capped by schema.
