const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle, templateMain} = require('./browser.cjs');

const customer = {id: 'u1', email: 'customer@example.test', role: 'CUSTOMER', trackingOptOut: false};
const html = templateMain('assistant/index.html');
const at = minutesAgo => new Date(Date.now() - minutesAgo * 60000).toISOString();

/**
 * Trang /assistant với server giả: `conversations` là cột lịch sử, `messages[id]` là tin của từng hội thoại. POST tin
 * nhắn được giữ lại tới khi test gọi release(), để kiểm tra trạng thái đang chờ.
 */
function assistantPage({
    url = 'http://localhost/assistant',
    user = customer,
    conversations = [],
    messages = {},
    saved,
}) {
    const held = [];
    let created = 0;
    const page = load({
        html,
        url,
        user,
        scripts: ['chat-view.js', 'assistant.js'],
        before: window => {
            window.storeChatPollMs = 10;
            if (saved) window.sessionStorage.setItem('smart-store-chat-pending', JSON.stringify(saved));
        },
        route: r => {
            const path = r.path.split('?')[0];
            if (path === '/api/v1/conversations' && r.method === 'GET') return json(200, conversations);
            if (path === '/api/v1/conversations' && r.method === 'POST') {
                created += 1;
                return json(200, {id: 'new' + created});
            }
            const match = path.match(/^\/api\/v1\/conversations\/([^/]+)\/messages$/);
            if (match && r.method === 'POST') {
                const id = match[1];
                return new Promise(resolve =>
                    held.push(() => {
                        messages[id] = [
                            ...(messages[id] || []),
                            {sender: 'USER', content: r.body.content, createdAt: at(0)},
                            {
                                sender: 'ASSISTANT',
                                content: 'Có **2 mẫu** hợp với bạn.',
                                details: {
                                    steps: ['Đã tìm trong catalog'],
                                    products: [
                                        {
                                            name: 'Laptop A',
                                            price: 18990000,
                                            productId: '101',
                                            store: {
                                                productId: '101',
                                                name: 'Laptop A',
                                                bestOffer: {id: '9', price: '18990000', supplierName: 'Shop A'},
                                            },
                                        },
                                    ],
                                },
                            },
                        ];
                        resolve(json(200, messages[id]));
                    }),
                );
            }
            if (match) return messages[match[1]] ? json(200, messages[match[1]]) : json(404, {message: 'Không thấy'});
            return undefined;
        },
    });
    const navigated = [];
    page.window.storeApi.navigate = target => navigated.push(target);
    const $ = id => page.document.getElementById(id);
    const rows = () => [...page.document.querySelectorAll('#assistant-log .chatbot-message')];
    const history = () =>
        [...page.document.querySelectorAll('.assistant-history-link')].map(link => ({
            title: link.querySelector('.assistant-history-title').textContent,
            href: link.getAttribute('href'),
            active: link.classList.contains('is-active'),
        }));
    return {...page, $, rows, history, navigated, release: () => held.shift()?.(), held};
}

test('trang trợ lý: lịch sử bên trái, màn hình chào khi chưa chọn hội thoại, bấm lịch sử thì mở đúng hội thoại', async () => {
    const page = assistantPage({
        conversations: [
            {id: 'c1', title: 'Laptop cho sinh viên', updated_at: at(5)},
            {id: 'c2', title: 'Màn hình lập trình', updated_at: at(60)},
        ],
        messages: {
            c2: [
                {sender: 'USER', content: 'Màn hình 27 inch?', createdAt: at(60)},
                {sender: 'ASSISTANT', content: 'Bạn xem mẫu này. *Lưu ý:* giá 2 * 3 triệu.'},
            ],
        },
    });
    try {
        await until(() => page.history().length === 2);
        assert.equal(
            page.requests.filter(r => r.method === 'POST' && r.path === '/api/v1/conversations/warm-up').length,
            1,
            'mở trang thì nhờ server đánh thức AI',
        );
        assert.equal(page.$('assistant-welcome').hidden, false);
        assert.equal(page.$('assistant-log').hidden, true);
        assert.deepEqual(
            page.history().map(item => item.href),
            ['/assistant?c=c1', '/assistant?c=c2'],
        );
        page.document.querySelectorAll('.assistant-history-link')[1].click();
        await until(() => page.rows().length === 2);
        assert.equal(page.window.location.search, '?c=c2', 'URL ghi hội thoại đang mở');
        assert.equal(page.$('assistant-title').textContent, 'Màn hình lập trình');
        assert.equal(page.$('assistant-welcome').hidden, true);
        assert.deepEqual(
            page.history().map(item => item.active),
            [false, true],
        );
        const answer = page.rows()[1].querySelector('.chatbot-text');
        assert.equal(answer.querySelector('em').textContent, 'Lưu ý:', '*chữ* là in nghiêng');
        assert.equal(answer.textContent, 'Bạn xem mẫu này. Lưu ý: giá 2 * 3 triệu.', 'dấu * đứng riêng giữ nguyên');
    } finally {
        page.close();
    }
});

