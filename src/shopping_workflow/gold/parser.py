"""Fail-closed EAV spec parser for the Gold sample.

Turns raw `fact_product_specification` rows (per source + spec_name) into
typed attributes. Fail-closed by design (OPEN-8 / DE A1):

* only a spec_name that the registry maps for that source produces a value;
* a numeric attribute is emitted ONLY when there is exactly one clear,
  parseable value with a determinate unit (multiple different values ->
  ambiguous -> dropped, not averaged);
* sentinels and values that cannot be parsed are recorded as
  *missing/unparseable*, never invented.

`value_type` in Gold is not trusted (number rows contain "True"/"False").

Used by both the demo path (JSON sample) and the production sync job, so the
parsing rules live here once and are unit-testable.
"""
from __future__ import annotations
import json
import re
import unicodedata
from pathlib import Path

# Statuses stored on catalog_attribute.value_status.
OK = 'ok'
AMBIGUOUS = 'ambiguous'
MISSING = 'missing'
UNPARSEABLE = 'unparseable'

_NUM = r'(\d+(?:[.,]\d+)?)'
_HTML = re.compile(r'<[^>]+>')
_WS = re.compile(r'\s+')


def _clean_text(value):
    """Strip HTML tags/inline markup and collapse whitespace (keep the value honest)."""
    if value is None:
        return None
    s = str(value)
    s = _HTML.sub(' ', s)
    s = _WS.sub(' ', s).strip()
    return s or None


def _vn_decimal(token: str) -> float:
    """Parse a number that may use a Vietnamese comma as the decimal separator.

    '1,7' -> 1.7 ; '0.899' -> 0.899 ; '16' -> 16.0. A comma followed by more
    than two digits is treated as thousands ('1,234' -> 1234.0).
    """
    token = token.strip()
    if ',' in token and '.' not in token:
        head, _, tail = token.partition(',')
        if len(tail) <= 2:
            token = head + '.' + tail
        else:
            token = head + tail
    try:
        return float(token)
    except ValueError:
        return None


def _first_number(text: str) -> float | None:
    m = re.search(_NUM, text or '')
    return _vn_decimal(m.group(1)) if m else None


