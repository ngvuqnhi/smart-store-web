const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const customer = {id: 'u1', email: 'customer@example.test', fullName: 'Khách thử', role: 'CUSTOMER'};
const cardsHtml = `<span data-favorites-count hidden></span>
    <button data-favorite="p1" aria-pressed="false"></button>
    <button data-favorite="p2" aria-pressed="false"><span data-favorite-label>Yêu thích</span></button>`;

function heartPage(user = customer, saved = ['p1']) {
    let ids = [...saved];
    const page = load({
        html: cardsHtml,
        user,
        route: r => {
            if (r.path === '/api/v1/favorites/ids') return json(200, ids);
            const match = r.path.match(/^\/api\/v1\/favorites\/(\w+)$/);
            if (match && r.method === 'PUT') {
                if (!ids.includes(match[1])) ids.push(match[1]);
                return json(200, {productId: match[1], favorite: true, count: ids.length});
            }
            if (match && r.method === 'DELETE') {
                ids = ids.filter(id => id !== match[1]);
                return json(200, {productId: match[1], favorite: false, count: ids.length});
            }
            return undefined;
        },
        scripts: ['favorites.js'],
    });
    const navigated = [];
    page.window.storeApi.navigate = target => navigated.push(target);
    const button = id => page.document.querySelector(`[data-favorite="${id}"]`);
    return {...page, navigated, button};
}

test('trái tim tô theo danh sách đã lưu; bấm thì lưu hoặc bỏ và cập nhật số trên header', async () => {
    const page = heartPage();
    try {
        await until(() => page.button('p1').getAttribute('aria-pressed') === 'true');
        const count = page.document.querySelector('[data-favorites-count]');
        assert.equal(count.textContent, '1');
        assert.equal(count.hidden, false);
        page.button('p2').click();
        await until(() => page.button('p2').getAttribute('aria-pressed') === 'true');
        assert.equal(page.button('p2').querySelector('[data-favorite-label]').textContent, 'Đã yêu thích');
        assert.equal(count.textContent, '2');
        page.button('p1').click();
        await until(() => page.button('p1').getAttribute('aria-pressed') === 'false');
        assert.equal(count.textContent, '1');
        const writes = page.requests.filter(r => r.method !== 'GET').map(r => r.method + ' ' + r.path);
        assert.deepEqual(writes, ['PUT /api/v1/favorites/p2', 'DELETE /api/v1/favorites/p1']);
    } finally {
        page.close();
    }
});

test('khách chưa đăng nhập bấm trái tim thì sang trang đăng nhập, không gọi API', async () => {
    const page = heartPage(null);
    try {
        await page.window.storeApi.ready;
        await settle();
        page.button('p1').click();
        await settle();
        assert.deepEqual(page.navigated, ['/login']);
        assert.equal(page.requests.filter(r => r.path.startsWith('/api/v1/favorites')).length, 0);
    } finally {
        page.close();
    }
});

const favorites = [
    {
        productId: 'p1',
        name: 'Laptop Dell',
        addedAt: '2026-11-30T03:00:00Z',
        product: {
            id: 'p1',
            name: 'Laptop Dell',
            brand: 'Dell',
            categoryName: 'Laptop',
            retailerCount: 3,
            bestOffer: {price: '25000000.00', supplierName: 'FPT Shop', availability: 'IN_STOCK'},
        },
    },
    {
        productId: 'p2',
        name: 'Chuột Logitech',
        addedAt: '2026-11-29T03:00:00Z',
        product: {
            id: 'p2',
            name: 'Chuột Logitech',
            brand: 'Logitech',
            categoryName: 'Chuột',
            retailerCount: 1,
            bestOffer: {price: '500000.00', supplierName: 'Phong Vũ', availability: 'IN_STOCK'},
        },
    },
    {productId: '999', name: 'Sản phẩm không còn trên catalog', addedAt: '2026-11-01T03:00:00Z', product: null},
];

function favoritesPage() {
    const html = `<span data-favorites-owner></span><span data-favorites-total></span>
        <div data-favorites-toolbar hidden><select data-favorites-sort><option value="recent">Mới</option>
        <option value="price-asc">Giá tăng</option><option value="name">Tên</option></select></div>
        <div id="favorites-list"></div><div id="favorites-empty" hidden></div>`;
    let items = [...favorites];
    const page = load({
        html,
        user: customer,
        url: 'http://localhost/favorites',
        route: r => {
            if (r.path === '/api/v1/favorites/ids')
                return json(
                    200,
                    items.map(i => i.productId),
                );
            if (r.path === '/api/v1/favorites') return json(200, items);
            if (r.method === 'DELETE') {
                items = items.filter(i => '/api/v1/favorites/' + i.productId !== r.path);
                return json(200, {favorite: false, count: items.length});
            }
            return undefined;
        },
        scripts: ['compare.js', 'favorites.js'],
    });
    const names = () => [...page.document.querySelectorAll('.favorite-row .favorite-name')].map(n => n.textContent);
    return {...page, names};
}

test('trang Yêu thích liệt kê mới lưu trước, sắp xếp được, giữ mục đã rời catalog để bỏ', async () => {
    const page = favoritesPage();
    try {
        await until(() => page.document.querySelectorAll('.favorite-row').length === 3);
        assert.deepEqual(page.names(), ['Laptop Dell', 'Chuột Logitech', 'Sản phẩm không còn trên catalog']);
        assert.equal(page.document.querySelector('[data-favorites-total]').textContent, '3 sản phẩm');
        assert.match(page.document.querySelector('[data-favorites-owner]').textContent, /Khách thử/);
        assert.equal(page.document.querySelector('[data-favorites-toolbar]').hidden, false);
        assert.ok(page.document.querySelector('[data-favorite-row="999"]').classList.contains('is-unavailable'));
        // Mục đã rời catalog không có ô so sánh.
        assert.equal(page.document.querySelectorAll('input[data-compare]').length, 2);
        const sort = page.document.querySelector('[data-favorites-sort]');
        sort.value = 'price-asc';
        sort.dispatchEvent(new page.window.Event('change'));
        assert.deepEqual(page.names().slice(0, 2), ['Chuột Logitech', 'Laptop Dell']);
    } finally {
        page.close();
    }
});

test('bỏ thích trên trang Yêu thích thì dòng biến mất; hết mục thì hiện trang trống', async () => {
    const page = favoritesPage();
    try {
        await until(() => page.document.querySelectorAll('.favorite-row').length === 3);
        for (const id of ['p1', 'p2', '999']) {
            page.document.querySelector(`[data-favorite-row="${id}"] [data-favorite]`).click();
            await until(() => !page.document.querySelector(`[data-favorite-row="${id}"]`));
        }
        assert.equal(page.document.getElementById('favorites-empty').hidden, false);
        assert.equal(page.document.querySelector('[data-favorites-toolbar]').hidden, true);
    } finally {
        page.close();
    }
});
