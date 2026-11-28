// Tài khoản quản trị chỉ xem cửa hàng: không giỏ hàng, không trợ lý, không đề xuất, không ghi nhận hành vi.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, settle} = require('./browser.cjs');

const admin = {id: 'a1', email: 'admin@example.test', role: 'ADMIN', status: 'ACTIVE', trackingOptOut: false};
const customer = {id: 'c1', email: 'customer@example.test', role: 'CUSTOMER', status: 'ACTIVE', trackingOptOut: false};
const accepted = r => json(200, {acceptedIds: (r.body?.events || []).map(e => e.id), ignored: false});
const shoppingCalls = page =>
    page.requests.filter(r => /\/api\/v1\/(cart|conversations|recommendations|events)/.test(r.path));

test('trang được đánh dấu is-admin khi đăng nhập quản trị, không đánh dấu với khách hàng', async () => {
    const asAdmin = load({user: admin});
    const asCustomer = load({user: customer});
    try {
        await settle();
        assert.equal(asAdmin.document.documentElement.classList.contains('is-admin'), true);
        assert.equal(asAdmin.window.storeApi.isAdmin(), true);
        assert.equal(asCustomer.document.documentElement.classList.contains('is-admin'), false);
        assert.equal(asCustomer.window.storeApi.isAdmin(), false);
    } finally {
        asAdmin.close();
        asCustomer.close();
    }
});

test('admin: không tải giỏ, bấm "Thêm vào giỏ" không gửi gì, không ghi nhận hành vi', async () => {
    const page = load({
        html: '<button data-add-cart="o1">Thêm vào giỏ</button><span data-cart-count hidden></span>',
        user: admin,
        scripts: ['tracking.js', 'cart.js'],
        route: r => (r.path === '/api/v1/events' ? accepted(r) : json(200, {items: []})),
    });
    try {
        await settle();
        page.document.querySelector('[data-add-cart]').click();
        page.window.storeTrack?.('search', {query: 'laptop'});
        await settle();
        assert.deepEqual(shoppingCalls(page), []);
    } finally {
        page.close();
    }
});

test('admin: trợ lý chat bị ẩn và không gọi API hội thoại', async () => {
    const page = load({
        html: `<button id="chatbot-toggle">Trợ lý</button><section id="chatbot-panel" hidden><button id="chatbot-close">x</button>
               <div id="chatbot-log"></div><form id="chatbot-form"><input id="chatbot-input"><button>Gửi</button></form></section>`,
        user: admin,
        scripts: ['chatbot.js'],
    });
    try {
        await settle();
        assert.equal(page.document.getElementById('chatbot-toggle').hidden, true);
        page.document.getElementById('chatbot-toggle').click();
        await settle();
        assert.deepEqual(shoppingCalls(page), []);
    } finally {
        page.close();
    }
});

test('admin: form đề xuất bị khóa kèm lời giải thích, không gửi yêu cầu', async () => {
    const page = load({
        html: `<form id="recommendation-form"><input name="maxBudget"><button>Gợi ý</button><p class="form-status"></p></form>
               <div id="recommendation-results"></div>`,
        user: admin,
        scripts: ['recommendation.js'],
    });
    try {
        await settle();
        const form = page.document.getElementById('recommendation-form');
        assert.equal(form.querySelector('button').disabled, true);
        assert.equal(form.elements.maxBudget.disabled, true);
        assert.match(page.document.querySelector('.admin-notice').textContent, /quản trị chỉ xem/);
        assert.equal(
            page.document.querySelector('.admin-notice').nextElementSibling,
            form,
            'lời giải thích nằm ngay trên form',
        );
        form.requestSubmit();
        await settle();
        assert.deepEqual(shoppingCalls(page), []);
    } finally {
        page.close();
    }
});

test('admin: trang cá nhân chỉ còn thông tin tài khoản, ẩn các mục mua sắm và có lối tới trang quản trị', async () => {
    const page = load({
        html: `<section class="panel"><div id="account-rows"><span data-account-email></span><span data-email-badge></span>
                 <a data-email-verify hidden></a><span data-account-phone></span><span data-phone-badge></span>
                 <a data-phone-verify hidden></a><a data-phone-change></a><p class="form-status"></p></div>
                 <form id="profile-form"><input name="fullName">
                 <label class="checkbox-label"><input type="checkbox" name="trackingOptOut">Tạm dừng</label>
                 <p class="profile-note">Ghi chú</p><button>Lưu</button><p class="form-status"></p></form>
                 <button id="logout-button">Đăng xuất</button></section>
               <section class="panel"><ul id="activity-list"></ul></section>
               <section class="panel"><div id="recommendation-history"></div></section>
               <section class="panel"><div id="conversation-history"></div></section>`,
        user: admin,
        scripts: ['account.js'],
        route: r => (r.path === '/api/v1/me/events' ? json(200, []) : undefined),
    });
    try {
        await settle();
        const sectionOf = id => page.document.getElementById(id).closest('section');
        for (const id of ['activity-list', 'recommendation-history', 'conversation-history']) {
            assert.equal(sectionOf(id).hidden, true, id + ' phải bị ẩn');
        }
        assert.equal(page.document.querySelector('.checkbox-label').hidden, true);
        assert.equal(page.document.querySelector('[data-account-email]').textContent, 'admin@example.test');
        assert.equal(page.document.querySelector('.admin-profile-note a').getAttribute('href'), '/admin');
        assert.deepEqual(shoppingCalls(page), []);
    } finally {
        page.close();
    }
});
