#!/usr/bin/env python3
"""Run a bounded quality smoke suite against real Gold + OpenRouter data.

This script intentionally does not import the CLI/router, because the CLI's
optional Gemini router would add another provider. It uses one OpenRouter chat
model and the Gold PostgreSQL repository directly.

Required environment:
  GOLD_PG_DSN
  OPENROUTER_API_KEY
  OPENROUTER_MODEL (optional; defaults to anthropic/claude-haiku-5.5)

Example:
  PYTHONPATH=src .venv/bin/python scripts/run_gold_openrouter_quality.py \
    --output /tmp/shopping-quality.jsonl --budget-usd 2
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'src'))

from shopping_workflow.agent import Advisor, Conversation
from shopping_workflow.config import load_env, runtime_limits
from shopping_workflow.gold.factory import build_gold_repository
from shopping_workflow.integrations.provider import build_model
from shopping_workflow.tools import ProductTools


SCENARIOS = [
    {
        'id': 'laptop_budget_only',
        'description': 'Baseline category, budget-only discovery and conservative clarification.',
        'turns': ['Mình cần laptop dưới 25 triệu'],
        'expected_category': 'laptop',
        'expected_hard': {'max_price_vnd': 25_000_000},
    },
    {
        'id': 'laptop_budget_ram',
        'description': 'Two hard constraints must survive discovery and final validation.',
        'turns': ['Laptop dưới 25 triệu, RAM ít nhất 16GB'],
        'expected_category': 'laptop',
        'expected_hard': {'max_price_vnd': 25_000_000, 'min_ram_gb': 16},
    },
    {
        'id': 'laptop_programming_light',
        'description': 'Soft workload and portability signals; inspect whether claims stay bounded by catalog.',
        'turns': ['Mình cần laptop dưới 25 triệu để lập trình, ưu tiên máy nhẹ'],
        'expected_category': 'laptop',
        'expected_hard': {'max_price_vnd': 25_000_000},
        'expected_goals_any': ['lập trình', 'program'],
    },
    {
        'id': 'laptop_multiturn_budget_change',
        'description': 'State preservation: add workload, then lower budget without losing category intent.',
        'turns': [
            'Mình cần laptop khoảng 25 triệu để lập trình, ưu tiên nhẹ',
            'Giảm ngân sách tối đa xuống 18 triệu nhưng giữ các ưu tiên trước',
        ],
        'expected_category': 'laptop',
        'expected_hard_last': {'max_price_vnd': 18_000_000},
    },
    {
        'id': 'laptop_no_match',
        'description': 'Impossible hard constraint should not be relaxed silently.',
        'turns': ['Laptop dưới 1 triệu, RAM ít nhất 64GB'],
        'expected_category': 'laptop',
        'expected_hard': {'max_price_vnd': 1_000_000, 'min_ram_gb': 64},
        'expected_status_any': ['no_match', 'clarification_needed', 'source_unavailable'],
    },
    {
        'id': 'desktop_category',
        'description': 'Category with real Gold offers and a different inherited compute profile.',
        'turns': ['Mình cần máy tính để bàn dưới 30 triệu, RAM ít nhất 16GB'],
        'expected_category': 'desktop_computers',
        'expected_hard': {'max_price_vnd': 30_000_000, 'min_ram_gb': 16},
    },
    {
        'id': 'monitor_category',
        'description': 'Display category; missing resolution/refresh data must be reported, not invented.',
        'turns': ['Mình cần màn hình máy tính dưới 10 triệu, ưu tiên tần số quét cao'],
        'expected_category': 'computer_monitors',
        'expected_hard': {'max_price_vnd': 10_000_000},
    },
    {
        'id': 'gaming_devices_category',
        'description': 'Peripheral-like category with real offers; test category mapping and attributes.',
        'turns': ['Mình cần thiết bị gaming dưới 5 triệu, ưu tiên không dây và nhẹ'],
        'expected_category': 'gaming_devices',
        'expected_hard': {'max_price_vnd': 5_000_000},
    },
    {
        'id': 'ram_data_gap',
        'description': 'Known Gold data gap: RAM has products but currently no usable offers.',
        'turns': ['Mình cần RAM dưới 3 triệu, tối thiểu 16GB'],
        'expected_category': 'ram',
        'expected_hard': {'max_price_vnd': 3_000_000, 'min_ram_gb': 16},
        'expected_status_any': ['no_match', 'clarification_needed', 'source_unavailable'],
        'known_data_gap': 'Gold readiness report showed ram has zero offers; do not call this a workflow failure by itself.',
    },
    {
        'id': 'camera_data_quality',
        'description': 'Camera category with offers but sparse specialist attributes; detect unsupported claims.',
        'turns': ['Mình cần camera dưới 20 triệu, ưu tiên nhẹ'],
        'expected_category': 'cameras',
        'expected_hard': {'max_price_vnd': 20_000_000},
        'known_data_gap': 'Camera attributes are sparse in the current Gold export; inspect unknowns and limitations.',
    },
]


def _contains_any(values, terms):
    text = ' '.join(str(value).casefold() for value in values)
    return any(term.casefold() in text for term in terms)


def _check_response(response, scenario, turn_index):
    checks = []
    metadata = response.get('metadata') or {}
    requirements = response.get('requirements') or {}
    category_ok = requirements.get('category') == scenario.get('expected_category')
    checks.append({'name': 'category', 'ok': category_ok, 'actual': requirements.get('category')})

    expected_hard = scenario.get('expected_hard_last' if turn_index == len(scenario['turns']) - 1 else 'expected_hard')
    if expected_hard:
        actual = requirements.get('hard_constraints') or {}
        hard_ok = all(actual.get(key) == value for key, value in expected_hard.items())
        checks.append({'name': 'hard_constraints', 'ok': hard_ok, 'actual': actual, 'expected': expected_hard})

    if scenario.get('expected_goals_any'):
        values = (requirements.get('goals') or []) + (requirements.get('soft_intents') or [])
        checks.append({'name': 'goal_signal', 'ok': _contains_any(values, scenario['expected_goals_any']), 'actual': values})

    source_ok = metadata.get('source') == 'gold_pg' and metadata.get('is_mock') is False
    checks.append({'name': 'real_gold_source', 'ok': source_ok,
                   'actual': {'source': metadata.get('source'), 'is_mock': metadata.get('is_mock')}})

    selected_ids = {item.get('product_id') for item in response.get('selected_products', [])}
    card_ids = {item.get('product_id') for item in response.get('product_cards', [])}
    table_ids = {item.get('product_id') for item in response.get('product_table', [])}
    ids_ok = selected_ids <= card_ids and selected_ids <= table_ids
    checks.append({'name': 'selected_ids_in_structured_outputs', 'ok': ids_ok,
                   'actual': {'selected': len(selected_ids), 'cards': len(card_ids), 'table': len(table_ids)}})

    max_price = (requirements.get('hard_constraints') or {}).get('max_price_vnd')
    prices = [row.get('price_vnd') for row in response.get('product_table', [])]
    price_ok = max_price is None or all(isinstance(price, int) and price <= max_price for price in prices)
    checks.append({'name': 'returned_prices_respect_budget', 'ok': price_ok, 'actual': prices, 'max_price': max_price})

    allowed_status = scenario.get('expected_status_any')
    if allowed_status:
        checks.append({'name': 'status', 'ok': response.get('status') in allowed_status,
                       'actual': response.get('status'), 'expected_any': allowed_status})

    checks.append({'name': 'no_public_debug_trace', 'ok': not any(
        key in metadata for key in ('tool_trace', 'previous_validation_error', 'debug')),
        'actual_keys': sorted(metadata.keys())})
    return checks


def main():
    parser = argparse.ArgumentParser(description='Quality smoke suite: real Gold + OpenRouter only')
    parser.add_argument('--output', default='quality_gold_openrouter.jsonl')
    parser.add_argument('--budget-usd', type=float, default=None)
    parser.add_argument('--timeout', type=int, default=None)
    parser.add_argument('--scenario', action='append', help='Run only selected scenario ID; repeatable')
    args = parser.parse_args()

    # Read .env the same way the CLI/API do; exported variables still win.
    load_env()
    dsn = os.environ.get('GOLD_PG_DSN')
    if not dsn:
        parser.error('GOLD_PG_DSN is required (set it in .env or export it); '
                     'this script never falls back to fixtures')
    if not os.environ.get('OPENROUTER_API_KEY'):
        parser.error('OPENROUTER_API_KEY is required (set it in .env or export it)')
    model_name = os.environ.get('OPENROUTER_MODEL', 'anthropic/claude-haiku-5.5')
    limits = runtime_limits()
    timeout = args.timeout or limits.timeout_seconds
    budget = args.budget_usd if args.budget_usd is not None else limits.budget_usd
    selected_ids = set(args.scenario or [])
    selected = [s for s in SCENARIOS if not selected_ids or s['id'] in selected_ids]
    if not selected:
        parser.error('No matching scenarios')

    repository = build_gold_repository(dsn)
    model = build_model(provider='openrouter', model=model_name, timeout=timeout, budget_usd=budget)
    advisor = Advisor(model, ProductTools(repository), max_steps=limits.max_steps,
                      max_calls=limits.max_calls, max_history_chars=limits.max_history_chars,
                      max_validation_retries=limits.max_validation_retries)
    output_path = Path(args.output)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    summary = {'scenarios': len(selected), 'turns': 0, 'hard_check_failures': 0, 'errors': 0}
    try:
        with output_path.open('w', encoding='utf-8') as stream:
            for scenario in selected:
                conversation = Conversation()
                for turn_index, query in enumerate(scenario['turns']):
                    started = time.time()
                    record = {'scenario_id': scenario['id'], 'turn_index': turn_index,
                              'query': query, 'known_data_gap': scenario.get('known_data_gap')}
                    try:
                        response = advisor.respond(query, conversation)
                        checks = _check_response(response, scenario, turn_index)
                        record.update({'status': response.get('status'), 'version_hint': conversation.requirements.get('revision'),
                                       'response': response, 'checks': checks,
                                       'elapsed_seconds': round(time.time() - started, 3)})
                        failures = sum(not check['ok'] for check in checks)
                        record['deterministic_check_failures'] = failures
                        summary['hard_check_failures'] += failures
                    except Exception as error:
                        record.update({'error_type': type(error).__name__, 'error': str(error),
                                       'elapsed_seconds': round(time.time() - started, 3)})
                        summary['errors'] += 1
                    stream.write(json.dumps(record, ensure_ascii=False, default=str) + '\n')
                    stream.flush()
                    summary['turns'] += 1
    finally:
        repository.close()
    print(json.dumps({'output': str(output_path), 'model': model_name,
                      'summary': summary, 'note': 'Inspect data_gap scenarios before treating failures as workflow bugs.'}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
