const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const customer = {id: 'u1', email: 'customer@example.test', role: 'CUSTOMER', trackingOptOut: false};
const chatHtml = `
    <button id="chatbot-toggle" aria-expanded="false">Trợ lý</button>
    <section id="chatbot-panel" hidden>
        <button id="chatbot-close">Đóng</button>
        <div id="chatbot-log"></div>
        <form id="chatbot-form"><input id="chatbot-input"><button type="submit">Gửi</button></form>
    </section>
    <button data-chat-prompt="Laptop văn phòng">Gợi ý 1</button>
    <button data-chat-prompt="SSD 1TB">Gợi ý 2</button>`;

function chatPage() {
    const waiting = [];
    let created = 0;
    const page = load({
        html: chatHtml,
        user: customer,
        route: r => {
            if (r.path === '/api/v1/conversations' && r.method === 'POST') {
                created += 1;
                return json(200, {id: 'c' + created});
            }
            if (r.path.endsWith('/messages') && r.method === 'POST') {
                return new Promise(resolve => {
                    waiting.push(() =>
                        resolve(
                            json(200, [
                                {sender: 'USER', content: r.body.content},
                                {sender: 'ASSISTANT', content: 'Đã trả lời'},
                            ]),
                        ),
                    );
                });
            }
            return undefined;
        },
        scripts: ['chat-view.js', 'chatbot.js'],
    });
    return {...page, waiting, created: () => created, release: () => waiting.shift()?.()};
}

test('bấm liên tiếp hai câu hỏi gợi ý chỉ tạo một hội thoại và một lần gửi', async () => {
    const page = chatPage();
    try {
        await settle();
        const [first, second] = page.document.querySelectorAll('[data-chat-prompt]');
        first.click();
        await until(() => page.waiting.length === 1);
        second.click();
        await settle();
        assert.equal(page.created(), 1);
        assert.equal(page.waiting.length, 1, 'tin thứ hai không được gửi khi tin đầu đang chờ');
        page.release();
        await until(() => page.document.querySelectorAll('.chatbot-message').length === 2);
        const reply = page.document.querySelectorAll('.chatbot-message')[1];
        assert.match(reply.textContent, /Đã trả lời/);
        assert.equal(reply.querySelector('a'), null, 'tin không có details thì không có thẻ hay link sản phẩm');
    } finally {
        page.close();
    }
});

test('chữ gõ thêm trong lúc chờ bot trả lời không bị xóa', async () => {
    const page = chatPage();
    try {
        await settle();
        const input = page.document.getElementById('chatbot-input');
        input.value = 'Câu đầu';
        page.document.getElementById('chatbot-form').requestSubmit();
        await until(() => page.waiting.length === 1);
        input.value = 'Câu tiếp theo đang gõ';
        page.release();
        await until(() => page.document.querySelectorAll('.chatbot-message').length === 2);
        assert.equal(input.value, 'Câu tiếp theo đang gõ');
    } finally {
        page.close();
    }
});

test('ô nhập được xóa sau khi gửi nếu người dùng không gõ thêm', async () => {
    const page = chatPage();
    try {
        await settle();
        const input = page.document.getElementById('chatbot-input');
        input.value = 'Xin chào';
        page.document.getElementById('chatbot-form').requestSubmit();
        await until(() => page.waiting.length === 1);
        page.release();
        await until(() => input.value === '');
    } finally {
        page.close();
    }
});

