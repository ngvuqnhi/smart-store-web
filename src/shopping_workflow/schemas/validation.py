"""Validator for the JSON Schema subset used by our tool contracts."""
import math


def validate(value, schema, path='$'):
    kind = schema.get('type')
    # An empty schema ({}) intentionally accepts any JSON value. This is used
    # for criteria_assessment.value, whose type may be numeric, text, boolean,
    # or null depending on the catalog attribute.
    if kind is None:
        return
    valid = {'boolean': lambda: type(value) is bool, 'object': lambda: isinstance(value, dict), 'array': lambda: isinstance(value, list),
             'string': lambda: isinstance(value, str), 'integer': lambda: type(value) is int,
             'number': lambda: type(value) in (int, float) and math.isfinite(value)}
    if kind not in valid or not valid[kind]():
        raise ValueError(f'{path}: expected {kind}')
    if 'enum' in schema and value not in schema['enum']:
        raise ValueError(f'{path}: unsupported value')
    if kind == 'object':
        properties = schema.get('properties', {})
        if set(schema.get('required', [])) - value.keys():
            raise ValueError(f"{path}: missing required fields: {', '.join(sorted(set(schema.get('required', [])) - value.keys()))}")
        if schema.get('additionalProperties') is False and value.keys() - properties.keys():
            raise ValueError(f"{path}: unknown fields: {', '.join(sorted(value.keys() - properties.keys()))}")
        for key, item in value.items():
            if key in properties:
                validate(item, properties[key], f'{path}.{key}')
    elif kind in ('array', 'string'):
        minimum, maximum = ('minItems', 'maxItems') if kind == 'array' else ('minLength', 'maxLength')
        if len(value) < schema.get(minimum, 0) or len(value) > schema.get(maximum, float('inf')):
            raise ValueError(f'{path}: invalid length')
        if kind == 'array':
            for i, item in enumerate(value):
                validate(item, schema['items'], f'{path}[{i}]')
        elif not value.strip():
            raise ValueError(f'{path}: blank text')
    elif value < schema.get('minimum', -float('inf')) or value > schema.get('maximum', float('inf')):
        raise ValueError(f'{path}: outside allowed range')
