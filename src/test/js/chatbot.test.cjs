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

/** Server giả: trả lời tin nhắn chậm cho tới khi test gọi release(). */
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
        scripts: ['chatbot.js'],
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

/** Người dùng đã có hội thoại cũ "old"; server trả lời ngay trừ khi test giữ lại bằng hold. */
function pageWithHistory({hold = false, slowHistory = false} = {}) {
    const waiting = [];
    const history = [];
    let created = 0;
    const page = load({
        html: chatHtml.replace(
            '<button id="chatbot-close">',
            '<button id="chatbot-new" hidden>Mới</button><button id="chatbot-close">',
        ),
        user: customer,
        scripts: ['chatbot.js'],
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
        page.$('chatbot-toggle').click(); // đóng
        page.$('chatbot-toggle').click(); // mở lại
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
        page.$('chatbot-new').click(); // trước khi danh sách hội thoại cũ kịp trả về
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
        await until(() => page.history.length === 1); // đang tải tin nhắn của hội thoại cũ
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
        scripts: ['chatbot.js'],
    });
    try {
        await settle();
        assert.equal(page.document.getElementById('chatbot-new').hidden, true);
    } finally {
        page.close();
    }
});
