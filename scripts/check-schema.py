"""Check the current draw.io schema against the initial migration (stdlib only)."""
from pathlib import Path
import xml.etree.ElementTree as E
import re, html
base=Path(__file__).resolve().parents[1]
root=E.parse(base/'docs/diagrams/schema-decimal.drawio').getroot()
sql=(base/'src/main/resources/db/migration/V1__init_schema.sql').read_text()
plain=lambda value:' '.join(html.unescape(re.sub('<[^>]+>',' ',value)).split())
sid=lambda value:re.sub(r'^data-[0-9a-f]+-','',value)
tables={}
for name,body in re.findall(r'CREATE TABLE ([\w.]+) \(\n(.*?)\n\);',sql,re.S):
    fields={}
    for line in body.splitlines():
        match=re.match(r'\s+(\w+)\s+(varchar\(\d+\)|numeric\(\d+,\d+\)|uuid|text|jsonb|smallint|integer|boolean|timestamptz)(.*)',line,re.I)
        if match:fields[match[1]]=(match[2].lower(),match[3])
    tables[name]=fields
assert len(tables)==15
pages=[]
for d in root.findall('diagram'):
    cells={sid(c.get('id')):c for c in d.iter('mxCell')};pages.append(cells)
    for name,fields in tables.items():
        if name not in cells:continue
        ref='tham chiếu' in cells[name].get('value','')
        rows={sid(c.get('id')):c for c in cells.values() if sid(c.get('parent',''))==name}
        if not ref:assert len(rows)==len(fields),(name,'column count')
        for col,(typ,tail) in fields.items():
            key=name+'.'+col
            if key not in rows:assert ref;continue
            value=plain(rows[key].get('value',''))
            assert value.endswith(': '+typ) or value.endswith(': '+typ+' (VND)'),(name,col,value,typ)
            flag=value.split(col+' :')[0]
            assert ('NOT NULL' in tail)==('NN' in flag or 'PK' in flag),(name,col,'nullability')
            assert ('REFERENCES' in tail)==('FK' in flag),(name,col,'FK')
assert set(tables)<=set(pages[0])
expected=set()
for name,body in re.findall(r'CREATE TABLE ([\w.]+) \(\n(.*?)\n\);',sql,re.S):
    for col,parent,pk in re.findall(r'^\s+(\w+).*?REFERENCES ([\w.]+) \((\w+)\)',body,re.M):expected.add((parent+'.'+pk,name+'.'+col))
actual={(sid(c.get('source')),sid(c.get('target'))) for c in pages[0].values() if c.get('edge')=='1'}
assert expected==actual and len(expected)==19,(expected^actual)
print('PASS: 15 tables, all column types/nullability, 19 FKs agree with all schema sheets.')
