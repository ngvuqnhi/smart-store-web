"""Explicit JSON/JSONL -> SQLite RAG sidecar ingest; no network access."""
import argparse, json, os
from shopping_workflow.evidence.ingest import read_documents
from shopping_workflow.evidence.sidecar import SQLiteDocumentRepository
from shopping_workflow.gold.factory import build_gold_repository

def main():
    p=argparse.ArgumentParser(); p.add_argument('--input',required=True); p.add_argument('--db',required=True); p.add_argument('--gold-dsn',default=os.getenv('GOLD_PG_DSN')); p.add_argument('--product-id',action='append',required=True); a=p.parse_args()
    if not a.gold_dsn: p.error('--gold-dsn or GOLD_PG_DSN required')
    catalog=build_gold_repository(a.gold_dsn); repo=SQLiteDocumentRepository(catalog,a.db)
    try: print(json.dumps(repo.ingest(read_documents(a.input),catalog_product_ids=a.product_id),ensure_ascii=False))
    finally: repo.close()
if __name__=='__main__': main()