function pageWithHistory({hold = false, slowHistory = false} = {}) {
    const waiting = [];
    const history = [];
    let created = 0;
    const page = load({
        html: chatHtml.replace(
            '<button id="chatbot-close">',
            '<button id="chatbot-new" hidden>Mới</button><a id="chatbot-expand" href="/assistant">Mở</a>' +
                '<button id="chatbot-close">',
        ),
        user: customer,
        scripts: ['chat-view.js', 'chatbot.js'],
        route: r => {
            if (r.path === '/api/v1/conversations' && r.method === 'GET') return json(200, [{id: 'old'}]);
            if (r.path === '/api/v1/conversations/old/messages' && r.method === 'GET') {
                const reply = json(200, [{sender: 'USER', content: 'Câu hỏi cũ'}]);
                return slowHistory ? new Promise(resolve => history.push(() => resolve(reply))) : reply;
            }
            if (r.path === '/api/v1/conversations' && r.method === 'POST') return json(200, {id: 'new' + ++created});
            if (r.path.endsWith('/messages') && r.method === 'POST') {
                const reply = json(200, [{sender: 'USER', content: r.body.content}]);
                return hold ? new Promise(resolve => waiting.push(() => resolve(reply))) : reply;
            }
            return undefined;
        },
    });
    const $ = id => page.document.getElementById(id);
    const posts = () => page.requests.filter(r => r.method === 'POST' && !r.path.endsWith('/warm-up')).map(r => r.path);
    const warmUps = () => page.requests.filter(r => r.method === 'POST' && r.path.endsWith('/warm-up')).length;
    return {...page, $, posts, warmUps, waiting, history};
}

test('mở khung chat nhờ server đánh thức AI một lần cho cả trang', async () => {
    const page = pageWithHistory();
    try {
        await settle();
        assert.equal(page.warmUps(), 0, 'chưa mở khung chat thì chưa gọi');
        page.$('chatbot-toggle').click();
        await until(() => page.warmUps() === 1);
        page.$('chatbot-toggle').click();
        page.$('chatbot-toggle').click();
        await settle();
        assert.equal(page.warmUps(), 1);
    } finally {
        page.close();
    }
});

test('khách chưa đăng nhập mở khung chat không đánh thức AI', async () => {
    const page = load({html: chatHtml, scripts: ['chat-view.js', 'chatbot.js']});
    try {
        await settle();
        page.document.getElementById('chatbot-toggle').click();
        await settle();
        assert.equal(page.requests.filter(r => r.path.endsWith('/warm-up')).length, 0);
    } finally {
        page.close();
    }
});

test('nút "Mới" bắt đầu hội thoại mới thay vì gửi tiếp vào hội thoại cũ', async () => {
    const page = pageWithHistory();
    try {
        await settle();
        assert.equal(page.$('chatbot-new').hidden, false, 'người đã đăng nhập phải thấy nút');
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Câu hỏi cũ'));
        page.$('chatbot-new').click();
        assert.doesNotMatch(page.$('chatbot-log').textContent, /Câu hỏi cũ/);
        assert.match(page.$('chatbot-log').textContent, /Cuộc trò chuyện mới/);
        page.$('chatbot-input').value = 'Tìm SSD';
        page.$('chatbot-form').requestSubmit();
        await until(() => page.posts().length === 2);
        assert.deepEqual(page.posts(), ['/api/v1/conversations', '/api/v1/conversations/new1/messages']);
    } finally {
        page.close();
    }
});

test('đóng rồi mở lại khung sau khi bấm "Mới" không tự quay về hội thoại cũ', async () => {
    const page = pageWithHistory();
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Câu hỏi cũ'));
        page.$('chatbot-new').click();
        page.$('chatbot-toggle').click();
        page.$('chatbot-toggle').click();
        await settle();
        assert.doesNotMatch(page.$('chatbot-log').textContent, /Câu hỏi cũ/);
    } finally {
        page.close();
    }
});

test('bấm "Mới" ngay khi vừa mở khung (lịch sử chưa tải xong) vẫn giữ hội thoại mới', async () => {
    const page = pageWithHistory();
    try {
        await settle();
        page.$('chatbot-toggle').click();
        page.$('chatbot-new').click();
        await settle();
        assert.doesNotMatch(page.$('chatbot-log').textContent, /Câu hỏi cũ/);
        page.$('chatbot-input').value = 'Xin chào';
        page.$('chatbot-form').requestSubmit();
        await until(() => page.posts().length === 2);
        assert.equal(page.posts()[0], '/api/v1/conversations');
    } finally {
        page.close();
    }
});

test('bấm "Mới" khi tin nhắn cũ đang tải: tin cũ không hiện lại trong hội thoại mới', async () => {
    const page = pageWithHistory({slowHistory: true});
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await until(() => page.history.length === 1);
        page.$('chatbot-new').click();
        page.history.shift()();
        await settle();
        assert.doesNotMatch(page.$('chatbot-log').textContent, /Câu hỏi cũ/);
        assert.match(page.$('chatbot-log').textContent, /Cuộc trò chuyện mới/);
    } finally {
        page.close();
    }
});

