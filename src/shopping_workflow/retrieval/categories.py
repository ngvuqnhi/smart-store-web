"""Application-level category metadata and alias resolution.

Gold category_code remains the source of truth. This layer only resolves user
language and describes query-time capability; unknown codes stay generic.
"""
import json
from pathlib import Path
from typing import Iterable

_PATH = Path(__file__).with_name('category_capabilities.json')
_CONFIG = json.loads(_PATH.read_text(encoding='utf-8'))
_CATEGORIES = _CONFIG.get('categories', {})
_ALIASES = {}
for code, meta in _CATEGORIES.items():
    for value in [code, meta.get('label_vi', ''), *meta.get('aliases', [])]:
        if value:
            _ALIASES[' '.join(value.casefold().split())] = code


def resolve_category(value: str, known: Iterable[str] = ()) -> dict:
    """Return canonical code, or an explicit unresolved result.

    Gold known_categories remains authoritative; registry aliases only resolve
    language and never invent a category absent from Gold.
    """
    from .registry import resolve as resolve_registry
    normalized = ' '.join(value.casefold().split()) if isinstance(value, str) else ''
    known_set = set(known or ())
    registry_result = resolve_registry(normalized, known_set)
    code = registry_result.get('category') if registry_result.get('status') != 'unknown' else None
    if not code:
        if normalized in known_set:
            code = normalized
        else:
            code = _ALIASES.get(normalized)
        if known_set and code not in known_set:
            code = None

    if code and known_set and code not in known_set:
        return {'status': 'unavailable', 'input': value, 'category': code}

    if not code:
        return {'status': 'unknown', 'input': value, 'category': None}
    if known_set and code not in known_set:
        return {'status': 'unavailable', 'input': value, 'category': code}
    meta = _CATEGORIES.get(code, {})
    return {'status': 'ok', 'input': value, 'category': code,
            'level': meta.get('level', 'generic'), 'label_vi': meta.get('label_vi', code),
            'comparison_fields': list(meta.get('comparison_fields', ['brand', 'price_vnd']))}


def metadata_for(category: str) -> dict:
    meta = _CATEGORIES.get(category, _CONFIG.get('generic_defaults', {}))
    return {'category': category, 'level': meta.get('level', 'generic'),
            'label_vi': meta.get('label_vi', category),
            'comparison_fields': list(meta.get('comparison_fields', ['brand', 'price_vnd']))}


def capabilities_for(known: Iterable[str]) -> list[dict]:
    return [metadata_for(code) for code in sorted(set(known or ())) ]
