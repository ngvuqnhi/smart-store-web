const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const KEY = 'smart-store.compare.v1';

async function finish(page) {
    await page.window.storeApi.ready.catch(() => {});
    await settle();
    page.close();
}

const box = (id, category = 'pc', categoryName = 'Máy tính') =>
    `<input type="checkbox" data-compare="${id}" data-compare-name="Sản phẩm ${id}" ` +
    `data-compare-category="${category}" data-compare-category-name="${categoryName}">`;

function listPage({saved, route} = {}) {
    const html =
        ['p1', 'p2', 'p3', 'p4', 'p5', 'p6', 'p7'].map(id => box(id)).join('') +
        box('m1', 'mon', 'Màn hình') +
        '<button data-compare="p1" data-compare-name="Sản phẩm p1" data-compare-category="pc" aria-pressed="false">So sánh</button>';
    const page = load({
        html,
        before: window => {
            if (saved) window.localStorage.setItem(KEY, JSON.stringify(saved));
        },
        route,
        scripts: ['compare.js'],
    });
    const input = id => page.document.querySelector(`input[data-compare="${id}"]`);
    const tick = id => {
        input(id).checked = !input(id).checked;
        input(id).dispatchEvent(new page.window.Event('change', {bubbles: true}));
    };
    const tray = () => page.document.querySelector('.compare-tray');
    const items = () => tray().querySelectorAll('.compare-tray-item:not(.is-slot)');
    return {...page, input, tick, tray, items};
}

test('đánh dấu so sánh thì hiện thanh so sánh; đủ 2 sản phẩm mới bấm "So sánh ngay" được', async () => {
    const page = listPage();
    try {
        assert.equal(page.tray(), null);
        page.tick('p1');
        const go = () => [...page.tray().querySelectorAll('a')].find(a => a.textContent === 'So sánh ngay');
        assert.equal(go().getAttribute('aria-disabled'), 'true');
        assert.match(page.tray().textContent, /So sánh máy tính \(1\)/);
        assert.equal(page.document.querySelector('button[data-compare="p1"]').getAttribute('aria-pressed'), 'true');
        page.tick('p2');
        assert.equal(go().getAttribute('href'), '/compare?ids=p1,p2');
        assert.ok(page.tray().querySelector('.compare-tray-add'), 'có ô "+ Thêm sản phẩm"');
        assert.deepEqual(
            JSON.parse(page.window.localStorage.getItem(KEY)).map(i => [i.id, i.category]),
            [
                ['p1', 'pc'],
                ['p2', 'pc'],
            ],
        );
    } finally {
        await finish(page);
    }
});

test('chỉ so sánh sản phẩm cùng danh mục lớn: chọn màn hình khi đang so sánh máy tính bị chặn', async () => {
    const page = listPage();
    try {
        page.tick('p1');
        page.tick('m1');
        assert.equal(page.input('m1').checked, false);
        assert.match(page.document.getElementById('toast').textContent, /cùng danh mục.*Máy tính/);
        assert.equal(page.items().length, 1);
        [...page.tray().querySelectorAll('button')].find(b => b.textContent === 'Xóa hết').click();
        page.tick('m1');
        assert.equal(page.input('m1').checked, true);
    } finally {
        await finish(page);
    }
});

test('tối đa 3 sản phẩm như các web bán đồ điện tử: chọn thứ 4 bị chặn, ô "+ Thêm sản phẩm" biến mất khi đủ', async () => {
    const page = listPage();
    try {
        for (const id of ['p1', 'p2', 'p3']) page.tick(id);
        page.tick('p4');
        assert.equal(page.input('p4').checked, false);
        assert.match(page.document.getElementById('toast').textContent, /tối đa 3/);
        assert.equal(page.items().length, 3);
        assert.equal(page.tray().querySelector('.compare-tray-add'), null);
    } finally {
        await finish(page);
    }
});

test('danh sách giữ qua các trang; bỏ từng mục, thu gọn thanh, xóa hết', async () => {
    const page = listPage({
        saved: [
            {id: 'p1', name: 'Sản phẩm p1', category: 'pc'},
            {id: 'p3', name: 'Sản phẩm p3', category: 'pc'},
        ],
    });
    try {
        assert.equal(page.input('p1').checked, true);
        assert.equal(page.input('p3').checked, true);
        page.tray().querySelector('.compare-tray-remove').click();
        assert.equal(page.input('p1').checked, false);
        assert.equal(page.items().length, 1);
        page.tray().querySelector('.compare-tray-fold').click();
        assert.ok(page.tray().classList.contains('is-collapsed'));
        assert.equal(page.tray().querySelector('.compare-tray-items'), null);
        [...page.tray().querySelectorAll('button')].find(b => b.textContent === 'Xóa hết').click();
        assert.equal(page.tray(), null);
        assert.equal(page.window.localStorage.getItem(KEY), '[]');
    } finally {
        await finish(page);
    }
});