test('không bấm "Mới" được khi đang chờ trả lời', async () => {
    const page = pageWithHistory({hold: true});
    try {
        await settle();
        page.$('chatbot-new').click();
        page.$('chatbot-input').value = 'Câu đầu';
        page.$('chatbot-form').requestSubmit();
        await until(() => page.waiting.length === 1);
        assert.equal(page.$('chatbot-new').disabled, true);
        page.waiting.shift()();
        await until(() => !page.$('chatbot-new').disabled);
    } finally {
        page.close();
    }
});

test('khách chưa đăng nhập không thấy nút "Mới"', async () => {
    const page = load({
        html: chatHtml.replace(
            '<button id="chatbot-close">',
            '<button id="chatbot-new">Mới</button><button id="chatbot-close">',
        ),
        scripts: ['chat-view.js', 'chatbot.js'],
    });
    try {
        await settle();
        assert.equal(page.document.getElementById('chatbot-new').hidden, true);
    } finally {
        page.close();
    }
});

test('nút mở toàn trang mang theo hội thoại đang xem; cuộc trò chuyện mới thì mở trang trống', async () => {
    const page = pageWithHistory();
    try {
        await settle();
        const expand = page.$('chatbot-expand');
        // jsdom không chuyển trang khi bấm link; chặn mặc định để test chỉ đọc href đã đổi.
        expand.addEventListener('click', event => event.preventDefault());
        await page.window.storeOpenConversation('old');
        expand.click();
        assert.equal(expand.getAttribute('href'), '/assistant?c=old');
        page.$('chatbot-new').click();
        expand.click();
        assert.equal(expand.getAttribute('href'), '/assistant');
    } finally {
        page.close();
    }
});

test('chuyển sang hội thoại khác khi đang chờ trả lời: câu trả lời muộn không vẽ đè', async () => {
    const page = pageWithHistory({hold: true});
    try {
        await settle();
        page.$('chatbot-new').click();
        page.$('chatbot-input').value = 'Câu cho hội thoại mới';
        page.$('chatbot-form').requestSubmit();
        await until(() => page.waiting.length === 1);
        await page.window.storeOpenConversation('old');
        assert.match(page.$('chatbot-log').textContent, /Câu hỏi cũ/);
        page.waiting.shift()();
        await until(() => !page.$('chatbot-new').disabled);
        assert.match(page.$('chatbot-log').textContent, /Câu hỏi cũ/);
        assert.doesNotMatch(page.$('chatbot-log').textContent, /Câu cho hội thoại mới/);
    } finally {
        page.close();
    }
});

test('bấm "Mới" ngay sau khi trả lời về: vẫn nhận câu trả lời của hội thoại đang mở', async () => {
    const page = pageWithHistory({hold: true});
    try {
        await settle();
        page.$('chatbot-new').click();
        page.$('chatbot-input').value = 'Xin chào';
        page.$('chatbot-form').requestSubmit();
        await until(() => page.waiting.length === 1);
        page.waiting.shift()();
        await until(() => !page.document.querySelector('.chatbot-pending'));
        assert.match(page.$('chatbot-log').textContent, /Xin chào/);
        assert.equal(page.$('chatbot-input').value, '');
    } finally {
        page.close();
    }
});

test('trong lúc chờ AI: hiện ngay câu vừa hỏi và dòng đang xử lý, có trả lời thì dòng chờ biến mất', async () => {
    const page = chatPage();
    try {
        await settle();
        page.document.getElementById('chatbot-input').value = 'Laptop văn phòng';
        page.document.getElementById('chatbot-form').requestSubmit();
        await until(() => page.waiting.length === 1);
        assert.match(page.document.getElementById('chatbot-log').textContent, /Laptop văn phòng/);
        assert.ok(page.document.querySelector('.chatbot-pending'), 'có dòng đang xử lý');
        page.release();
        await until(() => !page.document.querySelector('.chatbot-pending'));
        assert.equal(page.document.querySelectorAll('.chatbot-message').length, 2);
    } finally {
        page.close();
    }
});