test('gửi câu đầu tiên: tạo hội thoại, hiện đang chờ, câu trả lời có thẻ sản phẩm, hội thoại lên đầu lịch sử', async () => {
    const page = assistantPage({conversations: [{id: 'c1', title: 'Cũ', updated_at: at(5)}]});
    try {
        await until(() => page.history().length === 1);
        const input = page.$('assistant-input');
        input.value = 'Laptop dưới 20 triệu cho sinh viên';
        page.$('assistant-form').requestSubmit();
        await until(() => page.held.length === 1);
        assert.equal(page.rows()[0].textContent, 'BạnLaptop dưới 20 triệu cho sinh viên');
        assert.match(page.document.querySelector('.chatbot-pending').textContent, /Trợ lý đang tìm sản phẩm/);
        assert.equal(input.value, '', 'ô nhập xoá ngay khi gửi');
        assert.equal(page.$('assistant-form').querySelector('button').disabled, true);
        assert.deepEqual(page.history()[0], {
            title: 'Laptop dưới 20 triệu cho sinh viên',
            href: '/assistant?c=new1',
            active: true,
        });
        assert.equal(page.window.location.search, '?c=new1');
        assert.ok(page.document.querySelector('.assistant-history-link').classList.contains('is-pending'));
        page.release();
        await until(() => page.document.querySelector('#assistant-log .chatbot-cards'));
        assert.equal(page.document.querySelector('.chatbot-pending'), null);
        assert.equal(page.rows()[1].querySelector('.chatbot-text strong').textContent, '2 mẫu');
        assert.equal(page.document.querySelector('[data-add-cart]').dataset.addCart, '9');
        assert.equal(page.$('assistant-form').querySelector('button').disabled, false);
        assert.equal(page.window.sessionStorage.getItem('smart-store-chat-pending'), null);
    } finally {
        page.close();
    }
});

test('Enter gửi câu hỏi; Shift + Enter và lúc bộ gõ tiếng Việt đang ghép chữ thì không gửi', async () => {
    const page = assistantPage({});
    try {
        await settle();
        const input = page.$('assistant-input');
        const press = init =>
            input.dispatchEvent(new page.window.KeyboardEvent('keydown', {key: 'Enter', bubbles: true, ...init}));
        input.value = 'Điện thoại pin trâu';
        press({shiftKey: true});
        press({isComposing: true});
        await settle();
        assert.equal(page.held.length, 0);
        press({});
        await until(() => page.held.length === 1);
        page.release();
        await until(() => page.rows().length === 2);
    } finally {
        page.close();
    }
});

test('mở link ?c= của hội thoại đang chờ: hiện đang chờ, hỏi lại server tới khi có câu trả lời', async () => {
    let polls = 0;
    const messages = {c3: [{sender: 'USER', content: 'Tai nghe chống ồn?', createdAt: at(0.2)}]};
    const page = assistantPage({
        url: 'http://localhost/assistant?c=c3',
        conversations: [{id: 'c3', title: 'Tai nghe', updated_at: at(0.2)}],
        messages: new Proxy(messages, {
            get(target, key) {
                if (key === 'c3' && ++polls > 3) return [...target.c3, {sender: 'ASSISTANT', content: 'Xong.'}];
                return target[key];
            },
        }),
    });
    try {
        await until(() => page.document.querySelector('.chatbot-pending'));
        assert.equal(page.$('assistant-form').querySelector('button').disabled, true);
        await until(() => page.rows().length === 2);
        assert.equal(page.document.querySelector('.chatbot-pending'), null);
        assert.equal(page.rows()[1].querySelector('.chatbot-text').textContent, 'Xong.');
    } finally {
        page.close();
    }
});

