const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, settle} = require('./browser.cjs');

const html = `
    <header class="site-header"></header>
    <form id="catalog-filters" action="/products" method="get">
        <div class="catalog-filter-bar">
            <details class="filter-chip filter-main" data-filter-pop>
                <summary class="chip">Bộ lọc</summary>
                <div class="filter-pop"><input type="search" name="q" value="">
                <select name="category"><option value="">Tất cả</option><option value="2">Laptop</option></select></div>
            </details>
            <label class="chip chip-check"><input type="checkbox" name="inStock" value="true" data-auto-submit>Còn hàng</label>
            <details class="filter-chip" data-filter-pop>
                <summary class="chip">Sắp xếp<span class="chip-value">Nổi bật</span></summary>
                <div class="filter-pop"><fieldset>
                    <label class="filter-option"><input type="radio" name="sort" value="featured" checked data-auto-submit>Nổi bật</label>
                    <label class="filter-option"><input type="radio" name="sort" value="price-asc" data-auto-submit>Giá thấp → cao</label>
                </fieldset></div>
            </details>
            <details class="filter-chip" data-filter-pop>
                <summary class="chip">RAM<span class="chip-value"></span></summary>
                <div class="filter-pop"><fieldset>
                    <label class="filter-option"><input type="radio" name="ram" value="" data-auto-submit>Tất cả dung lượng</label>
                    <label class="filter-option"><input type="radio" name="ram" value="16" checked data-auto-submit><span>16 GB</span></label>
                    <label class="filter-option"><input type="radio" name="ram" value="32" data-auto-submit><span>32 GB</span></label>
                </fieldset></div>
            </details>
            <details class="filter-chip" data-filter-pop>
                <summary class="chip">Thương hiệu<span class="chip-value"></span></summary>
                <div class="filter-pop"><fieldset>
                    <label class="filter-option"><input type="radio" name="brand" value="" checked data-auto-submit>Tất cả thương hiệu</label>
                    <label class="filter-option"><input type="radio" name="brand" value="dell" data-auto-submit><span>Dell</span></label>
                </fieldset></div>
            </details>
            <details class="filter-chip" data-filter-pop data-price>
                <summary class="chip">Khoảng giá<span class="chip-value"></span></summary>
                <div class="filter-pop"><input type="number" name="minPrice" value=""><input type="number" name="maxPrice" value="20000000">
                <button type="button" class="chip" data-price-range="10000000-20000000">10–20 triệu</button></div>
            </details>
        </div>
    </form>
    <main><p id="outside">Danh sách</p></main>`;

function page() {
    const loaded = load({html, scripts: ['catalog-filters.js'], url: 'http://localhost/products?ram=16'});
    const form = loaded.document.getElementById('catalog-filters');
    const submitted = [];
    form.addEventListener('submit', event => {
        event.preventDefault();
        const query = new loaded.window.URLSearchParams();
        for (const field of form.elements) {
            if (!field.name || field.disabled) continue;
            if ((field.type === 'radio' || field.type === 'checkbox') && !field.checked) continue;
            query.append(field.name, field.value);
        }
        submitted.push(query.toString());
        for (const field of form.elements) field.disabled = false;
    });
    const chip = name => loaded.document.querySelector(`[name=${name}]`).closest('details');
    return {...loaded, form, submitted, chip};
}

test('chip ghi giá trị đang lọc; chưa chọn thì chỉ có tên chip', async () => {
    const p = page();
    try {
        await settle();
        assert.equal(p.chip('ram').querySelector('.chip-value').textContent, '16 GB');
        assert.equal(p.chip('brand').querySelector('.chip-value').textContent, '');
        assert.equal(p.chip('minPrice').querySelector('.chip-value').textContent, 'đến 20 tr');
        assert.ok(p.form.classList.contains('is-enhanced'));
    } finally {
        p.close();
    }
});

test('chọn một mục là lọc ngay, đường dẫn bỏ các ô để trống', async () => {
    const p = page();
    try {
        await settle();
        const asc = p.document.querySelector('[name=sort][value=price-asc]');
        asc.checked = true;
        asc.dispatchEvent(new p.window.Event('change', {bubbles: true}));
        assert.deepEqual(p.submitted, ['sort=price-asc&ram=16&maxPrice=20000000']);
        const inStock = p.document.querySelector('[name=inStock]');
        inStock.checked = true;
        inStock.dispatchEvent(new p.window.Event('change', {bubbles: true}));
        assert.equal(p.submitted[1], 'inStock=true&sort=price-asc&ram=16&maxPrice=20000000');
    } finally {
        p.close();
    }
});

test('chọn nhanh khoảng giá điền hai ô rồi lọc', async () => {
    const p = page();
    try {
        await settle();
        p.document.querySelector('[data-price-range]').click();
        assert.equal(p.submitted.at(-1), 'sort=featured&ram=16&minPrice=10000000&maxPrice=20000000');
    } finally {
        p.close();
    }
});

test('chỉ mở một khung một lúc; bấm ra ngoài hoặc Esc thì đóng', async () => {
    const p = page();
    try {
        await settle();
        const ram = p.chip('ram');
        const brand = p.chip('brand');
        ram.open = true;
        ram.dispatchEvent(new p.window.Event('toggle'));
        brand.open = true;
        brand.dispatchEvent(new p.window.Event('toggle'));
        assert.equal(ram.open, false);
        assert.equal(brand.open, true);
        p.document.getElementById('outside').click();
        assert.equal(brand.open, false);
        ram.open = true;
        p.document.dispatchEvent(new p.window.KeyboardEvent('keydown', {key: 'Escape'}));
        assert.equal(ram.open, false);
    } finally {
        p.close();
    }
});
