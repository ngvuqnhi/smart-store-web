"""Strict allowlisted filter parsing; both SQL and mock use the same predicates.

Tier B (data-driven): the allowlists live in filter_fields.json next to this
file; this module only loads, validates and enforces them. Opening a new
category or adding a filterable attribute = edit the JSON, no Python change.
"""

import json
from dataclasses import dataclass
from math import isfinite
from pathlib import Path
from typing import Mapping

from .registry import filter_fields as registry_filter_fields, registered_categories

def _registry_category_fields():
    return {category: frozenset(registry_filter_fields(category))
            for category in registered_categories()}


_REGISTRY_CATEGORY_FIELDS = _registry_category_fields()



_CONFIG_PATH = Path(__file__).parent / "filter_fields.json"


def _load_filter_config(path: str | Path | None = None) -> dict:
    """Load filter_fields.json and validate it (fail-fast on typos)."""
    cfg = json.loads(Path(path or _CONFIG_PATH).read_text(encoding="utf-8"))
    fields = cfg.get("fields", {})
    unknown_types = {name: spec.get("type") for name, spec in fields.items()
                     if spec.get("type") not in ("numeric", "text", "boolean")}
    if unknown_types:
        raise ValueError(f"filter_fields.json: unknown field type: {unknown_types}")
    declared = set(fields) | {"price_vnd", "brand"}  # generic built-ins are implicit
    for category, names in cfg.get("categories", {}).items():
        missing = [n for n in names if n not in declared]
        if missing:
            raise ValueError(f"filter_fields.json: {category} lists undeclared fields: {missing}")
    return cfg


_CONFIG = _load_filter_config()

# Canonical attribute names and units; the source of truth is filter_fields.json.
NUMERIC_FIELDS = {name for name, spec in _CONFIG["fields"].items() if spec["type"] == "numeric"}
# Text-valued filter fields (equality only; ranges are rejected by parse_request).
TEXT_FILTER_FIELDS = {name for name, spec in _CONFIG["fields"].items() if spec["type"] == "text"}
BOOLEAN_FILTER_FIELDS = {name for name, spec in _CONFIG["fields"].items() if spec["type"] == "boolean"}
# Filter fields known to work for ANY category: price comes from offers and
# brand from dim_product in every Gold export, so they never need a registry.
GENERIC_FIELDS = frozenset(_CONFIG["generic"])
# Per-category attribute allowlists (registry-backed); a category with no
# entry still accepts GENERIC_FIELDS and nothing else (fail-closed).
CATEGORY_FIELDS = {category: frozenset(names)
                   for category, names in _CONFIG["categories"].items()}
# Compatibility merge: legacy allowlists remain in force; the new inheritance
# registry only ADDS fields whose type is already declared (fail-closed).
# Until the migration is complete this is a union, never a replacement.
for _cat, _reg_fields in _REGISTRY_CATEGORY_FIELDS.items():
    CATEGORY_FIELDS[_cat] = frozenset(CATEGORY_FIELDS.get(_cat, set()) | _reg_fields)


def filter_fields_for(category: str) -> set:
    """Fail-closed filter fields: allowlisted category -> its field set,
    any other (data-driven) category -> generic fields only."""
    return CATEGORY_FIELDS.get(category) or set(GENERIC_FIELDS)


def all_filter_fields() -> set:
    """Union of every known filter field; tool schemas may propose any of
    these, parse_request still enforces the per-category allowlist."""
    return set(GENERIC_FIELDS) | set(NUMERIC_FIELDS) | set(TEXT_FILTER_FIELDS) | set(BOOLEAN_FILTER_FIELDS)


@dataclass(frozen=True)
class Predicate:
    field: str
    operator: str
    value: str | int | float | bool


def supported_categories() -> list[str]:
    """Category codes the filter allowlist knows (single source of truth)."""
    return sorted(CATEGORY_FIELDS)


def parse_request(state: Mapping[str, object]) -> tuple[str, list[Predicate]]:
    """Categories are data-driven: any nonblank string is accepted, but filter
    fields are fail-closed per category (see filter_fields_for)."""
    category = state.get("category")
    if not isinstance(category, str) or not category.strip():
        raise ValueError("category must be a nonblank string")
    allowed = filter_fields_for(category)
    constraints = state.get("hard_constraints", {})
    if not isinstance(constraints, Mapping):
        raise ValueError("hard_constraints must be an object")
    predicates = []
    bounds: dict[str, dict[str, float]] = {}
    for key, value in constraints.items():
        if not isinstance(key, str):
            raise ValueError("Filter keys must be strings")
        field, operator = key, "="
        for prefix, op in (("min_", ">="), ("max_", "<="), ("equals_", "=")):
            if key.startswith(prefix):
                field, operator = key[len(prefix):], op
                break
        if field not in allowed:
            hint = ("" if category in CATEGORY_FIELDS
                    else " (no filter allowlist for this category; only "
                         + "/".join(sorted(GENERIC_FIELDS)) + " are supported)")
            raise ValueError(f"Unsupported filter for {category}: {key}{hint}")
        if field in NUMERIC_FIELDS:
            if isinstance(value, bool) or not isinstance(value, (int, float)) or not isfinite(value) or value < 0:
                raise ValueError(f"{key} must be a finite nonnegative number")
            if field == "price_vnd" and (not isinstance(value, int) or value <= 0):
                raise ValueError("price_vnd must be a positive integer in VND")
            limits = bounds.setdefault(field, {})
            if operator in (">=", "="):
                limits["min"] = max(limits.get("min", value), value)
            if operator in ("<=", "="):
                limits["max"] = min(limits.get("max", value), value)
        elif operator != "=":
            raise ValueError(f"{field} only supports equality")
        elif field in BOOLEAN_FILTER_FIELDS:
            if not isinstance(value, bool):
                raise ValueError(f"{key} must be boolean")
        elif not isinstance(value, str) or not value.strip():
            raise ValueError(f"{key} must be a nonblank string")
        predicates.append(Predicate(field, operator, value))
    for field, limits in bounds.items():
        if limits.get("min", 0) > limits.get("max", float("inf")):
            raise ValueError(f"Conflicting bounds for {field}")
    return category, predicates


def matches(product: Mapping[str, object], predicates: list[Predicate]) -> bool:
    attributes = product["attributes"]
    for predicate in predicates:
        actual = product.get(predicate.field) if predicate.field in {"price_vnd", "brand"} else attributes.get(predicate.field)
        if actual is None:
            return False
        expected = predicate.value
        if predicate.field in NUMERIC_FIELDS:
            if isinstance(actual, bool) or not isinstance(actual, (int, float)) or not isfinite(actual):
                return False
        elif type(actual) is not type(expected):
            return False
        if predicate.operator == ">=" and actual < expected:
            return False
        if predicate.operator == "<=" and actual > expected:
            return False
        if predicate.operator == "=" and actual != expected:
            return False
    return True
