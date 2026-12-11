const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const customer = {id: 'u1', email: 'customer@example.test', role: 'CUSTOMER', trackingOptOut: false};
const options = {
    domains: [
        {code: 'education', label: 'Giáo dục', description: 'Học tập, giảng dạy'},
        {code: 'software_development', label: 'Phát triển phần mềm', description: 'IDE, RAM'},
        {code: 'gaming', label: 'Chơi game', description: 'GPU'},
    ],
    categories: [
        {code: 'laptop', label: 'Laptop', product_count: 1200, icon: 'laptop'},
        {code: 'monitor', label: 'Màn hình', product_count: 300, icon: 'monitor'},
    ],
    brands: [
        {code: 'dell', label: 'Dell', product_count: 90},
        {code: 'lenovo', label: 'Lenovo', product_count: 80},
        {code: 'other', label: 'Khác', description: 'Thương hiệu khác'},
    ],
    budget_bands: [
        {code: '15m_20m', label: '15–20 triệu', min_vnd: 15000000, max_vnd: 20000000},
        {code: 'flexible', label: 'Chưa xác định / linh hoạt', min_vnd: null, max_vnd: null},
    ],
    limits: {min_domains: 1, max_domains: 2, max_brands: 3, max_categories: 4},
};
const empty = {
    profile_version: 0,
    completed: false,
    domains: [],
    preferred_brands: [],
    preferred_categories: [],
    budget_band: null,
};
const saved = {
    profile_version: 3,
    completed: true,
    domains: [
        {code: 'gaming', label: 'Chơi game', priority: 1},
        {code: 'education', label: 'Giáo dục', priority: 2},
    ],
    preferred_brands: [{code: 'asus', label: 'ASUS'}],
    preferred_categories: [{code: 'laptop', label: 'Laptop'}],
    budget_band: {code: 'flexible', label: 'Chưa xác định / linh hoạt', min_vnd: null, max_vnd: null},
};

function question(field) {
    return `<section data-question="${field}" hidden><span data-count></span><div data-choices></div></section>`;
}

function surveyPage({mode = 'onboarding', profile = empty, user = customer, query = ''} = {}) {
    const html = `<main data-preferences-mode="${mode}"><form id="preferences-form"><p data-loading>Đang tải</p>
        ${question('domains')}${question('preferred_categories')}${question('preferred_brands')}${question('budget_band')}
        <p class="form-status"></p><button type="submit" data-submit>Lưu</button></form></main>`;
    const puts = [];
    const page = load({
        html,
        user,
        url: 'http://localhost/' + (mode === 'edit' ? 'profile/preferences' : 'onboarding') + query,
        route: r => {
            if (r.path === '/api/v1/me/explicit-profile/options') return json(200, options);
            if (r.path === '/api/v1/me/explicit-profile' && r.method === 'GET') return json(200, profile);
            if (r.path === '/api/v1/me/explicit-profile' && r.method === 'PUT') {
                puts.push(r.body);
                return json(200, {...saved, profile_version: 4});
            }
            return undefined;
        },
        scripts: ['preferences.js'],
    });
    const navigated = [];
    page.window.storeApi.navigate = target => navigated.push(target);
    const tile = (field, code) =>
        page.document.querySelector(`[data-question="${field}"] .choice-tile[data-code="${code}"]`);
    return {...page, puts, navigated, tile};
}

test('onboarding vẽ 4 câu hỏi dạng thẻ; lĩnh vực chọn trước là chính, tối đa 2', async () => {
    const page = surveyPage();
    try {
        await until(() => page.tile('domains', 'education'));
        assert.equal(page.document.querySelectorAll('section[hidden]').length, 3, 'mỗi lần chỉ hiện một câu');
        assert.ok(page.tile('domains', 'education').querySelector('.choice-visual.tone-1'), 'có ô màu phía trên chữ');
        assert.ok(
            page.tile('preferred_brands', 'dell').querySelector('.choice-letter'),
            'thương hiệu dùng chữ cái đầu',
        );
        assert.equal(page.document.querySelector('[data-loading]'), null);
        assert.match(page.tile('preferred_categories', 'laptop').textContent, /1\.200 sản phẩm/);
        page.tile('domains', 'gaming').click();
        page.tile('domains', 'education').click();
        assert.equal(page.tile('domains', 'gaming').getAttribute('aria-pressed'), 'true');
        assert.equal(page.tile('domains', 'gaming').querySelector('.choice-badge').textContent, 'Chính');
        assert.equal(page.tile('domains', 'education').querySelector('.choice-badge').textContent, 'Phụ');
        page.tile('domains', 'software_development').click();
        assert.equal(page.tile('domains', 'software_development').getAttribute('aria-pressed'), 'false');
        assert.match(page.document.querySelector('.form-status').textContent, /tối đa 2 lĩnh vực/);
        page.tile('domains', 'gaming').click();
        assert.equal(page.tile('domains', 'education').querySelector('.choice-badge').textContent, 'Chính');
        assert.match(page.document.querySelector('[data-question="domains"] [data-count]').textContent, /Đã chọn 1\/2/);
    } finally {
        page.close();
    }
});

