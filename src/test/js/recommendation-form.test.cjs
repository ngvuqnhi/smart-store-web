const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const customer = {id: 'c1', email: 'customer@example.test', role: 'CUSTOMER', status: 'ACTIVE', trackingOptOut: false};
const html = `
    <form id="recommendation-form">
        <select name="categoryId"><option value="">Tất cả danh mục</option><option value="laptop">Laptop</option></select>
        <input name="brand">
        <select name="ram"><option value="">Bất kỳ</option><option>16GB</option></select>
        <select name="storage"><option value="">Bất kỳ</option><option value="512GB">512 GB</option></select>
        <input name="maxBudget" type="number" value="30000000">
        <p id="budget-preview"></p>
        <button type="button" data-budget="10000000">10 triệu</button>
        <button type="button" data-budget="30000000">30 triệu</button>
        <button type="button" data-budget="">Không giới hạn</button>
        <textarea name="needsText"></textarea>
        <button type="submit">Tìm lựa chọn phù hợp</button>
        <p class="form-status"></p>
    </form>
    <section id="recommendation-results"></section>`;

function page({items = [], response = null} = {}) {
    const loaded = load({
        html,
        user: customer,
        scripts: ['recommendation.js'],
        route: r =>
            r.path === '/api/v1/recommendations' && r.method === 'POST'
                ? json(200, response || {requestId: 'r1', status: 'FALLBACK', items})
                : undefined,
    });
    const $ = selector => loaded.document.querySelector(selector);
    const posts = () => loaded.requests.filter(r => r.path === '/api/v1/recommendations');
    return {...loaded, $, posts};
}

test('ngân sách hiển thị dạng tiền Việt Nam và nút chọn nhanh cập nhật ô nhập', async () => {
    const p = page();
    try {
        await until(() => p.$('#budget-preview').textContent);
        assert.equal(p.$('#budget-preview').textContent, '30.000.000 ₫');
        assert.equal(p.$('[data-budget="30000000"]').getAttribute('aria-pressed'), 'true');
        p.$('[data-budget="10000000"]').click();
        assert.equal(p.$('[name=maxBudget]').value, '10000000');
        assert.equal(p.$('#budget-preview').textContent, '10.000.000 ₫');
        assert.equal(p.$('[data-budget="10000000"]').getAttribute('aria-pressed'), 'true');
        assert.equal(p.$('[data-budget="30000000"]').getAttribute('aria-pressed'), 'false');
        p.$('[name=maxBudget]').value = '25500000';
        p.$('[name=maxBudget]').dispatchEvent(new p.window.Event('input'));
        assert.equal(p.$('#budget-preview').textContent, '25.500.000 ₫');
        assert.equal(p.document.querySelectorAll('[aria-pressed="true"]').length, 0);
    } finally {
        p.close();
    }
});

test('"Không giới hạn" gửi maxBudget null thay vì chuỗi rỗng', async () => {
    const p = page();
    try {
        await settle();
        p.$('[data-budget=""]').click();
        assert.equal(p.$('#budget-preview').textContent, 'Không giới hạn ngân sách');
        p.$('#recommendation-form').requestSubmit();
        await until(() => p.posts().length === 1);
        assert.equal(p.posts()[0].body.maxBudget, null);
    } finally {
        p.close();
    }
});

test('kết quả là các thẻ có tên sản phẩm, nhà bán và giá', async () => {
    const p = page({
        items: [
            {
                offerId: 'o1',
                productId: '101',
                productName: 'Dell Latitude 7420 (16GB / 512GB)',
                supplierName: 'FPT Shop',
                priceSnapshot: '24470000.00',
                reason: 'Còn hàng và trong ngân sách.',
            },
        ],
    });
    try {
        await settle();
        p.$('#recommendation-form').requestSubmit();
        await until(() => p.$('.result-card'));
        assert.equal(p.$('#recommendation-results h2').textContent, '1 lựa chọn phù hợp');
        const card = p.$('.result-card');
        assert.equal(card.querySelector('h3 a').textContent, 'Dell Latitude 7420 (16GB / 512GB)');
        assert.equal(card.querySelector('h3 a').getAttribute('href'), '/products/101');
        assert.match(card.textContent, /FPT Shop/);
        assert.equal(card.querySelector('.result-price').textContent, '24.470.000 ₫');
        assert.equal(card.querySelector('[data-add-cart]').dataset.addCart, 'o1');
        assert.doesNotMatch(card.textContent, /\b101\b/);
        assert.equal(p.$('.results-reason').textContent, 'Còn hàng và trong ngân sách.');
        assert.doesNotMatch(card.textContent, /Còn hàng và trong ngân sách/);
    } finally {
        p.close();
    }
});

