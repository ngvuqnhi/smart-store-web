"""Final response is submitted as a structured tool call, never parsed from prose."""
RESPONSE_SCHEMA = {
    'type': 'object', 'additionalProperties': False,
    'required': ['status', 'answer', 'selected_products'],
    'properties': {
        'status': {'type': 'string', 'enum': ['recommended', 'clarification_needed', 'no_match', 'insufficient_evidence', 'source_unavailable']},
        'answer': {'type': 'string', 'minLength': 1, 'maxLength': 12000},
        'rationale': {'type': 'object', 'additionalProperties': False, 'properties': {
            'matched_facts': {'type': 'array', 'maxItems': 30, 'items': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'field', 'value'], 'properties': {'product_id': {'type': 'string'}, 'field': {'type': 'string'}, 'value': {'type': 'string'}}}},
            'trade_offs': {'type': 'array', 'maxItems': 30, 'items': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'text'], 'properties': {'product_id': {'type': 'string'}, 'text': {'type': 'string', 'minLength': 1}}}},
            'unknowns': {'type': 'array', 'maxItems': 30, 'items': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'field'], 'properties': {'product_id': {'type': 'string'}, 'field': {'type': 'string'}}}},
        }},
        'deliberation': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'matched_facts', 'trade_offs', 'unknowns', 'evidence_ids'], 'properties': {
            'product_id': {'type': 'string'},
            'matched_facts': {'type': 'array', 'maxItems': 30, 'items': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'field', 'value'], 'properties': {'product_id': {'type': 'string'}, 'field': {'type': 'string'}, 'value': {'type': 'string'}}}},
            'trade_offs': {'type': 'array', 'maxItems': 30, 'items': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'text'], 'properties': {'product_id': {'type': 'string'}, 'text': {'type': 'string', 'minLength': 1}}}},
            'unknowns': {'type': 'array', 'maxItems': 30, 'items': {'type': 'object', 'additionalProperties': False, 'required': ['product_id', 'field'], 'properties': {'product_id': {'type': 'string'}, 'field': {'type': 'string'}}}},
            'evidence_ids': {'type': 'array', 'maxItems': 20, 'items': {'type': 'string'}},
            'confidence_notes': {'type': 'array', 'maxItems': 10, 'items': {'type': 'string', 'minLength': 1}},
        }},
        'comparison': {'type': 'object', 'additionalProperties': False, 'required': ['category', 'fields', 'products'], 'properties': {
            'category': {'type': 'string'}, 'fields': {'type': 'array', 'items': {'type': 'string'}, 'maxItems': 20},
            'products': {'type': 'array', 'maxItems': 3, 'items': {'type': 'object', 'additionalProperties': False,
                'required': ['product_id', 'name', 'values', 'unknown_fields'], 'properties': {
                    'product_id': {'type': 'string'}, 'name': {'type': 'string'},
                    'values': {'type': 'object'}, 'unknown_fields': {'type': 'array', 'items': {'type': 'string'}, 'maxItems': 20}}}}
        }},
        'criteria_assessments': {'type': 'array', 'maxItems': 5, 'items': {
            'type': 'object', 'additionalProperties': False,
            'required': ['product_id', 'criteria_assessment'],
            'properties': {
                'product_id': {'type': 'string', 'minLength': 1},
                'criteria_assessment': {'type': 'array', 'maxItems': 30, 'items': {
                    'type': 'object', 'additionalProperties': False,
                    'required': ['criterion', 'status', 'value', 'reason', 'evidence_ids'],
                    'properties': {
                        'criterion': {'type': 'string', 'minLength': 1},
                        'status': {'type': 'string', 'enum': ['satisfied', 'partially_met', 'not_satisfied', 'unknown']},
                        'value': {}, 'reason': {'type': 'string', 'minLength': 1},
                        'evidence_ids': {'type': 'array', 'maxItems': 20, 'items': {'type': 'string'}},
                    },
                }},
            },
        }},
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