test('câu trả lời AI: in đậm, các bước đã làm và thẻ sản phẩm của Smart Store; không chèn HTML lạ', async () => {
    const page = load({
        html: chatHtml,
        user: customer,
        route: r => {
            if (r.path === '/api/v1/conversations' && r.method === 'POST') return json(200, {id: 'c1'});
            if (r.path.endsWith('/messages') && r.method === 'POST') {
                return json(200, [
                    {sender: 'USER', content: r.body.content},
                    {
                        sender: 'ASSISTANT',
                        content: 'Gợi ý **Laptop A**\n<img src=x onerror="window.hacked=1">',
                        products: [],
                        details: {
                            status: 'recommended',
                            steps: ['Đã cập nhật yêu cầu', 'Đã tổng hợp câu trả lời'],
                            hiddenCount: 1,
                            products: [
                                {
                                    name: 'Laptop B',
                                    price: 12190000,
                                    specs: [],
                                    reason: 'Nhẹ, đủ RAM',
                                    limitations: ['Hãng ít phổ biến'],
                                    productId: '55792',
                                    store: {
                                        productId: '55792',
                                        name: 'Laptop B <b>x</b>',
                                        bestOffer: {
                                            id: '30570',
                                            price: '12190000',
                                            supplierId: '7',
                                            supplierName: 'Shop A',
                                        },
                                    },
                                },
                            ],
                        },
                    },
                ]);
            }
            return undefined;
        },
        scripts: ['chat-view.js', 'chatbot.js'],
    });
    try {
        await settle();
        page.document.getElementById('chatbot-input').value = 'Laptop dưới 20 triệu';
        page.document.getElementById('chatbot-form').requestSubmit();
        await until(() => page.document.querySelector('.chatbot-cards'));
        const answer = page.document.querySelectorAll('.chatbot-message')[1];
        assert.equal(answer.querySelector('.chatbot-text strong').textContent, 'Laptop A');
        assert.equal(answer.querySelector('img'), null);
        assert.equal(answer.querySelector('b'), null);
        assert.match(answer.textContent, /<img src=x/);
        assert.equal(page.window.hacked, undefined);
        assert.deepEqual(
            [...answer.querySelectorAll('.chatbot-steps li')].map(li => li.textContent),
            ['Đã cập nhật yêu cầu', 'Đã tổng hợp câu trả lời'],
        );
        assert.equal(answer.querySelector('.chatbot-cards-title').textContent, 'Sản phẩm gợi ý (1)');
        const cards = answer.querySelectorAll('.chatbot-card');
        assert.equal(cards.length, 1);
        const card = cards[0];
        assert.equal(card.querySelector('.chatbot-product-name').getAttribute('href'), '/products/55792');
        assert.equal(card.querySelector('.chatbot-supplier a').getAttribute('href'), '/suppliers/7');
        assert.equal(card.querySelector('[data-favorite]').dataset.favorite, '55792');
        assert.equal(card.querySelector('[data-add-cart]').dataset.addCart, '30570', 'giỏ nhận giá đang hiện');
        assert.match(card.querySelector('.chatbot-actions').textContent, /LưuThêm vào giỏ/);
        assert.match(card.textContent, /Vì sao: Nhẹ, đủ RAMLưu ý: Hãng ít phổ biến/);
        assert.equal(
            answer.querySelector('.chatbot-hidden-note').textContent,
            '1 sản phẩm trợ lý nhắc đến hiện không có trên Smart Store nên không hiển thị.',
        );
        assert.ok(page.document.getElementById('chatbot-panel').classList.contains('has-cards'), 'khung chat mở rộng');
    } finally {
        page.close();
    }
});

// Trang chat có sẵn một câu trả lời của AI (đọc lại lịch sử hội thoại "c1").
async function answered(details) {
    const page = load({
        html: chatHtml,
        user: customer,
        scripts: ['chat-view.js', 'chatbot.js'],
        route: r => {
            if (r.path === '/api/v1/conversations' && r.method === 'GET') return json(200, [{id: 'c1'}]);
            if (r.path === '/api/v1/conversations/c1/messages') {
                return json(200, [
                    {sender: 'USER', content: 'Laptop', createdAt: '2026-12-20T00:00:00Z'},
                    {sender: 'ASSISTANT', content: 'Trả lời', details},
                ]);
            }
            return undefined;
        },
    });
    await settle();
    page.document.getElementById('chatbot-toggle').click();
    await until(() => page.document.querySelectorAll('.chatbot-message').length === 2);
    return page;
}

