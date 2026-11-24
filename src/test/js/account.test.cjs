const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until} = require('./browser.cjs');

const customer = {id: 'u1', email: 'customer@example.test', role: 'CUSTOMER', trackingOptOut: false};
const profileHtml = `
    <form id="profile-form">
        <input name="email"><input name="fullName"><input type="checkbox" name="trackingOptOut">
        <button>Lưu</button><p class="form-status"></p>
    </form>
    <button id="logout-button">Đăng xuất</button>
    <ul id="activity-list"></ul>
    <div id="recommendation-history"></div>
    <div id="conversation-history"></div>`;

function profileWith(events) {
    const page = load({
        html: profileHtml,
        user: customer,
        scripts: ['account.js'],
        route: r => {
            if (r.path === '/api/v1/me/events') return json(200, events);
            if (r.path === '/api/v1/recommendations' || r.path === '/api/v1/conversations') return json(200, []);
            return undefined;
        },
    });
    // Mỗi dòng: phần mô tả (link hoặc chữ) và thời gian; dòng "Chưa có hoạt động." chỉ có chữ.
    const items = () =>
        [...page.document.querySelectorAll('#activity-list li')].map(li => {
            const label = li.firstElementChild;
            return {text: (label ?? li).textContent, href: label?.getAttribute('href') ?? null};
        });
    return {...page, items};
}

const at = seconds => new Date(Date.UTC(2026, 10, 5, 12, 0, seconds)).toISOString();

test('lịch sử hiện câu tiếng Việt kèm tên sản phẩm và nhà bán, không hiện mã sự kiện', async () => {
    const page = profileWith([
        {
            type: 'outbound_click',
            productId: 'p1',
            productName: 'Dell Latitude',
            supplierName: 'FPT Shop',
            path: '/products/p1',
            occurredAt: at(40),
            payload: {},
        },
        {
            type: 'add_to_cart',
            productId: 'p1',
            productName: 'Dell Latitude',
            supplierName: 'Phong Vũ',
            path: '/products/p1',
            occurredAt: at(30),
            payload: {},
        },
        {type: 'search', path: '/products', occurredAt: at(20), payload: {query: 'laptop'}},
        {type: 'chatbot_open', path: '/', occurredAt: at(10), payload: {}},
        {
            type: 'page_view',
            path: '/suppliers',
            occurredAt: at(0),
            payload: {title: 'Các nhà cung cấp | Lakehouse Supplier AI'},
        },
    ]);
    try {
        await until(() => page.items().length === 5);
        assert.deepEqual(page.items(), [
            {text: 'Mở trang FPT Shop để xem Dell Latitude', href: '/products/p1'},
            {text: 'Thêm Dell Latitude của Phong Vũ vào giỏ', href: '/products/p1'},
            {text: 'Tìm kiếm “laptop”', href: '/products?q=laptop'},
            {text: 'Mở trợ lý mua sắm', href: null},
            {text: 'Xem trang Các nhà cung cấp', href: '/suppliers'},
        ]);
        const text = page.document.getElementById('activity-list').textContent;
        assert.doesNotMatch(text, /page_view|add_to_cart|outbound_click|chatbot_open/);
        assert.match(page.document.querySelector('.activity-time').textContent, /\d{2}:\d{2} · \d+\/\d+\/2026/);
    } finally {
        page.close();
    }
});

test('ẩn lượt xem trang trùng với lượt xem sản phẩm cùng lúc', async () => {
    const page = profileWith([
        {
            type: 'product_view',
            productId: 'p1',
            productName: 'Dell Latitude',
            path: '/products/p1',
            occurredAt: at(1),
            payload: {},
        },
        {
            type: 'page_view',
            path: '/products/p1',
            occurredAt: at(1),
            payload: {title: 'Dell Latitude | Lakehouse Supplier AI'},
        },
        {
            type: 'page_view',
            path: '/products/p1',
            occurredAt: at(50),
            payload: {title: 'Dell Latitude | Lakehouse Supplier AI'},
        },
    ]);
    try {
        await until(() => page.items().length > 0);
        assert.deepEqual(
            page.items().map(i => i.text),
            ['Xem sản phẩm Dell Latitude', 'Xem trang Dell Latitude'],
        );
    } finally {
        page.close();
    }
});

test('không liệt kê các lần mở chính trang cá nhân', async () => {
    const page = profileWith([
        {
            type: 'page_view',
            path: '/profile',
            occurredAt: at(9),
            payload: {title: 'Trang cá nhân | Lakehouse Supplier AI'},
        },
        {
            type: 'page_view',
            path: '/cart',
            occurredAt: at(0),
            payload: {title: 'Giỏ nhu cầu mua sắm | Lakehouse Supplier AI'},
        },
    ]);
    try {
        await until(() => page.items().length > 0);
        assert.deepEqual(
            page.items().map(i => i.text),
            ['Xem trang Giỏ nhu cầu mua sắm'],
        );
    } finally {
        page.close();
    }
});

test('đường dẫn ra ngoài trang ("//host") không được biến thành link', async () => {
    const page = profileWith([{type: 'page_view', path: '//evil.example/x', occurredAt: at(0), payload: {}}]);
    try {
        await until(() => page.items().length === 1);
        assert.equal(page.items()[0].href, null);
        assert.equal(page.document.querySelector('#activity-list a'), null);
    } finally {
        page.close();
    }
});