test('câu trả lời về khi đang xem hội thoại khác: chấm đỏ ở lịch sử và thông báo ngắn', async () => {
    const messages = {
        c1: [
            {sender: 'USER', content: 'Câu cũ', createdAt: at(60)},
            {sender: 'ASSISTANT', content: 'Đáp cũ'},
        ],
    };
    const page = assistantPage({
        url: 'http://localhost/assistant?c=c1',
        conversations: [{id: 'c1', title: 'Hội thoại 1', updated_at: at(60)}],
        messages,
    });
    try {
        await until(() => page.rows().length === 2);
        page.$('assistant-input').value = 'Câu mới';
        page.$('assistant-form').requestSubmit();
        await until(() => page.held.length === 1);
        page.$('assistant-new').click();
        assert.equal(page.window.location.search, '');
        assert.equal(page.$('assistant-welcome').hidden, false);
        page.release();
        await until(() => page.document.querySelector('.assistant-history-link.has-reply'));
        assert.match(page.$('toast').textContent, /Trợ lý đã trả lời trong hội thoại “Hội thoại 1”/);
        assert.equal(page.rows().length, 0, 'không vẽ câu trả lời đè lên cuộc trò chuyện mới');
        page.document.querySelector('.assistant-history-link').click();
        await until(() => page.rows().length === 4);
        assert.equal(page.document.querySelector('.assistant-history-link.has-reply'), null);
    } finally {
        page.close();
    }
});

test('link hội thoại không tồn tại: báo ngắn và mở cuộc trò chuyện mới', async () => {
    const page = assistantPage({url: 'http://localhost/assistant?c=missing'});
    try {
        await until(() => page.$('toast').textContent);
        assert.match(page.$('toast').textContent, /Không tìm thấy hội thoại/);
        assert.equal(page.window.location.search, '');
        assert.equal(page.$('assistant-welcome').hidden, false);
    } finally {
        page.close();
    }
});

test('khách chưa đăng nhập: lịch sử mời đăng nhập, gửi câu hỏi thì chuyển sang trang đăng nhập', async () => {
    const page = assistantPage({user: null});
    try {
        await until(() => page.document.querySelector('.assistant-history-empty'));
        assert.match(page.document.querySelector('.assistant-history-empty').textContent, /Đăng nhập để lưu/);
        assert.equal(page.$('assistant-new').hidden, true);
        page.document.querySelector('[data-assistant-prompt]').click();
        await until(() => page.navigated.length === 1);
        assert.equal(page.navigated[0], '/login?next=%2Fassistant');
        assert.equal(
            page.requests.filter(r => r.path.startsWith('/api/v1/conversations')).length,
            0,
            'khách không gọi API hội thoại',
        );
    } finally {
        page.close();
    }
});

test('màn hình nhỏ: nút menu mở cột lịch sử, bấm nền tối hoặc Escape thì đóng', async () => {
    const page = assistantPage({});
    try {
        await settle();
        const sidebar = page.$('assistant-sidebar');
        page.$('assistant-menu').click();
        assert.ok(sidebar.classList.contains('is-open'));
        assert.equal(page.$('assistant-backdrop').hidden, false);
        assert.equal(page.$('assistant-menu').getAttribute('aria-expanded'), 'true');
        page.$('assistant-backdrop').click();
        assert.equal(sidebar.classList.contains('is-open'), false);
        page.$('assistant-menu').click();
        page.document.dispatchEvent(new page.window.KeyboardEvent('keydown', {key: 'Escape'}));
        assert.equal(sidebar.classList.contains('is-open'), false);
        assert.equal(page.$('assistant-backdrop').hidden, true);
    } finally {
        page.close();
    }
});

test('trang Trợ lý: câu trả lời lỗi có nút Gửi lại, bấm thì hỏi lại đúng câu đó', async () => {
    const page = assistantPage({
        url: 'http://localhost/assistant?c=c1',
        conversations: [{id: 'c1', title: 'Laptop', updated_at: at(1)}],
        messages: {
            c1: [
                {sender: 'USER', content: 'Laptop dưới 15 triệu', createdAt: at(3)},
                {sender: 'ASSISTANT', content: 'Trợ lý chưa trả lời được câu này.', failed: true, createdAt: at(2)},
            ],
        },
    });
    try {
        const log = () => page.document.getElementById('assistant-log');
        await until(() => log().querySelector('.chatbot-retry-button'));
        log().querySelector('.chatbot-retry-button').click();
        await until(() => page.held.length === 1);
        assert.equal(page.document.querySelector('#assistant-form button[type=submit]').disabled, true);
        assert.equal(log().querySelector('.chatbot-retry'), null);
        page.release();
        await until(() => log().textContent.includes('2 mẫu'));
        const asked = page.requests.filter(r => r.method === 'POST' && r.path.endsWith('/messages'));
        assert.deepEqual(
            asked.map(r => r.body.content),
            ['Laptop dưới 15 triệu'],
        );
    } finally {
        page.close();
    }
});