const stale = {state: 'stale', label: 'Dữ liệu cũ · 5 ngày', detail: 'Giá đã được ghi nhận từ 5 ngày trước.'};

test('thẻ gợi ý: tên, ảnh, nơi bán, giá tốt nhất, cấu hình của Smart Store; nhà bán mở trang nhà bán', async () => {
    const page = await answered({
        status: 'recommended',
        products: [
            {
                name: 'Tên AI ghi',
                price: '1',
                specs: ['RAM 8 GB'],
                reason: 'Nhẹ',
                productId: '10',
                store: {
                    productId: '12',
                    name: 'Dell Latitude 7420 (16GB / 512GB)',
                    brand: 'Dell',
                    imageUrl: '/img/a.jpg',
                    specs: ['Core i5-1145G7', 'RAM 16 GB'],
                    retailerCount: 3,
                    bestOffer: {
                        id: '21',
                        price: '24990000.00',
                        supplierId: '3',
                        supplierName: 'Phong Vũ',
                        displayUnit: false,
                        freshness: stale,
                    },
                },
            },
        ],
    });
    try {
        const card = page.document.querySelector('.chatbot-card');
        const link = card.querySelector('.chatbot-product-name');
        assert.equal(link.textContent, 'Dell Latitude 7420 (16GB / 512GB)');
        assert.equal(link.getAttribute('href'), '/products/12');
        assert.equal(card.querySelector('img.chatbot-thumb').getAttribute('src'), '/img/a.jpg');
        assert.equal(card.querySelector('.chatbot-card-body > small').textContent, 'Dell · 3 nơi bán');
        const price = card.querySelector('.chatbot-card-price');
        assert.equal(price.querySelector('strong').textContent, '24.990.000 ₫', 'giá tốt nhất như trang chi tiết');
        const supplier = price.querySelector('.chatbot-supplier');
        assert.equal(supplier.textContent, 'tại Phong Vũ');
        assert.equal(supplier.querySelector('a').getAttribute('href'), '/suppliers/3');
        assert.equal(price.querySelector('.data-freshness.stale').title, stale.detail);
        assert.equal(price.querySelectorAll('strong').length, 1, 'mỗi thẻ chỉ một giá');
        assert.deepEqual(
            [...card.querySelectorAll('.chatbot-card-specs li')].map(li => li.textContent),
            ['Core i5-1145G7', 'RAM 16 GB'],
        );
        assert.match(card.textContent, /Vì sao: Nhẹ/);
        assert.equal(card.querySelector('[data-favorite]').dataset.favorite, '12');
        assert.equal(card.querySelector('[data-add-cart]').dataset.addCart, '21', 'giỏ nhận chào bán đang hiện');
    } finally {
        page.close();
    }
});

test('chưa có giá: "Liên hệ nhà bán", không có nút giỏ; máy trưng bày có nhãn', async () => {
    const page = await answered({
        status: 'recommended',
        products: [
            {
                name: 'A',
                productId: '10',
                store: {
                    productId: '10',
                    name: 'A',
                    retailerCount: 2,
                    bestOffer: {id: '20', price: null, supplierId: '1', supplierName: 'Shop A'},
                },
            },
            {
                name: 'B',
                productId: '13',
                store: {
                    productId: '13',
                    name: 'B',
                    retailerCount: 1,
                    bestOffer: {id: '30', price: '7000000', supplierId: '2', supplierName: 'Shop C', displayUnit: true},
                },
            },
            {name: 'C', productId: '14', store: {productId: '14', name: 'C', retailerCount: 0, bestOffer: null}},
        ],
    });
    try {
        const [unpriced, display, none] = page.document.querySelectorAll('.chatbot-card');
        const price = unpriced.querySelector('.chatbot-card-price');
        assert.equal(price.querySelector('strong').textContent, 'Liên hệ nhà bán');
        assert.equal(price.querySelector('.chatbot-supplier').textContent, 'tại Shop A');
        assert.ok(unpriced.querySelector('[data-favorite]'));
        assert.equal(unpriced.querySelector('[data-add-cart]'), null);

        const other = display.querySelector('.chatbot-card-price');
        assert.equal(other.querySelector('strong').textContent, '7.000.000 ₫');
        assert.ok(other.querySelector('.tag.display-unit'));
        assert.equal(display.querySelector('[data-add-cart]').dataset.addCart, '30');

        assert.equal(none.querySelector('.chatbot-card-price').textContent, 'Liên hệ nhà bán');
        assert.equal(none.querySelector('[data-add-cart]'), null);
    } finally {
        page.close();
    }
});

