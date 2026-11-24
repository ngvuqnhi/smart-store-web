const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const admin = {id: 'a1', email: 'admin@example.test', role: 'ADMIN', status: 'ACTIVE', trackingOptOut: false};
const html = `
    <p id="admin-updated"></p>
    <div id="admin-stats"></div>
    <table><tbody id="admin-users"></tbody></table>
    <table><tbody id="admin-catalog"></tbody></table>`;
const hoursAgo = hours => new Date(Date.now() - hours * 3600000).toISOString();

function adminPage({patch} = {}) {
    const patches = [];
    const page = load({
        html,
        user: admin,
        scripts: ['admin.js'],
        route: r => {
            if (r.path === '/api/v1/admin/dashboard') {
                return json(200, {users: 2, events: 1234, requests: 2, products: 14, pendingEvents: 123});
            }
            if (r.path === '/api/v1/admin/users') {
                return json(200, [
                    {
                        id: 'c1',
                        email: 'customer@example.test',
                        full_name: 'Khách hàng mẫu',
                        role: 'CUSTOMER',
                        status: 'ACTIVE',
                        created_at: hoursAgo(48),
                    },
                    {
                        id: 'a1',
                        email: 'admin@example.test',
                        full_name: null,
                        role: 'ADMIN',
                        status: 'ACTIVE',
                        created_at: hoursAgo(48),
                    },
                ]);
            }
            if (r.path === '/api/v1/admin/catalog-status') {
                return json(200, [
                    {name: 'FPT Shop', offers: 19, last_crawled_at: hoursAgo(2)},
                    {name: 'Phong Vũ', offers: 19, last_crawled_at: hoursAgo(30)},
                    {name: 'Phúc Anh', offers: 19, last_crawled_at: hoursAgo(100)},
                    {name: 'Thuận Computer', offers: 0, last_crawled_at: null},
                ]);
            }
            if (r.method === 'PATCH') {
                patches.push(r);
                return patch ? patch(r) : json(200, {...r.body});
            }
            return undefined;
        },
    });
    const $ = selector => page.document.querySelector(selector);
    const rows = id => [...page.document.querySelectorAll(`#${id} tr`)];
    return {...page, $, rows, patches};
}

test('ô số liệu có nhãn, số định dạng và cảnh báo sự kiện chưa gửi DE', async () => {
    const page = adminPage();
    try {
        await until(() => page.$('.stat-tile'));
        const tiles = [...page.document.querySelectorAll('.stat-tile')].map(t => ({
            label: t.querySelector('.stat-label').textContent,
            value: t.querySelector('.stat-value').textContent,
        }));
        assert.deepEqual(tiles, [
            {label: 'Sản phẩm trong catalog', value: '14'},
            {label: 'Tài khoản', value: '2'},
            {label: 'Yêu cầu đề xuất', value: '2'},
            {label: 'Sự kiện hành vi', value: '1.234'},
            {label: 'Sự kiện chưa gửi DE', value: '123'},
        ]);
        assert.match(page.document.querySelectorAll('.stat-tile')[4].textContent, /Chưa đồng bộ/);
        assert.match(page.$('#admin-updated').textContent, /^Số liệu lúc \d{2}:\d{2} · /);
    } finally {
        page.close();
    }
});

test('bảng tài khoản dùng nhãn tiếng Việt, đánh dấu tài khoản đang dùng và khóa thao tác trên chính nó', async () => {
    const page = adminPage();
    try {
        await until(() => page.rows('admin-users').length === 2);
        const [customer, self] = page.rows('admin-users');
        assert.deepEqual(
            [...customer.querySelectorAll('select')[0].options].map(o => o.textContent),
            ['Khách hàng', 'Quản trị viên'],
        );
        assert.match(customer.textContent, /Khách hàng mẫu/);
        assert.match(self.querySelector('.admin-user-email').textContent, /Bạn$/);
        assert.match(self.textContent, /Chưa có họ tên/);
        assert.equal(self.querySelectorAll('select')[0].disabled, true);
        assert.equal(self.querySelector('button').disabled, true);
        assert.equal(customer.querySelector('button').disabled, true, 'chưa đổi gì thì chưa cho Lưu');
    } finally {
        page.close();
    }
});

test('đổi trạng thái rồi Lưu gửi PATCH đúng; lưu xong nút Lưu tắt lại', async () => {
    const page = adminPage();
    try {
        await until(() => page.rows('admin-users').length === 2);
        const row = page.rows('admin-users')[0];
        const status = row.querySelectorAll('select')[1];
        status.value = 'LOCKED';
        status.dispatchEvent(new page.window.Event('change'));
        assert.equal(row.querySelector('button').disabled, false);
        assert.equal(row.classList.contains('is-changed'), true);
        row.querySelector('button').click();
        await until(() => page.patches.length === 1);
        assert.equal(page.patches[0].path, '/api/v1/admin/users/c1');
        assert.deepEqual(page.patches[0].body, {role: 'CUSTOMER', status: 'LOCKED'});
        // Nút bị khóa ngay khi bấm (đang gửi); chờ server trả lời xong mới kiểm tra.
        await until(() => /Đã lưu/.test(page.$('#toast').textContent));
        assert.equal(row.querySelector('button').disabled, true);
        assert.equal(row.classList.contains('is-changed'), false);
        assert.match(page.$('#toast').textContent, /Đã lưu: customer@example.test · Khách hàng · Đã khóa/);
    } finally {
        page.close();
    }
});

test('server từ chối thì lựa chọn trở về giá trị đang có hiệu lực', async () => {
    const page = adminPage({patch: () => json(409, {message: 'Cần ít nhất một quản trị viên hoạt động.'})});
    try {
        await until(() => page.rows('admin-users').length === 2);
        const row = page.rows('admin-users')[0];
        const role = row.querySelectorAll('select')[0];
        role.value = 'ADMIN';
        role.dispatchEvent(new page.window.Event('change'));
        row.querySelector('button').click();
        await until(() => page.patches.length === 1);
        await settle();
        assert.equal(role.value, 'CUSTOMER');
        assert.match(page.$('#toast').textContent, /Cần ít nhất một quản trị viên/);
    } finally {
        page.close();
    }
});

test('độ mới dữ liệu: thời gian dễ đọc, khoảng thời gian tương đối và nhãn trạng thái', async () => {
    const page = adminPage();
    try {
        await until(() => page.rows('admin-catalog').length === 4);
        const text = page.rows('admin-catalog').map(r => r.textContent);
        assert.match(text[0], /FPT Shop.*19.*2 giờ trước.*Mới cập nhật/);
        assert.match(text[1], /Phong Vũ.*1 ngày trước.*Cần theo dõi/);
        assert.match(text[2], /Phúc Anh.*4 ngày trước.*Dữ liệu cũ/);
        assert.match(text[3], /Thuận Computer.*Chưa crawl.*Chưa có dữ liệu/);
        assert.doesNotMatch(page.$('#admin-catalog').textContent, /T\d{2}:\d{2}:\d{2}/, 'không còn chuỗi ISO thô');
    } finally {
        page.close();
    }
});
