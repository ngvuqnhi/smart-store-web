"""Strict allowlisted filter parsing; both SQL and mock use the same predicates."""

from dataclasses import dataclass
from math import isfinite
from typing import Mapping


# Canonical attribute names and units; extend explicitly when adding categories.
NUMERIC_FIELDS = {
    "price_vnd", "ram_gb", "max_ram_gb", "storage_gb", "weight_kg", "battery_wh",
    "display_size_inch", "wifi_generation", "speed_mbps", "lan_ports", "coverage_m2",
    # draft v2 category attributes (active only when the sync job parsed with a
    # registry that produced them; filtering on absent attributes is fail-closed)
    "refresh_hz", "response_ms", "brightness_nits", "print_pages_min", "noise_db",
    "printer_dpi", "mouse_dpi", "polling_rate_hz", "ssd_read_mbs", "ssd_write_mbs",
    "cpu_turbo_ghz", "cpu_cache_mb", "process_node_nm",
    "power_requirement_w", "cpu_tdp_w",
}
# Text-valued filter fields (equality only; ranges are rejected by parse_request).
TEXT_FILTER_FIELDS = {
    "display_panel", "display_resolution", "display_use_case",
    "printer_type", "paper_size", "functions", "duplex", "has_adf", "ink_cartridge",
    "connection_type", "connectivity_detail", "has_led", "battery_type", "material",
    "ram_type", "ram_slots", "storage_type", "storage_interface", "cpu_family",
    "cpu_model", "cpu_socket", "gpu_model", "os", "case_form_factor", "directx",
    "wifi_generation", "bluetooth_version", "webcam",
}
# Filter fields known to work for ANY category: price comes from offers and
# brand from dim_product in every Gold export, so they never need a registry.
GENERIC_FIELDS = {"price_vnd", "brand"}
# Per-category attribute allowlists (registry-backed); a category with no
# entry still accepts GENERIC_FIELDS and nothing else (fail-closed).
# Multi-category sets follow draft registry v2 (docs/SPEC_REGISTRY_DRAFT_V2.md);
# the sync job only produces these attributes when run with the DE-approved
# registry version, so filtering stays fail-closed until approval.
CATEGORY_FIELDS = {
    "laptop": {"price_vnd", "ram_gb", "storage_gb", "weight_kg", "battery_wh", "display_size_inch", "brand"},
    "wifi": {"price_vnd", "wifi_generation", "speed_mbps", "lan_ports", "coverage_m2", "mesh_support", "brand"},
    "computer_monitors": {"price_vnd", "brand", "display_size_inch", "refresh_hz", "response_ms",
                          "brightness_nits", "display_panel", "display_resolution", "display_use_case"},
    "office_equipment": {"price_vnd", "brand", "printer_type", "paper_size", "functions", "duplex",
                         "print_pages_min", "noise_db", "has_adf"},
    "gaming_devices": {"price_vnd", "brand", "connection_type", "connectivity_detail", "has_led",
                       "mouse_dpi", "battery_type", "weight_kg", "material", "polling_rate_hz"},
    "computer_components": {"price_vnd", "brand", "ram_type", "ram_gb", "ram_bus_mhz", "storage_gb",
                            "storage_interface", "ssd_read_mbs", "ssd_write_mbs", "cpu_cores",
                            "cpu_threads", "cpu_base_ghz", "cpu_turbo_ghz", "gpu_model", "cpu_socket",
                            "case_form_factor", "cpu_tdp_w", "process_node_nm"},
    "desktop_computers": {"price_vnd", "brand", "ram_gb", "max_ram_gb", "ram_type", "storage_gb",
                          "storage_type", "cpu_model", "cpu_family", "cpu_base_ghz", "cpu_turbo_ghz",
                          "cpu_cores", "cpu_threads", "gpu_model", "os", "display_size_inch", "weight_kg"},
}


def filter_fields_for(category: str) -> set:
    """Fail-closed filter fields: allowlisted category -> its field set,
    any other (data-driven) category -> generic fields only."""
    return CATEGORY_FIELDS.get(category) or set(GENERIC_FIELDS)


def all_filter_fields() -> set:
    """Union of every known filter field; tool schemas may propose any of
    these, parse_request still enforces the per-category allowlist."""
    return set(GENERIC_FIELDS) | set(NUMERIC_FIELDS) | set(TEXT_FILTER_FIELDS) | {
        f for fields in CATEGORY_FIELDS.values() for f in fields}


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
        elif field == "mesh_support":
            if not isinstance(value, bool):
                raise ValueError("mesh_support must be boolean")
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