test('chưa đọc được catalog: không hiện giá, thông số của AI; tìm theo tên, không có nút', async () => {
    const page = await answered({
        status: 'recommended',
        products: [{name: 'Laptop A 16GB', brand: 'A', price: 18299000, specs: ['RAM 16 GB'], productId: '10'}],
    });
    try {
        const card = page.document.querySelector('.chatbot-card');
        assert.equal(card.querySelector('a').getAttribute('href'), '/products?q=Laptop%20A%2016GB');
        assert.equal(card.querySelector('.chatbot-card-price'), null);
        assert.doesNotMatch(card.textContent, /18\.299\.000|RAM 16 GB/, 'giá và thông số chỉ lấy từ Smart Store');
        assert.match(card.querySelector('.chatbot-external').textContent, /Chưa đọc được giá và thông số/);
        assert.equal(card.querySelector('.chatbot-actions'), null);
    } finally {
        page.close();
    }
});

test('trạng thái của AI: hỏi thêm, không khớp, nguồn lỗi thì không có thẻ; thiếu dữ liệu thì ghi chú trước thẻ', async () => {
    const products = [{name: 'A', price: '1000000', specs: [], productId: '1', store: {productId: '1', name: 'A'}}];
    for (const [status, note, caption] of [
        ['clarification_needed', null, null],
        ['source_unavailable', null, null],
        ['no_match', /Chưa có sản phẩm trên Smart Store đáp ứng các điều kiện/, null],
        ['insufficient_evidence', /Dữ liệu hiện có chưa đủ/, 'Sản phẩm tham khảo (1)'],
        ['recommended', null, 'Sản phẩm gợi ý (1)'],
        [undefined, null, 'Sản phẩm gợi ý (1)'],
    ]) {
        const page = await answered({status, steps: ['Đã tìm'], products});
        try {
            const answer = page.document.querySelectorAll('.chatbot-message')[1];
            assert.ok(answer.querySelector('.chatbot-steps'), status + ': vẫn có các bước');
            assert.equal(answer.querySelector('.chatbot-cards-title')?.textContent ?? null, caption, status);
            const shown = answer.querySelector('.chatbot-status-note');
            if (note) assert.match(shown.textContent, note);
            else assert.equal(shown, null, status);
        } finally {
            page.close();
        }
    }
});

test('mọi sản phẩm AI gợi ý đều không có trên Smart Store: chỉ ghi một dòng', async () => {
    const page = await answered({status: 'recommended', products: [], hiddenCount: 2});
    try {
        const answer = page.document.querySelectorAll('.chatbot-message')[1];
        assert.equal(answer.querySelector('.chatbot-cards'), null);
        assert.match(answer.querySelector('.chatbot-hidden-note').textContent, /^2 sản phẩm trợ lý nhắc đến/);
    } finally {
        page.close();
    }
});