test('không có kết quả thì gợi ý cách nới điều kiện', async () => {
    const p = page();
    try {
        await settle();
        p.$('#recommendation-form').requestSubmit();
        await until(() => p.$('#recommendation-results .notice'));
        assert.match(p.$('#recommendation-results').textContent, /Không có lựa chọn nào.*tăng ngân sách/);
    } finally {
        p.close();
    }
});

test('hãng, RAM, ổ cứng đã chọn được gửi trong preferences; ô để trống thì không gửi', async () => {
    const p = page();
    try {
        await settle();
        p.$('[name=brand]').value = '  Dell ';
        p.$('[name=storage]').value = '512GB';
        p.$('#recommendation-form').requestSubmit();
        await until(() => p.posts().length === 1);
        assert.deepEqual(p.posts()[0].body.preferences, {brand: 'Dell', storage: '512GB'});
        p.$('[name=brand]').value = '';
        p.$('[name=storage]').value = '';
        p.$('[name=ram]').value = '16GB';
        await until(() => !p.$('button[type=submit]').disabled);
        p.$('#recommendation-form').requestSubmit();
        await until(() => p.posts().length === 2);
        assert.deepEqual(p.posts()[1].body.preferences, {ram: '16GB'});
    } finally {
        p.close();
    }
});

test('kết quả của trợ lý AI có nhãn, tóm tắt, lý do riêng từng thẻ và nút Lưu', async () => {
    const p = page({
        response: {
            requestId: 'r2',
            status: 'SUCCESS',
            personalized: true,
            note: 'Dưới đây là 2 mẫu laptop trong tầm ngân sách.',
            items: [
                {
                    offerId: 'o1',
                    productId: '101',
                    productName: 'Laptop A',
                    supplierName: 'CellphoneS',
                    priceSnapshot: '15000000.00',
                    reason: 'Nhẹ. Lưu ý: Chưa rõ pin.',
                },
                {
                    offerId: 'o2',
                    productId: '102',
                    productName: 'Laptop B',
                    supplierName: 'Phong Vũ',
                    priceSnapshot: '18000000.00',
                    reason: 'Pin tốt.',
                },
            ],
        },
    });
    try {
        await settle();
        p.$('#recommendation-form').requestSubmit();
        assert.match(p.$('#recommendation-results').textContent, /Đang tìm lựa chọn phù hợp/);
        assert.equal(p.$('button[type=submit]').textContent, 'Đang tìm…');
        await until(() => p.$('.result-card'));
        assert.equal(p.$('.results-badge').textContent, 'Trợ lý AI chọn · theo hồ sơ sở thích của bạn');
        assert.ok(p.$('.results-source').classList.contains('is-ai'));
        assert.equal(p.$('.results-note').textContent, 'Dưới đây là 2 mẫu laptop trong tầm ngân sách.');
        assert.equal(p.$('.results-reason'), null);
        const cards = p.document.querySelectorAll('.result-card');
        assert.equal(cards[0].querySelector('.result-reason').textContent, 'Nhẹ. Lưu ý: Chưa rõ pin.');
        assert.equal(cards[0].querySelector('[data-favorite]').dataset.favorite, '101');
        assert.equal(cards[1].querySelector('[data-add-cart]').dataset.addCart, 'o2');
        assert.equal(p.$('button[type=submit]').textContent, 'Tìm lựa chọn phù hợp');
    } finally {
        p.close();
    }
});

test('gợi ý theo bộ lọc ghi rõ nguồn và lý do dùng bộ lọc', async () => {
    const p = page({
        response: {
            requestId: 'r3',
            status: 'FALLBACK',
            personalized: false,
            note: 'Trợ lý AI chưa phản hồi kịp nên dưới đây là gợi ý theo bộ lọc.',
            items: [],
        },
    });
    try {
        await settle();
        p.$('#recommendation-form').requestSubmit();
        await until(() => p.$('.results-badge'));
        assert.equal(p.$('.results-badge').textContent, 'Gợi ý theo bộ lọc');
        assert.ok(!p.$('.results-source').classList.contains('is-ai'));
        assert.match(p.$('.results-note').textContent, /chưa phản hồi kịp/);
    } finally {
        p.close();
    }
});
