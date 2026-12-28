"""Validated patches to the session's active shopping requirements."""
from copy import deepcopy

from .tools import _CONSTRAINTS, _STRING_LIST
from .validation import validate
from ..retrieval.filters import parse_request
from ..retrieval.categories import resolve_category

UPDATE_REQUIREMENTS = {
    'name': 'update_requirements',
    'description': (
        'At the start of EVERY user turn, record or confirm the active requirements before discovery. '
        'Patch only fields explicitly changed by the user; preserve all others. '
        'An empty patch confirms unchanged requirements. Call alone. '
        'Use remove_hard_constraints to remove constraints explicitly withdrawn by the user. hard_constraints must be an object mapping field to value; if there are no hard constraints, omit it or use {} (never null, list, or string). '
        'soft_intents, goals, priority_order, assumptions and open_questions replace their '
        'respective lists when supplied; include all still-relevant items. Goals and assumptions '
        'are explanatory only and never become hard filters.'
    ),
    'parameters': {
        'type': 'object', 'additionalProperties': False,
        'properties': {
            'category': {'type': 'string', 'minLength': 1,
                         'description': 'Product category code; categories with data are listed in the system prompt'},
            'target_price_vnd': {
                'type': 'integer', 'minimum': 0,
                'description': 'Approximate user budget in VND, never a hard cap. Use 0 only to withdraw the target. Never derive from profile.'},
            'hard_constraints': {'type': 'object', 'additionalProperties': False, 'properties': _CONSTRAINTS},
            'remove_hard_constraints': {'type': 'array', 'maxItems': len(_CONSTRAINTS),
                                        'items': {'type': 'string', 'enum': list(_CONSTRAINTS)}},
            'soft_intents': _STRING_LIST,
            'goals': _STRING_LIST,
            'priority_order': _STRING_LIST,
            'assumptions': _STRING_LIST,
            'open_questions': _STRING_LIST,
        },
    },
}


def empty_requirements():
    return {
        'category': '', 'hard_constraints': {}, 'soft_intents': [],
        'goals': [], 'priority_order': [], 'assumptions': [],
        'open_questions': [], 'revision': 0,
    }


def canonical_key(key):
    return key[7:] if key.startswith('equals_') else key


def apply_patch(current, patch, *, known_categories=None):
    """Atomic patch: bad or conflicting updates leave the current state untouched."""
    validate(patch, UPDATE_REQUIREMENTS['parameters'])
    updated = empty_requirements()
    updated.update(deepcopy(current))
    for key in ('goals', 'priority_order', 'assumptions', 'open_questions'):
        value = updated.get(key)
        if not isinstance(value, list):
            updated[key] = []
        else:
            updated[key] = list(dict.fromkeys(value))
    updated.setdefault('soft_intents', [])
    updated.setdefault('hard_constraints', {})
    updated.setdefault('revision', 0)
    previous_category = updated.get('category', '')
    if 'category' in patch:
        raw_category = patch['category']
        resolved = resolve_category(raw_category, known_categories or ())
        if known_categories and resolved['status'] != 'ok':
            raise ValueError(f"Category is not available in the active catalog: {raw_category}")
        # Unknown values may be legitimate Gold codes not yet represented in
        # the application metadata; keep them so data-driven categories remain
        # supported. Known aliases are normalized to their canonical code.
        updated['category'] = resolved['category'] or raw_category
        if updated['category'] != raw_category:
            updated['category_input'] = raw_category
        # Requirements are category-scoped. Do not carry laptop constraints
        # into an independent RAM/component query (or vice versa).
        if previous_category and updated['category'] != previous_category:
            updated.pop('target_price_vnd', None)
            updated['hard_constraints'] = {}
            updated['soft_intents'] = []
            updated['goals'] = []
            updated['priority_order'] = []
            updated['assumptions'] = []
            updated['open_questions'] = []
    additions = {canonical_key(k): v for k, v in patch.get('hard_constraints', {}).items()}
    # Reject contradictory equality aliases instead of silently dropping one.
    for key, value in patch.get('hard_constraints', {}).items():
        if additions[canonical_key(key)] != value:
            raise ValueError('Conflicting equality aliases')
    removals = {canonical_key(k) for k in patch.get('remove_hard_constraints', [])}
    if removals & additions.keys():
        raise ValueError('Cannot set and remove the same constraint')
    constraints = updated['hard_constraints']
    for key in removals:
        constraints.pop(key, None)
    constraints.update(additions)
    # A new explicit budget replaces an older soft target. An approximate
    # target alone never relaxes an existing hard cap.
    if 'target_price_vnd' in patch or additions.keys() & {'price_vnd', 'max_price_vnd'}:
        updated.pop('target_price_vnd', None)
        if patch.get('target_price_vnd'):
            updated['target_price_vnd'] = patch['target_price_vnd']
    target = updated.get('target_price_vnd')
    if target and target > constraints.get('max_price_vnd', target):
        raise ValueError('Target exceeds current hard ceiling. Keep the ceiling unless explicitly withdrawn.')
    for key in ('soft_intents', 'goals', 'priority_order', 'assumptions', 'open_questions'):
        if key in patch:
            updated[key] = list(dict.fromkeys(patch[key]))
    if 'assumptions' in patch:
        # Explicit goals/intents supersede assumptions that merely restate or
        # contradict them; assumptions remain clearly non-authoritative.
        explicit = set(updated.get('goals', [])) | set(updated.get('soft_intents', []))
        updated['assumptions'] = [item for item in updated['assumptions'] if item not in explicit]
    if updated['category']:
        parse_request(updated)
    elif constraints:
        raise ValueError('Set category before adding constraints')
    updated['revision'] += 1
    return updated


def discovery_arguments(args, requirements):
    """Inject authoritative requirements; reject any attempted filter changes."""
    if not requirements['category']:
        raise ValueError('Category is unresolved; ask the user or update_requirements')
    if args['category'] != requirements['category']:
        raise ValueError('Discovery category must match current requirements')
    if 'hard_constraints' in args:
        supplied = {canonical_key(k): v for k, v in args['hard_constraints'].items()}
        if supplied != requirements['hard_constraints']:
            raise ValueError('Do not change filters in discovery; update_requirements first')
    if 'soft_intents' in args and args['soft_intents'] != requirements['soft_intents']:
        raise ValueError('Discovery soft_intents must match current requirements')
    return dict(args, hard_constraints=deepcopy(requirements['hard_constraints']),
                soft_intents=list(requirements['soft_intents']))
