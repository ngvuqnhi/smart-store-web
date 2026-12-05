"""Gemini REST adapter. Preserve raw model parts, including thought signatures.

Schemas sent to the API are a reduced subset (long enums dropped); the
local validator enforces the full contract fail-closed.
"""
import json
import os
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import Request, urlopen


class ModelUnavailable(RuntimeError):
    """Transport-level failure carrying a safe, key-free diagnostic detail."""


_MAX_GEMINI_ENUM = 10
_MAX_GEMINI_PROPERTIES = 48
_MAX_GEMINI_ITEMS = 50


def _gemini_schema(schema):
    # Gemini's OpenAPI-style function schema supports a subset of JSON Schema.
    # Runtime validation enforces the full local contract, including limits.
    # Long enums (e.g. 200+ filter keys from the data-driven registry) make
    # Gemini's constraint decoder reject the request ("too many states for
    # serving"), so wide enums are downgraded to plain strings; local
    # validate() still enforces the full enum fail-closed.
    allowed = {'type', 'properties', 'items', 'required', 'enum', 'description'}
    output = {}
    for key, value in schema.items():
        if key not in allowed:
            continue
        if key == 'properties':
            # Keep the API schema bounded. Runtime validation remains the
            # source of truth. When trimming, ALWAYS keep the range-prefixed
            # keys (max_/min_) alongside the bare field: dropping them would
            # force the model to express ranges as equality and silently
            # break discovery (e.g. price_vnd=25000000 instead of max_).
            items = list(value.items())
            if len(items) > _MAX_GEMINI_PROPERTIES:
                import re
                _pref = re.compile(r'^(max_|min_)?(price_vnd|brand|ram_gb|storage_gb|'
                                   r'weight_kg|display_size_inch|battery_wh|cpu_model|'
                                   r'gpu_model|refresh_hz|mesh_support)$')
                local = dict(items)
                preferred_bases = ('price_vnd', 'brand', 'ram_gb', 'storage_gb',
                                   'weight_kg', 'display_size_inch', 'battery_wh',
                                   'cpu_model', 'gpu_model', 'refresh_hz', 'mesh_support')
                picked_names = []
                for base in preferred_bases:
                    for candidate in (base, 'min_' + base, 'max_' + base, 'equals_' + base):
                        if candidate in local:
                            picked_names.append(candidate)
                # Fill only whole constraint families, never a bare field whose
                # min/max siblings are omitted.
                for name, _ in items:
                    base = name
                    for prefix in ('max_', 'min_', 'equals_'):
                        if base.startswith(prefix):
                            base = base[len(prefix):]
                            break
                    family = [n for n, _ in items if n == base or n.startswith(('min_', 'max_', 'equals_')) and n[len(n.split('_', 1)[0]) + 1:] == base]
                    if all(n in picked_names for n in family):
                        continue
                    if len(picked_names) + len(family) <= _MAX_GEMINI_PROPERTIES:
                        picked_names.extend(n for n in family if n not in picked_names)
                items = [(n, local[n]) for n in picked_names[:_MAX_GEMINI_PROPERTIES]]
            value = {name: _gemini_schema(child) for name, child in items}
        elif key == 'items':
            value = _gemini_schema(value)
        elif key == 'enum' and isinstance(value, list) and len(value) > _MAX_GEMINI_ENUM:
            continue
        elif key in ('maxItems', 'maxLength') and isinstance(value, int) and value > _MAX_GEMINI_ITEMS:
            value = _MAX_GEMINI_ITEMS
        output[key] = value
    return output


class GeminiModel:
    def __init__(self, api_key=None, model=None, timeout=30):
        self.api_key = api_key or os.environ.get('GEMINI_API_KEY')
        self.model = model or os.environ.get('GEMINI_MODEL')
        if not self.api_key or not self.model:
            raise ValueError('Set GEMINI_API_KEY and GEMINI_MODEL in the environment')
        if not 1 <= timeout <= 120:
            raise ValueError('timeout must be between 1 and 120 seconds')
        self.timeout = timeout

    def classify(self, query, history=None):
        """Semantic classification without tools; context is intentionally bounded."""
        recent = (history or [])[-6:]
        context = json.dumps(recent, ensure_ascii=False)[:12000]
        prompt = ("Phân loại theo ý nghĩa và ngữ cảnh, không dựa vào từ khóa. Trả JSON duy nhất. "
                  "primary_task phải là small_talk, capability hoặc product. Nếu có yêu cầu "
                  "sản phẩm thì chọn product; câu hỏi về trợ lý nhưng không có yêu cầu sản phẩm "
                  "chọn capability; lời xã giao thuần túy chọn small_talk. secondary_intents là "
                  "mảng rỗng hoặc các nhãn greeting, capability_question, product_request, "
                  "confirmation, answer_to_question, delegation. speech_act là một nhãn mô tả "
                  "hành động ngôn ngữ. action là respond_fixed, continue_advisor, ask_clarification "
                  "hoặc use_safe_defaults. Không thêm trường khác.\nLịch sử gần đây:\n" + context)
        payload = {'contents': [{'role': 'user', 'parts': [{'text': query}]}],
                   'systemInstruction': {'parts': [{'text': prompt}]},
                   'generationConfig': {'temperature': 0, 'responseMimeType': 'application/json'}}
        request = Request('https://generativelanguage.googleapis.com/v1beta/models/' + quote(self.model, safe='') + ':generateContent', data=json.dumps(payload).encode(), headers={'Content-Type': 'application/json', 'x-goog-api-key': self.api_key})
        try:
            with urlopen(request, timeout=self.timeout) as response:
                result = json.load(response)
            value = json.loads(result['candidates'][0]['content']['parts'][0]['text'])
            if not isinstance(value, dict): raise ValueError
            return value
        except HTTPError as error:
            raise ModelUnavailable(f'HTTP {error.code}') from None
        except (URLError, TimeoutError, OSError):
            raise ModelUnavailable('Gemini router network error') from None
        except (KeyError, IndexError, ValueError, TypeError, json.JSONDecodeError):
            raise ModelUnavailable('Gemini router response was invalid') from None

    def generate(self, messages, declarations, system_prompt):
        declarations = [dict(d, parameters=_gemini_schema(d['parameters'])) for d in declarations]
        payload = dict(contents=messages, systemInstruction={'parts': [{'text': system_prompt}]},
                       tools=[{'functionDeclarations': declarations}],
                       toolConfig={'functionCallingConfig': {'mode': 'ANY'}},
                       generationConfig={'temperature': 0})
        request = Request(
            'https://generativelanguage.googleapis.com/v1beta/models/' + quote(self.model, safe='') + ':generateContent',
            data=json.dumps(payload, allow_nan=False).encode(),
            headers={'Content-Type': 'application/json', 'x-goog-api-key': self.api_key})
        try:
            with urlopen(request, timeout=self.timeout) as response:
                result = json.load(response)
            return result['candidates'][0]['content']
        except HTTPError as error:
            # Safe diagnostics: Google's error body never contains the key
            # (it travels in a header), so a short snippet is useful.
            try:
                snippet = error.read(300).decode('utf-8', 'replace')
            except Exception:
                snippet = '<no body>'
            raise ModelUnavailable(f'HTTP {error.code}: {snippet}') from None
        except (URLError, TimeoutError, OSError) as error:
            raise ModelUnavailable(f'Network error: {error}') from None
        except (KeyError, IndexError, ValueError):
            raise ModelUnavailable('Gemini response had no usable candidate') from None