test('chưa có hoạt động thì báo rõ', async () => {
    const page = profileWith([]);
    try {
        await until(() => page.items().length === 1);
        assert.equal(page.items()[0].text, 'Chưa có hoạt động.');
    } finally {
        page.close();
    }
});

function historyPage({requests = [], detail = {items: []}, conversations = []}) {
    const opened = [];
    const page = load({
        html: profileHtml,
        user: customer,
        scripts: ['account.js'],
        before: window => {
            window.storeOpenConversation = async id => opened.push(id);
        },
        route: r => {
            if (r.path === '/api/v1/me/events') return json(200, []);
            if (r.path === '/api/v1/recommendations') return json(200, requests);
            if (r.path.startsWith('/api/v1/recommendations/')) return json(200, detail);
            if (r.path === '/api/v1/conversations') return json(200, conversations);
            return undefined;
        },
    });
    return {...page, opened};
}

test('lịch sử đề xuất tóm tắt bằng tên danh mục, ngân sách và mở ra danh sách tên sản phẩm', async () => {
    const page = historyPage({
        requests: [
            {
                id: 'r1',
                category_name: 'Laptop',
                max_budget: '30000000.00',
                needs_text: 'học tập',
                item_count: 2,
                requested_at: at(0),
            },
        ],
        detail: {
            items: [
                {
                    product_id: '101',
                    product_name: 'Dell Latitude 7420 (16GB / 512GB)',
                    supplier_name: 'FPT Shop',
                    price_snapshot: '24470000.00',
                },
            ],
        },
    });
    try {
        await until(() => page.document.querySelector('#recommendation-history .history-toggle'));
        const toggle = page.document.querySelector('#recommendation-history .history-toggle');
        assert.equal(toggle.querySelector('.history-title').textContent, 'Laptop · tối đa 30.000.000 ₫');
        assert.match(toggle.querySelector('.history-meta').textContent, /2 gợi ý · “học tập”$/);
        toggle.click();
        await until(() => page.document.querySelector('.history-results li'));
        const li = page.document.querySelector('.history-results li');
        assert.equal(li.textContent, 'Dell Latitude 7420 (16GB / 512GB) · FPT Shop · 24.470.000 ₫');
        assert.equal(li.querySelector('a').getAttribute('href'), '/products/101');
        assert.equal(toggle.getAttribute('aria-expanded'), 'true');
        toggle.click();
        await until(() => page.document.querySelector('.history-results').hidden);
        assert.equal(toggle.querySelector('.history-action').textContent, 'Xem kết quả');
        assert.equal(page.document.querySelectorAll('.history-results').length, 1);
    } finally {
        page.close();
    }
});

test('lịch sử đề xuất sau khi pipeline nạp lại: danh mục/sản phẩm đã gỡ được ghi rõ, không hiện null', async () => {
    const page = historyPage({
        requests: [
            {id: 'r1', category_id: '18', category_name: null, max_budget: null, item_count: 1, requested_at: at(0)},
            {id: 'r2', category_id: null, category_name: null, max_budget: null, item_count: 0, requested_at: at(0)},
        ],
        detail: {
            items: [{product_id: null, product_name: null, supplier_name: null, price_snapshot: '1500000.00'}],
        },
    });
    try {
        await until(() => page.document.querySelectorAll('#recommendation-history .history-toggle').length === 2);
        const [gone, all] = page.document.querySelectorAll('#recommendation-history .history-toggle');
        assert.equal(
            gone.querySelector('.history-title').textContent,
            'Danh mục không còn trong catalog · mọi mức giá',
        );
        assert.equal(all.querySelector('.history-title').textContent, 'Mọi danh mục · mọi mức giá');
        gone.click();
        await until(() => page.document.querySelector('.history-results li'));
        const li = page.document.querySelector('.history-results li');
        assert.equal(li.textContent, 'Sản phẩm không còn bán · 1.500.000 ₫');
        assert.equal(li.querySelector('a'), null);
    } finally {
        page.close();
    }
});

test('hội thoại đã lưu hiện tiêu đề, thời gian và mở đúng hội thoại trong trợ lý', async () => {
    const page = historyPage({conversations: [{id: 'c7', title: 'So sánh nhà cung cấp giúp tôi', updated_at: at(0)}]});
    try {
        await until(() => page.document.querySelector('#conversation-history .history-toggle'));
        const toggle = page.document.querySelector('#conversation-history .history-toggle');
        assert.equal(toggle.querySelector('.history-title').textContent, 'So sánh nhà cung cấp giúp tôi');
        assert.match(toggle.querySelector('.history-meta').textContent, /^Cập nhật \d{2}:\d{2} · /);
        toggle.click();
        await until(() => page.opened.length === 1);
        assert.deepEqual(page.opened, ['c7']);
    } finally {
        page.close();
    }
});

test('hai khung lịch sử trống thì có câu hướng dẫn thay vì để trắng', async () => {
    const page = historyPage({});
    try {
        await until(() => page.document.querySelectorAll('.history-empty').length === 2);
        const [recommendations, conversations] = page.document.querySelectorAll('.history-empty');
        assert.match(recommendations.textContent, /Chưa có yêu cầu đề xuất nào/);
        assert.equal(recommendations.querySelector('a').getAttribute('href'), '/recommendations');
        assert.match(conversations.textContent, /Chưa có hội thoại nào/);
    } finally {
        page.close();
    }
});
