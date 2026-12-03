# AI review package — stratified spec_sheet sample + warranty candidates

Batch: `rag-full-current-products-20261127` (all records remain `retrieval_status=quarantined`; license approval pending).

## Contents

| File | Content |
|---|---|
| `spec_sheet_stratified_sample.jsonl` | 500 spec_sheet records, stratified by (source_name, category_code) out of 5660 |
| `warranty_claim_dominant_candidates.jsonl` | 73 warranty records with clean claim evidence (classifier group `claim_dominant`) |
| `sample_manifest.json` | exact allocation rules, per-stratum counts, sample hash |

## Sampling rule (deterministic, reproducible)

- 500 flat slots allocated proportionally across strata; floor=2 for strata with enough docs; even spacing by product_key within each stratum; ties break on key order.

## Review asks

1. Spec sample: model/variant consistency, unit/negation preservation, field boundary quality, cross-product contamination.
2. Warranty candidates: confirm the 73 claim_dominant records are genuine product warranty claims; the remaining 4014 warranty records are promotion/policy/noise and must stay out of retrieval.

## Strata table

| host | category | stratum size | sampled |
|---|---|---:|---:|
| cellphones.com.vn | accessories | 6 | 2 |
| cellphones.com.vn | desktop_computers | 17 | 2 |
| cellphones.com.vn | laptop | 602 | 53 |
| cellphones.com.vn | mobile_devices | 40 | 3 |
| hoanghamobile.com | audio_devices | 3 | 2 |
| hoanghamobile.com | computer_components | 7 | 2 |
| hoanghamobile.com | computer_monitors | 137 | 12 |
| hoanghamobile.com | mobile_devices | 12 | 2 |
| thuancomputer.com | computer_cases | 170 | 15 |
| thuancomputer.com | computer_monitors | 13 | 2 |
| thuancomputer.com | cpu_coolers | 107 | 9 |
| thuancomputer.com | cpus | 87 | 7 |
| thuancomputer.com | gaming_devices | 114 | 10 |
| thuancomputer.com | graphics_cards | 66 | 5 |
| thuancomputer.com | motherboards | 101 | 8 |
| thuancomputer.com | power_supplies | 19 | 2 |
| thuancomputer.com | ram | 85 | 7 |
| thuancomputer.com | storage_devices | 47 | 4 |
| www.phucanh.vn | accessories | 157 | 13 |
| www.phucanh.vn | apple | 6 | 2 |
| www.phucanh.vn | cameras | 212 | 18 |
| www.phucanh.vn | computer_components | 755 | 70 |
| www.phucanh.vn | computer_monitors | 565 | 49 |
| www.phucanh.vn | desktop_computers | 175 | 15 |
| www.phucanh.vn | gaming_devices | 713 | 62 |
| www.phucanh.vn | laptop | 530 | 46 |
| www.phucanh.vn | mobile_devices_and_tablets | 135 | 11 |
| www.phucanh.vn | office_equipment | 540 | 47 |
| www.phucanh.vn | projectors | 128 | 11 |
| www.phucanh.vn | storage_devices | 111 | 9 |