// Server giả của hội thoại "c1": chưa hỏi → đang chờ (chỉ có câu hỏi) → đã trả lời. Trang đã gửi câu hỏi từ trước
// (asked) thì GET tự có câu trả lời sau `answeredAfterPolls` lần hỏi lại.
function waitingPage({saved = null, asked = true, sentAgoMs = 1000, answeredAfterPolls = 2} = {}) {
    let polls = 0;
    const state = {asked, answered: false};
    const posts = [];
    const question = () => ({
        sender: 'USER',
        content: 'Laptop đồ hoạ 50 triệu',
        createdAt: new Date(Date.now() - sentAgoMs).toISOString(),
    });
    const answer = {sender: 'ASSISTANT', content: 'Có 2 mẫu phù hợp.'};
    const page = load({
        html: chatHtml,
        user: customer,
        scripts: ['chat-view.js', 'chatbot.js'],
        before: window => {
            window.storeChatPollMs = 10;
            if (saved) window.sessionStorage.setItem('smart-store-chat-pending', JSON.stringify(saved));
        },
        route: r => {
            if (r.path === '/api/v1/conversations' && r.method === 'GET') return json(200, [{id: 'c1'}]);
            if (r.path === '/api/v1/conversations' && r.method === 'POST') return json(200, {id: 'c1'});
            if (r.path === '/api/v1/conversations/c1/messages' && r.method === 'POST') {
                state.asked = true;
                return new Promise(resolve =>
                    posts.push(() => {
                        state.answered = true;
                        resolve(json(200, [question(), answer]));
                    }),
                );
            }
            if (r.path === '/api/v1/conversations/c1/messages') {
                polls += 1;
                if (state.asked && !posts.length && polls > answeredAfterPolls) state.answered = true;
                if (!state.asked) return json(200, []);
                return json(200, state.answered ? [question(), answer] : [question()]);
            }
            return undefined;
        },
    });
    const $ = id => page.document.getElementById(id);
    return {...page, $, posts, polls: () => polls};
}

test('đóng khung chat khi đang chờ: mở lại vẫn thấy dòng chờ, trả lời về lúc đang ẩn thì báo trên nút Trợ lý', async () => {
    const page = waitingPage({asked: false, answeredAfterPolls: 99});
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await settle();
        page.$('chatbot-input').value = 'Laptop đồ hoạ 50 triệu';
        page.$('chatbot-form').requestSubmit();
        await until(() => page.posts.length === 1);
        page.$('chatbot-close').click();
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Laptop đồ hoạ 50 triệu'));
        await settle();
        assert.ok(
            page.$('chatbot-log').querySelector('.chatbot-pending'),
            'mở lại vẫn hiện "Trợ lý đang tìm sản phẩm…"',
        );
        page.$('chatbot-close').click();
        page.posts[0]();
        await until(() => page.$('chatbot-toggle').classList.contains('has-reply'));
        assert.match(page.document.getElementById('toast').textContent, /Trợ lý đã trả lời/);
        assert.equal(page.window.sessionStorage.getItem('smart-store-chat-pending'), null);
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Có 2 mẫu phù hợp.'));
        await settle();
        assert.equal(page.$('chatbot-toggle').classList.contains('has-reply'), false);
        assert.equal(page.$('chatbot-log').querySelector('.chatbot-pending'), null);
    } finally {
        page.close();
    }
});

test('chuyển trang khi đang chờ: trang mới tự hỏi lại server và báo khi có trả lời', async () => {
    const page = waitingPage({saved: {conversation: 'c1', started: Date.now() - 5000}});
    try {
        await until(() => page.$('chatbot-toggle').classList.contains('has-reply'));
        assert.ok(page.polls() >= 3);
        assert.equal(page.window.sessionStorage.getItem('smart-store-chat-pending'), null);
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Có 2 mẫu phù hợp.'));
        await settle();
        assert.equal(page.$('chatbot-toggle').classList.contains('has-reply'), false);
    } finally {
        page.close();
    }
});

test('mở khung chat thấy câu hỏi vừa gửi chưa có trả lời: hiện dòng chờ rồi tự cập nhật', async () => {
    const page = waitingPage({sentAgoMs: 20_000, answeredAfterPolls: 3});
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').querySelector('.chatbot-pending'));
        assert.match(
            page.$('chatbot-log').querySelector('.chatbot-pending').textContent,
            /đang tìm sản phẩm… 2\d giây/,
        );
        await until(() => page.$('chatbot-log').textContent.includes('Có 2 mẫu phù hợp.'));
        assert.equal(page.$('chatbot-log').querySelector('.chatbot-pending'), null);
        assert.equal(
            page.$('chatbot-toggle').classList.contains('has-reply'),
            false,
            'khung đang mở thì không cần báo',
        );
    } finally {
        page.close();
    }
});

