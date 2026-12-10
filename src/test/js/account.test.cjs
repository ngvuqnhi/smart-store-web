const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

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
        scripts: ['forms.js', 'profile.js', 'profile-history.js'],
        route: r => {
            if (r.path.split('?')[0] === '/api/v1/me/events') return json(200, events);
            if (r.path.split('?')[0] === '/api/v1/recommendations' || r.path.split('?')[0] === '/api/v1/conversations')
                return json(200, []);
            return undefined;
        },
    });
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

test('không liệt kê các lần mở trang cá nhân và các trang đổi thông tin tài khoản', async () => {
    const page = profileWith([
        {
            type: 'page_view',
            path: '/profile',
            occurredAt: at(9),
            payload: {title: 'Trang cá nhân | Lakehouse Supplier AI'},
        },
        {
            type: 'page_view',
            path: '/profile/password',
            occurredAt: at(5),
            payload: {title: 'Đổi mật khẩu | Lakehouse Supplier AI'},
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
        scripts: ['forms.js', 'profile.js', 'profile-history.js'],
        before: window => {
            window.storeOpenConversation = async id => opened.push(id);
        },
        route: r => {
            if (r.path.split('?')[0] === '/api/v1/me/events') return json(200, []);
            if (r.path.split('?')[0] === '/api/v1/recommendations') return json(200, requests);
            if (r.path.startsWith('/api/v1/recommendations/')) return json(200, detail);
            if (r.path.split('?')[0] === '/api/v1/conversations') return json(200, conversations);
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

const accountRowsHtml = `
    <div id="account-rows">
        <span data-account-email></span><span data-email-badge></span>
        <a href="/profile/verify?channel=EMAIL" data-email-verify hidden>Xác thực</a><a href="/profile/email">Đổi</a>
        <span data-account-phone></span><span data-phone-badge></span>
        <a href="/profile/verify?channel=SMS" data-phone-verify hidden>Xác thực</a><a href="/profile/phone" data-phone-change>Đổi</a>
        <a href="/profile/password">Đổi</a><p class="form-status"></p>
    </div>`;

const codeForm = id => `<form id="${id}" hidden><p data-code-note hidden></p><input name="code">
    <button>Xác nhận</button><p class="form-status"></p></form>`;
const editHtml = {
    email: `<h1 data-edit-title>Đổi email</h1><form id="email-form">
        <input name="email" type="email"><input name="currentPassword" type="password">
        <button>Gửi mã</button><p class="form-status"></p></form>${codeForm('email-confirm-form')}`,
    phone: `<h1 data-edit-title>Đổi số điện thoại</h1><form id="phone-form">
        <input name="phone" type="tel"><input name="currentPassword" type="password">
        <button>Gửi mã SMS</button><p class="form-status"></p></form>${codeForm('phone-confirm-form')}`,
    password: `<h1 data-edit-title>Đổi mật khẩu</h1><form id="password-form">
        <input name="currentPassword" type="password"><input name="newPassword" type="password">
        <input name="confirmPassword" type="password"><button>Đổi mật khẩu</button><p class="form-status"></p></form>`,
    verify: `<h1 data-edit-title>Xác thực</h1><form id="contact-verify-form"><p data-state></p><p data-code-note hidden></p>
        <label data-code-step hidden><input name="code"></label><p class="form-status"></p>
        <button type="submit" data-code-step hidden>Xác nhận</button>
        <button type="button" class="button-primary" data-resend hidden>Gửi mã</button></form>`,
};

function accountPage(html, {user = customer, url = 'http://localhost/profile'} = {}) {
    const current = {emailVerified: true, phoneVerified: Boolean(user.phone), ...user};
    const page = load({
        html,
        url,
        user: current,
        scripts: ['forms.js', 'profile.js', 'account-edit.js'],
        route: r => {
            if (r.path.split('?')[0] === '/api/v1/me/events') return json(200, []);
            if (r.path.split('?')[0] === '/api/v1/recommendations' || r.path.split('?')[0] === '/api/v1/conversations')
                return json(200, []);
            if (r.path === '/api/v1/me/email' && r.method === 'PUT') {
                return json(200, {
                    channel: 'EMAIL',
                    target: 'mo***@example.test',
                    resendInSeconds: 60,
                    revealedCode: '111111',
                });
            }
            if (r.path === '/api/v1/me/email/confirm') {
                if (r.body.code !== '111111') return json(400, {message: 'Mã không đúng. Còn 4 lần thử.'});
                return json(200, {...current, email: 'moi@example.test'});
            }
            if (r.path === '/api/v1/me/phone' && r.method === 'PUT') {
                return json(200, {channel: 'SMS', target: '091****678', resendInSeconds: 60, revealedCode: '222222'});
            }
            if (r.path === '/api/v1/me/phone/confirm') return json(200, {...current, phone: '0912345678'});
            if (r.path === '/api/v1/me/verification/send') {
                return json(200, {
                    channel: r.body.channel,
                    target: 'mo***@example.test',
                    expiresInSeconds: 600,
                    resendInSeconds: 60,
                    revealedCode: '333333',
                });
            }
            if (r.path === '/api/v1/me/verification/confirm') {
                if (r.body.code !== '333333') return json(400, {message: 'Mã không đúng. Còn 4 lần thử.'});
                return json(200, {...current, emailVerified: true});
            }
            if (r.path === '/api/v1/me/password' && r.method === 'PUT') return json(204, null);
            return undefined;
        },
    });
    const navigated = [];
    page.window.storeApi.navigate = target => navigated.push(target);
    return {...page, navigated, $: id => page.document.getElementById(id)};
}

test('trang cá nhân: email, số điện thoại, mật khẩu chỉ hiện giá trị và nút sang trang riêng, không có form đổi', async () => {
    const page = accountPage(profileHtml + accountRowsHtml);
    const rows = () => page.$('account-rows');
    try {
        await until(() => rows().querySelector('[data-account-email]').textContent);
        assert.equal(rows().querySelector('[data-account-email]').textContent, 'customer@example.test');
        assert.equal(rows().querySelector('[data-email-badge]').textContent, 'Đã xác thực');
        assert.equal(rows().querySelector('[data-email-verify]').hidden, true);
        assert.equal(rows().querySelector('[data-account-phone]').textContent, 'Chưa có');
        assert.equal(rows().querySelector('[data-phone-badge]').hidden, true);
        assert.equal(rows().querySelector('[data-phone-change]').textContent, 'Thêm số');
        assert.equal(page.document.querySelector('#email-form, #phone-form, #password-form'), null);
    } finally {
        page.close();
    }
});

test('trang cá nhân: kênh chưa xác thực có nút Xác thực; vừa đổi xong thì báo một lần', async () => {
    const page = accountPage(profileHtml + accountRowsHtml, {
        user: {...customer, phone: '0912345678', emailVerified: false, phoneVerified: true},
        url: 'http://localhost/profile?changed=password',
    });
    const rows = () => page.$('account-rows');
    try {
        await until(() => rows().querySelector('.form-status').textContent);
        assert.match(rows().querySelector('.form-status').textContent, /Đã đổi mật khẩu/);
        assert.equal(page.window.location.search, '', 'tải lại trang không báo lại');
        assert.equal(rows().querySelector('[data-email-badge]').textContent, 'Chưa xác thực');
        assert.equal(rows().querySelector('[data-email-verify]').hidden, false);
        assert.equal(rows().querySelector('[data-phone-badge]').textContent, 'Đã xác thực');
        assert.equal(rows().querySelector('[data-phone-verify]').hidden, true);
        assert.equal(rows().querySelector('[data-phone-change]').textContent, 'Đổi');
    } finally {
        page.close();
    }
});

test('trang đổi mật khẩu: chưa khớp thì báo ngay, không gửi; đổi xong về trang cá nhân', async () => {
    const page = accountPage(editHtml.password, {url: 'http://localhost/profile/password'});
    const form = () => page.$('password-form');
    try {
        await until(() => page.requests.some(r => r.path === '/api/v1/me'));
        await settle();
        form().elements.currentPassword.value = 'StrongPass123!';
        form().elements.newPassword.value = 'NewPass456!';
        form().elements.confirmPassword.value = 'Other456!';
        form().requestSubmit();
        await until(() => form().querySelector('.form-status').textContent);
        assert.equal(form().querySelector('.form-status').textContent, 'Hai mật khẩu mới chưa khớp.');
        assert.equal(page.requests.filter(r => r.path === '/api/v1/me/password').length, 0);
        form().elements.confirmPassword.value = 'NewPass456!';
        form().requestSubmit();
        await until(() => page.navigated.length === 1);
        assert.deepEqual(page.navigated, ['/profile?changed=password']);
    } finally {
        page.close();
    }
});

test('trang đổi email hai bước: gửi mã tới email mới, nhập đúng mã thì về trang cá nhân', async () => {
    const page = accountPage(editHtml.email, {url: 'http://localhost/profile/email'});
    const {$} = page;
    try {
        await until(() => page.requests.some(r => r.path === '/api/v1/me'));
        await settle();
        $('email-form').elements.email.value = 'Moi@Example.test';
        $('email-form').elements.currentPassword.value = 'StrongPass123!';
        $('email-form').requestSubmit();
        await until(() => !$('email-confirm-form').hidden);
        assert.match($('email-confirm-form').querySelector('[data-code-note]').textContent, /là 111111/);
        $('email-confirm-form').elements.code.value = '999999';
        $('email-confirm-form').requestSubmit();
        await until(() => $('email-confirm-form').querySelector('.form-status').textContent.includes('Mã không đúng'));
        assert.deepEqual(page.navigated, [], 'mã sai thì chưa đổi');
        $('email-confirm-form').elements.code.value = '111111';
        $('email-confirm-form').requestSubmit();
        await until(() => page.navigated.length === 1);
        assert.deepEqual(page.navigated, ['/profile?changed=email']);
    } finally {
        page.close();
    }
});

test('trang thêm số điện thoại: số sai bị chặn, gửi mã SMS rồi xác nhận thì về trang cá nhân', async () => {
    const page = accountPage(editHtml.phone, {url: 'http://localhost/profile/phone'});
    const {$} = page;
    try {
        await until(() => page.document.querySelector('[data-edit-title]').textContent === 'Thêm số điện thoại');
        $('phone-form').elements.phone.value = '123';
        $('phone-form').elements.currentPassword.value = 'StrongPass123!';
        $('phone-form').requestSubmit();
        await until(() => $('phone-form').querySelector('.form-status').textContent);
        assert.match($('phone-form').querySelector('.form-status').textContent, /Số điện thoại không hợp lệ/);
        $('phone-form').elements.phone.value = '0912 345 678';
        $('phone-form').requestSubmit();
        await until(() => !$('phone-confirm-form').hidden);
        $('phone-confirm-form').elements.code.value = '222222';
        $('phone-confirm-form').requestSubmit();
        await until(() => page.navigated.length === 1);
        assert.deepEqual(page.navigated, ['/profile?changed=phone']);
    } finally {
        page.close();
    }
});

test('trang xác thực nốt email: bấm gửi mã, nhập đúng thì về trang cá nhân', async () => {
    const page = accountPage(editHtml.verify, {
        user: {...customer, email: 'moi@example.test', phone: '0912345678', emailVerified: false},
        url: 'http://localhost/profile/verify?channel=EMAIL',
    });
    const verify = () => page.$('contact-verify-form');
    try {
        await until(() => !verify().querySelector('[data-resend]').hidden);
        assert.equal(page.document.querySelector('[data-edit-title]').textContent, 'Xác thực email');
        assert.match(verify().querySelector('[data-state]').textContent, /moi@example.test/);
        verify().querySelector('[data-resend]').click();
        await until(() => !verify().querySelector('[data-code-note]').hidden);
        assert.deepEqual(
            JSON.parse(JSON.stringify(page.requests.find(r => r.path === '/api/v1/me/verification/send').body)),
            {channel: 'EMAIL'},
        );
        assert.match(verify().querySelector('[data-code-note]').textContent, /là 333333/);
        verify().elements.code.value = '333333';
        verify().requestSubmit();
        await until(() => page.navigated.length === 1);
        assert.deepEqual(page.navigated, ['/profile?changed=verified-email']);
    } finally {
        page.close();
    }
});

test('trang xác thực nốt: kênh đã xác thực thì chỉ báo, không có nút gửi mã', async () => {
    const page = accountPage(editHtml.verify, {
        user: {...customer, phone: '0912345678'},
        url: 'http://localhost/profile/verify?channel=SMS',
    });
    const verify = () => page.$('contact-verify-form');
    try {
        await until(() => verify().querySelector('[data-state]').textContent.includes('đã được xác thực'));
        assert.equal(verify().querySelector('[data-resend]').hidden, true);
    } finally {
        page.close();
    }
});

test('ô mật khẩu có nút con mắt: bấm để hiện, bấm lần nữa để ẩn', async () => {
    const page = accountPage(editHtml.password, {url: 'http://localhost/profile/password'});
    try {
        const input = page.$('password-form').elements.newPassword;
        const button = () => input.parentElement.querySelector('.password-toggle');
        await until(() => page.requests.some(r => r.path === '/api/v1/me'));
        await settle();
        assert.equal(page.document.querySelectorAll('.password-toggle').length, 3);
        assert.equal(button().getAttribute('aria-label'), 'Hiện mật khẩu');
        input.value = 'MatKhau123';
        button().click();
        assert.equal(input.type, 'text');
        assert.equal(button().getAttribute('aria-pressed'), 'true');
        assert.equal(button().getAttribute('aria-label'), 'Ẩn mật khẩu');
        button().click();
        assert.equal(input.type, 'password');
        assert.equal(input.value, 'MatKhau123');
    } finally {
        page.close();
    }
});

test('lịch sử dài tải theo trang: "Xem thêm" nạp trang kế, hết dữ liệu thì ẩn nút', async () => {
    const conversations = Array.from({length: 13}, (_, i) => ({
        id: 'c' + i,
        title: 'Hội thoại ' + i,
        updated_at: at(i),
    }));
    const events = Array.from({length: 35}, (_, i) => ({
        id: 'e' + i,
        type: 'search',
        payload: {query: 'tìm ' + i},
        occurredAt: at(i),
    }));
    const slice = (rows, path) => {
        const query = new URLSearchParams(path.split('?')[1]);
        const size = Number(query.get('size'));
        const page = Number(query.get('page'));
        return rows.slice(page * size, page * size + size);
    };
    const page = load({
        html: profileHtml,
        user: customer,
        scripts: ['forms.js', 'profile.js', 'profile-history.js'],
        route: r => {
            const path = r.path.split('?')[0];
            if (path === '/api/v1/me/events') return json(200, slice(events, r.path));
            if (path === '/api/v1/recommendations') return json(200, []);
            if (path === '/api/v1/conversations') return json(200, slice(conversations, r.path));
            return undefined;
        },
    });
    try {
        const chats = () => page.document.querySelectorAll('#conversation-history .history-item').length;
        const more = host => page.document.getElementById(host).nextElementSibling;
        await until(() => chats() === 10);
        assert.equal(page.document.querySelectorAll('#activity-list li').length, 30);
        assert.equal(more('activity-list').hidden, false);
        assert.equal(more('conversation-history').hidden, false);
        assert.equal(more('recommendation-history').hidden, true, 'trang đầu đã thiếu thì không có trang sau');

        more('conversation-history').click();
        await until(() => chats() === 13);
        assert.equal(more('conversation-history').hidden, true);
        more('activity-list').click();
        await until(() => page.document.querySelectorAll('#activity-list li').length === 35);
        assert.equal(more('activity-list').hidden, true);
        const asked = page.requests.map(r => r.path).filter(p => p.startsWith('/api/v1/conversations'));
        assert.deepEqual(asked, ['/api/v1/conversations?page=0&size=10', '/api/v1/conversations?page=1&size=10']);
    } finally {
        page.close();
    }
});