class GoldSpecParser:
    """Parse per-source EAV spec rows into typed attributes (fail-closed)."""

    def __init__(self, registry_path: str | Path | None = None):
        path = Path(registry_path) if registry_path else Path(__file__).parent / 'registry.json'
        reg = json.loads(path.read_text(encoding='utf-8'))
        self.registry_version: str = reg.get('registry_version', 'unknown')
        self.sentinels: dict[str, list[str]] = {
            src: [s.casefold() for s in vals]
            for src, vals in reg.get('sentinels', {}).items()
        }
        self.mappings: dict[str, dict[str, dict]] = reg.get('mappings', {})
        self.numeric: set[str] = set(reg.get('numeric_attributes', []))

    # -- public API ---------------------------------------------------------
    def parse_product(self, source: str, spec_rows: list[dict],
                      category: str | None = None) -> dict:
        """Return {'attributes': {..}, 'records': [..]} for one product.

        `attributes` holds only OK values (int for whole numbers, float for
        fractional, str for text). `records` holds one entry per attribute the
        registry produced, including missing/ambiguous, for the PG table.

        Category scoping: a mapping entry may declare `categories: [...]`;
        it only applies when the product's `category` is listed. Entries
        without the key apply to every category (v1 legacy behavior).
        Scoping exists because one (source, spec_name) can mean different
        attributes per category (e.g. phucanh 'Độ phân giải' = monitor
        resolution vs printer DPI vs GPU max resolution).
        """
        mapped = []
        for row in spec_rows:
            entry = self.mappings.get(source, {}).get(row.get('spec_name'))
            if not entry:
                continue  # unmapped name -> no signal (fail-closed)
            # by_category: same (source, spec_name) means different attributes
            # per category, kept under one registry key. Sub-entry wins when
            # the category is listed; otherwise fall through to the base entry.
            by_cat = entry.get('by_category')
            if by_cat is not None:
                # a purely per-category entry has no base rule: it applies
                # ONLY to the listed categories; no fall-through (the base
                # dict carries no rule and must not be parsed).
                sub = by_cat.get(category) if category else None
                if sub is None:
                    continue
                entry = sub
            else:
                scopes = entry.get('categories')
                if scopes is not None and (category is None or category not in scopes):
                    continue  # entry not intended for this category
            parsed = self._parse_value(entry, row)
            mapped.append({
                'attribute': entry['attribute'],
                'rule': entry['rule'],
                'value': parsed,
                'raw': row.get('normalized_value'),
                'spec_name': row.get('spec_name'),
                'source': source,
            })

        attributes: dict = {}
        records: list[dict] = []
        grouped: dict[str, list[dict]] = {}
        for m in mapped:
            grouped.setdefault(m['attribute'], []).append(m)

        for attr, rows in grouped.items():
            values = [m['value'] for m in rows if m['value'] is not None]
            distinct = {str(v) for v in values}
            is_num = attr in self.numeric or any(isinstance(m['value'], (int, float)) for m in rows if m['value'] is not None)
            if len(distinct) == 0:
                status = MISSING
            elif len(distinct) == 1:
                status = OK
            else:
                status = AMBIGUOUS  # conflicting values: never average
            if status == OK:
                chosen = _coerce(values[0])
                attributes[attr] = chosen
                rec_value = chosen
            else:
                rec_value = None
            records.append({
                'attribute': attr,
                'value': rec_value,
                'value_status': status,
                'raw_value': '; '.join(str(m['raw']) for m in rows if m['raw'] is not None) or None,
                'spec_names': sorted({str(m['spec_name']) for m in rows}),
                'source': rows[0]['source'],
                'is_numeric': is_num,
            })
        return {'attributes': attributes, 'records': records}

    # -- internals ----------------------------------------------------------
    def _parse_value(self, entry: dict, row: dict) -> object | None:
        raw_norm = row.get('normalized_value')
        raw_text = _clean_text(raw_norm)
        if raw_text is None:
            return None
        lowered = raw_text.casefold()
        if lowered in self.sentinels.get(row.get('source', ''), ()):
            return None  # sentinel -> treat as no data
        rule = entry['rule']
        if rule == 'text':
            return raw_text
        if rule in ('first_gb', 'first_gb_tb', 'first_num', 'first_ghz', 'first_wh',
                    'first_inch', 'first_hour', 'first_hz', 'first_ms', 'first_nits',
                    'first_dpi', 'first_w', 'first_mbs', 'first_pages'):
            return self._num_rule(rule, raw_text)
        if rule == 'weight_kg':
            return self._weight_kg(raw_text)
        if rule == 'cores':
            m = re.search(r'(\d+)\s*(?:cores?|lõi|phan hanh)', raw_text, re.I)
            return _coerce(int(m.group(1))) if m else None
        if rule == 'threads':
            m = re.search(r'(\d+)\s*threads?', raw_text, re.I)
            return _coerce(int(m.group(1))) if m else None
        if rule == 'hours':
            m = re.search(r'(\d+)\s*(?:giờ|gio|hour|h)\b', raw_text, re.I)
            return _coerce(int(m.group(1))) if m else None
        # unknown rule -> do not invent a value
        return None

    def _num_rule(self, rule: str, text: str) -> float | None:
        t = text
        if rule == 'first_gb':
            m = re.search(r'(\d+)\s*(?:GB|Gb|gb)', t)
            return _coerce(int(m.group(1))) if m else None
        if rule == 'first_gb_tb':
            m = re.search(r'(\d+(?:\.\d+)?)\s*(TB|Tb|tb|GB|Gb|gb)', t)
            if not m:
                return None
            v = float(m.group(1))
            if m.group(2).lower().startswith('t'):
                v *= 1024.0  # binary TB, DE-confirmed v20112026 (20/11/2026)
            return _coerce(v)
        if rule == 'first_num':
            return _coerce(_first_number(t))
        if rule == 'first_ghz':
            m = re.search(_NUM + r'\s*GHz', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_wh':
            m = re.search(_NUM + r'\s*WHrs?', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_inch':
            m = re.search(_NUM + r'\s*(?:inch|inches?|in\b)', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_hour':
            m = re.search(r'(\d+)\s*(?:giờ|gio|hour)\b', t, re.I)
            return _coerce(int(m.group(1))) if m else None
        if rule == 'first_hz':
            # '120Hz' / '100HZ' / '240Hz'. Range values ('48 – 240Hz',
            # '50-75Hz', '60Hz-20KHz') are left unparseable on purpose:
            # picking the min or the max would invent a false spec.
            if re.search(r'\d\s*(?:–|—|~|đến|to|-)\s*\d', t, re.I):
                return None
            m = re.search(_NUM + r'\s*Hz\b', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_ms':
            # '1ms', '0,5ms' (VN comma decimal), '1ms (MPRT)'
            m = re.search(_NUM + r'\s*ms\b', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_nits':
            # '250cd/m2' (no space), '300 nits', '250 nit'
            m = re.search(_NUM + r'\s*(?:cd/m2|nits?)\b', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_dpi':
            # '4000 DPI', '203 Dpi', '600 x 600 dpi' -> first figure
            m = re.search(_NUM + r'\s*DPI\b', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_w':
            # '65W'/'500W' power; '\b' stops before 'Wh' so battery is untouched
            m = re.search(_NUM + r'\s*W\b', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_mbs':
            # '560MB/s', '6300MB/s'
            m = re.search(_NUM + r'\s*MB/s\b', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        if rule == 'first_pages':
            # 'Tốc độ in 34 trang/phút' -> 34; '250 mm/giây' has no 'trang'
            # so it stays None (mm/s and pages/min must not be conflated)
            m = re.search(_NUM + r'\s*trang', t, re.I)
            return _coerce(_vn_decimal(m.group(1))) if m else None
        return None

    def _weight_kg(self, text: str) -> float | None:
        t = text
        m = re.search(r'\(\s*' + _NUM + r'\s*kg\b', t, re.I)  # "(1.54 kg)" preferred
        if m:
            return _coerce(_vn_decimal(m.group(1)))
        m = re.search(_NUM + r'\s*(?:kg|kgs)\b', t, re.I)
        if m:
            return _coerce(_vn_decimal(m.group(1)))
        m = re.search(r'(\d+(?:[.,]\d+)?)\s*(?:±\s*\d+(?:[.,]\d+)?\s*)?(?:grams?|g)\b', t, re.I)
        if m:  # grams: '60 gram', '55±3g' -> kg
            return _coerce(_vn_decimal(m.group(1)) / 1000.0)
        return None


def _coerce(value):
    """Whole numbers -> int (cleaner for DB/JSON), else float."""
    if isinstance(value, float) and value.is_integer():
        return int(value)
    return value
