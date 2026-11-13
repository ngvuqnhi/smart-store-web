const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const loginHtml = `<form id="login-form" novalidate>
    <label>Email<input name="email" type="email" required></label>
    <label>Mật khẩu<input name="password" type="password" required></label>
    <p class="form-status" role="status"></p>
    <button type="submit">Đăng nhập</button></form>`;
const registerHtml = `<form id="register-form" novalidate>
    <label>Họ và tên<input name="fullName"></label>
    <label>Email<input name="email" type="email" required></label>
    <label>Mật khẩu<input name="password" type="password" required minlength="8"></label>
    <label>Nhập lại mật khẩu<input name="confirmation" type="password" required></label>
    <p class="form-status" role="status"></p>
    <button type="submit">Đăng ký</button></form>`;

function authPage(html, {login, url} = {}) {
    const navigated = [];
    const page = load({
        html,
        url,
        scripts: ['account.js'],
        route: r => {
            if (r.path === '/api/v1/auth/login')
                return login
                    ? login(r)
                    : json(401, {message: 'Email hoặc mật khẩu không đúng, hoặc tài khoản đã khóa.'});
            if (r.path === '/api/v1/auth/register') return json(201, {id: 'u9'});
            return undefined;
        },
    });
    page.window.storeApi.navigate = target => navigated.push(target);
    const $ = selector => page.document.querySelector(selector);
    const fill = values => {
        for (const [name, value] of Object.entries(values)) $(`[name=${name}]`).value = value;
    };
    const submit = () => $('form').requestSubmit();
    const status = () => $('.form-status');
    const posts = () => page.requests.filter(r => r.method === 'POST');
    return {...page, $, fill, submit, status, posts, navigated};
}

test('gõ "admin" (không phải email) thì báo lỗi tiếng Việt rõ ràng, đánh dấu ô và không gửi lên server', async () => {
    const p = authPage(loginHtml);
    try {
        await settle();
        p.fill({email: 'admin', password: 'admin'});
        p.submit();
        await settle();
        assert.match(p.status().textContent, /Email không hợp lệ/);
        assert.equal(p.status().classList.contains('is-error'), true);
        assert.equal(p.status().getAttribute('role'), 'alert');
        assert.equal(p.$('[name=email]').getAttribute('aria-invalid'), 'true');
        assert.equal(p.document.activeElement, p.$('[name=email]'));
        assert.deepEqual(p.posts(), []);
    } finally {
        p.close();
    }
});

test('để trống mật khẩu thì nhắc nhập mật khẩu', async () => {
    const p = authPage(loginHtml);
    try {
        await settle();
        p.fill({email: 'a@example.test', password: ''});
        p.submit();
        await settle();
        assert.match(p.status().textContent, /Nhập mật khẩu/);
        assert.equal(p.$('[name=password]').getAttribute('aria-invalid'), 'true');
        assert.deepEqual(p.posts(), []);
    } finally {
        p.close();
    }
});

test('tài khoản không tồn tại: hiện khung lỗi với thông báo của server', async () => {
    const p = authPage(loginHtml);
    try {
        await settle();
        p.fill({email: 'khongco@example.com', password: 'SaiMatKhau123'});
        p.submit();
        await until(() => p.status().textContent);
        assert.equal(p.status().textContent, 'Email hoặc mật khẩu không đúng, hoặc tài khoản đã khóa.');
        assert.equal(p.status().classList.contains('is-error'), true);
        assert.deepEqual(p.navigated, []);
    } finally {
        p.close();
    }
});

test('sửa lại ô nhập thì khung lỗi biến mất', async () => {
    const p = authPage(loginHtml);
    try {
        await settle();
        p.fill({email: 'admin', password: 'x'});
        p.submit();
        await settle();
        p.$('[name=email]').value = 'admin@example.test';
        p.$('[name=email]').dispatchEvent(new p.window.Event('input', {bubbles: true}));
        assert.equal(p.status().textContent, '');
        assert.equal(p.status().classList.contains('is-error'), false);
        assert.equal(p.$('[name=email]').hasAttribute('aria-invalid'), false);
    } finally {
        p.close();
    }
});

test('đăng nhập đúng: quản trị viên vào trang quản trị, khách hàng vào trang cá nhân', async () => {
    for (const [role, target] of [
        ['ADMIN', '/admin'],
        ['CUSTOMER', '/profile'],
    ]) {
        const p = authPage(loginHtml, {login: () => json(200, {authenticated: true, role})});
        try {
            await settle();
            p.fill({email: 'x@example.test', password: 'DungMatKhau123'});
            p.submit();
            await until(() => p.navigated.length === 1);
            assert.deepEqual(p.navigated, [target], role);
        } finally {
            p.close();
        }
    }
});

test('đăng ký: mật khẩu ngắn hoặc không khớp bị chặn trước khi gửi', async () => {
    const p = authPage(registerHtml);
    try {
        await settle();
        p.fill({email: 'moi@example.test', password: 'ngan', confirmation: 'ngan'});
        p.submit();
        await settle();
        assert.match(p.status().textContent, /ít nhất 8 ký tự/);
        p.fill({password: 'DuDaiMatKhau1', confirmation: 'KhacMatKhau1'});
        p.submit();
        await settle();
        assert.match(p.status().textContent, /Hai mật khẩu chưa khớp/);
        assert.equal(p.$('[name=confirmation]').getAttribute('aria-invalid'), 'true');
        assert.deepEqual(p.posts(), []);
        p.fill({confirmation: 'DuDaiMatKhau1'});
        p.submit();
        await until(() => p.navigated.length === 1);
        assert.deepEqual(p.navigated, ['/login?registered=1']);
    } finally {
        p.close();
    }
});

test('vừa đăng ký xong thì trang đăng nhập báo thành công', async () => {
    const p = authPage(loginHtml, {url: 'http://localhost/login?registered=1'});
    try {
        await until(() => p.status().textContent);
        assert.match(p.status().textContent, /Tạo tài khoản thành công/);
        assert.equal(p.status().classList.contains('is-success'), true);
    } finally {
        p.close();
    }
});