test('ngân sách chỉ chọn một; thiếu lĩnh vực hoặc ngân sách thì không gửi', async () => {
    const page = surveyPage();
    try {
        await until(() => page.tile('domains', 'education'));
        const form = page.document.getElementById('preferences-form');
        form.requestSubmit();
        await settle();
        assert.match(page.document.querySelector('.form-status').textContent, /ít nhất 1 lĩnh vực/);
        page.tile('domains', 'education').click();
        form.requestSubmit();
        await settle();
        assert.match(page.document.querySelector('.form-status').textContent, /khoảng ngân sách/);
        page.tile('budget_band', '15m_20m').click();
        page.tile('budget_band', 'flexible').click();
        assert.equal(page.tile('budget_band', '15m_20m').getAttribute('aria-pressed'), 'false');
        assert.equal(page.tile('budget_band', 'flexible').getAttribute('aria-pressed'), 'true');
        assert.equal(page.puts.length, 0);
    } finally {
        page.close();
    }
});

test('hoàn tất khảo sát gửi đúng mã theo thứ tự chọn rồi quay lại trang đang xem, không có thì về trang chủ', async () => {
    for (const [query, target] of [
        ['', '/'],
        ['?next=%2Fproducts%2F201', '/products/201'],
    ]) {
        const page = surveyPage({query});
        try {
            await until(() => page.tile('domains', 'education'));
            page.tile('domains', 'gaming').click();
            page.tile('domains', 'education').click();
            page.tile('preferred_categories', 'monitor').click();
            page.tile('preferred_brands', 'lenovo').click();
            page.tile('preferred_brands', 'other').click();
            page.tile('budget_band', '15m_20m').click();
            page.document.getElementById('preferences-form').requestSubmit();
            await until(() => page.navigated.length === 1);
            assert.deepEqual(page.puts, [
                {
                    domains: ['gaming', 'education'],
                    preferred_categories: ['monitor'],
                    preferred_brands: ['lenovo', 'other'],
                    budget_band: '15m_20m',
                },
            ]);
            assert.deepEqual(page.navigated, [target], query);
        } finally {
            page.close();
        }
    }
});

test('trang sửa chọn sẵn câu trả lời đã lưu, kể cả thương hiệu không còn trong danh sách', async () => {
    const page = surveyPage({mode: 'edit', profile: saved});
    try {
        await until(() => page.tile('domains', 'gaming'));
        assert.equal(page.tile('domains', 'gaming').querySelector('.choice-badge').textContent, 'Chính');
        assert.equal(page.tile('preferred_categories', 'laptop').getAttribute('aria-pressed'), 'true');
        assert.equal(page.tile('budget_band', 'flexible').getAttribute('aria-pressed'), 'true');
        const brands = [...page.document.querySelectorAll('[data-question="preferred_brands"] .choice-tile')];
        assert.equal(brands[0].dataset.code, 'asus');
        assert.equal(brands[0].getAttribute('aria-pressed'), 'true');
        assert.deepEqual(page.navigated, []);
    } finally {
        page.close();
    }
});

test('đã làm khảo sát mà mở /onboarding thì chuyển sang trang sửa', async () => {
    const page = surveyPage({profile: saved});
    try {
        await until(() => page.navigated.length === 1);
        assert.deepEqual(page.navigated, ['/profile/preferences']);
    } finally {
        page.close();
    }
});

function profilePage(profile) {
    const html = `<section id="preferences-summary" hidden><a href="/profile/preferences" data-preferences-edit>Chỉnh sửa</a>
        <div data-preferences-rows></div></section>`;
    return load({
        html,
        user: customer,
        url: 'http://localhost/profile',
        route: r => (r.path === '/api/v1/me/explicit-profile' ? json(200, profile) : undefined),
        scripts: ['preferences.js'],
    });
}

test('trang cá nhân tóm tắt câu trả lời và mở trang sửa', async () => {
    const page = profilePage(saved);
    try {
        const section = page.document.getElementById('preferences-summary');
        await until(() => !section.hidden);
        const text = section.querySelector('[data-preferences-rows]').textContent;
        assert.match(text, /Chơi game \(chính\), Giáo dục/);
        assert.match(text, /ASUS/);
        assert.match(text, /Chưa xác định/);
        assert.equal(section.querySelector('[data-preferences-edit]').getAttribute('href'), '/profile/preferences');
    } finally {
        page.close();
    }
});

