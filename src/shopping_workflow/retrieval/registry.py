"""Inheritance-aware category registry with fail-closed resolution."""
import json
from functools import lru_cache
from pathlib import Path

_PATH = Path(__file__).with_name('category_registry.json')
_CONFIG = json.loads(_PATH.read_text(encoding='utf-8'))
_PROFILES = _CONFIG.get('profiles', {})
_CATEGORIES = _CONFIG.get('categories', {})


def _merge(parent, child):
    result = dict(parent)
    for key, value in child.items():
        if key in {'filter_fields', 'comparison_fields'}:
            result[key] = list(dict.fromkeys([*result.get(key, []), *value]))
        elif key in {'intent_signals', 'intent_aliases'}:
            merged = {k: list(v) for k, v in result.get(key, {}).items()}
            merged.update({k: list(v) for k, v in value.items()})
            result[key] = merged
        elif key != 'inherits_from':
            result[key] = value
    return result


@lru_cache(maxsize=None)
def capability(category):
    category = str(category)
    spec = _CATEGORIES.get(category, {})
    parent_name = spec.get('inherits_from')
    if parent_name:
        parent = capability(parent_name)
    elif category in _PROFILES:
        parent = _resolve_profile(category, ())
    else:
        parent = _resolve_profile('universal', ())
    return _merge(parent, spec)


def _resolve_profile(name, trail):
    if name in trail:
        raise ValueError(f'Category registry inheritance cycle: {name}')
    spec = _PROFILES.get(name)
    if spec is None:
        raise ValueError(f'Unknown category registry profile: {name}')
    parent_name = spec.get('inherits_from')
    parent = _resolve_profile(parent_name, (*trail, name)) if parent_name else {}
    return _merge(parent, spec)


def aliases():
    result = {}
    for code, spec in _CATEGORIES.items():
        for value in [code, *spec.get('aliases', [])]:
            result[' '.join(str(value).casefold().split())] = code
    return result


def registered_categories():
    return sorted(_CATEGORIES)


def cross_aliases():
    return {k: v for k, v in _CONFIG.get('cross_aliases', {}).items()}


def resolve(category, known_categories=()):
    """Resolve a raw category to a Gold-backed code; never invent categories."""
    normalized = ' '.join(str(category).casefold().split()) if category else ''
    known = set(known_categories or ())
    code = normalized if normalized in known else None
    if code is None:
        code = aliases().get(normalized)
    # Cross aliases map near-miss model outputs to a real Gold code only when
    # that code actually has data; unknown inputs stay unavailable, not renamed.
    if code is None and known:
        candidate = cross_aliases().get(normalized)
        if candidate and candidate in known:
            code = candidate
    if code is None:
        code = normalized if normalized in known else aliases().get(normalized, normalized)
    if code not in known and known:
        return {'status': 'unavailable', 'category': code, 'input': category}
    return {'status': 'ok' if code else 'unknown', 'category': code or None, 'input': category}


def filter_fields(category, known_attributes=None):
    spec = capability(category)
    fields = set(spec.get('filter_fields', []))
    fields.update(spec.get('comparison_fields', []))
    for signal in spec.get('intent_signals', {}).values():
        fields.update(item['field'] for item in signal)
    fields.update({'brand', 'price_vnd'})
    if known_attributes is not None:
        fields &= set(known_attributes) | {'brand', 'price_vnd'}
    return fields


def intent_signal_fields(category, intent):
    """Return configured signals whose concept is mentioned by an intent."""
    text = ' '.join(str(intent).casefold().split())
    aliases = capability(category).get('intent_aliases', {})
    matches = []
    for concept, terms in aliases.items():
        if any(term.casefold() in text for term in terms):
            matches.extend(intent_signals(category).get(concept, []))
    return matches


def intent_signals(category):
    return capability(category).get('intent_signals', {})


def known_intent_concepts(category):
    return sorted(capability(category).get('intent_signals', {}))


def _intent_signals(category):
    return capability(category).get('intent_signals', {})


def _aliases_for(category):
    return capability(category).get('intent_aliases', {})


def configured_intent_signals(category, intent):
    text = ' '.join(str(intent).casefold().split())
    return [signal for concept, signals in _intent_signals(category).items()
            if any(term.casefold() in text for term in _aliases_for(category).get(concept, []))
            for signal in signals]


def comparison_fields(category, known_attributes=None):
    fields = capability(category).get('comparison_fields', [])
    if known_attributes is None:
        return list(fields)
    return [field for field in fields if field in set(known_attributes) or field in {'brand', 'price_vnd'}]


def intent_signals(category):
    return capability(category).get('intent_signals', {})