test('câu hỏi đã gửi quá lâu (trên 10 phút) không bị coi là đang chờ, có nút Gửi lại', async () => {
    const page = waitingPage({sentAgoMs: 11 * 60 * 1000, answeredAfterPolls: 99});
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Laptop đồ hoạ 50 triệu'));
        await settle();
        assert.equal(page.$('chatbot-log').querySelector('.chatbot-pending'), null);
        assert.equal(page.polls(), 1);
        assert.match(page.$('chatbot-log').querySelector('.chatbot-retry').textContent, /Chưa nhận được.*Gửi lại/);
    } finally {
        page.close();
    }
});

/** Khung chat có sẵn hội thoại c1; `reply(content, n)` quyết định phản hồi của lần POST thứ n. */
function retryPage(reply) {
    const history = [];
    let posts = 0;
    const page = load({
        html: chatHtml,
        user: customer,
        scripts: ['chat-view.js', 'chatbot.js'],
        before: window => {
            window.storeChatPollMs = 10;
        },
        route: r => {
            if (r.path === '/api/v1/conversations' && r.method === 'GET') return json(200, [{id: 'c1'}]);
            if (r.path === '/api/v1/conversations/c1/messages' && r.method === 'POST') {
                posts += 1;
                return reply(r.body.content, posts, history);
            }
            if (r.path === '/api/v1/conversations/c1/messages') return json(200, history);
            return undefined;
        },
    });
    const $ = id => page.document.getElementById(id);
    const ask = async text => {
        $('chatbot-input').value = text;
        $('chatbot-form').requestSubmit();
    };
    return {...page, $, ask, posts: () => posts, history};
}
const failed = {
    sender: 'ASSISTANT',
    content: 'Trợ lý chưa trả lời được câu này. Bạn gửi lại câu hỏi nhé.',
    failed: true,
};

test('trợ lý trả lời lỗi: hiện nút Gửi lại, bấm thì gửi lại đúng câu hỏi', async () => {
    const page = retryPage((content, n, history) => {
        history.push({sender: 'USER', content}, n === 1 ? failed : {sender: 'ASSISTANT', content: 'Có 2 mẫu.'});
        return json(200, [...history]);
    });
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await settle();
        await page.ask('Laptop văn phòng');
        await until(() => page.$('chatbot-log').querySelector('.chatbot-retry-button'));
        page.$('chatbot-log').querySelector('.chatbot-retry-button').click();
        await until(() => page.$('chatbot-log').textContent.includes('Có 2 mẫu.'));
        assert.equal(page.posts(), 2);
        assert.deepEqual(
            page.history.filter(m => m.sender === 'USER').map(m => m.content),
            ['Laptop văn phòng', 'Laptop văn phòng'],
        );
        assert.equal(page.$('chatbot-log').querySelector('.chatbot-retry'), null, 'đã có trả lời thì không còn nút');
    } finally {
        page.close();
    }
});

test('request gửi bị lỗi máy chủ (502/504): vẫn chờ và hiện câu trả lời server lưu sau đó', async () => {
    const page = retryPage((content, n, history) => {
        history.push({sender: 'USER', content, createdAt: new Date().toISOString()});
        setTimeout(() => history.push({sender: 'ASSISTANT', content: 'Trả lời đến muộn.'}), 30);
        return json(504, {message: 'Gateway Timeout'});
    });
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await settle();
        await page.ask('Laptop đồ hoạ');
        await until(() => page.$('chatbot-log').textContent.includes('Trả lời đến muộn.'));
        assert.equal(page.$('chatbot-log').querySelector('.chatbot-pending'), null);
        assert.equal(page.posts(), 1);
    } finally {
        page.close();
    }
});

test('đang chờ trả lời thì gửi câu khác hay bấm câu gợi ý không gửi thêm request', async () => {
    const page = waitingPage({
        saved: {conversation: 'c1', started: Date.now() - 1000},
        answeredAfterPolls: 99,
    });
    try {
        await settle();
        page.$('chatbot-input').value = 'Câu chen ngang';
        page.$('chatbot-form').requestSubmit();
        page.document.querySelector('[data-chat-prompt]').click();
        await settle();
        assert.equal(page.posts.length, 0);
        assert.equal(page.$('chatbot-input').value, 'Laptop văn phòng', 'giữ lại chữ để gửi sau');
    } finally {
        page.close();
    }
});
