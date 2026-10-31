"""Gemini REST adapter. Preserve raw model parts, including thought signatures."""
import json
import os
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import Request, urlopen


class ModelUnavailable(RuntimeError):
    pass


def _gemini_schema(schema):
    # Gemini's OpenAPI-style function schema supports a subset of JSON Schema.
    # Runtime validation enforces the full local contract, including limits.
    allowed = {'type', 'properties', 'items', 'required', 'enum', 'description'}
    output = {}
    for key, value in schema.items():
        if key not in allowed:
            continue
        if key == 'properties':
            value = {name: _gemini_schema(child) for name, child in value.items()}
        elif key == 'items':
            value = _gemini_schema(value)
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
        except (HTTPError, URLError, TimeoutError, KeyError, IndexError, ValueError, OSError):
            # Never expose response bodies, request headers or credentials.
            raise ModelUnavailable('Gemini request failed or returned no usable candidate') from None
