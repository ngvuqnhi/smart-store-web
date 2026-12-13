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
                                {sender: 'ASSISTANT', content: 'Trả lời mẫu', products: [{id: 'p1', name: 'Laptop'}]},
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
        const link = page.document.querySelector('#chatbot-log a');
        assert.equal(link.getAttribute('href'), '/products/p1');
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
    const posts = () => page.requests.filter(r => r.method === 'POST').map(r => r.path);
    return {...page, $, posts, waiting, history};
}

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

test('câu trả lời AI: in đậm, các bước đã làm và bảng sản phẩm tìm theo tên; không chèn HTML lạ', async () => {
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
                            products: [
                                {
                                    name: 'Laptop B',
                                    price: 12190000,
                                    availability: 'IN_STOCK',
                                    specs: [],
                                    productId: '55792',
                                    offerId: '30569',
                                },
                                {
                                    name: 'Laptop A 16GB',
                                    price: 18299000,
                                    availability: 'IN_STOCK',
                                    specs: ['RAM 16 GB', '14 inch'],
                                    reason: 'Nhẹ, đủ RAM',
                                    limitations: ['Hãng ít phổ biến'],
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
        await until(() => page.document.querySelector('.chatbot-table'));
        const answer = page.document.querySelectorAll('.chatbot-message')[1];
        assert.equal(answer.querySelector('.chatbot-text strong').textContent, 'Laptop A');
        assert.equal(answer.querySelector('img'), null);
        assert.match(answer.textContent, /<img src=x/);
        assert.equal(page.window.hacked, undefined);
        assert.deepEqual(
            [...answer.querySelectorAll('.chatbot-steps li')].map(li => li.textContent),
            ['Đã cập nhật yêu cầu', 'Đã tổng hợp câu trả lời'],
        );
        const table = answer.querySelector('.chatbot-table');
        assert.deepEqual(
            [...table.querySelectorAll('thead th')].map(th => th.textContent),
            ['Sản phẩm', 'Giá', 'Cấu hình'],
        );
        const [linkedRow, row] = table.querySelectorAll('.chatbot-row');
        assert.equal(linkedRow.querySelector('a').getAttribute('href'), '/products/55792');
        const linkedActions = linkedRow.nextElementSibling.querySelector('.chatbot-actions');
        assert.equal(linkedActions.querySelector('[data-favorite]').dataset.favorite, '55792');
        assert.equal(linkedActions.querySelector('[data-add-cart]').dataset.addCart, '30569');
        assert.match(linkedActions.textContent, /LưuThêm vào giỏ/);
        assert.equal(
            row.nextElementSibling.querySelector('.chatbot-actions'),
            null,
            'chưa khớp catalog thì không có nút',
        );
        assert.match(row.querySelector('.chatbot-cell-price').textContent, /18\.299\.000 ₫Còn hàng/);
        assert.deepEqual(
            [...row.querySelectorAll('.chatbot-cell-specs span')].map(span => span.textContent),
            ['RAM 16 GB', '14 inch'],
        );
        assert.match(row.nextElementSibling.textContent, /Vì sao: Nhẹ, đủ RAMLưu ý: Hãng ít phổ biến/);
        assert.equal(row.querySelector('a').getAttribute('href'), '/products?q=Laptop%20A%2016GB');
        assert.ok(page.document.getElementById('chatbot-panel').classList.contains('has-table'), 'khung chat mở rộng');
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

test('câu hỏi đã gửi quá lâu (trên 5 phút) không bị coi là đang chờ', async () => {
    const page = waitingPage({sentAgoMs: 6 * 60 * 1000, answeredAfterPolls: 99});
    try {
        await settle();
        page.$('chatbot-toggle').click();
        await until(() => page.$('chatbot-log').textContent.includes('Laptop đồ hoạ 50 triệu'));
        await settle();
        assert.equal(page.$('chatbot-log').querySelector('.chatbot-pending'), null);
        assert.equal(page.polls(), 1);
    } finally {
        page.close();
    }
});
