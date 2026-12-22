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
            if (r.path === '/api/v1/favorites/state') return json(200, {count: ids.length, ids});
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

const favoritesHtml = `<div data-favorites-toolbar><strong data-favorites-total>3</strong>
        <form action="/favorites"><select name="sort" data-favorites-sort>
        <option value="recent">Mới lưu nhất</option><option value="name">Tên A–Z</option></select></form></div>
    <div id="favorites-grid">
        <article class="product-card"><button data-favorite="p1" aria-pressed="false"></button></article>
        <article class="product-card"><button data-favorite="p2" aria-pressed="false"></button></article>
        <article class="product-card is-unavailable"><button data-favorite="999" aria-pressed="true"></button></article>
    </div>
    <div id="favorites-empty" hidden></div>`;

function favoritesPage() {
    let ids = ['p1', 'p2', '999'];
    const page = load({
        html: favoritesHtml,
        user: customer,
        url: 'http://localhost/favorites',
        route: r => {
            if (r.path === '/api/v1/favorites/state') return json(200, {count: ids.length, ids});
            if (r.method === 'DELETE') {
                ids = ids.filter(id => '/api/v1/favorites/' + id !== r.path);
                return json(200, {favorite: false, count: ids.length});
            }
            return undefined;
        },
        scripts: ['favorites.js'],
    });
    const $ = selector => page.document.querySelector(selector);
    return {...page, $};
}

test('bỏ thích trên trang Yêu thích thì thẻ biến mất và số đếm giảm; hết thẻ thì hiện trang trống', async () => {
    const page = favoritesPage();
    try {
        await until(() => page.$('[data-favorite="p1"]').getAttribute('aria-pressed') === 'true');
        page.$('[data-favorite="p1"]').click();
        await until(() => !page.$('[data-favorite="p1"]'));
        assert.equal(page.$('[data-favorites-total]').textContent, '2');
        assert.equal(page.$('#favorites-empty').hidden, true);
        for (const id of ['p2', '999']) {
            page.$(`[data-favorite="${id}"]`).click();
            await until(() => !page.$(`[data-favorite="${id}"]`));
        }
        assert.equal(page.$('#favorites-empty').hidden, false);
        assert.equal(page.$('[data-favorites-toolbar]').hidden, true);
    } finally {
        page.close();
    }
});

test('đổi kiểu sắp xếp thì gửi form để server sắp lại danh sách', async () => {
    const page = favoritesPage();
    try {
        let submitted = 0;
        page.window.HTMLFormElement.prototype.requestSubmit = function () {
            submitted++;
        };
        await until(() => page.$('[data-favorite="p1"]').getAttribute('aria-pressed') === 'true');
        const sort = page.$('[data-favorites-sort]');
        sort.value = 'name';
        sort.dispatchEvent(new page.window.Event('change', {bubbles: true}));
        assert.equal(submitted, 1);
    } finally {
        page.close();
    }
});

test('cùng model ở nhà bán khác: lưu một mã thì nút của mã cùng model cũng bật, số trên header vẫn là 1', async () => {
    let saved = [];
    const page = load({
        html: cardsHtml,
        user: customer,
        route: r => {
            if (r.path === '/api/v1/favorites/state') return json(200, {count: saved.length, ids: saved});
            if (r.path === '/api/v1/favorites/p1' && r.method === 'PUT') {
                saved = ['p1'];
                return json(200, {productId: 'p1', favorite: true, count: 1, sameModel: ['p1', 'p2']});
            }
            if (r.path === '/api/v1/favorites/p2' && r.method === 'DELETE') {
                saved = [];
                return json(200, {productId: 'p2', favorite: false, count: 0, sameModel: ['p1', 'p2']});
            }
            return undefined;
        },
        scripts: ['favorites.js'],
    });
    const button = id => page.document.querySelector(`[data-favorite="${id}"]`);
    const badge = page.document.querySelector('[data-favorites-count]');
    try {
        await settle();
        button('p1').click();
        await until(() => button('p2').getAttribute('aria-pressed') === 'true');
        assert.equal(button('p1').getAttribute('aria-pressed'), 'true');
        assert.equal(badge.textContent, '1');
        button('p2').click();
        await until(() => button('p1').getAttribute('aria-pressed') === 'false');
        assert.equal(button('p2').getAttribute('aria-pressed'), 'false');
        assert.equal(badge.hidden, true);
    } finally {
        page.close();
    }
});
