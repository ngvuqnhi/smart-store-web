"""Đối chiếu sơ đồ schema draw.io với SQL (chỉ dùng thư viện chuẩn).

- Bảng app.* (web ghi): đủ cột, kiểu, NN/NULL và FK đúng như db/migration/V1__init_schema.sql.
- Bảng public.* (catalog do pipeline ghi, sơ đồ chỉ vẽ các cột web dùng): mỗi cột có trong bản sao public của dev/test
  (db/dev/V5__public_catalog_mirror.sql) với cùng kiểu gốc và cùng NN/NULL.
- Bảng xuất hiện ở nhiều sheet phải giống sheet tổng quan; sheet tổng quan có đúng 15 khóa ngoại: 8 FK của app trong V1
  và 7 FK của catalog trên database dùng chung (liệt kê dưới đây). Nét đứt là mã logic app → catalog, không tính là FK.
"""
from pathlib import Path
import html
import re
import xml.etree.ElementTree as E

base = Path(__file__).resolve().parents[1]
root = E.parse(base / 'docs/diagrams/schema-decimal.drawio').getroot()
v1 = (base / 'src/main/resources/db/migration/V1__init_schema.sql').read_text()
mirror = (base / 'src/main/resources/db/dev/V5__public_catalog_mirror.sql').read_text()
TYPES = r'(varchar\(\d+\)|numeric(?:\(\d+,\d+\))?|character\(\d+\)|uuid|text|jsonb|smallint|integer|bigint|boolean|timestamptz)'
# FK của catalog trên database dùng chung (pipeline quản lý; bản sao dev không khai báo FK).
PUBLIC_FKS = {
    ('public.categories.category_key', 'public.categories.parent_category_key'),
    ('public.categories.category_key', 'public.products.category_key'),
    ('public.product_groups.product_group_key', 'public.products.product_group_key'),
    ('public.products.product_key', 'public.product_specifications.product_key'),
    ('public.products.product_key', 'public.product_listings.product_key'),
    ('public.retailers.retailer_key', 'public.product_listings.retailer_key'),
    ('public.product_listings.listing_key', 'public.product_listing_snapshots.listing_key'),
}


def plain(value):
    return ' '.join(html.unescape(re.sub('<[^>]+>', ' ', value or '')).split())


def sid(value):
    return re.sub(r'^data-[0-9a-f]+-', '', value or '')


def columns(sql, schema):
    tables = {}
    for name, body in re.findall(r'CREATE TABLE (' + schema + r'\.\w+) \(\n(.*?)\n\);', sql, re.S):
        pk = re.search(r'PRIMARY KEY \(([^)]*)\)', body)
        pk = {c.strip() for c in pk.group(1).split(',')} if pk else set()
        fields = {}
        for line in body.splitlines():
            m = re.match(r'\s+(\w+)\s+' + TYPES + r'(.*)', line, re.I)
            if m and m[1].upper() not in ('PRIMARY', 'UNIQUE', 'CHECK'):
                tail = m[3]
                fields[m[1]] = (m[2].lower(), 'NOT NULL' in tail or 'PRIMARY KEY' in tail or m[1] in pk, 'REFERENCES' in tail)
        tables[name] = fields
    return tables


def base_type(typ):
    return re.sub(r'\(.*\)', '', typ)


app = columns(v1, 'app')
public = columns(mirror, 'public')
# Web không đọc bảng nhóm model, chỉ dùng khóa product_group_key, nên bản sao dev không dựng bảng này (kiểu theo catalog thật).
public.setdefault('public.product_groups', {'product_group_key': ('bigint', True, False)})
assert len(app) == 9, f'V1 phải có 9 bảng app, thấy {len(app)}'
app_fks = set()
for name, body in re.findall(r'CREATE TABLE (app\.\w+) \(\n(.*?)\n\);', v1, re.S):
    for col, parent, key in re.findall(r'^\s+(\w+).*?REFERENCES ([\w.]+) \((\w+)\)', body, re.M):
        app_fks.add((f'{parent}.{key}', f'{name}.{col}'))
assert len(app_fks) == 8, app_fks

pages = []
overview_rows = {}
for page_no, diagram in enumerate(root.findall('diagram')):
    cells = {sid(c.get('id')): c for c in diagram.iter('mxCell')}
    pages.append(cells)
    drawn = [n for n, c in cells.items() if re.fullmatch(r'(app|public)\.\w+', n) and c.get('vertex') == '1']
    for name in drawn:
        ref = 'tham chiếu' in cells[name].get('value', '')
        rows = {n: plain(c.get('value')) for n, c in cells.items() if sid(c.get('parent')) == name}
        if name.startswith('app.'):
            assert name in app, f'{name} không có trong V1'
            spec = app[name]
            if not ref:
                assert len(rows) == len(spec), (name, 'số cột khác V1')
        else:
            assert name in public, f'{name} không có trong bản sao public (db/dev/V5)'
            spec = public[name]
        for key, value in rows.items():
            col = key.split('.')[-1]
            assert col in spec, (name, col, 'không có trong SQL')
            typ, not_null, references = spec[col]
            shown = value.split(col + ' :')[1].strip().removesuffix(' (VND)')
            flag = value.split(col + ' :')[0]
            if name.startswith('app.'):
                assert shown == typ, (name, col, shown, typ)
                assert references == ('FK' in flag), (name, col, 'FK')
            else:
                assert base_type(shown) == base_type(typ), (name, col, shown, typ)
            assert not_null == ('NN' in flag or 'PK' in flag), (name, col, 'NN/NULL')
            if page_no == 0:
                overview_rows[key] = value
            elif key in overview_rows:
                assert overview_rows[key] == value, (page_no + 1, key, 'khác sheet tổng quan')

overview = pages[0]
assert set(app) <= set(overview), set(app) - set(overview)
edges = [c for c in overview.values() if c.get('edge') == '1']
fks = {(sid(c.get('source')), sid(c.get('target'))) for c in edges if 'dashed=1' not in c.get('style', '')}
assert fks == app_fks | PUBLIC_FKS, fks ^ (app_fks | PUBLIC_FKS)
fk_rows = {k for k, v in overview_rows.items() if k.startswith('public.') and 'FK' in v.split(k.split('.')[-1] + ' :')[0]}
assert fk_rows == {child for _, child in PUBLIC_FKS}, fk_rows ^ {child for _, child in PUBLIC_FKS}
for cells in pages:
    for c in cells.values():
        if c.get('edge') == '1' and 'dashed=1' in c.get('style', ''):
            source, target = sid(c.get('source')), sid(c.get('target'))
            assert source.startswith('public.') and target.startswith('app.'), (source, target)
            assert source.split('.')[-1] == target.split('.')[-1], (source, target, 'mã logic phải cùng tên cột')
public_drawn = {n for n in overview if re.fullmatch(r'public\.\w+', n)}
print(f'PASS: {len(app)} bảng app khớp V1, {len(public_drawn)} bảng catalog khớp bản sao public, '
      f'{len(fks)} khóa ngoại trên sheet tổng quan, {len(pages)} sheet nhất quán.')
