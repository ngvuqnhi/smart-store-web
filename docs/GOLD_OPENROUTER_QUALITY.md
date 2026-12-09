# Gold + OpenRouter quality smoke suite

Script:

```text
scripts/run_gold_openrouter_quality.py
```

The suite runs the real Gold PostgreSQL serving store and OpenRouter. It never
falls back to fixtures. It writes one JSON object per turn so quality, data
coverage and workflow checks can be reviewed separately.

## How many queries?

The default suite has **10 scenarios and 11 turns**:

```text
1. laptop + budget only
2. laptop + budget + RAM hard constraint
3. laptop + programming + light preference
4. laptop multi-turn: add intent, then lower budget
5. laptop impossible/no-match constraints
6. desktop_computers
7. computer_monitors
8. gaming_devices
9. ram data-gap scenario
10. cameras sparse-attribute scenario
```

This mix intentionally includes both known-good and known-data-gap categories.
The RAM scenario is not expected to recommend a product while Gold has zero
usable offers. Camera/monitor scenarios test whether the agent says unknown or
limitation instead of inventing missing attributes.

## Run

Install the required extras in the project virtualenv:

```bash
.venv/bin/python -m pip install -e '.[gold]'
```

Set only local environment variables; do not paste secrets into output/chat:

```bash
export GOLD_PG_DSN='postgresql://.../<gold-database>?sslmode=require'
export OPENROUTER_API_KEY='...'
export OPENROUTER_MODEL='anthropic/claude-haiku-5.5'
```

Run with an explicit quality budget:

```bash
PYTHONPATH=src .venv/bin/python scripts/run_gold_openrouter_quality.py \
  --output /tmp/quality_gold_openrouter.jsonl \
  --budget-usd 2
```

Run one scenario while debugging:

```bash
PYTHONPATH=src .venv/bin/python scripts/run_gold_openrouter_quality.py \
  --scenario laptop_programming_light \
  --output /tmp/quality-one.jsonl \
  --budget-usd 0.50
```

The terminal prints only a summary. The JSONL contains full response records.
It may include product data, but never prints the DSN/API key.

## What to send back

Send the summary printed by the script and the JSONL file, or paste the records
for scenarios with failures. Redact session tokens/credentials if any appear.
Keep `known_data_gap`, `checks`, `requirements`, `status`, `answer`,
`product_table`, `fit_results`, `comparison`, and `metadata` because those are
needed to distinguish workflow errors from Gold coverage problems.

## How to interpret checks

`real_gold_source` must pass:

```text
metadata.source == gold_pg
metadata.is_mock == false
```

`hard_constraints` and `returned_prices_respect_budget` are workflow/data
boundary checks. A failure here is high priority.

`selected_ids_in_structured_outputs` checks that selected products have cards
and table rows. A failure is a response/presentation contract issue.

A failure in a category with `known_data_gap` must first be compared with the
Gold product/offer/attribute counts. Missing offers or attributes are not proof
of an agent bug.

This script does not treat free-text answer quality as a binary pass/fail. The
answer should be reviewed for unsupported claims, missing-data honesty,
trade-offs, and whether the clarification question is useful.
