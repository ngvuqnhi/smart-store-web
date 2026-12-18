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
    const items = quantity
        ? [{offerId: 'o1', productId: 'p1', productName: 'Laptop', offer, quantity, available: true}]
        : [];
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
        assert.deepEqual(JSON.parse(JSON.stringify(page.tracked[0])), {type: 'add_to_cart', meta: {offer: 'o1'}});
        assert.equal(page.document.querySelector('[data-cart-count]').textContent, '3');
    } finally {
        page.close();
    }
});

test('bấm nhanh hai nút cho cùng chào bán vẫn cộng đủ hai lần', async () => {
    let finishFirst;
    const page = load({
        html: cartHtml + '<button data-add-cart="o1">Thêm từ bảng giá</button>',
        user: customer,
        route: r => {
            if (r.path === '/api/v1/cart' && r.method === 'GET') return json(200, cartWith(0));
            if (r.method === 'PUT') {
                if (!finishFirst)
                    return new Promise(resolve => {
                        finishFirst = () => resolve(json(200, cartWith(r.body.quantity)));
                    });
                return json(200, cartWith(r.body.quantity));
            }
        },
        scripts: ['cart.js'],
    });
    try {
        await until(() => page.document.querySelector('[data-cart-count]').textContent === '0');
        for (const button of page.document.querySelectorAll('[data-add-cart]')) button.click();
        await until(() => finishFirst);
        finishFirst();
        await until(() => page.requests.filter(r => r.method === 'PUT').length === 2);
        await settle();
        assert.deepEqual(
            page.requests.filter(r => r.method === 'PUT').map(r => r.body.quantity),
            [1, 2],
        );
        assert.equal(page.document.querySelector('[data-cart-count]').textContent, '2');
    } finally {
        page.close();
    }
});

test('mỗi món trong giỏ ghi tên sản phẩm, nhà bán và dẫn về trang sản phẩm', async () => {
    const page = cartPage(1);
    try {
        await until(() => page.document.querySelector('#cart-items .cart-item a'));
        const link = page.document.querySelector('#cart-items .cart-item a');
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

test('món không mua được nằm riêng ở cuối giỏ, làm mờ, không sửa được số lượng nhưng xóa được', async () => {
    const noPrice = {
        id: 'o2',
        productId: 'p2',
        supplierName: 'Phong Vũ',
        price: null,
        availability: 'IN_STOCK',
        active: true,
    };
    const cart = {
        ...cartWith(1),
        items: [
            ...cartWith(1).items,
            {offerId: 'o2', productId: 'p2', productName: 'Chuột', offer: noPrice, quantity: 2, available: false},
            {offerId: '999', productId: null, productName: null, offer: null, quantity: 1, available: false},
        ],
        quantity: 4,
        completeTotal: false,
        unavailableItems: 2,
    };
    const page = load({
        html: cartHtml,
        user: customer,
        route: r => (r.path === '/api/v1/cart' && r.method === 'GET' ? json(200, cart) : undefined),
        scripts: ['cart.js'],
    });
    try {
        await until(() => page.document.querySelector('.cart-unavailable-title'));
        const doc = page.document;
        assert.equal(doc.querySelector('.cart-unavailable-title').textContent, 'Sản phẩm không khả dụng (2)');
        const rows = [...doc.querySelectorAll('.cart-item')];
        assert.deepEqual(
            rows.map(row => row.classList.contains('is-unavailable')),
            [false, true, true],
        );
        assert.match(rows[1].textContent, /Phong Vũ · Liên hệ nhà bán/);
        assert.match(rows[1].textContent, /Chưa có giá, liên hệ nhà bán/);
        assert.doesNotMatch(rows[0].textContent, /Còn hàng|Hết hàng/);
        assert.match(rows[2].textContent, /Tin đăng không còn trên catalog/);
        assert.equal(rows[1].querySelector('input').disabled, true);
        assert.ok(rows[2].querySelector('button'));
        assert.equal(doc.getElementById('cart-incomplete').hidden, false);
    } finally {
        page.close();
    }
});

test('sửa số lượng liên tiếp: phản hồi về lệch thứ tự vẫn hiện số mới nhất', async () => {
    let quantity = 2;
    const page = load({
        html: cartHtml,
        user: customer,
        route: r => {
            if (r.path === '/api/v1/cart' && r.method === 'GET') return json(200, cartWith(quantity));
            if (r.method === 'PUT') {
                const wanted = r.body.quantity;
                const delay = wanted === 3 ? 80 : 0;
                return new Promise(resolve =>
                    setTimeout(() => {
                        quantity = wanted;
                        resolve(json(200, cartWith(wanted)));
                    }, delay),
                );
            }
            return undefined;
        },
        scripts: ['cart.js'],
    });
    try {
        await until(() => page.document.querySelector('#cart-items input'));
        const input = page.document.querySelector('#cart-items input');
        for (const value of ['3', '4']) {
            input.value = value;
            input.dispatchEvent(new page.window.Event('change'));
        }
        await until(() => page.requests.filter(r => r.method === 'PUT').length === 2);
        await settle();
        await settle();
        assert.equal(page.document.querySelector('#cart-items input').value, '4');
        assert.equal(page.document.getElementById('cart-quantity').textContent, '4');
        assert.deepEqual(
            page.requests.filter(r => r.method === 'PUT').map(r => r.body.quantity),
            [3, 4],
        );
    } finally {
        page.close();
    }
});
