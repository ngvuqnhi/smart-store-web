const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const customer = {id: 'u1', email: 'customer@example.test', role: 'CUSTOMER', trackingOptOut: false};
const cartHtml = `
    <button data-add-cart="o1">Thêm vào giỏ</button>
    <span data-cart-count hidden></span>
    <div id="cart-empty"></div>
    <div id="cart-content" hidden><span id="cart-quantity"></span><span id="cart-total"></span></div>
    <p id="cart-incomplete" hidden></p>
    <div id="cart-items"></div>`;

function cartWith(quantity) {
    const offer = {
        id: 'o1',
        productId: 'p1',
        supplierName: 'FPT Shop',
        price: '1000000.00',
        availability: 'IN_STOCK',
        active: true,
    };
    const items = quantity ? [{offerId: 'o1', productId: 'p1', productName: 'Laptop', offer, quantity}] : [];
    return {items, quantity, total: String(1000000 * quantity) + '.00', completeTotal: true};
}

function cartPage(initialQuantity) {
    let quantity = initialQuantity;
    const tracked = [];
    const page = load({
        html: cartHtml,
        user: customer,
        before: window => {
            window.storeTrack = (type, meta) => tracked.push({type, meta});
        },
        route: r => {
            if (r.path === '/api/v1/cart' && r.method === 'GET') return json(200, cartWith(quantity));
            if (r.path === '/api/v1/cart/items/o1' && r.method === 'PUT') {
                quantity = r.body.quantity;
                return json(200, cartWith(quantity));
            }
            return undefined;
        },
        scripts: ['cart.js'],
    });
    return {...page, tracked, puts: () => page.requests.filter(r => r.method === 'PUT')};
}

test('nút "Thêm vào giỏ" tăng số lượng thêm 1 và ghi add_to_cart', async () => {
    const page = cartPage(2);
    try {
        await until(() => page.document.querySelector('#cart-items input'));
        page.document.querySelector('[data-add-cart]').click();
        await until(() => page.puts().length === 1);
        assert.deepEqual(page.puts()[0].body, {quantity: 3});
        await until(() => page.tracked.length === 1);
        // Object tạo trong jsdom khác prototype với object của Node, nên so theo JSON.
        assert.deepEqual(JSON.parse(JSON.stringify(page.tracked[0])), {type: 'add_to_cart', meta: {offer: 'o1'}});
        assert.equal(page.document.querySelector('[data-cart-count]').textContent, '3');
    } finally {
        page.close();
    }
});

test('mỗi món trong giỏ ghi tên sản phẩm, nhà bán và dẫn về trang sản phẩm', async () => {
    const page = cartPage(1);
    try {
        await until(() => page.document.querySelector('#cart-items .cart-item a'));
        const link = page.document.querySelector('#cart-items .cart-item a');
        // Tên nhà bán đã có ở dòng giá ngay dưới, không lặp lại trong tên.
        assert.equal(link.textContent, 'Laptop');
        assert.match(link.closest('.cart-item').textContent, /FPT Shop · /);
        assert.equal(link.getAttribute('href'), '/products/p1');
    } finally {
        page.close();
    }
});

test('đổi số lượng trong giỏ được lưu nhưng không bị tính là add_to_cart', async () => {
    const page = cartPage(3);
    try {
        await until(() => page.document.querySelector('#cart-items input'));
        const input = page.document.querySelector('#cart-items input');
        input.value = '1';
        input.dispatchEvent(new page.window.Event('change'));
        await until(() => page.puts().length === 1);
        assert.deepEqual(page.puts()[0].body, {quantity: 1});
        await settle();
        assert.deepEqual(page.tracked, []);
    } finally {
        page.close();
    }
});

test('số lượng không hợp lệ bị chặn trước khi gửi và ô nhập trở về giá trị cũ', async () => {
    const page = cartPage(2);
    try {
        await until(() => page.document.querySelector('#cart-items input'));
        for (const value of ['1.5', '0', '100', '']) {
            const input = page.document.querySelector('#cart-items input');
            input.value = value;
            input.dispatchEvent(new page.window.Event('change'));
            await settle();
            assert.equal(input.value, '2', `giá trị ${JSON.stringify(value)} phải bị trả về 2`);
            assert.match(page.document.getElementById('toast').textContent, /số nguyên từ 1 đến 99/);
        }
        assert.equal(page.puts().length, 0);
    } finally {
        page.close();
    }
});

test('khách chưa đăng nhập bấm thêm vào giỏ thì không gửi gì lên server', async () => {
    const page = load({html: cartHtml, scripts: ['cart.js']});
    try {
        await settle();
        page.document.querySelector('[data-add-cart]').click();
        await settle();
        assert.equal(page.requests.filter(r => r.path.startsWith('/api/v1/cart')).length, 0);
    } finally {
        page.close();
    }
});

test('món bị gỡ khỏi catalog (pipeline nạp lại) được báo cho khách thay vì biến mất không lời', async () => {
    const page = load({
        html: cartHtml,
        user: customer,
        route: r => {
            if (r.path === '/api/v1/cart' && r.method === 'GET') return json(200, {...cartWith(1), removedItems: 2});
            return undefined;
        },
        scripts: ['main.js', 'cart.js'],
    });
    try {
        await until(() => !page.document.getElementById('toast').hidden);
        assert.match(page.document.getElementById('toast').textContent, /^2 món trong giỏ không còn trên catalog/);
    } finally {
        page.close();
    }
});
