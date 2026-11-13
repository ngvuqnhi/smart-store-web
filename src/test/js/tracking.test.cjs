const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const storageKey = 'smart-store.pending-events.v2';
const eventPosts = requests => requests.filter(r => r.path === '/api/v1/events');
const queued = window => JSON.parse(window.sessionStorage.getItem(storageKey) || '[]');

test('gửi page_view khi tải trang và không lộ trường nội bộ owner', async () => {
    const page = load({
        scripts: ['tracking.js'],
        route: r => r.path === '/api/v1/events' && json(200, {acceptedIds: r.body.events.map(e => e.id)}),
    });
    try {
        await until(() => eventPosts(page.requests).length === 1);
        const [event] = eventPosts(page.requests)[0].body.events;
        assert.equal(event.type, 'page_view');
        assert.equal('owner' in event, false);
        await settle();
        assert.deepEqual(queued(page.window), []);
    } finally {
        page.close();
    }
});

test('một sự kiện bị server từ chối không làm kẹt cả hàng đợi', async () => {
    // Giống server thật: một productId không tồn tại khiến cả lô bị trả 409, gửi lại vẫn 409.
    const page = load({
        html: '<main id="main-content" data-product-id="khong-ton-tai"></main>',
        scripts: ['tracking.js'],
        route: r => {
            if (r.path !== '/api/v1/events') return undefined;
            if (r.body.events.some(e => e.productId === 'khong-ton-tai')) return json(409, {message: 'Ràng buộc'});
            return json(200, {acceptedIds: r.body.events.map(e => e.id)});
        },
    });
    try {
        // page_view đi trước một mình; product_view hỏng nằm lại hàng đợi chờ lần gửi sau.
        await until(() => eventPosts(page.requests).length === 1);
        await settle();
        assert.deepEqual(
            queued(page.window).map(e => e.type),
            ['product_view'],
        );
        await page.window.storeTrack('search', {query: 'laptop'});
        await until(() => queued(page.window).length === 0);
        const sent = eventPosts(page.requests).map(r => r.body.events.map(e => e.type).join(','));
        // Lô [product_view, search] bị từ chối, sau đó gửi lẻ: search được nhận, product_view hỏng bị bỏ.
        assert.deepEqual(sent, ['page_view', 'product_view,search', 'product_view', 'search']);
    } finally {
        page.close();
    }
});

test('lỗi mạng hoặc 5xx giữ sự kiện lại để gửi lại với cùng UUID', async () => {
    let fail = true;
    const page = load({
        scripts: ['tracking.js'],
        route: r => {
            if (r.path !== '/api/v1/events') return undefined;
            if (fail) return json(503, {message: 'Tạm thời lỗi'});
            return json(200, {acceptedIds: r.body.events.map(e => e.id)});
        },
    });
    try {
        await until(() => eventPosts(page.requests).length === 1);
        await settle();
        const kept = queued(page.window);
        assert.equal(kept.length, 1);
        fail = false;
        page.window.storeTrack('search', {query: 'ssd'});
        await until(() => queued(page.window).length === 0);
        const retried = eventPosts(page.requests)
            .at(-1)
            .body.events.map(e => e.id);
        assert.ok(retried.includes(kept[0].id), 'phải gửi lại đúng UUID cũ');
    } finally {
        page.close();
    }
});

test('người dùng tạm dừng ghi nhận thì không gửi sự kiện nào', async () => {
    const page = load({
        scripts: ['tracking.js'],
        user: {id: 'u1', email: 'a@example.test', role: 'CUSTOMER', trackingOptOut: true},
        route: () => json(200, {acceptedIds: []}),
    });
    try {
        await settle();
        page.window.storeTrack?.('search', {query: 'ram'});
        await settle();
        assert.equal(eventPosts(page.requests).length, 0);
    } finally {
        page.close();
    }
});
