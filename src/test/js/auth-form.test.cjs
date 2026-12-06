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
    <label>Số điện thoại<input name="phone" type="tel" required></label>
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
        assert.match(p.status().textContent, /Nhập email \(ten@gmail.com\) hoặc số điện thoại/);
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

test('đăng nhập đúng mà không có trang trước: quản trị viên vào trang quản trị, khách hàng về trang chủ', async () => {
    for (const [role, target] of [
        ['ADMIN', '/admin'],
        ['CUSTOMER', '/'],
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
        p.fill({email: 'moi@example.test', phone: '12345', password: 'ngan', confirmation: 'ngan'});
        p.submit();
        await settle();
        assert.match(p.status().textContent, /Số điện thoại không hợp lệ/);
        p.fill({phone: '+84 912 345 678'});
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
        assert.deepEqual(p.navigated, ['/verify']);
        assert.equal(p.posts()[0].body.phone, '+84 912 345 678');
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

test('đăng nhập đúng mật khẩu nhưng chưa xác thực thì chuyển sang trang nhập mã', async () => {
    const p = authPage(loginHtml, {
        login: () => json(403, {message: 'Tài khoản chưa xác thực.', verificationRequired: true}),
    });
    try {
        await settle();
        p.fill({email: '0912345678', password: 'StrongPass123!'});
        p.submit();
        await until(() => p.navigated.length === 1);
        assert.deepEqual(p.navigated, ['/verify']);
    } finally {
        p.close();
    }
});

test('đặt lại mật khẩu xong thì trang đăng nhập báo thành công', async () => {
    const p = authPage(loginHtml, {url: 'http://localhost/login?reset=1'});
    try {
        await until(() => p.status().textContent);
        assert.match(p.status().textContent, /Đã đặt lại mật khẩu/);
    } finally {
        p.close();
    }
});

const verifyHtml = `<div id="verify-steps">${['EMAIL', 'SMS']
    .map(
        channel => `<form id="verify-${channel === 'EMAIL' ? 'email' : 'sms'}-form" data-channel="${channel}" novalidate>
        <span data-target></span><p data-state></p><p data-code-note hidden></p>
        <label data-code-step hidden><input name="code"></label><p class="form-status"></p>
        <button type="submit" data-code-step hidden>Xác nhận</button>
        <button type="button" class="button-primary" data-resend>Gửi mã</button></form>`,
    )
    .join('')}</div><p id="verify-missing" hidden></p>`;

test('trang xác thực: chọn nhận mã qua SMS, nhập đúng một kênh là đăng nhập và về trang chủ', async () => {
    const status = {email: 'mo***@example.test', phone: '091****678', emailVerified: false, phoneVerified: false};
    const sent = [];
    const p = load({
        html: verifyHtml,
        scripts: ['account.js'],
        route: r => {
            if (r.path === '/api/v1/auth/verification') return json(200, status);
            if (r.path === '/api/v1/auth/verification/send') {
                sent.push(r.body.channel);
                const target = r.body.channel === 'EMAIL' ? status.email : status.phone;
                return json(200, {
                    channel: r.body.channel,
                    target,
                    expiresInSeconds: 600,
                    resendInSeconds: 60,
                    revealedCode: '123456',
                });
            }
            if (r.path === '/api/v1/auth/verification/confirm') {
                if (r.body.code !== '123456') return json(400, {message: 'Mã không đúng. Còn 4 lần thử.'});
                return json(200, {
                    status: {...status, phoneVerified: true, verified: true},
                    authenticated: true,
                    role: 'CUSTOMER',
                });
            }
            return undefined;
        },
    });
    const navigated = [];
    p.window.storeApi.navigate = target => navigated.push(target);
    const $ = id => p.document.getElementById(id);
    const sms = () => $('verify-sms-form');
    try {
        await until(() => sms().querySelector('[data-target]').textContent === '091****678');
        await settle();
        assert.deepEqual(sent, []);
        assert.equal(sms().querySelector('label[data-code-step]').hidden, true);
        sms().querySelector('[data-resend]').click();
        await until(() => !sms().querySelector('[data-code-note]').hidden);
        assert.deepEqual(sent, ['SMS']);
        assert.match(sms().querySelector('[data-code-note]').textContent, /091\*\*\*\*678 là 123456/);
        assert.equal(sms().querySelector('label[data-code-step]').hidden, false);
        assert.match(sms().querySelector('[data-resend]').textContent, /Gửi lại mã \(\d+s\)/);
        assert.equal(sms().querySelector('[data-resend]').classList.contains('button-primary'), false);
        assert.equal($('verify-email-form').querySelector('label[data-code-step]').hidden, true);
        sms().elements.code.value = '000000';
        sms().requestSubmit();
        await until(() => sms().querySelector('.form-status').textContent);
        assert.match(sms().querySelector('.form-status').textContent, /Mã không đúng/);
        sms().elements.code.value = '123456';
        sms().requestSubmit();
        await until(() => navigated.length === 1);
        assert.deepEqual(navigated, ['/']);
    } finally {
        p.close();
    }
});

test('trang xác thực khi phiên đã hết thì hướng dẫn đăng nhập lại', async () => {
    const p = load({
        html: verifyHtml,
        scripts: ['account.js'],
        route: r =>
            r.path === '/api/v1/auth/verification' ? json(401, {message: 'Phiên xác thực đã hết.'}) : undefined,
    });
    try {
        await until(() => !p.document.getElementById('verify-missing').hidden);
        assert.equal(p.document.getElementById('verify-steps').hidden, true);
    } finally {
        p.close();
    }
});

const forgotHtml = `<form id="forgot-request-form" novalidate><input name="identifier"><p class="form-status"></p>
    <button type="submit">Gửi mã</button></form>
    <form id="forgot-reset-form" novalidate hidden><p data-code-note hidden></p><input name="code">
    <input name="newPassword" type="password"><input name="confirmPassword" type="password"><p class="form-status"></p>
    <button type="submit">Đặt lại</button><button type="button" data-resend>Gửi lại mã</button></form>`;

test('quên mật khẩu: gửi mã theo số điện thoại, nhập mã và mật khẩu mới rồi về trang đăng nhập', async () => {
    const posts = [];
    const p = load({
        html: forgotHtml,
        scripts: ['account.js'],
        route: r => {
            if (r.method === 'POST') posts.push({path: r.path, body: r.body});
            if (r.path === '/api/v1/auth/password-reset/request') {
                return json(200, {
                    message: 'Nếu email hoặc số điện thoại đã đăng ký...',
                    resendInSeconds: 60,
                    revealedCode: '654321',
                });
            }
            if (r.path === '/api/v1/auth/password-reset/confirm') return json(204, null);
            return undefined;
        },
    });
    const navigated = [];
    p.window.storeApi.navigate = target => navigated.push(target);
    const $ = id => p.document.getElementById(id);
    try {
        await settle();
        $('forgot-request-form').elements.identifier.value = 'abc';
        $('forgot-request-form').requestSubmit();
        await settle();
        assert.match($('forgot-request-form').querySelector('.form-status').textContent, /Nhập email/);
        $('forgot-request-form').elements.identifier.value = '0912345678';
        $('forgot-request-form').requestSubmit();
        await until(() => !$('forgot-reset-form').hidden);
        assert.match($('forgot-reset-form').querySelector('[data-code-note]').textContent, /0912345678 là 654321/);
        assert.match(
            $('forgot-request-form').querySelector('.form-status').textContent,
            /Nếu email hoặc số điện thoại/,
        );
        assert.equal($('forgot-reset-form').querySelector('.form-status').textContent, '');
        const reset = $('forgot-reset-form');
        reset.elements.code.value = '654321';
        reset.elements.newPassword.value = 'NewPass456!';
        reset.elements.confirmPassword.value = 'Other456!';
        reset.requestSubmit();
        await settle();
        assert.match(reset.querySelector('.form-status').textContent, /chưa khớp/);
        reset.elements.confirmPassword.value = 'NewPass456!';
        reset.requestSubmit();
        await until(() => navigated.length === 1);
        assert.deepEqual(navigated, ['/login?reset=1']);
        assert.deepEqual(JSON.parse(JSON.stringify(posts.at(-1))), {
            path: '/api/v1/auth/password-reset/confirm',
            body: {
                identifier: '0912345678',
                code: '654321',
                newPassword: 'NewPass456!',
                confirmPassword: 'NewPass456!',
            },
        });
    } finally {
        p.close();
    }
});

async function loginFrom(query, result) {
    const p = authPage(loginHtml, {url: 'http://localhost/login' + query, login: () => result});
    try {
        await settle();
        p.fill({email: 'x@example.test', password: 'DungMatKhau123'});
        p.submit();
        await until(() => p.navigated.length === 1);
        return p.navigated[0];
    } finally {
        p.close();
    }
}

test('đăng nhập từ một trang đang xem thì quay lại đúng trang đó', async () => {
    const next = '?next=' + encodeURIComponent('/products/201?tab=specs');
    const customer = json(200, {authenticated: true, role: 'CUSTOMER', explicitProfileCompleted: true});
    assert.equal(await loginFrom(next, customer), '/products/201?tab=specs');
    const admin = () => json(200, {authenticated: true, role: 'ADMIN', explicitProfileCompleted: true});
    assert.equal(await loginFrom(next, admin()), '/products/201?tab=specs');
    assert.equal(await loginFrom('?next=%2Ffavorites', admin()), '/admin', 'admin không có trang Yêu thích');
    const pending = json(200, {authenticated: true, role: 'CUSTOMER', explicitProfileCompleted: false});
    assert.equal(await loginFrom(next, pending), '/onboarding' + next);
    const unverified = json(403, {message: 'Tài khoản chưa xác thực.', verificationRequired: true});
    assert.equal(await loginFrom(next, unverified), '/verify' + next);
});

test('next trỏ ra ngoài web hoặc về trang đăng nhập thì bị bỏ qua, về trang chủ', async () => {
    for (const bad of [
        'https://evil.example/x',
        '//evil.example',
        '/\\evil.example',
        '/login',
        '/register?next=/cart',
    ]) {
        const ok = json(200, {authenticated: true, role: 'CUSTOMER', explicitProfileCompleted: true});
        assert.equal(await loginFrom('?next=' + encodeURIComponent(bad), ok), '/', bad);
    }
});

test('đăng ký từ một trang đang xem thì mang trang đó sang bước xác thực', async () => {
    const p = authPage(registerHtml, {url: 'http://localhost/register?next=%2Fcart'});
    try {
        await settle();
        p.fill({
            email: 'moi@example.test',
            phone: '0912345678',
            password: 'DuDaiMatKhau1',
            confirmation: 'DuDaiMatKhau1',
        });
        p.submit();
        await until(() => p.navigated.length === 1);
        assert.deepEqual(p.navigated, ['/verify?next=%2Fcart']);
    } finally {
        p.close();
    }
});

test('link Đăng nhập/Đăng ký trên trang gắn kèm trang đang xem; trang chủ thì để trống', async () => {
    const links = '<a class="login-link" href="/login">Đăng nhập</a><a href="/register">Tạo tài khoản</a>';
    const product = load({html: links, url: 'http://localhost/products/201?tab=specs'});
    const home = load({html: links, url: 'http://localhost/'});
    const login = load({html: links, url: 'http://localhost/login?next=%2Fcart'});
    try {
        const hrefs = page => [...page.document.querySelectorAll('a')].map(a => a.getAttribute('href'));
        const next = encodeURIComponent('/products/201?tab=specs');
        assert.deepEqual(hrefs(product), ['/login?next=' + next, '/register?next=' + next]);
        assert.deepEqual(hrefs(home), ['/login', '/register']);
        assert.deepEqual(hrefs(login), ['/login?next=%2Fcart', '/register?next=%2Fcart']);
        await Promise.all([product, home, login].map(p => p.window.storeApi.ready.catch(() => {})));
        await settle();
    } finally {
        [product, home, login].forEach(p => p.close());
    }
});

test('đã đăng nhập thì nút trên header thành "Tài khoản" và ẩn link Đăng nhập/Tạo tài khoản ở chân trang', async () => {
    const html =
        '<a class="login-link" href="/login">Đăng nhập</a>' +
        '<footer><a href="/login" data-guest-only>Đăng nhập</a><a href="/register" data-guest-only>Tạo tài khoản</a>' +
        '<a href="/profile">Trang cá nhân</a></footer>';
    const user = {id: 'u1', email: 'khach@example.test', role: 'CUSTOMER', explicitProfileCompleted: true};
    const signedIn = load({html, user, scripts: ['account.js']});
    const guest = load({html, scripts: ['account.js']});
    try {
        await until(() => signedIn.document.querySelector('.login-link').textContent === 'Tài khoản');
        assert.equal(signedIn.document.querySelector('.login-link').getAttribute('href'), '/profile');
        assert.deepEqual(
            [...signedIn.document.querySelectorAll('[data-guest-only]')].map(a => a.hidden),
            [true, true],
        );
        await guest.window.storeApi.ready.catch(() => {});
        await settle();
        assert.deepEqual(
            [...guest.document.querySelectorAll('[data-guest-only]')].map(a => a.hidden),
            [false, false],
        );
    } finally {
        await signedIn.window.storeApi.ready.catch(() => {});
        await settle();
        signedIn.close();
        guest.close();
    }
});