test('chưa làm khảo sát thì trang cá nhân mời làm khảo sát', async () => {
    const page = profilePage(empty);
    try {
        const section = page.document.getElementById('preferences-summary');
        await until(() => !section.hidden);
        const link = section.querySelector('[data-preferences-edit]');
        assert.equal(link.getAttribute('href'), '/onboarding');
        assert.equal(link.textContent, 'Làm khảo sát');
    } finally {
        page.close();
    }
});

function gatePage(user, url) {
    const page = load({user, url});
    const navigated = [];
    page.window.storeApi.navigate = target => navigated.push(target);
    return {...page, navigated};
}

test('khách hàng chưa làm khảo sát bị đưa tới /onboarding từ trang khác', async () => {
    const pending = gatePage({...customer, explicitProfileCompleted: false}, 'http://localhost/products');
    const onSurvey = gatePage({...customer, explicitProfileCompleted: false}, 'http://localhost/onboarding');
    const done = gatePage({...customer, explicitProfileCompleted: true}, 'http://localhost/products');
    const admin = gatePage({id: 'a1', role: 'ADMIN', explicitProfileCompleted: false}, 'http://localhost/products');
    try {
        await Promise.all([pending, onSurvey, done, admin].map(p => p.window.storeApi.ready));
        assert.deepEqual(pending.navigated, ['/onboarding?next=%2Fproducts']);
        assert.deepEqual(onSurvey.navigated, []);
        assert.deepEqual(done.navigated, []);
        assert.deepEqual(admin.navigated, []);
    } finally {
        [pending, onSurvey, done, admin].forEach(p => p.close());
    }
});

test('sau đăng nhập không có trang trước: admin vào quản trị, khách chưa khảo sát vào /onboarding, còn lại về trang chủ', async () => {
    const page = load({});
    try {
        await page.window.storeApi.ready;
        await settle();
        const {landing} = page.window.storeApi;
        assert.equal(landing({role: 'ADMIN', explicitProfileCompleted: true}), '/admin');
        assert.equal(landing({role: 'CUSTOMER', explicitProfileCompleted: false}), '/onboarding');
        assert.equal(landing({role: 'CUSTOMER', explicitProfileCompleted: true}), '/');
        assert.equal(landing({role: 'CUSTOMER'}), '/');
    } finally {
        page.close();
    }
});

test('khảo sát từng bước: thanh tiến trình, chưa chọn lĩnh vực thì không sang câu 2, nút Hoàn tất ở câu cuối', async () => {
    const html = `<main data-preferences-mode="onboarding"><form id="preferences-form"><p data-loading>Đang tải</p>
        <div data-progress hidden><span data-progress-label></span><span data-progress-hint></span>
        <div data-progress-track><span data-progress-bar></span></div>
        <button type="button" data-step="0"></button><button type="button" data-step="1"></button>
        <button type="button" data-step="2"></button><button type="button" data-step="3"></button></div>
        ${question('domains')}${question('preferred_categories')}${question('preferred_brands')}${question('budget_band')}
        <p class="form-status"></p><button type="button" data-prev hidden></button>
        <button type="button" data-next hidden></button><button type="submit" data-submit>Hoàn tất</button></form></main>`;
    const page = load({
        html,
        user: customer,
        url: 'http://localhost/onboarding',
        route: r => {
            if (r.path === '/api/v1/me/explicit-profile/options') return json(200, options);
            if (r.path === '/api/v1/me/explicit-profile') return json(200, empty);
            return undefined;
        },
        scripts: ['preferences.js'],
    });
    const $ = selector => page.document.querySelector(selector);
    const visible = () =>
        [...page.document.querySelectorAll('section[data-question]')].find(s => !s.hidden).dataset.question;
    try {
        await until(() => !$('[data-progress]').hidden);
        assert.equal($('[data-progress-label]').textContent, 'Câu 1/4');
        assert.equal($('[data-progress-bar]').style.width, '25%');
        assert.equal($('[data-prev]').hidden, true);
        assert.equal($('[data-submit]').hidden, true);
        assert.equal($('[data-step="2"]').disabled, true, 'onboarding chưa mở câu chưa tới');
        $('[data-next]').click();
        assert.equal(visible(), 'domains');
        assert.match($('.form-status').textContent, /ít nhất 1 lĩnh vực/);
        page.document.querySelector('[data-question="domains"] .choice-tile[data-code="gaming"]').click();
        $('[data-next]').click();
        assert.equal(visible(), 'preferred_categories');
        assert.equal($('[data-progress-label]').textContent, 'Câu 2/4');
        assert.equal($('[data-prev]').hidden, false);
        $('[data-next]').click();
        $('[data-next]').click();
        assert.equal(visible(), 'budget_band');
        assert.equal($('[data-progress-bar]').style.width, '100%');
        assert.equal($('[data-next]').hidden, true);
        assert.equal($('[data-submit]').hidden, false);
        $('[data-step="0"]').click();
        assert.equal(visible(), 'domains');
        assert.ok($('[data-step="3"]').classList.contains('is-done'));
    } finally {
        page.close();
    }
});
