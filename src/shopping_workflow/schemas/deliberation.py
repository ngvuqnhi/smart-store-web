"""Internal structured deliberation contract for catalog-grounded reasoning."""

DELIBERATION_SCHEMA = {
    'type': 'object', 'additionalProperties': False,
    'required': ['product_id', 'matched_facts', 'trade_offs', 'unknowns', 'evidence_ids'],
    'properties': {
        'product_id': {'type': 'string', 'minLength': 1},
        'matched_facts': {'type': 'array', 'maxItems': 30, 'items': {
            'type': 'object', 'additionalProperties': False,
            'required': ['product_id', 'field', 'value'],
            'properties': {
                'product_id': {'type': 'string', 'minLength': 1},
                'field': {'type': 'string', 'minLength': 1},
                'value': {'type': 'string', 'minLength': 1},
            },
        }},
        'trade_offs': {'type': 'array', 'maxItems': 30, 'items': {
            'type': 'object', 'additionalProperties': False,
            'required': ['product_id', 'text'],
            'properties': {
                'product_id': {'type': 'string', 'minLength': 1},
                'text': {'type': 'string', 'minLength': 1},
            },
        }},
        'unknowns': {'type': 'array', 'maxItems': 30, 'items': {
            'type': 'object', 'additionalProperties': False,
            'required': ['product_id', 'field'],
            'properties': {
                'product_id': {'type': 'string', 'minLength': 1},
                'field': {'type': 'string', 'minLength': 1},
            },
        }},
        'evidence_ids': {'type': 'array', 'maxItems': 20,
                         'items': {'type': 'string', 'minLength': 1}},
        'confidence_notes': {'type': 'array', 'maxItems': 10,
                             'items': {'type': 'string', 'minLength': 1}},
    },
}