test('ô "+ Thêm sản phẩm" mở hộp tìm trong cùng loại và thêm được sản phẩm', async () => {
    const searches = [];
    const page = listPage({
        saved: [{id: 'p1', name: 'Sản phẩm p1', category: 'pc', categoryName: 'Máy tính'}],
        route: r => {
            if (r.path.startsWith('/api/v1/products?')) {
                searches.push(new URL(r.path, 'http://localhost').searchParams);
                return json(200, {
                    items: [
                        {
                            id: 'p1',
                            name: 'Sản phẩm p1',
                            topCategoryId: 'pc',
                            topCategoryName: 'Máy tính',
                            bestOffer: {},
                        },
                        {
                            id: 'x9',
                            name: 'Máy tính để bàn X9',
                            categoryId: 'desktop',
                            categoryName: 'Máy tính để bàn',
                            topCategoryId: 'pc',
                            topCategoryName: 'Máy tính',
                            bestOffer: {price: '19990000.00'},
                        },
                    ],
                    page: 0,
                    size: 8,
                    total: 2,
                });
            }
            return undefined;
        },
    });
    try {
        page.tray().querySelector('.compare-tray-add').click();
        const picker = page.document.querySelector('.compare-picker');
        assert.ok(picker);
        await until(() => picker.querySelectorAll('.compare-picker-item').length === 2);
        assert.equal(searches[0].get('category'), 'pc');
        const [already, other] = picker.querySelectorAll('.compare-picker-item button');
        assert.equal(already.disabled, true, 'sản phẩm đã chọn không thêm lại');
        assert.match(picker.textContent, /19\.990\.000/);
        other.click();
        assert.equal(page.document.querySelector('.compare-picker'), null);
        assert.equal(page.items().length, 2);
        assert.deepEqual(
            JSON.parse(page.window.localStorage.getItem(KEY)).map(i => i.id),
            ['p1', 'x9'],
        );
    } finally {
        await finish(page);
    }
});

function comparePage() {
    const column = id =>
        `<th data-compare-column="${id}" data-compare-name="SP ${id}" data-compare-category="lap">` +
        `<button data-compare-remove="${id}">✕</button></th>`;
    const html = `<main data-compare-page><input type="checkbox" data-diff-toggle>
        <table data-compare-table><thead><tr><th></th>${column('a')}${column('b')}${column('c')}</tr></thead>
        <tbody><tr class="compare-section" id="s-price"><th>Giá</th></tr>
        <tr><th>Giá</th><td data-price="20000000.00"></td><td data-price="15000000.00"></td><td data-price=""></td></tr>
        <tr class="compare-section" id="s-os"><th>Hệ điều hành</th></tr>
        <tr class="is-same"><th>OS</th><td>Win</td><td>Win</td><td>Win</td></tr>
        <tr class="compare-section" id="s-ram"><th>RAM</th></tr>
        <tr class="is-different"><th>RAM</th><td>8</td><td>16</td><td>16</td></tr></tbody></table></main>`;
    const page = load({html, scripts: ['compare.js']});
    const navigated = [];
    page.window.storeApi.navigate = target => navigated.push(target);
    return {...page, navigated};
}

test('trang so sánh: lưu đúng các cột, tô giá rẻ nhất, ẩn nhóm không khác, bỏ cột thì mở lại', async () => {
    const page = comparePage();
    try {
        assert.deepEqual(
            JSON.parse(page.window.localStorage.getItem(KEY)).map(i => i.id),
            ['a', 'b', 'c'],
        );
        assert.equal(page.document.querySelector('.compare-tray'), null, 'trang so sánh không cần thanh so sánh');
        const prices = page.document.querySelectorAll('td[data-price]');
        assert.ok(prices[1].classList.contains('is-best'));
        assert.ok(!prices[0].classList.contains('is-best'));
        assert.ok(page.document.getElementById('s-os').classList.contains('no-differences'));
        assert.ok(!page.document.getElementById('s-ram').classList.contains('no-differences'));
        assert.ok(!page.document.getElementById('s-price').classList.contains('no-differences'));
        const toggle = page.document.querySelector('[data-diff-toggle]');
        toggle.checked = true;
        toggle.dispatchEvent(new page.window.Event('change'));
        assert.ok(page.document.querySelector('[data-compare-table]').classList.contains('only-differences'));
        page.document.querySelector('[data-compare-remove="b"]').click();
        assert.deepEqual(page.navigated, ['/compare?ids=a,c']);
    } finally {
        await finish(page);
    }
});

test('trang đăng nhập, khảo sát và trang lỗi không hiện thanh so sánh dù đang có sản phẩm chọn sẵn', async () => {
    const saved = [{id: 'p1', name: 'Sản phẩm p1', category: 'pc', categoryName: 'Máy tính'}];
    for (const cls of ['auth-page', 'preferences-page', 'error-page']) {
        const page = load({
            html: `<main class="${cls}"></main>`,
            before: window => window.localStorage.setItem(KEY, JSON.stringify(saved)),
            scripts: ['compare.js'],
        });
        try {
            assert.equal(page.document.querySelector('.compare-tray'), null, cls);
            assert.equal(page.document.body.classList.contains('has-compare-tray'), false, cls);
        } finally {
            await finish(page);
        }
    }
});
