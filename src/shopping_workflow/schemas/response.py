"""Final response is submitted as a structured tool call, never parsed from prose."""
RESPONSE_SCHEMA = {
    'type': 'object', 'additionalProperties': False,
    'required': ['status', 'answer', 'selected_products'],
    'properties': {
        'status': {'type': 'string', 'enum': ['recommended', 'clarification_needed', 'no_match', 'insufficient_evidence', 'source_unavailable']},
        'answer': {'type': 'string', 'minLength': 1, 'maxLength': 12000},
        'selected_products': {'type': 'array', 'maxItems': 5, 'items': {
            'type': 'object', 'additionalProperties': False,
            'required': ['product_id', 'reason', 'evidence_ids', 'limitations'],
            'properties': {
                'product_id': {'type': 'string'},
                'reason': {'type': 'string', 'minLength': 1},
                'evidence_ids': {'type': 'array', 'items': {'type': 'string'}, 'maxItems': 20},
                'limitations': {'type': 'array', 'items': {'type': 'string'}, 'maxItems': 20},
            },
        }},
    },
}
FINISH_TOOL = dict(name='finish_response', description='Submit the final user-facing response. Call alone, after gathering enough data or when clarification is needed.', parameters=RESPONSE_SCHEMA)
